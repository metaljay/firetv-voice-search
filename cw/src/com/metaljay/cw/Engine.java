package com.metaljay.cw;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One Continue Watching update, from the chosen titles to the home screen's saved row. Everything
 * the outside world does (the saved cache, the "row changed" signal, the clock) is passed in, so
 * the whole sequence is tested on the Mac with fakes.
 */
public final class Engine {

    private Engine() { }

    /** Record ids: the same formula the home screen uses, supplied by the caller (it depends on Android's Locale). */
    public interface Ids { long id(String profileId, String locale, String ref); }

    /** Amazon's own "row changed" signal, and the check that the app can receive it. */
    public interface Signal {
        boolean receiverPresent();
        void send() throws Exception;
        /**
         * Is Amazon's home screen on the screen right now? Asked just before writing, because the
         * downloads that come before it take time. Default: no.
         */
        default boolean homeInFront() { return false; }
    }

    /** A title's episode list, from the catalogue (network). */
    public interface Meta { List<NextEpisode.Video> videos(String itemId) throws IOException; }

    public static final String OK = "ok";            // written, signal sent
    public static final String SAME = "same";        // already as wanted: nothing written
    public static final String PAUSED = "paused";    // Amazon's setup isn't what we built for: nothing written
    public static final String WAITING = "waiting";  // the row isn't saved at the moment
    public static final String ERROR = "error";
    public static final String HELD = "held";        // the home screen came to the front while we worked: nothing written, try again soon

    public static final class Result {
        public final String state;
        public final String detail;
        public final List<Card> cards;
        Result(String state, String detail, List<Card> cards) {
            this.state = state; this.detail = detail; this.cards = cards;
        }
        public boolean wrote() { return OK.equals(state); }
    }

    /** How many of the most recent titles get their next episode looked up. */
    static final int LOOKUPS = 6;

    /**
     * Fills in {@code next} for finished episodes of series among the most recently watched titles.
     * A lookup that fails leaves {@code nextUnknown} set, so the finished episode is shown instead.
     */
    public static void resolveNext(List<WatchItem> items, long now, Meta meta) {
        List<WatchItem> sorted = new ArrayList<WatchItem>(items);
        Collections.sort(sorted, new Comparator<WatchItem>() {
            @Override public int compare(WatchItem a, WatchItem b) {
                return a.lastWatchedMs == b.lastWatchedMs ? 0 : (a.lastWatchedMs > b.lastWatchedMs ? -1 : 1);
            }
        });
        int n = 0;
        for (WatchItem it : sorted) {
            if (n >= LOOKUPS) break;
            if (it.lastWatchedMs <= 0 || now - it.lastWatchedMs > CardPicker.EXPIRY_MS) continue;
            if (WatchItem.TIVIMATE.equals(it.app)) continue;   // TiviMate's series have no IMDb id: nothing to look up
            n++;
            if (!it.isSeries() || !it.finished()) continue;
            try {
                NextEpisode.Video v = NextEpisode.after(meta.videos(it.itemId), it.videoId, now);
                if (v != null) {
                    WatchItem nx = new WatchItem();
                    nx.app = it.app; nx.itemId = it.itemId; nx.type = it.type; nx.title = it.title;
                    nx.videoId = v.id; nx.season = v.season; nx.episode = v.episode; nx.episodeTitle = v.title;
                    nx.posterUrl = it.posterUrl; nx.backdropUrl = it.backdropUrl; nx.logoUrl = it.logoUrl; nx.year = it.year;
                    nx.launch.put("type", it.type);
                    nx.launch.put("metaId", it.itemId);
                    nx.launch.put("videoId", v.id);
                    it.next = nx;
                }
            } catch (IOException e) {
                it.nextUnknown = true;
            }
        }
    }

    /**
     * The state of Amazon's saved row, before anything is built from it: the columns, the row itself
     * (put back under its tag if an earlier run left it without one) and the setup check.
     */
    public static SetupCheck.Result look(Store store, Signal signal) throws Exception {
        // The columns are checked before the row is read: a renamed column would make the read itself fail
        Map<String, List<String>> schema = store.schema();
        boolean schemaOk = SetupCheck.schemaProblem(schema) == null;
        List<Store.Record> rows = schemaOk ? store.continueRows() : Collections.<Store.Record>emptyList();
        if (schemaOk && rows.isEmpty()) {
            // A run that died between taking the tag out and putting it back leaves the row without
            // its tag, so it would look missing for good. If exactly one saved channel is the
            // Continue watching row and already holds refs of ours, put its tag back and carry on with it.
            Store.Record orphan = untaggedRow(store);
            if (orphan != null) {
                store.retag(orphan.id);
                rows = Collections.singletonList(orphan);
            }
        }
        return SetupCheck.check(schema, rows, signal.receiverPresent());
    }

