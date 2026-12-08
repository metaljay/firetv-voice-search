package com.metaljay.cw;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Episode lists from Stremio's own catalogue (Cinemeta), for "next episode". Short time-outs, and
 * answers kept for 12 hours in one small file, so a slow or absent network costs seconds, not minutes.
 * Only the title's public IMDb id is sent. Never logs the address.
 */
public final class Cinemeta implements Engine.Meta {

    static final String BASE = "https://v3-cinemeta.strem.io/meta/series/";
    static final int CONNECT_MS = 3000;
    static final int READ_MS = 4000;
    static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final Pattern IMDB = Pattern.compile("^tt[0-9]+$");

    private final File cacheFile;
    private final long now;
    private final NextCache cache;
    private boolean dirty;

    public Cinemeta(File cacheFile, long now) {
        this.cacheFile = cacheFile;
        this.now = now;
        String text = null;
        try {
            if (cacheFile.isFile()) text = new String(Files.readAllBytes(cacheFile.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            text = null;
        }
        this.cache = new NextCache(text);
    }

    @Override
    public List<NextEpisode.Video> videos(String itemId) throws IOException {
        if (!IMDB.matcher(itemId).matches()) throw new IOException("not a catalogue id");
        List<Object> cached = cache.get(itemId, now);
        if (cached != null) return NextEpisode.parseVideos(cached);
        HttpURLConnection c = (HttpURLConnection) java.net.URI.create(BASE + itemId + ".json").toURL().openConnection();
        c.setConnectTimeout(CONNECT_MS);
        c.setReadTimeout(READ_MS);
        c.setRequestProperty("Accept", "application/json");
        try {
            if (c.getResponseCode() != 200) throw new IOException("catalogue answered " + c.getResponseCode());
            byte[] body = read(c.getInputStream());
            Map<String, Object> root = Json.map(Json.parse(new String(body, StandardCharsets.UTF_8)));
            Map<String, Object> meta = root == null ? null : Json.map(root.get("meta"));
            List<Object> vids = meta == null ? null : Json.list(meta.get("videos"));
            if (vids == null) throw new IOException("no episode list");
            List<Object> slim = NextCache.slim(vids);
            cache.put(itemId, slim, now);
            dirty = true;
            return NextEpisode.parseVideos(slim);
        } catch (RuntimeException e) {
            throw new IOException("catalogue answer unreadable");
        } finally {
            c.disconnect();
        }
    }

    private static byte[] read(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BYTES) throw new IOException("too large");
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    /** Writes the cache back if anything was fetched. */
    public void save() {
        if (!dirty) return;
        try {
            Runner.writeAtomic(cacheFile, cache.toJson());
        } catch (IOException ignored) {
            // a cache that can't be written costs only a second lookup next time
        }
    }
}
