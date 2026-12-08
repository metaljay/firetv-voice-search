package com.metaljay.cw;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Works out which episode follows another, from a series' video list (Stremio's Cinemeta lists them). */
public final class NextEpisode {

    private NextEpisode() { }

    /** One entry of the video list. */
    public static final class Video {
        public String id;
        public int season;
        public int episode;
        public String title;
        public long releasedMs;   // 0 if the list gives no date
    }

    /** Reads Cinemeta's "videos" array. Anything that isn't a proper entry is skipped. */
    public static List<Video> parseVideos(List<Object> videos) {
        List<Video> out = new ArrayList<Video>();
        if (videos == null) return out;
        for (Object o : videos) {
            Map<String, Object> m = Json.map(o);
            if (m == null) continue;
            String id = Json.str(m.get("id"));
            if (id == null) continue;
            Video v = new Video();
            v.id = id;
            v.season = (int) Json.num(m.get("season"), -1);
            v.episode = (int) Json.num(m.get("episode"), Json.num(m.get("number"), -1));
            if (v.season < 0 || v.episode < 0) continue;
            String t = Json.str(m.get("title"));
            if (t == null) t = Json.str(m.get("name"));
            v.title = t;
            String rel = Json.str(m.get("released"));
            if (rel != null) {
                try {
                    v.releasedMs = java.time.Instant.parse(rel).toEpochMilli();
                } catch (RuntimeException ex) {
                    v.releasedMs = 0;
                }
            }
            out.add(v);
        }
        return out;
    }

    /**
     * The episode after {@code currentId} that has aired by {@code now}, skipping season 0
     * (specials). Null if the current one is the last, or isn't in the list.
     */
    public static Video after(List<Video> videos, String currentId, long now) {
        List<Video> sorted = new ArrayList<Video>();
        for (Video v : videos) if (v.season > 0) sorted.add(v);
        Collections.sort(sorted, new Comparator<Video>() {
            @Override public int compare(Video a, Video b) {
                return a.season != b.season ? Integer.compare(a.season, b.season) : Integer.compare(a.episode, b.episode);
            }
        });
        int at = -1;
        for (int i = 0; i < sorted.size(); i++) if (sorted.get(i).id.equals(currentId)) { at = i; break; }
        if (at < 0 || at + 1 >= sorted.size()) return null;
        Video n = sorted.get(at + 1);
        if (n.releasedMs > 0 && n.releasedMs > now) return null;
        return n;
    }
}
