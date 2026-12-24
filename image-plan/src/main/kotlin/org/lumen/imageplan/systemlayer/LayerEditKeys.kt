// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

/**
 * The power keys of the X50 family in the key layouts of the layer. Those layouts send every power key to KEYCODE_STB_POWER,
 * the global key of another family. Here only the remotes keep it, all others become the power key of the system.
 */
internal object LayerEditKeys {
    private sealed interface Rule
    /** The one line "STB_POWER WAKE" of the code gets the key [to] and [note]. With [settled] a base may already have [to]. */
    private class Power(val to: String, val note: String, val settled: Boolean = false) : Rule
    /** The one line of the code has the key [from] and gets [to], or has [to] and stays. */
    private class Renamed(val from: String, val to: String, val note: String) : Rule
    /** A code that the base does not map. The same key in a later base stays as it is. */
    private class Added(val key: String, val note: String) : Rule

    // The notes are part of the image, so they stay as they were.
    private const val SCRIPT = "(devices/g0111/image/x50_power_keys.py"
    private const val MOVED = " -> org.lumen.x50.projector $SCRIPT)"
    private const val REMOTE_POWER = "STB_POWER WAKE"
    private val system = Power("POWER WAKE", "X50: system power key $SCRIPT)")
    // The power HAL of the vendor writes this code after every resume. As a power key it would end the resume again.
    private val resume = Power("WAKEUP", "X50: the vendor power HAL's STR resume key, wake only $SCRIPT RESUME)", settled = true)
    private val remote = Power(REMOTE_POWER, "XGIMI: KPPOWER (BT remote); the remote power key$MOVED")
    private val gear = Renamed("ALL_APPS", "TV_MEDIA_CONTEXT_MENU",
        "XGIMI: MENU (gear held); game menu on HDMI game mode, four-corner reset, else Android settings$MOVED")
    private val shortcut = Renamed("ALL_APPS", "TV_RADIO_SERVICE",
        "XGIMI: SHORTCUT; stock custom shortcut key, Remote buttons (the app or action the user gave it, else the app list)$MOVED")
    private const val SECONDARY = 185
    private val secondary = Added(REMOTE_POWER, "XGIMI: SECONDARY_POWER (BT remote); the remote power key, as KPPOWER (stock kPPowerPress)$MOVED")
    private fun added(key: String, why: String) = Added(key, "XGIMI: $why$MOVED")

    /** The rules of every changed layout by scancode. Added codes keep their order. */
    private val rules: Map<String, Map<Int, Rule>> = mapOf(
        "Generic.kl" to mapOf(142 to system),
        "Vendor_0001_Product_0001.kl" to mapOf(116 to system, 183 to system),
        "Vendor_000d_Product_3838.kl" to mapOf(113 to remote, 127 to gear, 184 to shortcut, SECONDARY to secondary),
        "Vendor_000d_Product_3840.kl" to mapOf(113 to remote, 127 to gear, 184 to shortcut,
            64 to added("TV_AUDIO_DESCRIPTION", "MUSIC_SOUNDERMODE; stock Bluetooth speaker mode, not ported: a notice only"),
            88 to added("TV_DATA_SERVICE", "RC_LOW_BATTERY; remote battery notice"),
            135 to added("MACRO_1", "SHORTCUT_1 (RS30 remote); custom key 1, Remote buttons"),
            136 to added("MACRO_2", "SHORTCUT_2 (RS30 remote); custom key 2, Remote buttons"), SECONDARY to secondary),
        "Vendor_000d_Product_3841.kl" to mapOf(113 to remote, 184 to shortcut, SECONDARY to secondary),
        "Vendor_000d_Product_3842.kl" to mapOf(113 to remote, 184 to shortcut, SECONDARY to secondary),
        "Vendor_000d_Product_3843.kl" to mapOf(113 to remote, 127 to gear,
            87 to added("FOCUS", "FOCUS_AUTO_NEW; auto focus"),
            62 to added("TV_CONTENTS_MENU", "FOCUS_MAN_NEW; manual focus"),
            172 to added("TV_ZOOM_MODE", "PICTURE_MODE; the picture mode popup"),
            135 to added("MACRO_1", "SHORTCUT_1; custom key 1, Remote buttons"),
            136 to added("MACRO_2", "SHORTCUT_2; custom key 2, Remote buttons"),
            217 to added("MACRO_3", "SHORTCUT_3; custom key 3, Remote buttons"),
            354 to added("MACRO_4", "SHORTCUT_4; custom key 4, Remote buttons")),
        "Vendor_1d5a_Product_c081.kl" to mapOf(116 to system),
        "Vendor_26e3_Product_af02.kl" to mapOf(116 to system),
        "Vendor_3697_Product_0001.kl" to mapOf(190 to system, 75 to system, 116 to resume, 139 to gear,
            81 to added("TV_DATA_SERVICE", "IR_LOW_BATTERY; remote battery notice")),
        "Vendor_3697_Product_0002.kl" to mapOf(30 to system, 116 to system, 260 to system, 139 to gear),
    )

