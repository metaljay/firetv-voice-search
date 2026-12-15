import com.metaljay.cw.Config;
import com.metaljay.cw.Json;
import com.metaljay.cw.Runner;
import com.metaljay.cw.SmartTubeReader;
import com.metaljay.cw.WatchItem;
import com.metaljay.stremiovoice.CwStatus;
import com.metaljay.stremiovoice.SettingsModel;
import com.metaljay.stremiovoice.Targets;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Continue Watching page (2.9.1): the helper reading cw_max and cw_days, the app switches and the
 * card count in a whole run, the page's value cycles and app list, the one-time cleanup keeping a new
 * switch, and the status words.
 */
public class CwSettingsTest {

    static String prefs(String... kv) {
        StringBuilder sb = new StringBuilder("<map>");
        for (int i = 0; i < kv.length; i += 2) sb.append("<string name=\"").append(kv[i]).append("\">").append(kv[i + 1]).append("</string>");
        return sb.append("</map>").toString();
    }

    static Set<String> pkgs(Targets.Target... ts) {
        Set<String> s = new HashSet<String>();
        for (Targets.Target t : ts) s.add(t.packageName);
        return s;
    }

    static String names(List<Targets.Target> l) {
        List<String> out = new ArrayList<String>();
        for (Targets.Target t : l) out.add(t.id);
        return out.toString();
    }

