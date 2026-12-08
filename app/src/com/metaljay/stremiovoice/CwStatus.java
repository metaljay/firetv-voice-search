package com.metaljay.stremiovoice;

/**
 * The status line of the Continue Watching settings: turns the helper's status file into plain
 * words. Pure Java (no Android classes), so it runs in the plain-Java tests.
 */
public final class CwStatus {

    private CwStatus() { }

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
