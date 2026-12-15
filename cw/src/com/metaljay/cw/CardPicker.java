package com.metaljay.cw;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Chooses which titles get a Continue Watching card. Pure rules, no Android classes:
 * <ul>
 * <li>at most {@link #MAX_CARDS} in total across every app (the owner can choose 1 to 6), the most recently watched first;</li>
 * <li>TiviMate at most one of them;</li>
 * <li>a series in progress shows its next episode once the current one is finished (95%),
 *     otherwise the partly watched episode; a finished film shows nothing;</li>
 * <li>untouched for 30 days (the owner can choose 3, 7, 14 or 30): gone;</li>
 * <li>a title the owner removed stays hidden until it is watched again.</li>
 * </ul>
 */
public final class CardPicker {

    private CardPicker() { }

    public static final int MAX_CARDS = 3;
    public static final long EXPIRY_MS = 30L * 24 * 60 * 60 * 1000;
    /** Under this much watched, a title was only opened, not started. */
    public static final long MIN_STARTED_MS = 30 * 1000;

    /**
     * @param items every title the readers found (any order)
     * @param removedAt card id → when the owner removed it
     * @param now the time now, in ms
     * @return the cards to show, newest first. Items may be replaced by copies (for "next episode").
     */
    public static List<WatchItem> pick(List<WatchItem> items, Map<String, Long> removedAt, long now) {
        return pick(items, removedAt, now, null);
    }

    /**
     * As above, but only for apps that are installed and enabled right now ({@code available}: app codes;
     * null means every app). A card for an app that can't be opened is worse than none.
     */
    public static List<WatchItem> pick(List<WatchItem> items, Map<String, Long> removedAt, long now, Set<String> available) {
        return pick(items, removedAt, now, available, MAX_CARDS, EXPIRY_MS);
    }

    /**
     * As above, with the owner's choices: how many cards in total (1 to 6) and how long a title may
     * go unwatched before it is dropped. The old forms call this with 3 cards and 30 days.
     */
    public static List<WatchItem> pick(List<WatchItem> items, Map<String, Long> removedAt, long now, Set<String> available,
                                       int maxCards, long expiryMs) {
        List<WatchItem> sorted = new ArrayList<WatchItem>();
        for (WatchItem it : items) if (available == null || available.contains(it.app)) sorted.add(it);
        Collections.sort(sorted, new Comparator<WatchItem>() {
            @Override public int compare(WatchItem a, WatchItem b) {
                return a.lastWatchedMs == b.lastWatchedMs ? 0 : (a.lastWatchedMs > b.lastWatchedMs ? -1 : 1);
            }
        });
        List<WatchItem> out = new ArrayList<WatchItem>();
        Set<String> seen = new HashSet<String>();
        boolean haveTiviMate = false;
        for (WatchItem it : sorted) {
            if (out.size() >= maxCards) break;
            WatchItem card = candidate(it, removedAt, now, expiryMs);
            if (card == null) continue;
            if (!seen.add(card.cardId())) continue;   // one card per title
            if (WatchItem.TIVIMATE.equals(card.app)) {
                if (haveTiviMate) continue;
                haveTiviMate = true;
            }
            out.add(card);
        }
        return out;
    }

    /** The card this item would give, or null if it gives none. */
    static WatchItem candidate(WatchItem it, Map<String, Long> removedAt, long now, long expiryMs) {
        if (it.lastWatchedMs <= 0 || now - it.lastWatchedMs > expiryMs) return null;
        Long removed = removedAt.get(it.cardId());
        if (removed != null && it.lastWatchedMs <= removed.longValue()) return null;
        // Channels (TiviMate) have no position: the last one watched is the card.
        if ("channel".equals(it.type)) return it;
        if (it.finished()) {
            if (it.isSeries() && it.next != null) {
                WatchItem n = it.next.copy();
                n.nextUp = true;
                n.positionMs = 0;
                n.lastWatchedMs = it.lastWatchedMs;
                if (n.app == null) n.app = it.app;
                if (n.itemId == null) n.itemId = it.itemId;
                if (n.type == null) n.type = it.type;
                if (n.title == null) n.title = it.title;
                if (n.posterUrl == null) n.posterUrl = it.posterUrl;
                if (n.backdropUrl == null) n.backdropUrl = it.backdropUrl;
                if (n.logoUrl == null) n.logoUrl = it.logoUrl;
                if (n.year == 0) n.year = it.year;
                return n;
            }
            if (it.isSeries() && it.nextUnknown) return it;   // offline: show the finished one rather than nothing
            return null;
        }
        if (it.positionMs < MIN_STARTED_MS) return null;
        return it;
    }
}
