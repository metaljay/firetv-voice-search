import com.metaljay.stremiovoice.SettingsModel;
import com.metaljay.stremiovoice.Targets;
import com.metaljay.stremiovoice.UpdateSchedule;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Plain-Java test runner: the one-screen settings' decisions. Prints one line per case, exits non-zero if any fail. */
public class SettingsModelTest {

    private static int failures = 0;

    private static void check(String label, String expected, String actual) {
        boolean ok = expected.equals(actual);
        if (!ok) failures++;
        System.out.println((ok ? "PASS " : "FAIL ") + label + " -> " + actual + (ok ? "" : " (expected " + expected + ")"));
    }

    private static void check(String label, boolean expected, boolean actual) {
        check(label, String.valueOf(expected), String.valueOf(actual));
    }

    private static Set<String> installed(Targets.Target... ts) {
        Set<String> s = new HashSet<>();
        for (Targets.Target t : ts) s.add(t.packageName);
        return s;
    }

    /** "stremio*,amazon": the ids in tile order, a star on the picked one. */
    private static String tiles(String saved, Set<String> have) {
        StringBuilder sb = new StringBuilder();
        for (SettingsModel.Tile t : SettingsModel.tiles(saved, have)) {
            if (sb.length() > 0) sb.append(',');
            sb.append(t.target.id).append(t.selected ? "*" : "");
        }
        return sb.toString();
    }

    private static String sizes(int count) {
        return Arrays.toString(SettingsModel.rowSizes(count));
    }

