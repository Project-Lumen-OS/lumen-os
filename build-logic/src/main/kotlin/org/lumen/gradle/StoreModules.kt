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
 * `storeModules`: whether the modules of Lumen Store still work with what this tree has. They live in a repository of their own that names one commit of this one, so nothing here compiles them. This task
 * builds and tests all modules there with this tree instead, with the same command as its own checks. When no shared part is another one since that commit, it says so after a few seconds.
 */
@UntrackedTask(because = "it asks another repository")
abstract class StoreModules : DefaultTask() {
    @get:Internal abstract val root: Property<File>
    @get:Internal abstract val place: Property<File>
    /** A checkout of lumen-modules on this computer, whose last commit is taken. */
    @get:Input @get:Optional abstract val checkout: Property<String>
    /** A branch of lumen-modules that follows this change. Without such a branch it is main. */
    @get:Input @get:Optional abstract val branch: Property<String>

    @TaskAction
    fun check() {
        val there = place.get().apply { mkdirs() }
        val own = checkout.orNull?.ifBlank { null }?.let { root.get().resolve(it).canonicalFile }
        val from = own?.path ?: URL
        val asked = branch.orNull?.ifBlank { null }
        val ref = when {
            own != null -> asked?.let { "refs/heads/$it" } ?: "HEAD"
            asked != null && run(there, listOf("git", "ls-remote", "--exit-code", from, "refs/heads/$asked"), quiet = true) == 0 -> "refs/heads/$asked"
            else -> "refs/heads/main"
        }
        if (!File(there, ".git").exists()) need(there, "git", "init", "-q")
        need(there, "git", "fetch", "-q", "--depth", "1", from, ref)
        need(there, "git", "checkout", "-q", "--detach", "--force", "FETCH_HEAD")
        need(there, "git", "clean", "-fdq", "-e", "build", "-e", ".gradle")
        logger.lifecycle("lumen-modules $ref of $from")
        // the commit that lumen-modules is built with. When nothing that a module can take is another one since, there is nothing to ask
        val pinned = File(there, "gradle.properties").readLines().firstOrNull { it.startsWith("lumenOsCommit=") }?.substringAfter('=')?.trim()
            ?: throw GradleException("gradle.properties of lumen-modules $ref names no lumenOsCommit")
        val here = root.get()
        val known = run(here, listOf("git", "cat-file", "-e", "$pinned^{commit}"), quiet = true) == 0 || run(here, listOf("git", "fetch", "-q", "--depth", "1", LUMEN_OS, pinned), quiet = true) == 0
        if (known && run(here, listOf("git", "diff", "--quiet", pinned, "--", "apps/core", "vendors/xgimi/modules/lumen-hdr-mt9681", ":(exclude,glob)**/test/**"), quiet = true) == 0) {
            logger.lifecycle("The shared parts are those that lumen-modules is built with.")
            return
        }
        need(there, "./gradlew", "--no-daemon", "--console=plain", "--continue", "assemble", "check", "-PlumenOs=$here",
            why = "A module of the Store does not work with this tree. Either this change leaves what a published module uses as it is, or lumen-modules follows it on a branch of the same name")
    }

    private fun need(where: File, vararg words: String, why: String? = null) {
        val code = run(where, words.toList(), quiet = false)
        if (code != 0) throw GradleException(why ?: "${words.joinToString(" ")} ended with $code in $where")
    }

    private fun run(where: File, words: List<String>, quiet: Boolean): Int {
        val process = ProcessBuilder(words).directory(where).redirectErrorStream(true).apply { environment()["JAVA_HOME"] = System.getProperty("java.home") }.start()
        process.outputStream.close()
        process.inputStream.bufferedReader().forEachLine { if (!quiet) logger.lifecycle(it) }
        return process.waitFor()
    }

    companion object {
        const val URL = "https://github.com/Project-Lumen-OS/lumen-modules.git"
        const val LUMEN_OS = "https://github.com/Project-Lumen-OS/lumen-os.git"
    }
}
