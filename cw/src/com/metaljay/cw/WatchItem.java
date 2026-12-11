package com.metaljay.cw;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One title someone has been watching, in the same shape whichever app it came from. A reader
 * turns an app's saved history into these; the picker chooses among them; the writer turns the
 * chosen ones into home-screen cards.
 */
public final class WatchItem {

    /** App codes: used in prefs ("stremio"), the card index and the removed list. */
    public static final String STREMIO = "stremio";
    public static final String NUVIO = "nuvio";
    public static final String SMARTTUBE = "smarttube";
    public static final String TIVIMATE = "tivimate";
    public static final String WUPLAY = "wuplay";

    public String app;
    /** The app's own id for the title (an IMDb id for Stremio). */
    public String itemId;
    /** "movie", "series", "channel", "video" … */
    public String type;
    public String title;
    /** What to resume: the episode id for a series, the title id for a film. */
    public String videoId;
    public int season;
    public int episode;
    public String episodeTitle;
    public long positionMs;
    public long durationMs;
    public long lastWatchedMs;
    /** https only; the writer ignores anything else. */
    public String posterUrl;
    public String backdropUrl;
    /** The title's logo (a transparent picture), https only; drawn onto the card picture. */
    public String logoUrl;
    /** The finished card picture made by Voice Search on the stick (an absolute file path), or null. */
    public String art;
    public int year;
    /** For a finished episode: what comes next. Null if there is nothing after it. */
    public WatchItem next;
    /** How much watched counts as finished (Stremio 95%, Nuvio 90%). */
    public double finishAt = 0.95;
    /** True if the card may be drawn as the title on a plain background when there is no picture at all (TiviMate). */
    public boolean plainArt;
    /** True for the card that stands for "the next episode" (position 0). */
    public boolean nextUp;
    /** True when the next episode could not be looked up (offline), so the finished one is shown instead. */
    public boolean nextUnknown;
    /** What the app needs to open this title at press time (private; goes only into the app's own index). */
    public Map<String, Object> launch = new LinkedHashMap<String, Object>();

    public boolean isSeries() { return "series".equals(type); }

    public double fraction() {
        return durationMs > 0 ? (double) positionMs / (double) durationMs : 0;
    }

    /** Watched to {@link #finishAt} or more. */
    public boolean finished() { return durationMs > 0 && fraction() >= finishAt; }

    /** The same title in every version: the opaque id used in cards, the index and the removed list. */
    public String cardId() { return cardId(app, itemId); }

    public static String cardId(String app, String itemId) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] h = md.digest((app + "|" + itemId).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) sb.append(String.format("%02x", h[i] & 0xFF));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public WatchItem copy() {
        WatchItem c = new WatchItem();
        c.app = app; c.itemId = itemId; c.type = type; c.title = title; c.videoId = videoId;
        c.season = season; c.episode = episode; c.episodeTitle = episodeTitle;
        c.positionMs = positionMs; c.durationMs = durationMs; c.lastWatchedMs = lastWatchedMs;
        c.posterUrl = posterUrl; c.backdropUrl = backdropUrl; c.logoUrl = logoUrl; c.art = art; c.year = year;
        c.finishAt = finishAt; c.plainArt = plainArt;
        c.next = next; c.nextUp = nextUp; c.nextUnknown = nextUnknown;
        c.launch = new LinkedHashMap<String, Object>(launch);
        return c;
    }
}