    public static void main(String[] args) {
        Targets.Target S = Targets.STREMIO, N = Targets.NUVIO, W = Targets.WUPLAY, T = Targets.TIVIMATE, Y = Targets.SMARTTUBE;

        // ----- tiles: installed apps plus Amazon, fixed order, the picked one marked -----
        check("all five installed, Stremio saved", "stremio*,nuvio,wuplay,tivimate,smarttube,amazon",
                tiles("stremio", installed(S, N, W, T, Y)));
        check("all five installed, SmartTube saved", "stremio,nuvio,wuplay,tivimate,smarttube*,amazon",
                tiles("smarttube", installed(S, N, W, T, Y)));
        check("only Stremio and SmartTube: two tiles and Amazon", "stremio*,smarttube,amazon",
                tiles("stremio", installed(S, Y)));
        check("order is fixed whatever the order they were found in", "stremio*,nuvio,amazon",
                tiles("stremio", new HashSet<>(Arrays.asList(N.packageName, S.packageName))));
        check("Amazon is saved: it is the one marked", "stremio,nuvio,amazon*",
                tiles("amazon", installed(S, N)));
        check("nothing installed: Amazon alone, marked only if saved", "amazon",
                tiles(null, Collections.<String>emptySet()));
        check("nothing installed, Amazon saved", "amazon*",
                tiles("amazon", Collections.<String>emptySet()));
        check("saved app is gone: the first installed one is marked", "stremio*,tivimate,amazon",
                tiles("nuvio", installed(S, T)));
        check("nothing saved: the first installed one is marked", "nuvio*,tivimate,amazon",
                tiles(null, installed(N, T)));
        check("unknown saved id", "wuplay*,amazon",
                tiles("kodi", installed(W)));
        check("the Amazon package in the installed list isn't doubled", "stremio*,amazon",
                tiles("stremio", installed(S, Targets.AMAZON)));
        check("an app that isn't one of ours is ignored", "stremio*,amazon",
                tiles("stremio", new HashSet<>(Arrays.asList(S.packageName, "com.netflix.ninja"))));
        int marked = 0;
        for (SettingsModel.Tile t : SettingsModel.tiles("tivimate", installed(S, N, W, T, Y))) if (t.selected) marked++;
        check("exactly one tile is marked", "1", String.valueOf(marked));

        // ----- a disabled app counts as missing -----
        Map<String, Boolean> onStick = new HashMap<>();
        onStick.put(S.packageName, true);
        onStick.put(N.packageName, false);          // installed but disabled (pm disable-user)
        onStick.put(W.packageName, false);
        onStick.put(Y.packageName, true);
        Set<String> usable = SettingsModel.usablePackages(onStick);
        check("disabled apps are not usable, enabled ones are", "[smarttube, stremio]",
                sortedIds(usable));
        check("disabled apps get no tile", "stremio*,smarttube,amazon", tiles("stremio", usable));
        check("saved app is disabled: falls back as for a missing one", "stremio*,smarttube,amazon", tiles("nuvio", usable));
        check("saved app is disabled: the search target falls back", "Stremio",
                Targets.choose("nuvio", usable).name);
        check("a spoken disabled app is treated as missing", "false", String.valueOf(usable.contains(N.packageName)));
        onStick.put(N.packageName, true);            // switched back on
        check("re-enabled comes back", "stremio,nuvio*,smarttube,amazon",
                tiles("nuvio", SettingsModel.usablePackages(onStick)));
        check("nothing enabled: Amazon alone", "amazon", tiles("stremio", SettingsModel.usablePackages(new HashMap<String, Boolean>())));
        check("null map: nothing usable", "[]", SettingsModel.usablePackages(null).toString());

        // ----- rows: as few lines as possible, kept even -----
        check("rows for 1", "[1]", sizes(1));
        check("rows for 2", "[2]", sizes(2));
        check("rows for 3", "[3]", sizes(3));
        check("rows for 4", "[2, 2]", sizes(4));
        check("rows for 5", "[3, 2]", sizes(5));
        check("rows for 6", "[3, 3]", sizes(6));
        check("rows for 0", "[]", sizes(0));
        int total = 0;
        for (int n : SettingsModel.rowSizes(SettingsModel.tiles("stremio", installed(S, N, W, T, Y)).size())) total += n;
        check("every tile (six at most) has a place", "6", String.valueOf(total));

        // ----- "say the app's name" is always on -----
        check("app names: nothing saved", true, SettingsModel.appNamesOn(null));
        check("app names: saved on", true, SettingsModel.appNamesOn("true"));
        check("app names: saved off is ignored", true, SettingsModel.appNamesOn("false"));
        check("app names: junk is ignored", true, SettingsModel.appNamesOn("0"));

        // ----- saved per-app Continue Watching "off" values are cleared -----
        Map<String, Object> old = new HashMap<>();
        old.put("cw_app_stremio", "0");
        old.put("cw_app_nuvio", "1");
        old.put("cw_app_smarttube", "0");
        old.put("cw_master", "0");
        old.put("target", "nuvio");
        List<String> stale = SettingsModel.staleAppOffKeys(old);
        Collections.sort(stale);
        check("per-app off values found, on values and other keys left", "[cw_app_smarttube, cw_app_stremio]", stale.toString());
        check("nothing saved: nothing to clear", "[]", SettingsModel.staleAppOffKeys(new HashMap<String, Object>()).toString());
        check("null prefs: nothing to clear", "[]", SettingsModel.staleAppOffKeys(null).toString());

        // ----- a 2.7.1 install's saved settings load without trouble -----
        Map<String, Object> v271 = new HashMap<>();
        v271.put("target", "wuplay");
        v271.put("active_target", "wuplay");
        v271.put("app_names", Boolean.FALSE);          // saved as a true/false value by 2.5
        v271.put("tivimate_prewarm", "always");
        v271.put("update_freq", "daily");
        v271.put("last_check", Long.valueOf(1_800_000_000_000L)); // a number, not text
        v271.put("skipped_version", "2.7.0");
        v271.put("notified_version", "2.7.1");
        v271.put("cw_app_stremio", Boolean.FALSE);     // an odd type must not break the scan
        v271.put("cw_app_nuvio", Integer.valueOf(0));
        v271.put("cw_app_wuplay", "0");
        check("2.7.1 prefs: only the real off value is stale", "[cw_app_nuvio, cw_app_wuplay]",
                sorted(SettingsModel.staleAppOffKeys(v271)).toString());
        check("2.7.1 prefs: app names is on", true, SettingsModel.appNamesOn(String.valueOf(v271.get("app_names"))));
        check("2.7.1 prefs: the saved app still marks its tile", "stremio,nuvio,wuplay*,amazon",
                tiles(String.valueOf(v271.get("target")), installed(S, N, W)));
        check("2.7.1 prefs: Daily reads as On", true, SettingsModel.checksOn((String) v271.get("update_freq")));
        check("2.7.1 prefs: Daily is kept by the schedule", "daily", UpdateSchedule.normalise((String) v271.get("update_freq")));

        // ----- update checks: On gives Weekly, Off gives Off, a saved Daily or Monthly is kept -----
        check("switch On saves weekly", "weekly", SettingsModel.frequencyForSwitch(true));
        check("switch Off saves off", "off", SettingsModel.frequencyForSwitch(false));
        check("nothing saved reads as On", true, SettingsModel.checksOn(null));
        check("weekly reads as On", true, SettingsModel.checksOn("weekly"));
        check("daily reads as On", true, SettingsModel.checksOn("daily"));
        check("monthly reads as On", true, SettingsModel.checksOn("monthly"));
        check("off reads as Off", false, SettingsModel.checksOn("off"));
        check("junk reads as On (the schedule treats it as weekly)", true, SettingsModel.checksOn("hourly"));
        check("saved daily is untouched until the switch is used", "daily", UpdateSchedule.normalise("daily"));
        check("saved monthly is untouched until the switch is used", "monthly", UpdateSchedule.normalise("monthly"));

        // ----- Skip this version: hidden until Check now is used on the Updates screen -----
        check("offer: not skipped is shown", true, SettingsModel.offerVisible(false, false));
        check("offer: skipped is hidden", false, SettingsModel.offerVisible(true, false));
        check("offer: skipped but Check now was used is shown again", true, SettingsModel.offerVisible(true, true));

        // ----- the "Update ready" button -----
        check("button: nothing waiting", false, SettingsModel.updateButtonShows(false, false, false));
        check("button: an update is waiting", true, SettingsModel.updateButtonShows(true, false, false));
        check("button: the waiting update was skipped", false, SettingsModel.updateButtonShows(true, true, false));
        check("button: installed, needs a restart", true, SettingsModel.updateButtonShows(false, false, true));
        check("button: a restart is waiting even if the version was skipped", true, SettingsModel.updateButtonShows(true, true, true));

        // Voice typing in keyboards: nothing saved is Off, in a beta too (a beta only adds logging); a saved 1 or 0 always wins
        check("kb_voice: nothing saved, beta -> Off", false, SettingsModel.kbVoiceOn(null, true));
        check("kb_voice: nothing saved, release -> Off", false, SettingsModel.kbVoiceOn(null, false));
        check("kb_voice: junk saved -> Off (beta)", false, SettingsModel.kbVoiceOn("x", true));
        check("kb_voice: junk saved -> Off (release)", false, SettingsModel.kbVoiceOn("", false));
        check("kb_voice: saved 1 -> On in a release", true, SettingsModel.kbVoiceOn("1", false));
        check("kb_voice: saved 1 -> On in a beta", true, SettingsModel.kbVoiceOn("1", true));
        check("kb_voice: saved 0 -> Off in a beta", false, SettingsModel.kbVoiceOn("0", true));
        check("kb_voice: the switch from On saves 0", "0", SettingsModel.kbVoiceValue(false));
        check("kb_voice: the switch from Off saves 1", "1", SettingsModel.kbVoiceValue(true));
        check("kb_voice: a press twice in a beta (default Off) -> On then Off", "true,false",
                SettingsModel.kbVoiceOn(SettingsModel.kbVoiceValue(!SettingsModel.kbVoiceOn(null, true)), true) + ","
                + SettingsModel.kbVoiceOn(SettingsModel.kbVoiceValue(!SettingsModel.kbVoiceOn("1", true)), true));
        check("kb_voice: the key name", "kb_voice", SettingsModel.KB_VOICE_KEY);
        check("kb_voice: the beta constant is off in a release build", false, com.metaljay.stremiovoice.Beta.ON);
        // 2.8.1 settings: the new key is ignored by the older clean-up, which only looks at cw_app_ switches
        Map<String, Object> mixed = new HashMap<>();
        mixed.put("kb_voice", "0");
        mixed.put("cw_master", "1");
        mixed.put("active_target", "stremio");
        check("2.8.1 logic: kb_voice is not a stale switch", "[]", SettingsModel.staleAppOffKeys(mixed).toString());
        mixed.put("cw_app_nuvio", "0");
        check("2.8.1 logic: cw_app_ switches still found beside kb_voice", "[cw_app_nuvio]", SettingsModel.staleAppOffKeys(mixed).toString());

        System.out.println(failures == 0 ? "All settings-screen cases pass." : failures + " settings-screen case(s) FAILED.");
        System.exit(failures == 0 ? 0 : 1);
    }

    private static String sortedIds(Set<String> packages) {
        List<String> ids = new ArrayList<>();
        for (String p : packages) {
            if (p.equals(Targets.STREMIO.packageName)) ids.add("stremio");
            else if (p.equals(Targets.SMARTTUBE.packageName)) ids.add("smarttube");
            else if (p.equals(Targets.NUVIO.packageName)) ids.add("nuvio");
            else if (p.equals(Targets.WUPLAY.packageName)) ids.add("wuplay");
            else ids.add(p);
        }
        Collections.sort(ids);
        return ids.toString();
    }

    private static List<String> sorted(List<String> l) {
        List<String> c = new ArrayList<>(l);
        Collections.sort(c);
        return c;
    }
}
