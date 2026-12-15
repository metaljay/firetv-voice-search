package com.metaljay.stremiovoice;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The decisions behind the one-screen settings, kept apart from the screen so the plain-Java tests
 * can check them: which tiles show and which one is picked, how they sit in rows, which saved
 * switches the new version clears, the always-on "say the app's name", and when "Update ready" shows.
 * No Android classes.
 */
public final class SettingsModel {

    private SettingsModel() { }

    /** One app tile on the settings screen. */
    public static final class Tile {
        public final Targets.Target target;
        public final boolean selected;

        Tile(Targets.Target target, boolean selected) {
            this.target = target;
            this.selected = selected;
        }
    }

    /** The most tiles in one line; the lines are kept the same length where they can be (see {@link #rowSizes}). */
    public static final int TILES_PER_ROW = 3;

    /** Saved Continue Watching per-app switches from 2.8.0's earlier test builds start with this. */
    public static final String CW_APP_PREFIX = "cw_app_";

    /**
     * The packages that count as there: installed AND switched on. A disabled app (for example one
     * hidden with {@code pm disable-user}) is treated exactly like a missing one, so it gets no tile and is
     * never the default or a "... on <app>" target. Re-enable it and it counts again.
     *
     * @param enabledByPackage every package found on the stick, mapped to whether it is enabled
     */
    public static Set<String> usablePackages(Map<String, Boolean> enabledByPackage) {
        Set<String> out = new HashSet<>();
        if (enabledByPackage == null) return out;
        for (Map.Entry<String, Boolean> e : enabledByPackage.entrySet()) {
            if (e.getKey() != null && Boolean.TRUE.equals(e.getValue())) out.add(e.getKey());
        }
        return out;
    }

    /**
     * The tiles: every supported app that is installed, in the fixed order of {@link Targets#ALL},
     * then Amazon search, which is always there (it is part of the stick). The one the voice button
     * would search in is marked. A saved choice that isn't installed any more falls back as it does
     * for a real search ({@link Targets#choose}).
     */
    public static List<Tile> tiles(String savedId, Collection<String> installedPackages) {
        Set<String> have = new HashSet<>(installedPackages);
        have.add(Targets.AMAZON.packageName);
        Targets.Target picked = Targets.choose(savedId, have);
        List<Tile> out = new ArrayList<>();
        for (Targets.Target t : Targets.ALL) {
            if (!have.contains(t.packageName)) continue;
            out.add(new Tile(t, t == picked));
        }
        return out;
    }

    /**
     * How many tiles go in each line: as few lines as {@link #TILES_PER_ROW} allows, and the lines
     * as even as possible (four tiles are 2 + 2, not 3 + 1; five are 3 + 2).
     */
    public static int[] rowSizes(int count) {
        if (count <= 0) return new int[0];
        int rows = (count + TILES_PER_ROW - 1) / TILES_PER_ROW;
        int[] sizes = new int[rows];
        int left = count;
        for (int i = 0; i < rows; i++) {
            sizes[i] = (left + (rows - i) - 1) / (rows - i);
            left -= sizes[i];
        }
        return sizes;
    }

    /**
     * "Say the app's name" is always on: the saved value, whatever it is, is ignored, so nobody is
     * left with a switch they can no longer see.
     */
    public static boolean appNamesOn(String savedValue) {
        return true;
    }

    /**
     * The saved per-app Continue Watching switches that are off: the new version clears them once, so
     * no app stays hidden for good (the helper treats a missing value as on). Values of any type are
     * read safely; a value that isn't "0" is not an off switch and is left.
     */
    public static List<String> staleAppOffKeys(Map<String, ?> prefs) {
        List<String> out = new ArrayList<>();
        if (prefs == null) return out;
        for (Map.Entry<String, ?> e : prefs.entrySet()) {
            String key = e.getKey();
            if (key != null && key.startsWith(CW_APP_PREFIX) && "0".equals(String.valueOf(e.getValue()))) {
                out.add(key);
            }
        }
        return out;
    }

    /** The marker 2.8's one-time cleanup leaves once it has run. */
    public static final String MIGRATED_KEY = "settings_v28";

    /**
     * What 2.8's one-time cleanup removes: the stale per-app "off" values, but only while the marker
     * is not set. Once the marker is set a per-app switch saved on the Continue Watching page (2.9.1)
     * is kept.
     */
    public static List<String> migrationClears(Map<String, ?> prefs) {
        if (prefs != null && "1".equals(String.valueOf(prefs.get(MIGRATED_KEY)))) return new ArrayList<>();
        return staleAppOffKeys(prefs);
    }

