// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.apprules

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
