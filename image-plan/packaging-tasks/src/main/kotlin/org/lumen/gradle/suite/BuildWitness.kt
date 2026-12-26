// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.suite

import java.io.File
import java.util.HexFormat
import java.util.concurrent.ConcurrentHashMap
import org.gradle.api.Action
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.Transformer
import org.gradle.api.provider.Provider
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.api.tasks.TaskProvider
import org.lumen.gradle.erofs.hash
import org.lumen.gradle.erofs.sha256 as newSha256

/** How a task ended, by its own words. One that has said nothing was left out, or its turn never came. */
enum class StepEnd { RAN, KEPT, FAILED }

/**
 * What the tasks of one build say about themselves, for whoever goes by them.
 *
 * A task that comes out of the configuration cache cannot ask another one for its state. A state would say too little anyway: that something has ended, and nothing about its files. So a task leaves its own words
 * here while its turn is on, see [witnessed], and whoever takes something from it asks here, see [Step]. The service ends with the build, so no word of an earlier build is ever in it. The words tell apart:
 *
 *     ran          began, ended    `ended` is the last action. It names every file that the task answers for, with the SHA-256 that it has then
 *     failed       began           no action comes behind one that fails. Gradle starts nothing that depends on such a task, and what only stands behind it finds this
 *     kept         asked           up to date or out of a cache: no action runs. But Gradle works out the key of a task before it keeps a result, and a part of that key asks here
 *     left out     nothing         by -x, disabled, passed over by its own condition, without sources, or never reached: Gradle works out no key and starts no action
 *
 * A step of an image counts only if it ran ([Step.requireRan]). What Gradle keeps is the result of another build, and Gradle trusts the size and the time of its files. For a compiler, which holds all bytes in its key, a
 * kept result is as good ([answered]).
 */
abstract class BuildWitness : BuildService<BuildServiceParameters.None> {
    private class Words {
        @Volatile var began = false
        @Volatile var files: Map<File, String>? = null
        @Volatile var declared: Set<File>? = null
    }

    private val tasks = ConcurrentHashMap<String, Words>()
    private val sums = ConcurrentHashMap<File, String>()

    private fun words(task: String) = tasks.computeIfAbsent(task) { Words() }
    internal fun asked(task: String) { words(task) }
    internal fun began(task: String) = words(task).run {
        files = null
        began = true
    }
    internal fun ended(task: String, files: Map<File, String>, declared: Set<File>? = null) = words(task).run {
        this.declared = declared
        this.files = files
    }

    /** How the task with this path ended, null if it has said nothing. */
    fun end(task: String): StepEnd? = tasks[task]?.let { if (it.files != null) StepEnd.RAN else if (it.began) StepEnd.FAILED else StepEnd.KEPT }

    /** Whether it ran or its result was kept in this build. Only for a task that depends on it: behind a failure that one is not started. */
    fun answered(task: String): Boolean = end(task).let { it == StepEnd.RAN || it == StepEnd.KEPT }

    internal fun files(task: String): Map<File, String> = tasks[task]?.files.orEmpty()
    internal fun declared(task: String): Set<File>? = tasks[task]?.declared

    /** Only for files that are the same ones for all tasks: the distribution and the JDK. They are read once. */
    fun sha256Once(file: File): String = sums.computeIfAbsent(file) { hash(it.toPath()) }
}

/** Another task of the same build, as those behind it see it: by its path and its words, and never the task itself. */
class Step internal constructor(val path: String, private val witness: Provider<BuildWitness>) {
    val ran: Boolean get() = witness.get().end(path) == StepEnd.RAN

    /** [danger] is what could be wrong with a result that this step has not made now. */
    fun requireRan(danger: String? = null) {
        val end = witness.get().end(path)
        check(end == StepEnd.RAN) {
            val how = when (end) { StepEnd.KEPT -> "Gradle has kept an earlier result"; StepEnd.FAILED -> "it has not come to its end"; else -> "it was left out" }
            "BLOCKED: $path did not run in this build, $how${danger?.let { ". $it" }.orEmpty()}"
        }
    }

    /** The SHA-256 that [file] had when this step was done with it in this build, null if it does not answer for that file. */
    fun left(file: File): String? = witness.get().files(path)[file]

    /** [sha256] is that of the bytes which the caller has read out of [file]. They have to be those that this step has left there in this build. */
    fun requireLeft(file: File, sha256: String) {
        requireRan()
        val left = checkNotNull(left(file)) { "BLOCKED: $path does not answer for ${file.name}" }
        check(left == sha256) { "BLOCKED: ${file.name} is not as $path left it in this build" }
    }

    /** The bytes of [file] as this step has left them in this build, and no others. */
    fun read(file: File): ByteArray {
        requireRan()
        return file.readBytes().also { requireLeft(file, HexFormat.of().formatHex(newSha256().digest(it))) }
    }

    /** That none of the files and folders which this step has declared holds [secret], which it must not see. */
    fun requireBlind(secret: File) {
        val declared = checkNotNull(witness.get().declared(path)) { "BLOCKED: $path does not say what it reads" }
        check(declared.none(secret::startsWith)) { "BLOCKED: $path takes what it should know by itself from ${secret.name}" }
    }
}

/** A task that has worked out itself which bytes it has left, such as an image after its comparison. It is asked behind its last action. */
interface AnswersFor {
    fun answersFor(): Map<File, String>
}

internal fun Project.buildWitness(): Provider<BuildWitness> = gradle.sharedServices.registerIfAbsent("buildWitness", BuildWitness::class.java)

/** Lets this task ask for the words of [task] while it runs. It depends on it, so a failure there stops it before it could ask. */
fun Task.goesBy(task: TaskProvider<out Task>): Step {
    dependsOn(task)
    val witness = project.buildWitness()
    usesService(witness)
    return Step("${project.path.trimEnd(':')}:${task.name}", witness)
}

/**
 * Lets this task leave its words at the [BuildWitness]. It answers for [files] and for what it names itself ([AnswersFor]). With [declared] it also says which files and folders it has declared, for a step that must not
 * see something. Say this behind everything else that the task does: an action that is added later comes behind the last word. What such a one changes does not fit the digests any more, and if it fails the task has failed.
 */
fun Task.witnessed(files: Iterable<File> = emptyList(), declared: Boolean = false) {
    val witness = project.buildWitness()
    usesService(witness)
    inputs.property("witness", witness.map(Asked(path)))
    doFirst(Began(witness))
    doLast(Ended(witness, files.toList(), declared))
}

// Classes and no lambdas: Gradle cannot track the implementation of a Java lambda.
private class Asked(private val task: String) : Transformer<String, BuildWitness> {
    /** The same for every build, so nothing is made anew because of it. */
    override fun transform(witness: BuildWitness): String = "".also { witness.asked(task) }
}

private class Began(private val witness: Provider<BuildWitness>) : Action<Task> {
    override fun execute(task: Task) = witness.get().began(task.path)
}

/** Gradle waits for the workers of an action before it begins the next one. */
private class Ended(private val witness: Provider<BuildWitness>, private val files: List<File>, private val declared: Boolean) : Action<Task> {
    override fun execute(task: Task) = witness.get().ended(task.path, files.associateWith { hash(it.toPath()) } + (task as? AnswersFor)?.answersFor().orEmpty(),
        if (declared) task.inputs.files.files + task.outputs.files.files else null)
}
