package org.airdial.radio;

import android.database.Cursor;

import org.json.*;

import java.net.URI;
import java.util.*;

final class Station {
    final String name, code, area, genre;
    final JSONArray sources;

    Station(String name, String code, String area, String genre, JSONArray sources) {
        this.name = name;
        this.code = code;
        this.area = area;
        this.genre = genre;
        this.sources = sources;
    }

    static Station from(Cursor cursor) throws JSONException {
        return new Station(
                cursor.getString(0),
                cursor.getString(1),
                cursor.getString(2),
                cursor.getString(3),
                new JSONArray(cursor.getString(4)));
    }

    static Station from(JSONArray row) throws JSONException {
        return new Station(
                row.getString(0),
                row.getString(1),
                row.getString(2),
                row.getString(3),
                row.getJSONArray(4));
    }

    static Station custom(String title, String address) {
        try {
            URI uri = URI.create(address.trim());
            if (uri.getHost() == null
                    || uri.getUserInfo() != null
                    || address.length() > 2048
                    || !("https".equalsIgnoreCase(uri.getScheme())
                            || "http".equalsIgnoreCase(uri.getScheme()))) return null;
            String name = title.trim().isEmpty() ? uri.getHost() : title.trim();
            String path = uri.getPath().toLowerCase(Locale.ROOT);
            String codec =
                    path.endsWith(".m3u8")
                            ? "HLS"
                            : path.endsWith(".mp3") ? "MP3" : path.endsWith(".aac") ? "AAC" : "音频";
            JSONArray source = new JSONArray().put(uri.toASCIIString()).put(codec).put(0);
            return new Station(
                    name.substring(0, Math.min(name.length(), 100)),
                    "",
                    "",
                    "自定义",
                    new JSONArray().put(source));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    JSONArray json() {
        return new JSONArray().put(name).put(code).put(area).put(genre).put(sources);
    }

    String url(int i) {
        return sources.optJSONArray(i).optString(0);
    }

    int lineFor(String address) {
        for (int i = 0; i < sources.length(); i++) if (url(i).equals(address)) return i;
        return 0;
    }

    String id() {
        // Catalog streams may change order. A custom station can share its URL with one.
        return code.isEmpty() ? url(0) : catalogKey();
    }

    String catalogKey() {
        return code + "\n" + name;
    }

    String format(int i) {
        return sources.optJSONArray(i).optString(1);
    }

    String quality(int i) {
        int rate = sources.optJSONArray(i).optInt(2);
        return format(i) + (rate > 0 ? "  ·  " + rate + " kbps" : "");
    }

    boolean matches(String search) {
        Language.RegionLabel fixed = Language.RegionLabel.find(code, area);
        String text =
                (name + " " + Language.aliases(area) + " " + code + " " + Language.aliases(genre)
                                + " " + new Locale("",code).getDisplayCountry(Locale.SIMPLIFIED_CHINESE)
                                + " " + new Locale("",code).getDisplayCountry(Locale.ENGLISH)
                                + (fixed == null ? "" : " " + fixed.zh + " " + fixed.en)
                                + (fixed == Language.RegionLabel.MO ? " macau" : ""))
                        .toLowerCase(Locale.ROOT);
        for (String word : Language.RegionLabel.normalize(search).split("\\s+")) if (!text.contains(word)) return false;
        return true;
    }
}
