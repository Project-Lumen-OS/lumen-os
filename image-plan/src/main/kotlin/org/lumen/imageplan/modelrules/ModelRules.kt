// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.modelrules

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.imageplan.profile.ModelMenus
import org.lumen.models.Model
import org.lumen.models.Models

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
internal class ModelRules(private val described: Models, private val read: (String) -> String?, private val list: (String) -> List<String>, private val firmware: AppFirmware) {
    fun faults(): List<String> {
        val folders = RuleFiles(read, list)
        val models = described.built
        val plans = models.mapNotNull { model -> described.plan(model)?.let { model to it } }
        if (plans.isEmpty()) throw RuleBroken("no model has a plan")
        val menus = ModelMenus(read)
        val image = ImageRules(folders)
        val services = ServiceRules(folders)
        val keys = KeyRules(folders)
        val stock = StockRules(folders, menus, firmware)
        val questions = plans.flatMap { (model, plan) -> listOf({ image.faults(model, plan) }, { services.faults(plan) }, { keys.faults(model, plan) }) } + models.map { model -> { stock.faults(model) } } + { services.unused() } + { stock.unused(described.all) } + { stock.unanswered(described.all) }
        return questions.flatMap { question -> try { question() } catch (wrong: IllegalArgumentException) { listOf(wrong.message ?: "$wrong") } }.distinct()
    }
}

/** The files of the checkout, and the one of a model that lies in its own folder or in the nearest of its families. */
internal class RuleFiles(private val read: (String) -> String?, private val list: (String) -> List<String>) {
    private val texts = HashMap<String, String?>()
    fun text(name: String): String? = texts.getOrPut(name) { read(name) }
    fun need(name: String): String = text(name) ?: throw RuleBroken("$name: no such file")

    /** The files of the folder [name] below [folder]. */
    fun all(folder: String, name: String): List<String> = list("$folder/$name").sorted().map { "$folder/$name/$it" }

    /** The rows of a table without its notes. Whoever asks one that is too short for a cell is told its line. */
    fun rows(name: String): List<List<String>> = need(name).lines().withIndex().filter { (_, line) -> line.isNotBlank() && !line.startsWith("#") }.map { (index, line) -> Cells("$name:${index + 1}", line.split('\t')) }

    private class Cells(private val at: String, private val of: List<String>) : AbstractList<String>() {
        override val size: Int get() = of.size
        override fun get(index: Int): String = of.getOrNull(index) ?: throw RuleBroken("$at: the row has ${of.size} cells, and the cell ${index + 1} is needed")
    }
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
    val read = Models.reader(root)
    val faults = try {
        val models = Models(Models.folders(root), read)
        ModelRules(models, read, list, AppFirmware.Compiled).faults().also { println("MODEL RULES ${models.all.size} models, ${it.size} problems") }
    } catch (refused: IllegalArgumentException) { listOf(refused.message ?: "$refused") }
    faults.forEach { System.err.println("MODEL RULES $it") }
    if (faults.isNotEmpty()) exitProcess(1)
}
