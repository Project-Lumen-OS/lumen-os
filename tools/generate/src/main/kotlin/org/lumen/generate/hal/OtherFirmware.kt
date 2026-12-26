// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.generate.hal

import org.lumen.generate.LICENCE
import org.lumen.generate.Refused
import org.lumen.generate.Tree
import org.lumen.imageplan.ProjectorMenu
import org.lumen.models.Json

/**
 * The calls of an app on a firmware that numbers them in another way. The projectors with the HIDL interface gmpf send the same calls, and a build of the vendor may give every one of them another
 * number (the IGmpf2 of the RS 20 has 312 or 330 methods, that of the Z9X 333). So nobody writes a number: a method has the one that the code table of the firmware gives to its name.
 * The file hal/codes.from says what is made beside it, tab separated:
 *
 *     calls  TABLE                    the table of the calls, that of the Z9X
 *     stock  SERVICE  TABLE  PROXY    a code table of this firmware. With several for one service a method has the same number in all of them
 *     java   APP  PATH                the class HalCodes
 *     own    SERVICE  NAME  METHOD  ARGS  KIND  OP  EVIDENCE  VALUES    a call that only this model has. OP is its GmpfOp in the map.
 *                                     VALUES is the word client for a struct, which the typed method of the client checks alone
 *     map    SOURCE  COPY             the class OpCodes (GmpfOp to the constant), without the methods that are not there
 *     menu   LAYER  PARENT            the layer of the menu above PARENT. A row that needs a method which is not there (needs.tsv) is off in it
 *
 * A method that is not there is left out and named at the end of the table: GmpfCodes.has() says no, and nothing is ever sent. One with other arguments needs a person.
 */
internal class OtherFirmware(private val tree: Tree, private val spec: String) {
    private val lines = tree.text(spec).lines().withIndex().filter { (_, line) -> line.isNotEmpty() && !line.startsWith("#") }.map { (index, line) -> line.split('\t').also { if (it.size != SIZES[it[0]]) throw Refused("$spec:${index + 1}: cannot read \"$line\"") } }
    private fun said(word: String) = lines.filter { it[0] == word }.map { it.drop(1) }
    private fun one(word: String) = said(word).singleOrNull() ?: throw Refused("$spec: one line $word is needed")

    private val reference = one("calls").single().let { CodesTable(it, tree.text(it)) }
    private val from = reference.name
    private val sender = reference.classes.singleOrNull()?.app ?: throw Refused("$from: one class is needed to follow it")
    private val app = one("java")[0]
    private val stock = said("stock").map { (service, file, proxy) -> StockLine(service, file, proxy) }
    private val own = said("own").map { (service, name, method, args, kind, _, why, values) -> Call(service, name, "", method, args, kind, listOf(app), why, values.takeUnless { it == CLIENT }) }
    /** The GmpfOp of each own call. */
    private val ops = said("own").map { it[5] to it[1] }

    private val calls = mutableListOf<Call>()
    private val absent = mutableListOf<Call>()

    init {
        val problems = mutableListOf<String>()
        val was = reference.stock.associate { it.service to methods(it) }
        val now = stock.groupBy({ it.service }, ::methods)
        /** The number of [call] in every table of this firmware, null if none has the method. */
        fun code(call: Call): Int? {
            val found = now[call.service]?.map { it[call.method] } ?: listOf(null).also { problems += "${call.name}: no line stock for ${call.service}" }
            if (found.map { it?.code }.distinct().size > 1) problems += "${call.name}: ${call.method} has the numbers ${found.map { it?.code }.joinToString(", ")} in the tables of this one. It needs two tables"
            found.firstOrNull { it != null && it.args != (was[call.service]?.get(call.method)?.args ?: it.args) }?.let { problems += "${call.name}: ${call.method} takes (${it.args}), and that of $from other ones: a changed call needs a person" }
            return found.first()?.code
        }
        fun source(call: Call) = "stock ${stock.filter { it.service == call.service }.joinToString(" + ") { it.file }} by name"
        for (call in reference.calls) {
            if (call.service == CodesTable.BASE) { calls += call; continue }
            if (was[call.service]?.get(call.method)?.code != call.code.toIntOrNull()) problems += "${call.name}: ${call.code} is not the number of ${call.method} in the stock of $from"
            val code = code(call)
            if (code == null) absent += call
            else calls += call.copy(code = "$code", apps = call.apps.map { if (it == sender) app else it }, source = "${source(call)} ($from ${call.code})")
        }
        for (call in own) {
            if (reference.calls.any { it.name == call.name }) problems += "${call.name}: $from has it, so it is no own call"
            val code = code(call)
            if (code == null) problems += "${call.name}: no table of this firmware has ${call.method}"
            calls += call.copy(code = "$code", source = "${source(call)}; ${call.source}")
        }
        if (problems.isNotEmpty()) throw Refused(problems.distinct().joinToString("\n") { "$spec: $it" })
    }

