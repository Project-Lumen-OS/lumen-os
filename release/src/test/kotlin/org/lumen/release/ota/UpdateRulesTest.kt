// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.models.ReleaseVersion
import org.lumen.release.ReleaseFacts
import org.lumen.release.hex
import org.lumen.release.sha256

class UpdateRulesTest {
    @TempDir lateinit var dir: Path

    @Test fun `every model with updates has its rules`() {
        val checkout = SmallCheckout(dir, "g0111")
        val models = checkout.models.built.filter { it.engine != org.lumen.models.OtaEngine.NONE }
        assertThat(models.size).isAtLeast(26)
        for (model in models) {
            val rules = UpdateRules(checkout.root, checkout.facts(model.id, "9.0.0-beta1") as ReleaseFacts.Updates)
            if (!rules.facts.areas) assertThat(rules.group.name).doesNotContainMatch("_[ab]$")
            assertThat(rules.packageName(null)).matches("lumen-os-(${rules.facts.wire}-)?9\\.0\\.0-beta1-nogms-full-ota\\.zip")
            assertThat(rules.packageName(ReleaseVersion.read("1.0.0"))).endsWith("9.0.0-beta1-nogms-from-1.0.0-ota.zip")
            // The word is the wire id of the updater: another model refuses the package by it.
            assertThat(rules.metadata(1)).contains("pre-device=${rules.facts.wire}")
        }
        assertThat(models.map { (checkout.facts(it.id, "9.0.0-beta1") as ReleaseFacts.Updates).wire }.distinct()).hasSize(models.size)
    }

    @Test fun `a table that would harm a projector is refused`() {
        val family = "vendors/xgimi/lines/hb/hb.toml"
        val table = listOf(family, "devices/g0130/model.toml").first { "[ota]" in String(treeFile(it)) && "vabc" in String(treeFile(it)) }
        for ((old, new, word) in listOf(Triple("tvservice vbmeta_system'", "tvservice vbmeta_system vbmeta'", "no update ever copies vbmeta"), Triple("ab_ota_partitions = 'armfw boot", "ab_ota_partitions = 'armfw boot boot", "has one twice"),
            Triple("super_group = 'group_oem=", "super_group = 'group_oem_a=", "has the letter of a slot"), Triple("super_group = 'group_oem=", "super_group = 'group_oem ", "is NAME=SIZE"), Triple("vabc = 'no'", "vabc = 'maybe'", "yes or no"), Triple("vabc = 'no'", "vabc = 'no'\nvabcd = 'no'", "vabcd is no word of this table"))) {
            val checkout = SmallCheckout(dir.resolve(word.replace(' ', '_')), "g0130").apply { change(table, old, new) }
            val why = assertThrows<Exception>(word) { checkout.rules("g0130", "1.0.10-beta41") }
            assertThat(why.message).contains(word)
        }
    }

    @Test fun `an image takes updates only as its model says`() {
        val checkout = SmallCheckout(dir, "g0130")
        val rules = checkout.rules("g0130", "1.0.10-beta41")
        var number = 0
        fun look(published: Boolean = false, change: MadeImage.() -> Unit = {}): UpdateImage = MadeImage(dir.resolve("${number++}"), checkout, "g0130", "1.0.10-beta41").apply(change).write().file.let { rules.accept(it, Content(Files.size(it), sha256(it).hex()), MadeImage.read(it), published) }
        val sound = look()
        assertThat(listOf(sound.channel, "${sound.version}", "${sound.code}", "${sound.built}", "${sound.codecs}")).containsExactly("hb-nogms", "1.0.10-beta41", "1001041", "${MadeImage.BUILT}", "[neutral-a]").inOrder()
        for ((key, value, word) in listOf(Triple("ro.lumen.ota.device", "z9x", "wanted hb"), Triple("ro.lumen.ota.gate", null, "ro.lumen.ota.gate=null, wanted 1"), Triple("ro.lumen.version_code", "10010", "wanted 1001041"), Triple("ro.lumen.version", "1.0.10-beta0", "is no version"),
            Triple("ro.lumen.build_id", "a b", "no ro.lumen.build_id"), Triple("ro.product.ab_ota_partitions", "armfw,boot,bootdata,dtbo,mboot,optee,tvconfig,tvservice,vbmeta,vbmeta_system", "ro.product.ab_ota_partitions"),
            Triple("ro.lumen.ota.manifest_url", "https://github.com/Project-Lumen-OS/lumen-os/releases/download/z9x/update-public-nogms.json", "wanted https"), Triple("ro.lumen.ota.manifest_url", "https://github.com/Project-Lumen-OS/lumen-os/releases/download/z9x-hb/update-x50-test.json", "reads the channel x50-test")))
            refused(word) { look { if (value == null) properties -= key else properties[key] = value } }
        refused("no ro.build.date.utc") { look { files["system/build.prop"] = "ro.adb.secure=1\n".toByteArray() } }
        // A build that went out before the updater copied the last one itself has it in the list of update_engine. A new image never does.
        val last = sound.let { "armfw,boot,bootdata,dtbo,optee,tvconfig,tvservice,vbmeta_system,xgimiconfig" }
        look(published = true) { properties["ro.product.ab_ota_partitions"] = last }
        refused("ab_ota_partitions") { look { properties["ro.product.ab_ota_partitions"] = last } }
        refused("ab_ota_partitions") { look(published = true) { properties["ro.product.ab_ota_partitions"] = "$last,mboot" } }
    }
}
