// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The Bluetooth device of an output choice. */
final class A2dpPickTest {
    private static List<String> l(String... a) { return Arrays.asList(a); }

    @Test
    void theBluetoothDeviceOfAChoice() {
        String ugreen = "AA:BB:CC:DD:5F:30", lg = "04:4E:AF:00:01:01";
        // a tester 2026-11-14: the stored LG SK8 was unpaired, the UGREEN is connected
        assertWithMessage("stale stored address: the connected device")
                .that(A2dpPick.device(lg, l(ugreen))).isEqualTo(ugreen);
        assertWithMessage("stored device connected: it").that(A2dpPick.device(lg, l(ugreen, lg))).isEqualTo(lg);
        assertWithMessage("stored address in other case")
                .that(A2dpPick.device(lg.toLowerCase(), l(ugreen, lg))).isEqualTo(lg);
        assertWithMessage("nothing stored: the first connected")
                .that(A2dpPick.device("", l(ugreen, lg))).isEqualTo(ugreen);
        assertWithMessage("nothing connected: none").that(A2dpPick.device(lg, l())).isEqualTo(null);
        assertWithMessage("no list: none").that(A2dpPick.device(lg, null)).isEqualTo(null);
        // 18:42:30: the wired output made the stack drop the active A2DP device, the soundbar stayed connected
        assertWithMessage("connected, not active: made active").that(A2dpPick.activate(lg, l())).isTrue();
        assertWithMessage("another one active: made active").that(A2dpPick.activate(lg, l(ugreen))).isTrue();
        assertWithMessage("already active: nothing").that(!A2dpPick.activate(lg, l(lg))).isTrue();
        assertWithMessage("active in other case: nothing").that(!A2dpPick.activate(lg, l(lg.toLowerCase()))).isTrue();
        assertWithMessage("no device: nothing").that(!A2dpPick.activate(null, l())).isTrue();
    }
}
