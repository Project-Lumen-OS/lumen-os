// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.isolation

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.imageplan.apprules.AppTree
import org.lumen.imageplan.appsource.Checkout
import org.lumen.imageplan.appsource.SourcesRefused
import org.lumen.imageplan.modelrules.PlanFile
import org.lumen.imageplan.profile.ModelTree
import org.lumen.imageplan.profile.TreeModel

/** What the image of a model is put together from: the assembled [packages] and the [plan] of its system layer. */
internal class ModelImage(val model: TreeModel, val packages: List<AppTree>, val plan: PlanFile) {
    val id get() = model.id
}

/** The kinds of things that not every image has. */
internal enum class Kind(val word: String) {
    CLASS("the class"), COMPONENT("the component"), RESOURCE("the resource"), SERVICE("the program"), KERNEL("the kernel module"), HAL("the vendor interface"), PACKAGE("the package"), BASE("the part of the base")
}

/** One such thing by its [name]. [part] is what it belongs to: a part of an app, a capability, a family of vendor interfaces. */
internal data class Item(val kind: Kind, val part: String, val name: String)

/** The place where an image has an item, and its size in bytes. */
internal class Found(val where: String, val size: Long)

/** One way to look at an image. [needs] is asked of the files of the model, with the reason, and [has] of the packages and the plan. Neither knows what the other one says. */
internal interface Side {
    fun needs(image: ModelImage): Map<Item, String>
    fun has(image: ModelImage): Map<Item, Found>
}

/**
 * Holds what the profile of each model needs against what its packages and its plan have, in both directions: nothing is missing, and nothing is there for another projector.
 *
 * * [AppParts]: the classes, components and resources of the optional parts of an app,
 * * [Sisters]: what only some of the models with one vendor interface have, and nobody says why,
 * * [SystemParts]: the programs that ask for a capability or serve one vendor interface, and the kernel module for the kernel of the stock,
 * * [VendorParts]: the adapter of the vendor interface and the table of its codes,
 * * [Packages]: the apps themselves,
 * * [BaseParts]: what the image keeps of its base and others do not,
 * * [Leftovers]: the texts and pictures that no app names.
 *
 * No side has a list of models. What the build of an app refuses by itself is asked here once more of the finished sources, so a fault in the build shows too.
 */
internal class Isolation(private val images: List<ModelImage>, private val sides: List<Side>) {
    /** [parts] are the things that not all images have, with their size here. */
    class Answer(val image: ModelImage, val faults: List<String>, val parts: Map<Pair<Kind, String>, Long>)

    fun answers(): List<Answer> {
        val seen = images.map { image ->
            val faults = mutableListOf<String>()
            val found = sides.flatMap { side ->
                val (needs, has) = side.needs(image) to side.has(image)
                for ((item, why) in needs - has.keys) faults += "${image.id}: ${item.kind.word} ${item.name} (${item.part}) is missing, and $why"
                for ((item, there) in has - needs.keys) faults += "${image.id}: ${item.kind.word} ${item.name} (${item.part}) is there from ${there.where}, and nothing in the files of the model asks for it"
                has.entries
            }
            // A part of an app has classes, components and resources. It is one part.
            Triple(image, faults, found.groupBy({ (item, _) -> (if (item.kind in ofApps) Kind.CLASS else item.kind) to item.part }) { it.value.size }.mapValues { it.value.sum() })
        }
        val everywhere = seen.map { it.third.keys }.reduceOrNull { all, own -> all intersect own }.orEmpty().takeIf { seen.size > 1 }.orEmpty()
        return seen.map { (image, faults, parts) -> Answer(image, faults, parts - everywhere) }
    }

