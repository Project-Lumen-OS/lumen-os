// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** VRR at top speed only, by the unit's own stock file: one image serves stock versions that say yes and that say no. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class Mt9681GameMenuTest {
    private static String features(String line) { return "<features>\n    " + line + "\n</features>\n"; }

    @Test public void theUnitsOwnStockFileDecides() {
        assertThat(Mt9681GameMenu.vrrTopSpeed(features("<feature key=\"support_vrr_only_at_top_speed\" value=\"true\"/>"))).isTrue();
        assertThat(Mt9681GameMenu.vrrTopSpeed(features("<feature key=\"support_vrr_only_at_top_speed\" value=\"false\"/>"))).isFalse();
        assertThat(Mt9681GameMenu.vrrTopSpeed(features("<feature key=\"support_hfr\" value=\"true\"/>"))).isFalse();
        assertThat(Mt9681GameMenu.vrrTopSpeed(null)).isNull();
    }
}
