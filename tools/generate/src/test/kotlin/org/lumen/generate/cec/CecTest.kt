// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.generate.cec

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.cec.CecSetting
import org.lumen.generate.Refused
import org.lumen.generate.Tree

/** Two projectors of one maker, one with resources that were read and one of Android 11 with settings, and one of another maker, who has no table. */
class CecTest {
    @TempDir lateinit var root: File

    private val table = CecSetting.entries.map { "default ${it.key} ${mapOf("power_control_mode" to "to_tv", "power_state_change_on_active_source_lost" to "none")[it.key] ?: "1"}" } +
        listOf("device old tv_wake_on_one_touch_play 0", "owner tv_wake_on_one_touch_play 1", "reset new tv_wake_on_one_touch_play")
    private val made = made()

    /** The columns say what the table says, because they are made of it. */
    private val stock: List<String> = listOf("dump N-v1 new ${"a".repeat(64)}", "dump O-v1 old ${"b".repeat(64)}", "cols lineage-21 N-v1") +
        Regex("<bool name=\"(\\w+)\">(\\w+)<").findAll(made).map { found -> found.destructured.let { (name, value) -> "$name false $value" } } +
        listOf("set O-v1 hdmi_cec_enabled 1", "set O-v1 tv_send_standby_on_sleep 1", "set O-v1 tv_wake_on_one_touch_play 0")

    /** What the subject makes without any evidence that could refuse it. */
    private fun made(): String = CecSetting.entries.joinToString("\n") { setting -> Cec.resources(setting).entries.joinToString("\n") { (value, name) -> "<bool name=\"$name\">${table.any { it == "default ${setting.key} $value" }}<" } }

    private fun make(table: List<String> = this.table, stock: List<String> = this.stock): String {
        fun put(name: String, text: String) = File(root, name).also { it.parentFile.mkdirs() }.writeText(text)
        for ((name, vendor) in mapOf("new" to "xgimi", "g0058" to "xgimi", "other" to "jmgo")) put("devices/$name/model.toml", "[device]\nmodels = '${name.uppercase()}'\nvendor = '$vendor'\n")
        put("devices/ALIASES.tsv", "old\tg0058\n")
        put("vendors/xgimi/cec_defaults.tsv", table.joinToString("\n", "# the table\n"))
        put("vendors/xgimi/stock-settings/cec.tsv", stock.joinToString("\n", "# the evidence\n"))
        return Cec.make(Tree(root)).values.single()!!
    }

    @Test fun `every value of a setting is said, and our own one wins`() {
        val lines = make().lines().map { it.trim() }
        assertThat(lines).containsAtLeast("<!-- tv_wake_on_one_touch_play = 1 -->", "<bool name=\"config_cecTvWakeOnOneTouchPlayEnabled_default\">true</bool>", "<bool name=\"config_cecTvWakeOnOneTouchPlayDisabled_default\">false</bool>",
            "<!-- power_control_mode = to_tv -->", "<bool name=\"config_cecPowerControlModeTv_default\">true</bool>", "<bool name=\"config_cecPowerControlModeTvAndAudioSystem_default\">false</bool>").inOrder()
        assertThat(lines).contains("<bool name=\"config_cecHdmiCecControlEnabled_default\">true</bool>")
    }

    @Test fun `a table that is not the stock is refused, and a stock that nobody has read`() {
        fun List<String>.with(old: String, new: String) = also { check(any { old in it }) { old } }.map { it.replace(old, new) }
        val refused = listOf(
            Triple(table.with("default set_menu_language 1", "default set_menu_language 0"), stock, "config_cecSetMenuLanguageEnabled_default is true in N-v1"),
            Triple(table.with("default power_control_mode to_tv", "default power_control_mode everything"), stock, "config_cecPowerControlModeTv_default is true in N-v1"),
            Triple(table.with("device old tv_wake_on_one_touch_play 0", "# nothing"), stock, "tv_wake_on_one_touch_play is 0 in O-v1"),
            Triple(table + "device old set_menu_language 1", stock, "says what every model has"),
            Triple(table + "device old set_menu_language 0", stock, "is not the same for all models"),
            Triple(table + "reset other tv_wake_on_one_touch_play", stock, "other is no projector of vendors/xgimi"),
            Triple(table + "default unknown 1", stock, "unknown setting"),
            Triple(table, stock.with("dump N-v1 new", "dump N-v1 other"), "nothing says what the stock of new does"),
            Triple(table, stock.with("dump N-v1 new", "dump N-v2 new"), "N-v1 has no line dump"),
            Triple(table, stock.with("a".repeat(64), "a"), "cannot read"),
            Triple(table, stock.filter { "SetMenuLanguageEnabled" !in it }, "config_cecSetMenuLanguageEnabled_default is missing in N-v1"),
            Triple(table, stock.filter { "set O-v1 hdmi" !in it }, "O-v1 has no line set for hdmi_cec_enabled"),
            Triple(table, stock.filter { !it.startsWith("set ") }, "nothing was read from O-v1"),
            Triple(table, stock.map { if ("SetMenuLanguageEnabled" in it) "$it maybe" else it }, "cannot read"),
        )
        for ((table, stock, why) in refused) {
            val wrong = runCatching { make(table, stock) }.exceptionOrNull()
            assertWithMessage(why).that(wrong).isInstanceOf(Refused::class.java)
            assertThat(wrong).hasMessageThat().contains(why)
        }
    }

    @Test fun `a file that nobody has any more says nothing`() {
        make(stock = stock.map { if ("QuerySadDts" in it) it.substringBeforeLast(' ') + " unread" else it })
    }
}
