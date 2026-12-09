package com.metaljay.stremiovoice;

/**
 * The status line of the Continue Watching settings: turns the helper's status file into plain
 * words. Pure Java (no Android classes), so it runs in the plain-Java tests.
 */
public final class CwStatus {

    private CwStatus() { }

    /**
     * Writes one line to a file of the folder the add-on's script shares with the app: a temporary
     * file first, then a rename, so the script never reads half of it.
     */
    public static boolean bridge(java.io.File dir, String name, String line) {
        try {
            java.io.File tmp = new java.io.File(dir, name + ".tmp");
            java.nio.file.Files.write(tmp.toPath(), (line + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return tmp.renameTo(new java.io.File(dir, name));
        } catch (java.io.IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * The screen went off or on. The screen file is written first, so the script already knows the
     * state when it handles the request that follows. Going off asks for an update (the home screen
     * isn't showing then); coming on asks for one too, because Amazon may have replaced the saved row
     * in the night (the script waits 45 seconds before looking). No request when the switch is off.
     */
    public static void screenChanged(java.io.File dir, boolean on, boolean masterOn) {
        bridge(dir, "screen", on ? "on" : "off");
        if (masterOn) bridge(dir, "cw_request", on ? "wake" : "sleep");
    }

    /** What the helper wrote last: "state=" is on, off, paused, waiting or error. */
    static String field(String statusText, String name) {
        if (statusText == null) return null;
        for (String line : statusText.split("\n")) {
            if (line.startsWith(name + "=")) return line.substring(name.length() + 1).trim();
        }
        return null;
    }

    /**
     * @param masterOn the master switch
     * @param statusText the text of the helper's status file, or null if it hasn't run yet
     */
    public static String line(boolean masterOn, String statusText) {
        if (!masterOn) return "Off";
        String state = field(statusText, "state");
        if (state == null) return "On";
        if ("paused".equals(state)) return "Continue Watching paused: Amazon's home screen changed";
        if ("error".equals(state)) return "On (the last update didn't work, trying again later)";
        if ("waiting".equals(state)) return "On (waiting for the home screen)";
        return "On";
    }

    /** True if the status says the helper stopped because Amazon's home screen changed. */
    public static boolean paused(String statusText) {
        return "paused".equals(field(statusText, "state"));
    }

    /** The time the helper wrote the status, in ms (0 if unknown). Remove waits for it to move on. */
    public static long time(String statusText) {
        String t = field(statusText, "time");
        if (t == null) return 0;
        try {
            return Long.parseLong(t);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
