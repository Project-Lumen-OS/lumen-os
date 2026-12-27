// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** The picture of the focus key: the remote in use decides, and the model only as long as that remote has not said what it is. */
final class FocusGuideOfTheRemoteTest {
    private static final String FRONT = "focus_guide_front", SIDE = "focus_guide_side";

    @Test void theModelCountsUntilTheRemoteIsKnown() {
        assertThat(FocusGuide.hint(FRONT, null)).isEqualTo(FRONT);
        assertThat(FocusGuide.hint(FocusGuide.OF_THE_REMOTE, null)).isNull();
    }

    @Test void theRemoteInUseDecides() {
        for (String model : new String[] {FRONT, FocusGuide.OF_THE_REMOTE}) {
            assertThat(FocusGuide.hint(model, "B990C_CY03_CY_V1.0.0")).isEqualTo(SIDE);
            assertThat(FocusGuide.hint(model, "B940D_TLW_JH_V0.0.2")).isEqualTo(FRONT);
            assertThat(FocusGuide.hint(model, "B995C_CY01")).isNull();
            assertThat(FocusGuide.hint(model, "an old one")).isNull();
        }
    }
}
