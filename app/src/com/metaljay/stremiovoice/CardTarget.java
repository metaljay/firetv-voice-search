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
        return null;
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
