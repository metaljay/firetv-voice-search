package com.metaljay.cw;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

/**
 * Turns chosen titles into the records the home screen app keeps for its Continue watching row,
 * and puts their references into the row's saved list.
 *
 * Rules (each one learned on the owner's stick, see handover/continue-watching-routes.md section 4):
 * <ul>
 * <li>every card version gets a new reference, because the home screen keeps old copies in memory;</li>
 * <li>both detail styles are written: the separate details and menu records (old layout) and the
 *     "hydrated" copies inside the tile (new layout's code prefers those);</li>
 * <li>our references go first, newest first, ahead of Amazon's, which are kept;</li>
 * <li>card links point at Voice Search with an opaque id only: no stream address, no login, and
 *     nothing about the title, goes into links or analytics fields.</li>
 * </ul>
 */
public final class RowWriter {

    private RowWriter() { }

    /** Every reference we write contains this, so our records can always be told from Amazon's. */
    public static final String MARK = "vs_cw|";
    public static final String TYPE_TILE = "com.amazon.mediabrowse.tile@2";
    public static final String TYPE_MINI = "com.amazon.mediabrowse.minidetails@2";
    public static final String TYPE_MENU = "com.amazon.mediabrowse.contextMenu@1";
    public static final String TYPE_ROW = "com.amazon.mediabrowse.channel@2";
    public static final String ROW_TAG = "cw/home";
    /** The records live for 14 days, like the row itself. */
    public static final long TTL_MS = 14L * 24 * 60 * 60 * 1000;
    public static final int TTL_MINUTES = 20160;

    static final String ACTIVITY = "com.metaljay.stremiovoice/.CardActivity";

    public static String appName(String app) {
        if (WatchItem.STREMIO.equals(app)) return "Stremio";
        if (WatchItem.NUVIO.equals(app)) return "Nuvio";
        if (WatchItem.SMARTTUBE.equals(app)) return "SmartTube";
        if (WatchItem.TIVIMATE.equals(app)) return "TiviMate";
        if (WatchItem.WUPLAY.equals(app)) return "WuPlay";
        return "the app";
    }

    /** The link a card carries: Voice Search's invisible screen with the card's opaque id. */
    public static String link(String cardId, boolean remove) {
        return "intent:#Intent;launchFlags=0x10000000;component=" + ACTIVITY + ";S.card=" + cardId
                + (remove ? ";S.act=remove" : "") + ";end";
    }

