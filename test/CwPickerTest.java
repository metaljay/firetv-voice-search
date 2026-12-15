import com.metaljay.cw.CardPicker;
import com.metaljay.cw.WatchItem;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Which titles get a card: 3 in total, TiviMate at most 1, next episode or partly watched, 95% done, 30 days, removed. */
public class CwPickerTest {

    static final long NOW = 1796731200000L;            // 2026-12-08 12:00 UTC
    static final long H = 3600000L, DAY = 24 * H;

    static WatchItem item(String app, String id, String type, long ago, long pos, long dur) {
        WatchItem w = new WatchItem();
        w.app = app; w.itemId = id; w.type = type; w.title = "Title " + id; w.videoId = id;
        w.lastWatchedMs = NOW - ago; w.positionMs = pos; w.durationMs = dur;
        return w;
    }

    static List<String> ids(List<WatchItem> l) {
        List<String> out = new ArrayList<String>();
        for (WatchItem w : l) out.add(w.itemId + (w.nextUp ? "+next" : ""));
        return out;
    }

    static List<WatchItem> list(WatchItem... w) {
        List<WatchItem> l = new ArrayList<WatchItem>();
        for (WatchItem x : w) l.add(x);
        return l;
    }

    static final Map<String, Long> NONE = new HashMap<String, Long>();

