import com.metaljay.cw.Card;
import com.metaljay.cw.Engine;
import com.metaljay.cw.RowWriter;
import com.metaljay.cw.SetupCheck;
import com.metaljay.cw.Smile;
import com.metaljay.cw.Store;
import com.metaljay.cw.WatchItem;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The row writer, the setup check and the whole update sequence, against a fake of Amazon's saved cache. */
public class CwRowTest {

    static final long NOW = 1796731200000L;

    /** A stand-in for the home screen's cache: the row from the (anonymised) fixture plus whatever is written. */
    public static class FakeStore implements Store {
        Map<String, List<String>> schema = new LinkedHashMap<String, List<String>>();
        List<Record> rows = new ArrayList<Record>();
        Map<Long, Record> ours = new LinkedHashMap<Long, Record>();
        boolean tagged = true;
        List<String> log = new ArrayList<String>();
        boolean failWrite;
        /** Amazon's own records: a write that would land on one of these ids must be refused. */
        Map<Long, Record> foreign = new LinkedHashMap<Long, Record>();

        FakeStore() throws Exception {
            schema.put("cache", new ArrayList<String>(SetupCheck.CACHE_COLUMNS));
            schema.put("cache_tag", new ArrayList<String>(SetupCheck.TAG_COLUMNS));
            addRow();
        }

        void addRow() throws Exception {
            Record r = new Record();
            r.id = 1000 + rows.size();
            r.profileId = "profile-1";
            r.locale = "en-GB";
            r.type = RowWriter.TYPE_ROW;
            r.data = CwKit.fixture("row.smile");
            rows.add(r);
        }

        public Map<String, List<String>> schema() { return schema; }
        public List<Record> continueRows() { return tagged ? rows : new ArrayList<Record>(); }
        public List<Record> channelRows() { return rows; }
        public List<Long> ourRecordIds() { return new ArrayList<Long>(ours.keySet()); }
        public void write(List<Record> upserts, long rowId, byte[] expectedRowData, byte[] rowData, List<Long> deleteIds) {
            if (failWrite) throw new IllegalStateException("disk full");
            for (Record r : rows) if (r.id == rowId && !java.util.Arrays.equals(r.data, expectedRowData)) throw new IllegalStateException("the row changed");
            for (Record r : upserts) if (foreign.containsKey(Long.valueOf(r.id))) throw new IllegalStateException("not ours");
            log.add("write");
            for (Record r : upserts) ours.put(Long.valueOf(r.id), r);
            for (Long d : deleteIds) ours.remove(d);
            for (Record r : rows) if (r.id == rowId) r.data = rowData;
        }
        public void untag(long rowId) { log.add("untag"); tagged = false; }
        public void retag(long rowId) { log.add("retag"); tagged = true; }
    }

    public static class FakeSignal implements Engine.Signal {
        boolean present = true, fail = false, front = false;
        int sent = 0;
        public boolean receiverPresent() { return present; }
        public void send() throws Exception { if (fail) throw new Exception("no receiver"); sent++; }
        public boolean homeInFront() { return front; }
    }

    public static final Engine.Ids IDS = new Engine.Ids() {
        public long id(String p, String l, String ref) { return (p + "|" + l + "|" + ref).hashCode(); }
    };

    static WatchItem w(String id, String title, long ago, long pos, long dur) {
        WatchItem it = new WatchItem();
        it.app = "stremio"; it.itemId = id; it.type = "movie"; it.title = title; it.videoId = id;
        it.lastWatchedMs = NOW - ago; it.positionMs = pos; it.durationMs = dur;
        it.backdropUrl = "https://images.example.invalid/bg/" + id + ".jpg";
        it.year = 2020;
        return it;
    }

    static List<WatchItem> picks(WatchItem... x) { return new ArrayList<WatchItem>(Arrays.asList(x)); }

