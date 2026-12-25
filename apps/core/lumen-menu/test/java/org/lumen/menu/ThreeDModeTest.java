// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.menu.ThreeDMode.FRAME_PACKING;
import static org.lumen.menu.ThreeDMode.OFF;
import static org.lumen.menu.ThreeDMode.SBS;
import static org.lumen.menu.ThreeDMode.SBS_2D;
import static org.lumen.menu.ThreeDMode.TB;
import static org.lumen.menu.ThreeDMode.TB_2D;

import org.junit.jupiter.api.Test;

/** What the two answers of the vendor about 3D are called, as the stock settings read them (get3dModeToResult). */
class ThreeDModeTest {
    @Test void theFormatNamesTheModeAndTheFlagCountsOnlyForTheTwoHalves() {
        assertThat(new ThreeDMode[] {ThreeDMode.read(1, false), ThreeDMode.read(2, false), ThreeDMode.read(3, false), ThreeDMode.read(4, false)})
                .asList().containsExactly(OFF, SBS, TB, FRAME_PACKING).inOrder();
        assertThat(new ThreeDMode[] {ThreeDMode.read(1, true), ThreeDMode.read(2, true), ThreeDMode.read(3, true), ThreeDMode.read(4, true)})
                .asList().containsExactly(OFF, SBS_2D, TB_2D, FRAME_PACKING).inOrder();
        assertThat(ThreeDMode.read(0, true)).isEqualTo(OFF);
        assertThat(ThreeDMode.read(5, false)).isEqualTo(OFF);
    }

    @Test void anUnreadAnswerIsNoMode() {
        assertThat(ThreeDMode.read(null, false)).isNull();
        assertThat(ThreeDMode.read(2, null)).isNull();
    }

    @Test void everyModeReadsBackAsItWasSent() {
        for (ThreeDMode m : ThreeDMode.values()) assertThat(ThreeDMode.read(m.format, m.to2d)).isEqualTo(m);
    }
}
