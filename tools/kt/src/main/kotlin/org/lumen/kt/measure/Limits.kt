// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.measure

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * What a measured value may be. [most] and [least] are the bounds behind which it is a fault, null where nobody has a number of the stock or of a good projector yet: then only two
 * looks can be compared. A difference counts from [step] on, and from a tenth of the earlier value. [why] says where the bound comes from.
 */
class Limit(val fact: String, val unit: String, val what: String, val step: Double, val most: Double? = null, val least: Double? = null, val why: String = "", val better: Better = Better.LESS) {
    enum class Better { LESS, MORE, NEITHER }

    fun broken(value: Double) = most != null && value > most || least != null && value < least

    companion object {
        private val all = listOf(
            Limit("start.odsign_to_zygote", "s", "the check of the compiled classes until the first app process", 2.0, most = 30.0, why = "98 s on a base that does not fit the kernel, some seconds on a good one"),
            Limit("start.zygote", "s", "the first app process", 1.0),
            Limit("start.packages", "s", "Android knows its apps", 1.0),
            Limit("start.system", "s", "Android can start apps", 1.0),
            Limit("start.screen", "s", "the boot animation ends", 1.0),
            Limit("start.completed", "s", "the start is completed", 2.0),
            Limit("start.home", "s", "the first picture of Lumen Home", 2.0, most = 45.0, why = "30 s on an RS30 on 24 December 2026"),
            Limit("start.system_server", "times", "how often Android itself began", 0.5, most = 1.0, why = "a second time is a crash of the system"),
            Limit("memory.available", "MB", "memory that an app can get", 50.0, least = 500.0, why = "with 227 MB the menus of a Z9X were slow", better = Limit.Better.MORE),
            Limit("memory.swap_used", "%", "how full the compressed memory is", 5.0, most = 60.0, why = "78 % on the slow Z9X"),
            Limit("memory.pressure", "%", "time of the last minute in which something waited for memory", 1.0, most = 5.0, why = "proposed after the slow Z9X, no number of the stock"),
            Limit("memory.closed", "apps", "closed by Android for want of memory since the start", 1.0),
            Limit("memory.lumen", "MB", "all apps of Lumen together", 15.0),
            Limit("memory.processes", "", "processes", 10.0),
            Limit("memory.kept", "", "apps that wait in the memory", 1.0, better = Limit.Better.NEITHER),
            Limit("memory.frozen", "", "of them frozen", 1.0, better = Limit.Better.NEITHER),
            Limit("memory.kept_most", "", "apps that may wait there", 1.0, better = Limit.Better.NEITHER),
            Limit("rest.processor", "%", "all processors together, nobody touches the projector", 2.0),
            Limit("rest.begun", "/min", "processes and threads that begin", 20.0),
            Limit("rest.switches", "/s", "changes between threads", 300.0),
            Limit("rest.swapped_in", "/min", "pages that come back out of the compressed memory", 500.0),
            Limit("menu.opened", "times", "how often the menu opened in the log", 0.0, better = Limit.Better.NEITHER),
            Limit("menu.median", "ms", "from the key to the first picture of the menu", 30.0),
            Limit("menu.longest", "ms", "the same, the longest", 60.0),
            Limit("frames.drawn", "", "frames of the app", 0.0, better = Limit.Better.NEITHER),
            Limit("frames.late", "%", "frames that came late", 3.0),
            Limit("frames.half", "ms", "half of the frames took at most", 3.0),
            Limit("frames.most", "ms", "nine of ten took at most", 4.0),
            Limit("frames.worst", "ms", "99 of 100 took at most", 8.0),
            Limit("frames.missed", "", "frames that the composer of the screen missed", 5.0),
            Limit("video.screen", "Hz", "the rate at which Android gives pictures to the panel", 0.5, better = Limit.Better.NEITHER),
            Limit("video.rate", "fps", "pictures of the video that were seen in a second", 0.5, better = Limit.Better.NEITHER),
            Limit("video.longest", "ms", "the longest time without a new picture", 10.0),
        )
        private val single = listOf(
            Limit("memory.app.", "MB", "", 10.0),
            Limit("rest.app.", "% of one", "", 2.0),
        )

        fun of(fact: String): Limit = all.firstOrNull { it.fact == fact } ?: single.first { fact.startsWith(it.fact) }.let { Limit(fact, it.unit, fact.removePrefix(it.fact), it.step) }

        /** The order of the table: as above, then the single apps, the largest first. */
        fun order(facts: Map<String, Double>): List<String> = facts.keys.sortedWith(compareBy({ fact -> all.indexOfFirst { it.fact == fact }.let { if (it < 0) all.size else it } }, { it.substringBeforeLast(".app.") }, { -facts.getValue(it) }))
    }
}

/** The tables that a person reads. */
object Report {
    private const val FAULT = "FAULT"

    private fun number(value: Double?) = when { value == null -> "-"; abs(value) >= 100 || value == Math.rint(value) -> "%.0f".format(Locale.ROOT, value); else -> "%.1f".format(Locale.ROOT, value) }

    private fun table(rows: List<List<String>>): String {
        val wide = rows.first().indices.map { column -> rows.maxOf { it[column].length } }
        return rows.joinToString("") { row -> row.mapIndexed { at, cell -> if (at == row.lastIndex) cell else if (at in 1..2 && row.size > 4 || at == 1) cell.padStart(wide[at]) else cell.padEnd(wide[at]) }.joinToString("  ").trimEnd() + "\n" }
    }

    /** One look, and whether something in it is a fault. */
    fun one(facts: Map<String, Double>): Pair<String, Boolean> {
        var fault = false
        val rows = Limit.order(facts).map { fact ->
            val limit = Limit.of(fact)
            val broken = limit.broken(facts.getValue(fact)).also { fault = fault || it }
            listOf(fact, number(facts[fact]), limit.unit, (if (broken) "$FAULT, " else "") + bound(limit) + limit.what)
        }
        return table(listOf(listOf("what", "value", "", "")) + rows) to fault
    }

    private fun bound(limit: Limit) = limit.run { most?.let { "at most ${number(it)} ($why): " } ?: least?.let { "at least ${number(it)} ($why): " } ?: "" }

    /** Two looks. True if something is worse, or a fault in the later one. */
    fun two(before: Map<String, Double>, after: Map<String, Double>): Pair<String, Boolean> {
        var worse = false
        val rows = Limit.order(before + after).map { fact ->
            val limit = Limit.of(fact)
            val (a, b) = before[fact] to after[fact]
            val change = if (a == null || b == null) null else b - a
            val counts = change != null && a != null && abs(change) >= max(limit.step, abs(a) / 10) && change != 0.0
            val word = when {
                b != null && limit.broken(b) -> FAULT
                change == null -> "only one of them"
                !counts -> "same"
                limit.better == Limit.Better.NEITHER -> "another"
                (change < 0) == (limit.better == Limit.Better.LESS) -> "better"
                else -> "WORSE"
            }
            worse = worse || word == FAULT || word == "WORSE"
            listOf(fact, number(a), number(b), limit.unit, word, bound(limit) + limit.what)
        }
        return table(listOf(listOf("what", "before", "after", "", "", "")) + rows) to worse
    }
}
