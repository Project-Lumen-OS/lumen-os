// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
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
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

/** A question about the apps to the program that assembles them, `AppReport.kt` of image-plan. */
abstract class AppQuestion : DefaultTask() {
    @get:Inject protected abstract val processes: ExecOperations
    @get:Inject protected abstract val storage: FileSystemOperations
    @get:Classpath abstract val program: ConfigurableFileCollection

    /** What the answer depends on. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories abstract val sources: ConfigurableFileCollection
    @get:Internal abstract val root: Property<File>

    init {
        val library = requireNotNull(project.gradle.gradleHomeDir).resolve("lib").listFiles().orEmpty().single { Regex("kotlin-stdlib-[0-9.]+\\.jar").matches(it.name) }
        root.convention(project.rootDir)
        val parsers = listOf("gson", "tomlj").map { project.dependencies.create(HostTestPlugin.coords(HostTestPlugin.catalog(project), it)) }
        program.from(project.files(File(project.rootDir, "image-plan/build/classes/plan.jar"), library).builtBy(":image-plan:compileImagePlan"), project.configurations.detachedConfiguration(*parsers.toTypedArray()))
    }

    /** The files of the apps but for these. */
    protected fun without(vararg patterns: String) = project.fileTree(project.rootDir) {
        include("apps/**", "devices/**", "keys/public/**", "vendors/**")
        exclude("apps/sdk/**", "**/build/**", "**/test/**", "**/*.md", *patterns)
    }

    /** The folders of [words] are made new. */
    protected fun ask(vararg words: Any) {
        val folders = words.filterIsInstance<File>()
        storage.delete { delete(folders) }
        folders.forEach(File::mkdirs)
        processes.javaexec {
            classpath = program
            mainClass.set("org.lumen.imageplan.appsource.AppReportKt")
            args(listOf(root.get()) + words)
        }
    }
}

/** What the packages of all models are made of. One task of the root build, for the tests of every module that asks something of every model. */
@CacheableTask
abstract class AppReports : AppQuestion() {
    /** MODEL/menu.json, the finished menu of each model, and recipes.tsv, every recipe as it reads for each. */
    @get:OutputDirectory abstract val models: DirectoryProperty

    /** MODEL/APP.xml, the finished manifests, and -/APP.xml of an app that is the same for all models. */
    @get:OutputDirectory abstract val manifests: DirectoryProperty

    init {
        description = "the finished menus and manifests of every model and the recipes of its apps, for the tests"
        // Recipes, menus, manifests and names. No source file goes into one of the reports.
        sources.from(without("**/*.java"))
    }

    @TaskAction
    fun write() = ask(models.get().asFile, manifests.get().asFile)

    companion object {
        const val TASK = "appReports"
        private val places = listOf("apps/", "devices/", "keys/public/", "vendors/")

        /** Whether a change of [path] can change a report. */
        fun asks(path: String): Boolean = path.startsWith("image-plan/src/main/") || places.any(path::startsWith) && !path.endsWith(".java") && !path.endsWith(".md") && "/test/" !in path

        fun register(p: Project, out: File) = p.tasks.register(TASK, AppReports::class.java) {
            models.set(File(out, "app-reports/models"))
            manifests.set(File(out, "app-reports/manifests"))
        }
    }
}

/** The sources of the package that [model] gets of [app], for the tests of an app whose classes the image makes of its data. */
@CacheableTask
abstract class AppSources : AppQuestion() {
    @get:Input abstract val model: Property<String>
    @get:Input abstract val app: Property<String>
    @get:OutputDirectory abstract val tree: DirectoryProperty

    init { sources.from(without()) }

    @TaskAction
    fun write() = ask(model.get(), app.get(), tree.get().asFile)
}
