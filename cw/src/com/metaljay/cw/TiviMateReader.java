package com.metaljay.cw;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Reads what TiviMate last played (its database, databases/TvPlayer.db) into {@link WatchItem}s.
 * The choosing is here and has no Android in it: the database is reached through {@link Db}, which
 * the stick fills with a thin read-only SQLite wrapper and the tests fill with a made-up one.
 *
 * Privacy rule: the only SQL that ever runs is the four fixed statements below. They name their
 * columns, and none of them touches the table that holds the owner's list logins (nor any column
 * with an address in it, apart from the picture columns). {@link #allowed} refuses anything else,
 * and the tests check the statements' text.
 *
 * What it gives (the picker then allows TiviMate one card in all):
 * <ul>
 * <li>the most recently turned-on channel that is visible, not blocked and not deleted;</li>
 * <li>each recently opened film and series that has a saved position (a card if partly watched).</li>
 * </ul>
 */
public final class TiviMateReader {

    private TiviMateReader() { }

    public static final String CHANNELS =
            "SELECT id, name, custom_name, logo, last_turn_on_time, is_visible, is_blocked, deleted_time "
            + "FROM channels WHERE last_turn_on_time > 0 ORDER BY last_turn_on_time DESC LIMIT 30";
    public static final String MOVIES =
            "SELECT id, name, image, last_turn_on_time, last_played_position_ms, duration_ms, deleted_time "
            + "FROM movies WHERE last_turn_on_time > 0 ORDER BY last_turn_on_time DESC LIMIT 10";
    public static final String SERIES =
            "SELECT id, name, image, last_turn_on_time, last_episode_xc_id, deleted_time "
            + "FROM series WHERE last_turn_on_time > 0 ORDER BY last_turn_on_time DESC LIMIT 10";
    public static final String EPISODE =
            "SELECT position_ms, duration_ms FROM episode_last_played_positions WHERE series_id = ? AND episode_xc_id = ?";

    /** The database, read only. Rows come back as column name to Long, Double, String or null. */
    public interface Db {
        List<Map<String, Object>> query(String sql, String[] args) throws Exception;
    }

    /**
     * May the database be opened? Only if its two journal files already exist (TiviMate has it open).
     * Opening a write-ahead database without them would make root create them, with the wrong owner
     * and label, in another app's folder; so then TiviMate is skipped for this run. Any of the three
     * being a link is refused too: SQLite writes its lock data into -shm even when reading, and root
     * must never write through a link into some other file.
     */
    public static boolean canOpen(java.io.File db) {
        java.io.File[] fs = { db, new java.io.File(db.getPath() + "-wal"), new java.io.File(db.getPath() + "-shm") };
        for (java.io.File f : fs) {
            if (java.nio.file.Files.isSymbolicLink(f.toPath()) || !f.isFile()) return false;
        }
        return true;
    }

    /** Is this one of the fixed statements? The Android side refuses everything else. */
    public static boolean allowed(String sql) {
        return CHANNELS.equals(sql) || MOVIES.equals(sql) || SERIES.equals(sql) || EPISODE.equals(sql);
    }

    /**
     * @return the candidates (empty if the database has none or can't be read). Each table is read on
     *         its own: one that is missing or changed (an older or newer TiviMate) does not stop the others.
     */
    public static List<WatchItem> read(Db db) {
        List<WatchItem> out = new ArrayList<WatchItem>();
        try {
            WatchItem ch = channel(db.query(CHANNELS, new String[0]));
            if (ch != null) out.add(ch);
        } catch (Exception e) {
            // no channels this time
        }
        try {
            for (Map<String, Object> r : db.query(MOVIES, new String[0])) {
                WatchItem w = movie(r);
                if (w != null) out.add(w);
            }
        } catch (Exception e) {
            // no films
        }
        try {
            for (Map<String, Object> r : db.query(SERIES, new String[0])) {
                WatchItem w = series(r, db);
                if (w != null) out.add(w);
            }
        } catch (Exception e) {
            // no series
        }
        return out;
    }

    /** The most recently turned-on channel that may be shown, or null. */
    static WatchItem channel(List<Map<String, Object>> rows) {
        WatchItem best = null;
        for (Map<String, Object> r : rows) {
            long last = num(r.get("last_turn_on_time"));
            if (last <= 0 || (best != null && last <= best.lastWatchedMs)) continue;
            if (r.get("is_visible") != null && num(r.get("is_visible")) == 0) continue;   // hidden (a missing value counts as visible)
            if (num(r.get("is_blocked")) != 0) continue;
            if (num(r.get("deleted_time")) > 0) continue;
            String title = text(r.get("custom_name"));
            if (title == null) title = text(r.get("name"));
            String id = text(r.get("id"));
            if (title == null || id == null) continue;
            WatchItem w = base("channel", "ch:" + id, title, last);
            w.posterUrl = web(text(r.get("logo")));
            best = w;
        }
        return best;
    }

    static WatchItem movie(Map<String, Object> r) {
        long last = num(r.get("last_turn_on_time"));
        String id = text(r.get("id")), title = text(r.get("name"));
        if (last <= 0 || id == null || title == null || num(r.get("deleted_time")) > 0) return null;
        WatchItem w = base("movie", "movie:" + id, title, last);
        w.videoId = w.itemId;
        w.positionMs = num(r.get("last_played_position_ms"));
        w.durationMs = num(r.get("duration_ms"));
        w.posterUrl = web(text(r.get("image")));
        return w;
    }

    static WatchItem series(Map<String, Object> r, Db db) {
        long last = num(r.get("last_turn_on_time"));
        String id = text(r.get("id")), title = text(r.get("name")), ep = text(r.get("last_episode_xc_id"));
        if (last <= 0 || id == null || title == null || ep == null || num(r.get("deleted_time")) > 0) return null;
        List<Map<String, Object>> pos;
        try {
            pos = db.query(EPISODE, new String[] {id, ep});
        } catch (Exception e) {
            return null;
        }
        if (pos.isEmpty()) return null;
        WatchItem w = base("series", "series:" + id, title, last);
        w.videoId = ep;
        w.positionMs = num(pos.get(0).get("position_ms"));
        w.durationMs = num(pos.get(0).get("duration_ms"));
        w.posterUrl = web(text(r.get("image")));
        return w;
    }

    private static WatchItem base(String type, String itemId, String title, long last) {
        WatchItem w = new WatchItem();
        w.app = WatchItem.TIVIMATE;
        w.itemId = itemId;
        w.type = type;
        w.title = title;
        w.lastWatchedMs = last;
        w.plainArt = true;   // no picture at all: the title in letters
        return w;
    }

    /** An http or https address (TiviMate's pictures come from any host); the picture is drawn on the stick, never handed to Amazon as it is. */
    static String web(String u) {
        return u != null && (u.startsWith("https://") || u.startsWith("http://")) ? u : null;
    }

    private static String text(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o).trim();
        return s.isEmpty() ? null : s;
    }

    private static long num(Object o) {
        if (o instanceof Number) return ((Number) o).longValue();
        if (o instanceof String) {
            try {
                return Long.parseLong(((String) o).trim());
            } catch (NumberFormatException e) {
                return 0;
            }
        }
        return 0;
    }
}
