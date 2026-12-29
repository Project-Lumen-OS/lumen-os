// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileTree
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.lumen.gradle.inputs.InputStore

/**
 * The code of an app for the processors of the projectors, by its own program `build_native.sh`, which is a part of its source: whoever has the sources of others and the
 * NDK can start it without this build. The sources come out of `inputs.lock`. Leaves `<abi>/<name>.so`.
 */
@CacheableTask
abstract class NativeLibraries : NdkTask() {
    @get:Input abstract val app: Property<String>

    /** The directory with build_native.sh, its patches and our own sources. */
    @get:Internal abstract val jni: DirectoryProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories
    val sources: Provider<FileTree> get() = jni.map { it.asFileTree }

    /** The directories with the sources of others. They lie beside each other, under the names that build_native.sh knows. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories abstract val others: ConfigurableFileCollection

    @get:Internal abstract val jobs: Property<Int>
    @get:OutputDirectory abstract val destination: DirectoryProperty

    @TaskAction
    fun build() {
        val out = destination.get().asFile.fresh()
        val compiler = compiler()
        val work = temporaryDir.fresh()
        try {
            processes.exec {
                it.commandLine("sh", jni.get().file("build_native.sh").asFile)
                it.environment("ANDROID_NDK", compiler)
                it.environment("THIRD_PARTY", others.files.map { directory -> directory.parentFile }.distinct().single())
                it.environment("OUT", out)
                it.environment("WORK", work)
                it.environment("JOBS", jobs.get())
            }
            val made = out.sorted()
            val faults = made.mapNotNull { (name, file) -> NativeLibrary.fault(name, file.readBytes())?.let { why -> "$name: $why" } } + NativeLibrary.incomplete(made.map { it.first })
            if (faults.isNotEmpty()) throw GradleException("${app.get()}: ${faults.joinToString("; ")}")
            for ((name, file) in made) logger.lifecycle("NATIVE ${InputStore.sha256(file)} $name")
        } catch (failure: Exception) {
            out.erase()
            throw failure
        } finally {
            work.erase()
        }
    }
}

/**
 * The code of an app for the processors of the projectors as its makers have compiled it, out of an archive of `inputs.lock` whose SHA-256 is asked before it is opened. It is held to the same questions as
 * code of our own. Leaves `<abi>/lib<name>.so`.
 */
@CacheableTask
abstract class GivenLibrary : DefaultTask() {
    @get:Input abstract val app: Property<String>

    /** The name for System.loadLibrary: that of the makers may have signs that no library here has. */
    @get:Input abstract val library: Property<String>

    /** One directory with a directory for each processor, and one library in each. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) @get:IgnoreEmptyDirectories abstract val given: ConfigurableFileCollection
    @get:OutputDirectory abstract val destination: DirectoryProperty

    @TaskAction
    fun take() {
        val out = destination.get().asFile.fresh()
        val faults = mutableListOf<String>()
        val files = given.singleFile.sorted()
        for ((abi, libraries) in files.groupBy { it.first.substringBefore('/') }) {
            val name = "$abi/lib${library.get()}.so"
            val file = libraries.singleOrNull()?.second ?: throw GradleException("${app.get()}: $abi has not one library but ${libraries.joinToString { it.first }}")
            NativeLibrary.fault(name, file.readBytes())?.let { faults += "$name: $it" }
            file.copyTo(out.resolve(name).apply { parentFile.mkdirs() })
            logger.lifecycle("NATIVE ${InputStore.sha256(file)} $name")
        }
        faults += NativeLibrary.incomplete(files.map { "${it.first.substringBefore('/')}/lib${library.get()}.so" })
        if (faults.isNotEmpty()) {
            out.erase()
            throw GradleException("${app.get()}: ${faults.joinToString("; ")}")
        }
    }
}

/** The questions to a library before Android has to load it. Nothing of it is run. */
internal object NativeLibrary {
    /** Pages of 16 KB. Android loads a library straight out of the package, and on such a processor only from an address like this. */
    const val PAGE = 16384

    /** The two processors and where their libraries have the same fields: the place, the size of one row and the number of rows of the table of segments, and in a row its offset, address, length, alignment and flags. */
    private enum class Elf(val abi: String, val kind: Int, val machine: Int, val table: Int, val step: Int, val count: Int, val row: Int, val fields: List<Int>, val flags: Int) {
        ARM64("arm64-v8a", 2, 183, 32, 54, 56, 56, listOf(8, 16, 32, 48), 4),
        ARM32("armeabi-v7a", 1, 40, 28, 42, 44, 32, listOf(4, 8, 16, 28), 24),
    }

    /** A projector with a system of 32 bit takes one library, one with 64 bit the other. So an app has each of its libraries for both. */
    fun incomplete(names: List<String>): List<String> {
        val files = names.map { it.substringAfter('/') }.distinct()
        if (files.isEmpty()) return listOf("there is no library")
        return Elf.entries.flatMap { elf -> files.map { "${elf.abi}/$it" } }.filter { it !in names }.map { "$it is missing" }
    }

    /** What is wrong with the library [name], `arm64-v8a/libx.so`, by its headers: another processor than its directory says, not to be loaded, or pages that do not fit. */
    fun fault(name: String, bytes: ByteArray): String? {
        val elf = Elf.entries.singleOrNull { it.abi == name.substringBefore('/') } ?: return "no projector has this processor"
        if (!Regex("[^/]+/lib[A-Za-z0-9_]+[.]so").matches(name)) return "it is no library"
        return Library(elf, bytes).run { header() ?: segments() }
    }

    private class Library(private val elf: Elf, private val bytes: ByteArray) {
        private val data = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)
        private fun half(at: Int) = data.getShort(at).toInt() and 0xffff
        private fun word(at: Int) = data.getInt(at).toLong() and 0xffffffffL
        private fun size(at: Int) = if (elf == Elf.ARM64) data.getLong(at) else word(at)

        fun header(): String? = when {
            bytes.size < 64 || data.getInt(0) != MAGIC || bytes[5].toInt() != 1 || half(16) != SHARED -> "it is no shared library"
            bytes[4].toInt() != elf.kind || half(18) != elf.machine -> "it is for another processor"
            half(elf.step) != elf.row || half(elf.count) == 0 || size(elf.table) !in 0..bytes.size.toLong() - elf.row.toLong() * half(elf.count) -> "its table of segments is broken"
            else -> null
        }

        fun segments(): String? {
            val rows = List(half(elf.count)) { size(elf.table).toInt() + it * elf.row }
            rows.firstNotNullOfOrNull(::segment)?.let { return it }
            val code = rows.any { word(it) == LOAD && word(it + elf.flags) and 1L == 1L }
            return if (code && rows.any { word(it) == DYNAMIC }) null else "it has no code or no dynamic table"
        }

        private fun segment(at: Int): String? {
            val (offset, address, length, align) = elf.fields.map { size(at + it) }
            return when {
                offset < 0 || length < 0 || offset > bytes.size - length -> "a segment ends behind the file"
                word(at) == INTERPRETER -> "it is a program"
                word(at) == LOAD && (align < PAGE || align % PAGE != 0L || (address - offset) % PAGE != 0L) -> "a segment is not aligned to 16 KB"
                else -> null
            }
        }
    }

    private const val MAGIC = 0x464c457f
    private const val SHARED = 3
    private const val LOAD = 1L
    private const val DYNAMIC = 2L
    private const val INTERPRETER = 3L
}
