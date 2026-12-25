// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** The update modes: the default, the kept choices, the row, the idle window. */
public final class AutoModeTest {
    @Test
    void onlyNotifyUntilTheUserChooses() {
        // the default: a unit that never chose (the old default Download automatically was never saved) is on Notify only
        assertWithMessage("default is Notify only").that(AutoMode.DEFAULT).isEqualTo(AutoMode.NOTIFY);
        assertWithMessage("saved values")
                .that(AutoMode.OFF + " " + AutoMode.NOTIFY + " " + AutoMode.DOWNLOAD + " " + AutoMode.INSTALL).isEqualTo("0 1 2 3");
        // a saved choice stays as it is (shown as saved), an unknown value shows the default
        for (int m = AutoMode.OFF; m <= AutoMode.INSTALL; m++) assertWithMessage("saved " + m + " stays").that(AutoMode.shown(m)).isEqualTo(m);
        assertWithMessage("unknown value").that(AutoMode.shown(7)).isEqualTo(AutoMode.NOTIFY);
        assertWithMessage("negative value").that(AutoMode.shown(-1)).isEqualTo(AutoMode.NOTIFY);
    }

    @Test
    void theRow() {
        // the row: three modes in the maintainer's order, Off is not offered again
        assertWithMessage("row order").that(AutoMode.CYCLE[0] + " " + AutoMode.CYCLE[1] + " " + AutoMode.CYCLE[2]).isEqualTo("1 2 3");
        assertWithMessage("row length").that(AutoMode.CYCLE.length).isEqualTo(3);
        assertWithMessage("notify -> download").that(AutoMode.next(AutoMode.NOTIFY)).isEqualTo(AutoMode.DOWNLOAD);
        assertWithMessage("download -> install").that(AutoMode.next(AutoMode.DOWNLOAD)).isEqualTo(AutoMode.INSTALL);
        assertWithMessage("install -> notify").that(AutoMode.next(AutoMode.INSTALL)).isEqualTo(AutoMode.NOTIFY);
        assertWithMessage("off -> notify").that(AutoMode.next(AutoMode.OFF)).isEqualTo(AutoMode.NOTIFY);
        assertWithMessage("unknown -> notify").that(AutoMode.next(9)).isEqualTo(AutoMode.NOTIFY);
    }

    @Test
    void whatAModeDoesByItself() {
        // what each mode does by itself
        assertWithMessage("off checks").that(AutoMode.checks(AutoMode.OFF)).isFalse();
        assertWithMessage("notify checks").that(AutoMode.checks(AutoMode.NOTIFY)).isTrue();
        assertWithMessage("download checks").that(AutoMode.checks(AutoMode.DOWNLOAD)).isTrue();
        assertWithMessage("install checks").that(AutoMode.checks(AutoMode.INSTALL)).isTrue();
        assertWithMessage("off downloads").that(AutoMode.downloads(AutoMode.OFF)).isFalse();
        assertWithMessage("notify downloads").that(AutoMode.downloads(AutoMode.NOTIFY)).isFalse();
        assertWithMessage("download downloads").that(AutoMode.downloads(AutoMode.DOWNLOAD)).isTrue();
        assertWithMessage("install downloads").that(AutoMode.downloads(AutoMode.INSTALL)).isTrue();
        for (int m = AutoMode.OFF; m <= AutoMode.DOWNLOAD; m++) {
            assertWithMessage("mode " + m + " never installs alone").that(AutoMode.installsAlone(m, false)).isFalse();
        }
        assertWithMessage("install mode, update_engine").that(AutoMode.installsAlone(AutoMode.INSTALL, false)).isTrue();
        assertWithMessage("install mode, recovery (restarts at once)").that(AutoMode.installsAlone(AutoMode.INSTALL, true)).isFalse();
    }

    @Test
    void theIdleWindow() {
        // the idle window: the launcher in front (under the screensaver) and nothing playing, nothing else
        String home = "org.lumen.home/org.lumen.home.HomeActivity";
        assertWithMessage("launcher in front, quiet").that(AutoMode.idleFree(home, home, false)).isTrue();
        assertWithMessage("music over the launcher").that(AutoMode.idleFree(home, home, true)).isFalse();
        assertWithMessage("HDMI source in front").that(AutoMode.idleFree(home, "org.lumen.tvinput/.PassthroughActivity", false)).isFalse();
        assertWithMessage("a film in front").that(AutoMode.idleFree(home, "org.videolan.vlc/.gui.video.VideoPlayerActivity", false)).isFalse();
        assertWithMessage("the screensaver itself (nothing under it known)")
                .that(AutoMode.idleFree(home, "org.lumen.home/android.service.dreams.DreamActivity", false)).isFalse();
        assertWithMessage("front unknown").that(AutoMode.idleFree(home, null, false)).isFalse();
        assertWithMessage("no launcher known").that(AutoMode.idleFree(null, null, false)).isFalse();
        assertWithMessage("empty launcher name").that(AutoMode.idleFree("", "", false)).isFalse();
    }
}
