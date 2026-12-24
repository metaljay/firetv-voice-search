package com.metaljay.cw;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One whole Continue Watching run, with everything outside it passed in: read the settings, read
 * each covered app's history, choose the cards, save the private index the cards' links use, and
 * hand the cards to {@link Engine}. No Android classes, so it is tested on the Mac with fake
 * stores, a temporary folder and a fixture history file.
 */
public final class Runner {

    private Runner() { }

    public static final class Env {
        public File prefs;          // shared_prefs/voice_search.xml
        public File stremioCore;    // Stremio's shared_prefs/core.xml
        public File nuvioProgress;  // Nuvio's files/datastore/watch_progress_recent_preferences.preferences_pb
        public File wuplayLibrary;  // WuPlay's files/datastore/library.preferences_pb
        public File smartTubeDir;   // SmartTube's files/app_prefs (the newest *_state_updater_data in it is read)
        public TiviMateReader.Db tivimate;   // TiviMate's database, read only (opened on first use); null: not there
        /**
         * Apps that are installed AND enabled right now (app codes). An app not in it gets no card and its
         * files are not read. Null: no check (tests). Decided by the caller (Main asks the package manager).
         */
        public java.util.Set<String> available;
        public File cwDir;          // files/cw (the add-on's private working folder)
        public long now;
        public Engine.Meta meta;    // null: no next-episode lookups
        public Store store;
        public Engine.Signal signal;
        public Engine.Ids ids;
        public Art.Maker art;       // draws each card's picture; null: cards keep their web address
        public boolean clear;       // true: take our cards away whatever the settings say (used when the add-on is removed)
    }

    /** What happened, in one line with no titles in it (it goes to the module log). */
    public static final class Outcome {
        public String state;   // on, off, paused, waiting, error
        public String reason = "";
        public int cards;
        public boolean wrote;
        /** Seconds until a card's provisional picture is to be tried again; 0 if none is waiting. */
        public long artSeconds;
        public String line() {
            return "state=" + state + " cards=" + cards + " wrote=" + (wrote ? 1 : 0) + (reason.isEmpty() ? "" : " reason=" + reason);
        }
    }

