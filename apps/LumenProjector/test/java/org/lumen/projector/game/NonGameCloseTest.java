// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/**
 * NonGameClose against the stock xhplayer close (dealGameModeChange, TV_ALLM_STATUS "status:0", TV_ALLM_SW_STATUS_CHANGE):
 * only type Auto with the state on; with the ALLM switch the input's ALLM decides, without it the game device check.
 */
public final class NonGameCloseTest {
    private static final int[] AUTO_ON = {0, 1, 0}, AUTO_OFF = {1, 1, 0}, MANUAL_ON = {0, 0, 0}, MANUAL_OFF = {1, 0, 0};

    /** A vendor that records its calls. */
    private static final class Fake implements NonGameClose.Vendor {
        final int option;
        final int[] prop;
        final boolean sw, allm;
        String calls = "";

        Fake(int option, int[] prop, boolean sw, boolean allm) {
            this.option = option;
            this.prop = prop;
            this.sw = sw;
            this.allm = allm;
        }

        @Override public int option() { calls += "option "; return option; }
        @Override public int[] prop() { calls += "prop "; return prop; }
        @Override public boolean allmSwitch() { calls += "switch "; return sw; }
        @Override public boolean allm(int port) { calls += "allm(" + port + ") "; return allm; }
        @Override public boolean close() { calls += "close "; return true; }

        boolean closed(int port, Boolean gameDevice) throws Exception {
            String line = NonGameClose.check(this, port, gameDevice);
            boolean sent = calls.endsWith("close ");
            assertWithMessage(line).that(line.startsWith("game mode closed as stock -> true: ")).isEqualTo(sent);
            return sent;
        }
    }

    @Test
    void withTheSwitchOnTheInputsAllmDecides() throws Exception {
        Fake f = new Fake(0, AUTO_ON, true, false);
        assertThat(f.closed(2, false)).isTrue();
        assertWithMessage("the reads in the stock order, then the close").that(f.calls).isEqualTo("option prop switch allm(2) close ");
        assertThat(new Fake(0, AUTO_ON, true, true).closed(1, false)).isFalse();
        assertWithMessage("a console that sends no ALLM: stock tests ALLM only").that(new Fake(0, AUTO_ON, true, false).closed(1, true)).isTrue();
        assertWithMessage("the CEC list is not needed here").that(new Fake(0, AUTO_ON, true, false).closed(1, null)).isTrue();
    }

    @Test
    void withTheSwitchOffTheDeviceDecides() throws Exception {
        assertThat(new Fake(0, AUTO_ON, false, false).closed(1, false)).isTrue();
        Fake console = new Fake(0, AUTO_ON, false, true);
        assertThat(console.closed(1, true)).isFalse();
        assertWithMessage("stock reads the input's ALLM only with the switch on").that(console.calls).isEqualTo("option prop switch ");
        assertWithMessage("an unreadable CEC list closes nothing").that(new Fake(0, AUTO_ON, false, false).closed(1, null)).isFalse();
    }

    @Test
    void onlyARunningGameModeOfTypeAuto() throws Exception {
        for (int[] prop : new int[][] {AUTO_OFF, MANUAL_ON, MANUAL_OFF}) {
            assertThat(new Fake(0, prop, true, false).closed(1, false)).isFalse();
            assertThat(new Fake(0, prop, false, false).closed(1, false)).isFalse();
        }
    }

    @Test
    void anAnswerThatDoesNotFitClosesNothing() throws Exception {
        for (int[] prop : new int[][] {null, {0, 1}, {0, 1, 2}, {0, 2, 0}, {2, 1, 0}}) {
            assertThat(new Fake(0, prop, true, false).closed(1, false)).isFalse();
        }
        assertWithMessage("top speed on both reads").that(new Fake(3, new int[] {0, 1, 3}, true, false).closed(1, false)).isTrue();
        Fake f = new Fake(-1, AUTO_ON, true, false);
        assertThat(f.closed(1, false)).isFalse();
        assertWithMessage("no option: nothing more is read").that(f.calls).isEqualTo("option ");
    }

    @Test
    void theCheckWaitsForTheConsolesNameAndAllm() {
        assertWithMessage("after the last CEC re-poll (+6 s) and the ALLM hold").that(NonGameClose.AFTER_MS).isEqualTo(7_000);
    }
}
