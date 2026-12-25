// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.packwire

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
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.UntrackedTask
import org.lumen.gradle.erofs.ErofsProfile
import org.lumen.gradle.erofs.PreparedErofsIdentity
import org.lumen.gradle.erofs.declarePreparedErofsIdentity
import java.nio.file.Files
import java.nio.file.StandardOpenOption.CREATE_NEW

/** Inputs common to the record and the refusal. Runs no executable and grants nothing. */
abstract class PackWireTask : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val preparedTree: DirectoryProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val fsConfig: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val fileContexts: RegularFileProperty

    /** layout.txt written by PackWireLayout of image-plan together with both metadata files. */
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val layoutRecord: RegularFileProperty

    /** Layout, base and partition that the approved plan gives this model. */
    @get:Nested abstract val plan: PackWirePlanInput
    @get:Input abstract val profile: Property<ErofsProfile>
    @get:Input abstract val mkfsSha256: Property<String>
    @get:Input abstract val fsckSha256: Property<String>

    @get:Input val treeCensus: String get() = packWireCensus(preparedTree.get().asFile.toPath())

    private var identity: PreparedErofsIdentity? = null

    internal fun bindIdentity(value: PreparedErofsIdentity, planned: TaskProvider<out Task>) {
        identity = value
        inputs.declarePreparedErofsIdentity(value)
        plan.bind(planned, project.layout)
        notCompatibleWithConfigurationCache("Reads the outcome of the plan task")
    }

    internal fun bindInputs() = PackWireSource(
        preparedTree.get().asFile.toPath(), fsConfig.get().asFile.toPath(), fileContexts.get().asFile.toPath(),
        layoutRecord.get().asFile.toPath(), plan.current(layoutRecord), checkNotNull(identity) { "Use registerPackWire" },
        profile.get(), mkfsSha256.get(), fsckSha256.get(),
    ).bind()
}

/**
 * Never UP-TO-DATE. AppTree gives every staged file the same time, and Gradle takes other content of the same length in the
 * same place for the old one. The record would keep the treeSha256 of the tree before, and the receipt check then refuses
 * every later run of this model.
 */
@UntrackedTask(because = "Read the tree itself: Gradle trusts the size and time of its files")
abstract class PackWirePrepare : PackWireTask() {
    @get:OutputFile abstract val record: RegularFileProperty

    @TaskAction
    fun prepare() {
        val file = record.get().asFile.toPath()
        // A refused run must not leave the record of an earlier one.
        Files.deleteIfExists(file)
        Files.writeString(file, bindInputs().render(), CREATE_NEW)
    }
}

@UntrackedTask(because = "Read the current inputs again before every packaging attempt")
abstract class PackWireRequireMetadata : PackWireTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val record: RegularFileProperty

    @TaskAction
    fun requireMetadata() {
        val binding = bindInputs()
        require(Files.readString(record.get().asFile.toPath()) == binding.render()) { "Stale packwire record" }
        binding.requireNoLoss()
    }
}

class PackWireTasks internal constructor(
    val identity: PreparedErofsIdentity,
    val prepare: TaskProvider<PackWirePrepare>,
    val requireMetadata: TaskProvider<PackWireRequireMetadata>,
)

/**
 * Registers packwirePrepare_<model> and packwireRequireMetadata_<model> from one declaration. [plan] writes the approved
 * plan of the same model as its only output and runs without the delivery. [chain] stands before the model in every name, for a
 * second delivery of a model in the same build.
 */
fun Project.registerPackWire(
    identity: PreparedErofsIdentity, plan: TaskProvider<out Task>, chain: String = "", configure: Action<PackWireTask>,
): PackWireTasks {
    val model = identity.target.modelId
    val suffix = (chain + model).replace(Regex("[-.]"), "_")
    val prepare = tasks.register("packwirePrepare_$suffix", PackWirePrepare::class.java) {
        it.group = "verification"
        it.description = "Bind the checked packaging inputs of $model, not an approval"
        it.bindIdentity(identity, plan)
        configure.execute(it)
        it.record.set(layout.buildDirectory.file("packwire/$chain$model.txt"))
    }
    val requireMetadata = tasks.register("packwireRequireMetadata_$suffix", PackWireRequireMetadata::class.java) {
        it.group = "verification"
        it.description = "Refuse to package $model if the backend would lose Android metadata"
        it.bindIdentity(identity, plan)
        configure.execute(it)
        it.record.set(prepare.flatMap { task -> task.record })
    }
    return PackWireTasks(identity, prepare, requireMetadata)
}
