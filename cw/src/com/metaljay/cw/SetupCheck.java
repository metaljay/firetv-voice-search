package com.metaljay.cw;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The check made before every write: does Amazon's home screen still store the row the way this
 * code was built for? Any miss means write nothing and show "paused" in settings.
 * Pure logic; the facts it looks at are gathered by the caller.
 */
public final class SetupCheck {

    private SetupCheck() { }

    public static final Set<String> CACHE_COLUMNS = new HashSet<String>(Arrays.asList(
            "_id", "expiration", "profileId", "locale", "ref", "created", "type", "data", "usedTimestamp"));
    public static final Set<String> TAG_COLUMNS = new HashSet<String>(Arrays.asList("cache_id", "tag"));

    public static final class Result {
        /** Fine to write. */
        public final boolean ok;
        /** The row isn't saved at the moment (Amazon is about to refresh it): not a failure. */
        public final boolean rowMissing;
        /** Why not, in plain words (empty when ok). */
        public final String reason;
        /** The row's decoded content, when found. */
        public final Map<String, Object> row;
        public final Store.Record rowRecord;

        Result(boolean ok, boolean missing, String reason, Map<String, Object> row, Store.Record rec) {
            this.ok = ok; this.rowMissing = missing; this.reason = reason; this.row = row; this.rowRecord = rec;
        }
    }

    private static Result paused(String why) { return new Result(false, false, why, null, null); }

    /** Reads and writes saved objects. A seam so the tests can check that a codec which can't repeat the app's own bytes is refused. */
    public interface Codec {
        Object decode(byte[] b);
        byte[] encode(Object o);
    }

    private static final Codec SMILE = new Codec() {
        @Override public Object decode(byte[] b) { return Smile.decode(b); }
        @Override public byte[] encode(Object o) { return Smile.encode(o); }
    };

    public static Result check(Map<String, List<String>> schema, List<Store.Record> rows, boolean receiverPresent) {
        return check(schema, rows, receiverPresent, SMILE);
    }

    /**
     * Do the two tables still have exactly the columns this code was built for? Null if so, else why not.
     * Asked before the row is read: with a renamed column the read itself would fail, and that must
     * show as "paused", not as an error.
     */
    public static String schemaProblem(Map<String, List<String>> schema) {
        List<String> cache = schema.get("cache");
        List<String> tag = schema.get("cache_tag");
        if (cache == null || tag == null) return "the saved-card tables aren't there";
        if (!new HashSet<String>(cache).equals(CACHE_COLUMNS)) return "the saved-card table changed";
        if (!new HashSet<String>(tag).equals(TAG_COLUMNS)) return "the tag table changed";
        return null;
    }

    @SuppressWarnings("unchecked")
    public static Result check(Map<String, List<String>> schema, List<Store.Record> rows, boolean receiverPresent, Codec codec) {
        String problem = schemaProblem(schema);
        if (problem != null) return paused(problem);
        if (!receiverPresent) return paused("the home screen's refresh signal isn't there");

        Store.Record found = null;
        Map<String, Object> foundRow = null;
        int count = 0;
        for (Store.Record r : rows) {
            Object o;
            try {
                o = codec.decode(r.data);
            } catch (RuntimeException e) {
                return paused("the row couldn't be read");
            }
            if (!(o instanceof Map)) return paused("the row isn't in the expected shape");
            Map<String, Object> m = (Map<String, Object>) o;
            Object ch = m.get("csChannel");
            boolean isCw = ch instanceof Map && "true".equals(String.valueOf(((Map<String, Object>) ch).get("isContinueWatchingRow")));
            if (!isCw) continue;
            count++;
            found = r;
            foundRow = m;
        }
        if (count == 0) return new Result(false, true, "the row isn't saved right now", null, null);
        if (count > 1) return paused("more than one Continue watching row was found");
        if (!(foundRow.get("refs") instanceof List)) return paused("the row has no list of cards");
        // Our reader and writer must agree with the app's own copy exactly.
        Object again;
        try {
            again = codec.decode(codec.encode(foundRow));
        } catch (RuntimeException e) {
            return paused("the row couldn't be written back the same");
        }
        if (!Smile.same(foundRow, again)) return paused("the row couldn't be written back the same");
        if (found.profileId == null || found.locale == null) return paused("the row has no profile");
        return new Result(true, false, "", foundRow, found);
    }
}
