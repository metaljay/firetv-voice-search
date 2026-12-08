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
    public static final String NONE = "none";      // nothing to draw from: the card keeps its web address

    /** Makes (or finds) the picture file for a title; null means "use the plain web address". */
    public interface Maker {
        String make(WatchItem it);

        /** Deletes every picture that no card in {@code picks} uses any more (all of them if it is empty). */
        void tidy(java.util.List<WatchItem> picks);
    }

    /** What to draw, given what was actually downloaded. */
    public static String plan(boolean hasLogo, boolean hasBackdrop, boolean hasPoster) {
        if (hasBackdrop) return hasLogo ? LOGO : TEXT;
        if (hasPoster) return POSTER;
        return NONE;
    }

    /** "S2 E5" for an episode, so a series card never looks like the film of the same name. Null for a film. */
    public static String label(WatchItem it) {
        return it.isSeries() && it.season > 0 && it.episode > 0 ? "S" + it.season + " E" + it.episode : null;
    }

    /** The picture's file name: the same inputs always give the same name, so a picture is made once. */
    public static String fileName(WatchItem it) {
        String sig = it.title + "\n" + label(it) + "\n" + it.logoUrl + "\n" + it.backdropUrl + "\n" + it.posterUrl + "\nv1";
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(sig.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("vs_");
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", d[i] & 0xff));
            return sb.append(".jpg").toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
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
