// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast.core;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** What the page of screen mirroring shows, and when it may turn Wi-Fi on. */
public final class MirrorPageTest {
    @Test
    public void everythingCanBeSetAlsoWhileTheReceiverIsOffOrBroken() {
        for (ReceiverStatus st : ReceiverStatus.values()) {
            if (st == ReceiverStatus.UNSUPPORTED) continue;
            assertWithMessage(st.name()).that(MirrorPage.of(st).rows).containsExactly(MirrorPage.Row.ENABLED, MirrorPage.Row.ASK,
                    MirrorPage.Row.NAME, MirrorPage.Row.QUALITY).inOrder();
        }
    }

    @Test
    public void aUnitWithoutWifiDirectHasNothingToSet() {
        assertThat(MirrorPage.of(ReceiverStatus.UNSUPPORTED).rows).isEmpty();
    }

    @Test
    public void itTellsHowToConnectOnlyWhileAPhoneCanFindIt() {
        for (ReceiverStatus st : ReceiverStatus.values()) {
            assertWithMessage(st.name()).that(MirrorPage.of(st).how).isEqualTo(st == ReceiverStatus.READY);
        }
    }

    @Test
    public void wifiIsTurnedOnOnceForAReceiverThatIsOn() {
        assertThat(MirrorPage.turnWifiOn(ReceiverStatus.NO_WIFI, false, false)).isTrue();
        assertThat(MirrorPage.turnWifiOn(ReceiverStatus.STARTING, false, false)).isTrue();
        assertThat(MirrorPage.turnWifiOn(ReceiverStatus.NO_WIFI, false, true)).isFalse();
        assertThat(MirrorPage.turnWifiOn(ReceiverStatus.READY, true, false)).isFalse();
        assertThat(MirrorPage.turnWifiOn(ReceiverStatus.OFF, false, false)).isFalse();
        assertThat(MirrorPage.turnWifiOn(ReceiverStatus.UNSUPPORTED, false, false)).isFalse();
    }
}
