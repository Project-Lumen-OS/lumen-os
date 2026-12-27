// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.localimage

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.services.ServiceReference
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import org.gradle.process.ExecOperations
import org.gradle.workers.WorkerExecutor
import org.lumen.gradle.apps.AppIndex
import org.lumen.gradle.erofs.Packed
import org.lumen.gradle.erofs.paxext4.Ext4Packer
import org.lumen.gradle.erofs.paxext4.Ext4Programs
import org.lumen.gradle.erofs.paxpack.ErofsPacker
import org.lumen.gradle.erofs.paxpack.ErofsPrograms
import org.lumen.gradle.suite.handOver
import org.lumen.imageplan.digest
import org.lumen.imageplan.imageanswers.AnswerRow as Row
import org.lumen.imageplan.imageanswers.ImageAnswer
import org.lumen.imageplan.imageanswers.ImageFiles

/**
 * One system image, from the tree of its base and the finished packages to system.img. One task and not one for each step, so nobody can leave a step out, and no file of an earlier build can stand in for one of
 * this build:
 *
 *     stage     a process of the planner works out the tree and writes it as the packer wants it, PackStage
 *     pack      the pinned programs make the image twice, ErofsPacker or Ext4Packer
 *     check     another process of the planner works out again what the image has to be and compares every node of it, PackCheck
 *
 * Everything between them lies in [work]. The image gets to its [place] only behind the check, together with its answers, and neither a failure nor a stopped build leaves one there: the one before goes first.
 */
@UntrackedTask(because = "An image is made of files all over this computer. The task asks all of their bytes itself, see outdated")
abstract class SystemImage : DefaultTask() {
    @get:Internal abstract val image: Property<LocalImage>
    /** The folder image-plan, the order of this build for every process, and the finished packages. */
    @get:Internal abstract val module: DirectoryProperty
    @get:Internal abstract val order: RegularFileProperty
    @get:Internal abstract val packages: DirectoryProperty
    /** The planner and what it needs. */
    @get:Internal abstract val planner: ConfigurableFileCollection
    /** Everything else whose bytes decide how an image is made: this program and the scripts around it. */
    @get:Internal abstract val programs: ConfigurableFileCollection
    /** A base of somebody's own, and what came back for the order of signOrder. */
    @get:Internal abstract val own: DirectoryProperty
    @get:Internal abstract val signed: DirectoryProperty
    /** The commit of the checkout, nothing if a file in it is changed. */
    @get:Internal abstract val commit: Property<String>

    @get:Internal abstract val place: DirectoryProperty
    @get:Internal abstract val work: DirectoryProperty
    /** The place is only for the images, and what they share lies elsewhere. */
    @get:Internal abstract val apart: Property<Boolean>
    /** In MiB, only for a project whose files are small. Otherwise the disk itself is asked. */
    @get:Internal abstract val free: Property<Long>
    @get:Internal abstract val keepWork: Property<Boolean>
    /** Whether other images are made at the same time. Then the work goes into a worker, see handOver. */
    @get:Internal abstract val among: Property<Boolean>
    @get:ServiceReference("imageNotes") abstract val notes: Property<ImageNotes>

    @get:Inject protected abstract val processes: ExecOperations
    @get:Inject protected abstract val storage: FileSystemOperations
    @get:Inject protected abstract val workers: WorkerExecutor

    @TaskAction fun make() = if (among.getOrElse(false)) workers.handOver(::makeHere) else makeHere()

    private fun makeHere() {
        val image = image.get()
        val note = notes.get().of(image.model)
        note.began = System.currentTimeMillis() / 1000
        val ground = ground(image)
        val other = outdated(ground)
        if (other != null) {
            logger.lifecycle("IMAGE ${image.model} is made, because $other")
            storage.delete { it.delete(place, work) }
            try { produce(image, ground) } finally {
                // A task whose time is over is interrupted, and the trees have some gigabytes.
                val stopped = Thread.interrupted()
                if (!keepWork.getOrElse(false)) storage.delete { it.delete(work) }
                if (stopped) Thread.currentThread().interrupt()
            }
        }
        val summary = ImageAnswer.read(file(ImageFiles.SUMMARY).readText())
        note.outcome = "${summary.one(Row.IMAGE)!!.first()} ${file(ImageFiles.IMAGE)}"
        logger.lifecycle(said(image, summary, other == null))
    }

    private fun produce(image: LocalImage, ground: String) {
        val work = work.get().asFile.toPath()
        Files.createDirectories(work)
        requireHost(image)
        val (stage, ready) = work.resolve("stage") to work.resolve("ready")
        planner("PackStageKt", module, order, image.model, stage)
        // A checking build takes other versions of the programs too, and its answer names them. No release is made with one.
        val any = Row.localVersion(image.version)
        val packed: Packed = if (image.ext4) Ext4Packer(image, Ext4Programs().run { if (any) installed() else this }).pack(stage, work.resolve("pack"))
            else ErofsPacker(image, ErofsPrograms().run { if (any) installed() else this }).pack(stage.resolve("image.tar"), work.resolve("pack"))
        val answer = Files.writeString(work.resolve("packed.tsv"), ImageAnswer(packed.rows).text())
        Files.createDirectory(ready)
        planner("PackCheckKt", module, order, image.model, packed.image, answer, stage.resolve(ImageFiles.STAGE), ready.resolve(ImageFiles.SUMMARY))

        Files.move(packed.image, ready.resolve(ImageFiles.IMAGE), ATOMIC_MOVE)
        for (name in listOf(ImageFiles.STAGE, ImageFiles.DIFFERENCES)) Files.move(stage.resolve(name), ready.resolve(name), ATOMIC_MOVE)
        val sha256 = packed.rows.single { it.first() == Row.IMAGE.word }[1]
        Files.writeString(ready.resolve(ImageFiles.INPUTS), "$GROUND\t$ground\n" + Files.readString(stage.resolve("files.tsv")) + "${file(ImageFiles.IMAGE)}\t$sha256\n")
        Files.move(ready, place.get().asFile.toPath(), ATOMIC_MOVE) // last. Until now nobody has seen an image in this place
    }

