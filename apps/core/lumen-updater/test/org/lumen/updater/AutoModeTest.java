// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

/** Host check of the update modes (2026-12-16): the default, the kept choices, the row, the idle window. */
public final class AutoModeTest {
    private static int fails, runs;

    private static void eq(String what, Object want, Object got) {
        runs++;
        if (!want.equals(got)) {
            fails++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    public static void main(String[] a) {
        // the default: a unit that never chose (the old default Download automatically was never saved) is on Notify only
        eq("default is Notify only", AutoMode.NOTIFY, AutoMode.DEFAULT);
        eq("saved values", "0 1 2 3", AutoMode.OFF + " " + AutoMode.NOTIFY + " " + AutoMode.DOWNLOAD + " " + AutoMode.INSTALL);
        // a saved choice stays as it is (shown as saved), an unknown value shows the default
        for (int m = AutoMode.OFF; m <= AutoMode.INSTALL; m++) eq("saved " + m + " stays", m, AutoMode.shown(m));
        eq("unknown value", AutoMode.NOTIFY, AutoMode.shown(7));
        eq("negative value", AutoMode.NOTIFY, AutoMode.shown(-1));
        // the row: three modes in the maintainer's order, Off is not offered again
        eq("row order", "1 2 3", AutoMode.CYCLE[0] + " " + AutoMode.CYCLE[1] + " " + AutoMode.CYCLE[2]);
        eq("row length", 3, AutoMode.CYCLE.length);
        eq("notify -> download", AutoMode.DOWNLOAD, AutoMode.next(AutoMode.NOTIFY));
        eq("download -> install", AutoMode.INSTALL, AutoMode.next(AutoMode.DOWNLOAD));
        eq("install -> notify", AutoMode.NOTIFY, AutoMode.next(AutoMode.INSTALL));
        eq("off -> notify", AutoMode.NOTIFY, AutoMode.next(AutoMode.OFF));
        eq("unknown -> notify", AutoMode.NOTIFY, AutoMode.next(9));
        // what each mode does by itself
        eq("off checks", false, AutoMode.checks(AutoMode.OFF));
        eq("notify checks", true, AutoMode.checks(AutoMode.NOTIFY));
        eq("download checks", true, AutoMode.checks(AutoMode.DOWNLOAD));
        eq("install checks", true, AutoMode.checks(AutoMode.INSTALL));
        eq("off downloads", false, AutoMode.downloads(AutoMode.OFF));
        eq("notify downloads", false, AutoMode.downloads(AutoMode.NOTIFY));
        eq("download downloads", true, AutoMode.downloads(AutoMode.DOWNLOAD));
        eq("install downloads", true, AutoMode.downloads(AutoMode.INSTALL));
        for (int m = AutoMode.OFF; m <= AutoMode.DOWNLOAD; m++) {
            eq("mode " + m + " never installs alone", false, AutoMode.installsAlone(m, false));
        }
        eq("install mode, update_engine", true, AutoMode.installsAlone(AutoMode.INSTALL, false));
        eq("install mode, recovery (restarts at once)", false, AutoMode.installsAlone(AutoMode.INSTALL, true));
        // the idle window: the launcher in front (under the screensaver) and nothing playing, nothing else
        String home = "org.lumen.home/org.lumen.home.HomeActivity";
        eq("launcher in front, quiet", true, AutoMode.idleFree(home, home, false));
        eq("music over the launcher", false, AutoMode.idleFree(home, home, true));
        eq("HDMI source in front", false, AutoMode.idleFree(home, "org.lumen.tvinput/.PassthroughActivity", false));
        eq("a film in front", false, AutoMode.idleFree(home, "org.videolan.vlc/.gui.video.VideoPlayerActivity", false));
        eq("the screensaver itself (nothing under it known)", false,
                AutoMode.idleFree(home, "org.lumen.home/android.service.dreams.DreamActivity", false));
        eq("front unknown", false, AutoMode.idleFree(home, null, false));
        eq("no launcher known", false, AutoMode.idleFree(null, null, false));
        eq("empty launcher name", false, AutoMode.idleFree("", "", false));
        System.out.println(fails == 0 ? "auto mode tests passed=" + runs + " failed=0" : "auto mode tests failed=" + fails);
        if (fails != 0) System.exit(1);
    }
}
