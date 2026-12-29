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

    /** The properties of Bluetooth that a start with [more] leaves, with the whole lumen_bt.rc of the HB line. */
    private fun started(vararg more: Pair<String, String>): Map<String, String> {
        val properties = (image + more).toMutableMap()
        Init(listOf(VOLUME, ROLES).map { Rc(Tree.text(it)) }, properties).trigger("early-boot")
        return properties.filterKeys { it.startsWith("bluetooth.") }
    }

    private fun plan(model: String) = Tree.text("image-plan/layer/plans/$model.tsv").lines().map { it.split('\t') }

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

    @Test fun bothImagesOfTheLineHaveIt() {
        for (model in MODELS) {
            val rows = plan(model).filter { it.getOrNull(2) == "etc/init/lumen_bt.rc" }.map { it[0] to it[3] }
            assertWithMessage(model).that(rows).containsExactly("file" to VOLUME, "append" to ROLES).inOrder()
        }
    }

    /** Whoever turns it on for everybody comes to this test: without the repair in the base a speaker with BlueZ hangs up a second after it has connected. */
    @Test fun noImageTurnsItOnByItselfBeforeItsBaseHasTheRepair() {
        val repair = Tree.files("lineage/patches/bt").single { it.substringAfterLast('/').startsWith("0006-") }.removePrefix("lineage/patches/")
        val byItself = started(VENDOR to "true") != image
        for (model in MODELS) {
            val base = plan(model).single { it[0] == "base" }[1]
            val repaired = Tree.text("image-plan/bases/$base/sources.tsv").lines().any { it.startsWith("patch/$repair\t") }
            assertWithMessage("$model stands on $base, which was built without $repair").that(byItself && !repaired).isFalse()
        }
    }

    private companion object {
        const val VOLUME = "vendors/xgimi/image/bt_volume.rc"
        const val ROLES = "vendors/xgimi/image/bt_roles.rc"
        const val VENDOR = "persist.vendor.bluetooth.a2dp_src_sink_both_enable"
        const val SWITCH = "persist.lumen.bt_both_roles"
        val MODELS = listOf("g0130", "g0147")
    }
}
