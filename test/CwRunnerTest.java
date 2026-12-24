import com.metaljay.cw.Art;
import com.metaljay.cw.Engine;
import com.metaljay.cw.Json;
import com.metaljay.cw.NextEpisode;
import com.metaljay.cw.Runner;
import com.metaljay.cw.Store;
import com.metaljay.cw.TiviMateReader;
import com.metaljay.cw.WatchItem;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** A whole run from settings and a history file to the saved row, with a fake cache and a temporary folder. */
public class CwRunnerTest {

    static final long NOW = 1796731200000L;

    static File tmp() throws IOException { return Files.createTempDirectory("cwrun").toFile(); }

    static void write(File f, String s) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8));
    }

    static String read(File f) throws IOException { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }

    static Engine.Meta meta(final boolean offline) {
        return new Engine.Meta() {
            public List<NextEpisode.Video> videos(String id) throws IOException {
                if (offline) throw new IOException("no network");
                return NextEpisode.parseVideos(Json.list(Json.parse(
                    "[{\"id\":\"tt0000003:1:4\",\"season\":1,\"episode\":4,\"title\":\"Four\"},{\"id\":\"tt0000003:1:5\",\"season\":1,\"episode\":5,\"title\":\"Five\",\"released\":\"2020-01-01T00:00:00.000Z\"}]")));
            }
        };
    }

    static Runner.Env env(File dir, String prefsXml, boolean offline, CwRowTest.FakeStore store) throws Exception {
        Runner.Env e = new Runner.Env();
        e.prefs = new File(dir, "voice_search.xml");
        if (prefsXml != null) write(e.prefs, prefsXml);
        e.stremioCore = new File(dir, "core.xml");
        write(e.stremioCore, CwKit.text("stremio_core.xml"));
        e.cwDir = new File(dir, "cw");
        e.now = NOW;
        e.meta = meta(offline);
        e.store = store;
        e.signal = new CwRowTest.FakeSignal();
        e.ids = CwRowTest.IDS;
        return e;
    }

    /** A picture maker that never downloads: it says what a download would have given, and notes what it was asked. */
    static final class FakeArt implements Art.Maker {
        boolean provisional = true;
        boolean failAll = false;   // every download fails: nothing can be drawn (what ArtComposer reports through Art.nothingDrawn)
        final List<Boolean> asked = new ArrayList<Boolean>();   // the "retry allowed" flag of each make() call
        final java.util.Set<String> existing = new java.util.HashSet<String>();   // files "on disk"
        public Art.Made make(WatchItem it, boolean retry) {
            asked.add(Boolean.valueOf(retry));
            String fin = Art.fileName(it), tmp = Art.provisionalName(it);
            String dir = "/storage/emulated/0/Documents/vs_cw/";
            if (existing.contains(fin)) return new Art.Made(dir + fin, false, false);
            if (existing.contains(tmp) && !retry) return new Art.Made(dir + tmp, true, false);
            if (failAll) return Art.nothingDrawn(existing.contains(tmp) ? dir + tmp : null, true);
            if (provisional) { existing.add(tmp); return new Art.Made(dir + tmp, true, true); }
            existing.add(fin);
            return new Art.Made(dir + fin, false, true);
        }
        public void tidy(List<WatchItem> picks) {
            java.util.Set<String> keep = new java.util.HashSet<String>();
            for (WatchItem w : picks) if (w.art != null) keep.add(w.art.substring(w.art.lastIndexOf('/') + 1));
            existing.retainAll(keep);
        }
        int tries() { int n = 0; for (Boolean b : asked) if (b.booleanValue()) n++; return n; }
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        // Default settings: three cards, newest first, the next episode for the finished one
        File d1 = tmp();
        CwRowTest.FakeStore st = new CwRowTest.FakeStore();
        Runner.Env e1 = env(d1, null, false, st);
        Runner.Outcome o1 = Runner.run(e1);
        CwKit.eq("run: on", "on", o1.state);
        CwKit.eq("run: three cards", 3, o1.cards);
        CwKit.check("run: wrote", o1.wrote);
        Map<String, Object> idx = Json.map(Json.parse(read(new File(e1.cwDir, "cards.json"))));
        Map<String, Object> cards = Json.map(idx.get("cards"));
        CwKit.eq("index: three cards", 3, cards.size());
        String id1 = WatchItem.cardId("stremio", "tt0000001");
        String id2 = WatchItem.cardId("stremio", "tt0000002");
        String id3 = WatchItem.cardId("stremio", "tt0000003");
        CwKit.eq("index: order is newest first", new ArrayList<String>(java.util.Arrays.asList(id1, id2, id3)), new ArrayList<String>(cards.keySet()));
        Map<String, Object> c1 = Json.map(cards.get(id1));
        CwKit.eq("index: the episode to resume", "tt0000001:2:3", c1.get("videoId"));
        CwKit.eq("index: the spot", Long.valueOf(600000), c1.get("positionMs"));
        CwKit.check("index: the last stream is kept for the press", Json.map(c1.get("launch")).get("stream") != null);
        Map<String, Object> c3 = Json.map(cards.get(id3));
        CwKit.eq("index: finished episode is replaced by the next", "tt0000003:1:5", c3.get("videoId"));
        CwKit.check("index: ... marked next-up, and with no stream", Boolean.TRUE.equals(c3.get("nextUp")) && Json.map(c3.get("launch")).get("stream") == null);
        String status = read(new File(e1.cwDir, "status"));
        CwKit.check("status file: on, three cards", status.contains("state=on") && status.contains("cards=3"));
        StringBuilder saved = new StringBuilder();
        for (Store.Record r : st.ours.values()) saved.append(new String(r.data, StandardCharsets.ISO_8859_1));
        CwKit.check("nothing private reaches Amazon's cache (no stream address, no login)", !saved.toString().contains("SECRET") && !saved.toString().contains("debrid") && !saved.toString().contains("addon.example"));
        CwKit.check("... and the index itself is only in the add-on's folder, not in the cache", read(new File(e1.cwDir, "cards.json")).contains("SECRET"));
        CwKit.check("no title ids in the log line", !o1.line().contains("tt0000"));

        // settings
        Runner.Env eOff = env(tmp(), "<map><string name=\"cw_master\">0</string></map>", false, new CwRowTest.FakeStore());
        Runner.Outcome oOff = Runner.run(eOff);
        CwKit.check("master off: no cards, reported off", "off".equals(oOff.state) && oOff.cards == 0);
        Map<String, Object> idxOff = Json.map(Json.parse(read(new File(eOff.cwDir, "cards.json"))));
        CwKit.eq("master off: the index is emptied too", 0, Json.map(idxOff.get("cards")).size());
        // turning the master off after cards were written removes them
        File d2 = tmp();
        CwRowTest.FakeStore st2 = new CwRowTest.FakeStore();
        Runner.run(env(d2, null, false, st2));
        CwKit.eq("(setup) cards written", 9, st2.ours.size());
        Runner.Env e2 = env(d2, "<map><string name=\"cw_master\">0</string></map>", false, st2);
        Runner.Outcome o2 = Runner.run(e2);
        CwKit.check("master switched off: our cards are removed from the row", o2.wrote && st2.ours.isEmpty());
        Runner.Outcome oApp = Runner.run(env(tmp(), "<map><string name=\"cw_app_stremio\">0</string></map>", false, new CwRowTest.FakeStore()));
        CwKit.check("Stremio switched off: no cards", oApp.cards == 0 && "on".equals(oApp.state));

        // removed titles stay hidden
        File d3 = tmp();
        write(new File(d3, "cw/removed.json"), "{\"" + id1 + "\":" + (NOW - 1000) + ",\"" + WatchItem.cardId("stremio", "old") + "\":1000}");
        Runner.Env e3 = env(d3, null, false, new CwRowTest.FakeStore());
        Runner.Outcome o3 = Runner.run(e3);
        Map<String, Object> idx3 = Json.map(Json.map(Json.parse(read(new File(e3.cwDir, "cards.json")))).get("cards"));
        CwKit.check("removed title is hidden, the others move up", o3.cards == 3 && !idx3.containsKey(id1) && idx3.containsKey(id2) && idx3.containsKey(id3));
        CwKit.check("a removal older than 90 days is forgotten", Runner.readRemoved(new File(d3, "cw/removed.json"), NOW).size() == 1);
        CwKit.eq("a damaged removed list is treated as empty", 0, Runner.readRemoved(writeTmp("{{{"), NOW).size());

        // offline: finished episode shown as it is
        Runner.Env e4 = env(tmp(), null, true, new CwRowTest.FakeStore());
        Runner.run(e4);
        Map<String, Object> idx4 = Json.map(Json.map(Json.parse(read(new File(e4.cwDir, "cards.json")))).get("cards"));
        CwKit.check("offline: the finished episode itself is shown instead", idx4.containsKey(id3) && !Boolean.TRUE.equals(Json.map(idx4.get(id3)).get("nextUp")));

        // paused: nothing written to the cache
        CwRowTest.FakeStore changed = new CwRowTest.FakeStore();
        changed.schema.get("cache").remove("locale");
        Runner.Env e5 = env(tmp(), null, false, changed);
        Runner.Outcome o5 = Runner.run(e5);
        CwKit.check("changed setup: paused with a reason, nothing written", "paused".equals(o5.state) && !o5.reason.isEmpty() && !o5.wrote && changed.log.isEmpty());
        CwKit.check("changed setup: status says paused", read(new File(e5.cwDir, "status")).contains("state=paused"));

        // a renamed column makes reading the row fail: that is "paused" too, not an error, and nothing is written
        final CwRowTest.FakeStore renamed = new CwRowTest.FakeStore();
        renamed.schema.get("cache").set(renamed.schema.get("cache").indexOf("locale"), "locale2");
        Store unreadable = new Store() {
            public Map<String, List<String>> schema() { return renamed.schema(); }
            public List<Store.Record> continueRows() { throw new IllegalStateException("no such column: c.locale"); }
            public List<Long> ourRecordIds() { throw new IllegalStateException("nothing may be read"); }
            public List<Store.Record> channelRows() { throw new IllegalStateException("nothing may be read"); }
            public void write(List<Store.Record> u, long r, byte[] x, byte[] d, List<Long> del) { throw new IllegalStateException("nothing may be written"); }
            public void untag(long r) { throw new IllegalStateException("nothing may be written"); }
            public void retag(long r) { throw new IllegalStateException("nothing may be written"); }
        };
        Runner.Env e5b = env(tmp(), null, false, renamed);
        e5b.store = unreadable;
        Runner.Outcome o5b = Runner.run(e5b);
        CwKit.check("renamed column (the read would fail): paused, not an error, nothing written", "paused".equals(o5b.state) && !o5b.wrote && !o5b.reason.isEmpty());

        // history file problems
        Runner.Env e6 = env(tmp(), null, false, new CwRowTest.FakeStore());
        e6.stremioCore.delete();
        Runner.Outcome o6 = Runner.run(e6);
        CwKit.check("no Stremio history: no cards, no fuss", "on".equals(o6.state) && o6.cards == 0);
        Runner.Env e7 = env(tmp(), null, false, new CwRowTest.FakeStore());
        write(e7.stremioCore, "garbage");
        Runner.Outcome o7 = Runner.run(e7);
        CwKit.check("unreadable Stremio history: no cards, says so", "on".equals(o7.state) && o7.cards == 0 && o7.reason.contains("couldn't be read"));

        // the same run twice changes nothing
        File d8 = tmp();
        CwRowTest.FakeStore st8 = new CwRowTest.FakeStore();
        Runner.run(env(d8, null, false, st8));
        st8.log.clear();
        Runner.Outcome o8 = Runner.run(env(d8, null, false, st8));
        CwKit.check("a second run with nothing new writes nothing", !o8.wrote && st8.log.isEmpty() && o8.cards == 3);

        // --- pictures: provisional until a failed download works, then the card gets a new reference
        File d9 = tmp();
        CwRowTest.FakeStore st9 = new CwRowTest.FakeStore();
        FakeArt art = new FakeArt();
        Runner.Env e9 = env(d9, null, false, st9);
        e9.art = art;
        Runner.Outcome o9 = Runner.run(e9);
        CwKit.eq("pictures: a first run with failed downloads: three cards", 3, o9.cards);
        CwKit.eq("pictures: the retry is due in 2 minutes", 120L, o9.artSeconds);
        String saved9 = savedText(st9);
        CwKit.check("pictures: the cards carry the provisional pictures", saved9.contains("_tmp.jpg"));
        CwKit.check("pictures: art.json remembers them", read(new File(e9.cwDir, "art.json")).contains("\"n\":1"));
        // a run soon after: no retry yet, nothing rewritten
        st9.log.clear();
        e9 = env(d9, null, false, st9); e9.art = art; e9.now = NOW + 60000;
        art.asked.clear();
        Runner.Outcome o9b = Runner.run(e9);
        CwKit.check("pictures: before the wait is over, no retry is allowed", art.tries() == 0 && art.asked.size() == 3);
        CwKit.eq("pictures: ... 60 s to go", 60L, o9b.artSeconds);
        CwKit.check("pictures: ... and the row is left alone", !o9b.wrote && st9.log.isEmpty());
        // the wait is over but the download fails again: 10 minutes next
        e9 = env(d9, null, false, st9); e9.art = art; e9.now = NOW + 130000;
        art.asked.clear();
        Runner.Outcome o9c = Runner.run(e9);
        CwKit.check("pictures: after 2 minutes a retry is allowed", art.tries() == 3);
        CwKit.eq("pictures: failed again: the wait is now 10 minutes", 600L, o9c.artSeconds);
        CwKit.check("pictures: the same provisional file, so the row is left alone", !o9c.wrote);
        // the download works at last
        art.provisional = false;
        st9.log.clear();
        e9 = env(d9, null, false, st9); e9.art = art; e9.now = NOW + 130000 + 601000;
        Runner.Outcome o9d = Runner.run(e9);
        CwKit.eq("pictures: final pictures: nothing waiting", 0L, o9d.artSeconds);
        CwKit.check("pictures: the card's reference changed, so the row was rewritten", o9d.wrote && !st9.log.isEmpty());
        String saved9d = savedText(st9);
        CwKit.check("pictures: the cards now carry the final pictures", !saved9d.contains("_tmp.jpg") && saved9d.contains("vs_cw/vs_"));
        CwKit.check("pictures: the provisional files are gone", art.existing.toString().indexOf("_tmp") < 0);
        CwKit.check("pictures: art.json forgets them", !new File(e9.cwDir, "art.json").exists() || !read(new File(e9.cwDir, "art.json")).contains("\"n\""));
        // and the next run changes nothing
        st9.log.clear();
        e9 = env(d9, null, false, st9); e9.art = art; e9.now = NOW + 2000000;
        CwKit.check("pictures: a later run with final pictures writes nothing", !Runner.run(e9).wrote && st9.log.isEmpty());
        // a damaged art.json: every provisional picture is tried at the next run
        File d10 = tmp();
        CwRowTest.FakeStore st10 = new CwRowTest.FakeStore();
        FakeArt art10 = new FakeArt();
        Runner.Env e10 = env(d10, null, false, st10); e10.art = art10;
        Runner.run(e10);
        write(new File(e10.cwDir, "art.json"), "{{{ damaged");
        e10 = env(d10, null, false, st10); e10.art = art10; e10.now = NOW + 1000;
        art10.asked.clear();
        Runner.Outcome o10 = Runner.run(e10);
        CwKit.check("pictures: a damaged art.json starts again: retries allowed at once", art10.tries() == 3);
        CwKit.eq("pictures: ... and the wait is 2 minutes again", 120L, o10.artSeconds);
        CwKit.check("pictures: ... and art.json is whole again", read(new File(e10.cwDir, "art.json")).contains("\"n\":1") && !read(new File(e10.cwDir, "art.json")).contains("damaged"));
        // final pictures from the start: art.json is never made
        File d11 = tmp();
        FakeArt art11 = new FakeArt(); art11.provisional = false;
        Runner.Env e11 = env(d11, null, false, new CwRowTest.FakeStore()); e11.art = art11;
        Runner.Outcome o11 = Runner.run(e11);
        CwKit.check("pictures: all final from the start: nothing to wait for, no art.json", o11.artSeconds == 0 && !new File(e11.cwDir, "art.json").exists());

        // a retry where every download fails keeps the provisional picture and stays scheduled
        File d12 = tmp();
        CwRowTest.FakeStore st12 = new CwRowTest.FakeStore();
        FakeArt art12 = new FakeArt();
        Runner.Env e12 = env(d12, null, false, st12); e12.art = art12;
        Runner.run(e12);
        String idx12 = read(new File(e12.cwDir, "cards.json"));
        String saved12 = savedText(st12);
        art12.failAll = true;
        e12 = env(d12, null, false, st12); e12.art = art12; e12.now = NOW + 130000;   // past the 2 minutes: a retry is due
        Runner.Outcome o12 = Runner.run(e12);
        CwKit.check("pictures: a retry that fails completely keeps the provisional pictures", art12.existing.size() == 3);
        CwKit.check("pictures: ... the cards keep the same pictures and the row is not rewritten", !o12.wrote && saved12.equals(savedText(st12)) && idx12.equals(read(new File(e12.cwDir, "cards.json"))));
        CwKit.check("pictures: ... and the next retry is scheduled (later than the first)", o12.artSeconds >= 600);
        // a card with no picture at all after failed downloads still reports a retry
        File d13 = tmp();
        FakeArt art13 = new FakeArt(); art13.failAll = true;
        Runner.Env e13 = env(d13, null, false, new CwRowTest.FakeStore()); e13.art = art13;
        Runner.Outcome o13 = Runner.run(e13);
        CwKit.eq("pictures: nothing drawn, downloads failed: the retry is reported", 120L, o13.artSeconds);
        CwKit.check("pictures: ... and remembered in art.json", new File(e13.cwDir, "art.json").exists());

        // a picture that runs the helper out of memory: the card is kept, without a new picture
        File d14 = tmp();
        Runner.Env e14 = env(d14, null, false, new CwRowTest.FakeStore());
        e14.art = new Art.Maker() {
            public Art.Made make(WatchItem it, boolean retry) { throw new OutOfMemoryError("a very tall picture"); }
            public void tidy(List<WatchItem> picks) { throw new OutOfMemoryError("again"); }
        };
        Runner.Outcome o14 = Runner.run(e14);
        CwKit.check("out of memory while drawing: the run goes on and the three cards are kept", "on".equals(o14.state) && o14.cards == 3 && o14.wrote);

        // "clear" takes our cards away whatever the settings say (the add-on's uninstall)
        File d15 = tmp();
        CwRowTest.FakeStore st15 = new CwRowTest.FakeStore();
        Runner.run(env(d15, null, false, st15));
        CwKit.eq("(setup) cards written", 9, st15.ours.size());
        Runner.Env e15 = env(d15, null, false, st15);
        e15.clear = true;
        Runner.Outcome o15 = Runner.run(e15);
        CwKit.check("clear: our records are gone, Amazon's row stays", o15.wrote && st15.ours.isEmpty() && st15.rows.size() == 1);

        // master off with the row missing: no prompt to Amazon, no retry loop
        CwRowTest.FakeStore st16 = new CwRowTest.FakeStore();
        st16.rows.clear();
        Runner.Env e16 = env(tmp(), "<map><string name=\"cw_master\">0</string></map>", false, st16);
        CwRowTest.FakeSignal sg16 = (CwRowTest.FakeSignal) e16.signal;
        Runner.Outcome o16 = Runner.run(e16);
        CwKit.check("master off, row missing: no signal, state is off (not waiting)", sg16.sent == 0 && "off".equals(o16.state));

        // the home screen in front just before the write: reported as held
        CwRowTest.FakeStore st17 = new CwRowTest.FakeStore();
        Runner.Env e17 = env(tmp(), null, false, st17);
        ((CwRowTest.FakeSignal) e17.signal).front = true;
        Runner.Outcome o17 = Runner.run(e17);
        CwKit.check("home screen in front: state held, nothing written", "held".equals(o17.state) && !o17.wrote && st17.ours.isEmpty());

        // links in the add-on's folder are never followed (the helper runs as root)
        File d18 = tmp();
        File secret = new File(d18, "secret.txt");
        write(secret, "{\"zz\":" + (NOW - 1000) + "}");
        File dir18 = new File(d18, "cw");
        dir18.mkdirs();
        Files.createSymbolicLink(new File(dir18, "removed.json").toPath(), secret.toPath());
        CwKit.eq("a linked file isn't read", 0, Runner.readRemoved(new File(dir18, "removed.json"), NOW).size());
        CwKit.check("(control) the same text in a real file is read", Runner.readRemoved(secret, NOW).size() == 1);
        // writing replaces a link instead of writing through it
        File target = new File(d18, "target.txt");
        write(target, "keep");
        Files.createSymbolicLink(new File(dir18, "status.tmp").toPath(), target.toPath());
        Runner.writeAtomic(new File(dir18, "status"), "state=on");
        CwKit.check("a link in the temporary name isn't written through", "keep".equals(read(target)) && "state=on".equals(read(new File(dir18, "status")))
                && !Files.isSymbolicLink(new File(dir18, "status").toPath()));
        Files.deleteIfExists(new File(dir18, "status").toPath());
        Files.createSymbolicLink(new File(dir18, "status").toPath(), target.toPath());
        Runner.writeAtomic(new File(dir18, "status"), "state=off");
        CwKit.check("a link in the file's own name is replaced, its target untouched", "keep".equals(read(target)) && "state=off".equals(read(new File(dir18, "status")))
                && !Files.isSymbolicLink(new File(dir18, "status").toPath()));

        // one reader running out of memory (a huge file) loses only its own app's cards
        CwRowTest.FakeStore st19 = new CwRowTest.FakeStore();
        Runner.Env e19 = env(tmp(), null, false, st19);
        e19.tivimate = new TiviMateReader.Db() {
            public List<Map<String, Object>> query(String sql, String[] args) { throw new OutOfMemoryError("test: a file too big to read"); }
        };
        Runner.Outcome o19 = Runner.run(e19);
        CwKit.eq("one reader out of memory: the other apps' cards are still written", 3, o19.cards);
        CwKit.check("one reader out of memory: it is noted, the run goes on", o19.reason.contains("TiviMate") && "on".equals(o19.state) && o19.wrote);

        // --- the row is looked at first: missing, with saved cards: one prompt to Amazon and nothing else
        File d20 = tmp();
        CwRowTest.FakeStore st20 = new CwRowTest.FakeStore();
        Runner.run(env(d20, null, false, st20));
        byte[] index20 = Files.readAllBytes(new File(d20, "cw/cards.json").toPath());
        long stamp20 = new File(d20, "cw/cards.json").lastModified();
        st20.rows.clear();
        st20.log.clear();
        Probe p20 = new Probe();
        Runner.Env e20 = p20.on(env(d20, null, false, st20));
        Runner.Outcome o20 = Runner.run(e20);
        CwKit.check("row missing, saved cards: waiting, with the reason", "waiting".equals(o20.state) && !o20.reason.isEmpty() && o20.cards == 0 && !o20.wrote);
        CwKit.eq("row missing, saved cards: exactly one signal", 1, ((CwRowTest.FakeSignal) e20.signal).sent);
        CwKit.eq("row missing, saved cards: no history read, no lookup, no picture", "0 0 0", p20.counts());
        CwKit.check("row missing, saved cards: cards.json unchanged", java.util.Arrays.equals(index20, Files.readAllBytes(new File(d20, "cw/cards.json").toPath()))
                && stamp20 == new File(d20, "cw/cards.json").lastModified());
        CwKit.check("row missing, saved cards: the status file says waiting", read(new File(d20, "cw/status")).contains("state=waiting"));
        CwKit.check("row missing, saved cards: nothing written to the cache", st20.log.isEmpty());
        // ... and the control: with the row there, the same probes are called
        Probe p20b = new Probe();
        Runner.run(p20b.on(env(tmp(), null, false, new CwRowTest.FakeStore())));
        CwKit.check("(control) with the row there the probes are called", p20b.reads > 0 && p20b.lookups > 0 && p20b.pictures > 0);

        // no saved cards (none yet, unreadable or empty): the full path, so nothing to show never signals
        String[] saved21 = {null, "{{{ damaged", "{\"v\":1,\"cards\":{}}"};
        for (String index : saved21) {
            File d21 = tmp();
            if (index != null) write(new File(d21, "cw/cards.json"), index);
            CwRowTest.FakeStore st21 = new CwRowTest.FakeStore();
            st21.rows.clear();
            Probe p21 = new Probe();
            Runner.Env e21 = p21.on(env(d21, null, false, st21));
            e21.stremioCore.delete();   // nothing watched
            e21.tivimate = null;
            Runner.Outcome o21 = Runner.run(e21);
            CwKit.check("row missing, nothing saved (" + index + "), nothing watched: no signal, state on", ((CwRowTest.FakeSignal) e21.signal).sent == 0 && "on".equals(o21.state));
        }
        // no saved cards but something watched: today's full run (history read, one signal, the index written)
        CwRowTest.FakeStore st22 = new CwRowTest.FakeStore();
        st22.rows.clear();
        Probe p22 = new Probe();
        Runner.Env e22 = p22.on(env(tmp(), null, false, st22));
        Runner.Outcome o22 = Runner.run(e22);
        CwKit.check("row missing, first ever run: the full path, one signal, index saved", "waiting".equals(o22.state) && p22.reads > 0
                && ((CwRowTest.FakeSignal) e22.signal).sent == 1 && read(new File(e22.cwDir, "cards.json")).contains("tt0000001"));

        // a row that only lost its tag is repaired first, not counted as missing
        File d23 = tmp();
        CwRowTest.FakeStore st23 = new CwRowTest.FakeStore();
        Runner.run(env(d23, null, false, st23));
        st23.tagged = false;
        st23.log.clear();
        Runner.Env e23 = env(d23, null, false, st23);
        Runner.Outcome o23 = Runner.run(e23);
        CwKit.check("untagged row: tag put back, a normal run, no waiting", "on".equals(o23.state) && st23.tagged && st23.log.contains("retag")
                && ((CwRowTest.FakeSignal) e23.signal).sent == 0 && o23.cards == 3);

        // master off and clear: unchanged, whatever is saved
        File d24 = tmp();
        CwRowTest.FakeStore st24 = new CwRowTest.FakeStore();
        Runner.run(env(d24, null, false, st24));
        st24.rows.clear();
        Runner.Env e24 = env(d24, "<map><string name=\"cw_master\">0</string></map>", false, st24);
        Runner.Outcome o24 = Runner.run(e24);
        CwKit.check("master off, row missing, saved cards: no signal, off, index emptied", ((CwRowTest.FakeSignal) e24.signal).sent == 0 && "off".equals(o24.state)
                && Json.map(Json.map(Json.parse(read(new File(e24.cwDir, "cards.json")))).get("cards")).isEmpty());
        File d25 = tmp();
        CwRowTest.FakeStore st25 = new CwRowTest.FakeStore();
        Runner.run(env(d25, null, false, st25));
        st25.rows.clear();
        Runner.Env e25 = env(d25, null, false, st25);
        e25.clear = true;
        Runner.Outcome o25 = Runner.run(e25);
        CwKit.check("clear, row missing, saved cards: no signal, off", ((CwRowTest.FakeSignal) e25.signal).sent == 0 && "off".equals(o25.state));

        // paused is answered early too: no history read, no signal, the index left alone
        File d26 = tmp();
        CwRowTest.FakeStore st26 = new CwRowTest.FakeStore();
        Runner.run(env(d26, null, false, st26));
        String index26 = read(new File(d26, "cw/cards.json"));
        st26.schema.get("cache").remove("locale");
        Probe p26 = new Probe();
        Runner.Env e26 = p26.on(env(d26, null, false, st26));
        Runner.Outcome o26 = Runner.run(e26);
        CwKit.check("paused: answered before any history is read", "paused".equals(o26.state) && "0 0 0".equals(p26.counts())
                && ((CwRowTest.FakeSignal) e26.signal).sent == 0 && index26.equals(read(new File(d26, "cw/cards.json"))));
        // a signal that fails on the early path is an error, as before
        File d27 = tmp();
        CwRowTest.FakeStore st27 = new CwRowTest.FakeStore();
        Runner.run(env(d27, null, false, st27));
        st27.rows.clear();
        Runner.Env e27 = env(d27, null, false, st27);
        ((CwRowTest.FakeSignal) e27.signal).fail = true;
        CwKit.eq("row missing and the signal fails: an error", "error", Runner.run(e27).state);

        CwKit.done("Continue Watching run");
    }

    /** Counts what a run reads (TiviMate's database stands for the history), looks up and draws. */
    static final class Probe {
        int reads, lookups, pictures;
        Runner.Env on(Runner.Env e) {
            final Engine.Meta real = e.meta;
            e.meta = new Engine.Meta() {
                public List<NextEpisode.Video> videos(String id) throws IOException { lookups++; return real.videos(id); }
            };
            e.tivimate = new TiviMateReader.Db() {
                public List<Map<String, Object>> query(String sql, String[] args) { reads++; return new ArrayList<Map<String, Object>>(); }
            };
            final FakeArt art = new FakeArt();
            e.art = new Art.Maker() {
                public Art.Made make(WatchItem it, boolean retry) { pictures++; return art.make(it, retry); }
                public void tidy(List<WatchItem> picks) { pictures++; art.tidy(picks); }
            };
            return e;
        }
        String counts() { return reads + " " + lookups + " " + pictures; }
    }

    static String savedText(CwRowTest.FakeStore st) {
        StringBuilder sb = new StringBuilder();
        for (Store.Record r : st.ours.values()) sb.append(new String(r.data, StandardCharsets.ISO_8859_1));
        return sb.toString();
    }

    static File writeTmp(String s) throws IOException {
        File f = new File(tmp(), "x.json");
        write(f, s);
        return f;
    }
}
