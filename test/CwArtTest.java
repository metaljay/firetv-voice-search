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
