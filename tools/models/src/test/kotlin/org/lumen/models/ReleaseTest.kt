// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** What the owner decides about a model stands in its own file, and every pair of a code and a stock has its line. */
class ReleaseTest {
    @Test fun `the decisions about a model`() {
        val release = models()["one001"].release
        assertThat(release.decision to release.profile).isEqualTo(Decision.OPEN to "first")
        assertThat(release.install.take(4)).containsExactly(InstallLine("ONE001", "v1.0.1", Verdict.LIVE, null), InstallLine("ONE001", "v1.0.2", Verdict.DRY, null),
            InstallLine("ONE002", "v1.0.1", Verdict.REFUSE, "it was never sold with this stock"), InstallLine("ONE002", "v1.0.2", Verdict.LIVE, null)).inOrder()
        assertThat(release.starts.take(3)).containsExactly(ReleaseLine("ONE002", "v1.0.2", "owner 01.02.2026, a neutral note"), ReleaseLine("ONE001", "v1.0.1", "catalog 1, 1.0.0-beta1"), ReleaseLine("ONE001", "v1.0.2", "catalog 1, 1.0.0-beta1")).inOrder()
        assertThat(release.candidates).containsExactly("1.0.1-beta1 10-NEUTRAL")
        assertThat(listOf("two001", "live001").map { models()[it].release.profile }).containsExactly(null, null)
    }

    private fun wrong(file: String, what: String, from: String, to: String, changed: String = file) =
        assertThat(refusal { models(edit(changed, from to to))[if (file == LINE) "two001" else file.split('/')[1]].release }).isEqualTo("$file: [release] $what")

    @Test fun `a stock that nobody has decided about`() {
        // A new stock has to be decided about, whatever the family says about the ones before.
        wrong(ONE, "install: no line for ONE001 v1.0.3", "'v1.0.1 v1.0.2'", "'v1.0.1 v1.0.2 v1.0.3'", LINE)
        wrong(ONE, "install: no line for ONE004 v1.0.1", "ONE003'", "ONE003 ONE004'")
        wrong(LINE, "in a family. Every model has its own decisions", "[image]", "[release]\ndecision = 'OPEN'\n[image]")
        wrong(TWO, "has no decision", "decision = 'OUTSIDE_WAVE'\n", "")
    }

    @Test fun `a line that says nothing sound`() {
        wrong(ONE, "install: ONE001 v1.0.1 is there twice", "'ONE001 v1.0.2 dry'", "'ONE001 v1.0.1 dry'")
        for (word in listOf("open", "explicit_refusal")) wrong(ONE, "install: ONE001 v1.0.2 is live or dry or refuse, not $word", "'ONE001 v1.0.2 dry'", "'ONE001 v1.0.2 $word'")
        wrong(ONE, "install: ONE001 v9.0.2 is no pair of this model", "'ONE001 v1.0.2 dry'", "'ONE001 v9.0.2 dry'")
        wrong(ONE, "starts: TWO001 v1.0.1 is no pair of this model", "'ONE001 v1.0.1 catalog", "'TWO001 v1.0.1 catalog")
        // Whoever may install has to start Lumen OS Live first. The other way round nothing follows.
        wrong(ONE, "install: ONE001 v1.0.2 is open, and starts has no line for it", ", 'ONE001 v1.0.2 catalog 1, 1.0.0-beta1'", "")
        wrong(ONE, "install: \"ONE001 v1.0.2\" is no code, stock and word", "'ONE001 v1.0.2 dry'", "'ONE001 v1.0.2'")
        wrong(TWO, "has the unknown decision MAYBE", "OUTSIDE_WAVE", "MAYBE")
        // The word alone does not hold a model that has a way onto the projector.
        wrong(TWO, "the model is on hold, so its install_flow is live and its ota_engine none", "OUTSIDE_WAVE", "HOLD")
        assertThat(models(edit(LIVE, "LIVE_ONLY" to "HOLD"))["live001"].release.decision).isEqualTo(Decision.HOLD)
        wrong(TWO, "has an unknown key beta", "decision = 'OUTSIDE_WAVE'", "decision = 'OUTSIDE_WAVE'\nbeta = 'yes'")
    }

    @Test fun `what the installer of a trial knows`() {
        wrong(ONE, "install: ONE001 v1.0.1 is open, and [installer] has no profile", "profile = '{slug}'\n", "", LINE)
        // It tells the reason to whoever has such a projector. Without an installer nobody reads it.
        wrong(ONE, "install: ONE002 v1.0.1 is refused, and nothing says why", "refuse it was never sold with this stock", "refuse")
        wrong(LIVE, "install: this model is only started live, so there is nothing to install", "decision = 'LIVE_ONLY'", "decision = 'LIVE_ONLY'\ninstall = ['LIVE001 1.1.1.1 live']")
        wrong(LIVE, "the model is only started live, and [installer] has the profile x", "[release]", "[installer]\nprofile = 'x'\n[release]")
    }
}
