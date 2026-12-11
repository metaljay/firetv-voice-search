import com.metaljay.cw.Json;
import com.metaljay.stremiovoice.CardTarget;
import com.metaljay.stremiovoice.CwStatus;

import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.Map;
import java.util.zip.Inflater;

/** What a card opens, and the words of the settings status line. */
public class CwAppTest {

    @SuppressWarnings("unchecked")
    static Map<String, Object> entry(String json) { return (Map<String, Object>) Json.parse(json); }

    static String unseal(String b64) throws Exception {
        byte[] z = Base64.getDecoder().decode(b64);
        Inflater inf = new Inflater();
        inf.setInput(z);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        while (!inf.finished()) out.write(buf, 0, inf.inflate(buf));
        return out.toString("UTF-8");
    }

    static String slurp(java.io.File f) throws Exception {
        return f.isFile() ? new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8") : null;
    }

    public static void main(String[] args) throws Exception {
        // a series episode with a stream: the player link
        String stream = "{\"url\":\"https://debrid.example.invalid/dl/x/file.mkv\",\"name\":\"Test\"}";
        Map<String, Object> e = entry("{\"app\":\"stremio\",\"type\":\"series\",\"itemId\":\"tt1\",\"videoId\":\"tt1:2:3\",\"positionMs\":600000,\"nextUp\":false,"
            + "\"launch\":{\"streamTransportUrl\":\"https://addon.example.invalid/m.json\",\"metaTransportUrl\":\"https://v3-cinemeta.strem.io/manifest.json\",\"stream\":" + stream + "}}");
        String link = CardTarget.link(e);
        CwKit.check("series with a stream: Stremio's player link", link != null && link.startsWith("stremio:///player/"));
        String[] parts = link.substring("stremio:///player/".length()).split("/");
        CwKit.eq("player link: six parts", 6, parts.length);
        CwKit.eq("player link: type", "series", parts[3]);
        CwKit.eq("player link: id", "tt1", parts[4]);
        CwKit.eq("player link: episode id (':' encoded like JavaScript does)", "tt1%3A2%3A3", parts[5]);
        CwKit.eq("player link: the stream, deflated and base64'd, decodes to the same JSON",
                Json.write(Json.parse(stream)), unseal(java.net.URLDecoder.decode(parts[0], "UTF-8")));
        CwKit.eq("player link: add-on address", "https%3A%2F%2Faddon.example.invalid%2Fm.json", parts[1]);

        // a film
        Map<String, Object> film = entry("{\"app\":\"stremio\",\"type\":\"movie\",\"itemId\":\"tt2\",\"videoId\":\"tt2\",\"nextUp\":false,"
            + "\"launch\":{\"streamTransportUrl\":\"u\",\"metaTransportUrl\":\"m\",\"stream\":" + stream + "}}");
        String fl = CardTarget.link(film);
        CwKit.check("film with a stream: player link ending with the film's id twice", fl.startsWith("stremio:///player/") && fl.endsWith("/movie/tt2/tt2"));

        // next episode and no stream: the episode's page
        Map<String, Object> nx = entry("{\"app\":\"stremio\",\"type\":\"series\",\"itemId\":\"tt1\",\"videoId\":\"tt1:2:4\",\"nextUp\":true,\"launch\":{\"type\":\"series\",\"metaId\":\"tt1\"}}");
        CwKit.eq("next episode: its page", "stremio:///detail/series/tt1/tt1%3A2%3A4", CardTarget.link(nx));
        Map<String, Object> nx2 = entry("{\"app\":\"stremio\",\"type\":\"series\",\"itemId\":\"tt1\",\"videoId\":\"tt1:2:4\",\"nextUp\":true,\"launch\":{\"stream\":" + stream + "}}");
        CwKit.check("next episode never uses a stream, even if one were there", CardTarget.link(nx2).startsWith("stremio:///detail/"));
        Map<String, Object> bare = entry("{\"app\":\"stremio\",\"type\":\"movie\",\"itemId\":\"tt2\",\"videoId\":\"tt2\",\"nextUp\":false,\"launch\":{\"type\":\"movie\"}}");
        CwKit.eq("no stream saved: the title's page", "stremio:///detail/movie/tt2", CardTarget.link(bare));

        // Nuvio: the title link the results screen uses, started on a fresh task and sent to Nuvio itself
        Map<String, Object> nv = entry("{\"app\":\"nuvio\",\"type\":\"series\",\"itemId\":\"tt0000011\",\"videoId\":\"tt0000011:1:2\"}");
        CwKit.eq("nuvio: a series opens its series link", "nuvio://series/tt0000011", CardTarget.link(nv));
        CwKit.eq("nuvio: a film opens its movie link", "nuvio://movie/tt0000012", CardTarget.link(entry("{\"app\":\"nuvio\",\"type\":\"movie\",\"itemId\":\"tt0000012\"}")));
        CwKit.eq("nuvio: goes to Nuvio's own package", "com.nuvio.tv", CardTarget.packageFor(nv));
        CwKit.check("nuvio: started fresh, as the results screen does", CardTarget.freshStart(nv));
        CwKit.check("nuvio: no id: nothing", CardTarget.link(entry("{\"app\":\"nuvio\",\"type\":\"movie\"}")) == null);
        CwKit.check("nuvio: is not an open-only card", !CardTarget.openOnly(nv));
        CwKit.check("stremio keeps its old way (no package, no fresh start)", CardTarget.packageFor(entry("{\"app\":\"stremio\"}")) == null
                && !CardTarget.freshStart(entry("{\"app\":\"stremio\"}")));
        Map<String, Object> wp = entry("{\"app\":\"wuplay\",\"type\":\"series\",\"itemId\":\"tt0000032\"}");
        CwKit.eq("wuplay: its title link", "wuplay://series/tt0000032", CardTarget.link(wp));
        CwKit.eq("wuplay: sent to WuPlay", "app.wuplay.androidtv", CardTarget.packageFor(wp));
        CwKit.check("wuplay: no fresh start", !CardTarget.freshStart(wp));
        Map<String, Object> sm = entry("{\"app\":\"smarttube\",\"type\":\"video\",\"itemId\":\"CCCCCCCCCCC\",\"positionMs\":134766}");
        CwKit.eq("smarttube: YouTube link from where it was left", "https://www.youtube.com/watch?v=CCCCCCCCCCC&t=134s", CardTarget.link(sm));
        CwKit.eq("smarttube: sent to SmartTube", "org.smarttube.stable", CardTarget.packageFor(sm));
        CwKit.check("smarttube: a bad video id gives no link", CardTarget.link(entry("{\"app\":\"smarttube\",\"itemId\":\"x y&z\"}")) == null);
        // TiviMate: no link at all, the app is just opened
        Map<String, Object> tv = entry("{\"app\":\"tivimate\",\"type\":\"channel\",\"itemId\":\"ch:2\"}");
        CwKit.check("tivimate: no link, open the app", CardTarget.link(tv) == null && CardTarget.openOnly(tv));
        CwKit.eq("tivimate: its package", "ar.tvplayer.tv", CardTarget.packageFor(tv));
        CwKit.check("nothing: not open-only", !CardTarget.openOnly(null));

        // not enough to go on
        CwKit.check("unknown app: nothing", CardTarget.link(entry("{\"app\":\"zzz\",\"type\":\"movie\",\"itemId\":\"a\"}")) == null);
        CwKit.check("no entry: nothing", CardTarget.link(null) == null);
        CwKit.check("no id: nothing", CardTarget.link(entry("{\"app\":\"stremio\",\"type\":\"movie\"}")) == null);

        // status line
        CwKit.eq("status: master off", "Off", CwStatus.line(false, "state=on\n"));
        CwKit.eq("status: on", "On", CwStatus.line(true, "state=on\nreason=\ncards=3\ntime=5\n"));
        CwKit.eq("status: never run yet", "On", CwStatus.line(true, null));
        CwKit.eq("status: paused, in the owner's words", "Continue Watching paused: Amazon's home screen changed",
                CwStatus.line(true, "state=paused\nreason=the saved-card table changed\ncards=0\ntime=5\n"));
        CwKit.check("status: error is plain", CwStatus.line(true, "state=error\nreason=x\n").startsWith("On ("));
        CwKit.check("status: waiting is plain", CwStatus.line(true, "state=waiting\n").contains("waiting"));
        CwKit.eq("status: time", 5L, CwStatus.time("state=on\ntime=5\n"));
        CwKit.eq("status: no time", 0L, CwStatus.time("state=on\n"));
        CwKit.eq("status: garbled time", 0L, CwStatus.time("time=abc\n"));
        CwKit.check("paused() agrees", CwStatus.paused("state=paused\n") && !CwStatus.paused("state=on\n") && !CwStatus.paused(null));

        // the screen file and the wake / sleep request the add-on's script reads
        java.io.File dir = java.nio.file.Files.createTempDirectory("cwscreen").toFile();
        java.io.File screen = new java.io.File(dir, "screen"), req = new java.io.File(dir, "cw_request");
        CwStatus.screenChanged(dir, false, true);
        CwKit.eq("screen off: the screen file says off", "off\n", slurp(screen));
        CwKit.eq("screen off: a sleep request", "sleep\n", slurp(req));
        req.delete();
        CwStatus.screenChanged(dir, true, true);
        CwKit.eq("screen on: the screen file says on", "on\n", slurp(screen));
        CwKit.eq("screen on: a wake request", "wake\n", slurp(req));
        req.delete();
        CwStatus.screenChanged(dir, false, false);
        CwKit.eq("master switch off: the screen file is still kept", "off\n", slurp(screen));
        CwKit.check("master switch off: no request", !req.exists());
        CwKit.check("no leftover temporary files", !new java.io.File(dir, "screen.tmp").exists() && !new java.io.File(dir, "cw_request.tmp").exists());
        CwKit.check("a folder that isn't there: false, no crash", !CwStatus.bridge(new java.io.File(dir, "nope"), "screen", "on"));

        CwKit.done("card target and status");
    }
}
