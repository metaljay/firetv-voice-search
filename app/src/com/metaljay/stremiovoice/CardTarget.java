package com.metaljay.stremiovoice;

import com.metaljay.cw.Json;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.zip.Deflater;

/**
 * What a Continue Watching card opens when pressed. The card itself carries only an opaque id; the
 * helper keeps what to open in a private index, and this works out the link from the index entry at
 * press time, so the right episode and the last-used stream are used even if the card on screen is
 * a version behind. Pure Java (no Android classes), so it runs in the plain-Java tests.
 *
 * Nuvio: its title link (nuvio://movie|series/&lt;imdb id&gt;), started the way Voice Search's own results
 * screen starts it (see {@link #freshStart}). TiviMate: no link exists, the app is just opened.
 *
 * WuPlay: its title link. SmartTube: the video's YouTube address with t= (resume), sent to SmartTube.
 *
 * Stremio: its player link with the last-used stream (Stremio carries on from where it was, as it
 * does from its own Continue Watching), else the title's page.
 */
public final class CardTarget {

    private CardTarget() { }

    /** A link to start, or null if there is nothing known to open. */
    public static String link(Map<String, Object> entry) {
        if (entry == null) return null;
        String app = Json.str(entry.get("app"));
        if ("stremio".equals(app)) return stremio(entry);
        if ("nuvio".equals(app)) return nuvio(entry);
        if ("wuplay".equals(app)) return wuplay(entry);
        if ("smarttube".equals(app)) return smartTube(entry);
        return null;
    }

    /** TiviMate has no deep link: a card for it only opens the app. */
    public static boolean openOnly(Map<String, Object> entry) {
        return entry != null && "tivimate".equals(Json.str(entry.get("app")));
    }

    /** The app a link must go to, or null to let Android choose (Stremio's own links, as before). */
    public static String packageFor(Map<String, Object> entry) {
        if (entry == null) return null;
        String app = Json.str(entry.get("app"));
        if ("stremio".equals(app)) return null;
        Targets.Target t = Targets.byId(app);
        return t == null ? null : t.packageName;
    }

    /** Start the app on a fresh task (Nuvio keeps showing the title it was on otherwise): the same rule as the results screen. */
    public static boolean freshStart(Map<String, Object> entry) {
        if (entry == null) return false;
        Targets.Target t = Targets.byId(Json.str(entry.get("app")));
        return t != null && Targets.freshStartForTitle(t);
    }

    /** WuPlay's own title link, as the results screen uses. */
    static String wuplay(Map<String, Object> entry) {
        String id = Json.str(entry.get("itemId"));
        if (id == null || id.isEmpty()) return null;
        return Targets.titleLink(Targets.WUPLAY, "series".equals(Json.str(entry.get("type"))) ? "series" : "movie", id);
    }

    /** The YouTube address of the video, from where it was left (sent to SmartTube itself). */
    static String smartTube(Map<String, Object> entry) {
        String id = Json.str(entry.get("itemId"));
        if (id == null || !id.matches("[A-Za-z0-9_-]{11}")) return null;
        long secs = Math.max(0, Json.num(entry.get("positionMs"), 0) / 1000);
        return "https://www.youtube.com/watch?v=" + id + "&t=" + secs + "s";
    }

    static String nuvio(Map<String, Object> entry) {
        String id = Json.str(entry.get("itemId"));
        if (id == null || id.isEmpty()) return null;
        // the same link the results screen uses; the owner is testing whether nuvio://detail/{type}/{id} is better
        return Targets.titleLink(Targets.NUVIO, "series".equals(Json.str(entry.get("type"))) ? "series" : "movie", id);
    }

    static String stremio(Map<String, Object> entry) {
        String type = Json.str(entry.get("type"));
        String id = Json.str(entry.get("itemId"));
        String video = Json.str(entry.get("videoId"));
        if (type == null || id == null) return null;
        Map<String, Object> launch = Json.map(entry.get("launch"));
        boolean nextUp = Boolean.TRUE.equals(entry.get("nextUp"));
        if (!nextUp && launch != null) {
            Map<String, Object> stream = Json.map(launch.get("stream"));
            String st = Json.str(launch.get("streamTransportUrl"));
            String mt = Json.str(launch.get("metaTransportUrl"));
            if (stream != null && video != null) {
                return "stremio:///player/" + enc(encodeStream(stream)) + "/" + enc(st == null ? "" : st) + "/"
                        + enc(mt == null ? "" : mt) + "/" + enc(type) + "/" + enc(id) + "/" + enc(video);
            }
        }
        return detail(type, id, "series".equals(type) ? video : null);
    }

    static String detail(String type, String id, String video) {
        String base = "stremio:///detail/" + enc(type) + "/" + enc(id);
        return video == null || video.equals(id) ? base : base + "/" + enc(video);
    }

    /** Stremio's own form of a stream inside its player link: the stream as JSON, deflated (zlib), then base64. */
    static String encodeStream(Map<String, Object> stream) {
        byte[] json = Json.write(stream).getBytes(StandardCharsets.UTF_8);
        Deflater d = new Deflater(Deflater.BEST_SPEED);
        d.setInput(json);
        d.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        while (!d.finished()) out.write(buf, 0, d.deflate(buf));
        d.end();
        return java.util.Base64.getEncoder().encodeToString(out.toByteArray());
    }

    /** Percent-encoding like JavaScript's encodeURIComponent. */
    static String enc(String s) {
        StringBuilder sb = new StringBuilder();
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xFF;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || "-_.!~*'()".indexOf(c) >= 0) sb.append((char) c);
            else sb.append('%').append(String.format("%02X", c));
        }
        return sb.toString();
    }
}
