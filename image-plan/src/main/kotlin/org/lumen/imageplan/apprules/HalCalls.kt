// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.apprules

import org.lumen.imageplan.profile.TreeModel

/**
 * An app sends a projector only what somebody has reviewed. A wrong number there is another call of the vendor: it moves a motor, writes the calibration or resets the unit. An
 * app reaches a HAL through one class of ours alone, that class takes only the calls of a typed list, and here the list is compared with the tables of every model that has the app.
 */
internal class HalCalls(private val trees: List<AppTree>, private val model: (String) -> TreeModel, private val table: (String) -> Table) {
    private fun transport(tree: AppTree): String? = transports.keys.filter { tree.has("src/$it.java") }.let { if (it.size > 1) throw RuleRefused("${tree.key}: ${it.joinToString(" and ")}, an app has one way to a HAL") else it.firstOrNull() }

    /** With [every] tree of the images here an app that a model names has to be among them. */
    fun faults(every: Boolean): List<String> {
        val problems = mutableListOf<String>()
        for (tree in trees) problems += transport(tree).let { Bypass(tree, it, transports[it]) }.faults()
        val facts = trees.flatMap { it.models }.distinct().associateWith { HalFacts.of(model(it)) }
        for (tree in trees) {
            val kind = transports[transport(tree) ?: continue]
            // The app of JMGO has its list beside it, and a test of its own compares that with the tables of the stock.
            if (kind == Kind.OWN_TEST) continue
            val asked = tree.models.groupBy { facts.getValue(it) }
            for ((fact, models) in asked) {
                val who = "${tree.key} of ${models.joinToString(" ")}"
                val list = fact.calls[tree.app]
                if (list == null) { problems += "$who: ${tree.app} talks to the vendor HAL, and hal_calls of the model names no list of its calls"; continue }
                problems += (if (kind == Kind.HIDL) HidlCalls(tree, table(list)).faults(fact, table) else AidlCalls(tree).run { faults(fact, table) + models.flatMap { hashes(this, it, fact) } }).map { "$who: $it" }
            }
        }
        if (every) for ((model, fact) in facts) for (app in fact.calls.keys) if (trees.none { it.app == app && model in it.models && transport(it) != null }) problems += "$model: hal_calls names $app, and no such app of its image talks to a HAL"
        return problems
    }

    /** The guard of the app opens on the firmwares whose code tables the list was compared with, and on no other one. */
    private fun hashes(calls: AidlCalls, model: String, facts: HalFacts): List<String> {
        val tables = facts.codes.map { AidlCalls.Codes(table(it)) }
        val known = tables.mapNotNull { it.hash }.toSet()
        val accepted = calls.accepted(model)
        return if (accepted == null || tables.any { it.hash == null } || known == accepted) emptyList()
            else listOf("$model: the app opens on ${accepted.sorted()}, and the code tables of the model are of ${known.sorted()}")
    }

    internal enum class Kind { AIDL, HIDL, OWN_TEST }

    companion object {
        /** The classes of ours that send something to a HAL. */
        val transports = mapOf("org/lumen/hal/AidlTransport" to Kind.AIDL, "org/lumen/projector/hal/HidlCaller" to Kind.HIDL, "org/lumen/jmgo/shark/SharkHidl" to Kind.OWN_TEST)
    }
}

/** The ways around the transport: the binders and parcels of its [kind] of HAL, and for an AIDL one also reflection and the lookup of a service. */
internal class Bypass(private val tree: AppTree, transport: String?, kind: HalCalls.Kind?) {
    private val own = transport?.let { "src/$it.java" }
    private val ways = when (kind) { HalCalls.Kind.AIDL -> hidl + aidl; HalCalls.Kind.HIDL -> hidl; else -> emptyMap() }

    fun faults(): List<String> {
        val problems = mutableListOf<String>()
        var sent = 0
        for (name in tree.java) {
            val text = tree.text(name)
            val source by lazy(LazyThreadSafetyMode.NONE) { JavaSource(name, text) }
            if (SEND in text) source.uses(send).let { if (name == own) sent += it.size else problems += it.map { at -> "$at: it sends a transaction itself. Only ${own ?: "an app with a transport"} does" } }
            if (name == own) continue
            for ((word, use) in ways) if (word in text && !allowed(word, name)) problems += source.uses(use).map { "$it: $word, which leads around $own" }
        }
        if (own != null && sent != 1) problems += "$own: it sends at $sent places, and it has to be one"
        return problems.map { "${tree.key}: $it" }
    }

    /** The client writes the arguments and reads the answers, and so do the clients of the optional parts, which extend it, beside it or by its import. */
    private val clients: Set<String> by lazy {
        val texts = tree.java.associateWith(tree::text)
        val found = texts.filterValues { Regex("\\bextends\\s+AidlTransport\\s*<").containsMatchIn(it) }.keys.toMutableSet()
        do {
            val parents = found.map { Parent(it) }
        } while (found.addAll(texts.filter { (name, text) -> parents.any { it.of(name, text) } }.keys))
        found
    }

    private class Parent(file: String) {
        private val folder = file.substringBeforeLast('/')
        private val import = "\nimport ${file.removePrefix("src/").removeSuffix(".java").replace('/', '.')};\n"
        private val extends = Regex("\\bclass\\s+\\w+\\s+extends\\s+${file.substringAfterLast('/').removeSuffix(".java")}\\b")
        fun of(name: String, text: String) = (name.substringBeforeLast('/') == folder || import in text) && extends.containsMatchIn(text)
    }

    /** The classes beside the HIDL transport are its callbacks and requests, and the sessions of the modules hold a token of the process. */
    private fun allowed(word: String, name: String): Boolean = when (word) {
        "Parcel" -> name in clients
        "HwBinder", "HwParcel" -> name.substringBeforeLast('/') == checkNotNull(own).substringBeforeLast('/')
        "IBinder" -> name in tokens
        else -> false
    }

    private companion object {
        const val SEND = "transact"
        val send = Regex("(?:\\.|::)\\s*transact\\b")
        val hidl = listOf("HwBinder", "HwParcel").associateWith { Regex("\\b$it\\b") }
        val aidl = listOf("IBinder", "Parcel", "BinderProxy", "ServiceManager").associateWith { Regex("\\b$it\\b") } +
            listOf("getMethod", "getDeclaredMethod").associateWith { Regex("\\b$it\\s*\\(") } + ("forName" to Regex("\\bClass\\s*\\.\\s*forName\\s*\\(")) + ("invoke" to Regex("\\.\\s*invoke\\s*\\("))
        val tokens = listOf("core/android/Bundles", "core/android/CoreDeaths", "core/android/ModuleRuns", "moduleapi/CoreClient", "moduleapi/ModuleService").map { "src/org/lumen/$it.java" }.toSet()
    }
}
