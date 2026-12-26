// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test

/** The names stand in addresses, in the lists of the installer and on the site, so what is out keeps its name for ever. */
class NamesTest {
    private val models = Checkout.models
    private val tags = ReleaseTags(models.all)
    private fun of(tag: String) = tags.of(tag)?.let { "${it.model.id} ${it.version}" }

    @Test fun `a page shows a model by its names with their codes`() {
        assertThat(models["g0130"].label()).isEqualTo("XGIMI Z9X HB (G0130, G0148), XGIMI Z9X Flagship (G0118)")
        assertThat(models["g0130"].label(listOf("G0148", "G0111"))).isEqualTo("XGIMI Z9X HB (G0148)")
        assertThat(models["g0171"].label()).isEqualTo("XGIMI RS30 Pro Flagship (G0171)")
    }

    @Test fun `a tag that is out belongs to its model, also under the name of before`() {
        assertThat(listOf("rs30ultra-1.0.10-beta4", "g0115-1.0.10-beta5", "rs30ultramax-1.0.10-beta6", "rs30ultra-g0114-1.0.10-beta6", "rs30-1.0.10-beta19", "z9x-1.0.10", "z9x-1.1.0-rc2").map(::of))
            .containsExactly("g0170 1.0.10-beta4", "g0115 1.0.10-beta5", "g0115 1.0.10-beta6", "g0114 1.0.10-beta6", "g0155 1.0.10-beta19", "g0082 1.0.10", "g0082 1.1.0-rc2").inOrder()
        assertThat(listOf("z9x-hb", "v1.0.7", "x50", "z9x-1.0.10-test", "nobody-1.0.10", "g0114", "").mapNotNull(::of)).isEmpty()
        for (model in models.all) for (slug in model.slugs) assertThat(of("$slug-1.0.10-beta3")).isEqualTo("${model.id} 1.0.10-beta3")
    }

    @Test fun `the releases of a model come the newest first`() {
        val out = listOf("rs30ultra-1.0.10-beta14", "g0114-1.0.10-beta4", "rs30ultra-g0114-1.0.10-beta16", "g0114-1.0.10-beta5", "g0114", "rs30ultra-g0114-1.0.10", "rs30ultra-g0114-1.0.10-rc1", "rs30ultra-g0114-1.0.11-beta1")
        assertThat(tags.line(models["g0114"], out).map { "${it.version}" }).containsExactly("1.0.11-beta1", "1.0.10", "1.0.10-rc1", "1.0.10-beta16", "1.0.10-beta5", "1.0.10-beta4").inOrder()
    }

    @Test fun `every model has a name with its maker and a tag that is no bare code and nobody else's`() {
        // A model without an image can stand there before anybody knows under which name it is sold (modelGaps).
        for (model in models.built) {
            assertWithMessage(model.id).that(model.name).matches("(XGIMI|JMGO|Dangbei) [A-Za-z0-9 ]+")
            assertWithMessage(model.id).that(model.name.lowercase().split(' ')).containsNoneIn(model.codes.map { it.lowercase() })
            for (slug in model.slugs) assertWithMessage(model.id).that(slug).matches("[a-z0-9]+(-[a-z0-9]+)*")
            assertWithMessage(model.id).that(model.codes.map { it.lowercase() }).doesNotContain(model.slugs.firstOrNull())
        }
        val twice = Checkout.with("devices/g0111/model.toml") { it.replace("slug = 'x50'", "slug = 'x50max'") }
        assertThat(refusal { ReleaseTags(twice.all) }).contains("begins with x50max, as the tags of")
        val odd = Checkout.with("vendors/xgimi/xgimi.toml") { it.replace("tag = '{slug}-{version}'", "tag = 'v{version}'") }
        assertThat(refusal { ReleaseTags(odd.all) }).contains("is a name and then -{version}, not v{version}")
    }

    @Test fun `the versions of a stock are ordered by their numbers`() {
        assertThat(listOf("v6.15.100", "v6.15.9", "6.15.99", "v6.15", "V7.1").sortedWith(stockOrder)).containsExactly("v6.15", "v6.15.9", "6.15.99", "v6.15.100", "V7.1").inOrder()
    }
}
