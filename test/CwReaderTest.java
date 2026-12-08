import com.metaljay.cw.StremioReader;
import com.metaljay.cw.WatchItem;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The Stremio reader against a small made-up core.xml in the same shape as the real one. */
public class CwReaderTest {

    public static void main(String[] args) throws Exception {
        List<WatchItem> items = StremioReader.parse(CwKit.text("stremio_core.xml"));
        Map<String, WatchItem> by = new HashMap<String, WatchItem>();
        for (WatchItem w : items) by.put(w.itemId, w);

        CwKit.eq("7 titles with a watch time (the one never watched is skipped)", 7, items.size());
        CwKit.check("never watched: skipped", !by.containsKey("tt0000007"));
        CwKit.check("every entry is flagged removed in the file, and still read", by.containsKey("tt0000001"));

        WatchItem a = by.get("tt0000001");
        CwKit.eq("series: app", "stremio", a.app);
        CwKit.eq("series: type", "series", a.type);
        CwKit.eq("series: title", "Test Show One", a.title);
        CwKit.eq("series: episode id", "tt0000001:2:3", a.videoId);
        CwKit.eq("series: season", 2, a.season);
        CwKit.eq("series: episode", 3, a.episode);
        CwKit.eq("series: position", 600000L, a.positionMs);
        CwKit.eq("series: duration", 2400000L, a.durationMs);
        CwKit.eq("series: last watched (UTC ms)", 1796678798404L, a.lastWatchedMs);
        CwKit.eq("series: 16:9 artwork by IMDb id", "https://images.metahub.space/background/medium/tt0000001/img", a.backdropUrl);
        CwKit.eq("series: poster", "https://img.example.invalid/poster/tt0000001.jpg", a.posterUrl);
        CwKit.check("series: not finished", !a.finished());
        CwKit.eq("series: last stream found", "tt0000001:2:3", a.launch.get("videoId"));
        CwKit.check("series: stream kept for the private index", a.launch.get("stream") != null && a.launch.get("streamTransportUrl") != null);

        WatchItem m = by.get("tt0000002");
        CwKit.eq("film: id is the video", "tt0000002", m.videoId);
        CwKit.eq("film: no episode numbers", 0, m.season);
        CwKit.check("film: stream found", m.launch.get("stream") != null);

        WatchItem f = by.get("tt0000003");
        CwKit.check("finished episode is finished (97.9%)", f.finished());
        CwKit.check("an http poster is dropped (https only)", f.posterUrl == null);
        CwKit.check("no stream saved: none in the link data", f.launch.get("stream") == null);

        WatchItem g = by.get("tt0000004");
        CwKit.eq("film with an empty video id: uses the title id", "tt0000004", g.videoId);
        CwKit.check("98% of a film is finished", g.finished());

        WatchItem h = by.get("tt0000005");
        CwKit.eq("opened for a millisecond: position kept as it is", 1L, h.positionMs);

        WatchItem c = by.get("custom1");
        CwKit.check("a title that isn't an IMDb id has no 16:9 artwork", c.backdropUrl == null);
        CwKit.eq("... but keeps its https poster", "https://img.example.invalid/poster/custom1.jpg", c.posterUrl);
        WatchItem six = by.get("tt0000006");
        CwKit.check("no poster at all: none", six.posterUrl == null && six.backdropUrl != null);

        // Nothing private reaches anything but the launch data
        for (WatchItem w : items) {
            String shown = w.title + "|" + w.videoId + "|" + w.backdropUrl + "|" + w.posterUrl + "|" + w.episodeTitle;
            CwKit.check(w.itemId + ": no stream address or login in anything shown", !shown.contains("SECRET"));
        }

        // Broken or missing input
        CwKit.eq("empty prefs file: no titles", 0, StremioReader.parse("<?xml version='1.0'?><map></map>").size());
        boolean threw = false;
        try { StremioReader.parse("not xml at all"); } catch (java.io.IOException e) { threw = true; }
        CwKit.check("a file that isn't XML gives a clear error", threw);
        CwKit.eq("library_recent that isn't JSON-shaped: no titles", 0,
                StremioReader.parse("<map><string name=\"library_recent\">{\"items\":5}</string></map>").size());

        CwKit.done("Stremio reader");
    }
}