    /** A picture maker that draws without downloading: a SmartTube card has no picture of its own and is only built with one. */
    static CwRunnerTest.FakeArt art() {
        CwRunnerTest.FakeArt a = new CwRunnerTest.FakeArt();
        a.provisional = false;
        return a;
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        // ----- Config: card count and days -----
        CwKit.eq("cw_max missing gives 3", 3, Config.parse("<map></map>").maxCards());
        CwKit.eq("cw_max with no file gives 3", 3, Config.parse(null).maxCards());
        CwKit.eq("cw_max 0 gives 3", 3, Config.parse(prefs("cw_max", "0")).maxCards());
        CwKit.eq("cw_max 9 gives 3", 3, Config.parse(prefs("cw_max", "9")).maxCards());
        CwKit.eq("cw_max x gives 3", 3, Config.parse(prefs("cw_max", "x")).maxCards());
        CwKit.eq("cw_max 10 gives 3", 3, Config.parse(prefs("cw_max", "10")).maxCards());
        CwKit.eq("cw_max empty gives 3", 3, Config.parse(prefs("cw_max", "")).maxCards());
        CwKit.eq("cw_max 6 gives 6", 6, Config.parse(prefs("cw_max", "6")).maxCards());
        CwKit.eq("cw_max 1 gives 1", 1, Config.parse(prefs("cw_max", "1")).maxCards());
        CwKit.eq("cw_days missing gives 30", 30, Config.parse("<map></map>").expiryDays());
        CwKit.eq("cw_days 5 gives 30", 30, Config.parse(prefs("cw_days", "5")).expiryDays());
        CwKit.eq("cw_days x gives 30", 30, Config.parse(prefs("cw_days", "x")).expiryDays());
        CwKit.eq("cw_days 7 gives 7", 7, Config.parse(prefs("cw_days", "7")).expiryDays());
        CwKit.eq("cw_days 3 gives 3", 3, Config.parse(prefs("cw_days", "3")).expiryDays());
        CwKit.eq("cw_days 14 gives 14", 14, Config.parse(prefs("cw_days", "14")).expiryDays());
        CwKit.eq("cw_days 30 gives 30", 30, Config.parse(prefs("cw_days", "30")).expiryDays());

        // ----- Runner: a whole run with the new settings -----
        long NOW = CwRunnerTest.NOW;
        File stDir = Files.createTempDirectory("cwst").toFile();
        File stFile = new File(stDir, "acct" + SmartTubeReader.SUFFIX);
        Files.write(stFile.toPath(), CwAppsTest.stRecord("1", "Test Video Three", "CCCCCCCCCCC", 134766, 1766000).getBytes(StandardCharsets.UTF_8));
        stFile.setLastModified(NOW - 90000L);   // the newest title of all
        String smartTubeCard = WatchItem.cardId("smarttube", "CCCCCCCCCCC");

        Runner.Env e0 = CwRunnerTest.env(CwRunnerTest.tmp(), null, false, new CwRowTest.FakeStore());
        e0.smartTubeDir = stDir; e0.art = art();
        Runner.Outcome o0 = Runner.run(e0);
        Map<String, Object> idx0 = Json.map(Json.map(Json.parse(CwRunnerTest.read(new File(e0.cwDir, "cards.json")))).get("cards"));
        CwKit.check("run: by default the SmartTube card is there (it is the newest)", idx0.containsKey(smartTubeCard) && o0.cards == 3);

        Runner.Env e1 = CwRunnerTest.env(CwRunnerTest.tmp(), prefs("cw_app_smarttube", "0"), false, new CwRowTest.FakeStore());
        e1.smartTubeDir = stDir; e1.art = art();
        Runner.run(e1);
        Map<String, Object> idx1 = Json.map(Json.map(Json.parse(CwRunnerTest.read(new File(e1.cwDir, "cards.json")))).get("cards"));
        CwKit.check("run: cw_app_smarttube=0 gives no SmartTube card", !idx1.containsKey(smartTubeCard));
        CwKit.eq("run: ... and the other apps still give their cards", 3, idx1.size());

        Runner.Env e2 = CwRunnerTest.env(CwRunnerTest.tmp(), prefs("cw_max", "1"), false, new CwRowTest.FakeStore());
        e2.smartTubeDir = stDir; e2.art = art();
        Runner.Outcome o2 = Runner.run(e2);
        CwKit.eq("run: cw_max=1 gives one card", 1, o2.cards);
        CwKit.check("run: cw_max=1 and the status file says cards=1", CwRunnerTest.read(new File(e2.cwDir, "status")).contains("cards=1\n"));
        CwKit.check("run: the status file has the time", CwStatus.time(CwRunnerTest.read(new File(e2.cwDir, "status"))) == NOW);

        Runner.Env e3 = CwRunnerTest.env(CwRunnerTest.tmp(), prefs("cw_max", "6"), false, new CwRowTest.FakeStore());
        e3.smartTubeDir = stDir; e3.art = art();
        Runner.Outcome o3 = Runner.run(e3);
        CwKit.check("run: cw_max=6 gives every title there is, up to six", o3.cards > 3 && o3.cards <= 6);
        CwKit.check("run: cw_max=6, the status file says so", CwRunnerTest.read(new File(e3.cwDir, "status")).contains("cards=" + o3.cards + "\n"));

        Runner.Env e4 = CwRunnerTest.env(CwRunnerTest.tmp(), prefs("cw_days", "3"), false, new CwRowTest.FakeStore());
        e4.smartTubeDir = stDir; e4.art = art();
        Runner.run(e4);
        Map<String, Object> idx4 = Json.map(Json.map(Json.parse(CwRunnerTest.read(new File(e4.cwDir, "cards.json")))).get("cards"));
        CwKit.check("run: cw_days=3 keeps the title watched 90 seconds ago", idx4.containsKey(smartTubeCard));
        stFile.setLastModified(NOW - 4L * 24 * 60 * 60 * 1000);
        Runner.Env e5 = CwRunnerTest.env(CwRunnerTest.tmp(), prefs("cw_days", "3", "cw_max", "6"), false, new CwRowTest.FakeStore());
        e5.smartTubeDir = stDir; e5.art = art();
        Runner.run(e5);
        Map<String, Object> idx5 = Json.map(Json.map(Json.parse(CwRunnerTest.read(new File(e5.cwDir, "cards.json")))).get("cards"));
        CwKit.check("run: cw_days=3 drops a title last watched 4 days ago", !idx5.containsKey(smartTubeCard));
        Runner.Env e6 = CwRunnerTest.env(CwRunnerTest.tmp(), prefs("cw_days", "7", "cw_max", "6"), false, new CwRowTest.FakeStore());
        e6.smartTubeDir = stDir; e6.art = art();
        Runner.run(e6);
        Map<String, Object> idx6 = Json.map(Json.map(Json.parse(CwRunnerTest.read(new File(e6.cwDir, "cards.json")))).get("cards"));
        CwKit.check("run: cw_days=7 keeps a title last watched 4 days ago", idx6.containsKey(smartTubeCard));

        // ----- the page's values: the cycle orders wrap, bad saved values fall back -----
        CwKit.eq("max: 1 goes to 2", 2, SettingsModel.cwMaxNext(1));
        CwKit.eq("max: 3 goes to 4", 4, SettingsModel.cwMaxNext(3));
        CwKit.eq("max: 6 wraps to 1", 1, SettingsModel.cwMaxNext(6));
        CwKit.eq("max: an odd value restarts from the default's next", 4, SettingsModel.cwMaxNext(9));
        CwKit.eq("max: nothing saved is 3", 3, SettingsModel.cwMax(null));
        CwKit.eq("max: x is 3", 3, SettingsModel.cwMax("x"));
        CwKit.eq("max: 0 is 3", 3, SettingsModel.cwMax("0"));
        CwKit.eq("max: 7 is 3", 3, SettingsModel.cwMax("7"));
        CwKit.eq("max: 5 is 5", 5, SettingsModel.cwMax("5"));
        CwKit.eq("days: 3 goes to 7", 7, SettingsModel.cwDaysNext(3));
        CwKit.eq("days: 7 goes to 14", 14, SettingsModel.cwDaysNext(7));
        CwKit.eq("days: 14 goes to 30", 30, SettingsModel.cwDaysNext(14));
        CwKit.eq("days: 30 wraps to 3", 3, SettingsModel.cwDaysNext(30));
        CwKit.eq("days: nothing saved is 30", 30, SettingsModel.cwDays(null));
        CwKit.eq("days: 5 is 30", 30, SettingsModel.cwDays("5"));
        CwKit.eq("days: 14 is 14", 14, SettingsModel.cwDays("14"));
        CwKit.check("app switch: nothing saved is On", SettingsModel.cwAppOn(null));
        CwKit.check("app switch: 1 is On", SettingsModel.cwAppOn("1"));
        CwKit.check("app switch: 0 is Off", !SettingsModel.cwAppOn("0"));

        // ----- the page lists only installed apps, in the order of the covered list -----
        String[] covered = {"stremio", "nuvio", "smarttube", "tivimate", "wuplay"};
        CwKit.eq("apps: all five installed", "[stremio, nuvio, smarttube, tivimate, wuplay]",
                names(SettingsModel.cwApps(covered, pkgs(Targets.STREMIO, Targets.NUVIO, Targets.SMARTTUBE, Targets.TIVIMATE, Targets.WUPLAY))));
        CwKit.eq("apps: only the installed ones, Amazon never", "[stremio, smarttube]",
                names(SettingsModel.cwApps(covered, pkgs(Targets.SMARTTUBE, Targets.STREMIO, Targets.AMAZON))));
        CwKit.eq("apps: none installed", "[]", names(SettingsModel.cwApps(covered, new HashSet<String>())));
        CwKit.eq("apps: the other package names are ignored", "[]", names(SettingsModel.cwApps(covered, new HashSet<String>(Arrays.asList("com.other.app")))));

        // ----- the one-time cleanup never wipes a switch saved on the new page -----
        Map<String, Object> fresh = new HashMap<String, Object>();
        fresh.put("cw_app_nuvio", "0");
        CwKit.eq("migrate: marker not set: the old off switch is cleared", "[cw_app_nuvio]", SettingsModel.migrationClears(fresh).toString());
        fresh.put("settings_v28", "1");
        CwKit.eq("migrate: marker set: cw_app_nuvio=0 is kept", "[]", SettingsModel.migrationClears(fresh).toString());
        CwKit.eq("migrate: marker set, other switches too", "[]", SettingsModel.migrationClears(fresh).toString());
        CwKit.eq("migrate: no prefs at all", "[]", SettingsModel.migrationClears(null).toString());
        Map<String, Object> notSet = new HashMap<String, Object>();
        notSet.put("cw_app_nuvio", "0");
        notSet.put("settings_v28", "0");
        CwKit.eq("migrate: a marker that is not 1 does not count", "[cw_app_nuvio]", SettingsModel.migrationClears(notSet).toString());

        // ----- the status words -----
        CwKit.check("status: waiting says Amazon's row is missing", CwStatus.line(true, "state=waiting\n").contains("Continue watching row is missing right now"));
        CwKit.eq("status: held says waiting for the home screen", "On (waiting for the home screen)", CwStatus.line(true, "state=held\n"));
        CwKit.eq("status: ok is still plain On", "On", CwStatus.line(true, "state=on\ncards=3\ntime=5\n"));
        CwKit.eq("page: waiting", "Waiting: Amazon's Continue watching row is missing right now. Your cards come back when it does.",
                CwStatus.pageLine(true, "state=waiting\ncards=0\ntime=5\n", "09:27"));
        CwKit.eq("page: held", "Waiting for the home screen", CwStatus.pageLine(true, "state=held\n", "09:27"));
        CwKit.eq("page: paused", "Paused: Amazon's home screen changed", CwStatus.pageLine(true, "state=paused\n", "09:27"));
        CwKit.eq("page: last updated, three cards", "Last updated 09:27 · 3 cards", CwStatus.pageLine(true, "state=on\ncards=3\ntime=5\n", "09:27"));
        CwKit.eq("page: one card is singular", "Last updated 09:27 · 1 card", CwStatus.pageLine(true, "state=on\ncards=1\ntime=5\n", "09:27"));
        CwKit.eq("page: no cards", "Last updated 09:27 · 0 cards", CwStatus.pageLine(true, "state=on\ncards=0\ntime=5\n", "09:27"));
        CwKit.eq("page: never run: nothing to say", null, CwStatus.pageLine(true, null, null));
        CwKit.eq("page: no time yet: nothing to say", null, CwStatus.pageLine(true, "state=on\ncards=3\n", null));
        CwKit.eq("page: switch off: nothing to say", null, CwStatus.pageLine(false, "state=on\ncards=3\ntime=5\n", "09:27"));

        CwKit.done("CwSettings");
    }
}
