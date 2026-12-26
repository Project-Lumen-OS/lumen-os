// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.apprules

import org.lumen.imageplan.appsource.HalClasses
import org.lumen.models.Hal
import org.lumen.models.Table

/**
 * The calls of an app that talks to the HIDL HAL. Its transport takes only a HidlCode, and those are the constants of the class HalCodes, which is made of the [list] and of the numbers that the firmware
 * has for the names in it. So the list is what has to be asked, and that the class in the app is the one that it makes for the firmwares of the model.
 */
internal class HidlCalls(private val tree: AppTree, private val list: Table) {
    fun faults(hal: Hal): List<String> = sameClass(hal) + list.rows.mapNotNull { row -> HalClasses.values(row)?.let(Values::fault)?.let { "${row.at}: ${row["name"]} $it" } } + forbidden(hal)

    private fun sameClass(hal: Hal): List<String> {
        val name = checkNotNull(tree.named("HalCodes.java"))
        return if (tree.text(name) == HalClasses.hidl(list, hal)) emptyList()
            else listOf("${tree.origins[name]} is not the class that ${list.name} makes for ${hal.firmwares.joinToString(" ") { it.name }}. Run ./gradlew generateHalCodes, or take it in the recipe with gen hal-codes")
    }

    private fun forbidden(hal: Hal): List<String> {
        val lists = hal.tables.mapNotNull { it.banned }.ifEmpty { return listOf("nobody has said which calls no app may send: ${hal.tables.first().folder} has no banned.tsv") }
        return lists.flatMap { it.rows }.filter { stop -> stop.list("interfaces").let { own -> own.isEmpty() || hal.firmwares.any { it.codes in own } } }.flatMap { stop ->
            val name = Regex(stop["method"].split('*').joinToString(".*") { Regex.escape(it) }, if ('*' in stop["method"]) setOf(RegexOption.IGNORE_CASE) else emptySet())
            list.rows.filter { it["service"] == stop["service"] && name.matches(it["method"]) }.map { "${it.at}: ${it["name"]}, ${it["service"]} ${it["method"]}, is banned, see ${stop.at}: ${stop["why"]}" }
        }
    }
}
