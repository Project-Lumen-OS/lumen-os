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
import java.io.File

/**
 * Refuses unless the metadata stage, /60 and /53 completed in this build for exactly these files, and the archive
 * is the one the current inventory requires. Has no output on purpose: a file could outlive a later refusal.
 */
@UntrackedTask(because = "Read the archive and the current inputs again before every use")
abstract class PaxReceiptVerify : DefaultTask() {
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

    private var producers: List<TaskProvider<out Task>> = emptyList()

    internal fun bindProducers(vararg tasks: TaskProvider<out Task>) {
        producers = tasks.toList()
        dependsOn(*tasks)
        notCompatibleWithConfigurationCache("Reads the outcome of its producers")
    }

    @TaskAction
    fun verify() {
        check(producers.size == 3) { "Use registerPaxReceipt" }
        val (metadata, paxstream, packwire) = producers.map { it.get() }
        fun files(vararg properties: RegularFileProperty) = properties.map { it.get().asFile }
        val directory = archiveDirectory.get().asFile
        metadata.requireProducer(files(inventory, declarations, fsConfig, fileContexts, layoutRecord), emptyList())
        paxstream.requireProducer(listOf(PaxReceiptContract.ARCHIVE, PaxReceiptContract.RECEIPT).map(directory::resolve),
            files(inventory, declarations, fsConfig, fileContexts))
        packwire.requireProducer(files(packwireRecord), files(fsConfig, fileContexts, layoutRecord))

        fun path(property: RegularFileProperty) = property.get().asFile.toPath()
        val binding = PaxReceiptContract.verify(directory.toPath(), PaxReceiptInputs(
            path(inventory), path(declarations), path(fsConfig), path(fileContexts), path(layoutRecord),
            plan.current(layoutRecord), path(packwireRecord),
            modelId.get(), epochSeconds.get(), archiveSha256.orNull))
        logger.lifecycle("PAXRECEIPT model=${modelId.get()} layout=${binding.layoutId} entries=${binding.entries} " +
            "size=${binding.archiveSize} archive=${binding.archiveSha256} approval=none")
    }
}

/**
 * Registers paxReceiptVerify_<model>. [metadata] writes the inventory, the declarations, both metadata files and the
 * layout record of this model, [paxstream] is its /60 task and [packwire] its packwirePrepare. [plan] writes the approved
 * plan of the model as its only output and runs without the other three. [chain] stands before the model in the name, as in registerPackWire.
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
        it.plan.bind(plan, layout)
        it.bindProducers(metadata, paxstream, packwire)
        configure.execute(it)
    }

/** For whatever reads the archive next: runs after the check and refuses when the check was excluded or skipped. */
fun Task.requirePaxReceipt(receipt: TaskProvider<PaxReceiptVerify>) {
    dependsOn(receipt)
    notCompatibleWithConfigurationCache("Reads the outcome of the receipt check")
    // Not a lambda: Gradle cannot track the implementation of a Java lambda.
    doFirst(object : Action<Task> {
        override fun execute(task: Task) = receipt.get().requireCompleted()
    })
}

private fun Task.requireCompleted() = check(
    state.executed && state.failure == null && (!state.skipped || state.upToDate || state.skipMessage == "FROM-CACHE")
) { "$path did not complete in this build: ${state.skipMessage ?: "not executed"}" }

/** A dependency alone is not enough: an excluded or disabled task leaves the files of an earlier build in place. */
private fun Task.requireProducer(produced: List<File>, used: List<File>) {
    requireCompleted()
    val declared = outputs.files.files
    check(produced.all { file -> declared.any(file::startsWith) }) { "$path is not the producer of the checked files" }
    check(used.all(inputs.files::contains)) { "$path was not run for the current documents" }
}
