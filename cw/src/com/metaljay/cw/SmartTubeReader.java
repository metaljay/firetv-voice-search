package com.metaljay.cw;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Reads SmartTube's saved video positions (files/app_prefs/&lt;account&gt;_state_updater_data) into
 * {@link WatchItem}s. The file is plain text: records split by "&amp;si;", each a video part, then
 * "&amp;sf;position&amp;sf;duration&amp;sf;speed" (milliseconds). The video part's fields are split by
 * "&amp;vi;" ("null" means empty): [2] the title, [3] the 11-character YouTube id.
 *
 * There is no date per video: the file is taken to be oldest first, and the newest video that is
 * started but not finished gets the file's own modification time. Only that one video is offered
 * (at most one SmartTube card). The account name is in the file's name only, so it is never kept:
 * this class sees the folder, picks the newest matching file and never reports its name.
 */
public final class SmartTubeReader {

    private SmartTubeReader() { }

    public static final String SUFFIX = "_state_updater_data";
    private static final Pattern VIDEO_ID = Pattern.compile("^[A-Za-z0-9_-]{11}$");
    private static final long MAX_FILE = 20L * 1024 * 1024;

    /** The most recently modified state file in the folder (never a link), or null. */
    public static File newest(File dir) {
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) return null;
        File best = null;
        for (File f : files) {
            if (!f.getName().endsWith(SUFFIX) || !f.isFile() || Files.isSymbolicLink(f.toPath())) continue;
            if (best == null || f.lastModified() > best.lastModified()) best = f;
        }
        return best;
    }

    public static List<WatchItem> readDir(File dir) throws IOException {
        File f = newest(dir);
        List<WatchItem> out = new ArrayList<WatchItem>();
        if (f == null) return out;
        if (f.length() > MAX_FILE) throw new IOException("too big");
        return parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), f.lastModified());
    }

    public static List<WatchItem> parse(String text, long modifiedMs) {
        List<WatchItem> out = new ArrayList<WatchItem>();
        String[] records = text.split("&si;");
        for (int i = records.length - 1; i >= 0; i--) {   // newest (last) first
            WatchItem w = record(records[i]);
            if (w == null) continue;
            w.lastWatchedMs = modifiedMs;
            out.add(w);
            break;   // one card at most
        }
        return out;
    }

    static WatchItem record(String rec) {
        String[] p = rec.split("&sf;", -1);
        if (p.length < 3) return null;
        long pos, dur;
        try {
            pos = Long.parseLong(p[1].trim());
            dur = Long.parseLong(p[2].trim());
        } catch (NumberFormatException e) {
            return null;
        }
        if (pos <= 0 || dur <= 0 || pos >= dur * 0.95) return null;   // not started, or finished
        String[] f = p[0].split("&vi;", -1);
        // Only the known field counts: taking any 11-character field would let an 11-letter one-word title
        // become the id. If a SmartTube update moves the field, its cards stop (nothing else is affected).
        if (f.length <= 3 || !VIDEO_ID.matcher(f[3]).matches()) return null;
        String id = f[3];
        // A video resumed from elsewhere (a link, our card) is saved with field 2 empty and the title
        // only in field 17, so look there too
        String title = f.length > 2 ? f[2].trim() : "";
        if ((title.isEmpty() || title.equals("null")) && f.length > 17) title = f[17].trim();
        if (title.isEmpty() || title.equals("null")) return null;
        WatchItem w = new WatchItem();
        w.app = WatchItem.SMARTTUBE;
        w.itemId = id;
        w.type = "video";
        w.title = title;
        w.videoId = id;
        w.positionMs = pos;
        w.durationMs = dur;
        w.backdropUrl = "https://i.ytimg.com/vi/" + id + "/maxresdefault.jpg";
        w.posterUrl = "https://i.ytimg.com/vi/" + id + "/hqdefault.jpg";   // the fallback if there is no widescreen picture
        w.plainArt = true;
        return w;
    }
}
