import com.metaljay.cw.Art;
import com.metaljay.cw.CardPicker;
import com.metaljay.cw.Json;
import com.metaljay.cw.NuvioReader;
import com.metaljay.cw.SmartTubeReader;
import com.metaljay.cw.WuPlayReader;
import com.metaljay.cw.Runner;
import com.metaljay.cw.Store;
import com.metaljay.cw.TiviMateReader;
import com.metaljay.cw.WatchItem;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The Nuvio and TiviMate readers, and several apps together through the picker and the runner. Made-up data only. */
public class CwAppsTest {

    static final long NOW = 1796731200000L;
    static final long H = 3600000L;

    // ---- a tiny protobuf writer, enough to build a DataStore file for the Nuvio reader to read
    static void varint(ByteArrayOutputStream o, long v) {
        while ((v & ~0x7FL) != 0) { o.write((int) ((v & 0x7F) | 0x80)); v >>>= 7; }
        o.write((int) v);
    }
    static void bytes(ByteArrayOutputStream o, int field, byte[] b) {
        varint(o, ((long) field << 3) | 2);
        varint(o, b.length);
        o.write(b, 0, b.length);
    }
    static byte[] entry(String key, byte[] value) {
        ByteArrayOutputStream e = new ByteArrayOutputStream();
        bytes(e, 1, key.getBytes(StandardCharsets.UTF_8));
        bytes(e, 2, value);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        bytes(o, 1, e.toByteArray());
        return o.toByteArray();
    }
    static byte[] stringValue(String s) {
        ByteArrayOutputStream v = new ByteArrayOutputStream();
        bytes(v, 5, s.getBytes(StandardCharsets.UTF_8));
        return v.toByteArray();
    }
    static byte[] varintValue(int field, long n) {
        ByteArrayOutputStream v = new ByteArrayOutputStream();
        varint(v, ((long) field << 3));
        varint(v, n);
        return v.toByteArray();
    }
    static byte[] dataStore(String progressJson) {
        ByteArrayOutputStream f = new ByteArrayOutputStream();
        byte[] a = entry("some_flag", varintValue(1, 1)), b = entry("a_long", varintValue(4, 123456789012L));
        f.write(a, 0, a.length); f.write(b, 0, b.length);
        // a string set (field 6 holding a message), a float (field 2, 4 bytes) and a double (field 7, 8 bytes)
        ByteArrayOutputStream set = new ByteArrayOutputStream();
        bytes(set, 1, "x".getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream setV = new ByteArrayOutputStream();
        bytes(setV, 6, set.toByteArray());
        byte[] c = entry("a_set", setV.toByteArray());
        f.write(c, 0, c.length);
        byte[] fl = entry("a_float", new byte[] {0x15, 0, 0, (byte) 0x80, 0x3f});
        f.write(fl, 0, fl.length);
        byte[] db = entry("a_double", new byte[] {0x39, 0, 0, 0, 0, 0, 0, (byte) 0xf0, 0x3f});
        f.write(db, 0, db.length);
        byte[] other = entry("other_string", stringValue("hello"));
        f.write(other, 0, other.length);
        if (progressJson != null) {
            byte[] p = entry(NuvioReader.KEY, stringValue(progressJson));
            f.write(p, 0, p.length);
        }
        return f.toByteArray();
    }

    static Map<String, WatchItem> by(List<WatchItem> l) {
        Map<String, WatchItem> m = new HashMap<String, WatchItem>();
        for (WatchItem w : l) m.put(w.itemId, w);
        return m;
    }

    // ---- a made-up TiviMate database
    static class FakeDb implements TiviMateReader.Db {
        List<Map<String, Object>> channels = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> movies = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> series = new ArrayList<Map<String, Object>>();
        Map<String, long[]> episodes = new HashMap<String, long[]>();   // "seriesId|episodeId" -> {position, duration}
        boolean noVod;                                                  // the VOD tables don't exist
        final List<String> asked = new ArrayList<String>();
        public List<Map<String, Object>> query(String sql, String[] args) throws Exception {
            asked.add(sql);
            if (!TiviMateReader.allowed(sql)) throw new IllegalArgumentException("not allowed");
            if (sql.equals(TiviMateReader.CHANNELS)) return channels;
            if (noVod) throw new IllegalStateException("no such table");
            if (sql.equals(TiviMateReader.MOVIES)) return movies;
            if (sql.equals(TiviMateReader.SERIES)) return series;
            List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
            long[] e = episodes.get(args[0] + "|" + args[1]);
            if (e != null) out.add(row("position_ms", Long.valueOf(e[0]), "duration_ms", Long.valueOf(e[1])));
            return out;
        }
    }

    static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    static Map<String, Object> channel(long id, String name, String custom, String logo, Long last, Long visible, Long blocked, Long deleted) {
        return row("id", Long.valueOf(id), "name", name, "custom_name", custom, "logo", logo, "last_turn_on_time", last,
                "is_visible", visible, "is_blocked", blocked, "deleted_time", deleted);
    }

    static WatchItem item(String app, String id, String type, long ago, long pos, long dur) {
        return CwPickerTest.item(app, id, type, ago, pos, dur);
    }

    // ---- SmartTube's text format, made up
    static String stRecord(String num, String title, String id, long pos, long dur) {
        String[] f = new String[23];
        java.util.Arrays.fill(f, "null");
        f[0] = num; f[2] = title; f[3] = id; f[6] = "UCtestchannel0000000000";
        f[7] = "https://i.ytimg.com/vi/" + id + "/hqdefault.jpg"; f[14] = "Test Channel \u2022 1K views \u2022 1 day ago"; f[17] = title; f[19] = "28:14";
        return String.join("&vi;", f) + "&sf;" + pos + "&sf;" + dur + "&sf;1.0";
    }

    static byte[] wuLibrary(String json1, String json2) {
        ByteArrayOutputStream f = new ByteArrayOutputStream();
        byte[][] es = {
            entry("library_00000000-0000-0000-0000-000000000001", stringValue(json1)),
            entry("library_00000000-0000-0000-0000-000000000002", stringValue(json2)),
            entry("dirty_items_00000000-0000-0000-0000-000000000001", stringValue("[{\"imdbId\":\"tt0000099\",\"name\":\"Ignored\",\"lastWatchedAt\":1796730000,\"timeOffset\":100,\"duration\":1000,\"type\":\"movie\"}]")),
            entry("server_clock_offset", varintValue(4, 5))};
        for (byte[] b : es) f.write(b, 0, b.length);
        return f.toByteArray();
    }

    static final String SECRET = "https://stream.example.invalid/play?key=FAKEKEY123";

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        smartTubeAndWuPlay();
        main2(args);
    }

