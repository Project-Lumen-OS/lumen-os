// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.localimage

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import org.gradle.api.Action
import org.gradle.api.Task
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.provider.Provider
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.lumen.gradle.apps.AppIndex
import org.lumen.gradle.erofs.paxext4.PaxExt4Pack
import org.lumen.gradle.erofs.paxext4.PaxExt4Published
import org.lumen.gradle.erofs.paxpack.PaxErofsPack
import org.lumen.gradle.erofs.paxpack.PaxErofsPublished
import org.lumen.imageplan.imageanswers.AnswerRow

// What the actions of gradle/images.gradle.kts need at their time. An action that calls a function of its script keeps the whole script, and no configuration cache can write that down.

/**
 * What the steps of the images tell each other in one build. Two actions share no variable once they come out of a configuration cache, but both can ask here. It ends with the build,
 * so nothing of an earlier one is in it.
 */
abstract class ImageNotes : BuildService<BuildServiceParameters.None> {
    @get:Inject protected abstract val storage: FileSystemOperations
    private val all = ConcurrentHashMap<String, ImageNote>()

    fun of(model: String): ImageNote = all.computeIfAbsent(model) { ImageNote() }

    /** Deletes these places. A link goes itself, and not what is behind it. */
    fun clear(vararg places: Any) {
        storage.delete { it.delete(*places) }
    }
}

/** The notes about the image of one model. */
class ImageNote internal constructor() {
    /** Whether the image that is there is still the one of these inputs. */
    @Volatile var current = false
    /** The digest of the ground of this image, once it is known that it has to be made. */
    @Volatile var ground: String? = null
    /** The digest that stage.tsv had at the end of the stage of this build. */
    @Volatile var staged: String? = null
    /** What came of it, for the last lines of the build. */
    @Volatile var outcome: String? = null
    @Volatile private var packed: Any? = null
    private val ended = ConcurrentHashMap.newKeySet<String>()

    internal fun ended(step: String) {
        ended += step
    }

    /** A dependency alone is not enough: an excluded step leaves no trace here. [steps] are the paths of the tasks. */
    fun requireEnded(steps: List<String>) {
        for (step in steps) check(step in ended) { "BLOCKED: $step did not run in this build" }
    }

    internal fun packed(published: Any) {
        packed = published
    }

    private fun published(): Any = checkNotNull(packed) { "BLOCKED: no image was packed in this build" }

    /** The file and the SHA-256 of the image that was packed in this build. */
    fun packed(): Pair<File, String> = when (val image = published()) {
        is PaxErofsPublished -> image.image to image.sha256
        is PaxExt4Published -> image.image to image.sha256
        else -> error("BLOCKED: ${image.javaClass.name} is no image")
    }

    /** See [LocalImage.report]. */
    fun report(image: LocalImage, nodes: String, header: String): String =
        if (image.ext4) image.report(published() as PaxExt4Published, nodes, header) else image.report(published() as PaxErofsPublished, nodes, header)

    /** See [LocalImage.summary]. */
    fun summary(image: LocalImage, stage: ByteArray, report: String): String =
        if (image.ext4) image.summary(published() as PaxExt4Published, staged, stage, report) else image.summary(published() as PaxErofsPublished, staged, stage, report)
}

/**
 * Notes for [model] that this task ran in this build and came to a good end, and which image it packed. It is the last action, and Gradle waits for a worker before the next action begins.
 * One that is excluded, disabled or passed over has no action.
 */
fun Task.notesEnd(notes: Provider<ImageNotes>, model: String) {
    usesService(notes)
    // Not a lambda: Gradle cannot track the implementation of a Java lambda.
    doLast(object : Action<Task> {
        override fun execute(task: Task) {
            val note = notes.get().of(model)
            when (task) {
                is PaxErofsPack -> note.packed(task.packed())
                is PaxExt4Pack -> note.packed(task.packed())
            }
            note.ended(task.path)
        }
    })
}

/** The files that fetchImageInputs has brought, by their names in inputs.lock. [table] is what it leaves. */
fun fetchedInputs(table: File): Map<String, String> {
    check(table.isFile) { "BLOCKED: fetchImageInputs has left no table" }
    return fetchedInputs(table.readText())
}

fun fetchedInputs(table: String): Map<String, String> = table.lines().drop(1).filter { it.isNotEmpty() }.associate { it.substringBefore('\t') to it.substringAfter('\t') }

/**
 * Everything that decides an image beside the files that its stage names: what the tables of [module] say about its model, the [programs] and the order. [apps] has the packages, [own] is
 * a base of somebody and [signed] what came back for the order of signOrder.
 */
fun imageGround(image: LocalImage, module: File, programs: Iterable<File>, apps: File, commit: String?, own: File?, signed: File?): String {
    val made = programs.filter { it.isFile }.sortedBy { it.name }.map { "${it.name} ${ImageTables.program(it)}" }
    // Which packages the model gets. Their bytes are compared one by one.
    val packages = apps.resolve(AppIndex.INDEX).readLines().map { it.split('\t') }.filter { image.model in it[5].split(',') }.map { it.take(6).joinToString(" ") }
    // The files themselves are in inputs.tsv. The table says which ones they are, and without it a signed image would pass for the unsigned one of the same inputs.
    val table = signed?.resolve("${image.model}/signed.tsv")?.let { if (it.isFile) imageDigest(it) else "none" }
    // A checking image has only the minute of its commit in it. So a document that somebody is writing makes no new one.
    val source = if (AnswerRow.localVersion(image.version)) "-" else commit
    return imageDigest((ImageTables(module).digests(image.model) + made + packages + listOf("${image.version} ${image.build} $source ${own?.resolve("base.tsv")?.readText()} $table")).joinToString("\n").encodeToByteArray())
}
