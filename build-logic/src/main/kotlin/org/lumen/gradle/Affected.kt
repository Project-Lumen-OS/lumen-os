// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.artifacts.ProjectDependency
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.SourceSet
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import org.gradle.api.tasks.testing.Test

/** A file of the checkout that a change has touched. [gone]: it was there before and is not any more. */
internal data class Change(val path: String, val gone: Boolean = false)

/** A project with tests: the files and folders of the checkout that it is made of or opens, whether it asks what the packages of all models are made of, and the projects that it takes classes of. */
internal class Asker(val name: String, val reads: Set<String>, val asksModels: Boolean = false, val needs: Set<String> = emptySet()) {
    fun reads(path: String) = reads.any { path == it || path.startsWith("$it/") } || asksModels && AppReports.asks(path)
}

/**
 * What a change can break: the [modules] whose tests have to run, and whether the packages of the apps ([apps]) have to be made. [whole] is the reason if that is everything. Nobody keeps a list for this: a module
 * says what it reads by its recipe and by the words `lumen` and `scripts` of its build script, which are the inputs of its tasks too. A file that nobody has named is a question to everybody.
 */
internal class Affected(val modules: Set<String>, val apps: Boolean, val whole: String? = null) {
    fun report(all: Set<String>): String = when {
        whole != null -> "Everything is asked: $whole.\n"
        else -> {
            fun names(some: Collection<String>) = some.sorted().joinToString(", ").ifEmpty { "none" }
            "Asked for this change: ${names(modules)}. The packages of the apps are ${if (apps) "made" else "left out"}.\n\nLeft out, because it touches nothing that they read: ${names(all - modules)}.\n"
        }
    }

    companion object {
        /** What goes into the build itself. A change there can change any answer. */
        private val BUILD = listOf("build-logic/", "gradle/", "image-plan/packaging-tasks/", "image-plan/src/main/kotlin/org/lumen/imageplan/appsource/", "tools/container/", "tools/models/", "inputs.lock")
        private val APPS = listOf("apps/", "devices/", "keys/public/", "vendors/")
        private const val PLAN = "image-plan/"
        /** The project with the tests of the programs behind the images. No package is made of its files. */
        private const val IMAGE_TESTS = "image-plan/test/"
        private val TEXTS = listOf("changes/", "docs/", "LICENSES/")

        /** Words that people read. The guards of the tree read all of them, and a module only those that it names. */
        private fun isText(path: String) = path.endsWith(".md") || TEXTS.any(path::startsWith)

        fun of(changes: List<Change>, askers: Collection<Asker>): Affected {
            val touched = mutableSetOf<String>()
            var apps = false
            fun everything(why: String) = Affected(askers.map { it.name }.toSet(), true, why)
            for ((path, gone) in changes) {
                if (BUILD.any(path::startsWith)) return everything("$path is a part of the build")
                // Whoever has read it by a pattern does not name it any more.
                if (gone && !path.endsWith(".java") && !isText(path)) return everything("$path is gone, and nobody can say who has read it")
                val here = askers.filter { it.reads(path) }
                if (here.isEmpty() && !isText(path) && (APPS + PLAN).none(path::startsWith)) return everything("nobody has named $path")
                touched += here.map { it.name }
                if (!isText(path) && !path.startsWith(IMAGE_TESTS) && (APPS + PLAN).any(path::startsWith)) apps = true
            }
            do { val more = touched.addAll(askers.filter { asker -> asker.needs.any(touched::contains) }.map { it.name }) } while (more)
            return Affected(touched, apps)
        }

        /** The words of `git diff --name-status --no-renames -z`. */
        fun changes(answer: String): List<Change> = answer.split('\u0000').filter { it.isNotEmpty() }.chunked(2).map { (state, path) -> Change(path, state == "D") }

        private const val KEY = "lumenAffected"

        /** The answer for this build: what lies between the commit -Psince and this one, or everything without it. Asked when all projects are configured. */
        fun of(root: Project): Affected = root.extensions.run { findByName(KEY) as Affected? ?: find(root).also { add(Affected::class.java, KEY, it) } }

        /** The projects with tests of their own, but for those of the images, which take as long as a third of all others. They are the row images, and every change asks them. */
        fun modules(root: Project): List<Project> = root.subprojects.filter { (it.plugins.hasPlugin(HostTestPlugin::class.java) || it.plugins.hasPlugin(KotlinPlugin::class.java)) && it.path != ":image-plan-test" }

        private fun find(root: Project): Affected {
            val all = modules(root)
            fun everything(why: String) = Affected(all.map { it.path }.toSet(), true, why)
            val since = root.providers.gradleProperty("since").orNull?.takeIf { it.isNotBlank() } ?: return everything("no -Psince names an earlier commit")
            val git = root.providers.exec {
                commandLine("git", "-C", root.rootDir.path, "diff", "--name-status", "--no-renames", "-z", since, "HEAD", "--")
                isIgnoreExitValue = true
            }
            if (git.result.get().exitValue != 0) return everything("there is no commit $since here")
            val found = of(changes(git.standardOutput.asText.get()), all.map { asker(root, it) })
            // A tool in Kotlin reads what it likes, so it is always there, and the cache answers for it where nothing has changed.
            return Affected(found.modules + all.filterNot(::isModule).map { it.path }, found.apps, found.whole)
        }

        private fun isModule(p: Project) = p.extensions.findByName("lumen") != null || p.extensions.findByName("scripts") != null

        private fun asker(root: Project, p: Project): Asker {
            p.tasks.withType(Test::class.java).toList()       // each names its files while it is configured
            val lumen = p.extensions.findByName("lumen") as LumenExtension?
            // what `main` is made of has been named already
            val sources = p.extensions.getByType(SourceSetContainer::class.java).filter { it.name != SourceSet.MAIN_SOURCE_SET_NAME }.flatMap { it.java.srcDirs } + p.projectDir
            val named = lumen?.reads.orEmpty() + (p.extensions.findByName("scripts") as Scripts?)?.named.orEmpty()
            val folders = sources.filter { it.startsWith(root.rootDir) }.map { it.relativeTo(root.rootDir).invariantSeparatorsPath }
            val needs = p.configurations.flatMap { it.dependencies.withType(ProjectDependency::class.java) }.map { it.path }
            return Asker(p.path, folders.toSet() + named, lumen?.asksModels == true, needs.toSet())
        }
    }
}

/** `affected`: what of the modules and packages the change since -Psince touches, for people and for the page of a run on GitHub. */
@UntrackedTask(because = "it speaks to whoever looks on")
abstract class AffectedReport : DefaultTask() {
    @get:Input abstract val text: Property<String>
    @get:OutputFile abstract val page: RegularFileProperty

    init {
        text.set(project.provider { Affected.of(project).report(Affected.modules(project).map { it.path }.toSet()) })
    }

    @TaskAction
    fun say() {
        page.get().asFile.writeText(text.get())
        logger.lifecycle(text.get())
    }
}
