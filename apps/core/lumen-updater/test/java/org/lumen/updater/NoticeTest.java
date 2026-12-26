// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** The one-time statistics notice: when it becomes due at boot, and when it may show. */
public final class NoticeTest {
    @Test
    void dueAfterAnUpdate() {
        // dueAtBoot(setupDone, seen, statsOn, lastVc, vc)
        assertWithMessage("update from a version without the notice").that(NoticeRule.dueAtBoot(true, false, true, 0, 10010)).isTrue();
        assertWithMessage("update between notice versions").that(NoticeRule.dueAtBoot(true, false, true, 10009, 10010)).isTrue();
        assertWithMessage("plain reboot, same version").that(NoticeRule.dueAtBoot(true, false, true, 10010, 10010)).isFalse();
        assertWithMessage("fresh install: setup still running").that(NoticeRule.dueAtBoot(false, false, true, 0, 10010)).isFalse();
        assertWithMessage("saw the setup's Done page").that(NoticeRule.dueAtBoot(true, true, true, 10009, 10010)).isFalse();
        assertWithMessage("switch already off").that(NoticeRule.dueAtBoot(true, false, false, 10009, 10010)).isFalse();
        assertWithMessage("no version code").that(NoticeRule.dueAtBoot(true, false, true, 0, 0)).isFalse();
        assertWithMessage("no version code any more").that(NoticeRule.dueAtBoot(true, false, true, 10009, 0)).isFalse();
    }

    @Test
    void onlyOverTheHomeScreen() {
        // canShow(home, top, interactive, playing)
        String home = "org.lumen.home/org.lumen.home.HomeActivity";
        assertWithMessage("home in front").that(NoticeRule.canShow(home, home, true, false)).isTrue();
        assertWithMessage("screensaver of the home package")
                .that(NoticeRule.canShow(home, "org.lumen.home/android.service.dreams.DreamActivity", true, false)).isFalse();
        assertWithMessage("HDMI input in front").that(NoticeRule.canShow(home, "org.lumen.tvinput/.HdmiActivity", true, false)).isFalse();
        assertWithMessage("film in front").that(NoticeRule.canShow(home, "org.lumen.play/.PlayerActivity", true, false)).isFalse();
        assertWithMessage("music playing over home").that(NoticeRule.canShow(home, home, true, true)).isFalse();
        assertWithMessage("screen off").that(NoticeRule.canShow(home, home, false, false)).isFalse();
        assertWithMessage("no home known").that(NoticeRule.canShow(null, null, true, false)).isFalse();
        assertWithMessage("top unknown").that(NoticeRule.canShow(home, null, true, false)).isFalse();
    }
}
