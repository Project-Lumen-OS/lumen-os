// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup.net;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.setup.net.WifiAttempt.Phase.CAPTIVE;
import static org.lumen.setup.net.WifiAttempt.Phase.CHECKING;
import static org.lumen.setup.net.WifiAttempt.Phase.CONNECTED;
import static org.lumen.setup.net.WifiAttempt.Phase.CONNECTING;
import static org.lumen.setup.net.WifiAttempt.Phase.NO_INTERNET;
import static org.lumen.setup.net.WifiAttempt.Phase.TIMEOUT;
import static org.lumen.setup.net.WifiAttempt.Phase.WRONG_PASSWORD;

import org.junit.Test;

/** What a try to join a network has come to, by what Android says and by the clock. */
public final class WifiAttemptTest {
    private static final long T = 1_000_000;

    private static WifiAttempt of(int sec) { return new WifiAttempt("Home", sec, "12345678", false, -1, T); }

    private final WifiAttempt a = of(WifiUtil.SEC_PSK);

    @Test
    public void theWayToTheInternet() {
        assertThat(a.phase()).isEqualTo(CONNECTING);
        assertThat(a.look(T + 500, false, false, false)).isEqualTo(CONNECTING);
        assertThat(a.look(T + 4_000, true, false, false)).isEqualTo(CHECKING);
        assertThat(a.look(T + 5_000, true, true, false)).isEqualTo(CONNECTED);
    }

    /** a network that is joined has 20 seconds to show the internet, and is never timed out as one that cannot be joined */
    @Test
    public void aNetworkWithoutInternet() {
        a.look(T + 25_000, true, false, false);
        assertThat(a.look(T + 45_000, true, false, false)).isEqualTo(CHECKING);
        assertThat(a.look(T + 45_001, true, false, false)).isEqualTo(NO_INTERNET);
        assertThat(a.look(T + 90_000, true, false, false)).isEqualTo(NO_INTERNET);
        assertThat(a.look(T + 91_000, true, true, false)).isEqualTo(CONNECTED);
    }

    /** after the login of a hotel network the internet has its 20 seconds again */
    @Test
    public void aNetworkWithALogin() {
        a.look(T + 1_000, true, false, false);
        assertThat(a.look(T + 2_000, true, false, true)).isEqualTo(CAPTIVE);
        assertThat(a.look(T + 60_000, true, false, false)).isEqualTo(CHECKING);
        assertThat(a.look(T + 80_001, true, false, false)).isEqualTo(NO_INTERNET);
    }

    @Test
    public void aNetworkThatDoesNotAnswer() {
        assertThat(a.look(T + 30_000, false, false, false)).isEqualTo(CONNECTING);
        assertThat(a.look(T + 30_001, false, false, false)).isEqualTo(TIMEOUT);
    }

    /** the broadcast counts only for a network with a password, and never against a network that is joined */
    @Test
    public void aRefusedPassword() {
        a.refused = true;
        assertThat(a.look(T + 1_000, true, false, false)).isEqualTo(CHECKING);
        assertThat(a.look(T + 2_000, false, false, false)).isEqualTo(WRONG_PASSWORD);
        WifiAttempt open = of(WifiUtil.SEC_OPEN);
        open.refused = true;
        assertThat(open.look(T + 2_000, false, false, false)).isEqualTo(CONNECTING);
    }

    /** the count of an earlier try is no wrong password of this one; a network that Android switched off is one after three seconds */
    @Test
    public void theSavedNetworkTellsAWrongPassword() {
        a.before(2);
        assertThat(a.wrong(2, false, T + 9_000)).isFalse();
        assertThat(a.wrong(3, false, T + 1)).isTrue();
        assertThat(a.wrong(2, true, T + 3_000)).isFalse();
        assertThat(a.wrong(2, true, T + 3_001)).isTrue();
    }

    @Test
    public void theSavedNetworkIsAskedOnceASecond() {
        assertThat(a.asksSaved(T)).isTrue();
        assertThat(a.asksSaved(T + 999)).isFalse();
        assertThat(a.asksSaved(T + 1_000)).isTrue();
        assertThat(of(WifiUtil.SEC_OPEN).asksSaved(T)).isFalse();
    }
}
