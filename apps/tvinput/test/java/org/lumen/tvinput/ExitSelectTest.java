// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** Host test of ExitSelect: the TV takes the active source back before the sleep (stock order). */
public final class ExitSelectTest {
    @Test
    void whenTheTvTakesTheSourceBack() {
        assertWithMessage("going to sleep (X50 live 14:10:02.666, session released): at once")
                .that(ExitSelect.delayMs(false, true, false)).isEqualTo(0);
        assertWithMessage("going to sleep, the exit choice on: still at once").that(ExitSelect.delayMs(false, true, true)).isEqualTo(0);
        assertWithMessage("going to sleep, CEC control off: never").that(ExitSelect.delayMs(false, false, false)).isEqualTo(-1);
        assertWithMessage("awake, exit choice off (default): never").that(ExitSelect.delayMs(true, true, false)).isEqualTo(-1);
        assertWithMessage("awake, exit choice on: 1 s later").that(ExitSelect.delayMs(true, true, true)).isEqualTo(ExitSelect.ON_EXIT_DELAY_MS);
        assertWithMessage("awake, CEC control off, exit choice on: never").that(ExitSelect.delayMs(true, false, true)).isEqualTo(-1);
    }
}
