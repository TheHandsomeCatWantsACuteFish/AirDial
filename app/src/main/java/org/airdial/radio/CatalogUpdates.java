package org.airdial.radio;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.*;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;
import javax.net.ssl.HttpsURLConnection;

/** Use the GitHub release or the same repository via jsDelivr. No station selections are sent. */
final class CatalogUpdates {
    static final String ROOT = "https://github.com/" + BuildConfig.CATALOG_REPO
            + "/releases/download/catalog-v1/";
    static final String MIRROR = "https://cdn.jsdelivr.net/gh/" + BuildConfig.CATALOG_REPO
            + "@airdial-data/";
    static final long BUNDLED_REVISION = 1797408251L;
    private static final int MAX_MANIFEST = 16384;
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
        prefs.edit().remove("active").remove("revision").remove("lastAttempt").remove("checked")
                .remove("lastRoute").apply();
    }

    interface Fetch {
        InputStream open(String file) throws IOException;
    }

    static InputStream download(String name) throws IOException {
        return download(name, false);
    }

    private static InputStream download(String name, boolean mirror) throws IOException {
        URL url = new URL((mirror ? MIRROR : ROOT) + name);
        for (int hop = 0; hop < 6; hop++) {
            String host = url.getHost().toLowerCase(Locale.ROOT);
            if (!url.getProtocol().equals("https") || url.getUserInfo() != null
                    || !(mirror ? host.equals("cdn.jsdelivr.net") : host.equals("github.com") || host.equals("release-assets.githubusercontent.com")
                    || host.equals("objects.githubusercontent.com")
                    || host.equals("github-releases.githubusercontent.com"))
                    || (url.getPort() != -1 && url.getPort() != 443)) {
                throw new IOException("Unexpected download host");
            }
            HttpsURLConnection conn = (HttpsURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(name.equals("manifest.json") ? 8000 : 20000);
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.setRequestProperty("User-Agent", "WanderDial/" + BuildConfig.VERSION_NAME);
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
            if (out != null) out.write(bytes, 0, n);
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

    String route() {
        String mode = prefs.getString("route", "auto");
        return "github".equals(mode) || "cdn".equals(mode) ? mode : "auto";
    }

    boolean check(boolean manual) throws Exception {
        return check(CatalogUpdates::download, name -> download(name, true), manual);
    }

    // Serialize publication across activity recreation. Keep the verified manifest if just the pack failed.
    boolean check(Fetch github, Fetch cdn, boolean manual) throws Exception {
        synchronized (CatalogUpdates.class) {
            long now = System.currentTimeMillis();
            if (!manual && !due(now)) return false;
            prefs.edit().putLong("lastAttempt", now).apply();
            String mode = route();
            if ("cdn".equals(mode)) return apply(readManifest(cdn), cdn, "cdn");
            Manifest candidate = null;
            try {
                candidate = readManifest(github);
                return apply(candidate, github, "github");
            } catch (Exception e) {
                if (!"auto".equals(mode) || Thread.currentThread().isInterrupted()) throw e;
                return apply(candidate == null ? readManifest(cdn) : candidate, cdn, "cdn");
            }
        }
    }

    private Manifest readManifest(Fetch fetch) throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        try (InputStream in = fetch.open("manifest.json")) {
            copy(in, body, MAX_MANIFEST, null);
        }
        return new Manifest(body);
    }

    boolean importFile(InputStream input) throws Exception {
        synchronized (CatalogUpdates.class) {
            BufferedInputStream in = new BufferedInputStream(input);
            ByteArrayOutputStream line = new ByteArrayOutputStream();
            for (int c; (c = in.read()) != '\n'; ) {
                if (c == -1 || line.size() >= MAX_MANIFEST) throw new IOException("Missing manifest");
                line.write(c);
            }
            Manifest m = new Manifest(line);
            if (m.revision > (System.currentTimeMillis() + DAY) / 1000)
                throw new IOException("Future catalog");
            // No network requests, even when the file uses a known digest.
            return apply(m, name -> in, "offline");
        }
    }

    private final class Manifest {
        final String sha;
        final long revision;
        final int size, stations, streams;

        Manifest(ByteArrayOutputStream body) throws Exception {
            JSONObject m = new JSONObject(body.toString("UTF-8"));
            for (String key : new String[]{"schema","revision","bytes","stations","streams"}) {
                Object value = m.get(key);
                if (!(value instanceof Integer || value instanceof Long)) throw new IOException("Invalid number");
            }
            sha = m.getString("sha256");
            revision = m.getLong("revision");
            size = Math.toIntExact(m.getLong("bytes"));
            stations = Math.toIntExact(m.getLong("stations"));
            streams = Math.toIntExact(m.getLong("streams"));
            if (m.getLong("schema") != 3 || !sha.matches("[a-f0-9]{64}")
                    || size < 1 || size > MAX_PACK || stations < 30000 || stations > 150000
                    || streams < stations || streams > 300000) throw new IOException("Invalid manifest");
            long current = Math.max(BUNDLED_REVISION, prefs.getLong("revision", 0));
            String expected = current == BUNDLED_REVISION ? BuildConfig.CATALOG_SHA : digest();
            if (revision < current || (revision == current && !sha.equals(expected)))
                throw new IOException("Stale manifest");
        }
    }

    private boolean apply(Manifest m, Fetch fetch, String route) throws Exception {
        boolean changed = !m.sha.equals(digest());
        File old = cached();
        if (changed && !m.sha.equals(BuildConfig.CATALOG_SHA)) install(fetch, m);
        else if ("offline".equals(route)) verifyPack(fetch, m, null);
        if (!prefs.edit().putString("active",m.sha).putLong("revision",m.revision)
                .putString("lastRoute",route).putLong("checked",System.currentTimeMillis()).commit())
            throw new IOException("Cannot save update");
        if (changed && old != null) old.delete();
        return changed;
    }

    private static void verifyPack(Fetch fetch, Manifest m, OutputStream out) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = fetch.open("stations-" + m.sha + ".pack")) {
            if (copy(in, out, m.size, digest) != m.size) throw new IOException("Truncated catalog");
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) hex.append(String.format(Locale.US, "%02x", b & 255));
        if (!m.sha.contentEquals(hex)) throw new IOException("Checksum mismatch");
    }

    private void install(Fetch fetch, Manifest m) throws Exception {
        File compressed = File.createTempFile("catalog", ".gz", directory);
        File temp = null;
        try {
            try (OutputStream out = new FileOutputStream(compressed)) {
                verifyPack(fetch, m, out);
            }
            temp = File.createTempFile("catalog", ".db", directory);
            try (InputStream in = new GZIPInputStream(new FileInputStream(compressed), 65536);
                 FileOutputStream out = new FileOutputStream(temp)) {
                copy(in, out, MAX_DB, null);
                out.getFD().sync();
            }
            verify(temp, m.stations, m.streams);
            Files.move(temp.toPath(), path(m.sha).toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            compressed.delete();
            if (temp != null) temp.delete();
        }
    }
}
