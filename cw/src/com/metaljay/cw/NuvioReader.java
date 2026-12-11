package com.metaljay.cw;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads Nuvio's watch history into {@link WatchItem}s.
 *
 * The file (files/datastore/watch_progress_recent_preferences.preferences_pb) is an AndroidX
 * Preferences DataStore: a protobuf "PreferenceMap" whose field 1 repeats a map entry (key string,
 * then a Value message). Strings are in the Value's field 5. This reads only that much, with a
 * tiny varint / length-delimited walker, and skips everything else. The key "watch_progress_map"
 * holds a JSON object: "&lt;imdbId&gt;" for a film, "&lt;imdbId&gt;_s&lt;S&gt;e&lt;E&gt;" for an episode.
 *
 * Nuvio counts a title as finished at 90%. Every episode of a show has its own entry; only the
 * newest entry of each show is kept (it is the one a card is made from). Entries with no name are
 * skipped (a card needs a title).
 */
public final class NuvioReader {

    private NuvioReader() { }

    /** Where Nuvio keeps it. */
    public static final String KEY = "watch_progress_map";
    public static final double FINISHED_AT = 0.90;

    private static final int MAX_FILE = 8 * 1024 * 1024;

    public static List<WatchItem> readFile(File f) throws IOException {
        if (f.length() > MAX_FILE) throw new IOException("Nuvio's saved state is too big");
        return parse(Files.readAllBytes(f.toPath()));
    }

    public static List<WatchItem> parse(byte[] datastore) throws IOException {
        Map<String, String> prefs = stringPrefs(datastore);
        String json = prefs.get(KEY);
        List<WatchItem> out = new ArrayList<WatchItem>();
        if (json == null) return out;
        Map<String, Object> all;
        try {
            all = Json.map(Json.parse(json));
        } catch (RuntimeException e) {
            throw new IOException("Nuvio's history couldn't be read");
        }
        if (all == null) return out;
        Map<String, WatchItem> newest = new LinkedHashMap<String, WatchItem>();
        for (Map.Entry<String, Object> en : all.entrySet()) {
            WatchItem w = item(en.getKey(), Json.map(en.getValue()));
            if (w == null) continue;
            WatchItem have = newest.get(w.itemId);
            if (have == null || w.lastWatchedMs > have.lastWatchedMs) newest.put(w.itemId, w);
        }
        out.addAll(newest.values());
        return out;
    }

    static WatchItem item(String key, Map<String, Object> m) {
        if (m == null) return null;
        String title = Json.str(m.get("name"));
        if (title == null || title.trim().isEmpty()) return null;
        long last = Json.num(m.get("lastWatched"), 0);
        if (last <= 0) return null;
        String id = Json.str(m.get("contentId"));
        if (id == null || id.isEmpty()) id = key.indexOf('_') > 0 ? key.substring(0, key.indexOf('_')) : key;
        String videoId = Json.str(m.get("videoId"));
        String ctype = Json.str(m.get("contentType"));
        boolean series = "series".equals(ctype)
                || (ctype == null && (key.matches(".*_s[0-9]+e[0-9]+$") || (videoId != null && videoId.split(":").length >= 3)));
        WatchItem w = new WatchItem();
        w.app = WatchItem.NUVIO;
        w.itemId = id;
        w.type = series ? "series" : "movie";
        w.title = title;
        w.positionMs = Json.num(m.get("position"), 0);
        w.durationMs = Json.num(m.get("duration"), 0);
        w.lastWatchedMs = last;
        w.finishAt = FINISHED_AT;
        w.videoId = (videoId == null || videoId.isEmpty()) ? id : videoId;
        if (series) {
            w.season = (int) Json.num(m.get("season"), 0);
            w.episode = (int) Json.num(m.get("episode"), 0);
            if (w.season <= 0 || w.episode <= 0) StremioReader.parseEpisode(w, w.videoId);
            String et = Json.str(m.get("episodeTitle"));
            if (et != null && !et.isEmpty()) w.episodeTitle = et;
        }
        // Nuvio's own pictures come from the same service Stremio uses; if an entry has none, ask that service by IMDb id
        w.backdropUrl = StremioReader.https(Json.str(m.get("backdrop")));
        w.logoUrl = StremioReader.https(Json.str(m.get("logo")));
        w.posterUrl = StremioReader.https(Json.str(m.get("poster")));
        if (w.backdropUrl == null) w.backdropUrl = StremioReader.backdrop(id);
        if (w.logoUrl == null) w.logoUrl = StremioReader.logo(id);
        w.launch.put("type", w.type);
        w.launch.put("metaId", id);
        w.launch.put("videoId", w.videoId);
        return w;
    }

