// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;

import org.junit.Test;

/** Which boot is a reset that nobody asked for while the projector was dark: only such a one is powered off again. */
public final class BootDarkTest {
    private static final long NOW = 1_800_000_000_000L;
    private static final String NOBODY = "(null)", RESET = "pm51-wdt-reset";

    private static boolean dark(String prev, boolean orderly, long sinceOff, String reason, String wake, String wdt, String last, long now) {
        return BootDark.unattended(prev, orderly, sinceOff, reason, wake, wdt, last, now) != null;
    }

    private static boolean afterStandby(String reason, String wake, String wdt, String last) { return dark("standby", false, -1, reason, wake, wdt, last, NOW); }

    @Test public void aResetInTheDarkStaysDark() {
        for (String reason : new String[] {"0xF1", "0xf1", "0xD1"}) {
            assertThat(dark("standby", false, -1, reason, NOBODY, RESET, "", NOW)).isTrue();
            assertThat(dark("sleep", false, -1, reason, NOBODY, RESET, "watchdog", NOW)).isTrue();
        }
    }

    @Test public void aProjectorThatWasInUseComesBack() {
        for (String prev : new String[] {"active", "unknown", null}) assertThat(dark(prev, false, -1, "0xF1", NOBODY, RESET, "", NOW)).isFalse();
    }

    @Test public void somebodyOrThePlugTurnedItOn() {
        assertThat(afterStandby("0xF1", "keypad0", RESET, "")).isFalse();
        assertThat(afterStandby("0xF1", NOBODY, "no-pm-wdt-reset", "")).isFalse();
        assertThat(afterStandby("0xF1", NOBODY, "", "")).isFalse();
        assertThat(afterStandby("0x01", NOBODY, RESET, "")).isFalse();
        assertThat(dark("standby", false, -1, "0xF1", NOBODY, RESET, "", 1_000)).isFalse();      // the clock was lost with the power
    }

    @Test public void aRestartThatSomebodyAskedForIsNoReset() {
        assertThat(dark("standby", true, -1, "0xF1", NOBODY, RESET, "", NOW)).isFalse();
        for (String last : new String[] {"reboot,lumen-ota", "shutdown,userrequested", "shutdown", "bootloader", "recovery", "fastboot"}) {
            assertThat(afterStandby("0xF1", NOBODY, RESET, last)).isFalse();
        }
    }

    @Test public void aPowerOffThatEndedInAResetIsPoweredOffAgainOnlyWhenItCameSoon() {
        assertThat(dark("off", false, 0, "0xF1", NOBODY, RESET, "", NOW)).isTrue();
        assertThat(dark("off", true, BootDark.OFF_RESET_WINDOW_MS, "0xF1", NOBODY, RESET, "shutdown,userrequested", NOW)).isTrue();
        assertThat(dark("off", false, BootDark.OFF_RESET_WINDOW_MS + 1, "0xF1", NOBODY, RESET, "", NOW)).isFalse();
        assertThat(dark("off", false, -1, "0xF1", NOBODY, RESET, "", NOW)).isFalse();
        assertThat(dark("off", false, 0, "0xD1", NOBODY, RESET, "", NOW)).isFalse();
        assertThat(dark("off", false, 0, "0xF1", "ir0", RESET, "", NOW)).isFalse();
    }
}
