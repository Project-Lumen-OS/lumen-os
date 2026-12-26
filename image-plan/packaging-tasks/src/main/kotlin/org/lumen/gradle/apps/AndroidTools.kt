// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat
import org.gradle.api.GradleException

internal fun sha256(file: File): String = MessageDigest.getInstance("SHA-256").let { digest ->
    DigestInputStream(file.inputStream(), digest).use { it.transferTo(java.io.OutputStream.nullOutputStream()) }
    HexFormat.of().formatHex(digest.digest())
}

/** The programs of the Android SDK, in the folder where android-sdk.lock puts them. */
internal const val BUILD_TOOLS = "build-tools/36.0.0"

/** The files of the Android SDK that a package is made with, by their names in android-tools.lock. */
internal class SdkFiles(sdk: File) {
    private val tools = sdk.resolve(BUILD_TOOLS)
    private val platform = sdk.resolve("platforms/android-34")
    val android = platform.resolve("android.jar")
    val core = platform.resolve("core-for-system-modules.jar")
    val aapt2 = tools.resolve("aapt2")
    val zipalign = tools.resolve("zipalign")
    val d8 = tools.resolve("lib/d8.jar")
    val all = mapOf("platform" to android, "core" to core, "aapt2" to aapt2, "zipalign" to zipalign, "d8" to d8, "cxx" to tools.resolve("lib64/libc++.so"))

    /** Another version of a tool makes other packages out of the same sources, and nobody would see why. */
    fun require(lock: File) {
        val rows = lock.readLines().map { it.split('\t') }.associateBy { it[0] }
        val faults = all.mapNotNull { (name, file) ->
            val row = rows[name] ?: throw GradleException("$lock has no row for $name")
            when {
                !file.isFile -> "$file is missing"
                file.length() != row[4].toLong() || sha256(file) != row[5] -> "$file is not the one of version ${row[2]}"
                else -> null
            }
        }
        if (faults.isNotEmpty()) throw GradleException("The Android SDK does not fit:\n  ${faults.joinToString("\n  ")}\n" +
            "The build needs platform 34 and the build tools ${tools.name} in the versions of android-sdk.lock. ./gradlew sdk fetches both after you have accepted the licence of Google, and -PandroidSdk=<directory> names another SDK, see docs/ENVIRONMENT.md")
    }
}

/** Starts the programs. They see nothing of the environment of the build, so a package does not depend on it. [scratch] is where they work and leave their own files. */
internal class Programs(private val scratch: File) {
    private val jdk = File(System.getProperty("java.home"))

    fun java(program: String, vararg words: Any) = run(jdk.resolve("bin/$program"), *words)

    /** Gives what the program has written. If it fails, its words are the message, because they name the file and the line. */
    fun run(program: File, vararg words: Any, directory: File = scratch): String {
        val builder = ProcessBuilder(listOf(program.path) + words.map { it.toString() }).directory(directory).redirectErrorStream(true)
        builder.environment().run {
            clear()
            putAll(mapOf("HOME" to scratch.path, "TMPDIR" to scratch.path, "LANG" to "C.UTF-8", "TZ" to "UTC", "PATH" to "/usr/bin:/bin"))
        }
        val process = builder.start()
        val text = process.inputStream.bufferedReader().use { it.readText() }
        val code = process.waitFor()
        if (code != 0) throw GradleException("${program.name} ended with $code:\n${text.trim().takeLast(6000)}")
        return text
    }
}

/** A new empty directory. */
internal fun File.fresh(): File = apply {
    erase()
    check(mkdirs()) { "$this cannot be made" }
}

/** Deletes this file or directory. A link in it is only a link: what it leads to stays, which File.deleteRecursively would delete too. */
internal fun File.erase() {
    if (!Files.exists(toPath(), NOFOLLOW_LINKS)) return
    Files.walkFileTree(toPath(), object : SimpleFileVisitor<Path>() {
        override fun visitFile(file: Path, attributes: BasicFileAttributes) = FileVisitResult.CONTINUE.also { Files.delete(file) }

        override fun postVisitDirectory(directory: Path, failure: IOException?) = FileVisitResult.CONTINUE.also { Files.delete(directory) }
    })
}

/** The files below this directory with their paths, in the order of the bytes of the paths, which is the same one on every computer. */
internal fun File.sorted(accept: (String) -> Boolean = { true }): List<Pair<String, File>> =
    if (!isDirectory) emptyList() else walkTopDown().filter { it.isFile }.map { it.relativeTo(this).invariantSeparatorsPath to it }.filter { accept(it.first) }
        .sortedWith { a, b -> java.util.Arrays.compareUnsigned(a.first.encodeToByteArray(), b.first.encodeToByteArray()) }.toList()