    // ---------------------------------------------------------------- protobuf

    /** Every string preference in the file: key to value. Anything else in the file is skipped. */
    static Map<String, String> stringPrefs(byte[] b) throws IOException {
        Map<String, String> out = new HashMap<String, String>();
        int[] pos = {0};
        try {
            while (pos[0] < b.length) {
                long tag = varint(b, pos);
                int field = (int) (tag >>> 3), wire = (int) (tag & 7);
                if (field == 1 && wire == 2) {
                    int len = length(b, pos);
                    int end = pos[0] + len;
                    entry(b, pos[0], end, out);
                    pos[0] = end;
                } else {
                    skip(b, pos, wire);
                }
            }
        } catch (IndexOutOfBoundsException e) {
            throw new IOException("Nuvio's saved state couldn't be read");
        }
        return out;
    }

    /** One map entry: field 1 the key, field 2 the Value (whose field 5 is a string). */
    private static void entry(byte[] b, int from, int to, Map<String, String> out) {
        int[] pos = {from};
        String key = null, value = null;
        while (pos[0] < to) {
            long tag = varint(b, pos);
            int field = (int) (tag >>> 3), wire = (int) (tag & 7);
            if (wire == 2 && (field == 1 || field == 2)) {
                int len = length(b, pos);
                int end = pos[0] + len;
                if (end > to) throw new IndexOutOfBoundsException();
                if (field == 1) key = new String(b, pos[0], len, StandardCharsets.UTF_8);
                else value = valueString(b, pos[0], end);
                pos[0] = end;
            } else {
                skip(b, pos, wire);
            }
        }
        if (key != null && value != null) out.put(key, value);
    }

    private static String valueString(byte[] b, int from, int to) {
        int[] pos = {from};
        while (pos[0] < to) {
            long tag = varint(b, pos);
            int field = (int) (tag >>> 3), wire = (int) (tag & 7);
            if (wire == 2) {
                int len = length(b, pos);
                int end = pos[0] + len;
                if (end > to) throw new IndexOutOfBoundsException();
                if (field == 5) return new String(b, pos[0], len, StandardCharsets.UTF_8);
                pos[0] = end;
            } else {
                skip(b, pos, wire);
            }
        }
        return null;
    }

    private static long varint(byte[] b, int[] pos) {
        long v = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            int x = b[pos[0]++] & 0xFF;
            v |= (long) (x & 0x7F) << shift;
            if ((x & 0x80) == 0) return v;
        }
        throw new IndexOutOfBoundsException();
    }

    private static int length(byte[] b, int[] pos) {
        long n = varint(b, pos);
        if (n < 0 || n > b.length - pos[0]) throw new IndexOutOfBoundsException();
        return (int) n;
    }

    private static void skip(byte[] b, int[] pos, int wire) {
        switch (wire) {
            case 0: varint(b, pos); break;
            case 1: pos[0] += 8; break;
            case 2: pos[0] += length(b, pos); break;
            case 5: pos[0] += 4; break;
            default: throw new IndexOutOfBoundsException();
        }
        if (pos[0] > b.length) throw new IndexOutOfBoundsException();
    }
}
