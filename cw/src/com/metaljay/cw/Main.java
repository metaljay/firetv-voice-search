package com.metaljay.cw;

import android.system.Os;
import android.system.StructStat;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.Objects;
import java.util.Locale;

/**
 * Entry point of the root helper. The add-on's script runs it only when there is something to do:
 * <pre>CLASSPATH=cw.dex app_process / com.metaljay.cw.Main run</pre>
 * It does one update and exits, so it costs nothing in between. It prints one line (what happened,
 * and what the run cost); it never prints titles, addresses or logins.
 */
public final class Main {

    private Main() { }

    static final String APP = "/data/data/com.metaljay.stremiovoice";
    static final String HOME_DB = "/data/data/com.amazon.tv.launcher/databases/mbcache.db";
    static final String STREMIO_CORE = "/data/data/com.stremio.one/shared_prefs/core.xml";

    /**
     * For tests on the stick only: --db, --prefs, --core and --cwdir point the run at copies, and
     * --nosignal sends nothing. Without them the real paths are used.
     */
    static String opt(String[] args, String name, String dflt) {
        for (int i = 1; i + 1 < args.length; i++) if (args[i].equals("--" + name)) return args[i + 1];
        return dflt;
    }

    static boolean flag(String[] args, String name) {
        for (int i = 1; i < args.length; i++) if (args[i].equals("--" + name)) return true;
        return false;
    }

    public static void main(String[] args) {
        long t0 = System.currentTimeMillis();
        String cmd = args.length > 0 ? args[0] : "run";
        String dbPath = opt(args, "db", HOME_DB);
        int code = 0;
        long artSeconds = 0;
        String line;
        if (!"run".equals(cmd)) {
            System.out.println("cw: unknown command");
            System.exit(2);
            return;
        }
        SqlStore store = null;
        try {
            Runner.Env e = new Runner.Env();
            e.prefs = new File(opt(args, "prefs", APP + "/shared_prefs/voice_search.xml"));
            e.stremioCore = new File(opt(args, "core", STREMIO_CORE));
            e.cwDir = new File(opt(args, "cwdir", APP + "/files/cw"));
            e.now = System.currentTimeMillis();
            e.cwDir.mkdirs();
            e.meta = new Cinemeta(new File(e.cwDir, "next.json"), e.now);
            store = new SqlStore(dbPath);
            if (!flag(args, "noart")) e.art = new ArtComposer();
            e.store = store;
            final AndroidSignal real = new AndroidSignal();
            e.signal = flag(args, "nosignal") ? new Engine.Signal() {
                @Override public boolean receiverPresent() { return real.receiverPresent(); }
                @Override public void send() { /* test run: nothing is sent */ }
            } : real;
            e.ids = new Engine.Ids() {
                @Override public long id(String profileId, String locale, String ref) {
                    // the home screen's own formula, evaluated by this device's own Locale
                    return Objects.hash(profileId, Locale.forLanguageTag(locale), ref);
                }
            };
            Runner.Outcome o = Runner.run(e);
            ((Cinemeta) e.meta).save();
            line = o.line();
            artSeconds = o.artSeconds;
            if ("error".equals(o.state)) code = 1;
        } catch (Throwable t) {
            line = "state=error reason=" + t.getClass().getSimpleName();
            code = 1;
        } finally {
            if (store != null) {
                try { store.close(); } catch (Throwable ignored) { /* nothing to do */ }
            }
        }
        fixOwners(dbPath);
        System.out.println("cw: " + line + " wall=" + (System.currentTimeMillis() - t0) + "ms cpu=" + android.os.Process.getElapsedCpuTime()
                + "ms peak=" + peakKb() + "kB pss=" + pssKb() + "kB"
                + (artSeconds > 0 ? " art=" + artSeconds : ""));
        System.exit(code);
    }

    /** Peak memory of this run (VmHWM), in kB; -1 if unreadable. */
    static long peakKb() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/self/status"))) {
            String l;
            while ((l = r.readLine()) != null) {
                if (l.startsWith("VmHWM:")) return Long.parseLong(l.replaceAll("[^0-9]", ""));
            }
        } catch (Exception ignored) {
            // not available
        }
        return -1;
    }

    /**
     * This run's own share of memory (PSS, in kB): what it adds, with memory shared with other apps
     * counted only in proportion. "peak" above counts all of it, so it looks much bigger. -1 if unreadable.
     */
    static long pssKb() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/self/smaps_rollup"))) {
            String l;
            while ((l = r.readLine()) != null) {
                if (l.startsWith("Pss:")) return Long.parseLong(l.replaceAll("[^0-9]", ""));
            }
        } catch (Exception ignored) {
            // not available
        }
        return -1;
    }

    /**
     * Root made these runs, so any cache file it created or touched must still belong to the home
     * screen app's own user (the folder's owner). Gives it back if not.
     */
    static void fixOwners(String db) {
        try {
            StructStat dir = Os.stat(new File(db).getParent());
            for (String suffix : new String[] {"", "-wal", "-shm", "-journal"}) {
                File f = new File(db + suffix);
                if (!f.exists()) continue;
                StructStat st = Os.stat(f.getPath());
                if (st.st_uid != dir.st_uid || st.st_gid != dir.st_gid) Os.chown(f.getPath(), dir.st_uid, dir.st_gid);
            }
        } catch (Throwable ignored) {
            // the script's own check reports it
        }
    }
}
