// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.cec;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Who may turn the projector on over HDMI-CEC, and whether a wake was one of these. */
final class WakeRulesTest {
    private static final int PLAYBACK = 4;

    private static String refusal(Boolean master, Boolean wake) { return WakeRules.refusal(PLAYBACK, 11, master, wake, false); }

    @Test void theTwoSwitchesDecideAsOnStock() {
        assertThat(refusal(true, true)).isNull();
        assertThat(refusal(false, true)).isEqualTo("HDMI-CEC off");
        assertThat(refusal(true, false)).isEqualTo("turn on with an HDMI device is off");
    }

    @Test void aSwitchThatCannotBeReadTurnsNothingOn() {
        assertThat(refusal(null, true)).isEqualTo("HDMI-CEC not available");
        assertThat(refusal(true, null)).isEqualTo("turn on with an HDMI device is off");
    }

    @Test void onlyADeviceThatPlaysSomethingTurnsItOn() {
        for (int type : new int[] {1, 3, 4}) assertThat(WakeRules.refusal(type, 4, true, true, false)).isNull();
        for (int type : new int[] {-1, 0, 2, 5, 6}) assertThat(WakeRules.refusal(type, 4, true, true, false)).isEqualTo("not a source device");
        for (int la : new int[] {-1, 0, 15}) assertThat(WakeRules.refusal(PLAYBACK, la, true, true, false)).isEqualTo("not a source device");
        assertThat(WakeRules.refusal(PLAYBACK, 1, true, true, false)).isNull();
        assertThat(WakeRules.refusal(PLAYBACK, 14, true, true, false)).isNull();
    }

    @Test void nobodyLightsAProjectorThatIsPoweringOff() {
        assertThat(WakeRules.refusal(PLAYBACK, 4, true, true, true)).isEqualTo("power-off in progress");
    }

    /** cec0 has id 4 in the device tree; the four dvi nodes, the remote of the HB (0x2C) and the keys have others. */
    @Test void theVendorNamesHdmiCecAsWhatEndedTheSleep() {
        assertThat(WakeRules.wokeByHdmi(true, 4)).isTrue();
        for (int other : new int[] {0, 1, 0x2, 0x3, 0x12, 0x13, 0x2C}) assertWithMessage("source " + other).that(WakeRules.wokeByHdmi(true, other)).isFalse();
        assertWithMessage("the vendor cannot tell").that(WakeRules.wokeByHdmi(true, null)).isFalse();
        assertWithMessage("no STR, so the id is of an earlier sleep").that(WakeRules.wokeByHdmi(false, 4)).isFalse();
    }

    /**
     * A night of a tester's HB (Lumen 1.0.10-beta27): every wake that the speaker asked for came while the app had switched the wake off
     * for the sleep, and the projector answered with Feature Abort. By the switches of that user each of them is a wake.
     */
    @Test void theRefusedWakesOfAReportAreWakesNow() throws IOException {
        List<String> lines = Files.readAllLines(Path.of(System.getProperty("fixtures"), "report_wake.txt"));
        boolean on = true;
        int refused = 0;
        for (int i = 0; i + 1 < lines.size(); i++) {
            String l = lines.get(i);
            if (l.contains("'tv_wake_on_one_touch_play' to '")) on = l.contains("to '1'");
            if (!l.contains("[R]:<Text View On>") || !lines.get(i + 1).contains("[S]:<Feature Abort> 0B:00:0D:04")) continue;
            refused++;
            assertWithMessage(l).that(on).isFalse();
        }
        assertThat(refused).isAtLeast(13);
        assertThat(WakeRules.refusal(PLAYBACK, 0xB, true, true, false)).isNull();
    }
}