    @SuppressWarnings("unchecked")
    static void smartTubeAndWuPlay() throws Exception {
        // ---------------- SmartTube
        long mtime = NOW - 90000;
        String file = stRecord("1", "Old Video", "AAAAAAAAAAA", 5000, 600000) + "&si;"
                + stRecord("2", "Finished Video", "BBBBBBBBBBB", 598000, 600000) + "&si;"
                + stRecord("3", "Test Video Three", "CCCCCCCCCCC", 134766, 1766000) + "&si;"
                + stRecord("4", "Just Opened", "DDDDDDDDDDD", 0, 600000);
        List<WatchItem> st = SmartTubeReader.parse(file, mtime);
        CwKit.eq("smarttube: one candidate, the newest started and unfinished video", 1, st.size());
        WatchItem sv = st.get(0);
        CwKit.eq("smarttube: id", "CCCCCCCCCCC", sv.itemId);
        CwKit.eq("smarttube: title", "Test Video Three", sv.title);
        CwKit.eq("smarttube: position", 134766L, sv.positionMs);
        CwKit.eq("smarttube: duration", 1766000L, sv.durationMs);
        CwKit.eq("smarttube: the file's own date", mtime, sv.lastWatchedMs);
        CwKit.eq("smarttube: widescreen picture", "https://i.ytimg.com/vi/CCCCCCCCCCC/maxresdefault.jpg", sv.backdropUrl);
        CwKit.eq("smarttube: fallback picture", "https://i.ytimg.com/vi/CCCCCCCCCCC/hqdefault.jpg", sv.posterUrl);
        CwKit.check("smarttube: letters when there is nothing to draw", sv.plainArt && "video".equals(sv.type) && "smarttube".equals(sv.app));
        CwKit.eq("smarttube: nothing started: no card", 0, SmartTubeReader.parse(stRecord("1", "T", "AAAAAAAAAAA", 0, 100), mtime).size());
        CwKit.eq("smarttube: garbage records are skipped", 1, SmartTubeReader.parse("junk&si;a&sf;b&sf;c&si;" + stRecord("1", "Good", "EEEEEEEEEEE", 1000, 100000), mtime).size());
        CwKit.eq("smarttube: empty file", 0, SmartTubeReader.parse("", mtime).size());
        String shifted = stRecord("1", "Shifted", "FFFFFFFFFFF", 1000, 100000).replace("&vi;FFFFFFFFFFF&vi;", "&vi;x&vi;FFFFFFFFFFF&vi;");
        CwKit.eq("smarttube: the video id is only taken from its own field: if it has moved, no card", 0, SmartTubeReader.parse(shifted, mtime).size());
        // an 11-letter one-word title must never become the video id
        String oneWord = stRecord("1", "Documentary", "HHHHHHHHHHH", 1000, 100000).replace("&vi;HHHHHHHHHHH&vi;", "&vi;&vi;");
        CwKit.eq("smarttube: an 11-letter one-word title is not taken for an id", 0, SmartTubeReader.parse(oneWord, mtime).size());
        CwKit.eq("smarttube: title \"null\" is skipped", 0, SmartTubeReader.parse(stRecord("1", "null", "AAAAAAAAAAA", 1000, 100000), mtime).size());
        // A resumed video: field 2 is "null" and the title is only in field 17 (seen on the stick)
        String resumed = stRecord("0", "null", "GGGGGGGGGGG", 1000, 100000).replaceFirst("(?s)^((?:[^&]*&vi;){17})null", "$1Resumed Title");
        List<WatchItem> rs = SmartTubeReader.parse(resumed, mtime);
        CwKit.check("smarttube: a resumed video's title comes from field 17", rs.size() == 1 && "Resumed Title".equals(rs.get(0).title));
        // the newest file of several accounts is used; its name is never kept
        File sd = Files.createTempDirectory("st").toFile();
        File older = new File(sd, "acct-one" + SmartTubeReader.SUFFIX), newer = new File(sd, "acct-two" + SmartTubeReader.SUFFIX);
        Files.write(older.toPath(), stRecord("1", "From Older", "AAAAAAAAAAA", 60000, 1000000).getBytes(StandardCharsets.UTF_8));
        Files.write(newer.toPath(), stRecord("1", "From Newer", "BBBBBBBBBBB", 60000, 1000000).getBytes(StandardCharsets.UTF_8));
        Files.write(new File(sd, "other_file").toPath(), "x".getBytes());
        older.setLastModified(NOW - 9000000L); newer.setLastModified(NOW - 90000L);
        List<WatchItem> sd1 = SmartTubeReader.readDir(sd);
        CwKit.eq("smarttube: the most recently modified account file is read", "From Newer", sd1.get(0).title);
        CwKit.eq("smarttube: its date is the file's", NOW - 90000L, sd1.get(0).lastWatchedMs);
        CwKit.check("smarttube: nothing about the file name in the item", !sd1.get(0).launch.toString().contains("acct") && !sd1.get(0).toString().contains("acct"));
        CwKit.eq("smarttube: no folder or no file: nothing", 0, SmartTubeReader.readDir(new File(sd, "none")).size());

        // ---------------- WuPlay
        String lib1 = "[{\"imdbId\":\"tt0000031\",\"type\":\"movie\",\"name\":\"Test Film Thirty-One\",\"poster\":\"https://image.example.invalid/p31.jpg\","
                + "\"timeOffset\":1200,\"duration\":6000,\"lastWatchedAt\":1796727600,\"updatedAt\":1796727700,"
                + "\"lastStream\":{\"url\":\"" + SECRET + "\",\"name\":\"s\"},\"lastStreamKey\":\"" + SECRET + "\"},"
                + "{\"imdbId\":\"tt0000032\",\"type\":\"series\",\"name\":\"Test Show Thirty-Two\",\"season\":2,\"episode\":4,"
                + "\"timeOffset\":300,\"duration\":2400,\"lastWatchedAt\":1796724000,\"poster\":\"http://image.example.invalid/p32.jpg\",\"lastStream\":{\"url\":\"" + SECRET + "\"}},"
                + "{\"imdbId\":\"tt0000033\",\"type\":\"series\",\"name\":\"By Video Id\",\"videoId\":\"tt0000033:1:7\",\"timeOffset\":300,\"duration\":2400,\"lastWatchedAt\":1796720000},"
                + "{\"imdbId\":\"tt0000034\",\"type\":\"series\",\"name\":\"No Episode Info\",\"timeOffset\":300,\"duration\":2400,\"lastWatchedAt\":1796710000},"
                + "{\"imdbId\":\"tt0000035\",\"type\":\"movie\",\"name\":\"\",\"timeOffset\":300,\"duration\":2400,\"lastWatchedAt\":1796710000},"
                + "{\"imdbId\":\"tt0000036\",\"type\":\"movie\",\"name\":\"Never Watched\",\"timeOffset\":0,\"duration\":2400,\"lastWatchedAt\":0}]";
        String lib2 = "[{\"imdbId\":\"tt0000031\",\"type\":\"movie\",\"name\":\"Test Film Thirty-One\",\"timeOffset\":3000,\"duration\":6000,\"lastWatchedAt\":1796729000}]";
        List<WatchItem> wu = WuPlayReader.parse(wuLibrary(lib1, lib2));
        Map<String, WatchItem> w = by(wu);
        CwKit.eq("wuplay: titles from every profile, one each, empty/never watched/ignored keys left out", 4, wu.size());
        CwKit.eq("wuplay: the profile that watched it last decides", 3000000L, w.get("tt0000031").positionMs);
        CwKit.eq("wuplay: seconds become milliseconds (time)", 1796729000000L, w.get("tt0000031").lastWatchedMs);
        CwKit.eq("wuplay: seconds become milliseconds (length)", 6000000L, w.get("tt0000031").durationMs);
        CwKit.eq("wuplay: series by season and episode", "tt0000032:2:4", w.get("tt0000032").videoId);
        CwKit.eq("wuplay: ... season", 2, w.get("tt0000032").season);
        CwKit.eq("wuplay: series by video id", 7, w.get("tt0000033").episode);
        CwKit.eq("wuplay: series with neither: treated as the title", "tt0000034", w.get("tt0000034").videoId);
        CwKit.check("wuplay: an http poster is dropped", w.get("tt0000032").posterUrl == null);
        CwKit.eq("wuplay: background by IMDb id", "https://images.metahub.space/background/medium/tt0000031/img", w.get("tt0000031").backdropUrl);
        CwKit.check("wuplay: ignored key not read", !w.containsKey("tt0000099"));
        CwKit.check("wuplay: finished at 95%", w.get("tt0000031").finishAt == 0.95);
        StringBuilder all = new StringBuilder();
        for (WatchItem x : wu) all.append(x.launch).append(x.title).append(x.posterUrl).append(x.backdropUrl).append(x.logoUrl).append(x.videoId).append(x.episodeTitle).append(x.art);
        CwKit.check("wuplay: the stream address and key are in no field of any item", !all.toString().contains("FAKEKEY") && !all.toString().contains("stream.example"));

        // the whole run: the secret reaches no card, no index, no log line, no status, no saved record
        File dir = Files.createTempDirectory("cwwu").toFile();
        CwRowTest.FakeStore store = new CwRowTest.FakeStore();
        Runner.Env env = CwRunnerTest.env(dir, "<map><string name=\"cw_app_stremio\">0</string></map>", false, store);
        env.wuplayLibrary = new File(dir, "library.pb");
        Files.write(env.wuplayLibrary.toPath(), wuLibrary(lib1, lib2));
        env.smartTubeDir = sd;
        CwRunnerTest.FakeArt art = new CwRunnerTest.FakeArt();
        art.provisional = false;
        env.art = art;
        env.available = new HashSet<String>(Arrays.asList("stremio", "wuplay", "smarttube"));
        Runner.Outcome o = Runner.run(env);
        Map<String, Object> idx = Json.map(Json.map(Json.parse(CwRunnerTest.read(new File(env.cwDir, "cards.json")))).get("cards"));
        CwKit.eq("run: SmartTube's video (newest file date is old, so last) and two WuPlay titles", 3, idx.size());
        CwKit.check("run: WuPlay's two newest are cards", idx.containsKey(WatchItem.cardId("wuplay", "tt0000031")) && idx.containsKey(WatchItem.cardId("wuplay", "tt0000032")));
        StringBuilder seen = new StringBuilder(CwRunnerTest.read(new File(env.cwDir, "cards.json"))).append(o.line()).append(CwRunnerTest.read(new File(env.cwDir, "status")));
        for (Store.Record r : store.ours.values()) seen.append(new String(r.data, StandardCharsets.ISO_8859_1));
        CwKit.check("run: the stream address and key appear nowhere (cards, index, log line, status)", !seen.toString().contains("FAKEKEY") && !seen.toString().contains("stream.example"));
        CwKit.check("run: the account name appears nowhere", !seen.toString().contains("acct-"));
        env.available = new HashSet<String>(Arrays.asList("stremio"));
        Runner.run(env);
        idx = Json.map(Json.map(Json.parse(CwRunnerTest.read(new File(env.cwDir, "cards.json")))).get("cards"));
        CwKit.eq("run: SmartTube and WuPlay not available: no cards", 0, idx.size());
        env.available = null;
        Files.write(env.prefs.toPath(), "<map><string name=\"cw_app_stremio\">0</string><string name=\"cw_app_wuplay\">0</string></map>".getBytes(StandardCharsets.UTF_8));
        Runner.run(env);
        idx = Json.map(Json.map(Json.parse(CwRunnerTest.read(new File(env.cwDir, "cards.json")))).get("cards"));
        CwKit.check("run: WuPlay's switch off: only SmartTube's card", idx.size() == 1 && idx.containsKey(WatchItem.cardId("smarttube", "BBBBBBBBBBB")));
        Files.write(env.prefs.toPath(), "<map><string name=\"cw_app_stremio\">0</string><string name=\"cw_app_smarttube\">0</string></map>".getBytes(StandardCharsets.UTF_8));
        Runner.run(env);
        idx = Json.map(Json.map(Json.parse(CwRunnerTest.read(new File(env.cwDir, "cards.json")))).get("cards"));
        CwKit.check("run: SmartTube's switch off: no SmartTube card", !idx.containsKey(WatchItem.cardId("smarttube", "BBBBBBBBBBB")) && idx.size() == 3);
    }

