// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import org.lumen.imageplan.digest
import org.lumen.imageplan.imageanswers.AnswerRow as Row
import org.lumen.imageplan.imageanswers.ImageAnswer
import org.lumen.imageplan.packimage.SeenErofs
import org.lumen.imageplan.packimage.SeenExt4
import org.lumen.imageplan.packimage.SeenImage
import org.lumen.imageplan.packimage.differences
import org.lumen.imageplan.packinputs.PackInputsIssue.*
import org.lumen.imageplan.systemlayer.LayerTerm
import org.lumen.imageplan.systemlayer.layerLeastFree

/**
 * The last question about an image, in a process of its own. What it has to be is worked out again from the tables, the records and the packages, and what it is comes from a reader that shares nothing with the
 * packer. Every node with its content, owner, mode, label, link target and capability has to be the same on both sides, and so does everything that the model says about the image beside its nodes.
 * Nothing that the stage or the packer has left is asked what the image should be, so a fault there, a mixture of two builds or a changed file is found here.
 */
internal object PackCheck {
    /** ext_attr and dir_index; filetype and extent; sparse_super, large_file, huge_file, uninit_bg, dir_nlink and extra_isize. */
    private val EXT4_FEATURES = listOf("0x28", "0x42", "0x7b")
    /** Volume name and last place of the mount. A system image is the root of the device. */
    private const val EXT4_ROOT = "/"
    private const val SHOWN = 20

    /** The answer about [image], which its packer says in [packed] that it has made. [stage] is the answer of the stage. */
    fun check(sources: PackSources, image: Path, packed: ImageAnswer, stage: Path): ImageAnswer {
        val asked = checkNotNull(sources.ask(first = false) { delivery ->
            val seen = if (sources.model.ext4) SeenExt4.read(image) else SeenErofs.read(image, sources.model.clusters)
            demand(packed.one(Row.IMAGE) == listOf(seen.sha256, "${Files.size(image)}"), IMAGE_DIFFERENT, "it is not the image that the packer has made")
            val wrong = differences(delivery.inputs.wanted(), seen.nodes)
            demand(wrong.isEmpty(), IMAGE_DIFFERENT, "${wrong.size} paths are otherwise than they have to be\n${wrong.take(SHOWN).joinToString("\n")}")
            same("uuid", sources.stamp.uuid, seen.uuid)
            same("epoch", sources.stamp.epoch, seen.epoch)
            demand(seen.foreignTimes == 0, IMAGE_TIMES, "${seen.foreignTimes} nodes have a time of their own")
            when (seen) { is SeenErofs -> erofs(seen); is SeenExt4 -> ext4(sources, seen) }
            seen
        })
        val base = sources.records.base
        val list = base.evidence.single { it.name == PackBase.BUILD_LIST }.sha256
        return ImageAnswer(listOf(Row.IMAGE_SUMMARY.row(1), Row.NOTE.row(Row.note(asked.signed != null)), Row.MODEL.row(sources.model.id), Row.BASE.row(base.ground.image), Row.BASE_FILE.row(base.ground.file), Row.STAGE.row(digest(stage)),
            Row.ORIGIN.row(base.origin.name, list), Row.COMMIT.row(sources.order.commit ?: Row.NONE), asked.difference.row) + sources.rows() + packed.rows + facts(asked.delivered) + asked.layer + stamp(sources) +
            PackStage.signature(sources, asked.signed) + listOf(Row.BUILD.row("local-${sources.order.version}-${sources.order.buildId}")) +
            listOfNotNull(sources.release?.decision?.let { Row.RELEASE_CANDIDATE.row(it) }) + listOf(Row.AUTHORIZATION.row(Row.NOT_GRANTED)))
    }

    private fun same(name: String, wanted: Any, found: Any) = demand(wanted == found, IMAGE_MODEL, "the image has the $name $found, and it has to be $wanted")

    /** The nodes of an image that nobody compressed are the same ones. It is accepted only if every file fits into one block, because only then it is certain that none could become shorter. */
    private fun erofs(seen: SeenErofs) = demand(seen.compressed > 0 || seen.long == 0, IMAGE_NOT_COMPRESSED, "none of ${seen.files} files is compressed, and ${seen.long} are longer than a block")

    private fun ext4(sources: PackSources, seen: SeenExt4) {
        same("hash seed", checkNotNull(sources.stamp.hashSeed), seen.hashSeed)
        same("volume", EXT4_ROOT, seen.volume)
        same("place of its mount", EXT4_ROOT, seen.mounted)
        same("features", EXT4_FEATURES, seen.features)
        same("length", seen.blocks * 4096, seen.size)
        same("number of blocks for the super user", 0L, seen.keptBlocks)
        // The free room can lack a last group that mke2fs left out.
        val least = layerLeastFree(reserve(sources))
        demand(seen.freeBlocks >= least, IMAGE_MODEL, "the image has ${seen.freeBlocks} free blocks, and $least are the reserve")
    }

    private fun reserve(sources: PackSources) = checkNotNull(sources.model.words[LayerTerm.RESERVE.table]).toLong()

    private fun facts(seen: SeenImage) = listOf(Row.NODES.row(seen.nodes.size), Row.FILES.row(seen.files), Row.CAPABILITIES.row(seen.capabilities)) +
        when (seen) { is SeenErofs -> Row.COMPRESSED.row(seen.compressed); is SeenExt4 -> Row.FREE_BLOCKS.row(seen.freeBlocks) }.let(::listOf)

    private fun stamp(sources: PackSources) = sources.stamp.run {
        listOf(Row.EPOCH.row(epoch), Row.UUID.row(uuid)) + listOfNotNull(source?.let { Row.UUID_SOURCE.row(it) }, hashSeed?.let { Row.HASH_SEED.row(it) }, hashSeed?.let { Row.RESERVE.row(reserve(sources)) })
    }
}

/** Arguments: module directory, order, model, the image, the answer of its packer, the one of the stage, and the summary, a new file that appears only for an image that is accepted. */
fun main(args: Array<String>) {
    require(args.size == 7) { "BLOCKED: module, order, model, image, the answers of its packer and of its stage and a new summary required" }
    val (module, order, model, image, packed) = args
    val sources = PackSources(Path.of(module), PackOrder.read(Path.of(module), Path.of(order)), model)
    val answer = PackCheck.check(sources, Path.of(image), ImageAnswer.read(Files.readString(Path.of(packed))), Path.of(args[5]))
    Files.writeString(Path.of(args[6]), answer.text(), CREATE_NEW)
    println("IMAGE CHECK $model every node and every fact of the image is as it has to be, ${answer.one(Row.NOTE)?.single()}")
}
