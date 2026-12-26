// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import java.io.OutputStream
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

/** The program behind tools/apps/app, for the tests that need it. image-plan compiles it, unless `-Plumen.apps=CLASSPATH` names one that is there already. */
object AppsProgram {
    const val VARIABLE = "LUMEN_APPS"

    private fun given(p: Project): String? = p.providers.gradleProperty("lumen.apps").orNull

    /** What a test that needs the program waits for. */
    fun tasks(p: Project): List<String> = if (given(p) == null) listOf(":image-plan:scriptsProgram") else emptyList()

    fun classPath(p: Project): String {
        given(p)?.let { return it }
        val library = requireNotNull(p.gradle.gradleHomeDir).resolve("lib").listFiles().orEmpty().single { Regex("kotlin-stdlib-[0-9.]+\\.jar").matches(it.name) }
        return listOf(File(p.rootDir, "image-plan/build/classes/plan.jar"), library).joinToString(File.pathSeparator)
    }

    fun files(p: Project): ConfigurableFileCollection = p.files(classPath(p).split(File.pathSeparator)).builtBy(tasks(p))
}

/** What the packages of all models are made of, by the program that assembles them. One task of the root build, for the tests of every module that asks something of every model. */
@CacheableTask
abstract class AppReports : DefaultTask() {
    @get:Inject protected abstract val processes: ExecOperations
    @get:Inject protected abstract val storage: FileSystemOperations
    @get:Classpath abstract val program: ConfigurableFileCollection

    /** Recipes, menus, manifests and names. No source file and no test goes into one of the reports. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories abstract val sources: ConfigurableFileCollection
    @get:Internal abstract val root: Property<File>

    /** MODEL/menu.json, the finished menu of each model, and recipes.tsv, every recipe as it reads for each. */
    @get:OutputDirectory abstract val models: DirectoryProperty

    /** MODEL/APP.xml, the finished manifests, and -/APP.xml of an app that is the same for all models. */
    @get:OutputDirectory abstract val manifests: DirectoryProperty

    @TaskAction
    fun write() {
        val (menus, declared) = listOf(models, manifests).map { it.get().asFile }
        storage.delete { delete(menus, declared) }
        listOf(menus, declared).forEach(File::mkdirs)
        ask("menus", menus.path)
        File(menus, "recipes.tsv").outputStream().use { ask("every-recipe", to = it) }
        ask("manifests", declared.path)
    }

    private fun ask(vararg words: String, to: OutputStream? = null) {
        processes.exec {
            commandLine(listOf("sh", "tools/apps/app") + words)
            workingDir = root.get()
            environment(mapOf(AppsProgram.VARIABLE to program.asPath, "JAVA_HOME" to System.getProperty("java.home")))
            to?.let { standardOutput = it }
        }
    }

    companion object {
        const val TASK = "appReports"

        fun register(p: Project, out: File) = p.tasks.register(TASK, AppReports::class.java) {
            description = "the finished menus and manifests of every model and the recipes of its apps, for the tests"
            root.set(p.rootDir)
            program.from(AppsProgram.files(p))
            sources.from(p.fileTree(p.rootDir) {
                include("apps/**", "devices/**", "vendors/**")
                exclude("apps/sdk/**", "apps/third_party/**", "**/build/**", "**/test/**", "**/*.java", "**/*.md")
            })
            models.set(File(out, "app-reports/models"))
            manifests.set(File(out, "app-reports/manifests"))
        }
    }
}
