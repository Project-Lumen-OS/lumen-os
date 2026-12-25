// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.apprules

import org.lumen.imageplan.PyText
import org.lumen.imageplan.profile.TreeModel

/**
 * What a model says about the calls to its vendor HAL, in the table `[device]`:
 *
 * * `hal_calls`, each app that talks to the HAL with the list of its calls, `LumenProjector:devices/g0111/research/allowed_lumenprojector.tsv`,
 * * `hal_banned`, the calls that nobody may send, and `hal_unbanned`, the exceptions of one app,
 * * `hal_codes` with `hal_codes_also`, the code table of the stock of every supported firmware, and `hal_codes_iface`, those of the interfaces of others beside it.
 *
 * On HIDL the list of the calls is the table that the class HalCodes is made of, and it names the code tables itself.
 */
internal data class HalFacts(val calls: Map<String, String>, val banned: String?, val unbanned: Map<String, String>, val codes: List<String>, val beside: List<String>) {
    companion object {
        fun of(model: TreeModel): HalFacts {
            fun said(key: String) = model[TreeModel.DEVICE, key]?.takeIf { it != "none" }.orEmpty()
            fun lists(key: String) = PyText.words(said(key)).associate { word -> if (word.count { it == ':' } != 1) throw RuleRefused("${model.origin(TreeModel.DEVICE, key)}: $key has $word, and it takes APP:LIST"); word.substringBefore(':') to word.substringAfter(':') }
            return HalFacts(lists("hal_calls"), said("hal_banned").ifEmpty { null }, lists("hal_unbanned"), PyText.words(said("hal_codes")) + PyText.words(said("hal_codes_also")), PyText.words(said("hal_codes_iface")))
        }
    }
}

/** What the arguments of a call may be, in the grammar of the class org.lumen.hal.ArgSpec, which refuses everything if it cannot read it. */
internal object Values {
    private const val FLOAT = "[-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?"
    private val floats = Regex("([fd]):($FLOAT)(?:\\.\\.($FLOAT))?")
    private val bytes = Regex("b[1-4]:(\\d+)\\.\\.(\\d+)")
    private val chars = Regex("s:(\\d+)")
    private val range = Regex("(-?\\d+)\\.\\.(-?\\d+)")
    private val choice = Regex("-?\\d+(?:\\|-?\\d+)*")

    fun fault(values: String): String? = values.split(';').filter { it != "-" }.flatMap { it.split(',') }.firstOrNull { !sound(it) }?.let { "\"$it\" in \"$values\" is no value of an argument" }

    private fun sound(word: String): Boolean {
        choice.matchEntire(word)?.let { return word.split('|').all { it.toIntOrNull() != null } }
        range.matchEntire(word)?.destructured?.let { (from, to) -> return (from.toIntOrNull() ?: return false) <= (to.toIntOrNull() ?: return false) }
        chars.matchEntire(word)?.destructured?.let { (most) -> return (most.toIntOrNull() ?: 0) > 0 }
        bytes.matchEntire(word)?.destructured?.let { (from, to) -> return from.toInt() <= to.toInt() && to.toInt() <= 255 }
        val (kind, from, to) = floats.matchEntire(word)?.destructured ?: return false
        if (to.isEmpty()) return kind == "f"
        // The class compares floats of zero and more by their bits, and there -0.0 is no zero.
        return from.toDouble() <= to.toDouble() && !(from.toDouble() == 0.0 && from.startsWith("-")) && listOf(from, to).all { if (kind == "f") it.toFloat().isFinite() else it.toDouble().isFinite() }
    }
}