    @SuppressWarnings("unchecked")
    public static void main2(String[] args) throws Exception {
        // ---------------- Nuvio: the DataStore file
        List<WatchItem> nv = NuvioReader.parse(dataStore(CwKit.text("nuvio_watch_progress.json")));
        Map<String, WatchItem> n = by(nv);
        CwKit.eq("nuvio: one entry per show or film (6), bare and never-watched entries skipped", 6, nv.size());
        CwKit.check("nuvio: an entry with no name is skipped", !n.containsKey("tt0000014"));
        CwKit.check("nuvio: an entry with no watch time is skipped", !n.containsKey("tt0000017"));
        WatchItem e = n.get("tt0000011");
        CwKit.eq("nuvio: the newest episode of a show is kept", "tt0000011:1:2", e.videoId);
        CwKit.eq("nuvio: app", "nuvio", e.app);
        CwKit.eq("nuvio: series type", "series", e.type);
        CwKit.eq("nuvio: title", "Test Show Eleven", e.title);
        CwKit.eq("nuvio: episode title", "Pilot Two", e.episodeTitle);
        CwKit.eq("nuvio: season", 1, e.season);
        CwKit.eq("nuvio: episode", 2, e.episode);
        CwKit.eq("nuvio: position", 600000L, e.positionMs);
        CwKit.eq("nuvio: duration", 2400000L, e.durationMs);
        CwKit.eq("nuvio: last watched", NOW - H, e.lastWatchedMs);
        CwKit.eq("nuvio: its own backdrop", "https://img.example.invalid/backdrop/tt0000011.jpg", e.backdropUrl);
        CwKit.eq("nuvio: its own logo", "https://img.example.invalid/logo/tt0000011.png", e.logoUrl);
        CwKit.eq("nuvio: its own poster", "https://img.example.invalid/poster/tt0000011.jpg", e.posterUrl);
        CwKit.eq("nuvio: tap data is the title and its kind only", "[type, metaId, videoId]", new ArrayList<String>(e.launch.keySet()).toString());
        WatchItem f = n.get("tt0000012");
        CwKit.eq("nuvio: film type", "movie", f.type);
        CwKit.eq("nuvio: film video id is the title id", "tt0000012", f.videoId);
        CwKit.check("nuvio: no episode text for a film", f.episodeTitle == null && f.season == 0);
        CwKit.check("nuvio: 91% is finished (Nuvio's line is 90%)", n.get("tt0000013").finished());
        CwKit.check("nuvio: 17% is not", !f.finished());
        CwKit.eq("nuvio: no pictures in the entry: the artwork service by IMDb id",
                "https://images.metahub.space/background/medium/tt0000015/img", n.get("tt0000015").backdropUrl);
        CwKit.eq("nuvio: ... and its logo", "https://images.metahub.space/logo/medium/tt0000015/img", n.get("tt0000015").logoUrl);
        CwKit.check("nuvio: an http poster is dropped", n.get("tt0000018").posterUrl == null);
        CwKit.check("nuvio: a finished episode is finished", n.get("tt0000016").finished() && n.get("tt0000016").isSeries());
        CwKit.eq("nuvio: no progress key: no items", 0, NuvioReader.parse(dataStore(null)).size());
        CwKit.eq("nuvio: empty file: no items", 0, NuvioReader.parse(new byte[0]).size());
        for (String bad : new String[] {"{{{", "[1,2]"}) {
            boolean threw = false;
            int got = -1;
            try { got = NuvioReader.parse(dataStore(bad)).size(); } catch (java.io.IOException ex) { threw = true; }
            CwKit.check("nuvio: a damaged progress text (" + bad + ") is an error or nothing, never a crash", threw || got == 0);
        }
        byte[] whole = dataStore(CwKit.text("nuvio_watch_progress.json"));
        for (int cut : new int[] {1, 7, whole.length / 2, whole.length - 1}) {
            boolean ok = true;
            try { NuvioReader.parse(Arrays.copyOf(whole, cut)); } catch (java.io.IOException ex) { /* a clean refusal is fine */ } catch (RuntimeException ex) { ok = false; }
            CwKit.check("nuvio: a file cut at " + cut + " is refused cleanly", ok);
        }
        // finishAt travels with copies
        CwKit.eq("nuvio: finish line survives a copy", 0.90, e.copy().finishAt);

        // ---------------- TiviMate: the statements, then the choosing
        for (String sql : new String[] {TiviMateReader.CHANNELS, TiviMateReader.MOVIES, TiviMateReader.SERIES, TiviMateReader.EPISODE}) {
            String low = sql.toLowerCase();
            CwKit.check("tivimate: statement is a SELECT with named columns", low.startsWith("select ") && !low.contains("*"));
            CwKit.check("tivimate: statement never touches the list logins or an address column",
                    !low.contains("playlist") && !low.matches(".*\\burl\\b.*") && !low.contains("password") && !low.contains("username"));
            CwKit.check("tivimate: statement is allowed", TiviMateReader.allowed(sql));
        }
        CwKit.check("tivimate: any other statement is refused", !TiviMateReader.allowed("SELECT url FROM playlists") && !TiviMateReader.allowed("SELECT * FROM channels"));
        String src = new String(Files.readAllBytes(new File("cw/src/com/metaljay/cw/SqlTivi.java").toPath()), StandardCharsets.UTF_8).toLowerCase();
        CwKit.check("tivimate: the Android side holds no SQL of its own and opens read only",
                !src.contains("select ") && !src.contains("playlist") && src.contains("open_readonly") && !src.contains("open_readwrite"));

        File td = Files.createTempDirectory("tivi").toFile();
        File tdb0 = new File(td, "TvPlayer.db");
        CwKit.check("tivimate: no database file: not opened", !TiviMateReader.canOpen(tdb0));
        Files.write(tdb0.toPath(), new byte[] {1});
        CwKit.check("tivimate: database without its journal files: not opened (root would create them)", !TiviMateReader.canOpen(tdb0));
        Files.write(new File(td, "TvPlayer.db-wal").toPath(), new byte[] {1});
        CwKit.check("tivimate: only the -wal file: not opened", !TiviMateReader.canOpen(tdb0));
        Files.write(new File(td, "TvPlayer.db-shm").toPath(), new byte[] {1});
        CwKit.check("tivimate: both journal files there: opened", TiviMateReader.canOpen(tdb0));
        for (String sfx : new String[] {"", "-wal", "-shm"}) {
            File real = new File(td, "TvPlayer.db" + sfx), keep = new File(td, "keep" + sfx);
            Files.move(real.toPath(), keep.toPath());
            Files.createSymbolicLink(real.toPath(), keep.toPath());
            CwKit.check("tivimate: TvPlayer.db" + sfx + " is a link: not opened", !TiviMateReader.canOpen(tdb0));
            Files.delete(real.toPath());
            Files.move(keep.toPath(), real.toPath());
        }
        CwKit.check("tivimate: links put back: opened again", TiviMateReader.canOpen(tdb0));

        FakeDb db = new FakeDb();
        db.channels.add(channel(1, "Test Channel 1", null, "http://logo.example.invalid/1.png", Long.valueOf(NOW - 5 * H), Long.valueOf(1), Long.valueOf(0), null));
        db.channels.add(channel(2, "Test Channel 2", "My Two", "https://logo.example.invalid/2.png", Long.valueOf(NOW - 2 * H), Long.valueOf(1), Long.valueOf(0), Long.valueOf(0)));
        db.channels.add(channel(3, "Test Channel 3", "", null, Long.valueOf(NOW - 1 * H), Long.valueOf(0), Long.valueOf(0), null));       // hidden
        db.channels.add(channel(4, "Test Channel 4", null, null, Long.valueOf(NOW - 1 * H), Long.valueOf(1), Long.valueOf(1), null));    // blocked
        db.channels.add(channel(5, "Test Channel 5", null, null, Long.valueOf(NOW - 1 * H), Long.valueOf(1), Long.valueOf(0), Long.valueOf(1796000000000L))); // deleted
        db.channels.add(channel(6, "Test Channel 6", null, null, Long.valueOf(0), Long.valueOf(1), Long.valueOf(0), null));              // never turned on
        db.channels.add(channel(7, "Test Channel 7", null, null, null, Long.valueOf(1), Long.valueOf(0), null));                          // never turned on (null)
        List<WatchItem> tv = TiviMateReader.read(db);
        CwKit.eq("tivimate: one channel: the newest that is visible, not blocked, not deleted", 1, tv.size());
        WatchItem ch = tv.get(0);
        CwKit.eq("tivimate: it is channel 2", "ch:2", ch.itemId);
        CwKit.eq("tivimate: custom name wins", "My Two", ch.title);
        CwKit.eq("tivimate: type", "channel", ch.type);
        CwKit.eq("tivimate: app", "tivimate", ch.app);
        CwKit.eq("tivimate: time", NOW - 2 * H, ch.lastWatchedMs);
        CwKit.eq("tivimate: the logo is the picture", "https://logo.example.invalid/2.png", ch.posterUrl);
        CwKit.check("tivimate: may be drawn as plain text", ch.plainArt);
        db.channels.get(1).put("custom_name", "  ");
        CwKit.eq("tivimate: a blank custom name falls back to the name", "Test Channel 2", TiviMateReader.read(db).get(0).title);
        db.channels.get(1).put("is_visible", null);
        CwKit.eq("tivimate: no visible flag counts as visible", "ch:2", TiviMateReader.read(db).get(0).itemId);
        db.channels.get(1).put("deleted_time", Long.valueOf(5));
        CwKit.eq("tivimate: with channel 2 deleted, the next newest (channel 1) is the card", "ch:1", TiviMateReader.read(db).get(0).itemId);
        CwKit.eq("tivimate: an http logo is kept for drawing", "http://logo.example.invalid/1.png", TiviMateReader.read(db).get(0).posterUrl);
        db.channels.get(0).put("logo", "ftp://nope");
        CwKit.check("tivimate: any other kind of address is dropped", TiviMateReader.read(db).get(0).posterUrl == null);
        CwKit.check("tivimate: none of the statements asked for anything but the fixed ones", allFixed(db.asked));
        FakeDb none = new FakeDb();
        CwKit.eq("tivimate: an empty database gives nothing", 0, TiviMateReader.read(none).size());
        FakeDb noVod = new FakeDb(); noVod.noVod = true; noVod.channels.addAll(db.channels);
        CwKit.eq("tivimate: no VOD tables: the channel is still read", 1, TiviMateReader.read(noVod).size());
        FakeDb broken = new FakeDb() { public List<Map<String, Object>> query(String s, String[] a) throws Exception { throw new IllegalStateException("locked"); } };
        CwKit.eq("tivimate: a database that can't be read gives nothing, no crash", 0, TiviMateReader.read(broken).size());

        // films and series
        FakeDb vod = new FakeDb();
        vod.channels.add(channel(1, "Test Channel 1", null, null, Long.valueOf(NOW - 3 * H), Long.valueOf(1), Long.valueOf(0), null));
        vod.movies.add(row("id", Long.valueOf(10), "name", "Test Film Ten", "image", "https://img.example.invalid/m10.jpg", "last_turn_on_time", Long.valueOf(NOW - 1 * H),
                "last_played_position_ms", Long.valueOf(900000), "duration_ms", Long.valueOf(5400000), "deleted_time", null));
        vod.movies.add(row("id", Long.valueOf(11), "name", "Test Film Eleven", "image", null, "last_turn_on_time", Long.valueOf(NOW - 4 * H),
                "last_played_position_ms", Long.valueOf(5400000), "duration_ms", Long.valueOf(5400000), "deleted_time", Long.valueOf(0)));
        vod.movies.add(row("id", Long.valueOf(12), "name", "Test Film Twelve", "image", null, "last_turn_on_time", Long.valueOf(NOW - 4 * H),
                "last_played_position_ms", Long.valueOf(900000), "duration_ms", Long.valueOf(5400000), "deleted_time", Long.valueOf(99)));
        vod.series.add(row("id", Long.valueOf(20), "name", "Test Series Twenty", "image", "https://img.example.invalid/s20.jpg", "last_turn_on_time", Long.valueOf(NOW - 30 * 60000L),
                "last_episode_xc_id", Long.valueOf(555), "deleted_time", null));
        vod.series.add(row("id", Long.valueOf(21), "name", "Test Series Twenty-One", "image", null, "last_turn_on_time", Long.valueOf(NOW - 6 * H),
                "last_episode_xc_id", "777", "deleted_time", null));    // no saved position
        vod.episodes.put("20|555", new long[] {600000, 2400000});
        Map<String, WatchItem> v = by(TiviMateReader.read(vod));
        CwKit.eq("tivimate vod: channel + 2 films + 1 series (deleted film and series without a position left out)", 4, v.size());
        CwKit.eq("tivimate vod: a film's position", 900000L, v.get("movie:10").positionMs);
        CwKit.eq("tivimate vod: a film's duration", 5400000L, v.get("movie:10").durationMs);
        CwKit.eq("tivimate vod: a film's picture", "https://img.example.invalid/m10.jpg", v.get("movie:10").posterUrl);
        CwKit.eq("tivimate vod: a series episode's position", 600000L, v.get("series:20").positionMs);
        CwKit.eq("tivimate vod: ... its episode id", "555", v.get("series:20").videoId);
        CwKit.eq("tivimate vod: ... its type", "series", v.get("series:20").type);
        CwKit.check("tivimate vod: a deleted film is left out", !v.containsKey("movie:12"));
        CwKit.check("tivimate vod: a series with no saved position is left out", !v.containsKey("series:21"));
        // at most one TiviMate card: the newest candidate wins over the channel; a finished film gives way to the next
        List<WatchItem> pick = CardPicker.pick(new ArrayList<WatchItem>(v.values()), new HashMap<String, Long>(), NOW);
        CwKit.eq("tivimate vod: only one card, the most recent partly watched thing (the series)", "[series:20]", CwPickerTest.ids(pick).toString());
        vod.series.clear();
        pick = CardPicker.pick(new ArrayList<WatchItem>(by(TiviMateReader.read(vod)).values()), new HashMap<String, Long>(), NOW);
        CwKit.eq("tivimate vod: without the series the film is newer than the channel", "[movie:10]", CwPickerTest.ids(pick).toString());
        vod.movies.clear();
        pick = CardPicker.pick(new ArrayList<WatchItem>(by(TiviMateReader.read(vod)).values()), new HashMap<String, Long>(), NOW);
        CwKit.eq("tivimate vod: and with no VOD the channel", "[ch:1]", CwPickerTest.ids(pick).toString());

        // ---------------- picking across apps: disabled or missing apps are skipped
        List<WatchItem> mix = new ArrayList<WatchItem>(Arrays.asList(
                item("nuvio", "n1", "movie", 1 * H, 100000, 1000000),
                item("stremio", "s1", "movie", 2 * H, 100000, 1000000),
                item("tivimate", "t1", "channel", 3 * H, 0, 0),
                item("nuvio", "n2", "movie", 4 * H, 100000, 1000000),
                item("stremio", "s2", "movie", 5 * H, 100000, 1000000)));
        Map<String, Long> noneRemoved = new HashMap<String, Long>();
        CwKit.eq("apps: no check given: every app counts", "[n1, s1, t1]", CwPickerTest.ids(CardPicker.pick(mix, noneRemoved, NOW)).toString());
        Set<String> on = new HashSet<String>(Arrays.asList("stremio", "tivimate"));
        CwKit.eq("apps: Nuvio switched off: its titles are skipped, the next ones take the places", "[s1, t1, s2]", CwPickerTest.ids(CardPicker.pick(mix, noneRemoved, NOW, on)).toString());
        CwKit.eq("apps: nothing available: no cards", "[]", CwPickerTest.ids(CardPicker.pick(mix, noneRemoved, NOW, new HashSet<String>())).toString());
        // 90% (Nuvio) against 95% (Stremio) for the same position
        WatchItem nu = item("nuvio", "n3", "movie", H, 920000, 1000000); nu.finishAt = 0.90;
        WatchItem st = item("stremio", "s3", "movie", H, 920000, 1000000);
        CwKit.eq("apps: 92% is finished for Nuvio and not for Stremio", "[s3]", CwPickerTest.ids(CardPicker.pick(Arrays.asList(nu, st), noneRemoved, NOW)).toString());

        // ---------------- the whole run, with all three apps
        File dir = Files.createTempDirectory("cwapps").toFile();
        CwRowTest.FakeStore store = new CwRowTest.FakeStore();
        Runner.Env env = CwRunnerTest.env(dir, null, false, store);
        env.nuvioProgress = new File(dir, "nuvio.pb");
        Files.write(env.nuvioProgress.toPath(), dataStore(CwKit.text("nuvio_watch_progress.json")));
        FakeDb tdb = new FakeDb();
        tdb.channels.add(channel(2, "Test Channel 2", null, "https://logo.example.invalid/2.png", Long.valueOf(NOW - 10 * 60000L), Long.valueOf(1), Long.valueOf(0), null));
        env.tivimate = tdb;
        CwRunnerTest.FakeArt art = new CwRunnerTest.FakeArt();
        art.provisional = false;
        env.art = art;
        env.available = new HashSet<String>(Arrays.asList("stremio", "nuvio", "tivimate"));
        Runner.Outcome o = Runner.run(env);
        Map<String, Object> idx = Json.map(Json.map(Json.parse(CwRunnerTest.read(new File(env.cwDir, "cards.json")))).get("cards"));
        CwKit.eq("run: three cards in all, TiviMate's channel first, then Nuvio's two", 
                Arrays.asList(WatchItem.cardId("tivimate", "ch:2"), WatchItem.cardId("nuvio", "tt0000011"), WatchItem.cardId("nuvio", "tt0000012")),
                new ArrayList<String>(idx.keySet()));
        CwKit.eq("run: state on", "on", o.state);
        CwKit.eq("run: the Nuvio entry knows its tap data", "nuvio", Json.map(idx.get(WatchItem.cardId("nuvio", "tt0000011"))).get("app"));
        CwKit.eq("run: the Nuvio series entry's type", "series", Json.map(idx.get(WatchItem.cardId("nuvio", "tt0000011"))).get("type"));
        CwKit.check("run: the log line has no titles or ids", !o.line().contains("Test ") && !o.line().contains("tt0000"));

        // the app is disabled on the stick: no card, and its history isn't read
        env.available = new HashSet<String>(Arrays.asList("stremio"));
        tdb.asked.clear();
        o = Runner.run(env);
        idx = Json.map(Json.map(Json.parse(CwRunnerTest.read(new File(env.cwDir, "cards.json")))).get("cards"));
        boolean anyOther = false;
        for (Object c : idx.values()) if (!"stremio".equals(Json.map(c).get("app"))) anyOther = true;
        CwKit.check("run: Nuvio and TiviMate disabled: only Stremio cards", !anyOther && idx.size() == 3);
        CwKit.check("run: ... and TiviMate's database wasn't even asked", tdb.asked.isEmpty());
        CwKit.check("run: ... the old cards were taken out of the row", store.ours.size() == 9);

        // a switch off in the settings, with the app still there
        env.available = new HashSet<String>(Arrays.asList("stremio", "nuvio", "tivimate"));
        Files.write(env.prefs.toPath(), "<map><string name=\"cw_app_nuvio\">0</string></map>".getBytes(StandardCharsets.UTF_8));
        Runner.run(env);
        idx = Json.map(Json.map(Json.parse(CwRunnerTest.read(new File(env.cwDir, "cards.json")))).get("cards"));
        CwKit.check("run: Nuvio's own switch off: TiviMate's channel stays, no Nuvio card",
                idx.containsKey(WatchItem.cardId("tivimate", "ch:2")) && !idx.containsKey(WatchItem.cardId("nuvio", "tt0000011")) && idx.size() == 3);
        Files.write(env.prefs.toPath(), "<map><string name=\"cw_app_tivimate\">0</string></map>".getBytes(StandardCharsets.UTF_8));
        tdb.asked.clear();
        Runner.run(env);
        idx = Json.map(Json.map(Json.parse(CwRunnerTest.read(new File(env.cwDir, "cards.json")))).get("cards"));
        CwKit.check("run: TiviMate's switch off: no TiviMate card and its database isn't asked", !idx.containsKey(WatchItem.cardId("tivimate", "ch:2")) && tdb.asked.isEmpty());

        // a damaged Nuvio file costs only Nuvio's cards
        Files.write(env.prefs.toPath(), "<map/>".getBytes(StandardCharsets.UTF_8));
        Files.write(env.nuvioProgress.toPath(), new byte[] {0x0a, (byte) 0xff, 0x7f});
        o = Runner.run(env);
        CwKit.check("run: a damaged Nuvio file: the other apps still give cards and the status says why",
                o.cards == 3 && o.reason.contains("Nuvio"));
        Files.delete(env.nuvioProgress.toPath());
        o = Runner.run(env);
        CwKit.check("run: no Nuvio file: no error", "on".equals(o.state) && o.reason.isEmpty());

        // a link in place of Nuvio's file is not read
        File target = new File(dir, "elsewhere.pb");
        Files.write(target.toPath(), dataStore(CwKit.text("nuvio_watch_progress.json")));
        Files.createSymbolicLink(env.nuvioProgress.toPath(), target.toPath());
        Runner.run(env);
        idx = Json.map(Json.map(Json.parse(CwRunnerTest.read(new File(env.cwDir, "cards.json")))).get("cards"));
        CwKit.check("run: a link where Nuvio's file should be is not followed", !idx.containsKey(WatchItem.cardId("nuvio", "tt0000011")));

        // plain art: a channel with no logo is still a card (the picture maker is told it may draw the title alone)
        CwKit.eq("art: nothing downloaded and plain allowed: the title alone", Art.PLAIN, Art.plan(false, false, false, true));
        CwKit.eq("art: nothing downloaded and plain not allowed: no picture", Art.NONE, Art.plan(false, false, false));
        CwKit.eq("art: a poster still wins over plain", Art.POSTER, Art.plan(false, false, true, true));

        CwKit.done("Continue Watching apps");
    }

    static boolean allFixed(List<String> asked) {
        for (String s : asked) if (!TiviMateReader.allowed(s)) return false;
        return true;
    }
}
