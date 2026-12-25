// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.apprules

/**
 * The calls of an app that talks to a stable AIDL HAL. All it can send are the constants of its enum GmpfCall: the transport takes nothing else, holds the arguments to their
 * values and refuses a call on a firmware that is not one of the call. So the list is all that has to be asked.
 */
internal class AidlCalls(private val tree: AppTree) {
    /** [service] is null for the two questions that every interface answers. [firmware] is the constant of GmpfFirmware, null for a call that every firmware of the model has. */
    class Call(val name: String, val service: String?, val code: Int, val method: String, val values: String?, val firmware: String?, val at: String) {
        val key = Triple(service, code, method)
        override fun toString() = "$at: $name, ${service ?: "-"} $code $method,"
    }

    private val list = checkNotNull(tree.named(LIST))
    private val beside = list.substringBeforeLast('/')
    private val sources = HashMap<String, JavaSource>()
    private fun source(name: String) = sources.getOrPut(name) { tree.source(name) }
    private fun numbers(name: String) = number.findAll(source(name).code).associate { it.groupValues[1] to checkNotNull(JavaSource.number(it.groupValues[2])) }

    val calls: List<Call>
    /** Each constant of GmpfFirmware with the hashes of its interfaces. Empty for an app whose calls are the same everywhere. */
    private val firmwares: Map<String, Set<String>>
    private val hashes: Map<String, String> = tree.java.filter { it.endsWith("/GmpfHash.java") }.flatMap { name -> hash.findAll(source(name).text).map { it.groupValues[1] to it.groupValues[2] } }.toMap()

    init {
        val codes = numbers("$beside/HalCodes.java")
        val services = source("$beside/GmpfIface.java").constants("GmpfIface").associate { constant -> "GmpfIface.${constant.name}" to checkNotNull(JavaSource.quoted(constant.arguments.first())).substringAfterLast('.').removePrefix("I") }
        calls = source(list).constants("GmpfCall").map { constant ->
            fun refuse(what: String): Nothing = throw RuleRefused("${constant.at}: ${constant.name} $what")
            val words = constant.arguments
            if (words.size !in 3..5) refuse("is not an interface, a code of HalCodes, the stock name, the values and the firmwares")
            Call(constant.name, if (words[0] == "null") null else services[words[0]] ?: refuse("names no interface of GmpfIface: ${words[0]}"), codes[words[1].removePrefix("HalCodes.")] ?: refuse("has the code ${words[1]}, and that is no constant of HalCodes"),
                JavaSource.quoted(words[2]) ?: refuse("has no stock name"), words.getOrNull(3)?.let(JavaSource::quoted), words.getOrNull(4)?.takeIf { it != "null" }?.removePrefix("GmpfFirmware."), constant.at)
        }
        firmwares = if (calls.all { it.firmware == null }) emptyMap() else source(FIRMWARES).constants("GmpfFirmware").associate { constant ->
            constant.name to constant.arguments.filter { it.startsWith("GmpfHash.") }.map { hashes[it.removePrefix("GmpfHash.")] ?: throw RuleRefused("${constant.at}: ${constant.name} names no hash of GmpfHash: $it") }.toSet()
        }
    }

    /** What is wrong for a model with these [facts]. [table] gives a table of the checkout. */
    fun faults(facts: HalFacts, table: (String) -> Table): List<String> {
        val problems = mutableListOf<String>()
        val own = facts.codes.map { Codes(table(it)) }
        val beside = facts.beside.map { Codes(table(it)) }
        for ((service, tables) in (own.take(1) + beside).flatMap { codes -> codes.services.map { it to codes.table.name } }.groupBy({ it.first }) { it.second }) if (tables.size > 1) problems += "$service is in ${tables.joinToString(" and ")}"
        for (call in calls) problems += tables(call, beside.firstOrNull { call.service in it.services }?.let(::listOf) ?: own)
        problems += reviewed(table(facts.calls.getValue(tree.app)))
        problems += forbidden(facts, table)
        return problems
    }

    /** Whether the code of [call] is the call that it says it is, on each firmware that gets it. */
    private fun tables(call: Call, tables: List<Codes>): List<String> {
        if (call.service == null) return if (questions[call.method] == call.code) emptyList() else listOf("$call has no interface, and that is only for ${questions.keys.joinToString(" and ")}")
        val asked = if (call.firmware == null) tables else {
            val on = firmwares[call.firmware] ?: return listOf("$call names no firmwares of GmpfFirmware: ${call.firmware}")
            tables.firstOrNull { it.hash == null }?.let { return listOf("${it.table.name}: it says no hash of its interface, and ${call.name} asks for one") }
            tables.filter { it.hash in on }
        }
        val rows = asked.map { it to it.rows[call.service to call.code] }
        val other = rows.filter { (_, row) -> row?.get(2) != call.method }
        if (other.isNotEmpty()) return other.map { (codes, row) -> "$call is ${row?.get(2) ?: "no call"} in ${codes.table.name}" }
        val first = rows.firstOrNull()?.second ?: return emptyList()
        return rows.filter { (_, row) -> row!!.cells != first.cells }.map { (_, row) -> "$call is not the same in ${first.at} and ${row!!.at}, so it may not be sent" }
    }

