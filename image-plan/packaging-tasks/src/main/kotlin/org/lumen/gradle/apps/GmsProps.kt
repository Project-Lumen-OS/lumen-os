// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

/**
 * The Google sign-in helper of the images, compiled out of `lineage/gmsprops/src` by the NDK for both processors. The same sources and the same NDK give the same
 * bytes on every computer, so each of the four files has to have its SHA-256 of `devices/_image/gmsprops/gmsprops.sha256`. Nothing is left if one of them has not.
 */
@CacheableTask
abstract class GmsProps : DefaultTask() {
    @get:Inject protected abstract val processes: ExecOperations
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories abstract val sources: DirectoryProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val digests: RegularFileProperty
    @get:Internal abstract val ndk: DirectoryProperty

    /** The version of android-sdk.lock. The digests of what came out say the rest. */
    @get:Input abstract val revision: Property<String>
    @get:OutputDirectory abstract val destination: DirectoryProperty

    @TaskAction
    fun build() {
        val out = destination.get().asFile.fresh()
        val place = ndk.get().asFile
        val found = place.resolve("source.properties").takeIf(File::isFile)?.readLines()?.firstOrNull { it.startsWith("Pkg.Revision") }?.substringAfter('=')?.trim()
        if (found != revision.get()) throw GradleException("BLOCKED: ${if (found == null) "there is no NDK in $place" else "the NDK in $place is $found"}. The sign-in helper of the images takes " +
            "${revision.get()}, the one of android-sdk.lock: ./gradlew sdk fetches it, and -PimageNdk=<directory> names another place")
        try {
            val want = GmsFiles.digests(digests.get().asFile.readText())
            val source = sources.get().asFile
            for ((arch, target) in GmsFiles.TARGETS) for (library in listOf(true, false)) {
                val file = out.resolve(GmsFiles.name(arch, library))
                tool(place, "clang", GmsFiles.call(source, target, library, file))
                if (!library) tool(place, "llvm-strip", listOf("--strip-unneeded", "$file"))
                else GmsFiles.exports(tool(place, "llvm-nm", listOf("-D", "--defined-only", "$file"))).let { if (it != GmsFiles.EXPORTS) throw GradleException("${file.name} exports $it and not ${GmsFiles.EXPORTS}") }
            }
            val faults = GmsFiles.faults(want, out.sorted().associate { (name, file) -> name to file.readBytes() })
            if (faults.isNotEmpty()) throw GradleException("The sign-in helper is not the recorded one: ${faults.joinToString("; ")}")
        } catch (failure: Exception) {
            out.erase()
            throw failure
        }
        for ((name, file) in out.sorted()) logger.lifecycle("GMSPROPS ${GmsFiles.sha256(file.readBytes())} $name")
    }

    private fun tool(ndk: File, name: String, words: List<String>): String = ByteArrayOutputStream().also { said ->
        processes.exec {
            it.commandLine(listOf("${ndk.resolve("toolchains/llvm/prebuilt/linux-x86_64/bin/$name")}") + words)
            it.standardOutput = said
        }
    }.toString(Charsets.UTF_8)
}

/** What is asked of the four files, apart from the compiler. */
internal object GmsFiles {
    /** API 29: both need only what every base of Android 14 has. */
    val TARGETS = linkedMapOf("arm" to "armv7a-linux-androideabi29", "arm64" to "aarch64-linux-android29")
    /** The names have the processor in them, because a recipe names no two files alike. In the image it is gone. */
    fun name(arch: String, library: Boolean) = if (library) "liblumen_gmsprops-$arch.so" else "lumen_gmsprops-$arch"
    val NAMES = TARGETS.keys.flatMap { listOf(name(it, true), name(it, false)) }
    val EXPORTS = listOf("__system_property_get", "__system_property_read", "__system_property_read_callback")

    /** The words for clang. They and the order of the files are part of the recorded bytes. */
    fun call(source: File, target: String, library: Boolean, file: File): List<String> = listOf("--target=$target", "-O2", "-std=c11", "-Wall", "-Wextra", "-Werror", "-Wno-unused-parameter",
        "-ffile-prefix-map=${source.parentFile}=.", "-Wl,--build-id=sha1") +
        (if (library) listOf("-shared", "-fPIC", "-fvisibility=hidden", "-Wl,--exclude-libs,ALL", "-Wl,-z,relro,-z,now", "-Wl,--version-script=${source.resolve("exports.map")}", "-llog", "-ldl")
        else listOf("-fPIE", "-pie", "-Wl,-z,relro,-z,now", "-llog")) + listOf("-o", "$file") +
        (if (library) listOf("conf", "hook") else listOf("conf", "checkin", "init")).map { "${source.resolve("gmsprops_$it.c")}" }

    /** The table of the recorded digests: each of the four files once and nothing else. */
    fun digests(text: String): Map<String, String> {
        val rows = text.lines().filter { it.isNotEmpty() }.map { row -> Regex("([0-9a-f]{64})  (\\S+)").matchEntire(row)?.destructured ?: throw GradleException("no row of a digest: $row") }.map { (sha256, name) -> name to sha256 }
        if (rows.map { it.first }.sorted() != NAMES.sorted()) throw GradleException("the digests are about ${rows.map { it.first }} and not about $NAMES")
        return rows.toMap()
    }

    /** The names of code in the answer of llvm-nm. */
    fun exports(table: String): List<String> = table.lines().map { it.trim().split(' ') }.filter { it.size > 2 && it[it.size - 2] in listOf("T", "W") }.map { it.last() }.sorted()

    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun faults(want: Map<String, String>, made: Map<String, ByteArray>): List<String> = (want.keys + made.keys).sorted().mapNotNull { name ->
        val bytes = made[name]
        when {
            bytes == null -> "$name is missing"
            name !in want -> "$name is not asked for"
            sha256(bytes) != want[name] -> "$name has the SHA-256 ${sha256(bytes)}, recorded is ${want[name]}"
            else -> null
        }
    }
}
