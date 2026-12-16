package org.airdial.radio;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.*;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;
import javax.net.ssl.HttpsURLConnection;

/** Downloads are confined to one public GitHub release. No station selections are sent. */
final class CatalogUpdates {
    static final String ROOT = "https://github.com/" + BuildConfig.CATALOG_REPO
            + "/releases/download/catalog-v1/";
    static final long DAY = TimeUnit.DAYS.toMillis(1);
    private static final int MAX_PACK = 24 * 1024 * 1024;
    private static final int MAX_DB = 128 * 1024 * 1024;
    final SharedPreferences prefs;
    private final File directory;

    CatalogUpdates(Context context) {
        prefs = context.getSharedPreferences("catalog-v1", Context.MODE_PRIVATE);
        directory = context.getNoBackupFilesDir();
    }

    boolean auto() { return prefs.getBoolean("auto", true); }

    boolean due(long now) {
        long last = prefs.getLong("lastAttempt", 0);
        return auto() && (last == 0 || now < last || now - last >= DAY);
    }

    String digest() {
        return prefs.getString("active", BuildConfig.CATALOG_SHA);
    }

    private File path(String hash) {
        if (!hash.matches("[a-f0-9]{64}")) throw new IllegalArgumentException();
        return new File(directory, "online-" + hash + ".db");
    }

    File cached() {
        String hash = digest();
        return hash.equals(BuildConfig.CATALOG_SHA) ? null : path(hash);
    }

    void reset() {
        prefs.edit().remove("active").remove("revision").remove("lastAttempt").remove("checked").apply();
    }

    interface Fetch {
        InputStream open(String file) throws IOException;
    }

