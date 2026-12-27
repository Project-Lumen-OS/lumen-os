// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.localimage

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import javax.inject.Inject
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.process.ExecOperations

/**
 * What Git says about a checkout, in three words: the full commit, its minute as yyyyMMddHHmm in UTC, and [CLEAN] if no file is another one than there. Nothing without Git, as in an unpacked
 * archive of the sources, and nothing for sources that lie inside of another repository, whose commit says nothing about them.
 *
 * A configuration that Gradle keeps depends on these words alone, and not on the list of the files that somebody is changing just now.
 */
abstract class CheckoutCommit : ValueSource<String, CheckoutCommit.Place> {
    interface Place : ValueSourceParameters { val checkout: DirectoryProperty }

    @get:Inject protected abstract val processes: ExecOperations

    override fun obtain(): String? {
        val top = git("rev-parse", "--show-toplevel") ?: return null
        if (File(top).canonicalFile != parameters.checkout.get().asFile.canonicalFile) return null
        val commit = git("log", "-1", "--format=%H %cd", "--date=format-local:%Y%m%d%H%M") ?: return null
        return "$commit ${if (git("status", "--porcelain")?.isEmpty() == true) CLEAN else "changed"}"
    }

    private fun git(vararg words: String): String? = runCatching {
        val said = ByteArrayOutputStream()
        val end = processes.exec {
            it.commandLine(listOf("git", "-C", "${parameters.checkout.get().asFile}") + words)
            it.environment("TZ", "UTC")
            it.standardOutput = said
            it.errorOutput = OutputStream.nullOutputStream()
            it.isIgnoreExitValue = true
        }
        said.toString(Charsets.UTF_8).trim().takeIf { end.exitValue == 0 }
    }.getOrNull()

    companion object { const val CLEAN = "clean" }
}