    @SuppressWarnings("unchecked")
    static List<String> refsOf(FakeStore s) {
        Map<String, Object> row = (Map<String, Object>) Smile.decode(s.rows.get(0).data);
        List<String> out = new ArrayList<String>();
        for (Object o : (List<Object>) row.get("refs")) out.add((String) o);
        return out;
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        // ---- RowWriter: one card
        WatchItem film = w("tt1", "A Film", 3600000, 1800000, 6000000);
        Card c = RowWriter.build(film, NOW);
        CwKit.check("card: built", c != null);
        CwKit.eq("card: opaque id", film.cardId(), c.id);
        CwKit.check("card: all three references carry our mark and the id", c.tileRef.contains("vs_cw|" + c.id)
                && c.miniRef.contains("vs_cw|" + c.id) && c.menuRef.contains("vs_cw|" + c.id));
        CwKit.check("card: reference types", c.tileRef.startsWith("[reftype=mb/tile,") && c.miniRef.startsWith("[reftype=mb/minidetails,")
                && c.menuRef.startsWith("[reftype=mb/contextmenu,"));
        CwKit.eq("card: tile type", RowWriter.TYPE_TILE, c.tile.get("type"));
        CwKit.eq("card: details type", RowWriter.TYPE_MINI, c.mini.get("type"));
        CwKit.eq("card: menu type", RowWriter.TYPE_MENU, c.menu.get("type"));
        CwKit.eq("card: tile points at its own details", c.miniRef, c.tile.get("miniDetailsRef"));
        CwKit.eq("card: tile points at its own menu", c.menuRef, c.tile.get("contextMenuRef"));
        Map<String, Object> hyd = (Map<String, Object>) c.tile.get("hydratedMiniDetails");
        CwKit.check("card: new-layout (hydrated) details are written too", hyd != null && "A Film".equals(hyd.get("title")));
        CwKit.check("card: old-layout details are written", "A Film".equals(c.mini.get("title")) && c.mini.get("footerMessage") != null);
        CwKit.eq("card: footer", "Resume in Stremio", hyd.get("footer"));
        CwKit.eq("card: time left", "70 min left", hyd.get("bodyHeader"));
        CwKit.eq("card: year", Long.valueOf(2020), c.mini.get("releaseYear"));
        Map<String, Object> cover = (Map<String, Object>) c.tile.get("coverImage");
        CwKit.eq("card: artwork", "https://images.example.invalid/bg/tt1.jpg", cover.get("baseUrl"));
        Map<String, Object> act = (Map<String, Object>) ((Map<String, Object>) c.tile.get("tileAction")).get("defaultAction");
        String open = (String) act.get("uri");
        CwKit.eq("card: link opens Voice Search's own screen with the opaque id", "intent:#Intent;launchFlags=0x10000000;component=com.metaljay.stremiovoice/.CardActivity;S.card=" + c.id + ";end", open);
        List<Object> menuActs = (List<Object>) c.menu.get("actions");
        String rm = (String) ((Map<String, Object>) ((Map<String, Object>) menuActs.get(0)).get("action")).get("uri");
        CwKit.eq("card: Remove link", "intent:#Intent;launchFlags=0x10000000;component=com.metaljay.stremiovoice/.CardActivity;S.card=" + c.id + ";S.act=remove;end", rm);
        CwKit.eq("card: Remove label", "Remove from Continue Watching", ((Map<String, Object>) menuActs.get(0)).get("label"));
        String everything = c.tile.toString() + c.mini + c.menu;
        CwKit.check("card: the title isn't in any link", !open.contains("A Film") && !rm.contains("A Film"));
        for (Object o : new Object[] {c.tile, c.mini, c.menu}) {
            CwKit.check("card record round-trips through Smile", Smile.same(o, Smile.decode(Smile.encode(o))));
        }

        // a new reference for every card version
        WatchItem later = w("tt1", "A Film", 3000000, 2400000, 6000000);
        Card c2 = RowWriter.build(later, NOW);
        CwKit.check("a changed card gets a new reference", !c.tileRef.equals(c2.tileRef) && !c.miniRef.equals(c2.miniRef) && !c.menuRef.equals(c2.menuRef));
        CwKit.eq("an unchanged card keeps its reference", c.tileRef, RowWriter.build(film.copy(), NOW + 5000).tileRef);
        CwKit.eq("the opaque id doesn't change between versions", c.id, c2.id);

        // next-episode card
        WatchItem nx = w("tt2", "A Show", 3600000, 0, 0);
        nx.type = "series"; nx.season = 2; nx.episode = 5; nx.episodeTitle = "The Fifth"; nx.nextUp = true;
        Card n = RowWriter.build(nx, NOW);
        Map<String, Object> nh = (Map<String, Object>) n.tile.get("hydratedMiniDetails");
        CwKit.eq("next episode: header", "Season 2, Episode 5", nh.get("header"));
        CwKit.eq("next episode: body header", "Next episode", nh.get("bodyHeader"));
        CwKit.eq("next episode: episode title", "The Fifth", nh.get("bodyText"));
        CwKit.eq("next episode: footer", "Next episode in Stremio", nh.get("footer"));
        CwKit.check("next episode: no progress", n.tile.get("progressInfo") == null);
        Map<String, Object> prog = (Map<String, Object>) c.tile.get("progressInfo");
        CwKit.eq("resume card: progress position", Long.valueOf(1800000), prog.get("currentProgressMillis"));

        // no usable artwork: no card
        WatchItem noArt = w("tt3", "No Art", 3600000, 1800000, 6000000);
        noArt.backdropUrl = null; noArt.posterUrl = "http://insecure.example.invalid/p.jpg";
        CwKit.check("only an http picture: no card", RowWriter.build(noArt, NOW) == null);
        noArt.posterUrl = "https://secure.example.invalid/p.jpg";
        CwKit.check("poster used when there is no 16:9 picture", RowWriter.build(noArt, NOW) != null);

        // a card whose picture could not be drawn: the letters apps (plainArt) are skipped, not given the raw web address
        WatchItem plain = w("tt4", "Plain Art", 3600000, 1800000, 6000000);
        plain.plainArt = true; plain.art = null;
        CwKit.check("plainArt and nothing drawn: no card", RowWriter.build(plain, NOW) == null);
        plain.art = "/storage/emulated/0/Documents/vs_cw/x.png";
        CwKit.check("plainArt with its drawn picture: a card", RowWriter.build(plain, NOW) != null);
        WatchItem notPlain = w("tt5", "Not Plain", 3600000, 1800000, 6000000);
        notPlain.art = null;
        CwKit.check("not plainArt and nothing drawn: still falls back to the web address", RowWriter.build(notPlain, NOW) != null);

        // ---- the row's list
        Map<String, Object> row = (Map<String, Object>) Smile.decode(CwKit.fixture("row.smile"));
        List<Object> orig = (List<Object>) row.get("refs");
        List<String> ours = Arrays.asList(c.tileRef, n.tileRef);
        Map<String, Object> merged = RowWriter.withRefs(row, ours);
        List<Object> mrefs = (List<Object>) merged.get("refs");
        CwKit.eq("row: our references first, in order", Arrays.asList(c.tileRef, n.tileRef), mrefs.subList(0, 2));
        CwKit.eq("row: Amazon's follow, all kept", orig, mrefs.subList(2, mrefs.size()));
        CwKit.eq("row: the original row object isn't changed", 41, orig.size());
        Map<String, Object> merged2 = RowWriter.withRefs(merged, Arrays.asList(c2.tileRef));
        CwKit.eq("row: older references of ours are replaced, not added to", 42, ((List<Object>) merged2.get("refs")).size());
        CwKit.eq("row: other fields untouched", row.get("csChannel"), merged.get("csChannel"));
        CwKit.eq("row: ourRefs", Arrays.asList(c.tileRef, n.tileRef), RowWriter.ourRefs(merged));

        // ---- the setup check
        FakeStore good = new FakeStore();
        SetupCheck.Result ok = SetupCheck.check(good.schema, good.rows, true);
        CwKit.check("check: today's setup passes", ok.ok && !ok.rowMissing && ok.row != null && ok.rowRecord != null);

        FakeStore s1 = new FakeStore();
        s1.schema.get("cache").set(s1.schema.get("cache").indexOf("data"), "payload");
        CwKit.check("check: a renamed column is refused", !SetupCheck.check(s1.schema, s1.rows, true).ok);
        FakeStore s1b = new FakeStore();
        s1b.schema.get("cache").add("extra");
        CwKit.check("check: an added column is refused", !SetupCheck.check(s1b.schema, s1b.rows, true).ok);
        FakeStore s2 = new FakeStore();
        s2.schema.remove("cache_tag");
        CwKit.check("check: a missing table is refused", !SetupCheck.check(s2.schema, s2.rows, true).ok);
        FakeStore s3 = new FakeStore();
        s3.rows.clear();
        SetupCheck.Result none = SetupCheck.check(s3.schema, s3.rows, true);
        CwKit.check("check: no row is 'not saved right now', not a failure", !none.ok && none.rowMissing);
        FakeStore s4 = new FakeStore();
        s4.addRow();
        SetupCheck.Result two = SetupCheck.check(s4.schema, s4.rows, true);
        CwKit.check("check: two rows are refused", !two.ok && !two.rowMissing);
        FakeStore s5 = new FakeStore();
        s5.rows.get(0).data = new byte[] {1, 2, 3, 4, 5, 6};
        CwKit.check("check: a row that can't be decoded is refused", !SetupCheck.check(s5.schema, s5.rows, true).ok);
        FakeStore s6 = new FakeStore();
        Map<String, Object> noList = (Map<String, Object>) Smile.decode(CwKit.fixture("row.smile"));
        noList.put("refs", "not a list");
        s6.rows.get(0).data = Smile.encode(noList);
        CwKit.check("check: a row without a list of cards is refused", !SetupCheck.check(s6.schema, s6.rows, true).ok);
        FakeStore s7 = new FakeStore();
        Map<String, Object> other = (Map<String, Object>) Smile.decode(CwKit.fixture("row.smile"));
        ((Map<String, Object>) other.get("csChannel")).put("isContinueWatchingRow", "false");
        s7.rows.get(0).data = Smile.encode(other);
        CwKit.check("check: a row not marked as Continue watching counts as missing", SetupCheck.check(s7.schema, s7.rows, true).rowMissing);
        CwKit.check("check: no refresh signal receiver is refused", !SetupCheck.check(good.schema, good.rows, false).ok);
        FakeStore s8 = new FakeStore();
        SetupCheck.Codec lossy = new SetupCheck.Codec() {
            public Object decode(byte[] b) { return Smile.decode(b); }
            public byte[] encode(Object o) {
                Map<String, Object> m = new LinkedHashMap<String, Object>((Map<String, Object>) o);
                m.remove("ttl");   // a writer that loses a field
                return Smile.encode(m);
            }
        };
        CwKit.check("check: a bad round trip (what we write isn't what we read) is refused", !SetupCheck.check(s8.schema, s8.rows, true, lossy).ok);
        CwKit.check("check: ... while the real codec passes the same row", SetupCheck.check(s8.schema, s8.rows, true).ok);

        // ---- the whole sequence
        FakeStore st = new FakeStore();
        FakeSignal sg = new FakeSignal();
        Engine.Result r = Engine.run(st, sg, IDS, picks(film, nx), NOW);
        CwKit.eq("run: wrote", Engine.OK, r.state);
        CwKit.eq("run: two cards", 2, r.cards.size());
        CwKit.eq("run: six records saved (three per card)", 6, st.ours.size());
        CwKit.eq("run: order of steps: save, tag out, signal, tag back", Arrays.asList("write", "untag", "retag"), st.log);
        CwKit.eq("run: signal sent once", 1, sg.sent);
        CwKit.check("run: row is tagged again afterwards", st.tagged);
        List<String> refs = refsOf(st);
        CwKit.eq("run: row starts with our two cards", Arrays.asList(r.cards.get(0).tileRef, r.cards.get(1).tileRef), refs.subList(0, 2));
        CwKit.eq("run: Amazon's 41 are still there", 43, refs.size());
        Set<String> types = new HashSet<String>();
        for (Store.Record rec : st.ours.values()) types.add(rec.type);
        CwKit.eq("run: all three record types saved", 3, types.size());
        Store.Record any = st.ours.values().iterator().next();
        CwKit.check("run: records belong to the row's profile and language", "profile-1".equals(any.profileId) && "en-GB".equals(any.locale));
        CwKit.eq("run: record id uses the home screen's formula (here: the fake)", IDS.id("profile-1", "en-GB", any.ref), any.id);
        CwKit.check("run: records expire in 14 days", any.expiration == NOW + RowWriter.TTL_MS);

        // same again: nothing to do
        st.log.clear();
        Engine.Result r2 = Engine.run(st, sg, IDS, picks(film, nx), NOW + 60000);
        CwKit.eq("run again: nothing to write", Engine.SAME, r2.state);
        CwKit.check("run again: no write, no signal", st.log.isEmpty() && sg.sent == 1);

        // card changes: new references, old records removed
        WatchItem moved = w("tt1", "A Film", 1000, 3000000, 6000000);
        Engine.Result r3 = Engine.run(st, sg, IDS, picks(moved, nx), NOW + 120000);
        CwKit.eq("changed card: written", Engine.OK, r3.state);
        CwKit.eq("changed card: still six records (the old version's three are deleted)", 6, st.ours.size());
        CwKit.eq("changed card: still 43 references", 43, refsOf(st).size());

        // Amazon refreshed the row: our references are gone, so they are merged in again
        st.rows.get(0).data = CwKit.fixture("row.smile");
        st.log.clear();
        Engine.Result r4 = Engine.run(st, sg, IDS, picks(moved, nx), NOW + 180000);
        CwKit.eq("after Amazon's refresh: written again", Engine.OK, r4.state);
        CwKit.eq("after Amazon's refresh: our cards are first again", r4.cards.get(0).tileRef, refsOf(st).get(0));

        // clearing (master switch off / nothing to show)
        Engine.Result r5 = Engine.run(st, sg, IDS, new ArrayList<WatchItem>(), NOW + 240000);
        CwKit.eq("clear: written", Engine.OK, r5.state);
        CwKit.eq("clear: our records are all gone", 0, st.ours.size());
        CwKit.eq("clear: back to Amazon's 41", 41, refsOf(st).size());
        Engine.Result r6 = Engine.run(st, sg, IDS, new ArrayList<WatchItem>(), NOW + 300000);
        CwKit.eq("clear again: nothing to do", Engine.SAME, r6.state);

        // paused: nothing is written at all
        FakeStore ch = new FakeStore();
        ch.schema.get("cache").remove("usedTimestamp");
        FakeSignal sg2 = new FakeSignal();
        Engine.Result p = Engine.run(ch, sg2, IDS, picks(film), NOW);
        CwKit.eq("changed table: paused", Engine.PAUSED, p.state);
        CwKit.check("changed table: nothing written, nothing signalled", ch.log.isEmpty() && ch.ours.isEmpty() && sg2.sent == 0
                && CwKit.same(ch.rows.get(0).data, CwKit.fixture("row.smile")));
        FakeStore two2 = new FakeStore();
        two2.addRow();
        Engine.Result p2 = Engine.run(two2, new FakeSignal(), IDS, picks(film), NOW);
        CwKit.check("two rows: paused, nothing written", Engine.PAUSED.equals(p2.state) && two2.log.isEmpty());
        FakeStore noRecv = new FakeStore();
        FakeSignal absent = new FakeSignal();
        absent.present = false;
        Engine.Result p3 = Engine.run(noRecv, absent, IDS, picks(film), NOW);
        CwKit.check("no receiver: paused, nothing written", Engine.PAUSED.equals(p3.state) && noRecv.log.isEmpty());

        // missing row: a nudge only
        FakeStore gone = new FakeStore();
        gone.rows.clear();
        FakeSignal nudge = new FakeSignal();
        Engine.Result w1 = Engine.run(gone, nudge, IDS, picks(film), NOW);
        CwKit.check("row missing: waiting, one signal, nothing written", Engine.WAITING.equals(w1.state) && nudge.sent == 1 && gone.log.isEmpty());

        // failures
        FakeStore fw = new FakeStore();
        fw.failWrite = true;
        Engine.Result e1 = Engine.run(fw, new FakeSignal(), IDS, picks(film), NOW);
        CwKit.check("a failed write: error, nothing signalled, row untouched", Engine.ERROR.equals(e1.state)
                && CwKit.same(fw.rows.get(0).data, CwKit.fixture("row.smile")));
        FakeStore fs = new FakeStore();
        FakeSignal bad2 = new FakeSignal();
        bad2.fail = true;
        Engine.Result e2 = Engine.run(fs, bad2, IDS, picks(film), NOW);
        CwKit.check("a failed signal: error, and the row is tagged again", Engine.ERROR.equals(e2.state) && fs.tagged
                && fs.log.contains("retag"));

        // a missing row with nothing to show (master off, or nothing watched): Amazon is not prompted
        FakeStore goneOff = new FakeStore();
        goneOff.rows.clear();
        FakeSignal quiet = new FakeSignal();
        Engine.Result w2 = Engine.run(goneOff, quiet, IDS, new ArrayList<WatchItem>(), NOW);
        CwKit.check("row missing, nothing to show: no signal, nothing written", quiet.sent == 0 && goneOff.log.isEmpty() && !Engine.WAITING.equals(w2.state));

        // never overwrite a record that isn't ours: the same id as one of Amazon's
        FakeStore clash = new FakeStore();
        Card cc = RowWriter.build(film, NOW);
        Store.Record theirs = new Store.Record();
        theirs.id = IDS.id("profile-1", "en-GB", cc.tileRef);
        theirs.ref = "[reftype=mb/tile,id=amazon-own]";
        clash.foreign.put(Long.valueOf(theirs.id), theirs);
        FakeSignal sgc = new FakeSignal();
        Engine.Result k = Engine.run(clash, sgc, IDS, picks(film), NOW);
        CwKit.check("an id that is Amazon's: error, nothing written, nothing signalled, row untouched", Engine.ERROR.equals(k.state)
                && clash.ours.isEmpty() && sgc.sent == 0 && CwKit.same(clash.rows.get(0).data, CwKit.fixture("row.smile")));

        // the row is checked again when writing: if Amazon changed it meanwhile, nothing is written
        FakeStore moving = new FakeStore();
        FakeSignal sgm = new FakeSignal() {
            public boolean homeInFront() { moving.rows.get(0).data = new byte[] {1, 2, 3}; return false; }   // changes just before the write
        };
        Engine.Result mv = Engine.run(moving, sgm, IDS, picks(film), NOW);
        CwKit.check("row changed under us: error, nothing saved", Engine.ERROR.equals(mv.state) && moving.ours.isEmpty() && sgm.sent == 0);

        // the home screen came to the front while the downloads ran: nothing written
        FakeStore front = new FakeStore();
        FakeSignal sgf = new FakeSignal();
        sgf.front = true;
        Engine.Result fr = Engine.run(front, sgf, IDS, picks(film), NOW);
        CwKit.check("home screen in front before writing: held, nothing written or signalled", Engine.HELD.equals(fr.state)
                && front.log.isEmpty() && sgf.sent == 0);
        sgf.front = false;
        CwKit.eq("... and it writes once the home screen is away", Engine.OK, Engine.run(front, sgf, IDS, picks(film), NOW).state);
        FakeStore frontSame = new FakeStore();
        FakeSignal sgs = new FakeSignal();
        Engine.run(frontSame, sgs, IDS, picks(film), NOW);
        sgs.front = true;
        CwKit.eq("... but an unchanged row is simply 'same', home screen or not", Engine.SAME, Engine.run(frontSame, sgs, IDS, picks(film), NOW).state);

        // a run that died between untag and retag: the row has no tag, so it is found and tagged again
        FakeStore lost = new FakeStore();
        lost.tagged = false;
        lost.rows.get(0).data = Smile.encode(RowWriter.withRefs((Map<String, Object>) Smile.decode(lost.rows.get(0).data), Arrays.asList(c.tileRef)));
        Engine.Result lr = Engine.run(lost, new FakeSignal(), IDS, picks(film), NOW);
        CwKit.check("row found without its tag: tagged again and written", Engine.OK.equals(lr.state) && lost.tagged
                && lost.log.get(0).equals("retag"));
        FakeStore lostTwo = new FakeStore();
        lostTwo.tagged = false;
        lostTwo.rows.get(0).data = Smile.encode(RowWriter.withRefs((Map<String, Object>) Smile.decode(lostTwo.rows.get(0).data), Arrays.asList(c.tileRef)));
        lostTwo.addRow();
        lostTwo.rows.get(1).data = lostTwo.rows.get(0).data;
        Engine.Result lr2 = Engine.run(lostTwo, new FakeSignal(), IDS, picks(film), NOW);
        CwKit.check("two untagged candidates: not guessed, waits as missing", Engine.WAITING.equals(lr2.state) && !lostTwo.tagged);
        FakeStore amazonsCopy = new FakeStore();
        amazonsCopy.tagged = false;   // flagged as Continue watching, but none of our refs in it: Amazon's own record
        FakeSignal sgA = new FakeSignal();
        CwKit.check("an untagged Continue watching channel without our refs: left alone, waiting", Engine.WAITING.equals(Engine.run(amazonsCopy, sgA, IDS, picks(film), NOW).state)
                && amazonsCopy.log.isEmpty() && !amazonsCopy.tagged && amazonsCopy.ours.isEmpty());
        FakeStore otherChannel = new FakeStore();
        otherChannel.tagged = false;
        Map<String, Object> notCw = (Map<String, Object>) Smile.decode(CwKit.fixture("row.smile"));
        ((Map<String, Object>) notCw.get("csChannel")).put("isContinueWatchingRow", "false");
        otherChannel.rows.get(0).data = Smile.encode(notCw);
        CwKit.check("an untagged channel that isn't Continue watching: left alone", Engine.WAITING.equals(Engine.run(otherChannel, new FakeSignal(), IDS, picks(film), NOW).state)
                && otherChannel.log.isEmpty());

        CwKit.done("row writer, setup check and update sequence");
    }
}
