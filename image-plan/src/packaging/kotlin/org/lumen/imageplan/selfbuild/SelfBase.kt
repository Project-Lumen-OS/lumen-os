// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.selfbuild

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.lumen.imageplan.packinputs.PackTable
import org.lumen.imageplan.selfbuild.SelfIssue.*
import org.lumen.imageplan.systemlayer.LayerFact
import org.lumen.imageplan.systemlayer.LayerGround
import org.lumen.imageplan.systemlayer.LayerModel
import org.lumen.imageplan.systemlayer.LayerTables
import org.lumen.imageplan.systemlayer.LayerTerm

/** Exact cause of a refusal. Tests compare it, so a case cannot pass because of an unrelated check. */
internal enum class SelfIssue { MODEL, PRODUCT, ABI, STAMP, PROPERTY }

internal class SelfRefused(val issue: SelfIssue, val where: String) : IllegalArgumentException("BLOCKED: own base: $issue $where")

internal fun demand(ok: Boolean, issue: SelfIssue, where: String) { if (!ok) throw SelfRefused(issue, where) }

/**
 * The base of somebody who builds Lumen OS for himself. An Android build does not repeat byte for byte, so nobody else can make the bytes of a recorded base,
 * and bases.tsv knows no other ones. base.tsv in the directory of an own base names it, one row, which baseRecords writes:
 *
 *     base       the recorded base in whose place it stands
 *     image      SHA-256 of its system.img
 *     source     its source key. The same as that of the recorded one if he built the same sources
 *     product abi stamp     ro.build.product, ro.product.cpu.abi and ro.build.version.incremental of its build.prop
 *
 * An image takes it with -Pbase=<directory>. The tables, the rows and the questions are the same as on a recorded base, and every answer names the origin SELF_BUILD
 * and the SHA-256 of this base. No release stands on one, see PackRelease.
 */
internal class SelfBase private constructor(val ground: LayerGround, val abi: String, val stamp: String) {
    /** What can be asked before anything of the base is read: that it is of the kind that [model] needs. */
    fun requireFor(model: LayerModel, wantedAbi: String, tables: LayerTables) {
        demand(ground.name == model.base.name, MODEL, "${model.id} needs the base ${model.base.name}, and base.tsv is about one in the place of ${ground.name}")
        demand(!model.ext4, MODEL, "the layer of ${model.id} has code that is compiled for the recorded base, so no own base fits it")
        tables.bases.values.firstOrNull { it.source == ground.source && it.name != ground.name }?.let { throw SelfRefused(MODEL, "the source key is that of the recorded base ${it.name}") }
        demand(ground.product == model.base.product, PRODUCT, "the base ${model.base.name} has the product ${model.base.product}, and base.tsv has ${ground.product}")
        demand(abi == wantedAbi, ABI, "${model.id} needs a base for $wantedAbi, and base.tsv has $abi")
    }

    /** What base.tsv says about the base is what the base says about itself. [system] is its system directory. */
    fun requireTree(system: Path) {
        val found = properties(system)
        for ((issue, name, wanted) in listOf(Triple(PRODUCT, PRODUCT_NAME, ground.product), Triple(SelfIssue.ABI, ABI_NAME, abi), Triple(STAMP, STAMP_NAME, stamp)))
            demand(found.getValue(name) == wanted, issue, "build.prop of the base has $name=${found[name]}, and base.tsv has $wanted")
    }

    /**
     * [model] on this base. One word of the tables is about the recorded base: the stamp of its build, to which the recipe adds a word of its own.
     * Every other word and row stays.
     */
    fun into(model: LayerModel): LayerModel = model.run {
        val name = LayerTerm.INCREMENTAL.table!!
        val own = words[name]?.let { mapOf(name to "$stamp.${it.substringAfterLast('.')}") }.orEmpty()
        LayerModel(id, recipe, ground, flags, words + own, mark, uuid, tag, epoch, budget, contexts, clusters = clusters)
    }

    val text get() = "${columns.joinToString("\t")}\n${listOf(ground.name, ground.image, ground.source, ground.product, abi, stamp).joinToString("\t")}\n"

    companion object {
        const val FILE = "base.tsv"
        /** Beside it: the image, and the list of files that its Android build wrote. */
        const val IMAGE = "system.img"
        const val LIST = "installed-files.json"
        private const val PRODUCT_NAME = "ro.build.product"
        private const val ABI_NAME = "ro.product.cpu.abi"
        private const val STAMP_NAME = "ro.build.version.incremental"
        private val columns = arrayOf("base", "image", "source", "product", "abi", "stamp")
        private val table = PackTable(FILE, 1..1, *columns)
        private val sha256 = Regex("[0-9a-f]{64}")
        private val name = Regex("[a-z][a-z0-9_]*")
        private val value = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")

        fun load(directory: Path): SelfBase = table.read(directory).first.single().run {
            SelfBase(LayerGround(text("base", LayerFact.BASE.shape), text("image", sha256), text("source", sha256), text("product", name)), text("abi", value), text("stamp", value))
        }

        /** From the staged [system] directory of its build. [image] and [source] are what the build says about its result. */
        fun of(recorded: LayerGround, image: String, source: String, system: Path): SelfBase = properties(system).let { found ->
            SelfBase(LayerGround(recorded.name, image, source, found.getValue(PRODUCT_NAME)), found.getValue(ABI_NAME), found.getValue(STAMP_NAME))
        }

        private fun properties(system: Path): Map<String, String> {
            val file = system.resolve("build.prop")
            demand(Files.isRegularFile(file, NOFOLLOW_LINKS) && Files.size(file) < 1L shl 20, PROPERTY, "the base has no short build.prop")
            val rows = Files.readString(file).lines()
            return listOf(PRODUCT_NAME, ABI_NAME, STAMP_NAME).associateWith { key ->
                rows.filter { it.startsWith("$key=") }.map { it.substringAfter('=') }.singleOrNull()?.takeIf(value::matches) ?: throw SelfRefused(PROPERTY, "build.prop of the base has no single $key")
            }
        }
    }
}
