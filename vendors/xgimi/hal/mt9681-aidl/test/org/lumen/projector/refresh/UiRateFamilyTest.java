// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.refresh;

import org.lumen.core.UiRefresh;
import org.lumen.testkit.Check;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * the stock UI refresh rate (org.lumen.core.UiRefresh, its Android driver UiRefreshDriver, this family's
 * UiRateFamily). The rule is checked against the stock's: the model flag, the vendor's real timing, the list of screens,
 * the 120 Hz mode of the display. The family is checked against its stock files: which model files and which stock
 * getprop dumps carry the flag, the property names, and that the app asks only through the family and the driver asks
 * only where the flag is on.
 */
public final class UiRateFamilyTest {
    private static final Check CHECK = new Check("UiRateFamilyTest");

    static final String FLAG = "vendor.xgimi.display.hfr.enable";
    static final String TIMING = "vendor.xgimi.display.real_timing_refresh_rate";

    static void ok(String what, boolean v) { CHECK.ok(what, v); }

    /** The G0171 stock display (Lumen Installer report of a stock unit, dumpsys display): 1080p at 120, 100, 60, 50 Hz. */
    static List<UiRefresh.Mode> flagship() {
        return Arrays.asList(new UiRefresh.Mode(1, 1920, 1080, 120.00001f), new UiRefresh.Mode(2, 1920, 1080, 100.0f),
                new UiRefresh.Mode(3, 1920, 1080, 60.000004f), new UiRefresh.Mode(4, 1920, 1080, 50.0f));
    }

    /** The display of a model whose stock has one mode: 60 Hz. */
    static List<UiRefresh.Mode> single() {
        return Collections.singletonList(new UiRefresh.Mode(1, 1920, 1080, 60.000004f));
    }

    static List<String> tops(String... t) { return Arrays.asList(t); }

    static final String HOME = "org.lumen.home/org.lumen.home.HomeActivity";
    static final String PANEL = "org.lumen.panelapp/org.lumen.projector.ui.PanelActivity";
    static final String COVER = "org.lumen.eyecover/org.lumen.eyecover.CoverActivity";
    static final String PLAY = "com.xgimiru.player/com.xgimiru.player.TorrentPlayerActivity";
    static final Set<String> TRANSPARENT = new TreeSet<>(Arrays.asList("org.lumen.panelapp", "org.lumen.eyecover"));

    public static void main(String[] a) throws Exception {
        File gsi = new File(a[0]);
        gate();
        screens();
        front();
        target();
        request();
        families(gsi);
        wiring(gsi, new File(a[1]));
        CHECK.done();
    }

    /** The model flag is the stock's own: the property reads "1" and nothing else. */
    static void gate() {
        ok("flag 1 is offered", UiRefresh.offered("1"));
        ok("flag 0, empty, unset, true and ' 1' are not", !UiRefresh.offered("0") && !UiRefresh.offered("")
                && !UiRefresh.offered(null) && !UiRefresh.offered("true") && !UiRefresh.offered(" 1"));
        ok("the rate is 120", UiRefresh.RATE == 120);
    }

    static void screens() {
        Set<String> s = UiRefresh.screens();
        ok("the launcher, store, setup and the TV settings are screens, any activity",
                UiRefresh.listed("org.lumen.home/org.lumen.home.search.SearchActivity", s) && UiRefresh.listed(HOME, s)
                        && UiRefresh.listed("org.lumen.store/org.lumen.store.StoreActivity", s)
                        && UiRefresh.listed("org.lumen.setup/org.lumen.setup.SetupActivity", s)
                        && UiRefresh.listed("com.android.tv.settings/com.android.tv.settings.MainSettings", s));
        ok("the file list is a screen, its video and photo players are not",
                UiRefresh.listed("org.lumen.files/org.lumen.files.ui.FilesActivity", s)
                        && !UiRefresh.listed("org.lumen.files/org.lumen.files.open.PlayerActivity", s)
                        && !UiRefresh.listed("org.lumen.files/org.lumen.files.open.PhotoActivity", s));
        ok("players, casting, the HDMI input, the installer and any other app are not",
                !UiRefresh.listed(PLAY, s) && !UiRefresh.listed("org.lumen.miracast/org.lumen.miracast.MirrorActivity", s)
                        && !UiRefresh.listed("org.lumen.airplay/org.lumen.airplay.CastActivity", s)
                        && !UiRefresh.listed("org.lumen.tvinput/org.lumen.tvinput.PassthroughActivity", s)
                        && !UiRefresh.listed("org.lumen.installer/org.lumen.installer.MainActivity", s)
                        && !UiRefresh.listed("com.google.android.youtube.tv/x.Main", s));
        ok("a stock package name is no Lumen screen", !UiRefresh.listed("com.xgimi.home/com.xgimi.home.Main", s));
        ok("nothing, empty and a bare package are no screen", !UiRefresh.listed(null, s) && !UiRefresh.listed("", s)
                && !UiRefresh.listed("org.lumen.home", s) && !UiRefresh.listed("/x", s) && !UiRefresh.listed(HOME, null));
        ok("a package is not the prefix of another", !UiRefresh.listed("org.lumen.home.evil/x.Y", s));
    }