    private val mapping = Regex("key([ \t]+)([0-9]{1,9})([ \t]+)(\\S+)")
    private val power = Regex("key[ \t]+[0-9]+([ \t]+)STB_POWER([ \t]+WAKE)([ \t#].*)?")
    private val woken = Regex("key[ \t]+[0-9]+[ \t]+WAKEUP([ \t]+#.*)?")
    private val unmapped = Regex("#[ \t]*key[ \t]+185[ \t]+SECONDARY_POWER\\b")

    fun apply(layouts: Map<String, ByteArray>): Map<String, ByteArray> {
        val absent = rules.keys - layouts.keys
        layerDemand(absent.isEmpty()) { "key layouts: missing ${absent.sorted()}" }
        val changed = sortedMapOf<String, ByteArray>()
        for ((name, bytes) in layouts.toSortedMap()) {
            if (!name.endsWith(".kl")) continue
            val old = layerText(name, bytes)
            val own = rules[name].orEmpty()
            val new = if (own.isEmpty()) old else edited(name, old, own)
            // No app of this image takes that key from any other code.
            for (line in new.split('\n').map { it.substringBefore('#') }) if ("STB_POWER" in line) {
                val rule = code(line)?.let(own::get)
                layerDemand(rule === remote || rule === secondary) { "$name: STB_POWER on a key that is no remote power key: ${line.trim()}" }
            }
            if (new != old) changed[name] = new.encodeToByteArray()
        }
        return changed
    }

    private fun code(line: String): Int? = mapping.matchAt(line, 0)?.run { groupValues[2].toInt() }

    private fun edited(name: String, text: String, rules: Map<Int, Rule>): String {
        val seen = mutableSetOf<Int>()
        val lines = withoutStaleNote(text.split('\n'), SECONDARY in rules).map { line ->
            val code = code(line) ?: return@map line
            val new = when (val rule = rules[code]) {
                is Power -> powered(line, rule)
                is Renamed -> renamed(name, line, rule)
                is Added -> kept(name, line, rule)
                null -> null
            } ?: return@map line
            layerDemand(seen.add(code)) { "$name: scancode $code twice" }
            new
        }
        val more = (rules - seen).map { (code, rule) ->
            if (rule !is Added) layerRefuse("$name: scancode $code has not the line of the base")
            "key $code ${rule.key}  # ${rule.note}"
        }
        val end = lines.dropLastWhile { it.isEmpty() }
        return (end + more + lines.drop(end.size)).joinToString("\n")
    }

    /** The line with its new key, or null if it is not the expected one. */
    private fun powered(line: String, rule: Power): String? {
        if (rule.settled && woken.matches(line)) return line
        val found = power.matchEntire(line) ?: return null
        val (gap, wake) = found.destructured
        val to = if (rule.to.endsWith(" WAKE")) rule.to.removeSuffix(" WAKE") + wake else rule.to
        return "key ${code(line)}$gap$to  # ${rule.note}"
    }

    private fun renamed(name: String, line: String, rule: Renamed): String {
        val (first, code, second, key) = mapping.matchAt(line, 0)!!.destructured
        layerDemand(key == rule.from || key == rule.to) { "$name: scancode $code is $key, not ${rule.from} or ${rule.to}" }
        return if (key == rule.to) line else "key$first$code$second${rule.to}  # ${rule.note}"
    }

    private fun kept(name: String, line: String, rule: Added): String {
        val mapped = line.substringBefore('#').split(' ', '\t').filter { it.isNotEmpty() }.drop(2).joinToString(" ")
        layerDemand(mapped == rule.key) { "$name: scancode ${code(line)} is already mapped to $mapped" }
        return line
    }

    /** The note that 185 is not mapped yet is wrong as soon as it is mapped. */
    private fun withoutStaleNote(lines: List<String>, mapped: Boolean): List<String> {
        var inside = false
        return lines.filterNot { line ->
            inside = mapped && (unmapped.matchesAt(line, 0) || inside && line.startsWith("#   "))
            inside
        }
    }
}
