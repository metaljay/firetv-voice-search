import com.metaljay.cw.Art;
import com.metaljay.cw.RowWriter;
import com.metaljay.cw.WatchItem;

import java.util.List;

/** The card picture decisions: logo, plain title, poster; the "S2 E5" line; file names; wrapping; and the path in the card. */
public class CwArtTest {

    static WatchItem item(String type, int s, int e) {
        WatchItem w = new WatchItem();
        w.app = WatchItem.STREMIO; w.itemId = "tt0001"; w.type = type; w.title = "Some Title"; w.videoId = "tt0001";
        w.season = s; w.episode = e; w.durationMs = 3600000; w.positionMs = 600000; w.lastWatchedMs = 1796731200000L;
        w.backdropUrl = "https://images.example/b"; w.logoUrl = "https://images.example/l"; w.posterUrl = "https://images.example/p";
        return w;
    }

    /** The first build's file name for the same inputs (its signature ended in v1). */
    static String v1Name(String sig) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-1").digest(sig.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("vs_");
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", d[i] & 0xff));
            return sb.append(".jpg").toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static void main(String[] args) {
        CwKit.eq("backdrop and logo: logo on the backdrop", Art.LOGO, Art.plan(true, true, true));
        CwKit.eq("backdrop, no logo: the title in letters", Art.TEXT, Art.plan(false, true, true));
        CwKit.eq("no backdrop: poster on a blur (even with a logo)", Art.POSTER, Art.plan(true, false, true));
        CwKit.eq("only a poster: poster on a blur", Art.POSTER, Art.plan(false, false, true));
        CwKit.eq("nothing downloaded: keep the web address", Art.NONE, Art.plan(true, false, false));

        CwKit.eq("series label", "S2 E5", Art.label(item("series", 2, 5)));
        CwKit.eq("film has no label", null, Art.label(item("movie", 0, 0)));
        CwKit.eq("series without numbers has no label", null, Art.label(item("series", 0, 0)));

        WatchItem a = item("series", 1, 2), b = item("series", 1, 2), c = item("series", 1, 3);
        CwKit.eq("same card, same file name", Art.fileName(a), Art.fileName(b));
        CwKit.check("another episode, another file name", !Art.fileName(a).equals(Art.fileName(c)));
        CwKit.check("a film and a series of the same name differ", !Art.fileName(item("movie", 0, 0)).equals(Art.fileName(item("series", 1, 1))));
        CwKit.check("file name is plain", Art.fileName(a).matches("vs_[0-9a-f]{16}\\.jpg"));

        // final and provisional pictures have their own names (so the card's reference changes when the final one arrives)
        CwKit.check("provisional name is plain", Art.provisionalName(a).matches("vs_[0-9a-f]{16}_tmp\\.jpg"));
        CwKit.eq("the two names share one key", Art.key(a), Art.fileName(a).replace(".jpg", ""));
        CwKit.eq("... and the provisional one too", Art.key(a) + "_tmp.jpg", Art.provisionalName(a));
        CwKit.check("the two names differ", !Art.fileName(a).equals(Art.provisionalName(a)));
        // a title with the same inputs used to give the v1 name; the v2 name must be different from it
        WatchItem v1 = item("series", 1, 2);
        String sigV1 = v1.title + "\n" + Art.label(v1) + "\n" + v1.logoUrl + "\n" + v1.backdropUrl + "\n" + v1.posterUrl + "\nv1";
        CwKit.check("v2 gives a different name from v1 for the same title", !Art.fileName(v1).equals(v1Name(sigV1)));

        // missing for good versus failed (what the picture waits for)
                CwKit.check("nothing drawn, provisional picture there: kept, counted as a failed try", Art.nothingDrawn("/p/x_tmp.jpg", true) != null && "/p/x_tmp.jpg".equals(Art.nothingDrawn("/p/x_tmp.jpg", true).path) && Art.nothingDrawn("/p/x_tmp.jpg", true).provisional && Art.nothingDrawn("/p/x_tmp.jpg", true).tried);
        CwKit.check("nothing drawn, no picture, a download failed: no path but remembered", Art.nothingDrawn(null, true) != null && Art.nothingDrawn(null, true).path == null && Art.nothingDrawn(null, true).provisional && Art.nothingDrawn(null, true).tried);
        CwKit.check("nothing drawn, no picture, everything simply missing: nothing to remember", Art.nothingDrawn(null, false) == null);
CwKit.check("background arrived, logo arrived: final", !Art.provisional(Art.OK, Art.OK));
        CwKit.check("background arrived, logo missing for good (404): final", !Art.provisional(Art.OK, Art.MISSING));
        CwKit.check("background arrived, logo failed: provisional", Art.provisional(Art.OK, Art.FAILED));
        CwKit.check("background failed: provisional", Art.provisional(Art.FAILED, null));
        CwKit.check("background missing for good (404/410): the poster is final", !Art.provisional(Art.MISSING, null));
        CwKit.check("no background address at all counts as missing: final", !Art.provisional(Art.MISSING, null));

        // retry spacing: 2 min, 10 min, 1 h, 6 h, then daily
        CwKit.eq("after the 1st failure: 2 min", 120L, Art.retryDelaySeconds(1));
        CwKit.eq("after the 2nd: 10 min", 600L, Art.retryDelaySeconds(2));
        CwKit.eq("after the 3rd: 1 h", 3600L, Art.retryDelaySeconds(3));
        CwKit.eq("after the 4th: 6 h", 21600L, Art.retryDelaySeconds(4));
        CwKit.eq("after the 5th: daily", 86400L, Art.retryDelaySeconds(5));
        CwKit.eq("and daily from then on", 86400L, Art.retryDelaySeconds(40));
        long t0 = 1796731200000L;
        Art.Retries r = new Art.Retries();
        java.util.Set<String> keys = new java.util.HashSet<String>(java.util.Arrays.asList("k1"));
        CwKit.check("a picture never tried is due", r.due("k1", t0));
        CwKit.eq("nothing waiting: 0 seconds", 0L, r.nextSeconds(keys, t0));
        r.failed("k1", t0);
        CwKit.check("just failed: not due", !r.due("k1", t0 + 1000));
        CwKit.eq("it waits 2 minutes", 120L, r.nextSeconds(keys, t0));
        CwKit.eq("... counted down", 60L, r.nextSeconds(keys, t0 + 60000));
        CwKit.check("due after 2 minutes", r.due("k1", t0 + 120000));
        r.failed("k1", t0 + 120000);
        CwKit.eq("the second failure waits 10 minutes", 600L, r.nextSeconds(keys, t0 + 120000));
        for (int i = 0; i < 6; i++) r.failed("k1", t0);
        CwKit.eq("many failures: daily", 86400L, r.nextSeconds(keys, t0));
        r.done("k1");
        CwKit.check("final picture: forgotten, due again if it ever came back", r.due("k1", t0) && r.nextSeconds(keys, t0) == 0);
        r.failed("k1", t0); r.failed("k2", t0);
        r.keepOnly(keys);
        CwKit.check("a card that has gone is forgotten", !r.due("k1", t0) && r.due("k2", t0));
        Art.Retries back = Art.Retries.parse(r.toJson());
        CwKit.check("saved and read back", !back.due("k1", t0 + 1000) && back.due("k1", t0 + 120000));
        CwKit.check("a damaged art.json starts again", Art.Retries.parse("{{{ not json").due("k1", t0));
        CwKit.check("a wrong-shaped art.json starts again", Art.Retries.parse("[1,2,3]").due("k1", t0) && Art.Retries.parse("{\"k1\":5}").due("k1", t0));
        CwKit.check("no art.json starts again", Art.Retries.parse(null).due("k1", t0));

        List<String> two = Art.wrap("The Quite Long Name Of A Film Or Show Here", 22);
        CwKit.eq("long title wraps to two lines", 2, two.size());
        CwKit.check("each line fits", two.get(0).length() <= 22 && two.get(1).length() <= 22);
        CwKit.eq("short title is one line", 1, Art.wrap("Bluey", 22).size());
        CwKit.check("a very long title is cut with an ellipsis", Art.wrap("Aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", 22).get(1).endsWith("…"));
        CwKit.eq("empty title gives no lines", 0, Art.wrap("", 22).size());

        WatchItem w = item("series", 1, 2);
        com.metaljay.cw.Card plain = RowWriter.build(w, 1796731200000L);
        w.art = "/storage/emulated/0/Documents/vs_cw/" + Art.fileName(w);
        com.metaljay.cw.Card drawn = RowWriter.build(w, 1796731200000L);
        CwKit.check("card with a drawn picture is built", drawn != null);
        CwKit.check("its picture path is in the tile", drawn != null && drawn.tile.toString().contains("/storage/emulated/0/Documents/vs_cw/"));
        CwKit.check("a new picture gives a new reference", plain != null && drawn != null && !plain.tileRef.equals(drawn.tileRef));
        w.art = "/data/local/tmp/other.jpg";
        CwKit.check("a path outside shared storage is refused", RowWriter.build(w, 1796731200000L) == null);
        CwKit.done("art");
    }
}
