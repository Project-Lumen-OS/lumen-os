// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.imageplan.ProjectorMenu
import org.lumen.imageplan.PyText
import org.lumen.imageplan.Verdict
import org.lumen.imageplan.appsource.Checkout
import org.lumen.imageplan.appsource.ModelFolders
import org.lumen.imageplan.appsource.Part
import org.lumen.imageplan.appsource.Recipes

/** Whether a model has a function. */
internal enum class Cell {
    YES,
    /** On some stock versions of the model alone. */ ON,
    /** Its stock or its hardware has no such thing. */ NO,
    /** It could be there, and Lumen lacks the code or a look at a unit. */ ADAPTER,
    /** Nobody has read the stock. */ UNREAD,
    /** The files say nothing about it: neither the function nor a reason. The rules of the models refuse such a row of the menu. */ OPEN;

    val word get() = if (this == OPEN) "?" else name.lowercase()
}

/**
 * Every function by every model, out of the files that the images are made of: the menu with the reasons for what is off, the parts of the Projector, the apps, the
 * capabilities and the decisions about a release. It is an answer and no table that anybody keeps. [parts] are the modules and features of the Projector of a model, and
 * [offered] says whether the firmware of a model has the calls behind a row of the menu: row, model code, stock version.
 */
internal class FeatureMatrix(private val models: List<TreeModel>, private val menus: ModelMenus, private val parts: (TreeModel) -> Set<String>, private val offered: (String, String, String) -> Boolean) {
    /** [why] is the reason, or the stock versions of [Cell.ON]. */
    data class Said(val cell: Cell, val why: String = "") {
        val text get() = if (why.isEmpty()) cell.word else if (cell == Cell.ON) "${cell.word} $why" else "${cell.word}: $why"
    }

    class Row(val kind: String, val name: String, val said: Map<String, Said>)

    private fun stocks(model: TreeModel) = PyText.words(model.need(TreeModel.DEVICE, "vendor_firmware"))

    /** [on] are those of [all] that have it. */
    private fun some(all: List<String>, on: List<String>, none: String) = if (on.isEmpty()) Said(Cell.NO, none) else if (on.size == all.size) Said(Cell.YES) else Said(Cell.ON, on.joinToString(" "))

    private fun menu(model: TreeModel, row: String): Said {
        val rows = menus.of(model) ?: return Said(Cell.UNREAD, "no menu.json")
        if (row in rows.on) return stocks(model).let { all -> some(all, all.filter { stock -> model.codes.any { offered(row, it, stock) } }, "no stock version has its calls") }
        val off = rows.off[row] ?: return Said(Cell.OPEN)
        return Said(when (off.state) { ProjectorMenu.Off.ABSENT -> Cell.NO; ProjectorMenu.Off.ADAPTER -> Cell.ADAPTER; ProjectorMenu.Off.UNREAD -> Cell.UNREAD }, off.why)
    }

    private fun capability(model: TreeModel, one: Capability) = one.of(model).let { word -> if (one.has(model)) Said(Cell.YES, if (word == Cell.YES.word) "" else word) else Said(Cell.NO) }

    private fun release(model: TreeModel): Map<String, Said> {
        val policy = ReleasePolicy.of(model)
        val pairs = model.codes.flatMap { code -> stocks(model).map { "$code $it" } }
        // The code says something only where the model has more than one.
        fun which(on: List<String>, none: String) = some(pairs, pairs.filter(on::contains), none).let { if (model.codes.size == 1) it.copy(why = it.why.replace("${model.codes.single()} ", "")) else it }
        val engine = model.need(TreeModel.DEVICE, "ota_engine")
        return linkedMapOf("live" to which(policy.starts.map { "${it.code} ${it.stock}" }, "no start is recorded"),
            "install" to which(policy.install.filter { it.verdict == Verdict.LIVE }.map { "${it.code} ${it.stock}" }, "not open"),
            "updates" to if (engine == "none") Said(Cell.NO) else Said(Cell.YES, engine))
    }

    val rows: List<Row> by lazy {
        fun <T> table(kind: String, of: (TreeModel) -> Set<T>, name: (T) -> String): List<Row> = models.associateWith(of).let { sets ->
            sets.values.flatten().distinct().sortedBy(name).map { one -> Row(kind, name(one), models.associate { it.id to Said(if (one in sets.getValue(it)) Cell.YES else Cell.NO) }) }
        }
        val shown = models.mapNotNull(menus::of).flatMap { it.on + it.off.keys }.distinct().sorted()
        val releases = models.associateWith(::release)
        shown.map { row -> Row(MENU, row, models.associate { it.id to menu(it, row) }) } +
            table("projector", parts) { it } +
            table("app", { PyText.words(it.need(TreeModel.DEVICE, "apps")).toSet() }) { it } +
            Capability.entries.map { one -> Row("capability", one.key, models.associate { it.id to capability(it, one) }) } +
            releases.values.first().keys.map { what -> Row("release", what, models.associate { it.id to releases.getValue(it).getValue(what) }) }
    }