    public static void main(String[] args) {
        // 3 in total, newest first, whichever apps they come from
        List<WatchItem> five = list(
            item("stremio", "a", "movie", 5 * H, 100000, 1000000),
            item("nuvio", "b", "movie", 1 * H, 100000, 1000000),
            item("smarttube", "c", "video", 3 * H, 100000, 1000000),
            item("stremio", "d", "movie", 2 * H, 100000, 1000000),
            item("wuplay", "e", "movie", 4 * H, 100000, 1000000));
        CwKit.eq("three cards in total, most recent first", "[b, d, c]", ids(CardPicker.pick(five, NONE, NOW)).toString());
        CwKit.eq("fewer than three titles: all of them", "[b]", ids(CardPicker.pick(five.subList(1, 2), NONE, NOW)).toString());
        CwKit.eq("no titles: no cards", "[]", ids(CardPicker.pick(new ArrayList<WatchItem>(), NONE, NOW)).toString());

        // TiviMate takes at most one of the three
        List<WatchItem> tv = list(
            item("tivimate", "ch1", "channel", 1 * H, 0, 0),
            item("tivimate", "ch2", "channel", 2 * H, 0, 0),
            item("stremio", "a", "movie", 3 * H, 100000, 1000000),
            item("nuvio", "b", "movie", 4 * H, 100000, 1000000),
            item("smarttube", "c", "video", 5 * H, 100000, 1000000));
        CwKit.eq("TiviMate counts once even with two channels", "[ch1, a, b]", ids(CardPicker.pick(tv, NONE, NOW)).toString());
        CwKit.eq("TiviMate alone gives one card", "[ch1]", ids(CardPicker.pick(tv.subList(0, 2), NONE, NOW)).toString());
        List<WatchItem> tvOld = list(
            item("tivimate", "ch1", "channel", 40 * DAY, 0, 0),
            item("stremio", "a", "movie", 3 * H, 100000, 1000000));
        CwKit.eq("a TiviMate channel unwatched for 40 days is gone", "[a]", ids(CardPicker.pick(tvOld, NONE, NOW)).toString());

        // partly watched episode stays; once finished, the next episode takes its place
        WatchItem ep = item("stremio", "s1", "series", 2 * H, 600000, 2400000);
        ep.title = "Show"; ep.videoId = "s1:2:3"; ep.season = 2; ep.episode = 3;
        List<WatchItem> got = CardPicker.pick(list(ep), NONE, NOW);
        CwKit.eq("partly watched episode is shown as it is", "[s1]", ids(got).toString());
        CwKit.check("... at the same spot", got.get(0).positionMs == 600000 && "s1:2:3".equals(got.get(0).videoId));

        WatchItem done = item("stremio", "s2", "series", 2 * H, 2350000, 2400000);
        done.title = "Show Two"; done.videoId = "s2:1:4"; done.season = 1; done.episode = 4;
        WatchItem nx = new WatchItem();
        nx.videoId = "s2:1:5"; nx.season = 1; nx.episode = 5; nx.episodeTitle = "Five"; nx.launch.put("videoId", "s2:1:5");
        done.next = nx;
        got = CardPicker.pick(list(done), NONE, NOW);
        CwKit.eq("finished episode is replaced by the next one", "[s2+next]", ids(got).toString());
        CwKit.check("... the next episode, from the start", got.get(0).nextUp && got.get(0).episode == 5 && got.get(0).positionMs == 0
                && "s2:1:5".equals(got.get(0).videoId) && "Show Two".equals(got.get(0).title));
        CwKit.check("... it keeps the time the last episode was watched", got.get(0).lastWatchedMs == done.lastWatchedMs);
        CwKit.check("... and never carries the finished episode's stream", !got.get(0).launch.containsKey("stream"));

        WatchItem noMore = item("stremio", "s3", "series", 2 * H, 2350000, 2400000);
        CwKit.eq("finished last episode, nothing after it: no card", "[]", ids(CardPicker.pick(list(noMore), NONE, NOW)).toString());
        WatchItem offline = item("stremio", "s4", "series", 2 * H, 2350000, 2400000);
        offline.nextUnknown = true;
        CwKit.eq("next episode couldn't be looked up: the finished one is shown", "[s4]", ids(CardPicker.pick(list(offline), NONE, NOW)).toString());

        // finished at 95%
        CwKit.eq("a film at 95% is finished: no card", "[]", ids(CardPicker.pick(list(item("stremio", "m", "movie", H, 950, 1000)), NONE, NOW)).toString());
        WatchItem barely = item("stremio", "m", "movie", H, 94900, 100000);
        CwKit.eq("94.9% of a long film still shows", "[m]", ids(CardPicker.pick(list(barely), NONE, NOW)).toString());

        // just opened
        CwKit.eq("opened for a moment (under 30 s): no card", "[]", ids(CardPicker.pick(list(item("stremio", "o", "movie", H, 1, 5000000)), NONE, NOW)).toString());
        CwKit.eq("never watched at all: no card", "[]", ids(CardPicker.pick(list(item("stremio", "o", "movie", NOW, 0, 0)), NONE, NOW)).toString());

        // 30 days
        CwKit.eq("29 days old still shows", "[x]", ids(CardPicker.pick(list(item("stremio", "x", "movie", 29 * DAY, 100000, 1000000)), NONE, NOW)).toString());
        CwKit.eq("31 days old is gone", "[]", ids(CardPicker.pick(list(item("stremio", "x", "movie", 31 * DAY, 100000, 1000000)), NONE, NOW)).toString());

        // removed stays hidden until watched again
        WatchItem r = item("stremio", "r", "movie", 5 * H, 100000, 1000000);
        Map<String, Long> removed = new HashMap<String, Long>();
        removed.put(r.cardId(), Long.valueOf(NOW - 2 * H));
        CwKit.eq("removed after it was last watched: hidden", "[]", ids(CardPicker.pick(list(r), removed, NOW)).toString());
        WatchItem again = item("stremio", "r", "movie", 1 * H, 150000, 1000000);
        CwKit.eq("watched again after the removal: back", "[r]", ids(CardPicker.pick(list(again), removed, NOW)).toString());
        Map<String, Long> other = new HashMap<String, Long>();
        other.put(WatchItem.cardId("nuvio", "r"), Long.valueOf(NOW));
        CwKit.eq("another app's title with the same id isn't hidden", "[r]", ids(CardPicker.pick(list(r), other, NOW)).toString());

        // one card per title
        WatchItem d1 = item("stremio", "dup", "movie", 1 * H, 100000, 1000000);
        WatchItem d2 = item("stremio", "dup", "movie", 2 * H, 200000, 1000000);
        CwKit.eq("the same title twice gives one card (the newer)", "[dup]", ids(CardPicker.pick(list(d2, d1), NONE, NOW)).toString());
        CwKit.check("... and it is the newer one", CardPicker.pick(list(d2, d1), NONE, NOW).get(0).positionMs == 100000);

        // card ids are stable and opaque
        CwKit.eq("card id is stable", WatchItem.cardId("stremio", "tt1"), WatchItem.cardId("stremio", "tt1"));
        CwKit.check("card id differs per app", !WatchItem.cardId("stremio", "tt1").equals(WatchItem.cardId("nuvio", "tt1")));
        CwKit.check("card id doesn't contain the title id", !WatchItem.cardId("stremio", "tt1234567").contains("1234567") && WatchItem.cardId("stremio", "tt1").length() == 12);

        // the owner's choices: how many cards (1 to 6) and how many days
        long dayMs = 24L * 60 * 60 * 1000;
        List<WatchItem> eight = new ArrayList<WatchItem>();
        String[] apps = {"stremio", "nuvio", "smarttube", "wuplay"};
        for (int i = 0; i < 8; i++) eight.add(item(apps[i % 4], "t" + i, "movie", (i + 1) * H, 100000, 1000000));
        CwKit.eq("max 1: only the newest", "[t0]", ids(CardPicker.pick(eight, NONE, NOW, null, 1, 30 * dayMs)).toString());
        CwKit.eq("max 6 with 8 titles: six, newest first", "[t0, t1, t2, t3, t4, t5]", ids(CardPicker.pick(eight, NONE, NOW, null, 6, 30 * dayMs)).toString());
        CwKit.eq("max 6 with 4 titles: all four", "[t0, t1, t2, t3]", ids(CardPicker.pick(eight.subList(0, 4), NONE, NOW, null, 6, 30 * dayMs)).toString());
        List<WatchItem> tv6 = list(
            item("tivimate", "ch1", "channel", 1 * H, 0, 0),
            item("tivimate", "ch2", "channel", 2 * H, 0, 0),
            item("stremio", "a", "movie", 3 * H, 100000, 1000000),
            item("nuvio", "b", "movie", 4 * H, 100000, 1000000),
            item("smarttube", "c", "video", 5 * H, 100000, 1000000),
            item("wuplay", "d", "movie", 6 * H, 100000, 1000000),
            item("stremio", "e", "movie", 7 * H, 100000, 1000000));
        CwKit.eq("max 6: TiviMate is still one, and takes only its own slot", "[ch1, a, b, c, d, e]", ids(CardPicker.pick(tv6, NONE, NOW, null, 6, 30 * dayMs)).toString());
        CwKit.eq("max 2: TiviMate's one card counts as one of the two", "[ch1, a]", ids(CardPicker.pick(tv6, NONE, NOW, null, 2, 30 * dayMs)).toString());
        List<WatchItem> aged = list(
            item("stremio", "six", "movie", 6 * DAY, 100000, 1000000),
            item("nuvio", "eight", "movie", 8 * DAY, 100000, 1000000));
        CwKit.eq("7 days: a title watched 8 days ago is dropped, one from 6 days ago stays", "[six]", ids(CardPicker.pick(aged, NONE, NOW, null, 3, 7 * dayMs)).toString());
        CwKit.eq("3 days: both are dropped", "[]", ids(CardPicker.pick(aged, NONE, NOW, null, 3, 3 * dayMs)).toString());
        CwKit.eq("14 days: both stay", "[six, eight]", ids(CardPicker.pick(aged, NONE, NOW, null, 3, 14 * dayMs)).toString());
        CwKit.eq("the old form is the same as 3 cards and 30 days", ids(CardPicker.pick(five, NONE, NOW, null, 3, 30 * dayMs)).toString(), ids(CardPicker.pick(five, NONE, NOW)).toString());
        CwKit.eq("the old form with apps is the same too", ids(CardPicker.pick(tv6, NONE, NOW, null, 3, 30 * dayMs)).toString(), ids(CardPicker.pick(tv6, NONE, NOW, null)).toString());
        CwKit.eq("the old form keeps the 30-day limit", "[]", ids(CardPicker.pick(list(item("stremio", "x", "movie", 31 * DAY, 100000, 1000000)), NONE, NOW)).toString());

        CwKit.done("CardPicker");
    }
}