    /** Whether the update check switch reads "On": anything but Off, so a saved Daily or Monthly is on. */
    public static boolean checksOn(String savedFrequency) {
        return !UpdateSchedule.OFF.equals(UpdateSchedule.normalise(savedFrequency));
    }

    /**
     * What a press of the switch saves. On gives Weekly, Off gives Off. A saved Daily or Monthly is
     * only replaced when the switch is pressed (so it is kept until then).
     */
    public static String frequencyForSwitch(boolean on) {
        return on ? UpdateSchedule.WEEKLY : UpdateSchedule.OFF;
    }

    /**
     * Whether the settings screen shows the "Update ready" button: a newer version is waiting
     * (and wasn't skipped), or one is installed and needs a restart.
     */
    public static boolean updateButtonShows(boolean offerWaiting, boolean offerSkipped, boolean needsRestart) {
        return needsRestart || (offerWaiting && !offerSkipped);
    }

    // ----- the Continue Watching page: how many cards, how old a title may be, which apps -----

    /** Saved as text like the other Continue Watching settings, so the add-on's helper reads them the same way. */
    public static final String CW_MAX_KEY = "cw_max";
    public static final String CW_DAYS_KEY = "cw_days";
    /** The card counts the page offers, in the order a press goes through them. */
    public static final int[] CW_MAX_CHOICES = {1, 2, 3, 4, 5, 6};
    /** The ages (days since last watched) the page offers, in the order a press goes through them. */
    public static final int[] CW_DAYS_CHOICES = {3, 7, 14, 30};

    /** How many cards: the saved "1" to "6", else 3 (missing or not understood). */
    public static int cwMax(String saved) {
        for (int n : CW_MAX_CHOICES) if (String.valueOf(n).equals(saved)) return n;
        return 3;
    }

    /** What a press saves next: one more card, and round from 6 to 1. */
    public static int cwMaxNext(int current) {
        return cycle(CW_MAX_CHOICES, cwMax(String.valueOf(current)));
    }

    /** How many days a title may go unwatched before it is hidden: the saved 3, 7, 14 or 30, else 30. */
    public static int cwDays(String saved) {
        for (int n : CW_DAYS_CHOICES) if (String.valueOf(n).equals(saved)) return n;
        return 30;
    }

    /** What a press saves next: 3, 7, 14, 30, then round to 3. */
    public static int cwDaysNext(int current) {
        return cycle(CW_DAYS_CHOICES, cwDays(String.valueOf(current)));
    }

    private static int cycle(int[] choices, int current) {
        for (int i = 0; i < choices.length; i++) if (choices[i] == current) return choices[(i + 1) % choices.length];
        return choices[0];
    }

    /**
     * The apps the page lists a switch for: the covered apps that are installed (and enabled), in the
     * order of {@code covered} (the app codes, which are the target ids). Apps that aren't there get no switch.
     */
    public static List<Targets.Target> cwApps(String[] covered, Collection<String> installedPackages) {
        Set<String> have = new HashSet<>(installedPackages);
        List<Targets.Target> out = new ArrayList<>();
        for (String code : covered) {
            for (Targets.Target t : Targets.ALL) {
                if (t.id.equals(code) && have.contains(t.packageName)) out.add(t);
            }
        }
        return out;
    }

    /** An app's switch is On unless a "0" is saved. */
    public static boolean cwAppOn(String saved) {
        return !"0".equals(saved);
    }

    /**
     * Whether the Updates screen shows a waiting offer: a skipped version is hidden until Check now is
     * used on that screen.
     */
    public static boolean offerVisible(boolean skipped, boolean checkedHere) {
        return !skipped || checkedHere;
    }

    /** The saved "Voice typing in keyboards" switch. */
    public static final String KB_VOICE_KEY = "kb_voice";

    /**
     * Whether "Voice typing in keyboards" is On: a saved "1" is On and a saved "0" is Off; when nothing
     * (or anything else) is saved it starts On in a beta build and Off in a release.
     */
    public static boolean kbVoiceOn(String savedValue, boolean beta) {
        if ("1".equals(savedValue)) return true;
        if ("0".equals(savedValue)) return false;
        return beta;
    }

    /** What a press of that switch saves. */
    public static String kbVoiceValue(boolean on) {
        return on ? "1" : "0";
    }
}
