// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.remote.PairingWindow.BALANCED;
import static org.lumen.remote.PairingWindow.IDLE;
import static org.lumen.remote.PairingWindow.LOW_LATENCY;
import static org.lumen.remote.PairingWindow.LOW_POWER;
import static org.lumen.remote.PairingWindow.MANUAL;
import static org.lumen.remote.PairingWindow.NEW;
import static org.lumen.remote.PairingWindow.RECOVER;

import org.junit.jupiter.api.Test;

/** When the radio looks for a remote. The times are the ones of a projector that started at 0. */
final class PairingWindowTest {
    private static final long MINUTE = 60_000;

    private final PairingWindow w = new PairingWindow();

    /** After the setup, without the reminder. */
    private PairingWindow.Now at(long now, boolean bonded) { return w.automatic(now, false, true, bonded); }

    @Test void theUserLooksForTwoMinutes() {
        assertThat(w.manual(5_000)).isFalse();
        assertThat(w.manualOver(5_000)).isFalse();
        w.openManual(5_000);
        assertThat(w.manual(124_999)).isTrue();
        assertThat(w.manualNow(5_000).mode).isEqualTo(MANUAL);
        assertThat(w.manualNow(5_000).next).isEqualTo(30_000);
        assertThat(w.manualNow(120_000).next).isEqualTo(5_000);
        assertThat(w.manual(125_000)).isFalse();
        assertThat(w.manualOver(125_000)).isTrue();
        w.closeManual();
        assertThat(w.manualOver(125_000)).isFalse();
    }

    @Test void aNewRemoteIsLookedForForAnHour() {
        w.newBudget(1_000);
        assertThat(at(1_000, false).mode).isEqualTo(NEW);
        assertThat(at(1_000, false).next).isEqualTo(30_000);
        assertThat(at(1_000 + 60 * MINUTE - 7_000, false).next).isEqualTo(7_000);
        PairingWindow.Now over = at(1_000 + 60 * MINUTE, false);
        assertThat(over.mode).isEqualTo(IDLE);
        assertThat(over.next).isEqualTo(0);
        assertThat(over.idle).contains("60 min");
        w.newBudget(2 * 60 * MINUTE);
        assertThat(at(2 * 60 * MINUTE, false).mode).isEqualTo(NEW);
    }

    /** The first setup asks for a remote: it is looked for as long as that takes, also while an old one is bonded. */
    @Test void theSetupLooksWithoutAnEnd() {
        assertThat(w.automatic(5 * 60 * MINUTE, false, false, false).mode).isEqualTo(NEW);
        assertThat(w.automatic(5 * 60 * MINUTE, false, false, true).mode).isEqualTo(RECOVER);
    }

    @Test void aBondedRemoteGetsTenSecondsToComeBackByItself() {
        w.openBoot(1_000);
        PairingWindow.Now grace = at(3_000, true);
        assertThat(grace.mode).isEqualTo(IDLE);
        assertThat(grace.next).isEqualTo(8_000);
        assertThat(grace.idle).contains("opens in 8 s");
        assertThat(at(11_000, true).mode).isEqualTo(RECOVER);
        assertThat(at(11_000, true).next).isEqualTo(10_000);
        assertThat(at(130_000, true).next).isEqualTo(1_000);
        assertThat(at(131_000, true).idle).contains("asleep");
        assertThat(at(131_000, true).next).isEqualTo(0);
    }

    /** It connected and sleeps again: that is no lost bond. */
    @Test void aRemoteThatCameBackMaySleep() {
        w.openBoot(1_000);
        w.closeBoot();
        assertThat(at(20_000, true).mode).isEqualTo(IDLE);
    }

    /** The window on the screen says "hold Back and Home": also a new remote, also outside of every window. */
    @Test void theReminderOpensAWindow() {
        assertThat(w.automatic(9 * 60 * MINUTE, true, true, true).mode).isEqualTo(NEW);
        assertThat(w.automatic(9 * 60 * MINUTE, true, true, false).mode).isEqualTo(NEW);
    }

    @Test void theRadioIsSharedWithTheRest() {
        w.newBudget(1_000);
        assertThat(w.calmScan(NEW, 120_999, false)).isEqualTo(LOW_LATENCY);
        assertThat(w.fastLeft(120_999)).isEqualTo(1);
        assertThat(w.calmScan(NEW, 121_000, false)).isEqualTo(BALANCED);
        assertThat(w.fastLeft(200_000)).isEqualTo(0);
        assertThat(w.calmScan(RECOVER, 200_000, false)).isEqualTo(LOW_LATENCY);
        assertThat(w.calmScan(NEW, 1_000, true)).isEqualTo(LOW_POWER);
        assertThat(w.calmScan(RECOVER, 1_000, true)).isEqualTo(LOW_POWER);
    }

    @Test void theStateHasItsName() {
        assertThat(PairingWindow.name(IDLE)).isEqualTo("idle");
        assertThat(PairingWindow.name(NEW)).isEqualTo("new");
        assertThat(PairingWindow.name(RECOVER)).isEqualTo("recover");
        assertThat(PairingWindow.name(MANUAL)).isEqualTo("manual");
        assertThat(PairingWindow.name(9)).isEqualTo("idle");
    }
}
