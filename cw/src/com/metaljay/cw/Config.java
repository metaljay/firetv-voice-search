package com.metaljay.cw;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Continue Watching settings, read from the app's saved preferences ("voice_search"). Every
 * switch defaults to on. The app saves them as text ("1" / "0") so the shell script can read them
 * with the same helper it uses for the other settings.
 */
public final class Config {

    public static final String MASTER = "cw_master";
    public static final String MODE = "cw_mode";      // "a" = on sleep only, "b" = on sleep + a check each minute
    public static final String[] APPS = {
        WatchItem.STREMIO, WatchItem.NUVIO, WatchItem.SMARTTUBE, WatchItem.TIVIMATE, WatchItem.WUPLAY
    };

    /** The package each covered app is installed as. */
    public static String packageOf(String app) {
        if (WatchItem.STREMIO.equals(app)) return "com.stremio.one";
        if (WatchItem.NUVIO.equals(app)) return "com.nuvio.tv";
        if (WatchItem.SMARTTUBE.equals(app)) return "org.smarttube.stable";
        if (WatchItem.TIVIMATE.equals(app)) return "ar.tvplayer.tv";
        if (WatchItem.WUPLAY.equals(app)) return "app.wuplay.androidtv";
        return null;
    }

    private final Map<String, String> values;

    Config(Map<String, String> v) { values = v; }

    public static String appKey(String app) { return "cw_app_" + app; }

    private static final Pattern STRING = Pattern.compile("<string name=\"([^\"]+)\">([^<]*)</string>");

    public static Config parse(String xml) {
        Map<String, String> m = new HashMap<String, String>();
        if (xml != null) {
            Matcher x = STRING.matcher(xml);
            while (x.find()) m.put(x.group(1), x.group(2));
        }
        return new Config(m);
    }

    private boolean on(String key) { return !"0".equals(values.get(key)); }

    public boolean master() { return on(MASTER); }

    public boolean appOn(String app) { return master() && on(appKey(app)); }

    public String mode() { return "a".equals(values.get(MODE)) ? "a" : "b"; }
}