    /** One line for each function, with the reason in each cell. */
    fun table(): String = (listOf(listOf("kind", "function") + models.map { it.id }) + FACTS.map { (name, of) -> listOf("model", name) + models.map(of) } + rows.map { row -> listOf(row.kind, row.name) + models.map { row.said.getValue(it.id).text } })
        .joinToString("") { line -> line.joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') } + "\n" }

    /** For a reader: models that have the same in every line share a column, and lines that say yes everywhere are only counted. */
    fun page(): String {
        val columns = models.groupBy { model -> rows.map { it.said.getValue(model.id).run { cell to why.takeIf { cell == Cell.ON || cell == Cell.YES } } } }.values.toList()
        val text = StringBuilder("# What each projector has\n\nMade by `./gradlew :image-plan:featureMatrix` of the files that the images are made of. `features.tsv` beside it has every model and the reason in each cell.\n\n")
        text.append(MEANING).append("\n| column | models |\n| --- | --- |\n")
        // Nothing can be said about a row of a menu that nobody has written yet, so such a model counts there for one gap and not for one in each row.
        val blank = models.filter { menus.of(it) == null }.map { it.id }.toSet()
        fun of(row: Row) = if (row.kind == MENU) row.said - blank else row.said
        for (column in columns) text.append("| ${column.first().id} | ${column.joinToString(", ") { "${it.need(TreeModel.DEVICE, "name")} (${it.codes.joinToString(" ")})" }} |\n")
        for ((kind, all) in rows.groupBy { it.kind }) {
            val different = all.filter { row -> of(row).values.any { it.cell != Cell.YES || it.why.isNotEmpty() } }
            text.append("\n## $kind\n\n${all.size - different.size} of ${all.size} are on every model${if (kind == MENU && blank.isNotEmpty()) " that has a `menu.json`, and ${blank.joinToString(" ")} has none" else ""}. The others:\n\n")
            text.append("| function | ${columns.joinToString(" | ") { it.first().id }} |\n| --- |${" --- |".repeat(columns.size)}\n")
            for (row in different) text.append("| ${row.name} | ${columns.joinToString(" | ") { column -> row.said.getValue(column.first().id).let { if (it.cell == Cell.ON || it.cell == Cell.YES && it.why.isNotEmpty()) it.why else it.cell.word } }} |\n")
        }
        text.append("\n## What is missing\n\n")
        for ((cell, title) in listOf(Cell.ADAPTER to "Needs code or a look at a unit", Cell.UNREAD to "Nobody has read the stock", Cell.OPEN to "Neither the function nor a reason")) {
            val found = rows.flatMap { row -> of(row).entries.filter { it.value.cell == cell }.groupBy({ it.value.why }, { it.key }).map { (why, ids) -> Triple(row.name, ids, why) } }
            text.append("### $title: ${found.sumOf { it.second.size }}\n\n")
            for ((name, ids, why) in found) text.append("* `$name` on ${ids.joinToString(" ")}${if (why.isEmpty()) "" else ": $why"}\n")
            text.append('\n')
        }
        return text.toString().trimEnd() + "\n"
    }

    companion object {
        private val FACTS: List<Pair<String, (TreeModel) -> String>> = listOf<Pair<String, (TreeModel) -> String>>("name" to { it.need(TreeModel.DEVICE, "name") }, "codes" to { it.codes.joinToString(" ") }) +
            listOf("vendor_firmware", "vendor", "platform", "abi", "hal_family").map { key -> key to { model: TreeModel -> model.need(TreeModel.DEVICE, key) } }
        private val MEANING = """
            | cell | what it says |
            | --- | --- |
            | `yes`, a word | the model has it, in the way that the word says |
            | versions | on these stock versions alone |
            | `no` | its stock or its hardware has no such thing, or its image does not carry the part |
            | `adapter` | it could be there: the code is missing, or a look at a unit |
            | `unread` | nobody has read the files of its stock that would say it |
            | `?` | the files say nothing, and `modelRules` refuses that. Give the row to the model, or a reason in `off` of a layer of its menu |

        """.trimIndent()
        private const val PROJECTOR = "LumenProjector"
        private const val MENU = "menu"

        /** The modules and features of the Projector by the recipe of each model. */
        fun projectorParts(root: Path): (TreeModel) -> Set<String> {
            val checkout = Checkout(root, listOf("apps", "devices", "keys/public", "vendors"))
            val folders = ModelFolders(checkout)
            val recipes = Recipes(checkout, folders)
            return { model ->
                val path = folders.of(model.id).map { "$it/app/$PROJECTOR.layers" }.first(checkout::isFile)
                recipes.read(path, model.id).run { features.map { "feature $it" } + parts.filterIsInstance<Part.Module>().map { "module ${it.from.substringAfterLast('/')}" } }.toSet()
            }
        }

        /** The table of the firmwares is the one of the app, GmpfFirmware.java of lumen-hal, which the task has compiled. A model on another interface has none. */
        fun firmware(models: List<TreeModel>): (String, String, String) -> Boolean {
            val ask = Class.forName("org.lumen.hal.GmpfFirmware").getMethod("offered", String::class.java, String::class.java, String::class.java)
            val codes = models.filter { it[TreeModel.DEVICE, AppTables.GMPF_HASH] != null }.flatMap { it.codes }.toSet()
            return { row, code, stock -> code !in codes || ask.invoke(null, row, code, stock) as Boolean }
        }
    }
}

/** Arguments: the checkout and the directory for features.tsv and features.md. */
fun main(args: Array<String>) {
    require(args.size == 2) { "BLOCKED: a checkout and a directory" }
    val (root, out) = args.map { Path.of(it) }
    try {
        val models = ModelTables.of(root).models
        val matrix = FeatureMatrix(models, ModelMenus(ModelTree.reader(root)), FeatureMatrix.projectorParts(root), FeatureMatrix.firmware(models))
        Files.createDirectories(out)
        Files.writeString(out.resolve("features.tsv"), matrix.table())
        Files.writeString(out.resolve("features.md"), matrix.page())
        val cells = matrix.rows.flatMap { it.said.values }.groupingBy { it.cell }.eachCount()
        println("FEATURE MATRIX ${matrix.rows.size} functions, ${models.size} models: " + Cell.entries.joinToString(", ") { "${cells[it] ?: 0} ${it.word}" } + ". $out")
    } catch (refused: IllegalArgumentException) {
        System.err.println("FEATURE MATRIX ${refused.message}")
        exitProcess(1)
    }
}
