// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.generate.hal

import org.lumen.generate.Refused

/** One call to a vendor HAL. [code] is its number as the table writes it, [values] what its arguments may be in the grammar of org.lumen.hal.ArgSpec. */
data class Call(val service: String, val name: String, val code: String, val method: String, val args: String, val kind: String, val apps: List<String>, val source: String, val values: String?) {
    val row: String get() = (listOf(service, name, code, method, args, kind, apps.joinToString(","), source) + listOfNotNull(values)).joinToString("\t")
}

/** A generated class: [app] sends the calls in it. */
class HalClass(val app: String, val path: String, val public: Boolean)

/** The calls of a stock firmware: the interface [proxy] of the table [file]. */
data class StockLine(val service: String, val file: String, val proxy: String)

/**
 * A table hal/codes.tsv in the folder of a model or a family, with every code that the apps of its projectors send, one named constant for each row:
 *
 *     java     APP  PATH  [public]        the class of APP, for its own package or for all of them
 *     stock    SERVICE  TABLE  [PROXY]    the code table of the stock that the rows are held to, * for every service of AIDL
 *     variant  SUFFIX  TABLE  [PROXY]     an older firmware with other numbers: the call NAME_SUFFIX has the one of it
 *     SERVICE  NAME  CODE  METHOD  ARGS  KIND  APPS  SOURCE  [VALUES]
 *
 * The rules of the packages (./gradlew :image-plan:appRules) hold every row to these tables, so nothing is asked twice here.
 */
class CodesTable(val name: String, text: String) {
    private val lines = text.lines().withIndex().filter { (_, line) -> line.isNotEmpty() && !line.startsWith("#") }.map { (index, line) -> "$name:${index + 1}" to line.split('\t') }

    val classes = words("java") { it.size == 3 && "/src/" in it[1] && it[1].endsWith(".java") && it[2] in setOf("", "public") }.map { (app, path, public) -> HalClass(app, path, public.isNotEmpty()) }
    val stock = words("stock") { it.size == 3 }.map { (service, file, proxy) -> StockLine(service, file, proxy) }
    val variants = words("variant") { it.size == 3 && variant.matches(it[0]) }.map { it[0] }
    val calls = lines.filter { it.second[0] !in KINDS }.map { (at, cells) ->
        if (cells.size != 8 && !(cells.size == 9 && cells[0] in HIDL && cells[8].isNotEmpty())) throw Refused("$at: a call has 8 cells, and one of HIDL can have its values behind them")
        if (!number.matches(cells[2])) throw Refused("$at: ${cells[2]} is no code")
        Call(cells[0], cells[1], cells[2], cells[3], cells[4], cells[5], cells[6].split(','), cells[7], cells.getOrNull(8))
    }

    /** The cells of the lines [kind], with an empty one for the last word if it is not said. */
    private fun words(kind: String, sound: (List<String>) -> Boolean): List<List<String>> = lines.filter { it.second[0] == kind }.map { (at, cells) ->
        cells.drop(1).let { if (it.size == 2) it + "" else it }.also { if (!sound(it)) throw Refused("$at: cannot read the line $kind") }
    }

    companion object {
        /** The services whose calls have a type of their own, HidlCode, so that nothing else can be given to the transport. */
        val HIDL = setOf("IGmpf", "IGmpf2", BASE)
        /** The questions that every HIDL interface answers. */
        const val BASE = "IBase"
        private val KINDS = setOf("java", "stock", "variant")
        private val variant = Regex("V\\d+")
        private val number = Regex("0x[0-9a-fA-F]+|\\d+")
    }
}
