// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.projector.cec.EarcStep.CONNECT;
import static org.lumen.projector.cec.EarcStep.DISCONNECT;
import static org.lumen.projector.cec.EarcStep.NONE;

import org.junit.jupiter.api.Test;

/** When Lumen connects the output of an eARC soundbar for Android, and when it takes it away again. */
public final class EarcRulesTest {
    /** The states of the link as the vendor reads them; 2 is on its way, -1 was not read. */
    private static final int OFF = 0, ARC = 1, PENDING = 2, EARC = 3;

    @Test void aLinkWithoutAnOutputGetsOne() {
        assertThat(EarcRules.step(EARC, false, false)).isEqualTo(CONNECT);
        assertThat(EarcRules.step(EARC, false, true)).isEqualTo(NONE);                      // HDMI-CEC has made one
        assertThat(EarcRules.step(EARC, true, true)).isEqualTo(NONE);
        assertThat(EarcRules.step(EARC, true, false)).isEqualTo(CONNECT);                   // HDMI-CEC has taken it away
        assertThat(EarcRules.step(PENDING, false, false)).isEqualTo(NONE);
        assertThat(EarcRules.step(-1, false, false)).isEqualTo(NONE);
    }

    @Test void theEndOfTheLinkTakesOnlyOurOwnAway() {
        assertThat(EarcRules.step(ARC, true, true)).isEqualTo(DISCONNECT);
        assertThat(EarcRules.step(OFF, true, false)).isEqualTo(DISCONNECT);
        assertThat(EarcRules.step(ARC, false, true)).isEqualTo(NONE);
    }

    /** Going to sleep, Android takes the output away while the link still stands: a new one would switch the soundbar back to ARC. */
    @Test void nothingIsConnectedForAProjectorThatSleeps() {
        assertThat(EarcRules.step(EARC, true, false, false)).isEqualTo(NONE);
        assertThat(EarcRules.step(EARC, false, false, false)).isEqualTo(NONE);
        assertThat(EarcRules.step(EARC, false, true, false)).isEqualTo(NONE);
        assertThat(EarcRules.step(OFF, true, false, false)).isEqualTo(DISCONNECT);
        assertThat(EarcRules.step(EARC, false, false, true)).isEqualTo(CONNECT);
        assertThat(EarcRules.step(EARC, true, false, true)).isEqualTo(CONNECT);
        assertThat(EarcRules.step(ARC, true, true, true)).isEqualTo(DISCONNECT);
    }

    @Test void theVendorTellsALinkByItsEvent() {
        assertThat(EarcRules.eventStatus(11, "eARCstate:1")).isEqualTo(EARC);
        assertThat(EarcRules.eventStatus(11, "eARCstate:0")).isEqualTo(OFF);
        assertThat(EarcRules.eventStatus(5, "eARCstate:1")).isEqualTo(-1);
        for (String other : new String[] {"picturemode:3", "eARCstate", null}) assertThat(EarcRules.eventStatus(11, other)).isEqualTo(-1);
    }

    @Test void theSystemAudioOfHdmiCecKeepsTheOutput() {
        assertThat(EarcRules.afterLinkEnd(DISCONNECT, true)).isEqualTo(NONE);
        assertThat(EarcRules.afterLinkEnd(DISCONNECT, false)).isEqualTo(DISCONNECT);
        assertThat(EarcRules.afterLinkEnd(CONNECT, true)).isEqualTo(CONNECT);
    }

    /** The vendor forgets the digital format when the link changes. */
    @Test void theDigitalFormatGoesOutAgainWithTheLink() {
        assertThat(EarcRules.formatAgain(ARC, EARC)).isTrue();
        assertThat(EarcRules.formatAgain(EARC, ARC)).isTrue();
        assertThat(EarcRules.formatAgain(EARC, OFF)).isTrue();
        assertThat(EarcRules.formatAgain(EARC, EARC)).isFalse();
        assertThat(EarcRules.formatAgain(ARC, PENDING)).isFalse();
        assertThat(EarcRules.formatAgain(-1, EARC)).isFalse();                              // the first read of the process
    }
}
