// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

/**
 * The power keys of the MT9681 family in the key layouts of the layer. The shared layouts (vendors/xgimi/image/keylayout) send every
 * power key to KEYCODE_STB_POWER, the global key of the projector app. Here only the remotes and the RS-232 port keep it, all others become
 * the power key of the system. The buttons that only this family takes are added. Every other one is as in the shared layouts.
 */
internal object LayerEditKeys {
    private sealed interface Rule
    /** The one line "STB_POWER WAKE" of the code gets the key [to] and [note]. With [settled] the layout may already have [to]. */
    private class Power(val to: String, val note: String, val settled: Boolean = false) : Rule
    /** The second power key of a remote. It stays as the layout has it. */
    private data object Second : Rule
    /** A button that the shared layout leaves out. The same key in a later layout stays as it is. */
    private class Added(val key: String, val note: String) : Rule

    // The notes are part of the image. They say who has changed the line.
    private const val SCRIPT = "(LayerEditKeys of image-plan"
    private const val MOVED = " -> org.lumen.x50.projector $SCRIPT)"
    private const val REMOTE_POWER = "STB_POWER WAKE"
    private val system = Power("POWER WAKE", "X50: system power key $SCRIPT)")
    // The power HAL of the vendor writes this code after every resume. As a power key it would end the resume again.
    private val resume = Power("WAKEUP", "X50: the vendor power HAL's STR resume key, wake only $SCRIPT RESUME)", settled = true)
    private val remote = Power(REMOTE_POWER, "XGIMI: KPPOWER (BT remote); the remote power key$MOVED")
    // The RS-232 port presses it for the frame "Power". On the stock it opens the power menu, as the key of the remote does.
    private val serial = Power(REMOTE_POWER, "XGIMI: KPPOWER (RS-232); as the remote power key$MOVED")
    private fun added(key: String, why: String) = Added(key, "XGIMI: $why$MOVED")

    /** The rules of every changed layout by scancode. Added codes keep their order. */
    private val rules: Map<String, Map<Int, Rule>> = mapOf(
        "Generic.kl" to mapOf(142 to system),
        "Vendor_0001_Product_0001.kl" to mapOf(116 to system, 183 to system),
        "Vendor_000d_Product_3838.kl" to mapOf(113 to remote, 185 to Second),
        "Vendor_000d_Product_3840.kl" to mapOf(113 to remote, 185 to Second,
            64 to added("TV_AUDIO_DESCRIPTION", "MUSIC_SOUNDERMODE; stock Bluetooth speaker mode, not ported: a notice only")),
        "Vendor_000d_Product_3841.kl" to mapOf(113 to remote, 185 to Second),
        "Vendor_000d_Product_3842.kl" to mapOf(113 to remote, 185 to Second),
        "Vendor_000d_Product_3843.kl" to mapOf(113 to remote,
            87 to added("FOCUS", "FOCUS_AUTO_NEW; auto focus"),
            62 to added("TV_CONTENTS_MENU", "FOCUS_MAN_NEW; manual focus")),
        "Vendor_1d5a_Product_c081.kl" to mapOf(116 to system),
        "Vendor_26e3_Product_af02.kl" to mapOf(116 to system),
        "Vendor_3697_Product_0001.kl" to mapOf(190 to system, 75 to system, 116 to resume),
        "Vendor_3697_Product_0002.kl" to mapOf(30 to system, 116 to system, 260 to serial),
    )

    private val mapping = Regex("key([ \t]+)([0-9]{1,9})([ \t]+)(\\S+)")
    private val power = Regex("key[ \t]+[0-9]+([ \t]+)STB_POWER([ \t]+WAKE)([ \t#].*)?")
    private val woken = Regex("key[ \t]+[0-9]+[ \t]+WAKEUP([ \t]+#.*)?")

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
                layerDemand(rule === remote || rule === serial || rule === Second) { "$name: STB_POWER on a key that is no remote power key: ${line.trim()}" }
            }
            if (new != old) changed[name] = new.encodeToByteArray()
        }
        return changed
    }

    private fun code(line: String): Int? = mapping.matchAt(line, 0)?.run { groupValues[2].toInt() }

    private fun edited(name: String, text: String, rules: Map<Int, Rule>): String {
        val seen = mutableSetOf<Int>()
        val lines = text.split('\n').map { line ->
            val code = code(line) ?: return@map line
            val new = when (val rule = rules[code]) {
                is Power -> powered(line, rule)
                Second -> kept(name, line, REMOTE_POWER)
                is Added -> kept(name, line, rule.key)
                null -> null
            } ?: return@map line
            layerDemand(seen.add(code)) { "$name: scancode $code twice" }
            new
        }
        val more = (rules - seen).map { (code, rule) ->
            if (rule !is Added) layerRefuse("$name: scancode $code has not the line of the shared layout")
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

    /** The line as it is, which has to be the one of [key]. */
    private fun kept(name: String, line: String, key: String): String {
        val mapped = line.substringBefore('#').split(' ', '\t').filter { it.isNotEmpty() }.drop(2).joinToString(" ")
        layerDemand(mapped == key) { "$name: scancode ${code(line)} is already mapped to $mapped" }
        return line
    }
}
