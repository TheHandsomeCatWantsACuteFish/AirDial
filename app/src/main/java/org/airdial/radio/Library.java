package org.airdial.radio;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.*;

import java.io.*;
import java.util.*;

final class Library {
    private final SharedPreferences prefs;
    // Keep the URL in memory, but persist only an index into the saved station.
    private final Map<String, String> lastStreams = new HashMap<>();
    final List<Station> stars, recent, added;

    Library(Context context) {
        prefs = context.getSharedPreferences("radio", Context.MODE_PRIVATE);
        stars = read("favorites");
        recent = read("recent");
        added = read("custom");
    }

    private List<Station> read(String key) {
        ArrayList<Station> result = new ArrayList<>();
        try {
            JSONArray all = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < all.length(); i++) {
                try {
                    JSONArray saved = all.getJSONArray(i);
                    Station row = Station.from(saved);
                    if (row.sources.length() == 0) continue;
                    for (int j = 0; j < row.sources.length(); j++) {
                        JSONArray route = row.sources.getJSONArray(j);
                        route.getString(0);
                        route.getString(1);
                    }
                    int source = saved.optInt(5, -1);
                    if (key.equals("recent") && source >= 0 && source < row.sources.length()) {
                        lastStreams.putIfAbsent(row.id(), row.url(source));
                    }
                    result.add(row);
                } catch (JSONException invalidRow) {
                    // A single unreadable saved entry should not hide all later entries.
                }
            }
        } catch (JSONException ignored) {
        }
        return result;
    }

    private void save(String key, List<Station> rows) {
        JSONArray out = new JSONArray();
        for (Station item : rows) {
            JSONArray saved = item.json();
            if (key.equals("recent")) saved.put(preferred(item));
            out.put(saved);
        }
        prefs.edit().putString(key, out.toString()).apply();
    }

    boolean liked(Station item) {
        for (Station s : stars) if (s.id().equals(item.id())) return true;
        return false;
    }

    void like(Station item) {
        if (!stars.removeIf(s -> s.id().equals(item.id()))) stars.add(0, item);
        save("favorites", stars);
    }

    int preferred(Station item) {
        String url = lastStreams.get(item.id());
        return url == null ? 0 : item.lineFor(url);
    }

    void played(Station item) {
        played(item, 0);
    }

    void played(Station item, int source) {
        lastStreams.put(item.id(), item.url(source));
        recent.removeIf(s -> s.id().equals(item.id()));
        recent.add(0, item);
        while (recent.size() > 80) lastStreams.remove(recent.remove(recent.size() - 1).id());
        save("recent", recent);
    }

    void clearRecent() {
        lastStreams.clear();
        recent.clear();
        save("recent", recent);
    }

    void refreshCatalog(Map<String, Station> replacements) {
        if (replacements.isEmpty()) return;
        updateList("favorites", stars, replacements);
        Map<String, String> refreshed = new HashMap<>();
        for (Station old : recent) {
            Station next = old.code.isEmpty() ? old : replacements.getOrDefault(old.catalogKey(), old);
            String url = lastStreams.get(old.id());
            if (url != null && next.url(next.lineFor(url)).equals(url)) refreshed.putIfAbsent(next.id(), url);
        }
        lastStreams.clear();
        lastStreams.putAll(refreshed);
        updateList("recent", recent, replacements);
    }

    private void updateList(String key, List<Station> list, Map<String, Station> replacements) {
        // Preserve user-defined stations and entries with no verified replacement.
        Set<String> seen = new HashSet<>();
        ListIterator<Station> it = list.listIterator();
        while (it.hasNext()) {
            Station old = it.next();
            if (old.code.isEmpty()) continue;
            Station next = replacements.get(old.catalogKey());
            if (next == null) continue;
            if (seen.add(next.id())) it.set(next);
            else it.remove();
        }
        save(key, list);
    }

    void add(List<Station> items) {
        LinkedHashMap<String, Station> unique = new LinkedHashMap<>();
        for (Station item : items) unique.put(item.id(), item);
        for (Station item : added) if (!unique.containsKey(item.id())) unique.put(item.id(), item);
        added.clear();
        added.addAll(unique.values());
        save("custom", added);
    }

    void remove(Station item) {
        lastStreams.remove(item.id());
        added.removeIf(s -> s.id().equals(item.id()));
        stars.removeIf(s -> s.id().equals(item.id()));
        recent.removeIf(s -> s.id().equals(item.id()));
        save("custom", added);
        save("favorites", stars);
        save("recent", recent);
    }

    static final class PlaylistError extends IOException {
        final int messageId;
        PlaylistError(int messageId) { this.messageId = messageId; }
    }

    static List<Station> parse(Reader input) throws IOException {
        BufferedReader reader = new BufferedReader(input);
        Map<String, Station> rows = new LinkedHashMap<>();
        String line, name = "";
        int size = 0;
        while ((line = reader.readLine()) != null) {
            size += line.length() + 1;
            if (size > 1024 * 1024) throw new PlaylistError(R.string.too_large);
            line = line.replace("\ufeff", "").trim();
            if (line.startsWith("#EXT-X-")) throw new PlaylistError(R.string.segments);
            if (line.startsWith("#EXTINF:")) {
                int comma = line.indexOf(',');
                name = comma < 0 ? "" : line.substring(comma + 1).trim();
            } else if (!line.isEmpty() && !line.startsWith("#")) {
                Station station = Station.custom(name, line);
                if (station != null) rows.put(station.id(), station);
                if (rows.size() > 1000) throw new PlaylistError(R.string.limit);
                name = "";
            }
        }
        return new ArrayList<>(rows.values());
    }
}