    public static Outcome run(Env e) {
        Outcome out = new Outcome();
        Config cfg = Config.parse(readText(e.prefs));
        boolean master = cfg.master() && !e.clear;

        // The row first: when there is nowhere to put cards, don't read any history, look anything up or draw
        if (master) {
            Outcome early = early(e);
            if (early != null) {
                writeStatus(e, early);
                return early;
            }
        }

        Map<String, Long> removed = readRemoved(new File(e.cwDir, "removed.json"), e.now);
        List<WatchItem> items = new ArrayList<WatchItem>();
        StringBuilder notes = new StringBuilder();
        // An app is read only if its switch is on and it is installed and enabled; a reader that fails (even by running out
        // of memory on a huge file) costs that app's cards only.
        if (wanted(e, cfg, master, WatchItem.STREMIO) && e.stremioCore != null && e.stremioCore.isFile()) {
            try {
                items.addAll(StremioReader.readFile(e.stremioCore));
            } catch (IOException | RuntimeException | OutOfMemoryError ex) {
                note(notes, "Stremio's history couldn't be read");
            }
        }
        if (wanted(e, cfg, master, WatchItem.NUVIO) && e.nuvioProgress != null && e.nuvioProgress.isFile()
                && !Files.isSymbolicLink(e.nuvioProgress.toPath())) {
            try {
                items.addAll(NuvioReader.readFile(e.nuvioProgress));
            } catch (IOException | RuntimeException | OutOfMemoryError ex) {
                note(notes, "Nuvio's history couldn't be read");
            }
        }
        if (wanted(e, cfg, master, WatchItem.TIVIMATE) && e.tivimate != null) {
            try {
                items.addAll(TiviMateReader.read(e.tivimate));
            } catch (RuntimeException | OutOfMemoryError ex) {
                note(notes, "TiviMate's history couldn't be read");
            }
        }
        if (wanted(e, cfg, master, WatchItem.WUPLAY) && e.wuplayLibrary != null && e.wuplayLibrary.isFile()
                && !Files.isSymbolicLink(e.wuplayLibrary.toPath())) {
            try {
                items.addAll(WuPlayReader.readFile(e.wuplayLibrary));
            } catch (IOException | RuntimeException | OutOfMemoryError ex) {
                note(notes, "WuPlay's history couldn't be read");
            }
        }
        if (wanted(e, cfg, master, WatchItem.SMARTTUBE) && e.smartTubeDir != null) {
            try {
                items.addAll(SmartTubeReader.readDir(e.smartTubeDir));
            } catch (IOException | RuntimeException | OutOfMemoryError ex) {
                note(notes, "SmartTube's history couldn't be read");
            }
        }
        String readNote = notes.toString();
        if (!items.isEmpty() && e.meta != null) Engine.resolveNext(items, e.now, e.meta);
        List<WatchItem> picks = master ? CardPicker.pick(items, removed, e.now, e.available,
                cfg.maxCards(), cfg.expiryDays() * 24L * 60 * 60 * 1000) : new ArrayList<WatchItem>();

        if (e.art != null) {
            File artFile = new File(e.cwDir, "art.json");
            String artText = readText(artFile);
            Art.Retries retries = Art.Retries.parse(artText);
            java.util.Set<String> provisional = new java.util.HashSet<String>();
            for (WatchItem w : picks) {
                String key = Art.key(w);
                try {
                    Art.Made m = e.art.make(w, retries.due(key, e.now));
                    w.art = m == null ? null : m.path;
                    if (m != null && m.provisional) {
                        provisional.add(key);
                        if (m.tried) retries.failed(key, e.now);
                    } else if (m != null) {
                        retries.done(key);
                    }
                } catch (RuntimeException | OutOfMemoryError ex) {
                    w.art = null;   // the card keeps its web address (a huge picture must not stop the run)
                }
            }
            try {
                e.art.tidy(picks);
            } catch (RuntimeException | OutOfMemoryError ignored) {
                // old pictures stay a little longer
            }
            retries.keepOnly(provisional);
            out.artSeconds = retries.nextSeconds(provisional, e.now);
            String now = retries.toJson();
            if (!now.equals(artText) && !(artText == null && "{}".equals(now))) {
                try {
                    writeAtomic(artFile, now);
                } catch (IOException ignored) {
                    // the retries then start again at the next run
                }
            }
        }

        // The index first: a press must always find its card, even one written a moment ago.
        try {
            writeIndex(new File(e.cwDir, "cards.json"), picks);
        } catch (IOException ex) {
            out.state = "error";
            out.reason = "couldn't save the card index";
            writeStatus(e, out);
            return out;
        }

        Engine.Result r = Engine.run(e.store, e.signal, e.ids, picks, e.now);
        out.cards = r.cards.size();
        out.wrote = r.wrote();
        if (Engine.PAUSED.equals(r.state)) {
            out.state = "paused";
            out.reason = r.detail;
        } else if (Engine.HELD.equals(r.state)) {
            out.state = "held";
            out.reason = r.detail;
        } else if (Engine.WAITING.equals(r.state)) {
            out.state = "waiting";
            out.reason = r.detail;
        } else if (Engine.ERROR.equals(r.state)) {
            out.state = "error";
            out.reason = r.detail;
        } else {
            out.state = master ? "on" : "off";
            out.reason = readNote;
        }
        writeStatus(e, out);
        return out;
    }

