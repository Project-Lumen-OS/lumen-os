// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.CompletableFuture

/** The files and the git of a checkout. */
object Tree {
    class Result(val rc: Int, val out: ByteArray, val err: ByteArray)

    /** Runs a program to its end. What it says about errors is read at the same time, or it would wait for ever once the pipe is full. */
    fun exec(words: List<String>): Result {
        val process = ProcessBuilder(words).start()
        process.outputStream.close()
        val errors = CompletableFuture.supplyAsync { process.errorStream.readAllBytes() }
        val out = process.inputStream.readAllBytes()
        return Result(process.waitFor(), out, errors.get())
    }

    fun git(root: File, vararg words: String): String {
        val said = exec(listOf("git", "-C", root.path) + words)
        if (said.rc != 0) throw ToolError("git ${words.joinToString(" ")} exited ${said.rc}: ${said.err.decodeToString().trim()}")
        return said.out.decodeToString()
    }

    /** Every path that git tracks in [root], or [below] these folders of it. */
    fun tracked(root: File, vararg below: String): Set<String> = git(root, "ls-files", "-z", "--", *below).split('\u0000').filter { it.isNotEmpty() }.toSet()

    fun sha256(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    /** Every file below [top], sorted by its path. A link to a folder is not followed, and no folder with a name of [outside] is looked into. */
    fun files(top: File, outside: Set<String> = emptySet()): List<File> =
        top.walkTopDown().onEnter { it == top || it.name !in outside && !Files.isSymbolicLink(it.toPath()) }.filter { it.isFile }.sortedBy { it.path }.toList()

    /** The place [name], which is said from the folder [folder] on. */
    fun place(folder: String, name: String): String = "${Path.of(folder).resolve(name).normalize()}"
}
