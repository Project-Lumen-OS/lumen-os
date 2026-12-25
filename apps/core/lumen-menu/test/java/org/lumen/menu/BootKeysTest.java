// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * BootKeys: a power press during the start does nothing, as the stock drops every key while its start picture runs. Two logs of users are
 * replayed (fixtures/boot_press): in the second one the press came after sys.boot_completed was set and before Android posted BOOT_COMPLETED.
 */
final class BootKeysTest {
    /** Milliseconds of the day of a log line ("MM-DD HH:MM:SS.mmm ..."). */
    private static long ms(String line) {
        String[] t = line.substring(6, 18).split("[:.]");
        return ((Long.parseLong(t[0]) * 60 + Long.parseLong(t[1])) * 60 + Long.parseLong(t[2])) * 1000 + Long.parseLong(t[3]);
    }

    private static long at(List<String> log, String marker) {
        for (String l : log) if (!l.startsWith("#") && l.contains(marker)) return ms(l);
        throw new IllegalStateException("no " + marker);
    }

    /** The start's state at {@code t}: animation end, sys.boot_completed and the user unlock as they happened. */
    private static String refuseAt(long t, long animEnd, long bootProp, long unlocked) {
        return BootKeys.refuse(t >= bootProp ? "1" : "", t >= animEnd ? "stopped" : "running", t >= unlocked);
    }

    /** The starts of one fixture, split at lines "@". */
    private static List<List<String>> starts(String file) {
        List<List<String>> all = new ArrayList<>();
        List<String> cur = new ArrayList<>();
        for (String l : Model.file("apps/core/lumen-menu/test/fixtures/boot_press/" + file).split("\n")) {
            if (l.equals("@")) { all.add(cur); cur = new ArrayList<>(); }
            else cur.add(l);
        }
        all.add(cur);
        return all;
    }

    @Test void aPressDuringTheStartDoesNothing() {
        assertWithMessage("animation running, start not complete").that(BootKeys.refuse("", "running", false)).isEqualTo("boot animation running");
        assertWithMessage("animation running after the start (stock)").that(BootKeys.refuse("1", "running", true)).isEqualTo("boot animation running");
        assertWithMessage("animation over, start not complete").that(BootKeys.refuse("", "stopped", false)).isEqualTo("start not complete");
        assertWithMessage("properties unreadable: still the start").that(BootKeys.refuse(null, null, false)).isEqualTo("start not complete");
        assertWithMessage("start complete 0").that(BootKeys.refuse("0", "", true)).isEqualTo("start not complete");
        assertWithMessage("sys.boot_completed set, user not unlocked yet: still the start")
                .that(BootKeys.refuse("1", "stopped", false)).isEqualTo("start not complete (user not unlocked)");
        assertWithMessage("started, unlocked, animation over: the press acts").that(BootKeys.refuse("1", "stopped", true)).isNull();
        assertWithMessage("started, unlocked, no animation service: the press acts").that(BootKeys.refuse("1", "", true)).isNull();
        assertWithMessage("the two Android properties")
                .that("sys.boot_completed".equals(BootKeys.BOOT_COMPLETED) && "init.svc.bootanim".equals(BootKeys.BOOTANIM)).isTrue();
    }

    @Test void thePressThatOpenedThePowerMenuDuringAStart() {
        List<String> log = starts("menu.txt").get(0);
        long animEnd = at(log, "sf_stop_bootanim"), menu = at(log, "Z9xPowerMenu"), posted = at(log, "Posting BOOT_COMPLETED");
        assertWithMessage("the menu opened after the animation and before the start completed").that(animEnd < menu && menu < posted).isTrue();
        // that log has no boot phase lines: the worst case is sys.boot_completed already set at the animation end
        assertWithMessage("the press that opened the power menu does nothing").that(refuseAt(menu, animEnd, animEnd, posted)).isNotNull();
        assertWithMessage("that press going down up to 0.4 s earlier too").that(refuseAt(menu - 400, animEnd, animEnd, posted)).isNotNull();
        assertWithMessage("a press 1 s after BOOT_COMPLETED acts").that(refuseAt(posted + 1000, animEnd, animEnd, posted)).isNull();
    }

    @Test void thePressBetweenTheTwoSignsOfAFinishedStart() {
        int n = 0;
        for (List<String> s : starts("two_starts.txt")) {
            n++;
            String w = "start " + n + ": ";
            long end = at(s, "sf_stop_bootanim"), prop = at(s, "OnBootPhase_1000"), m = at(s, "Z9xPowerMenu"),
                    post = at(s, "Posting BOOT_COMPLETED");
            assertWithMessage(w + "the menu opened after sys.boot_completed and before BOOT_COMPLETED").that(end < prop && prop < m && m < post).isTrue();
            assertWithMessage(w + "the two properties alone (the beta35 rule) let the press through").that(refuseAt(m, end, prop, m)).isNull();
            assertWithMessage(w + "the press that opened the power menu does nothing").that(refuseAt(m, end, prop, post)).isNotNull();
            assertWithMessage(w + "that press going down up to 0.4 s earlier too").that(refuseAt(m - 400, end, prop, post)).isNotNull();
            assertWithMessage(w + "a press 1 s after BOOT_COMPLETED acts").that(refuseAt(post + 1000, end, prop, post)).isNull();
        }
        assertWithMessage("both starts replayed").that(n == 2).isTrue();
    }
}
