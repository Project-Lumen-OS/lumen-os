// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import com.google.gson.JsonObject
import org.lumen.imageplan.flag
import org.lumen.imageplan.tables
import org.lumen.imageplan.text
import org.lumen.imageplan.texts


/** What one row of a list offers with one of its builds: the version, where it starts, and where it can then be installed for good. */
data class RowOffer(val channel: String, val version: String, val starts: List<String>, val installs: List<String>) {
    companion object {
        /** What [row] offers, none for a projector that is not in the list. */
        fun of(row: JsonObject?): List<RowOffer> {
            val open = row?.tables("stock").orEmpty().filter { it.flag("install") }.map { it.text("version") }
            return row?.tables("builds").orEmpty().map { build ->
                val stocks = build.texts("stock")
                RowOffer(build.text("channel"), build.text("version"), stocks, if (build.flag("install")) stocks.filter { it in open } else emptyList())
            }
        }
    }
}

/** What a list of Lumen OS Live says in other words than another one, for a person who has to agree to it. */
object ListChanges {
    /** A line for each projector about which [was] and [now] differ. */
    fun of(was: JsonObject, now: JsonObject): List<String> {
        val (old, new) = rows(was) to rows(now)
        return (old.keys + new.keys).sorted().mapNotNull { code -> row(old[code], new[code]).takeIf { it.isNotEmpty() }?.let { "$code: ${it.joinToString(", ")}" } } +
            (was.keySet() + now.keySet()).filter { it != "models" && it != "serial" && was[it] != now[it] }.map { "$it of the list itself is another one" }
    }

    /** What has changed for one projector, nothing if both rows say the same. */
    fun row(was: JsonObject?, now: JsonObject?): List<String> {
        if (was == now) return emptyList()
        if (now == null) return listOf("is gone")
        val (old, new) = RowOffer.of(was) to RowOffer.of(now)
        val said = mutableListOf<String>()
        if (was == null) said += "is new"
        for (channel in (old + new).map { it.channel }.distinct()) {
            val (before, after) = listOf(old, new).map { all -> all.singleOrNull { it.channel == channel }?.version }
            if (before != after) said += when (null) { before -> "$channel $after"; after -> "no $channel any more, it was $before"; else -> "$channel $after in place of $before" }
        }
        fun stocks(more: String, less: String, of: (RowOffer) -> List<String>) {
            val (before, after) = listOf(old, new).map { all -> all.flatMap(of).distinct() }
            (after - before.toSet()).let { if (it.isNotEmpty()) said += "$more ${it.joinToString(" ")}" }
            (before - after.toSet()).let { if (it.isNotEmpty()) said += "$less ${it.joinToString(" ")}" }
        }
        stocks("starts on", "starts no more on", RowOffer::starts)
        stocks("can be installed for good on", "can be installed for good no more on", RowOffer::installs)
        if (was != null) {
            val other = (was.keySet() + now.keySet()).filter { it != "builds" && it != "stock" && was[it] != now[it] }
            if (other.isNotEmpty()) said += "other words about ${other.joinToString(" ")}"
            if (said.isEmpty()) said += "other facts about the same builds"
        }
        return said
    }

    /** The projectors of a [list] by their codes. */
    fun rows(list: JsonObject): Map<String, JsonObject> = list.tables("models").associateBy { it.text("model") }
}
