// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.compiled

import org.gradle.api.DefaultTask
import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.lumen.gradle.erofs.PRIVATE_DIR
import org.lumen.gradle.erofs.ToolFailure
import org.lumen.gradle.erofs.checkedRoot
import org.lumen.gradle.erofs.inStage
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import javax.inject.Inject

/**
 * Makes the compiled code of the packages that a layer places beside them, <name>.odex and <name>.vdex in [destination]. The compiler and the boot classes are those of the
 * Android build of the base, in the archive [kit]. The rows of the layer that place the files compare each of them with its package and with the boot classes of the base again.
 */
@CacheableTask
abstract class PackageCompile : DefaultTask() {
    @get:Inject abstract val archives: ArchiveOperations
    @get:Inject abstract val storage: FileSystemOperations

    /** A tar file with dex2oatd64, dexpreopt_arm.sha256, dexpreopt.sh and dexpreopt_arm/. Each of them is pinned in [CompilerPins]. */
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val kit: RegularFileProperty
    /** The packages with their places, see CompileJob. It names files of this computer, so only [packages] counts. */
    @get:Internal abstract val jobs: RegularFileProperty
    @get:OutputDirectory abstract val destination: DirectoryProperty
    /** Replaced only by the checks of this package. */
    @get:Internal internal var pins = CompilerPins()

    /** The place on the device and the SHA-256 of every package. */
    @get:Input val packages: List<String> get() = CompileJob.read(jobs.get().asFile.toPath()).map { "${it.place} ${it.sha256}" }

    @TaskAction
    fun compile() {
        val target = destination.get().asFile.toPath()
        Files.newDirectoryStream(target).use { all -> all.forEach(Files::delete) } // before any refusal: code of other packages must not outlive it
        val stages = temporaryDir.toPath().toRealPath().resolve("stages")
        if (Files.notExists(stages, NOFOLLOW_LINKS)) Files.createDirectory(stages, PRIVATE_DIR)
        inStage(checkedRoot(stages)) { scratch ->
            try {
                val open = Files.createDirectory(scratch.dir.resolve("kit"), PRIVATE_DIR)
                storage.copy {
                    it.from(archives.tarTree(kit))
                    it.into(open.toFile())
                }
                val tool = PackageCompiler(pins, open.resolve("dex2oatd64"), open.resolve("dexpreopt_arm"), open.resolve("dexpreopt_arm.sha256"), open.resolve("dexpreopt.sh"))
                val made = CompileJob.read(jobs.get().asFile.toPath()).flatMap { job -> tool.compile(scratch, job) }
                for (file in made) Files.move(file, target.resolve(file.fileName))
                logger.lifecycle("COMPILED ${made.size} files for ${made.size / 2} packages")
            } catch (failure: ToolFailure) {
                logger.error("$path: ${failure.message}\n" + failure.said().trimEnd().lines().takeLast(20).joinToString("\n") { it.take(400) })
                throw failure
            }
        }
    }
}