    /** The translucent screens of the projector app and the eye cover leave the decision to the screen under them. */
    static void front() {
        ok("the panel over the launcher: the launcher", HOME.equals(UiRefresh.front(tops(PANEL, HOME), TRANSPARENT)));
        ok("the panel over a film: the film", PLAY.equals(UiRefresh.front(tops(PANEL, PLAY), TRANSPARENT)));
        ok("the cover and a panel over the launcher: the launcher",
                HOME.equals(UiRefresh.front(tops(COVER, PANEL, HOME), TRANSPARENT)));
        ok("a screen of any other app in front decides itself", PLAY.equals(UiRefresh.front(tops(PLAY, HOME), TRANSPARENT)));
        ok("only translucent screens, nothing at all and a null entry: none",
                UiRefresh.front(tops(PANEL, COVER), TRANSPARENT) == null
                        && UiRefresh.front(tops(), TRANSPARENT) == null && UiRefresh.front(null, TRANSPARENT) == null
                        && HOME.equals(UiRefresh.front(tops(null, HOME), TRANSPARENT)));
        ok("no transparent set: the first one decides", PANEL.equals(UiRefresh.front(tops(PANEL, HOME), null)));
    }

    /** Stock findModeByRefreshRate over the modes of the display. */
    static void target() {
        UiRefresh.Mode cur = new UiRefresh.Mode(3, 1920, 1080, 60.000004f);
        UiRefresh.Mode t = UiRefresh.target(flagship(), cur);
        ok("the flagship display: the 120 Hz mode, id 1", t != null && t.id == 1);
        ok("the single 60 Hz mode: none (stock: skipped)", UiRefresh.target(single(), cur) == null);
        ok("119.88 Hz is the 120 Hz mode, 100 and 50 are not", UiRefresh.target(Collections.singletonList(
                new UiRefresh.Mode(7, 1920, 1080, 119.88f)), cur).id == 7
                && UiRefresh.target(Arrays.asList(new UiRefresh.Mode(2, 1920, 1080, 100f),
                new UiRefresh.Mode(4, 1920, 1080, 50f)), cur) == null
                && UiRefresh.target(Collections.singletonList(new UiRefresh.Mode(8, 1920, 1080, 119.2f)), cur) == null);
        ok("a 120 Hz mode of another size is not the one", UiRefresh.target(Collections.singletonList(
                new UiRefresh.Mode(9, 3840, 2160, 120f)), cur) == null);
        ok("two 120 Hz modes of the size: the first id", UiRefresh.target(Arrays.asList(new UiRefresh.Mode(6, 1920, 1080, 120f),
                new UiRefresh.Mode(5, 1920, 1080, 120f)), cur).id == 5);
        ok("no modes, no current, null: none", UiRefresh.target(null, cur) == null && UiRefresh.target(flagship(), null) == null
                && UiRefresh.target(new ArrayList<>(), cur) == null);
    }

    /** The whole decision, each condition alone red. */
    static void request() {
        UiRefresh.Mode cur = new UiRefresh.Mode(3, 1920, 1080, 60.000004f);
        Set<String> s = UiRefresh.screens();
        ok("flagship, timing 120, the launcher with a panel over it: 120",
                UiRefresh.request("1", 120, tops(PANEL, HOME), TRANSPARENT, s, flagship(), cur) == 120);
        ok("the same over a film: 0", UiRefresh.request("1", 120, tops(PANEL, PLAY), TRANSPARENT, s, flagship(), cur) == 0);
        ok("the same in the player itself: 0", UiRefresh.request("1", 120, tops(PLAY, HOME), TRANSPARENT, s, flagship(), cur) == 0);
        ok("no stock flag (any other model): 0 on the launcher",
                UiRefresh.request("0", 120, tops(HOME), TRANSPARENT, s, flagship(), cur) == 0
                        && UiRefresh.request(null, 120, tops(HOME), TRANSPARENT, s, flagship(), cur) == 0
                        && UiRefresh.request("", 120, tops(HOME), TRANSPARENT, s, flagship(), cur) == 0);
        ok("the panel timing is not 120 Hz (60, 100, unset): 0",
                UiRefresh.request("1", 60, tops(HOME), TRANSPARENT, s, flagship(), cur) == 0
                        && UiRefresh.request("1", 100, tops(HOME), TRANSPARENT, s, flagship(), cur) == 0
                        && UiRefresh.request("1", 0, tops(HOME), TRANSPARENT, s, flagship(), cur) == 0);
        ok("no 120 Hz mode on the display: 0", UiRefresh.request("1", 120, tops(HOME), TRANSPARENT, s, single(), cur) == 0);
        ok("nothing on screen: 0", UiRefresh.request("1", 120, tops(), TRANSPARENT, s, flagship(), cur) == 0);
    }

