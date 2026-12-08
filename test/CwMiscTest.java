import com.metaljay.cw.Config;
import com.metaljay.cw.Engine;
import com.metaljay.cw.Json;
import com.metaljay.cw.NextCache;
import com.metaljay.cw.NextEpisode;
import com.metaljay.cw.WatchItem;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Small pieces: the JSON reader/writer, the settings, finding the next episode, and its cache. */
public class CwMiscTest {

    static final long NOW = 1796731200000L;

    static String videosJson() {
        return "[{\"id\":\"tt9:0:1\",\"season\":0,\"episode\":1,\"title\":\"Special\",\"released\":\"2020-01-01T00:00:00.000Z\"},"
             + "{\"id\":\"tt9:1:2\",\"season\":1,\"episode\":2,\"title\":\"Two\",\"released\":\"2020-01-08T00:00:00.000Z\"},"
             + "{\"id\":\"tt9:1:1\",\"season\":1,\"episode\":1,\"name\":\"One\",\"released\":\"2020-01-01T00:00:00.000Z\"},"
             + "{\"id\":\"tt9:2:1\",\"season\":2,\"episode\":1,\"title\":\"Three\",\"released\":\"2021-01-01T00:00:00.000Z\"},"
             + "{\"id\":\"tt9:2:2\",\"season\":2,\"episode\":2,\"title\":\"Not yet\",\"released\":\"2027-01-01T00:00:00.000Z\"},"
             + "{\"broken\":true}]";
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        // JSON
        Object o = Json.parse("{\"a\":[1,2.5,\"x\\n\\u00e9\",null,true,false],\"b\":{\"c\":-3},\"d\":\"\"}");
        Map<String, Object> m = Json.map(o);
        CwKit.eq("json: integer", Long.valueOf(1), Json.list(m.get("a")).get(0));
        CwKit.eq("json: fraction", Double.valueOf(2.5), Json.list(m.get("a")).get(1));
        CwKit.eq("json: escapes", "x\né", Json.list(m.get("a")).get(2));
        CwKit.eq("json: negative", Long.valueOf(-3), Json.map(m.get("b")).get("c"));
        CwKit.eq("json: write then read gives the same text", Json.write(o), Json.write(Json.parse(Json.write(o))));
        CwKit.eq("json: key order kept", "{\"z\":1,\"a\":2}", Json.write(Json.parse(" { \"z\" : 1 , \"a\" : 2 } ")));
        for (String bad : new String[] {"", "{", "[1,", "{\"a\" 1}", "tru", "{\"a\":1} x"}) {
            boolean threw = false;
            try { Json.parse(bad); } catch (RuntimeException e) { threw = true; }
            CwKit.check("json: rejects \"" + bad + "\"", threw);
        }

        // Config: everything is on unless switched off; the app's saved text style
        Config none = Config.parse(null);
        CwKit.check("config: default on", none.master() && none.appOn("stremio") && "b".equals(none.mode()));
        Config cfg = Config.parse("<map><string name=\"cw_app_stremio\">0</string><string name=\"cw_mode\">a</string><string name=\"target\">nuvio</string></map>");
        CwKit.check("config: one app off, others on", !cfg.appOn("stremio") && cfg.appOn("nuvio") && cfg.master());
        CwKit.eq("config: mode a", "a", cfg.mode());
        Config off = Config.parse("<map><string name=\"cw_master\">0</string></map>");
        CwKit.check("config: master off turns every app off", !off.master() && !off.appOn("stremio") && !off.appOn("tivimate"));
        CwKit.eq("config: unknown mode text means the default", "b", Config.parse("<map><string name=\"cw_mode\">zzz</string></map>").mode());

        // next episode
        List<NextEpisode.Video> vs = NextEpisode.parseVideos(Json.list(Json.parse(videosJson())));
        CwKit.eq("videos: the broken entry is skipped", 5, vs.size());
        CwKit.eq("next: after S1E1 is S1E2 (list is out of order)", "tt9:1:2", NextEpisode.after(vs, "tt9:1:1", NOW).id);
        CwKit.eq("next: after the last episode of a season is the next season", "tt9:2:1", NextEpisode.after(vs, "tt9:1:2", NOW).id);
        CwKit.check("next: an episode not yet aired isn't offered", NextEpisode.after(vs, "tt9:2:1", NOW) == null);
        CwKit.check("next: an unknown episode gives nothing", NextEpisode.after(vs, "tt9:5:5", NOW) == null);
        CwKit.check("next: specials (season 0) are never offered or followed", NextEpisode.after(vs, "tt9:0:1", NOW) == null && !"tt9:0:1".equals(NextEpisode.after(vs, "tt9:1:1", NOW).id));
        CwKit.eq("next: name used when there is no title", "One", vs.get(2).title);

        // resolving next episodes for finished series
        final int[] asked = {0};
        Engine.Meta meta = new Engine.Meta() {
            public List<NextEpisode.Video> videos(String id) throws IOException {
                asked[0]++;
                if (id.equals("offline")) throw new IOException("no network");
                return NextEpisode.parseVideos(Json.list(Json.parse(videosJson())));
            }
        };
        WatchItem fin = series("tt9", "tt9:1:1", NOW - 1000, 2400000, 2400000);
        WatchItem part = series("tt8", "tt8:1:1", NOW - 2000, 600000, 2400000);
        WatchItem off2 = series("offline", "offline:1:1", NOW - 3000, 2400000, 2400000);
        WatchItem film = series("tt7", "tt7", NOW - 4000, 6000000, 6000000);
        film.type = "movie";
        List<WatchItem> all = new ArrayList<WatchItem>();
        all.add(fin); all.add(part); all.add(off2); all.add(film);
        Engine.resolveNext(all, NOW, meta);
        CwKit.check("resolve: finished episode gets its next", fin.next != null && "tt9:1:2".equals(fin.next.videoId) && fin.next.season == 1 && fin.next.episode == 2);
        CwKit.eq("resolve: the next episode's title", "Two", fin.next.episodeTitle);
        CwKit.check("resolve: next carries only the title-level link data, no stream", "tt9:1:2".equals(fin.next.launch.get("videoId")) && !fin.next.launch.containsKey("stream"));
        CwKit.check("resolve: partly watched isn't looked up", part.next == null && !part.nextUnknown);
        CwKit.check("resolve: network failure marks it unknown", off2.next == null && off2.nextUnknown);
        CwKit.check("resolve: films are never looked up", film.next == null);
        CwKit.eq("resolve: only the two finished series were asked about", 2, asked[0]);
        WatchItem old = series("tt9", "tt9:1:1", NOW - 40L * 86400000, 2400000, 2400000);
        asked[0] = 0;
        List<WatchItem> oldL = new ArrayList<WatchItem>();
        oldL.add(old);
        Engine.resolveNext(oldL, NOW, meta);
        CwKit.eq("resolve: titles untouched for 30+ days aren't looked up", 0, asked[0]);

        // the cache
        NextCache cache = new NextCache(null);
        CwKit.check("cache: empty at first", cache.get("tt9", NOW) == null);
        cache.put("tt9", NextCache.slim(Json.list(Json.parse(videosJson()))), NOW);
        NextCache reload = new NextCache(cache.toJson());
        CwKit.check("cache: kept in the file", reload.get("tt9", NOW + 1000) != null);
        CwKit.eq("cache: the episodes survive", 5, NextEpisode.parseVideos(reload.get("tt9", NOW + 1000)).size());
        CwKit.check("cache: expires after 12 hours", reload.get("tt9", NOW + 13L * 3600000) == null);
        CwKit.check("cache: a damaged file is just empty", new NextCache("{{{{").get("tt9", NOW) == null);
        for (int i = 0; i < 40; i++) cache.put("x" + i, new ArrayList<Object>(), NOW);
        CwKit.check("cache: stays small", Json.map(Json.parse(cache.toJson())).size() <= 30);

        CwKit.done("Continue Watching small-piece");
    }

    static WatchItem series(String id, String video, long last, long pos, long dur) {
        WatchItem w = new WatchItem();
        w.app = "stremio"; w.itemId = id; w.type = "series"; w.title = "T " + id; w.videoId = video;
        w.lastWatchedMs = last; w.positionMs = pos; w.durationMs = dur;
        return w;
    }
}
