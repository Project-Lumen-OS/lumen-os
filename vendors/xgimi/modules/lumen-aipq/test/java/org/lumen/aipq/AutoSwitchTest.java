// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Set;

import org.junit.jupiter.api.Test;

/** When the row of the automatic change of the picture mode is there. */
final class AutoSwitchTest {
    private static final Set<Integer> IMAX_VIVID_FILMMAKER = Set.of(2, 26, 27);

    @Test
    void theRowIsThereInItsThreeModesAndWhileItIsOn() {
        for (int mode = -1; mode <= 60; mode++) {
            for (int hdr = 0; hdr <= 6; hdr++) {
                String what = "mode " + mode + ", content " + hdr;
                assertWithMessage(what).that(AutoSwitch.shown(mode, false, hdr)).isEqualTo(hdr != 2 && IMAX_VIVID_FILMMAKER.contains(mode));
                assertWithMessage(what + ", on").that(AutoSwitch.shown(mode, true, hdr)).isEqualTo(hdr != 2);
            }
        }
    }
}
