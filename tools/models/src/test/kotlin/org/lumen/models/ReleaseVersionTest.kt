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

    @Test fun `a trial stands between the release before and the one that it tries`() {
        for ((before, tries) in listOf("1.1.0-beta20" to "1.1.0-beta21", "1.0.10" to "1.0.11-beta1", "1.0.11-beta49" to "1.0.11", "1.0.11-beta3" to "1.0.11-rc1")) {
            val trial = checkNotNull(TrialVersion.read("$tries-trial2"))
            assertThat(trial).isEqualTo(TrialVersion(ReleaseVersion.read(tries)!!, 2))
            assertThat("$trial").isEqualTo("$tries-trial2")
            for (rule in VersionCode.entries) {
                val (last, now, next) = listOf(before, "$trial", tries).map { checkNotNull(rule.inside(it)) }
                if (rule != VersionCode.UNMARKED || before.substringBefore('-') != tries.substringBefore('-')) assertThat(now).isAtLeast(last)
                assertThat(now).isLessThan(next)
            }
        }
    }

    @Test fun `no release has the name of a trial, and no trial that of a release`() {
        for (name in listOf("1.0.12-beta3-trial1", "1.0.12-trial1")) assertThat(ReleaseVersion.read(name)).isNull()
        for (name in listOf("1.0.12-beta3", "1.0.12", "1.0.12-beta3-trial0", "1.0.12-beta3-trial100", "1.0.12-beta3-trial", "1.0.12-beta3-trial1-trial2", "0.0.0-trial", "x50-1.0.12-trial1")) assertThat(TrialVersion.read(name)).isNull()
        // A version without a number of its own has no trial either.
        assertThat(VersionCode.ORDERED.inside("1.0.12-beta50-trial1")).isNull()
    }
}
