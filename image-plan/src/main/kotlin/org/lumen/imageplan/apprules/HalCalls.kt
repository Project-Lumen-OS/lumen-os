// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.apprules

import org.lumen.imageplan.appsource.HalClasses
import org.lumen.models.Hal
import org.lumen.models.Model
import org.lumen.models.Table

/**
 * An app sends a projector only what somebody has reviewed. A wrong number there is another call of the vendor: it moves a motor, writes the calibration or resets the unit. An app reaches a HAL through
 * one class of ours alone, and that class takes only the calls of a typed list, `calls.tsv` beside the sources of the adapter. Here the finished sources are compared with that list, and the list with what
 * is known of the firmwares of every model that has the app. [text] gives a file of the checkout.
 */
internal class HalCalls(private val trees: List<AppTree>, private val model: (String) -> Model, private val text: (String) -> String?) {
    /** The transports of an app. More than one is right only where each leads to another HAL and has its own list with a test. */
    private fun transports(tree: AppTree): Map<String, Kind> = of(tree).also { if (it.size > 1 && it.values.any { kind -> kind != Kind.OWN_TEST }) throw RuleRefused("${tree.key}: ${it.keys.joinToString(" and ")}, an app has one way to a HAL") }

    fun faults(): List<String> = trees.flatMap { Bypass(it, transports(it)).faults() } + trees.flatMap { tree ->
        val kind = transports(tree).values.firstOrNull()
        // The app of JMGO has its lists beside it, and tests of their own compare them with the tables of the stock.
        if (kind == null || kind == Kind.OWN_TEST) return@flatMap emptyList()
        val list = list(tree, if (kind == Kind.HIDL) HIDL else AidlCalls.LIST)
        // The models of one app often have the same firmwares.
        tree.models.groupBy { id -> model(id).hal?.run { firmwares.map { it.name } to tables.map { it.folder } } }.flatMap { (known, models) ->
            val who = "${tree.key} of ${models.joinToString(" ")}"
            val hal = model(models.first()).hal
            if (known == null || hal == null) listOf("$who: ${tree.app} talks to the vendor HAL, and nothing is known of it: the model names no hal_tables")
            else (if (kind == Kind.HIDL) HidlCalls(tree, list).faults(hal) else AidlCalls(tree).run { faults(list, hal) + models.flatMap { answers(this, it, hal) } }).map { "$who: $it" }
        }
    }

    /** The list that the class [file] of the app is made of. */
    private fun list(tree: AppTree, file: String): Table {
        val origin = tree.origins.getValue(tree.named(file) ?: throw RuleRefused("${tree.key}: it talks to a vendor HAL and has no class $file with its calls"))
        // A class that the assembler has made is from the list itself.
        val name = if (origin.endsWith("/${HalClasses.LIST}")) origin else HalClasses.list(origin)
        return Table.read(name, text(name) ?: throw RuleRefused("${tree.key}: $origin has the calls of the app, and there is no list $name beside its sources"))
    }

    /** The guard of the app opens for the answers of the firmwares that the list was compared with, and for no other one. */
    private fun answers(calls: AidlCalls, model: String, hal: Hal): List<String> {
        val (known, accepted) = hal.firmwares.map { it.answer }.toSet() to calls.accepted(model)
        return if (known == accepted) emptyList() else listOf("$model: the app opens for the answers ${accepted.sorted()}, and those of the firmwares of the model are ${known.sorted()}")
    }

    internal enum class Kind { AIDL, HIDL, OWN_TEST }

    companion object {
        private const val HIDL = "HalCodes.java"

        /** The classes of ours that send something to a HAL. */
        val transports = mapOf("org/lumen/hal/AidlTransport" to Kind.AIDL, "org/lumen/projector/hal/HidlCaller" to Kind.HIDL, "org/lumen/jmgo/shark/SharkHidl" to Kind.OWN_TEST,
            "org/lumen/jmgo/tv/TvBinder" to Kind.OWN_TEST)

        /**
         * The classes that stand between Android and a service that Android itself asks, and give on what both say, each with the beginning of the names of that one interface. They are no way to the HAL of
         * the projector: every other name in them is refused, and so is everybody else who does the same.
         */
        val relays = mapOf("org/lumen/rf3d/AidlLink" to "android.hardware.bluetooth.")

        /** Whether [text] is the name of an interface or of a service, and not of the one that the relay is there for. */
        fun strange(text: String, relay: String): Boolean = service.matches(text) && !text.startsWith(relay)
        private val service = Regex("[a-z][\\w@-]*(?:\\.[\\w@:-]+){2,}(?:/\\w+)?")

        fun of(tree: AppTree): Map<String, Kind> = transports.filterKeys { tree.has("src/$it.java") }
    }
}

/** The ways around the [transports] of an app: the binders and parcels of their kind of HAL, and for an AIDL one also reflection and the lookup of a service. */
internal class Bypass(private val tree: AppTree, transports: Map<String, HalCalls.Kind>) {
    private val sent = transports.keys.associateTo(linkedMapOf()) { "src/$it.java" to 0 }
    private val own = sent.keys.joinToString(" or ")
    private val ways = when (transports.values.firstOrNull()) { HalCalls.Kind.AIDL -> hidl + aidl; HalCalls.Kind.HIDL -> hidl; else -> emptyMap() }

    fun faults(): List<String> {
        val problems = mutableListOf<String>()
        for (name in tree.java) {
            val text = tree.text(name)
            val source by lazy(LazyThreadSafetyMode.NONE) { JavaSource(name, text) }
            val relay = relays[name]
            if (SEND in text && relay == null) source.uses(send).let { if (name in sent) sent[name] = it.size else problems += it.map { at -> "$at: it sends a transaction itself. Only ${own.ifEmpty { "an app with a transport" }} does" } }
            if (name in sent) continue
            for ((word, use) in ways) if (word in text && !allowed(word, name)) problems += source.uses(use).map { "$it: $word, which leads around $own" }
            if (relay != null) problems += source.quotes().filter { HalCalls.strange(it.second, relay) }.map { (at, other) -> "$at: \"$other\", and this class stands before $relay* alone" }
        }
        for ((name, times) in sent) if (times != 1) problems += "$name: it sends at $times places, and it has to be one"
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
        "Parcel" -> name in clients || name in relays
        "HwBinder", "HwParcel" -> sent.keys.any { it.substringBeforeLast('/') == name.substringBeforeLast('/') }
        "IBinder" -> name in tokens || name in relays
        "ServiceManager" -> name in relays
        else -> false
    }

    private companion object {
        const val SEND = "transact"
        val relays = HalCalls.relays.mapKeys { "src/${it.key}.java" }
        val send = Regex("(?:\\.|::)\\s*transact\\b")
        val hidl = listOf("HwBinder", "HwParcel").associateWith { Regex("\\b$it\\b") }
        val aidl = listOf("IBinder", "Parcel", "BinderProxy", "ServiceManager").associateWith { Regex("\\b$it\\b") } +
            listOf("getMethod", "getDeclaredMethod").associateWith { Regex("\\b$it\\s*\\(") } + ("forName" to Regex("\\bClass\\s*\\.\\s*forName\\s*\\(")) + ("invoke" to Regex("\\.\\s*invoke\\s*\\("))
        val tokens = listOf("core/android/Bundles", "core/android/CoreDeaths", "core/android/ModuleRuns", "moduleapi/CoreClient", "moduleapi/ModuleService").map { "src/org/lumen/$it.java" }.toSet()
    }
}
