// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** How often the light came back within an hour, and the black screen to the front within a minute. */
final class RecentCountTest {
    @Test void onlyWhatHappenedInTheWindowCounts() {
        RecentCount c = new RecentCount(60_000);
        assertThat(c.count(5)).isEqualTo(0);
        assertThat(c.add(1_000)).isEqualTo(1);
        assertThat(c.add(31_000)).isEqualTo(2);
        assertThat(c.count(61_000)).isEqualTo(2);
        assertThat(c.count(61_001)).isEqualTo(1);
        assertThat(c.add(91_001)).isEqualTo(1);
        c.clear();
        assertThat(c.count(91_001)).isEqualTo(0);
    }
}
