// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.modelrules

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.imageplan.profile.ModelMenus
import org.lumen.imageplan.profile.ModelTree
import org.lumen.imageplan.profile.TreeModel

/** A file of the checkout that a rule cannot read. */
internal class RuleBroken(problem: String) : IllegalArgumentException(problem)

/**
 * What has to hold for every model, whichever recipe and menu it has. A new model is asked from its first day, because no rule has a list of models.
 *
 * * [ImageRules] about the plan of its image: what a plan forgets, so that nothing in the finished image can show it,
 * * [ServiceRules] about the services of its init files,
 * * [KeyRules] about the layouts of the remotes, as the image has them in the end,
 * * [StockRules] about its menu and its profile, against what somebody has read in its stock, and that it says of every row why it is not there.
 *
 * [described] are all models, also those that the project does not take. [read] gives a file of the checkout and [list] the names in one of its folders.
 */
internal class ModelRules(private val described: List<TreeModel>, private val read: (String) -> String?, private val list: (String) -> List<String>, private val firmware: AppFirmware) {
    fun faults(): List<String> {
        val folders = RuleFiles(read, list)
        val models = described.filter { it[TreeModel.DEVICE, "image"] != "none" }
        val plans = models.mapNotNull { model -> folders.text("image-plan/layer/plans/${model.id}.tsv")?.let { model to PlanFile(model.id, it) } }
        if (plans.isEmpty()) throw RuleBroken("no model has a plan")
        val menus = ModelMenus(read)
        val image = ImageRules(folders)
        val services = ServiceRules(folders)
        val keys = KeyRules(folders)
        val stock = StockRules(folders, menus, firmware)
        val questions = plans.flatMap { (model, plan) -> listOf({ image.faults(model, plan) }, { services.faults(plan) }, { keys.faults(model, plan) }) } + models.map { model -> { stock.faults(model) } } + { services.unused() } + { stock.unused(described) } + { stock.unanswered(described) }
        return questions.flatMap { question -> try { question() } catch (wrong: IllegalArgumentException) { listOf(wrong.message ?: "$wrong") } }.distinct()
    }
}

/** The files of the checkout, and the one of a model that lies in its own folder or in the nearest of its families. */
internal class RuleFiles(private val read: (String) -> String?, private val list: (String) -> List<String>) {
    private val texts = HashMap<String, String?>()
    fun text(name: String): String? = texts.getOrPut(name) { read(name) }
    fun need(name: String): String = text(name) ?: throw RuleBroken("$name: no such file")

    fun folders(model: TreeModel): List<String> = listOf(model.own.path) + model.families.map { it.path }
    fun nearest(model: TreeModel, name: String): String? = folders(model).map { "$it/$name" }.firstOrNull { text(it) != null }
    /** The files of the folder [name] below [folder]. */
    fun all(folder: String, name: String): List<String> = list("$folder/$name").sorted().map { "$folder/$name/$it" }

    /** The rows of a table without its notes. */
    fun rows(name: String): List<List<String>> = need(name).lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
}

/** The plan of an image in layer/plans, row by row. */
internal class PlanFile(val model: String, text: String) {
    class Row(private val cells: List<String>) {
        val operation get() = cells[0]
        val by get() = cells[1]
        val path get() = cells[2].trim('/')
        /** The files of this tree and of the build that the row takes. */
        val sources: List<String> get() = cells[3].split(',').filter { it != "-" }
        val value get() = cells[4]
        /** Operation, by, path and source, as they stand in a recipe. */
        val first: List<String> get() = cells.take(4)
    }

    private val lines = text.lines()
    val flags: Set<String> = lines.filter { it.startsWith("flag\t") }.map { it.substringAfter('\t') }.toSet()
    val rows: List<Row> = lines.drop(lines.indexOfFirst { it.startsWith(HEAD) } + 1).filter { it.isNotEmpty() }.map { Row(it.split('\t')) }.also { if (it.isEmpty() || lines.none { line -> line.startsWith(HEAD) }) throw RuleBroken("image-plan/layer/plans/$model.tsv: no plan") }
    /** Each file of this tree that the image gets, by its place there. What the build makes or fetches is none. */
    val files: Map<String, String> = rows.filter { it.operation == "file" }.associate { it.path to it.sources.single() }.filterValues { !it.startsWith("made/") && !it.startsWith("inputs/") }
    /** The init files of this tree that the image gets, and what a row puts behind one of them. */
    val inits: List<String> = rows.filter { it.operation in setOf("file", "append") && it.path.endsWith(".rc") }.flatMap { it.sources }.filter { !it.startsWith("made/") && !it.startsWith("inputs/") }.distinct()
    fun edited(by: String): Boolean = rows.any { it.operation == "edit" && it.by == by }

    private companion object { const val HEAD = "operation\tby\tpath\t" }
}

/** What the class of the app that knows the firmwares of the AIDL interface says about a model code on a stock version. */
internal interface AppFirmware {
    /** The hash that the app expects, null if it knows none. */
    fun hash(code: String, stock: String): String?
    /** Whether it offers a row of the menu. */
    fun offered(row: String, code: String, stock: String): Boolean

    /** The classes of lumen-hal, which the task has compiled. */
    object Compiled : AppFirmware {
        private val rule = Class.forName("org.lumen.hal.GmpfModel").getMethod("ruleOf", String::class.java)
        private val hash = Class.forName("org.lumen.hal.HashRule").getMethod("hashOn", String::class.java)
        private val offered = Class.forName("org.lumen.hal.GmpfFirmware").getMethod("offered", String::class.java, String::class.java, String::class.java)
        override fun hash(code: String, stock: String) = hash.invoke(rule.invoke(null, code), stock) as String?
        override fun offered(row: String, code: String, stock: String) = offered.invoke(null, row, code, stock) as Boolean
    }
}

/** Argument: the checkout. */
fun main(args: Array<String>) {
    require(args.size == 1) { "BLOCKED: a checkout" }
    val root = Path.of(args[0]).toRealPath()
    val list = { name: String -> root.resolve(name).let { folder -> if (Files.isDirectory(folder, NOFOLLOW_LINKS)) Files.list(folder).use { all -> all.map { "${it.fileName}" }.toList() } else emptyList() } }
    val read = ModelTree.reader(root)
    val faults = try {
        val models = ModelTree(read).models(ModelTree.folders(root))
        ModelRules(models, read, list, AppFirmware.Compiled).faults().also { println("MODEL RULES ${models.size} models, ${it.size} problems") }
    } catch (refused: IllegalArgumentException) { listOf(refused.message ?: "$refused") }
    faults.forEach { System.err.println("MODEL RULES $it") }
    if (faults.isNotEmpty()) exitProcess(1)
}
