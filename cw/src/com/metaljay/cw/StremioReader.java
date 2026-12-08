package com.metaljay.cw;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Reads Stremio's saved state (shared_prefs/core.xml) into {@link WatchItem}s.
 *
 * Two entries matter: "library_recent" (every title opened recently, with how far in and when) and
 * "streams" (the stream last used for each episode or film). Every entry in library_recent says
 * removed=true on the owner's stick, so that flag is not used. The stream records hold the
 * addresses of add-ons and debrid services, which can include logins: they are copied only into
 * the add-on's own private index, never into anything the home screen sees, and never logged.
 */
public final class StremioReader {

    private StremioReader() { }

    private static final Pattern IMDB = Pattern.compile("^tt[0-9]+$");

    public static List<WatchItem> readFile(File core) throws IOException {
        return parse(new String(Files.readAllBytes(core.toPath()), StandardCharsets.UTF_8));
    }

    public static List<WatchItem> parse(String xml) throws IOException {
        String recent = null, streams = null;
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            javax.xml.parsers.DocumentBuilder db = f.newDocumentBuilder();
            db.setErrorHandler(null);   // otherwise a bad file is also printed to the log
            Document doc = db.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
            NodeList kids = doc.getDocumentElement().getChildNodes();
            for (int i = 0; i < kids.getLength(); i++) {
                Node n = kids.item(i);
                if (!(n instanceof Element)) continue;
                Element e = (Element) n;
                String name = e.getAttribute("name");
                if ("library_recent".equals(name)) recent = e.getTextContent();
                else if ("streams".equals(name)) streams = e.getTextContent();
            }
        } catch (Exception e) {
            throw new IOException("Stremio's saved state couldn't be read");
        }
        List<WatchItem> out = new ArrayList<WatchItem>();
        if (recent == null) return out;
        Map<String, Object> lr = Json.map(Json.parse(recent));
        Map<String, Object> items = lr == null ? null : Json.map(lr.get("items"));
        if (items == null) return out;

        Map<String, Map<String, Object>> byStream = new HashMap<String, Map<String, Object>>();
        if (streams != null) {
            Map<String, Object> st = Json.map(Json.parse(streams));
            List<Object> pairs = st == null ? null : Json.list(st.get("items"));
            if (pairs != null) {
                for (Object p : pairs) {
                    List<Object> pair = Json.list(p);
                    if (pair == null || pair.size() < 2) continue;
                    Map<String, Object> key = Json.map(pair.get(0)), val = Json.map(pair.get(1));
                    if (key == null || val == null) continue;
                    byStream.put(Json.str(key.get("metaId")) + "|" + Json.str(key.get("videoId")), val);
                }
            }
        }

        for (Map.Entry<String, Object> e : items.entrySet()) {
            Map<String, Object> m = Json.map(e.getValue());
            if (m == null) continue;
            Map<String, Object> state = Json.map(m.get("state"));
            if (state == null) continue;
            String last = Json.str(state.get("lastWatched"));
            if (last == null || last.isEmpty()) continue;
            long lastMs;
            try {
                lastMs = Instant.parse(last).toEpochMilli();
            } catch (RuntimeException ex) {
                continue;
            }
            String id = Json.str(m.get("_id"));
            if (id == null) id = e.getKey();
            WatchItem w = new WatchItem();
            w.app = WatchItem.STREMIO;
            w.itemId = id;
            w.type = Json.str(m.get("type"));
            w.title = Json.str(m.get("name"));
            if (w.title == null || w.title.isEmpty()) continue;
            w.positionMs = Json.num(state.get("timeOffset"), 0);
            w.durationMs = Json.num(state.get("duration"), 0);
            w.lastWatchedMs = lastMs;
            String vid = Json.str(state.get("video_id"));
            w.videoId = (vid == null || vid.isEmpty()) ? id : vid;
            if (w.isSeries()) parseEpisode(w, w.videoId);
            String poster = Json.str(m.get("poster"));
            w.posterUrl = https(poster);
            w.backdropUrl = backdrop(id);
            w.logoUrl = logo(id);
            w.launch.put("type", w.type);
            w.launch.put("metaId", id);
            w.launch.put("videoId", w.videoId);
            Map<String, Object> s = byStream.get(id + "|" + w.videoId);
            if (s != null) {
                w.launch.put("streamTransportUrl", s.get("streamTransportUrl"));
                w.launch.put("metaTransportUrl", s.get("metaTransportUrl"));
                w.launch.put("stream", s.get("stream"));
            }
            out.add(w);
        }
        return out;
    }

    /** "tt123:2:7" → season 2, episode 7. */
    static void parseEpisode(WatchItem w, String videoId) {
        String[] p = videoId.split(":");
        if (p.length >= 3) {
            try {
                w.season = Integer.parseInt(p[p.length - 2]);
                w.episode = Integer.parseInt(p[p.length - 1]);
            } catch (NumberFormatException ignored) {
                // an id in another style: no episode numbers
            }
        }
    }

    static String https(String u) {
        return u != null && u.startsWith("https://") ? u : null;
    }

    /** Stremio's own artwork service, 16:9, by IMDb id. */
    static String backdrop(String id) {
        return id != null && IMDB.matcher(id).matches()
                ? "https://images.metahub.space/background/medium/" + id + "/img" : null;
    }

    /** Stremio's own logo service (a transparent picture), by IMDb id. */
    static String logo(String id) {
        return id != null && IMDB.matcher(id).matches()
                ? "https://images.metahub.space/logo/medium/" + id + "/img" : null;
    }

    /** The streams record of one title, for tests and the index. */
    static Map<String, Object> launchFor(WatchItem w) {
        return new LinkedHashMap<String, Object>(w.launch);
    }
}
