// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxreceipt

import org.gradle.api.Action
import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.UntrackedTask
import org.lumen.gradle.erofs.packwire.PackWirePlanInput
import org.lumen.gradle.suite.AnswersFor
import org.lumen.gradle.suite.Step
import org.lumen.gradle.suite.goesBy
import org.lumen.gradle.suite.witnessed
import java.io.File

/**
 * Refuses unless the metadata stage, /60 and /53 ran in this build and left exactly these files, and the archive
 * is the one the current inventory requires. Has no output on purpose: a file could outlive a later refusal. It answers for every file that it
 * has read and accepted, the archive among them, so whoever packs the archive knows whether he has the same ones.
 */
@UntrackedTask(because = "Read the archive and the current inputs again before every use")
abstract class PaxReceiptVerify : DefaultTask(), AnswersFor {
    /** Destination of the /60 task. */
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val archiveDirectory: DirectoryProperty

    // The files of the current metadata stage, never a copy made or named by /60.
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val inventory: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val declarations: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val fsConfig: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val fileContexts: RegularFileProperty

    /** layout.txt of PackWireLayout. */
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val layoutRecord: RegularFileProperty

    /** Layout, base and partition that the approved plan gives [modelId]. */
    @get:Nested abstract val plan: PackWirePlanInput

    /** Record of packwirePrepare. */
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val packwireRecord: RegularFileProperty

    @get:Input abstract val modelId: Property<String>
    @get:Input abstract val epochSeconds: Property<Long>

    /** The reference declared for /60, from that declaration and not from the receipt. */
    @get:Input @get:Optional abstract val archiveSha256: Property<String>

    private var metadata: Step? = null
    private var paxstream: Step? = null
    private var packwire: Step? = null
    private var accepted: Map<File, String>? = null

    internal fun bindSteps(metadata: TaskProvider<out Task>, paxstream: TaskProvider<out Task>, packwire: TaskProvider<out Task>) {
        this.metadata = goesBy(metadata)
        this.paxstream = goesBy(paxstream)
        this.packwire = goesBy(packwire)
    }

    @TaskAction
    fun verify() {
        accepted = null
        val (metadata, paxstream, packwire) = listOf(metadata, paxstream, packwire).map { checkNotNull(it) { "Use registerPaxReceipt" } }
        // An excluded or disabled step leaves the files of an earlier build in place, which may agree with each other.
        for (step in listOf(metadata, paxstream, packwire)) step.requireRan()
        val directory = archiveDirectory.get().asFile
        fun path(property: RegularFileProperty) = property.get().asFile.toPath()
        val binding = PaxReceiptContract.verify(directory.toPath(), PaxReceiptInputs(
            path(inventory), path(declarations), path(fsConfig), path(fileContexts), path(layoutRecord),
            plan.current(layoutRecord), path(packwireRecord),
            modelId.get(), epochSeconds.get(), archiveSha256.orNull))
        // What was read just now is what each step has left in this build. The archive goes by its receipt, which names its SHA-256 and those of the four documents that it was made of, and the
        // packwire record names those of the metadata. Both were compared above.
        fun Step.hasLeft(file: File) = requireLeft(file, binding.read.getValue(file.toPath()))
        for (document in listOf(inventory, declarations, fsConfig, fileContexts, layoutRecord)) metadata.hasLeft(document.get().asFile)
        paxstream.hasLeft(directory.resolve(PaxReceiptContract.RECEIPT))
        packwire.hasLeft(packwireRecord.get().asFile)
        plan.requireLeft(binding.read.getValue(path(plan.record)))
        accepted = binding.read.mapKeys { (file, _) -> file.toFile() }
        logger.lifecycle("PAXRECEIPT model=${modelId.get()} layout=${binding.layoutId} entries=${binding.entries} " +
            "size=${binding.archiveSize} archive=${binding.archiveSha256} approval=none")
    }

    override fun answersFor(): Map<File, String> = accepted.orEmpty()
}

/**
 * Registers paxReceiptVerify_<model>. [metadata] writes the inventory, the declarations, both metadata files and the
 * layout record of this model, [paxstream] is its /60 task and [packwire] its packwirePrepare. [plan] writes the approved
 * plan of the model as its only output and runs without the other three. Each of them is [witnessed] with these files, [paxstream] with its receipt, and [plan] also with what it has declared.
 * [chain] stands before the model in the name, as in registerPackWire.
 */
fun Project.registerPaxReceipt(
    modelId: String, plan: TaskProvider<out Task>,
    metadata: TaskProvider<out Task>, paxstream: TaskProvider<out Task>, packwire: TaskProvider<out Task>,
    chain: String = "", configure: Action<PaxReceiptVerify>,
): TaskProvider<PaxReceiptVerify> =
    tasks.register("paxReceiptVerify_" + (chain + modelId).replace(Regex("[-.]"), "_"), PaxReceiptVerify::class.java) {
        it.group = "verification"
        it.description = "Check that the PAX archive of $modelId belongs to the current inventory, not an approval"
        it.modelId.set(modelId)
        it.modelId.disallowChanges()
        it.plan.bind(it, plan)
        it.bindSteps(metadata, paxstream, packwire)
        configure.execute(it)
        it.witnessed()
    }

/** For whatever reads the archive next: runs after the check and refuses when the check was excluded or skipped. A dependency alone is not enough for that. */
fun Task.requirePaxReceipt(receipt: TaskProvider<PaxReceiptVerify>): Step {
    val step = goesBy(receipt)
    // Not a lambda: Gradle cannot track the implementation of a Java lambda.
    doFirst(object : Action<Task> {
        override fun execute(task: Task) = step.requireRan()
    })
    return step
}
