package com.metaljay.stremiovoice;

import android.content.Context;
import android.content.SharedPreferences;

import com.metaljay.cw.Json;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The app's side of Continue Watching: the switches, the request file that tells the add-on's root
 * script to update the home screen's row, the private card index it keeps, and Remove.
 *
 * The root helper (cw.dex, run by the add-on's script) does the reading of other apps' history and
 * the writing of the home screen's row; this app never runs root. The switches are saved as text
 * ("1"/"0") because the script reads them with the same helper it uses for the other settings.
 */
final class ContinueWatching {

    private ContinueWatching() { }

    private static final String PREFS = "voice_search";
    static final String KEY_MASTER = "cw_master";
    /** The covered apps with a reader in this version (more arrive in later versions). */
    static final String[] COVERED = {"stremio", "nuvio", "smarttube", "tivimate", "wuplay"};

    static File dir(Context c) {
        File d = new File(c.getFilesDir(), "cw");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean masterOn(Context c) {
        return !"0".equals(prefs(c).getString(KEY_MASTER, null));
    }

    static void setMaster(Context c, boolean on) {
        prefs(c).edit().putString(KEY_MASTER, on ? "1" : "0").commit();
        requestUpdate(c, "switch");
    }

    /** The two update modes being compared: "a" = on sleep only, "b" = on sleep and a check each minute. */
    static void setMode(Context c, String mode) {
        prefs(c).edit().putString("cw_mode", mode).commit();
    }

    private static final String KEY_MIGRATED = "settings_v28";

    /**
     * 2.8's one-screen settings has no per-app switches, so an "off" saved by an earlier test build
     * would hide that app's cards for good. The first time this runs it removes them (the helper reads
     * a missing value as on) and, if it removed any, asks for the row to be redrawn. Safe to call often.
     */
    static void migrate(Context c) {
        SharedPreferences p = prefs(c);
        if ("1".equals(p.getString(KEY_MIGRATED, null))) return;
        SharedPreferences.Editor e = p.edit();
        java.util.List<String> stale = SettingsModel.staleAppOffKeys(p.getAll());
        for (String key : stale) e.remove(key);
        e.putString(KEY_MIGRATED, "1").commit();
        if (!stale.isEmpty() && masterOn(c)) requestUpdate(c, "switch");
    }

    /**
     * Asks the script to bring the home screen's row up to date. It does so when the home screen
     * isn't showing. A file in the shared folder, written the way the Alexa hand-off is.
     */
    static boolean requestUpdate(Context c, String reason) {
        return CwStatus.bridge(Updater.dir(c), "cw_request", reason);
    }

    /**
     * Tells the script whether the screen is on, so it never has to ask the system. Written when the
     * app starts (the script deletes the old file at boot) and on every change.
     */
    static boolean writeScreen(Context c, boolean on) {
        return CwStatus.bridge(Updater.dir(c), "screen", on ? "on" : "off");
    }

    /** The screen went off or on: see {@link CwStatus#screenChanged}. */
    static void screenChanged(Context c, boolean on) {
        CwStatus.screenChanged(Updater.dir(c), on, masterOn(c));
    }

    /** The helper's last status text, or null if it hasn't run. */
    static String statusText(Context c) {
        return read(new File(dir(c), "status"));
    }

    static String statusLine(Context c) {
        return CwStatus.line(masterOn(c), statusText(c));
    }

    /** What a card opens: its entry in the private index, or null (an old card the index no longer knows). */
    static Map<String, Object> lookup(Context c, String cardId) {
        String text = read(new File(dir(c), "cards.json"));
        if (text == null) return null;
        try {
            Map<String, Object> root = Json.map(Json.parse(text));
            Map<String, Object> cards = root == null ? null : Json.map(root.get("cards"));
            return cards == null ? null : Json.map(cards.get(cardId));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Remove: the title stays hidden until it is watched again. Saved here (the helper reads it),
     * then the script is asked to redraw the row.
     */
    static void remove(Context c, String cardId) {
        File f = new File(dir(c), "removed.json");
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        String text = read(f);
        if (text != null) {
            try {
                Map<String, Object> old = Json.map(Json.parse(text));
                if (old != null) m.putAll(old);
            } catch (RuntimeException ignored) {
                // a damaged list starts again
            }
        }
        m.put(cardId, Long.valueOf(System.currentTimeMillis()));
        try {
            File tmp = new File(f.getPath() + ".tmp");
            Files.write(tmp.toPath(), Json.write(m).getBytes(StandardCharsets.UTF_8));
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(f);
        } catch (IOException ignored) {
            return;
        }
        requestUpdate(c, "remove");
    }

    private static String read(File f) {
        try {
            return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : null;
        } catch (IOException e) {
            return null;
        }
    }
}
