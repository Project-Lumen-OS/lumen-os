// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import org.lumen.imageplan.createPrivateFile
import org.lumen.imageplan.discard
import org.lumen.imageplan.imageanswers.AnswerRow as Row
import org.lumen.imageplan.imageanswers.ImageAnswer
import org.lumen.imageplan.imageanswers.ImageFiles
import org.lumen.imageplan.packimage.Ext4Stage
import org.lumen.imageplan.packimage.ImageTar
import org.lumen.imageplan.packinputs.PackInputsIssue.*
import org.lumen.imageplan.systemlayer.LayerState

/**
 * Makes what the packer of one model takes: a tar file for EROFS, a directory with its commands for ext4. Every node of it is worked out from the tables, and every byte comes out of a finished package,
 * the system layer or the tree of the base and is compared with its record on the way.
 * It is local and unsigned, or with signed files if the order names them. It is no image and no permission to install, sign or release.
 */
internal object PackStage {
    const val TAR = "image.tar"
    /** Every file that decided the tree, with its SHA-256. */
    const val FILES_NAME = "files.tsv"

    /** [destination] is a new directory in a real one and appears complete or not at all. */
    fun stage(sources: PackSources, destination: Path): PackInputs {
        demand(destination.isAbsolute && destination.normalize() == destination && destination.parent != null &&
            Files.isDirectory(destination.parent, NOFOLLOW_LINKS) && destination.parent.toRealPath() == destination.parent && Files.notExists(destination, NOFOLLOW_LINKS), DESTINATION, "a new directory in a real one is needed")
        sources.layer // every file of it is there before anything is copied
        val staging = Files.createTempDirectory(destination.parent, ".${destination.fileName}.packstage-") // for its owner only
        try {
            val asked = checkNotNull(sources.ask(first = true) { packed -> write(sources, packed, staging) })
            fun put(name: String, text: String) = createPrivateFile(staging.resolve(name)).use { it.write(text.encodeToByteArray()) }
            put(ImageFiles.DIFFERENCES, asked.difference.rows.joinToString("") { "$it\n" })
            put(FILES_NAME, (sources.files() + asked.signed?.files.orEmpty()).joinToString("") { (file, sha256) -> "$file\t$sha256\n" })
            put(ImageFiles.STAGE, summary(sources, asked))
            Files.move(staging, destination, ATOMIC_MOVE)
            return asked.inputs
        } catch (failure: Throwable) {
            try { discard(staging) } catch (second: Exception) { failure.addSuppressed(second) }
            throw failure
        }
    }

    private fun write(sources: PackSources, packed: PackDelivery, to: Path) {
        val (nodes, capabilities) = packed.inputs.final.toSortedMap() to packed.inputs.capabilities
        val epoch = sources.stamp.epoch
        if (sources.model.ext4) Ext4Stage.write(nodes, capabilities, epoch, to, packed.files::write)
        else createPrivateFile(to.resolve(TAR)).buffered(1 shl 20).use { ImageTar.write(nodes, capabilities, epoch, it, packed.files::write) }
    }

    /** Says apart what was compared with a document of the build or with the base, and what is only recorded. */
    private fun summary(sources: PackSources, asked: PackAnswers<Unit>): String {
        val (base, inputs, ground) = Triple(sources.records.base, asked.inputs, asked.ground)
        val covered = checkNotNull(asked.covered)
        return ImageAnswer(listOf(Row.PACK_STAGE.row(1), Row.MODEL.row(sources.model.id), Row.IMAGE.row(base.ground.file), Row.SOURCE.row(base.ground.source), Row.SOURCES.row(base.sourcesSha256), Row.ORIGIN.row(base.origin.name),
            Row.COMMIT.row(sources.order.commit ?: Row.NONE), asked.difference.row, Row.AUTHORIZATION.row(Row.NOT_GRANTED)) + listOfNotNull(sources.release?.decision?.let { Row.RELEASE_CANDIDATE.row(it) }) + listOf(
            Row.NODES.row(inputs.final.size), Row.APPS.row(inputs.apps.size), Row.DIRECTORIES.row(inputs.directories.size),
            Row.BUILD_LIST.row(covered.sha256), Row.LISTED_FILES.row(covered.files), Row.LISTED_LINKS.row(covered.links),
            Row.FILES_WITH_OWN_EVIDENCE.row(covered.named), Row.AS_RECORDED.row(RECORDED), Row.RULES_LIKE_ALL_BESIDE.row(ground.same),
            Row.RULES_LIKE_ONE_KIND_BESIDE.row(ground.mixed.size), Row.RULES_WITH_NOTHING_BESIDE.row(ground.none)) + asked.layer + sources.rows() + signature(sources, asked.signed) +
            ground.mixed.toSortedMap().map { (path, it) -> Row.RULE_LIKE_ONE_KIND_BESIDE.row(path, it.mode, it.uid, it.gid, it.label!!) } +
            base.sha256ByName.toSortedMap().map { Row.RECORD.row(it.key, it.value) }).text()
    }

    /** Which order was answered, whose certificates came out, and every path with its file before and after. For an unsigned image what it lacks. */
    fun signature(sources: PackSources, signed: PackSigned?): List<List<String>> =
        if (signed == null) sources.layer.plan.left.filter { it.state == LayerState.KEY }.map { Row.UNSIGNED.row(it.what) }
        else listOf(Row.SIGNED.row(signed.table, signed.order.sha256)) + signed.order.certificates.map { Row.SIGNED_BY.row(it.key, it.value.sha256) } + signed.paths.map { (path, before, after) -> Row.SIGNED_FILE.row(path, before, after) }

    private const val RECORDED = "modes, owners, labels, capabilities and the other links were not compared with a document of the build"
}

/** Arguments: module directory, order, model and the directory to create. */
fun main(args: Array<String>) {
    require(args.size == 4) { "BLOCKED: module, order, model and destination required" }
    val start = System.nanoTime()
    val (module, model) = Path.of(args[0]) to args[2]
    val sources = PackSources(module, PackOrder.read(module, Path.of(args[1])), model)
    demand(sources.release == null || sources.order.signed != null, RELEASE, "an image with the version ${sources.order.version} is only finished with its signed files. ./gradlew signOrder makes the order for them, and -PsignedFiles=<directory> names what came back")
    val inputs = PackStage.stage(sources, Path.of(args[3]))
    println("IMAGE STAGE $model nodes=${inputs.final.size} apps=${inputs.apps.size} ms=${(System.nanoTime() - start) / 1_000_000}")
    if (sources.order.own != null) println("IMAGE STAGE $model base=${sources.records.base.origin}, a base of your own")
}
