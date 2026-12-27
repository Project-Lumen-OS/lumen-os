// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.apprules

import org.lumen.imageplan.appsource.HalClasses
import org.lumen.models.Hal
import org.lumen.models.HalTable
import org.lumen.models.Table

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

    private val place = checkNotNull(tree.named(LIST))
    private val sources = HashMap<String, JavaSource>()
    private fun source(name: String) = sources.getOrPut(name) { tree.source(name) }

    val calls: List<Call>
    /** Each constant of GmpfFirmware with the hashes of its interfaces. Empty for an app whose calls are the same everywhere. */
    private val firmwares: Map<String, Set<String>>
    private val hashes: Map<String, String> = tree.java.filter { it.endsWith("/GmpfHash.java") }.flatMap { name -> hash.findAll(source(name).text).map { it.groupValues[1] to it.groupValues[2] } }.toMap()

    init {
        val services = source("${place.substringBeforeLast('/')}/GmpfIface.java").constants("GmpfIface").associate { constant -> "GmpfIface.${constant.name}" to checkNotNull(JavaSource.quoted(constant.arguments.first())).substringAfterLast('.').removePrefix("I") }
        calls = source(place).constants("GmpfCall").map { constant ->
            fun refuse(what: String): Nothing = throw RuleRefused("${constant.at}: ${constant.name} $what")
            val words = constant.arguments
            if (words.size !in 3..5) refuse("is not an interface, a number, the stock name, the values and the firmwares")
            Call(constant.name, if (words[0] == "null") null else services[words[0]] ?: refuse("names no interface of GmpfIface: ${words[0]}"), JavaSource.number(words[1]) ?: refuse("has the code ${words[1]}, and that is no number"),
                JavaSource.quoted(words[2]) ?: refuse("has no stock name"), words.getOrNull(3)?.let(JavaSource::quoted), words.getOrNull(4)?.takeIf { it != "null" }?.removePrefix("GmpfFirmware."), constant.at)
        }
        firmwares = if (calls.all { it.firmware == null }) emptyMap() else source(FIRMWARES).constants("GmpfFirmware").associate { constant ->
            constant.name to constant.arguments.filter { it.startsWith("GmpfHash.") }.map { hashes[it.removePrefix("GmpfHash.")] ?: throw RuleRefused("${constant.at}: ${constant.name} names no hash of GmpfHash: $it") }.toSet()
        }
    }

    /** What is wrong with the calls and the [list] that they are made of, for the firmwares of [hal]. */
    fun faults(list: Table, hal: Hal): List<String> = calls.flatMap { stock(it, hal) } + reviewed(list) + forbidden(list, hal)

    /** Whether the code of [call] is the call that it says it is, on each firmware that gets it. */
    private fun stock(call: Call, hal: Hal): List<String> {
        if (call.service == null) return if (questions[call.method] == call.code) emptyList() else listOf("$call has no interface, and that is only for ${questions.keys.joinToString(" and ")}")
        val on = call.firmware?.let { firmwares[it] ?: return listOf("$call names no firmwares of GmpfFirmware: $it") }
        val found = hal.firmwares.filter { on == null || it.answer in on }.map { firmware -> firmware to hal.call(call.service, call.code, firmware) }
        val other = found.filter { (_, method) -> method?.name != call.method }
        if (other.isNotEmpty()) return other.map { (firmware, method) -> "$call is ${method?.name ?: "no call"} on ${firmware.name}" }
        val lines = found.mapNotNull { it.second }.distinctBy(HalTable.Method::at)
        return lines.drop(1).map { "$call is not the same in ${lines.first().at} and ${it.at}, so it may not be sent" }
    }

    /** The calls of the app are the lines of the list, with the values and the firmwares. */
    private fun reviewed(list: Table): List<String> {
        val problems = mutableListOf<String>()
        val rows = list.rows.associateBy { row -> Triple(row.said("service"), JavaSource.number(row["code"]) ?: row.refuse("${row["code"]} is no code"), row["method"]) }
        for (call in calls) {
            val row = rows[call.key] ?: run { problems += "$call is not in ${list.name}, so nobody has allowed it"; null } ?: continue
            val values = HalClasses.values(row)
            call.values?.let(Values::fault)?.let { problems += "$call $it" }
            if (values != call.values) problems += "$call may have ${call.values?.let { "the values $it" } ?: "any values"}, and ${row.at} allows ${values ?: "any"}"
            if (row.said("firmware") != call.firmware) problems += "$call is for ${call.firmware?.let { "the firmwares $it" } ?: "every firmware"}, and ${row.at} says ${row.said("firmware") ?: "every one"}"
        }
        return problems + (rows - calls.map { it.key }.toSet()).values.map { "${it.at}: the app has no call ${it["service"]} ${it["code"]} ${it["method"]}. Run ./gradlew generateHalCodes" }
    }

    /** No call is one that nobody may send. A line of the list can lift the ban for this app, with the reason, and only for values that are written down. */
    private fun forbidden(list: Table, hal: Hal): List<String> {
        val banned = hal.tables.mapNotNull { it.banned }.ifEmpty { return listOf("nobody has said which calls no app may send: ${hal.tables.first().folder} has no banned.tsv") }.flatMap { it.rows }
        val stops = banned.filter { it["state"] == BANNED || it["state"] == "REVIEW" }
        val lifted = list.rows.filter { it.said("ban") != null }.associateBy { it["service"] to it["code"] }
        val used = mutableSetOf<Table.Row>()
        val problems = calls.flatMap { call -> stops.mapNotNull { stop ->
            if (stop["service"] != call.service || stop["code"] != "${call.code}" && stop["method"] != call.method) return@mapNotNull null
            // The tables of its firmwares have shown that the number is this call there. The ban is about the call that others have at it.
            if (call.firmware != null && stop["code"] == "${call.code}" && stop["method"] != call.method) return@mapNotNull null
            val exception = lifted[stop["service"] to stop["code"]]?.takeIf { stop["state"] == BANNED && stop["code"] == "${call.code}" && stop["method"] == call.method && call.values != null }
            if (exception != null) { used += exception; null } else "$call is ${if (stop["state"] == BANNED) "banned" else "not reviewed yet"}, see ${stop.at}"
        } }
        return problems + (lifted.values - used).map { "${it.at}: ${it["name"]} lifts a ban, and there is none that needs it, or its values are not written down" }
    }

    /** The answers that the guard of the app takes on [model]: those that the table of the models has for it, or in an app for one line of projectors the rule that its transport names. */
    fun accepted(model: String): Set<String> {
        val own = if (tree.has(MODELS)) row.findAll(source(MODELS).text).firstOrNull { it.groupValues[1] == model }?.groupValues?.get(2) else null
        if (own != null) return hex.findAll(own).map { it.value }.toSet()
        val rules = rule.findAll(source(HASHES).code).associate { found -> found.groupValues[1] to found.groupValues[2].split(',').mapNotNull { hashes[it.trim()] }.toSet() }
        return tree.java.filter { it != HASHES && "GmpfHash." in tree.text(it) }.flatMap { name -> named.findAll(source(name).code).flatMap { rules[it.groupValues[1]].orEmpty() } }.toSet()
    }

    companion object {
        const val LIST = "GmpfCall.java"
        private const val FIRMWARES = "src/org/lumen/hal/GmpfFirmware.java"
        private const val HASHES = "src/org/lumen/hal/GmpfHash.java"
        private const val MODELS = "src/org/lumen/hal/GmpfModels.java"
        private const val BANNED = "BANNED"
        private val questions = mapOf("getInterfaceVersion" to 0x00FFFFFF, "getInterfaceHash" to 0x00FFFFFE)
        private val hash = Regex("\\bstatic\\s+final\\s+String\\s+(\\w+)\\s*=\\s*\"([0-9a-f]{40})\"")
        /** A model with the rule for the answers of its firmwares, `new GmpfModel("g0111", "G0111", new HashRule("...", ...), ...)`. */
        private val row = Regex("\\bnew\\s+GmpfModel\\(\"(\\w+)\",\\s*\"\\w+\",\\s*new\\s+HashRule\\(([^)]*)\\)")
        private val hex = Regex("\\b[0-9a-f]{40}\\b")
        private val named = Regex("\\bGmpfHash\\.(\\w+)\\b")
        private val rule = Regex("\\bHashRule\\s+(\\w+)\\s*=\\s*new\\s+HashRule\\(([^)]*)\\)")
    }
}