    /** The families: the stock model files and the stock getprop dumps that have the flag. */
    static void families(File gsi) throws Exception {
        // the xgimimodelname build.prop of each model as its image carries it (devices/<code>/image/*model_prop*)
        Set<String> models = new TreeSet<>();
        File[] devices = new File(gsi, "devices").listFiles();
        for (File d : devices == null ? new File[0] : devices) {
            File[] files = new File(d, "image").listFiles();
            for (File f : files == null ? new File[0] : files) {
                if (!f.getName().contains("model_prop") || !f.isFile()) continue;
                if (("\n" + read(f) + "\n").contains("\n" + FLAG + "=1\n")) models.add(d.getName());
            }
        }
        ok("the model files with the flag: the RS30 Flagship line only (G0155, G0169, G0171): " + models,
                models.equals(new TreeSet<>(Arrays.asList("g0155", "g0169", "g0171"))));
        String fam = read(new File(gsi, "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/projector/refresh/UiRateFamily.java"));
        ok("the family names the stock's two properties", fam.contains("PROP_FLAG = \"" + FLAG + "\"")
                && fam.contains("PROP_TIMING = \"" + TIMING + "\""));
        // the stock getprop dumps of the separate Lumen Installer, where they are beside this tree: the flag and the
        // vendor's timing on the flagship only
        File[] fixtures = new File(gsi, "apps/installer/test/fixtures/stock").listFiles();
        if (fixtures == null) {
            System.out.println("skip the stock dumps: apps/installer is not in this tree");
            return;
        }
        Set<String> dumps = new TreeSet<>(), timing = new TreeSet<>();
        for (File d : fixtures) {
            File p = new File(d, "getprop.txt");
            if (!p.isFile()) continue;
            String t = read(p);
            if (t.contains("[" + FLAG + "]: [1]")) dumps.add(d.getName());
            if (t.contains("[" + TIMING + "]: [120]")) timing.add(d.getName());
        }
        ok("the stock dumps with the flag: G0171 only (Z9X, RS 20, RS30 old line, MIRA have none): " + dumps,
                dumps.equals(Collections.singleton("G0171")));
        ok("the stock dump with the vendor timing at 120: G0171 " + timing, timing.equals(Collections.singleton("G0171")));
        ok("every stock dump that has the flag has the timing too", timing.containsAll(dumps));
    }

    /** The app asks only through the family, and the driver asks only where the flag is on, in the one setting. */
    static void wiring(File gsi, File appSource) throws Exception {
        String app = read(appSource);
        ok("the app starts the family's driver once, in a try, after Core",
                app.contains("org.lumen.projector.refresh.UiRateFamily.install(this, getPackageName(), Menu.EYEGUARD_PKG);")
                        && app.indexOf("LumenCore.start") < app.indexOf("UiRateFamily.install"));
        String drv = read(new File(gsi, "apps/core/lumen-core/src/org/lumen/core/android/UiRefreshDriver.java"));
        ok("the driver gives up before it registers anything without the stock flag",
                drv.indexOf("if (!UiRefresh.offered(flag)) {") > 0
                        && drv.indexOf("if (!UiRefresh.offered(flag)) {") < drv.indexOf("registerTaskStackListener"));
        ok("the one setting is min_refresh_rate", drv.contains("KEY = \"min_refresh_rate\"")
                && drv.split("Settings\\.System\\.putFloat\\(", -1).length == 2 && drv.contains("Settings.System.putFloat(cr, KEY, v)"));
        ok("a raise is marked before it is written and given back at the next start",
                drv.indexOf("putBoolean(RAISED, true)") > 0 && drv.indexOf("putBoolean(RAISED, true)") < drv.indexOf("put(cr, want)")
                        && drv.contains("giveBack(app);"));
        ok("no timer: one debounced postDelayed, no Thread, no sleep", drv.split("postDelayed\\(", -1).length == 2
                && !drv.contains("Thread") && !drv.contains("sleep("));
        ok("a found 120 without a note is a leftover, everything else is given back as it was",
                UiRefresh.before(120f) == 0f && UiRefresh.before(0f) == 0f && UiRefresh.before(60f) == 60f
                        && drv.contains("putFloat(BEFORE, UiRefresh.before(now))"));
        ok("a leftover goes also when nobody wants a raise",
                drv.contains("if (UiRefresh.before(now) != now) put(c.getContentResolver(), UiRefresh.before(now));")
                        && !drv.contains("} else if (raised) {"));
        String fam = read(new File(gsi, "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/projector/refresh/UiRateFamily.java"));
        int older = fam.indexOf("if (org.lumen.privacy.OlderImage.here()) {");
        ok("an older image gets no raise: a rollback there would leave it", older > 0
                && fam.indexOf("return;", older) < fam.indexOf("UiRefreshDriver.install(") && fam.indexOf("UiRefreshDriver.off(app", older) > older);
        String man = read(new File(gsi, "apps/LumenProjector/host/activity/AndroidManifest.xml"));
        ok("the app may read the tasks and runs as the system", man.contains("android.permission.REAL_GET_TASKS")
                && man.contains("android:sharedUserId=\"android.uid.system\""));
    }

    static String read(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }
}
