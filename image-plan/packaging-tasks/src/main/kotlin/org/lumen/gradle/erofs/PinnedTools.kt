// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit
import org.lumen.imageplan.digest

/**
 * A program or library with its pin, the SHA-256 of the one that makes a release. [library] is the one that decides bytes of an image together with the program. [release] is where the real file comes from:
 * every refusal of it ends with that, because whoever has to install it may not know the file. [found] is another one only for a checking build, see [installed].
 */
internal class ToolPin(val name: String, val sha: String, private val directory: Path = Path.of("/usr/bin"), val library: ToolPin? = null, private val release: String? = null, private val found: String = sha) {
    val path: Path = directory.resolve(name)
    val wanted = release?.let { ". Wanted: $path of $it" }.orEmpty()

    /**
     * For a checking build, which takes the program or library of this computer whatever its version is. The packer runs twice and every node of the image is compared, so
     * another version can make other bytes but no other content unseen. The same pin if it is the pinned one, null if it is not there at all.
     */
    fun installed(): ToolPin? {
        val real = runCatching { path.toRealPath() }.getOrNull()?.takeIf { Files.isRegularFile(it) } ?: return null
        val own = library?.installed()
        val now = digest(real)
        return if (now == found && own === library) this else ToolPin(name, sha, directory, own, release, now)
    }

    /** Why no release is made with this one, null if it is the pinned one. */
    fun other(): String? = if (found == sha) null else "$name is another one than ${release ?: "the pinned one"}, its SHA-256 is $found"

    private fun need(ok: Boolean, what: String) = require(ok) { "BLOCKED: $what$wanted" }

    /** Runs it in [directory], see [launch]. Its bytes and those of its library are the pinned ones, or those that [installed] has found. */
    fun run(directory: Path, limit: Duration, arguments: List<String>, variables: Map<String, String> = emptyMap()): Path {
        need(Files.isRegularFile(path, NOFOLLOW_LINKS) && path.toRealPath() == path && Files.isExecutable(path), "$name is missing or no program of its own")
        need(digest(path) == found, "$name has another SHA-256")
        // The loader takes the file that this name leads to, and no variable of the build can name another one.
        library?.run { need(Files.isRegularFile(path) && digest(path.toRealPath()) == found, "$name is missing or has another SHA-256") }
        return launch(directory, name, listOf("$path") + arguments, limit, variables)
    }
}

/** A program that did not do what it was told. The message ends with the last lines that it has printed to [log], which can have any length. */
internal class ToolFailure(what: String, log: Path) : IllegalStateException("BLOCKED: $what\n" + end(log).trimEnd().lines().takeLast(20).joinToString("\n") { it.take(400) }) {
    private companion object {
        fun end(log: Path) = Files.newInputStream(log).use { it.skipNBytes(maxOf(0, Files.size(log) - (1 shl 14))); String(it.readAllBytes()) }
    }
}

/** Starts one program in [directory], without a shell and with nothing but these variables and the given ones. Gives the file with all that it has printed. */
internal fun launch(directory: Path, name: String, command: List<String>, limit: Duration, variables: Map<String, String> = emptyMap()): Path {
    val log = Files.createTempFile(directory, "tool-", ".log")
    val home = Files.createDirectories(directory.resolve("home"))
    val builder = ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true).redirectOutput(log.toFile())
    builder.environment().apply { clear(); putAll(mapOf("LC_ALL" to "C", "TZ" to "UTC", "HOME" to "$home", "TMPDIR" to "$home") + variables) }
    val process = builder.start()
    try {
        process.outputStream.close()
        if (!process.waitFor(limit.toMillis(), TimeUnit.MILLISECONDS)) throw ToolFailure("$name did not end in $limit", log)
        if (process.exitValue() != 0) throw ToolFailure("$name exited ${process.exitValue()}", log)
        return log
    } finally {
        if (process.isAlive) process.destroyForcibly().waitFor(5, TimeUnit.SECONDS)
    }
}

/** What a packer leaves for the check of its image: the [image] and the rows of the answers that only the packer knows. */
internal class Packed(val image: Path, val rows: List<List<String>>)
