// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.isolation

import org.lumen.imageplan.profile.Capability
import org.lumen.imageplan.profile.TreeModel
import org.lumen.imageplan.systemlayer.LayerDebloat

/** The adapter of a vendor interface, and the folder of the vendor's own code table if a family of the model has one. */
private fun adapter(model: TreeModel): String? = model[TreeModel.DEVICE, "hal_family"]?.let { "vendors/${model.need(TreeModel.DEVICE, "vendor")}/hal/$it" }

/**
 * The programs of the image that are there for one thing: the reader of a [Capability], what an adapter of a vendor interface brings for the image, and the loader of the kernel
 * modules. And the kernel module itself: `kernel` in [device] says which kernel the stock has, by its name in the table `image/kprofiles.tsv` of the vendor, or `none` if Lumen
 * has no module for it. A module for another kernel would not load, and nobody would hear about it.
 */
internal class SystemParts(private val read: (String) -> String?, private val list: (String) -> List<String>, images: List<ModelImage>) : Side {
    /** [files] of the checkout, and the reason why a model needs them, null if it does not. */
    private class Program(val part: String, val files: List<String>, val why: (TreeModel) -> String?)

    private val programs: List<Program> = Capability.entries.filter { it.alone }.map { capability ->
        Program(capability.key, beside(capability.reader)) { model -> if (capability.has(model)) "[${Capability.TABLE}] ${capability.key} is ${capability.of(model)}" else null }
    } + images.mapNotNull { adapter(it.model) }.distinct().mapNotNull { folder -> list("$folder/image").takeIf { it.isNotEmpty() }?.let { names ->
        Program("${folder.substringAfterLast('/')}-programs", names.map { "$folder/image/$it" }) { model -> if (adapter(model) == folder) "its hal_family is ${folder.substringAfterLast('/')}" else null }
    } } + Program("kernel-modules", beside(LOADER)) { model -> if (kernel(model) != NONE) "its kernel is ${kernel(model)}" else null }

    /** The module of each kernel, by its file name. */
    private val modules: Map<String, String> = list("vendors").mapNotNull { read("vendors/$it/image/kprofiles.tsv") }.flatMap { it.lines() }.map { it.split('\t') }.filter { it.first() == "hub" }.associate { it[1] to it[3] }
    private val sizes: Map<String, Long> by lazy { read("inputs.lock").orEmpty().lines().map { it.split('\t') }.filter { it.size > 2 }.mapNotNull { row -> row[2].toLongOrNull()?.let { "inputs/${row[0]}" to it } }.toMap() }

    private fun kernel(model: TreeModel) = model.need(TreeModel.DEVICE, "kernel")
    /** A script and the init file that starts it. */
    private fun beside(script: String) = listOf(script, script.removeSuffix(".sh") + ".rc")
    private fun size(source: String): Long = sizes[source] ?: read(source)?.encodeToByteArray()?.size?.toLong() ?: 0

    override fun needs(image: ModelImage): Map<Item, String> {
        val kernel = kernel(image.model)
        val module = if (kernel == NONE) null else modules[kernel] ?: throw IllegalArgumentException("${image.model.origin(TreeModel.DEVICE, "kernel")}: no vendor has a module for the kernel $kernel")
        return programs.flatMap { program -> program.why(image.model)?.let { why -> program.files.map { Item(Kind.SERVICE, program.part, it) to why } }.orEmpty() }.toMap() +
            listOfNotNull(module?.let { Item(Kind.KERNEL, it, it) to "the kernel of its stock is $kernel" })
    }

    override fun has(image: ModelImage): Map<Item, Found> {
        val taken = image.plan.rows.flatMap { row -> row.sources.map { it to row.path } }.toMap()
        return programs.flatMap { program -> program.files.mapNotNull { file ->
            val from = if (file in taken) file else taken.keys.firstOrNull { it.substringAfterLast('.') == file.substringAfterLast('.') && read(it).let { text -> text != null && text == read(file) } }
            from?.let { Item(Kind.SERVICE, program.part, file) to Found("$it as /system/${taken[it]}", size(it)) }
        } }.toMap() + image.plan.rows.filter { it.path.endsWith(MODULE) }.associate { row -> row.path.substringAfterLast('/').let { Item(Kind.KERNEL, it, it) to Found("the plan as /system/${row.path}", row.sources.sumOf(::size)) } } +
            image.packages.flatMap { tree -> tree.files.entries.filter { it.key.endsWith(MODULE) }.map { (name, file) -> name.substringAfterLast('/').let { Item(Kind.KERNEL, it, it) to Found("$name of ${tree.key}", file.size) } } }
    }