    /** The list of the app and the reviewed one are the same, with the values and the firmwares. */
    private fun reviewed(allowed: Table): List<String> {
        val problems = mutableListOf<String>()
        val rows = allowed.rows.associateBy { row -> Triple(row[0].takeIf { it != "-" }, JavaSource.number(row[1]) ?: throw RuleRefused("${row.at}: ${row[1]} is no code"), row[2]) }
        for (call in calls) {
            val row = rows[call.key] ?: run { problems += "$call is not in ${allowed.name}, so nobody has allowed it"; null } ?: continue
            val values = row.column(VALUES)
            call.values?.let(Values::fault)?.let { problems += "$call $it" }
            if (values != call.values) problems += "$call may have ${call.values?.let { "the values $it" } ?: "any values"}, and ${row.at} allows ${values ?: "any"}"
            if (row.column(FIRMWARE) != call.firmware) problems += "$call is for ${call.firmware?.let { "the firmwares $it" } ?: "every firmware"}, and ${row.at} says ${row.column(FIRMWARE) ?: "every one"}"
        }
        return problems + (rows - calls.map { it.key }.toSet()).values.map { "${it.at}: the app has no call ${it[0]} ${it[1]} ${it[2]}. The list has to be exact" }
    }

    private fun forbidden(facts: HalFacts, table: (String) -> Table): List<String> {
        val banned = table(facts.banned ?: return listOf("${tree.key}: the model says no hal_banned"))
        val stops = banned.rows.filter { it[4] == "BANNED" || it[4] == "REVIEW" }
        val problems = mutableListOf<String>()
        val used = mutableSetOf<Table.Row>()
        val exceptions = facts.unbanned[tree.app]?.let(table)?.rows.orEmpty()
        for (row in exceptions) {
            val at = "${row.at}: ${row[1]} ${row[2]} ${row[3]}"
            if (row[0] != tree.app) problems += "$at is for ${row[0]}, and this is the list of ${tree.app}"
            if (row.column(VALUES) == null) problems += "$at has no values. An exception needs them"
            if (stops.none { it[4] == "BANNED" && it.cells.take(3) == row.cells.subList(1, 4) }) problems += "$at is not banned in ${banned.name}"
        }
        for (call in calls) for (stop in stops) {
            if (stop[0] != call.service || stop[1] != "${call.code}" && stop[2] != call.method) continue
            // The tables of its firmwares have shown that the number is this call there. The ban is about the call that others have at it.
            if (call.firmware != null && stop[1] == "${call.code}" && stop[2] != call.method) continue
            val exception = exceptions.firstOrNull { row -> stop[4] == "BANNED" && row.cells.subList(1, 4) == stop.cells.take(3) && stop.cells.take(3) == listOf(call.service, "${call.code}", call.method) && row[0] == tree.app && row.column(VALUES) == call.values }
            if (exception == null) problems += "$call is ${if (stop[4] == "BANNED") "banned" else "not reviewed yet"}, see ${stop.at}" else used += exception
        }
        return problems + (exceptions - used).filter { it[0] == tree.app }.map { "${it.at}: the app has no such call with these values. The list has to be exact" }
    }

    /** Which rule of GmpfHash the models of the app have, by their code: the hashes that the transport accepts there. Null for an app with one rule for all. */
    fun accepted(model: String): Set<String>? {
        if (!tree.has(MODELS)) return null
        val rules = rule.findAll(source(HASHES).code).associate { found -> found.groupValues[1] to found.groupValues[2].split(',').mapNotNull { hashes[it.trim()] }.toSet() }
        return rules[row.findAll(source(MODELS).text).firstOrNull { it.groupValues[1] == model }?.groupValues?.get(2)].orEmpty()
    }

    /** The code table of one firmware. */
    class Codes(val table: Table) {
        val rows = table.rows.associateBy { it[0] to JavaSource.number(it[1]) }
        val services = table.rows.map { it[0] }.toSet()
        /** The hash of the interface, which the notes at its head name. */
        val hash: String? = table.notes.firstNotNullOfOrNull { word.find(it)?.value }
    }

    companion object {
        const val LIST = "GmpfCall.java"
        private const val FIRMWARES = "src/org/lumen/hal/GmpfFirmware.java"
        private const val HASHES = "src/org/lumen/hal/GmpfHash.java"
        private const val MODELS = "src/org/lumen/hal/GmpfModels.java"
        private const val VALUES = "args"
        private const val FIRMWARE = "fw"
        private val questions = mapOf("getInterfaceVersion" to 0x00FFFFFF, "getInterfaceHash" to 0x00FFFFFE)
        private val word = Regex("\\b[0-9a-f]{40}\\b")
        private val number = Regex("\\bstatic\\s+final\\s+int\\s+(\\w+)\\s*=\\s*(0x[0-9a-fA-F]+|\\d+)\\s*;")
        private val hash = Regex("\\bstatic\\s+final\\s+String\\s+(\\w+)\\s*=\\s*\"([0-9a-f]{40})\"")
        private val row = Regex("\\bnew\\s+GmpfModel\\(\"(\\w+)\",\\s*\"\\w+\",\\s*GmpfHash\\.(\\w+),")
        private val rule = Regex("\\bHashRule\\s+(\\w+)\\s*=\\s*new\\s+HashRule\\(([^)]*)\\)")

        /** The cell `name:...` between the signature and the reason. */
        private fun Table.Row.column(name: String): String? = cells.drop(4).dropLast(1).firstOrNull { it.startsWith("$name:") }?.substringAfter(':')
    }
}
