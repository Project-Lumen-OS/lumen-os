// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import org.junit.jupiter.api.Test

/** Which package every app of every model gets, by a table that is changed here. What a finished package is held to is a case of PackInputsTest. */
class AppPackagesTest {
    private val planner = Here.teaching
    private val text = java.nio.file.Files.readString(Here.teachingCheckout.resolve(PACKAGES))

    @Test fun assigned() {
        val rows = AppRows.parse(PACKAGES, text)
        val lacks = mutableListOf<String>()
        val assigned = AppAssignment(planner, rows) { model, _ -> lacks += model.id }
        val planned = planner.registry.planned()
        check(lacks.isEmpty() && assigned.strangers.isEmpty() && assigned.models.keys == planned.map { it.id }.toSet())
        for (model in planned) assigned.models.getValue(model.id).run {
            check(producers.zip(layout.required).all { (key, app) -> rows.row(key).run { this.app == app && model.id in models } } && layout.required.none { it in model.apps.test }) { model.id }
        }
        // A package goes where the table says, so every model with a package of its own has another list.
        check(assigned.models.values.map { it.producers }.distinct().size > planned.size / 2)
        // Two models can have the same apps in the same places and still be two models.
        check(listOf("g0171", "twin000").map { AppLayout.resolve(planner, it) }.let { (one, other) -> one.entries == other.entries && one.identity != other.identity })
    }

    @Test fun table() {
        fun row(key: String, change: (String) -> String) = text.lines().joinToString("\n") { if (it.startsWith("$key\t")) change(it) else it }.also { check(it != text) }
        fun refused(reason: String, table: String) = runCatching { AppRows.parse(PACKAGES, table) }.exceptionOrNull().let { check(it is IllegalArgumentException && it.message == reason) { "$reason: $it" } }
        refused("g0082 gets TvInput and TvInputHb as LumenTvInput", row("TvInputHb") { it.replace("hb000", "g0082,hb000") })
        refused("a package is there twice", text + text.lines().dropLast(1).last() + "\n")
        refused("packages.tsv line 2: no version code", row("DsuInstall") { it.replaceFirst("\t1\t", "\tx\t") })
        refused("packages.tsv line 2: 6 cells are needed", row("DsuInstall") { it.substringBeforeLast('\t') })
        // What one model lacks is said about that model, and the others have their packages.
        val lacks = mutableListOf<String>()
        val assigned = AppAssignment(planner, AppRows.parse(PACKAGES, row("Home") { it.replace("eye000,", "") })) { model, failure -> lacks += "${model.id} ${failure.message}" }
        check(lacks == listOf("eye000 there is no package of LumenHome for eye000") && "g0082" in assigned.models && "eye000" !in assigned.models) { "$lacks" }
        check(AppAssignment(planner, AppRows.parse(PACKAGES, row("Home") { it.replace("g0082", "g0082,g9999") })) { _, _ -> }.strangers == setOf("g9999"))
    }
}