    /** Null if the title has no usable (https) artwork: such a card is skipped. */
    public static Card build(WatchItem it, long now) {
        // Letters-only apps (TiviMate, SmartTube) have no real picture to fall back on: if drawing failed, skip the card
        // rather than hand Amazon a raw logo or thumbnail address.
        if (it.plainArt && it.art == null) return null;
        String image = it.art != null ? it.art : it.backdropUrl != null ? it.backdropUrl : it.posterUrl;
        if (image == null || !(image.startsWith("https://") || image.startsWith("/storage/")) || it.title == null) return null;

        String header = null;
        if (it.isSeries() && it.season > 0 && it.episode > 0) header = "Season " + it.season + ", Episode " + it.episode;
        String bodyHeader;
        if (it.nextUp) bodyHeader = "Next episode";
        else if (it.durationMs > 0 && it.positionMs > 0) {
            long left = Math.max(1, (it.durationMs - it.positionMs + 59999) / 60000);
            bodyHeader = left + " min left";
        } else bodyHeader = null;
        String body = it.episodeTitle;
        String app = appName(it.app);
        String footer = it.nextUp ? "Next episode in " + app : (WatchItem.TIVIMATE.equals(it.app) ? "Open " + app : "Resume in " + app);
        Long runMins = it.durationMs > 0 ? Long.valueOf(Math.max(1, it.durationMs / 60000)) : null;
        Long year = it.year > 0 ? Long.valueOf(it.year) : null;

        String id = it.cardId();
        String open = link(id, false);
        String remove = link(id, true);

        CRC32 crc = new CRC32();
        String sig = it.title + "\n" + header + "\n" + bodyHeader + "\n" + body + "\n" + footer + "\n" + image + "\n" + runMins + "\n" + year;
        crc.update(sig.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String ver = Long.toHexString(crc.getValue());

        Card c = new Card();
        c.id = id;
        c.item = it;
        String suffix = MARK + id + "_" + ver + "]";
        c.tileRef = "[reftype=mb/tile,refid=" + suffix;
        c.miniRef = "[reftype=mb/minidetails,refid=" + suffix;
        c.menuRef = "[reftype=mb/contextmenu,refid=" + suffix;
        long exp = now + TTL_MS;

        Map<String, Object> t = base(TYPE_TILE, it.title, c.tileRef, exp);
        t.put("title", null);
        t.put("miniDetailsRef", c.miniRef);
        t.put("contextMenuRef", c.menuRef);
        t.put("detailsPageRef", null);
        t.put("coverImage", image(image, 640, 360));
        t.put("badges", null);
        t.put("accessibilityText", it.title);
        t.put("progressInfo", progress(it));
        t.put("blackCurtainRestricted", Boolean.FALSE);
        t.put("precacheVideoId", null);
        t.put("csIdSource", null);
        t.put("csId", null);
        t.put("analyticsData", null);
        t.put("visibilityWindow", null);
        t.put("tileAction", action(open));
        Map<String, Object> hm = new LinkedHashMap<String, Object>();
        hm.put("title", it.title);
        hm.put("header", header);
        hm.put("bodyHeader", bodyHeader);
        hm.put("bodyText", body);
        hm.put("footer", footer);
        hm.put("backgroundImage", image);
        hm.put("backgroundImageAuthType", null);
        hm.put("previewVideoUrl", null);
        t.put("hydratedMiniDetails", hm);
        // The hydrated menu's layout was never seen, so it stays empty (as in the cards proven on the stick):
        // the separate menu record below carries the Remove action.
        t.put("hydratedContextMenu", null);
        t.put("stableId", null);
        t.put("extendedActionsRef", null);
        t.put("bottomHint", null);
        c.tile = t;

        Map<String, Object> m = base(TYPE_MINI, it.title, c.miniRef, exp);
        m.put("title", it.title);
        m.put("amazonRating", null);
        m.put("amazonRatingCount", null);
        m.put("imdbBadge", null);
        m.put("imdbRating", null);
        m.put("imdbRatingCount", null);
        m.put("runTimeMins", runMins);
        m.put("releaseYear", year);
        m.put("enforcementRating", null);
        m.put("contentRating", null);
        m.put("hasXrayData", Boolean.FALSE);
        m.put("ccAvailable", Boolean.FALSE);
        m.put("uhdAvailable", Boolean.FALSE);
        m.put("hasDolbyVision", Boolean.FALSE);
        m.put("headerText", header);
        m.put("bodyHeader", bodyHeader);
        m.put("bodyText", body);
        Map<String, Object> el = new LinkedHashMap<String, Object>();
        el.put("text", footer);
        el.put("url", null);
        el.put("textColor", null);
        el.put("style", "plain");
        List<Object> els = new ArrayList<Object>();
        els.add(el);
        Map<String, Object> fm = new LinkedHashMap<String, Object>();
        fm.put("textFallback", footer);
        fm.put("elements", els);
        m.put("footerMessage", fm);
        m.put("backgroundImage", image(image, 1920, 1080));
        m.put("previewVideoInfo", null);
        m.put("airingDate", null);
        m.put("airingWindow", null);
        m.put("airingLocation", null);
        m.put("airingDuration", null);
        m.put("genericSubHeader", null);
        m.put("miniDetailsPresenter", "vod");
        c.mini = m;

        Map<String, Object> mn = base(TYPE_MENU, it.title, c.menuRef, exp);
        mn.put("title", it.title);
        mn.put("actions", actions(remove));
        c.menu = mn;
        return c;
    }

    private static Map<String, Object> base(String type, String text, String ref, long exp) {
        Map<String, Object> o = new LinkedHashMap<String, Object>();
        o.put("type", type);
        o.put("text", text);
        o.put("ref", ref);
        o.put("ttl", Long.valueOf(TTL_MINUTES));
        o.put("expirationTime", Long.valueOf(exp));
        o.put("metaData", null);
        o.put("tags", null);
        o.put("cachePolicy", null);
        return o;
    }

    private static Map<String, Object> image(String url, int w, int h) {
        Map<String, Object> o = new LinkedHashMap<String, Object>();
        o.put("baseUrl", url);
        o.put("badgeString", null);
        o.put("width", Long.valueOf(w));
        o.put("height", Long.valueOf(h));
        o.put("isMsa", Boolean.FALSE);
        o.put("authType", null);
        return o;
    }

    private static Map<String, Object> deeplink(String uri) {
        Map<String, Object> o = new LinkedHashMap<String, Object>();
        o.put("type", "com.amazon.mediabrowse.deeplinkAction@1");
        o.put("tagsToInvalidate", null);
        o.put("uri", uri);
        o.put("executionCondition", null);
        return o;
    }

    private static Map<String, Object> action(String uri) {
        Map<String, Object> o = new LinkedHashMap<String, Object>();
        o.put("defaultAction", deeplink(uri));
        o.put("overrides", new ArrayList<Object>());
        return o;
    }

    private static List<Object> actions(String removeUri) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("label", "Remove from Continue Watching");
        a.put("action", deeplink(removeUri));
        List<Object> l = new ArrayList<Object>();
        l.add(a);
        return l;
    }

    private static Object progress(WatchItem it) {
        if (it.nextUp || it.durationMs <= 0 || it.positionMs <= 0) return null;
        Map<String, Object> o = new LinkedHashMap<String, Object>();
        o.put("startTimeEpochMillis", Long.valueOf(0));
        o.put("currentProgressMillis", Long.valueOf(it.positionMs));
        o.put("durationMillis", Long.valueOf(it.durationMs));
        o.put("visibilityWindow", null);
        o.put("progressBarColor", null);
        o.put("progressBarBackgroundColor", null);
        return o;
    }

    /**
     * The row's saved list with our references first (in the order given) and Amazon's after,
     * every older reference of ours dropped. Returns a copy; the row passed in is untouched.
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> withRefs(Map<String, Object> row, List<String> ourRefs) {
        Map<String, Object> copy = new LinkedHashMap<String, Object>(row);
        List<Object> refs = new ArrayList<Object>(ourRefs);
        Object old = row.get("refs");
        if (old instanceof List) {
            for (Object r : (List<Object>) old) {
                if (r instanceof String && ((String) r).contains(MARK)) continue;
                refs.add(r);
            }
        }
        copy.put("refs", refs);
        return copy;
    }

    /** The references of ours that the row's list holds now, in order. */
    @SuppressWarnings("unchecked")
    public static List<String> ourRefs(Map<String, Object> row) {
        List<String> out = new ArrayList<String>();
        Object old = row.get("refs");
        if (old instanceof List) {
            for (Object r : (List<Object>) old) if (r instanceof String && ((String) r).contains(MARK)) out.add((String) r);
        }
        return out;
    }
}
