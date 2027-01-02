// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.image

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test
import org.lumen.shell.Init
import org.lumen.shell.Rc
import org.lumen.shell.Tree

/**
 * A phone plays its sound on the projector (bt_roles.rc). It takes both directions of Bluetooth audio at once: a vendor that runs both, and a base whose Bluetooth does not
 * lose the remote control of headphones meanwhile.
 */
class BluetoothRolesTest {
    /** What the base says before init comes to early-boot. */
    private val image = mapOf("bluetooth.profile.a2dp.source.enabled" to "true", "bluetooth.profile.avrcp.target.enabled" to "true", "bluetooth.profile.hfp.ag.enabled" to "true")
    private val phone = mapOf("bluetooth.a2dp.src_sink_coexist.enabled" to "true", "bluetooth.profile.a2dp.sink.enabled" to "true", "bluetooth.profile.avrcp.controller.enabled" to "true")

    /** The properties of the Bluetooth profiles that a start with [more] leaves, with the init [files] of an image: the whole lumen_bt.rc of the HB line, if nobody says otherwise. */
    private fun started(vararg more: Pair<String, String>, files: List<String> = listOf(VOLUME, ROLES)): Map<String, String> {
        val properties = (image + more).toMutableMap()
        Init(files.map { Rc(Tree.text(it)) }, properties).trigger("early-boot")
        return properties.filterKeys { it.startsWith("bluetooth.") && it != "bluetooth.core.gap.le.privacy.enabled" }
    }

    /** Whether a phone finds a speaker without anybody having switched it on. */
    private val byItself get() = started(VENDOR to "true") != image

    private fun table(path: String) = Tree.text(path).lines().filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.split('\t') }
    private fun plan(model: String) = table("image-plan/layer/plans/$model.tsv")

    /** The codes of the projectors that run the image of [model]. */
    private fun codes(model: String): List<String> {
        fun word(key: String) = Regex("(?m)^$key = '(.*)'").find(Tree.text("devices/$model/model.toml"))?.groupValues?.get(1)
        return word("code")!!.let { code -> (word("models") ?: code).replace("{code}", code).split(' ') }
    }

    @Test fun aPhoneIsOfferedASpeakerWhereTheVendorCanAndSomebodyWantsIt() {
        assertThat(started(VENDOR to "true", SWITCH to "1")).isEqualTo(image + phone)
        for (other in listOf(emptyList(), listOf(VENDOR to "true"), listOf(SWITCH to "1"), listOf(VENDOR to "false", SWITCH to "1"), listOf(VENDOR to "true", SWITCH to "0"))) {
            assertWithMessage("$other").that(started(*other.toTypedArray())).isEqualTo(image)
        }
    }

    /** Headphones, their keys and the microphone are not its business, whatever it is told. */
    @Test fun itSetsNothingElse() {
        val rc = Rc(Tree.text(ROLES))
        assertThat(rc.services).isEmpty()
        assertThat(rc.actions.flatMap { it.commands }.map { it.split(' ').take(2) }.toSet()).isEqualTo(phone.keys.map { listOf("setprop", it) }.toSet())
    }

    @Test fun everyImageOfTheLineHasIt() {
        for (model in MODELS) {
            val rows = plan(model).filter { it.getOrNull(2) == "etc/init/lumen_bt.rc" }.map { it[0] to it[3] }
            assertWithMessage(model).that(rows).containsExactly("file" to VOLUME, "append" to ROLES).inOrder()
        }
    }

    /** Whoever turns it on for everybody comes to this test: without the repair in the base a speaker with BlueZ hangs up a second after it has connected. */
    @Test fun noImageTurnsItOnByItselfBeforeItsBaseHasTheRepair() {
        val repair = Tree.files("lineage/patches/bt").single { it.substringAfterLast('/').startsWith("0006-") }.removePrefix("lineage/patches/")
        for (model in MODELS) {
            val base = plan(model).single { it[0] == "base" }[1]
            val repaired = Tree.text("image-plan/bases/$base/sources.tsv").lines().any { it.startsWith("patch/$repair\t") }
            assertWithMessage("$model stands on $base, which was built without $repair").that(byItself && !repaired).isFalse()
        }
    }

    /** And to this one: a phone and headphones side by side are a matter of the chip and its firmware too, and one image runs on several of them (bt_roles_stock.tsv). */
    @Test fun noImageTurnsItOnByItselfBeforeEachOfItsChipsWasTried() {
        val facts = table("vendors/xgimi/image/test/bt_roles_stock.tsv").associateBy { it[0] }
        val tried = facts.values.filter { it[3] == "yes" }.map { it[2] }
        for (model in MODELS) for (code in codes(model)) {
            val chip = facts[code]?.get(2)
            assertWithMessage("the image of the $model runs on a $code, and nobody has tried both directions on its chip, $chip").that(byItself && chip !in tried).isFalse()
        }
    }

    /** The Play 6 keeps the same lines behind a switch of its own, because its vendor does not say what bt_roles.rc asks for. One must not learn something that the other does not. */
    @Test fun thePlay6SwitchesTheSameOnWithItsOwnSwitch() {
        val files = plan("g0058").filter { it.getOrNull(2) == "etc/init/lumen_bt_roles.rc" }.map { it[3] }
        assertThat(files).containsExactly(PLAY6, VOLUME).inOrder()
        assertThat(started("persist.lumen.p6.bt_coexist" to "1", files = files)).isEqualTo(started(VENDOR to "true", SWITCH to "1"))
        assertThat(started(files = files)).isEqualTo(image)
    }

    private companion object {
        const val VOLUME = "vendors/xgimi/image/bt_volume.rc"
        const val ROLES = "vendors/xgimi/image/bt_roles.rc"
        const val PLAY6 = "devices/g0058/image/lumen_bt_roles.rc"
        const val VENDOR = "persist.vendor.bluetooth.a2dp_src_sink_both_enable"
        const val SWITCH = "persist.lumen.bt_both_roles"
        val MODELS = listOf("g0130", "g0147", "g0113")
    }
}
