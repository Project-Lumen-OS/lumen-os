// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** The numbers behind the versions are asked by PlanTest of image-plan, on the examples that every program is held to. */
class ReleaseVersionTest {
    @Test fun `a beta comes before a candidate and both before the release`() {
        val rising = listOf("1.0.9", "1.0.10-beta1", "1.0.10-beta2", "1.0.10-beta12", "1.0.10-rc1", "1.0.10", "1.0.11-beta3", "1.1.0-beta1", "2.0.0")
        assertThat(rising.reversed().map { checkNotNull(ReleaseVersion.read(it)) }.sorted().map { "$it" }).isEqualTo(rising)
        assertThat(ReleaseVersion.read("1.0.10-beta12")?.base).isEqualTo("1.0.10")
    }
}
