import com.metaljay.cw.Engine;
import com.metaljay.cw.Json;
import com.metaljay.cw.NextEpisode;
import com.metaljay.cw.Runner;
import com.metaljay.cw.Store;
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

        CwKit.done("Continue Watching run");
    }

    static File writeTmp(String s) throws IOException {
        File f = new File(tmp(), "x.json");
        write(f, s);
        return f;
    }
}
