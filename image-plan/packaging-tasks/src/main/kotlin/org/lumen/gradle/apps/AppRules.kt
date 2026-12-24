// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import java.io.ByteArrayOutputStream
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

/**
 * The rules of tools/apps/rules.py: the keys of the remote, the rows of the menus, and above all which calls an app may send to the vendor interface of a
 * projector. No package is made of sources that break one. With [packages] the last question is asked about finished packages.
 */
@CacheableTask
abstract class AppRules : DefaultTask() {
    @get:Inject protected abstract val processes: ExecOperations

    /** The output of assembleApps. */
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories abstract val sources: DirectoryProperty

    /** The programs, and the tables of the models and of the vendor interfaces that they read, by their places in the checkout. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories abstract val tables: ConfigurableFileCollection
    @get:Internal abstract val checkout: DirectoryProperty

    /** The packages that are asked. Without any all that are assembled. */
    @get:Input abstract val keys: ListProperty<String>

    /** If there are any, only those of [keys] that the images of these models have. The others are not made then. */
    @get:Input abstract val models: SetProperty<String>
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val packages: ConfigurableFileCollection
    @get:Internal abstract val packageDirectory: DirectoryProperty

    /** Its program dexdump reads the classes. */
    @get:Internal abstract val sdk: DirectoryProperty
    @get:OutputFile abstract val answer: RegularFileProperty

    @TaskAction
    fun ask() {
        val said = ByteArrayOutputStream()
        val own = if (models.get().isEmpty()) keys.get() else packagesOf(sources.get().file("reports/packages.tsv").asFile.readText(), models.get()).intersect(keys.get().toSet()).sorted()
        val words = mutableListOf<Any>("python3", "-B", checkout.get().file("tools/apps/rules.py"), "--sources", sources.get().asFile)
        if (!packages.isEmpty) words.addAll(listOf("--packages", packageDirectory.get().asFile))
        val ended = processes.exec {
            it.commandLine(words + own)
            it.workingDir(checkout.get())
            if (sdk.isPresent) it.environment("BUILD_TOOLS", sdk.get().dir("build-tools/36.0.0").asFile)
            it.standardOutput = said
            it.errorOutput = said
            it.isIgnoreExitValue = true
        }
        val text = said.toString(Charsets.UTF_8)
        if (ended.exitValue != 0) throw GradleException(text.trim())
        answer.get().asFile.writeText(text)
        logger.lifecycle(text.trim())
    }
}
