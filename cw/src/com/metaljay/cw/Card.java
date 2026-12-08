package com.metaljay.cw;

import java.util.LinkedHashMap;
import java.util.Map;

/** One card as three saved records (tile, details, menu) plus the item it came from. */
public final class Card {
    /** The opaque id carried by the card's links and kept in the private index. */
    public String id;
    public String tileRef;
    public String miniRef;
    public String menuRef;
    public Map<String, Object> tile = new LinkedHashMap<String, Object>();
    public Map<String, Object> mini = new LinkedHashMap<String, Object>();
    public Map<String, Object> menu = new LinkedHashMap<String, Object>();
    public WatchItem item;
}