    private companion object {
        const val LOADER = "platform/image/lumen_kmod.sh"
        const val MODULE = ".ko"
        const val NONE = "none"
    }
}

/** The adapter of the vendor interface in the apps, and the classes with the codes of one firmware table. A code of another table is another call. */
internal class VendorParts(private val list: (String) -> List<String>, images: List<ModelImage>) : Side {
    private val adapters = images.mapNotNull { adapter(it.model) }.toSet()
    private val tables = images.flatMap { tables(it.model) }.toSet()

    private fun tables(model: TreeModel) = model.families.map { it.path }.filter { list("$it/hal/app").isNotEmpty() }
    private fun item(folder: String) = Item(Kind.HAL, folder.substringAfterLast('/'), folder)

    override fun needs(image: ModelImage): Map<Item, String> = listOfNotNull(adapter(image.model)?.let { item(it) to "it is the hal_family of the model" }).toMap() + tables(image.model).associate { item(it) to "its model.toml extends this table" }

    override fun has(image: ModelImage): Map<Item, Found> = image.packages.flatMap { tree -> tree.files.values.mapNotNull { file ->
        (adapters + tables).firstOrNull { file.origin.startsWith("$it/") }?.let { Triple(it, tree.key, file.size) }
    } }.groupBy { it.first }.entries.associate { (folder, files) -> item(folder) to Found(files.map { it.second }.distinct().joinToString(" and "), files.sumOf { it.third }) }
}

/** The apps of the image, against the one list `apps` of the model. */
internal class Packages : Side {
    override fun needs(image: ModelImage): Map<Item, String> = image.model.need(TreeModel.DEVICE, "apps").split(' ').filter { it.isNotEmpty() }.associate { Item(Kind.PACKAGE, it, it) to "its list apps has it" }
    override fun has(image: ModelImage): Map<Item, Found> = image.packages.associate { tree -> Item(Kind.PACKAGE, tree.app, tree.app) to Found("the package ${tree.key}", tree.files.values.sumOf { it.size }) }
}

/**
 * What an image keeps of its base although the others leave it out: the rows of the removal list with a recipe in the column `kept`. The only reason for one is the vendor of the stock.
 * An image has the libraries for the Android of its vendor, `vendor_sdk` in [device], and for no other one.
 */
internal class BaseParts(private val read: (String) -> String?) : Side {
    private val list = LayerDebloat.read((read(LIST) ?: throw IllegalArgumentException("there is no $LIST")).encodeToByteArray())
    private val sizes = HashMap<String, Map<String, Long>>()

    private fun item(path: String) = Item(Kind.BASE, path.substringAfterLast('/'), path)
    /** The size of a module of the [base], by the list of its files. */
    private fun size(base: String, path: String): Long = sizes.getOrPut(base) {
        read("image-plan/bases/$base/inventory.tsv").orEmpty().lineSequence().filter { VENDOR in it }.map { it.split('\t') }.associate { it[0].removePrefix("system/") to (it[7].toLongOrNull() ?: 0) }
    }[path] ?: 0

    override fun needs(image: ModelImage): Map<Item, String> = image.model.need(TreeModel.DEVICE, "vendor_sdk").let { mapOf(item("system_ext/apex/$VENDOR$it.apex") to "vendor_sdk of its stock is $it") }

    override fun has(image: ModelImage): Map<Item, Found> = image.model.need(TreeModel.IMAGE, "recipe").let { recipe ->
        list.kept(recipe).associate { item(it) to Found("$LIST, which keeps it for the recipe $recipe", size(image.model.need(TreeModel.IMAGE, "base"), it)) }
    }

    private companion object {
        const val LIST = "platform/image/debloat.tsv"
        const val VENDOR = "com.android.vndk.v"
    }
}