    private fun planner(main: String, vararg arguments: Any) {
        val words = arguments.map { "${(it as? org.gradle.api.file.FileSystemLocationProperty<*>)?.get()?.asFile ?: it}" }
        processes.javaexec {
            it.classpath = planner
            it.mainClass.set("org.lumen.imageplan.packinputs.$main")
            // Records at the limits of PackBase.MAX_NODES and PackTable.MAX_BYTES need more than 512m.
            it.maxHeapSize = "768m"
            it.args(words)
        }.assertNormalExitValue()
    }

    private fun requireHost(image: LocalImage) {
        val host = ImageHost.of(if (image.ext4) Ext4Programs().all else ErofsPrograms().all)
        val local = Row.localVersion(image.version)
        val lacks = host.lacks + listOfNotNull(imageNoRoom(work.get().asFile, free.orNull, apart.getOrElse(false))) + if (local) emptyList() else host.others
        check(lacks.isEmpty()) { "BLOCKED: this computer cannot pack the image. ${lacks.joinToString(". ")}. ./gradlew doctor says how to get what is missing" }
        for (other in host.others) logger.warn("WARNING $other. The image can have other bytes than with the pinned one")
    }

    private fun file(name: String): File = place.get().file(name).asFile

    /** Why the image that is there is another one than this build would make, null if it is the same: its table names every file that it was made of with its SHA-256, and itself. */
    private fun outdated(ground: String): String? {
        if (listOf(ImageFiles.INPUTS, ImageFiles.SUMMARY, ImageFiles.IMAGE).any { !file(it).isFile }) return "it is not there"
        val rows = file(ImageFiles.INPUTS).readLines().map { it.split('\t') }
        if (rows.first() != listOf(GROUND, ground)) return "a table, a program, the signed files, the version, the build id or the commit is another one"
        return rows.drop(1).firstOrNull { (file, sha256) -> File(file).let { !it.isFile || digest(it.toPath()) != sha256 } }?.let { "${it.first()} is another one" }
    }

    /** Everything that decides an image beside the files that its stage names: what the tables say about its model, the programs and the order. */
    private fun ground(image: LocalImage): String {
        val made = (programs + planner).filter { it.isFile }.sortedBy { it.name }.map { "${it.name} ${digest(it.toPath())}" }
        // Which packages the model gets. Their bytes are compared one by one.
        val packages = packages.get().file(AppIndex.INDEX).asFile.readLines().map { it.split('\t') }.filter { image.model in it[5].split(',') }.map { it.take(6).joinToString(" ") }
        // The files themselves are in inputs.tsv. The table says which ones they are, and without it a signed image would pass for the unsigned one of the same inputs.
        val table = signed.orNull?.file("${image.model}/signed.tsv")?.asFile?.let { if (it.isFile) digest(it.toPath()) else "none" }
        // A checking image has only the minute of its commit in it. So a document that somebody is writing makes no new one.
        val source = if (Row.localVersion(image.version)) null else commit.orNull
        return digest((ImageTables(module.get().asFile).digests(image.model) + made + packages + listOf("${image.version} ${image.build} $source ${own.orNull?.file("base.tsv")?.asFile?.readText()} $table")).joinToString("\n"))
    }

    /** For the person who has asked for the image. */
    private fun said(image: LocalImage, summary: ImageAnswer, unchanged: Boolean): String = buildString {
        fun one(row: Row) = checkNotNull(summary.one(row)) { "BLOCKED: summary.tsv has no single row ${row.word}" }
        val (sha256, size) = one(Row.IMAGE)
        appendLine("IMAGE ${image.model} ${if (unchanged) "is unchanged" else "is made"}")
        appendLine("  ${file(ImageFiles.IMAGE)}")
        appendLine("  SHA-256 $sha256, $size bytes, version ${image.version}, build ${image.build}, base ${one(Row.ORIGIN).first()} ${image.base}")
        val (review, paths, _, state) = one(Row.REVIEW)
        appendLine("  " + when (review) {
            Row.SAME -> "every path is as it was reviewed, ${if (state == "tried") "and somebody has tried this image on a projector" else "for a checking image that nobody has tried on a projector"}"
            Row.NONE -> "nobody has reviewed this model"
            else -> "$paths paths are otherwise than reviewed"
        } + ", see ${file(ImageFiles.DIFFERENCES)}")
        if (image.signed) appendLine("  signed: ${summary.all(Row.SIGNED_FILE).size} files, see the rows ${Row.SIGNED_FILE.word} in ${file(ImageFiles.SUMMARY)}. The image itself has no signature")
        else {
            appendLine("  unsigned: every package and the image itself. It cannot be installed as it is.")
            for (row in summary.all(Row.UNSIGNED)) appendLine("    ${row.single()}")
        }
        append("  ${one(Row.NOTE).single()}")
        if (review == Row.OTHER) file(ImageFiles.DIFFERENCES).readLines().drop(1).let { all ->
            append("\n  otherwise than reviewed:\n" + all.take(SHOWN).joinToString("\n") { "    ${it.substringBefore('\t')}" } + if (all.size > SHOWN) "\n    and ${all.size - SHOWN} more" else "")
        }
    }

    private companion object {
        const val GROUND = "ground"
        const val SHOWN = 20
    }
}
