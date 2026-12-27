// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask

/**
 * What of this tree the modules of the Store go by. [taken] are the shared modules that their recipes name (`module` and `take` in an app.layers). Two questions, because a menu or the description of a model
 * can move a row of a module without a line of code that the module is built from. The rules stand here and nowhere else: the nightly run of lumen-modules asks `storeModules` too.
 */
internal class StoreNeeds(private val taken: Set<String>) {
    /** A module is built from it, or its tests open it: asked with `assemble check`. */
    fun builds(path: String): Boolean = when {
        !matters(path) -> false
        path.startsWith("apps/core/") -> true
        else -> VENDOR.matchEntire(path)?.let { (_, name, rest) -> name in taken || rest.startsWith("assets/") } ?: false
    }

    /** The menus of the models or the rules of the Store come out of it: asked with `checkLumenOs`. */
    fun places(path: String): Boolean = matters(path) && (path.startsWith("apps/core/") || AppReports.asks(path) || RULES.any(path::startsWith))

    /** The tasks of lumen-modules for these changed files, none if no module goes by any of them. */
    fun tasks(changed: Collection<String>): List<String> =
        (if (changed.any(::builds)) listOf("assemble", "check") else emptyList()) + (if (changed.any(::places)) listOf("checkLumenOs") else emptyList())

    private fun matters(path: String) = "/test/" !in path && !path.endsWith(".md")

    private operator fun MatchResult.component1() = value
    private operator fun MatchResult.component2() = groupValues[1]
    private operator fun MatchResult.component3() = groupValues[2]

    companion object {
        private val VENDOR = Regex("vendors/[^/]+/modules/([^/]+)/(.+)")
        /** The code of the Store that reads a catalog, the reader of the model descriptions, and the task that writes the finished menus. */
        private val RULES = listOf("apps/store/src/", "tools/models/src/main/", "build-logic/src/main/kotlin/org/lumen/gradle/AppReports.kt")
        private val NAMED = Regex("(?:module|take)\\s+(\\S+).*")

        fun of(modules: File) = StoreNeeds(File(modules, "apps/modules").walk().plus(File(modules, "template").walk()).filter { it.name == "app.layers" }
            .flatMap { it.readLines() }.mapNotNull { NAMED.matchEntire(it.trim())?.groupValues?.get(1) }.toSet())
    }
}

/**
 * `storeModules`: whether the modules of Lumen Store still work with what this tree has. They live in a repository of their own that names one commit of this one, so nothing here compiles them. This task
 * asks there with this tree instead, by the tasks of its own checks, and only what has changed since that commit ([StoreNeeds]). When that is nothing, it says so after a few seconds.
 */
@UntrackedTask(because = "it asks another repository")
abstract class StoreModules : DefaultTask() {
    @get:Internal abstract val root: Property<File>
    @get:Internal abstract val place: Property<File>
    /** A checkout of lumen-modules on this computer, whose last commit is taken. */
    @get:Input @get:Optional abstract val checkout: Property<String>
    /** Branches of lumen-modules that follow this change, with a comma between them: the first one that is there. Without any it is main. */
    @get:Input @get:Optional abstract val branch: Property<String>
    /** The tasks that were asked, one in each line, for a workflow: empty when nothing that the modules go by is another one. */
    @get:Internal abstract val answer: Property<File>

    @TaskAction
    fun check() {
        val there = place.get().apply { mkdirs() }
        answer.get().delete()       // no answer of an earlier run stays when this one ends early
        val own = checkout.orNull?.ifBlank { null }?.let { root.get().resolve(it).canonicalFile }
        val from = own?.path ?: URL
        val asked = branch.orNull.orEmpty().split(',').filter { it.isNotBlank() }
        val ref = when {
            own != null -> asked.firstOrNull()?.let { "refs/heads/$it" } ?: "HEAD"
            else -> asked.map { "refs/heads/$it" }.firstOrNull { run(there, listOf("git", "ls-remote", "--exit-code", from, it), quiet = true) == 0 } ?: "refs/heads/main"
        }
        if (!File(there, ".git").exists()) need(there, "git", "init", "-q")
        need(there, "git", "fetch", "-q", "--depth", "1", from, ref)
        need(there, "git", "checkout", "-q", "--detach", "--force", "FETCH_HEAD")
        need(there, "git", "clean", "-fdq", "-e", "build", "-e", ".gradle")
        logger.lifecycle("lumen-modules $ref of $from")
        // the commit that lumen-modules is built with. When nothing that a module can take is another one since, there is nothing to ask
        val pinned = File(there, "gradle.properties").readLines().firstOrNull { it.startsWith("lumenOsCommit=") }?.substringAfter('=')?.trim()
            ?: throw GradleException("gradle.properties of lumen-modules $ref names no lumenOsCommit: that branch is older than the change that took its copy of the shared parts away. Ask one that has it, -PmodulesBranch=<branch>")
        val here = root.get()
        val known = run(here, listOf("git", "cat-file", "-e", "$pinned^{commit}"), quiet = true) == 0 || run(here, listOf("git", "fetch", "-q", "--depth", "1", LUMEN_OS, pinned), quiet = true) == 0
        // the files as they lie here, committed or not. A commit that nobody can get any more says nothing, so everything is asked
        val changed = mutableListOf<String>()
        val tasks = when {
            !known || run(here, listOf("git", "diff", "--name-only", "--no-renames", "-z", pinned), quiet = true) { changed += it.split('\u0000').filter(String::isNotEmpty) } != 0 -> listOf("assemble", "check", "checkLumenOs")
            else -> StoreNeeds.of(there).tasks(changed)
        }
        answer.get().writeText(tasks.joinToString("") { "$it\n" })
        if (tasks.isEmpty()) {
            logger.lifecycle("What the modules go by is as in the Lumen OS that lumen-modules is built with.")
            return
        }
        logger.lifecycle("Asked with this tree: ${tasks.joinToString(" ")}")
        need(there, "./gradlew", "--no-daemon", "--console=plain", "--continue", *tasks.toTypedArray(), "-PlumenOs=$here",
            why = "A module of the Store does not work with this tree. Either this change leaves what a published module uses as it is, or lumen-modules follows it on a branch of the same name")
    }

    private fun need(where: File, vararg words: String, why: String? = null) {
        val code = run(where, words.toList(), quiet = false)
        if (code != 0) throw GradleException(why ?: "${words.joinToString(" ")} ended with $code in $where")
    }

    private fun run(where: File, words: List<String>, quiet: Boolean, said: (String) -> Unit = {}): Int {
        val process = ProcessBuilder(words).directory(where).redirectErrorStream(true).apply { environment()["JAVA_HOME"] = System.getProperty("java.home") }.start()
        process.outputStream.close()
        process.inputStream.bufferedReader().forEachLine { if (!quiet) logger.lifecycle(it) else said(it) }
        return process.waitFor()
    }

    companion object {
        const val URL = "https://github.com/Project-Lumen-OS/lumen-modules.git"
        const val LUMEN_OS = "https://github.com/Project-Lumen-OS/lumen-os.git"
    }
}