    fun files(): Map<String, String> = mapOf(spec.removeSuffix("from") + "tsv" to table()) + said("map").associate { (source, copy) -> copy to map(source) } + said("menu").associate { (layer, parent) -> layer to menu(parent) }

    private fun table(): String = (listOf(
        "# GENERATED by ./gradlew generateHalCodes from $spec: do not edit. The rows of $from with each",
        "# code taken BY METHOD NAME from the stock tables below; methods this model lacks are listed as absent.",
        (listOf("java") + one("java")).joinToString("\t")) + stock.map { "stock\t${it.service}\t${it.file}\t${it.proxy}" } +
        "# interface\tNAME\tcode\tmethod\targs\tkind\tapps\tsource\tvalues" + calls.map { it.row } + absent.map { "# absent\t${it.service}\t${it.name}\t${it.method}\t($from ${it.code})" }).joinToString("") { "$it\n" }

    /** The class [source] without the rows of the methods that are not there, and with the own calls behind the last row of their interface. */
    private fun map(source: String): String {
        class Row(val before: String, val name: String)
        val names = calls.map { it.name }.toSet()
        val gone = absent.map { it.name }.toSet()
        val out = mutableListOf("// $LICENCE", "// GENERATED by ./gradlew generateHalCodes from $source and $spec: do not edit.")
        var rows = mutableListOf<Row>()
        for (line in tree.text(source).lines().drop(1)) {
            val (before, name, end) = put.matchEntire(line)?.destructured ?: run { out += line; null } ?: continue
            if (name !in names && name !in gone) throw Refused("$source names $name, and $from has no such call")
            if (name !in gone) rows += Row(before, name)
            if (end.isEmpty()) continue
            // the last row of a map
            val of = rows.lastOrNull() ?: throw Refused("$source: a map of $spec would be empty")
            for ((op, call) in ops) if (call.substringBefore('_') == of.name.substringBefore('_')) rows += Row("${of.before.takeWhile { it == ' ' }}.put($op, HalCodes.", call)
            out += rows.mapIndexed { index, row -> "${row.before}${row.name})${if (index == rows.lastIndex) ";" else ""}" }
            rows = mutableListOf()
        }
        return out.joinToString("\n")
    }

    private fun menu(parent: String): String {
        val shown = ProjectorMenu.rows(parent) { tree.text(it).encodeToByteArray() }.on
        val off = linkedMapOf<String, String>()
        for (row in tree.text(NEEDS).lines().filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.split('\t') }) {
            val (name, service, methods, why) = row.takeIf { it.size == 4 && it[2].isNotBlank() } ?: throw Refused("$NEEDS: \"${row.joinToString(" ")}\" is no menu row, interface, methods and evidence")
            val missing = methods.split(' ').filter { method -> absent.any { it.service == service && it.method == method } }
            if (missing.isNotEmpty() && name in shown) off[name] = "the stock HAL has no $service ${missing.joinToString(" / ")} ($spec; $why)"
        }
        fun quoted(text: String) = Json.Text(text).line()
        val note = "GENERATED by ./gradlew generateHalCodes from $spec and $NEEDS: the rows this firmware's HAL cannot serve, off."
        return "{\n  \"include\": ${quoted(parent)},\n  \"note\": ${quoted(note)}" + (if (off.isEmpty()) "" else off.entries.joinToString(",\n", ",\n  \"off\": {\n", "\n  }") { (row, why) -> "    ${quoted(row)}: ${quoted(why)}" }) + "\n}\n"
    }

    private class Method(val code: Int, val args: String)

    private fun methods(line: StockLine): Map<String, Method> {
        val found = HashMap<String, Method>()
        for (row in tree.text(line.file).lines().filter { it.isNotEmpty() && !it.startsWith("#") }) {
            val (proxy, code, method, args) = stockRow.matchEntire(row)?.destructured ?: throw Refused("${line.file}: cannot read \"$row\"")
            if (proxy == line.proxy && found.put(method, Method(code.toInt(), args)) != null) throw Refused("${line.file}: $proxy $method is there twice")
        }
        return found.ifEmpty { throw Refused("${line.file}: no row of ${line.proxy}") }
    }

    private companion object {
        const val NEEDS = "vendors/xgimi/hal-tables/gmpf-hidl/needs.tsv"
        const val CLIENT = "client"
        val SIZES = mapOf("calls" to 2, "stock" to 4, "java" to 3, "own" to 9, "map" to 3, "menu" to 3)
        val put = Regex("( *\\.put\\(\\w+, HalCodes\\.)(\\w+)\\)(;?)")
        val stockRow = Regex("(\\w+)\t(\\d+)\t_hidl_(\\w+)\\((.*)\\)")
        operator fun <T> List<T>.component6() = this[5]
        operator fun <T> List<T>.component7() = this[6]
        operator fun <T> List<T>.component8() = this[7]
    }
}
