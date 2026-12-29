// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test
import org.lumen.imageplan.jsonObject
import org.lumen.release.Checkout
import org.lumen.release.Guides
import org.lumen.release.publish.HubRelease
import org.lumen.release.refusal

class ModelsTableTest {
    /** The Play 6 of this test is one that is still being prepared, whatever has been decided about the real one. */
    private val table = ModelsTable(Checkout.with("devices/g0058/model.toml") { it.replace(Regex("(?m)^status = '.*'$"), "status = 'not_yet'") }, Guides.of(Checkout.root))
    private fun list(vararg models: Pair<String, Boolean>) = jsonObject("models" to models.map { (code, install) -> jsonObject("model" to code, "stock" to listOf(jsonObject("version" to "v1", "install" to install))) })
    private fun out(vararg tags: String) = tags.map { HubRelease(0, it.removeSuffix("!"), false, !it.endsWith("!"), emptyList()) }
    private val list = list("G0082" to true, "G0058" to false, "H0063" to false, "G0130" to true, "G0148" to true, "G9999" to false)
    private val lines = table.lines(list, out("z9x-1.0.10!", "z9x-1.1.0-beta4", "play6-1.0.10!", "titanmax-1.0.10-beta7", "v1.0.7!", "z9x-hb-1.0.10-beta40"))

    @Test fun `a line has a name with its codes, what can be done, and the guide of its kind`() {
        assertThat(lines).containsExactly(ModelsTable.Line("XGIMI Z9X", listOf("G0082"), ModelsTable.Use.INSTALL, true, "hidl"), ModelsTable.Line("XGIMI Z9X HB", listOf("G0130", "G0148"), ModelsTable.Use.INSTALL, false, "aidl"),
            ModelsTable.Line("XGIMI Play 6", listOf("G0058"), ModelsTable.Use.PREPARED, true, "play6"), ModelsTable.Line("XGIMI TITAN Noir Max", listOf("H0063"), ModelsTable.Use.LIVE, false, "mt9681-aidl")).inOrder()
        assertThat(table.lines(list("G0130" to true, "G0118" to true, "G0153" to false), emptyList()).map { "${it.name} ${it.codes} ${it.guide}" })
            .containsExactly("XGIMI Z9X Flagship [G0118] aidl", "XGIMI Z9X HB [G0130] aidl", "Dangbei S9 Ultra Max [G0153] null").inOrder()
        val open = ModelsTable(Checkout.with("devices/g0058/model.toml") { it.replace(Regex("(?m)^status = '.*'$"), "status = 'supported'") }, Guides.of(Checkout.root))
        assertThat(listOf(false, true).map { open.lines(list("G0058" to it), emptyList()).single().use }).containsExactly(ModelsTable.Use.LIVE, ModelsTable.Use.INSTALL).inOrder()
    }

    @Test fun `every file of the checkout takes its table, and the README of the installer a shorter one`() {
        for (name in ModelsTable.files) {
            val made = table.renew(name, Checkout.text(name), lines)
            assertWithMessage(name).that(table.renew(name, made, lines)).isEqualTo(made)
            val language = if (name.endsWith("ru.md")) "ru" else "en"
            assertWithMessage(name).that(made.lines().single { "| H0063 |" in it }).endsWith("(${if (name.startsWith("README")) "docs/install/" else ""}mt9681-aidl/$language.md) |")
            assertWithMessage(name).that(made.substringAfter("<!-- models:install:begin -->").substringBefore("<!-- models:end -->")).doesNotContainMatch("[;\u2013\u2014]| - ")
        }
        val block = "a\n<!-- models:installer:begin -->\nold\n<!-- models:end -->\nb\n"
        assertThat(table.renew("x/README.md", block, lines)).isEqualTo("a\n<!-- models:installer:begin -->\n| Projector | Model code | What Lumen OS Live offers |\n|---|---|---|\n" +
            "| XGIMI Z9X | G0082 | Lumen OS Live, Install Lumen OS permanently |\n| XGIMI Z9X HB | G0130, G0148 | Lumen OS Live, Install Lumen OS permanently |\n" +
            "| XGIMI Play 6 | G0058 | Installation through Lumen OS Live is being prepared |\n| XGIMI TITAN Noir Max | H0063 | Lumen OS Live only |\n<!-- models:end -->\nb\n")
        for (broken in listOf("nothing", block + block)) assertThat(refusal { table.renew("README.md", broken, lines) }).isEqualTo("README.md has no table of the models, or more than one")
    }
}
