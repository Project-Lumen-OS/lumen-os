// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.apprules

/**
 * The calls of an app that talks to the HIDL HAL. Its transport takes only a HidlCode, and those are the constants of the class HalCodes, made from the table of the model.
 * So the table is what has to be asked, and that the class in the app is the one of this table.
 */
internal class HidlCalls(private val tree: AppTree, private val list: Table) {
    private class Call(val row: Table.Row, val number: Int, val variant: String?) {
        val service = row[0]
        val name = row[1]
        val method = row[3]
        val values = row[8].ifEmpty { null }
        override fun toString() = "${row.at}: $name, $service $number $method,"
    }

    private val words = list.rows.filter { it[0] in setOf("java", "stock", "variant") }
    /** Each other firmware of the model, by the end that the names of its calls have. */
    private val variants = words.filter { it[0] == "variant" }.map { it[1] }
    private val calls = (list.rows - words.toSet()).map { row -> Call(row, JavaSource.number(row[2]) ?: throw RuleRefused("${row.at}: ${row[2]} is no code"), variants.firstOrNull { row[1].endsWith("_$it") }) }

    fun faults(facts: HalFacts, table: (String) -> Table): List<String> = sameClass() + stock(table) + forbidden(facts, table)

    /** The class of the app has exactly the calls of the table, with the same numbers and values. */
    private fun sameClass(): List<String> {
        val name = tree.named("HalCodes.java") ?: return listOf("${tree.key}: it talks to a HIDL HAL and has no class HalCodes")
        val from = tree.origins.getValue(name)
        if (words.none { it[0] == "java" && it[2] == from }) return listOf("${tree.key}: its HalCodes is $from, and ${list.name} makes another class")
        val source = tree.source(name)
        val made = constant.findAll(source.text).associate { it.groupValues[1] to listOf(it.groupValues[2], it.groupValues[3], it.groupValues[4]) }
        val wanted = calls.associate { call -> call.name to listOf(call.row[2], call.method, (if (call.variant == null) call.values else calls.first { it.name == call.name.removeSuffix("_${call.variant}") }.values)?.let { "\"$it\"" } ?: "null") }
        return (made.keys + wanted.keys).filter { made[it] != wanted[it] }.sorted().map { "$from: $it is not the one of ${list.name}. Run vendors/xgimi/tools/hal/gen_codes.py --write" }
    }

    /** Every number is the call that it says it is, in the code table of its firmware. */
    private fun stock(table: (String) -> Table): List<String> {
        val problems = mutableListOf<String>()
        val read = HashMap<Pair<String, String>, Map<Int, String>>()
        /** The stock names of the interface [proxy] by their numbers. */
        fun names(file: String, proxy: String) = read.getOrPut(file to proxy) { table(file).rows.filter { it[0] == proxy }.associate { row -> row[1].toInt() to row[2].removePrefix("_hidl_").substringBefore('(') } }
        for (call in calls) {
            call.values?.let(Values::fault)?.let { problems += "$call $it" }
            if (call.service == BASE) { if (base[call.number] != call.method) problems += "$call is no question that every HIDL interface answers"; continue }
            val tables = words.filter { if (call.variant == null) it[0] == "stock" && it[1] == call.service else it[0] == "variant" && it[1] == call.variant }
            if (tables.isEmpty()) problems += "$call has no line stock with a code table"
            for (word in tables) names(word[2], word[3])[call.number].let { if (it != call.method) problems += "$call is ${it ?: "no call"} in ${word[2]}" }
        }
        // A call of the newest firmware that an older one has too needs its number there, else it would be refused on that one.
        for (word in words.filter { it[0] == "variant" }) {
            val there = names(word[2], word[3]).values.toSet()
            for (call in calls) if (call.variant == null && call.service in proxies && proxies[call.service] == word[3] && call.method in there && calls.none { it.name == "${call.name}_${word[1]}" }) problems += "$call has no number of the firmware ${word[1]}, and ${word[2]} has the call"
        }
        return problems
    }

    private fun forbidden(facts: HalFacts, table: (String) -> Table): List<String> {
        val banned = table(facts.banned ?: return listOf("${tree.key}: the model says no hal_banned"))
        return banned.rows.flatMap { stop ->
            val name = Regex(stop[1].split('*').joinToString(".*") { Regex.escape(it) }, if ('*' in stop[1]) setOf(RegexOption.IGNORE_CASE) else emptySet())
            calls.filter { it.service == stop[0] && name.matches(it.method) }.map { "$it is banned, see ${stop.at}: ${stop[2]}" }
        }
    }

    private companion object {
        const val BASE = "IBase"
        val proxies = mapOf("IGmpf" to "BpHwGmpf", "IGmpf2" to "BpHwGmpf2")
        val base = mapOf(0x0f485348 to "getHashChain")
        val constant = Regex("(?m)^ *(?:public )?static final HidlCode (\\w+) = new HidlCode\\((\\w+), \"(\\w+)\", (null|\"[^\"]*\")\\);")
    }
}