    static InputStream download(String name) throws IOException {
        URL url = new URL(ROOT + name);
        for (int hop = 0; hop < 6; hop++) {
            String host = url.getHost().toLowerCase(Locale.ROOT);
            if (!url.getProtocol().equals("https") || url.getUserInfo() != null
                    || !(host.equals("github.com") || host.equals("release-assets.githubusercontent.com")
                    || host.equals("objects.githubusercontent.com")
                    || host.equals("github-releases.githubusercontent.com"))
                    || (url.getPort() != -1 && url.getPort() != 443)) {
                throw new IOException("Unexpected download host");
            }
            HttpsURLConnection conn = (HttpsURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(20000);
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.setRequestProperty("User-Agent", "AirDial/" + BuildConfig.VERSION_NAME);
            boolean keep = false;
            try {
                int code = conn.getResponseCode();
                if (code == 200) {
                    InputStream body = conn.getInputStream();
                    keep = true;
                    return new FilterInputStream(body) {
                        @Override public void close() throws IOException {
                            try { super.close(); } finally { conn.disconnect(); }
                        }
                    };
                }
                String target = conn.getHeaderField("Location");
                if (code < 300 || code >= 400 || target == null) throw new IOException("HTTP " + code);
                url = new URL(url, target);
            } finally {
                if (!keep) conn.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }

    private static long copy(InputStream in, OutputStream out, int max, MessageDigest digest)
            throws IOException {
        byte[] bytes = new byte[32768];
        long length = 0;
        int n;
        while ((n = in.read(bytes)) != -1) {
            if (Thread.currentThread().isInterrupted() || (length += n) > max)
                throw new IOException("Update interrupted or too large");
            if (digest != null) digest.update(bytes, 0, n);
            out.write(bytes, 0, n);
        }
        return length;
    }

    private static void verify(File file, int stations, int streams) throws Exception {
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(), null,
                SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS)) {
            if (db.getVersion() != 3) throw new IOException("Unsupported schema");
            try (Cursor c = db.rawQuery("PRAGMA quick_check", null)) {
                if (!c.moveToFirst() || !"ok".equals(c.getString(0))) throw new IOException("Corrupt database");
            }
            try (Cursor c = db.rawQuery("SELECT count(*) FROM sqlite_master WHERE type='table' "
                    + "AND name IN ('stations','cn_renames','world_renames')", null)) {
                if (!c.moveToFirst() || c.getInt(0) != 3) throw new IOException("Missing tables");
            }
            try (Cursor c = db.rawQuery("SELECT old_name,current_name FROM cn_renames LIMIT 1", null);
                 Cursor w = db.rawQuery("SELECT old_name,current_name,old_code,current_code FROM world_renames LIMIT 1", null)) {
                c.moveToFirst();
                w.moveToFirst();
            }
            int n = 0, urls = 0, domestic = 0;
            try (Cursor rows = db.rawQuery("SELECT name,code,area,genre,keywords,sources FROM stations", null)) {
                while (rows.moveToNext()) {
                    if (Thread.currentThread().isInterrupted() || ++n > stations || rows.isNull(0)
                            || rows.getString(0).isEmpty() || rows.isNull(1) || rows.getString(1).length()!=2
                            || rows.isNull(2) || rows.isNull(3) || rows.isNull(4)) throw new IOException("Bad row");
                    if ("CN".equals(rows.getString(1))) domestic++;
                    JSONArray entries = new JSONArray(rows.getString(5));
                    if (entries.length()==0 || entries.length()>128) throw new IOException("Bad routes");
                    for (int i=0; i<entries.length(); i++) {
                        JSONArray entry = entries.getJSONArray(i);
                        String addr = entry.getString(0);
                        if (!(addr.startsWith("https://") || addr.startsWith("http://"))
                                || addr.length()>2048 || entry.getString(1).isEmpty()
                                || entry.getInt(2)<0 || ++urls>streams) throw new IOException("Bad stream");
                    }
                }
            }
            if (n!=stations || urls!=streams || domestic<500) throw new IOException("Incomplete catalog");
        }
    }

    // Serialize publication across activity recreation. Never overwrite an open database.
    boolean check(Fetch fetch, boolean manual) throws Exception {
        synchronized (CatalogUpdates.class) {
            long now = System.currentTimeMillis();
            if (!manual && !due(now)) return false;
            prefs.edit().putLong("lastAttempt", now).apply();
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            try (InputStream in = fetch.open("manifest.json")) {
                copy(in, body, 16384, null);
            }
            JSONObject m = new JSONObject(body.toString("UTF-8"));
            String sha = m.getString("sha256");
            int size = m.getInt("bytes"), stations = m.getInt("stations"), streams = m.getInt("streams");
            long revision = m.getLong("revision");
            long current = prefs.getLong("revision", 0);
            if (m.getInt("schema") != 3 || !sha.matches("[a-f0-9]{64}") || revision <= 0
                    || size < 1 || size > MAX_PACK || stations < 30000 || stations > 150000
                    || streams < stations || streams > 300000) throw new IOException("Invalid manifest");
            if (revision < current || (revision==current && !sha.equals(digest())))
                throw new IOException("Stale manifest");
            if (sha.equals(digest())) {
                prefs.edit().putLong("checked", now).putLong("revision", revision).apply();
                return false;
            }
            File old = cached();
            if (!sha.equals(BuildConfig.CATALOG_SHA)) install(fetch, sha, size, stations, streams);
            if (!prefs.edit().putString("active",sha).putLong("revision",revision)
                    .putLong("checked", now).commit()) throw new IOException("Cannot save update");
            if (old != null) old.delete();
            return true;
        }
    }

    private void install(Fetch fetch, String sha, int size, int stations, int streams) throws Exception {
        File compressed = File.createTempFile("catalog", ".gz", directory);
        File temp = null;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = fetch.open("stations-" + sha + ".pack");
                 OutputStream out = new FileOutputStream(compressed)) {
                if (copy(in, out, size, digest) != size) throw new IOException("Truncated catalog");
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) hex.append(String.format(Locale.US, "%02x", b & 255));
            if (!sha.contentEquals(hex)) throw new IOException("Checksum mismatch");
            temp = File.createTempFile("catalog", ".db", directory);
            try (InputStream in = new GZIPInputStream(new FileInputStream(compressed), 65536);
                 FileOutputStream out = new FileOutputStream(temp)) {
                copy(in, out, MAX_DB, null);
                out.getFD().sync();
            }
            verify(temp, stations, streams);
            if (!temp.renameTo(path(sha))) throw new IOException("Cannot install catalog");
        } finally {
            compressed.delete();
            if (temp != null) temp.delete();
        }
    }
}