    companion object {
        private val ofApps = setOf(Kind.CLASS, Kind.COMPONENT, Kind.RESOURCE)

        /** Everything out of the [checkout] at [root] and what assembleApps has left in [sources]. */
        fun of(root: Path, sources: Path): Isolation {
            val read = ModelTree.reader(root)
            val list = { name: String -> root.resolve(name).let { folder -> if (Files.isDirectory(folder, NOFOLLOW_LINKS)) Files.list(folder).use { all -> all.map { "${it.fileName}" }.sorted().toList() } else emptyList() } }
            val packages = AppTree.read(sources, emptySet())
            val images = ModelTree(read).models(ModelTree.folders(root)).mapNotNull { model ->
                read("image-plan/layer/plans/${model.id}.tsv")?.let { ModelImage(model, packages.filter { tree -> model.id in tree.models }, PlanFile(model.id, it)) }
            }
            if (images.isEmpty()) throw IllegalArgumentException("no model has a plan")
            val parts = AppParts(Checkout(root, listOf("apps", "devices", "vendors"), listOf("apps/sdk", "apps/third_party")), images)
            return Isolation(images, listOf(parts, Sisters(parts, images), SystemParts(read, list, images), VendorParts(list, images), Packages(), BaseParts(read), Leftovers(packages)))
        }
    }
}

/** The tables of the answers, for a person: which image a stock of a model gets on which base, and what in it is there for this model alone or for some of them. */
internal object IsolationTables {
    fun images(answers: List<Isolation.Answer>): String = table(listOf("model", "stock", "base", "image", "file system", "optional bytes"), answers.flatMap { answer ->
        val model = answer.image.model
        stocks(model).map { stock -> listOf(model.id, stock, base(model), image(model), model.need(TreeModel.DEVICE, "image_fs"), "${answer.parts.values.sum()}") }
    })

    fun parts(answers: List<Isolation.Answer>): String = table(listOf("model", "kind", "part", "bytes"), answers.flatMap { answer ->
        answer.parts.entries.sortedWith(compareBy({ it.key.first }, { it.key.second })).map { (part, size) -> listOf(answer.image.id, part.first.name.lowercase(), part.second, "$size") }
    })

    fun line(answer: Isolation.Answer): String = answer.image.model.let { model ->
        "ISOLATION ${model.id} ${stocks(model).joinToString(" ")} -> ${base(model)} -> ${image(model)}: " + answer.parts.entries.sortedByDescending { it.value }.joinToString(", ") { "${it.key.second} ${(it.value + 1023) / 1024}K" }.ifEmpty { "no optional part" }
    }

    private fun stocks(model: TreeModel) = model.need(TreeModel.DEVICE, "vendor_firmware").split(' ').filter { it.isNotEmpty() }
    private fun base(model: TreeModel) = model.need(TreeModel.IMAGE, "base")
    private fun image(model: TreeModel) = "images/${model.id}/system.img"
    private fun table(head: List<String>, rows: List<List<String>>) = (listOf(head) + rows).joinToString("") { it.joinToString("\t") + "\n" }
}

/** Arguments: the checkout, what assembleApps has left, and the directory for the two tables. */
fun main(args: Array<String>) {
    require(args.size == 3) { "BLOCKED: a checkout, the sources of the apps and a directory" }
    val answers = try { Isolation.of(Path.of(args[0]).toRealPath(), Path.of(args[1])).answers() } catch (refused: IllegalArgumentException) {
        for (problem in (refused as? SourcesRefused)?.problems ?: listOf(refused.message ?: "$refused")) System.err.println("ISOLATION $problem")
        exitProcess(1)
    }
    val out = Files.createDirectories(Path.of(args[2]))
    Files.writeString(out.resolve("images.tsv"), IsolationTables.images(answers))
    Files.writeString(out.resolve("parts.tsv"), IsolationTables.parts(answers))
    answers.forEach { println(IsolationTables.line(it)) }
    val faults = answers.flatMap { it.faults }
    faults.forEach { System.err.println("ISOLATION $it") }
    println("ISOLATION ${answers.size} images, ${answers.flatMap { it.parts.keys }.distinct().size} optional parts, ${faults.size} problems")
    if (faults.isNotEmpty()) exitProcess(1)
}
