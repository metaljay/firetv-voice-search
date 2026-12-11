package com.metaljay.cw;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * The decisions behind a card's picture, with no Android in them. The picture itself is drawn by
 * ArtComposer (on the stick) from whatever could be downloaded: the title's background art with its
 * logo on it (like Netflix's tiles), or the title in plain letters, or the portrait poster on a
 * blurred copy of itself.
 */
public final class Art {

    private Art() { }

    public static final String LOGO = "logo";      // background art + the title's logo
    public static final String TEXT = "text";      // background art + the title drawn in letters
    public static final String POSTER = "poster";  // poster on a blurred, darkened copy of itself
    public static final String PLAIN = "plain";    // the title in letters on a plain dark background (TiviMate: a channel with no logo)
    public static final String NONE = "none";      // nothing to draw from: the card keeps its web address

    /** Why a download gave nothing: it isn't there (404 or 410: final), or it went wrong (time-out, other error: try again later). */
    public static final String OK = "ok";
    public static final String MISSING = "missing";
    public static final String FAILED = "failed";

    /** A card's picture as found or made: where it is, and whether a download it could have used had failed. */
    public static final class Made {
        public final String path;          // the file the home screen is given
        public final boolean provisional;  // made without a download that failed: to be replaced when it works
        public final boolean tried;        // downloads were attempted this time (as opposed to finding the file already there)
        public Made(String path, boolean provisional, boolean tried) {
            this.path = path; this.provisional = provisional; this.tried = tried;
        }
    }

    /**
     * Makes (or finds) the picture file for a title; null means "use the plain web address".
     * {@code retry} says whether a provisional picture may be tried again now.
     */
    public interface Maker {
        Made make(WatchItem it, boolean retry);

        /** Deletes every picture that no card in {@code picks} uses any more (all of them if it is empty). */
        void tidy(java.util.List<WatchItem> picks);
    }

    /**
     * What to give a card when nothing at all could be drawn this time (no background, no poster).
     * With a provisional picture already made: keep it, and count this as a failed try so the retry stays
     * scheduled. With none: if a download failed (not "isn't there") the card keeps its web address for now
     * but the retry is remembered (a result with no path); if everything is simply missing, nothing to remember.
     */
    public static Made nothingDrawn(String provisionalPath, boolean anyDownloadFailed) {
        if (provisionalPath != null) return new Made(provisionalPath, true, true);
        if (anyDownloadFailed) return new Made(null, true, true);
        return null;
    }

    /** What to draw, given what was actually downloaded. */
    public static String plan(boolean hasLogo, boolean hasBackdrop, boolean hasPoster) {
        return plan(hasLogo, hasBackdrop, hasPoster, false);
    }

    /** As above; {@code plainOk}: with nothing downloaded, draw the title on a plain background instead of giving up. */
    public static String plan(boolean hasLogo, boolean hasBackdrop, boolean hasPoster, boolean plainOk) {
        if (hasBackdrop) return hasLogo ? LOGO : TEXT;
        if (hasPoster) return POSTER;
        return plainOk ? PLAIN : NONE;
    }

    /**
     * A picture is provisional when a download it could have used failed: the wide background, or
     * the logo when the background arrived. A picture that is missing for good (404, 410) is final.
     * @param backdrop what happened to the background download (OK, MISSING or FAILED)
     * @param logo what happened to the logo download, or null if it wasn't tried (no background)
     */
    public static boolean provisional(String backdrop, String logo) {
        if (FAILED.equals(backdrop)) return true;
        return OK.equals(backdrop) && FAILED.equals(logo);
    }

    /** "S2 E5" for an episode, so a series card never looks like the film of the same name. Null for a film. */
    public static String label(WatchItem it) {
        return it.isSeries() && it.season > 0 && it.episode > 0 ? "S" + it.season + " E" + it.episode : null;
    }

    /** What a picture is called, without the ending: the same inputs always give the same name, so a picture is made once. */
    public static String key(WatchItem it) {
        String sig = it.title + "\n" + label(it) + "\n" + it.logoUrl + "\n" + it.backdropUrl + "\n" + it.posterUrl + "\nv2";
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(sig.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("vs_");
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", d[i] & 0xff));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The final picture's file name. */
    public static String fileName(WatchItem it) {
        return key(it) + ".jpg";
    }

    /** The provisional picture's file name. A different name gives the card a different reference, so the row is rewritten when the final one replaces it. */
    public static String provisionalName(WatchItem it) {
        return key(it) + "_tmp.jpg";
    }

    /** Seconds to wait before the next try after the n-th failure in a row: 2 min, 10 min, 1 h, 6 h, then daily. */
    public static long retryDelaySeconds(int failures) {
        switch (failures) {
            case 0: case 1: return 120;
            case 2: return 600;
            case 3: return 3600;
            case 4: return 21600;
            default: return 86400;
        }
    }

    /**
     * When provisional pictures are to be tried again (files/cw/art.json): per picture, how many tries
     * have failed and when the next one is allowed. A damaged file is the same as none: every provisional
     * picture is then tried at the next run.
     */
    public static final class Retries {
        private final java.util.Map<String, long[]> byKey = new java.util.LinkedHashMap<String, long[]>();   // key -> {failures, next try (ms)}

        public static Retries parse(String text) {
            Retries r = new Retries();
            if (text == null) return r;
            try {
                java.util.Map<String, Object> m = Json.map(Json.parse(text));
                if (m == null) return r;
                for (java.util.Map.Entry<String, Object> en : m.entrySet()) {
                    java.util.Map<String, Object> v = Json.map(en.getValue());
                    if (v == null) continue;
                    r.byKey.put(en.getKey(), new long[] {Json.num(v.get("n"), 0), Json.num(v.get("at"), 0)});
                }
            } catch (RuntimeException ex) {
                return new Retries();
            }
            return r;
        }

        public String toJson() {
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();
            for (java.util.Map.Entry<String, long[]> en : byKey.entrySet()) {
                java.util.Map<String, Object> v = new java.util.LinkedHashMap<String, Object>();
                v.put("n", Long.valueOf(en.getValue()[0]));
                v.put("at", Long.valueOf(en.getValue()[1]));
                m.put(en.getKey(), v);
            }
            return Json.write(m);
        }

        /** May this picture be tried again now? (Yes when it has never failed, or its wait is over.) */
        public boolean due(String key, long now) {
            long[] v = byKey.get(key);
            return v == null || now >= v[1];
        }

        /** A try failed (or only gave a provisional picture): note it and set the wait. */
        public void failed(String key, long now) {
            long[] v = byKey.get(key);
            int n = v == null ? 1 : (int) Math.min(v[0] + 1, 100);
            byKey.put(key, new long[] {n, now + retryDelaySeconds(n) * 1000L});
        }

        /** The picture is final: nothing more to remember. */
        public void done(String key) { byKey.remove(key); }

        /** Forgets every picture not in {@code keep} (a card that has gone). */
        public void keepOnly(java.util.Set<String> keep) { byKey.keySet().retainAll(keep); }

        /** Seconds until the earliest try among {@code keys}, at least 1; 0 if there is none. */
        public long nextSeconds(java.util.Set<String> keys, long now) {
            long best = -1;
            for (String k : keys) {
                long[] v = byKey.get(k);
                if (v == null) continue;
                long left = Math.max(1, (v[1] - now + 999) / 1000);
                if (best < 0 || left < best) best = left;
            }
            return best < 0 ? 0 : best;
        }
    }

    /** Title text split into at most two lines of about {@code max} letters, at spaces. */
    public static java.util.List<String> wrap(String title, int max) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        String rest = title == null ? "" : title.trim();
        while (!rest.isEmpty() && out.size() < 2) {
            if (rest.length() <= max || out.size() == 1) {
                out.add(rest.length() > max ? rest.substring(0, Math.max(1, max - 1)).trim() + "…" : rest);
                rest = "";
                break;
            }
            int cut = rest.lastIndexOf(' ', max);
            if (cut <= 0) cut = max;
            out.add(rest.substring(0, cut).trim());
            rest = rest.substring(cut).trim();
        }
        return out;
    }
}
