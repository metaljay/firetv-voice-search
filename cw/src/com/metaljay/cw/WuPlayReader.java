package com.metaljay.cw;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads WuPlay's library (files/datastore/library.preferences_pb, the same kind of DataStore file
 * as Nuvio's) into {@link WatchItem}s. Every key "library_&lt;profile&gt;" holds a JSON array; all
 * profiles are read and the watch times decide. Times are in seconds.
 *
 * Privacy: each element also carries the last stream used, with an address that includes the
 * owner's debrid key. Only the fields listed in {@link #item} are ever picked out of an element;
 * nothing of the stream is copied anywhere, so it can't reach a card, the index, or the log.
 * The other keys ("dirty_items_*", "server_clock_offset") are ignored.
 */
public final class WuPlayReader {

    private WuPlayReader() { }

    private static final int MAX_FILE = 16 * 1024 * 1024;

    public static List<WatchItem> readFile(File f) throws IOException {
        if (f.length() > MAX_FILE) throw new IOException("too big");
        return parse(Files.readAllBytes(f.toPath()));
    }

    public static List<WatchItem> parse(byte[] datastore) throws IOException {
        Map<String, String> prefs = NuvioReader.stringPrefs(datastore);
        Map<String, WatchItem> newest = new LinkedHashMap<String, WatchItem>();
        for (Map.Entry<String, String> en : prefs.entrySet()) {
            if (!en.getKey().startsWith("library_")) continue;
            List<Object> arr;
            try {
                arr = Json.list(Json.parse(en.getValue()));
            } catch (RuntimeException e) {
                throw new IOException("WuPlay's library couldn't be read");
            }
            if (arr == null) continue;
            for (Object o : arr) {
                WatchItem w = item(Json.map(o));
                if (w == null) continue;
                WatchItem have = newest.get(w.itemId);
                if (have == null || w.lastWatchedMs > have.lastWatchedMs) newest.put(w.itemId, w);
            }
        }
        return new ArrayList<WatchItem>(newest.values());
    }

    static WatchItem item(Map<String, Object> m) {
        if (m == null) return null;
        String id = Json.str(m.get("imdbId")), title = Json.str(m.get("name"));
        if (id == null || id.isEmpty() || title == null || title.trim().isEmpty()) return null;
        long last = ms(Json.num(m.get("lastWatchedAt"), 0));
        if (last <= 0) return null;
        String videoId = Json.str(m.get("videoId"));
        int season = (int) Json.num(m.get("season"), 0), episode = (int) Json.num(m.get("episode"), 0);
        boolean series = "series".equals(Json.str(m.get("type")));
        WatchItem w = new WatchItem();
        w.app = WatchItem.WUPLAY;
        w.itemId = id;
        w.type = series ? "series" : "movie";
        w.title = title;
        w.positionMs = Json.num(m.get("timeOffset"), 0) * 1000;
        w.durationMs = Json.num(m.get("duration"), 0) * 1000;
        w.lastWatchedMs = last;
        w.videoId = id;
        if (series) {
            if (videoId != null && !videoId.isEmpty()) w.videoId = videoId;
            w.season = season;
            w.episode = episode;
            if (w.season <= 0 || w.episode <= 0) StremioReader.parseEpisode(w, w.videoId);
            if (w.season > 0 && w.episode > 0 && w.videoId.equals(id)) w.videoId = id + ":" + w.season + ":" + w.episode;
        }
        w.posterUrl = StremioReader.https(Json.str(m.get("poster")));
        w.backdropUrl = StremioReader.backdrop(id);
        w.logoUrl = StremioReader.logo(id);
        w.launch.put("type", w.type);
        w.launch.put("metaId", id);
        w.launch.put("videoId", w.videoId);
        return w;
    }

    /** Seconds (or, if it is clearly already milliseconds, milliseconds) to milliseconds. */
    private static long ms(long t) { return t > 100000000000L ? t : t * 1000; }
}