    /**
     * The answer when a full run could not write anyway: the setup check says paused, or the row is
     * missing and there are saved cards to put back (Amazon is prompted to download it). Null: carry on.
     * The card index is left as it is.
     */
    private static Outcome early(Env e) {
        Outcome out = new Outcome();
        try {
            SetupCheck.Result chk = Engine.look(e.store, e.signal);
            if (chk.ok) return null;
            if (chk.rowMissing) {
                // nothing saved to put back: the full run decides whether there is anything to show
                if (!hasSavedCards(new File(e.cwDir, "cards.json"))) return null;
                e.signal.send();
                out.state = "waiting";
            } else {
                out.state = "paused";
            }
            out.reason = chk.reason;
        } catch (Exception ex) {
            return null;   // the full run meets the same fault and reports it
        }
        return out;
    }

    /** Does the saved card index hold at least one card? A missing or unreadable one holds none. */
    private static boolean hasSavedCards(File f) {
        String text = readText(f);
        if (text == null) return false;
        try {
            Map<String, Object> root = Json.map(Json.parse(text));
            Map<String, Object> cards = root == null ? null : Json.map(root.get("cards"));
            return cards != null && !cards.isEmpty();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static boolean wanted(Env e, Config cfg, boolean master, String app) {
        return master && cfg.appOn(app) && (e.available == null || e.available.contains(app));
    }

    private static void note(StringBuilder sb, String s) {
        if (sb.length() > 0) sb.append("; ");
        sb.append(s);
    }

    // ---------------------------------------------------------------- files

    static String readText(File f) {
        try {
            // never through a link: the helper runs as root and the folder belongs to the app
            return f != null && f.isFile() && !Files.isSymbolicLink(f.toPath()) ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : null;
        } catch (IOException ex) {
            return null;
        }
    }

    public static void writeAtomic(File f, String text) throws IOException {
        File dir = f.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) throw new IOException("no folder");
        File tmp = new File(f.getPath() + ".tmp");
        Files.deleteIfExists(tmp.toPath());   // a link left there would otherwise be written through
        Files.write(tmp.toPath(), text.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW);
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /** Titles the owner removed, with when. Entries older than 90 days are forgotten (the title has expired by then anyway). */
    public static Map<String, Long> readRemoved(File f, long now) {
        Map<String, Long> out = new HashMap<String, Long>();
        String text = readText(f);
        if (text == null) return out;
        try {
            Map<String, Object> m = Json.map(Json.parse(text));
            if (m == null) return out;
            for (Map.Entry<String, Object> en : m.entrySet()) {
                long at = Json.num(en.getValue(), 0);
                if (at > 0 && now - at < 90L * 24 * 60 * 60 * 1000) out.put(en.getKey(), Long.valueOf(at));
            }
        } catch (RuntimeException ex) {
            return new HashMap<String, Long>();
        }
        return out;
    }

    /**
     * The private index the card links look things up in: card id → what to open. It holds stream
     * addresses (which can include logins), so it stays in the add-on's own folder.
     */
    static void writeIndex(File f, List<WatchItem> picks) throws IOException {
        Map<String, Object> cards = new LinkedHashMap<String, Object>();
        for (WatchItem w : picks) {
            Map<String, Object> c = new LinkedHashMap<String, Object>();
            c.put("app", w.app);
            c.put("itemId", w.itemId);
            c.put("type", w.type);
            c.put("videoId", w.videoId);
            c.put("positionMs", Long.valueOf(w.positionMs));
            c.put("nextUp", Boolean.valueOf(w.nextUp));
            c.put("launch", w.launch);
            cards.put(w.cardId(), c);
        }
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("v", Long.valueOf(1));
        root.put("cards", cards);
        writeAtomic(f, Json.write(root));
    }

    static void writeStatus(Env e, Outcome o) {
        try {
            writeAtomic(new File(e.cwDir, "status"),
                    "state=" + o.state + "\nreason=" + o.reason.replace('\n', ' ') + "\ncards=" + o.cards + "\ntime=" + e.now + "\n");
        } catch (IOException ignored) {
            // the settings screen then just shows no status
        }
    }
}
