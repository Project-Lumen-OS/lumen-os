// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * `updaterTargets`: the Target.java of every target spec of the one updater app (apps/updater/README.md), written by
 * the same program the recipes run when they assemble the app (apps/updater/tools/UpdaterTarget.java, line `gen` of
 * tools/devices/assemble_app.py): `apps/updater/target.spec` to `<out>/neutral/Target.java`,
 * `devices/<code>/apps/updater/target.spec` to `<out>/<code>/Target.java`. A spec the program refuses fails the task;
 * part of `guards`. The gates never read these files: they assemble the app themselves.
 */
abstract class UpdaterTargets : DefaultTask() {
    @get:Internal
    abstract val gsi: Property<File>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val program: Property<File>

    /** Every target spec and every devices/<code>/model.toml (its ota table: the compressed-snapshot list reads them). */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val data: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun run() {
        val root = gsi.get()
        val java = File(System.getProperty("java.home"), "bin/java").path
        val done = mutableListOf<String>()
        for (spec in data.files) {
            if (spec.name != "target.spec") continue
            val rel = root.toPath().relativize(spec.toPath()).toString().replace(File.separatorChar, '/')
            val name = if (rel == "apps/updater/target.spec") "neutral" else rel.split("/")[1]
            val errFile = File(temporaryDir, "$name.err")
            val proc = ProcessBuilder(java, program.get().path, rel, "--root", root.path).directory(root)
                .redirectError(errFile).start()
            val out = proc.inputStream.readBytes()
            if (proc.waitFor() != 0) throw GradleException("$rel: ${errFile.readText().trim()}")
            val dest = File(outputDir.get().asFile, "$name/Target.java")
            dest.parentFile.mkdirs()
            dest.writeBytes(out)
            done += name
        }
        if (done.isEmpty()) throw GradleException("no target spec (apps/updater/target.spec)")
        logger.lifecycle("updater targets: ${done.joinToString(" ")} -> ${outputDir.get().asFile}")
    }
}
