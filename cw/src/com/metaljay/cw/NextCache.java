package com.metaljay.cw;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Episode lists kept for a while so the catalogue isn't asked every time. One file, written by the helper. */
public final class NextCache {

    public static final long MAX_AGE_MS = 12L * 60 * 60 * 1000;

    private final Map<String, Object> data;

    public NextCache(String json) {
        Map<String, Object> m = null;
        try {
            if (json != null && !json.isEmpty()) m = Json.map(Json.parse(json));
        } catch (RuntimeException e) {
            m = null;
        }
        data = m == null ? new LinkedHashMap<String, Object>() : m;
    }

    /** The cached list, or null if there is none or it is older than {@link #MAX_AGE_MS}. */
    public List<Object> get(String itemId, long now) {
        Map<String, Object> e = Json.map(data.get(itemId));
        if (e == null) return null;
        long at = Json.num(e.get("at"), 0);
        if (now - at > MAX_AGE_MS || at > now) return null;
        return Json.list(e.get("videos"));
    }

    public void put(String itemId, List<Object> videos, long now) {
        Map<String, Object> e = new LinkedHashMap<String, Object>();
        e.put("at", Long.valueOf(now));
        e.put("videos", videos);
        data.put(itemId, e);
        // keep it small: forget the oldest entries beyond 30 titles
        while (data.size() > 30) data.remove(data.keySet().iterator().next());
    }

    public String toJson() { return Json.write(data); }

    /** Keeps only the fields the next-episode search uses, so the cache stays small. */
    public static List<Object> slim(List<Object> videos) {
        List<Object> out = new ArrayList<Object>();
        if (videos == null) return out;
        for (Object o : videos) {
            Map<String, Object> m = Json.map(o);
            if (m == null) continue;
            Map<String, Object> s = new LinkedHashMap<String, Object>();
            s.put("id", m.get("id"));
            s.put("season", m.get("season"));
            s.put("episode", m.containsKey("episode") ? m.get("episode") : m.get("number"));
            s.put("title", m.containsKey("title") ? m.get("title") : m.get("name"));
            s.put("released", m.get("released"));
            out.add(s);
        }
        return out;
    }

    static IOException none() { return new IOException("no list"); }
}