    /**
     * @param picks the titles to show, newest first (empty to clear our cards)
     * @return what happened; nothing is written unless the setup check passes
     */
    public static Result run(Store store, Signal signal, Ids ids, List<WatchItem> picks, long now) {
        try {
            // Looked at again here, even when the caller already has: this is what the write is built from
            SetupCheck.Result chk = look(store, signal);
            if (chk.rowMissing) {
                // Nothing of ours to show (the master switch is off, or nothing was watched): there is
                // nothing to put back, so don't prompt Amazon at all.
                if (picks.isEmpty()) return new Result(SAME, chk.reason, Collections.<Card>emptyList());
                // Amazon is about to download the row again. A signal while the home screen is in the
                // background prompts that; our cards go in on the next run.
                signal.send();
                return new Result(WAITING, chk.reason, Collections.<Card>emptyList());
            }
            if (!chk.ok) return new Result(PAUSED, chk.reason, Collections.<Card>emptyList());

            Store.Record row = chk.rowRecord;
            byte[] rowBefore = row.data;   // what the new row is built from; the write checks it is still so
            List<Card> cards = new ArrayList<Card>();
            Set<String> seen = new HashSet<String>();
            for (WatchItem it : picks) {
                Card c = RowWriter.build(it, now);
                if (c != null && seen.add(c.id)) cards.add(c);
            }
            List<String> wantRefs = new ArrayList<String>();
            Set<Long> wantIds = new HashSet<Long>();
            List<Store.Record> upserts = new ArrayList<Store.Record>();
            for (Card c : cards) {
                wantRefs.add(c.tileRef);
                upserts.add(record(ids, row, c.tileRef, RowWriter.TYPE_TILE, c.tile, now));
                upserts.add(record(ids, row, c.miniRef, RowWriter.TYPE_MINI, c.mini, now));
                upserts.add(record(ids, row, c.menuRef, RowWriter.TYPE_MENU, c.menu, now));
            }
            for (Store.Record r : upserts) wantIds.add(Long.valueOf(r.id));

            List<Long> have = store.ourRecordIds();
            if (RowWriter.ourRefs(chk.row).equals(wantRefs) && new HashSet<Long>(have).equals(wantIds)) {
                return new Result(SAME, "", cards);
            }
            List<Long> delete = new ArrayList<Long>();
            for (Long h : have) if (!wantIds.contains(h)) delete.add(h);

            byte[] rowData = Smile.encode(RowWriter.withRefs(chk.row, wantRefs));
            // The downloads before this took time: if the home screen has come to the front since, leave it
            if (signal.homeInFront()) return new Result(HELD, "the home screen came to the front", Collections.<Card>emptyList());
            store.write(upserts, row.id, rowBefore, rowData, delete);

            store.untag(row.id);
            try {
                signal.send();
            } finally {
                store.retag(row.id);
            }
            return new Result(OK, "", cards);
        } catch (Exception e) {
            return new Result(ERROR, e.getClass().getSimpleName() + ": " + e.getMessage(), Collections.<Card>emptyList());
        }
    }

    /** The one saved channel that is our row but has lost its tag, or null (none, or not exactly one). */
    @SuppressWarnings("unchecked")
    private static Store.Record untaggedRow(Store store) throws Exception {
        Store.Record found = null;
        for (Store.Record r : store.channelRows()) {
            try {
                Object o = Smile.decode(r.data);
                if (!(o instanceof Map)) continue;
                Object ch = ((Map<String, Object>) o).get("csChannel");
                boolean isCw = ch instanceof Map && "true".equals(String.valueOf(((Map<String, Object>) ch).get("isContinueWatchingRow")));
                if (!isCw) continue;
                // only the row we wrote ourselves (it holds refs of ours); another channel flagged the same way is Amazon's
                if (RowWriter.ourRefs((Map<String, Object>) o).isEmpty()) continue;
                if (found != null) return null;
                found = r;
            } catch (RuntimeException e) {
                // some other channel we can't read: not ours
            }
        }
        return found;
    }

    private static Store.Record record(Ids ids, Store.Record row, String ref, String type, Map<String, Object> obj, long now) {
        Store.Record r = new Store.Record();
        r.profileId = row.profileId;
        r.locale = row.locale;
        r.ref = ref;
        r.type = type;
        r.expiration = now + RowWriter.TTL_MS;
        r.id = ids.id(row.profileId, row.locale, ref);
        r.data = Smile.encode(obj);
        return r;
    }
}
