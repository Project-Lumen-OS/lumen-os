// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * The rules of a release are the programs of one commit, which the form of the private repository names, see forms/stage.yml. The tables of the models come from main, so a new model or the next beta
 * needs no other commit there. A change of the programs does, and this says when.
 */
internal object RulesBehind {
    /** The programs that judge and make a release, what builds them, and the list of the classes of older Stores that may run beside them. */
    private val programs = listOf(".github/workflows/stage.yml", "image-plan/ci/src", ":(glob)image-plan/ci/*.sh", ":(glob)image-plan/ci/*.kts", "image-plan/src/main", "image-plan/src/packaging", "release/src/main", "release/build.gradle.kts", "tools/models/src/main",
        "tools/sign/src/main", "build-logic", "gradle", "settings.gradle.kts", "build.gradle.kts", "apps/store/readers.tsv")
    private const val MAIN = "refs/remotes/origin/main"

    /** How many commits between [pin] and [main] have changed one of these programs in the clone [checkout], null if Git cannot say it. */
    fun count(checkout: Path, pin: String, main: String = MAIN): Int? = git(checkout, "rev-list", "--count", "--no-merges", "$pin..$main", "--", *programs.toTypedArray())?.trim()?.toIntOrNull()

    /** The commit of [name] in the clone [checkout], null without one. */
    fun commit(checkout: Path, name: String): String? = git(checkout, "rev-parse", "--verify", "--quiet", "$name^{commit}")?.trim()?.takeIf(COMMIT::matches)
    fun onMain(checkout: Path, commit: String): Boolean = git(checkout, "merge-base", "--is-ancestor", commit, MAIN) != null

    fun difference(pin: String, main: String) = "https://github.com/${ImageCaller.PUBLIC}/compare/$pin...$main"

    /** One line for the report of a stage if main has newer programs than the commit that this stage runs. It is no fault: the owner decides when he takes them. */
    fun said(env: Map<String, String>, checkout: Path): List<String> {
        if (env["GITHUB_ACTIONS"].isNullOrBlank()) return emptyList()
        val (pin, main) = (commit(checkout, "HEAD") ?: return emptyList()) to (commit(checkout, MAIN) ?: return emptyList())
        val behind = count(checkout, pin)?.takeIf { it > 0 } ?: return emptyList()
        return listOf("the programs of this stage are those of ${pin.take(12)}, and $behind newer changes of them on main wait for the owner: ${difference(pin, main)}")
    }

    private fun git(checkout: Path, vararg words: String): String? {
        if (!Files.exists(checkout.resolve(".git"))) return null
        val process = ProcessBuilder(listOf("git", "-C", "$checkout") + words).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        process.outputStream.close()
        val said = process.inputStream.bufferedReader().readText()
        return said.takeIf { process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0 }
    }
    private val COMMIT = Regex("[0-9a-f]{40}")
}
