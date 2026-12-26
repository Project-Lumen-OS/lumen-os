// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.base

import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import org.lumen.gradle.inputs.InputStore

/**
 * `otaTools`: the input `ota-tools` of inputs.lock with its row there, out of a finished Android build in [build]: the programs that make an update package and read one, with the libraries that they load.
 * Whatever the build does not have, such as the C library, comes from the computer. The same programs give the same archive.
 */
@DisableCachingByDefault(because = "the Android build lies outside of the repository")
abstract class OtaToolsTask : DefaultTask() {
    @get:Internal abstract val build: Property<File>
    @get:Internal abstract val out: Property<File>

    @TaskAction
    fun pack() {
        val host = File(build.orNull ?: throw GradleException("otaTools needs -PbaseOut=<the finished build of delta_generator and ota_extractor>, see docs/RELEASE.md"), "host/linux-x86")
        val archive = File(temporaryDir, "tools.tar")
        archive.outputStream().buffered().use { OtaTools.archive(OtaTools.files(host), it) }
        val content = InputStore.sha256(archive)
        val packed = File(out.get().apply { mkdirs() }, "ota-tools-${content.take(12)}.tar.zst")
        val code = ProcessBuilder("zstd", "-19", "--quiet", "--force", archive.path, "-o", packed.path).inheritIO().start().waitFor()
        if (code != 0) throw GradleException("zstd ended with $code")
        logger.lifecycle("$packed\nIts row in inputs.lock:\n" + listOf("ota-tools", packed.name, packed.length(), InputStore.sha256(packed), archive.length(), content).joinToString("\t"))
    }
}

internal object OtaTools {
    private val programs = listOf("bin/delta_generator", "bin/ota_extractor")

    /** The programs and every library of [host] that one of them loads, by their names there. */
    fun files(host: File): Map<String, File> {
        val found = sortedMapOf<String, File>()
        val left = ArrayDeque(programs)
        while (left.isNotEmpty()) {
            val name = left.removeFirst()
            if (name in found) continue
            val file = File(host, name)
            if (!file.isFile) throw GradleException("the build has no $file")
            found[name] = file
            needed(file.readBytes(), name).map { "lib64/$it" }.filterTo(left) { File(host, it).isFile }
        }
        return found
    }

    /** What a program for 64 bit loads: the entries DT_NEEDED of its dynamic section. */
    fun needed(bytes: ByteArray, name: String): List<String> {
        val all = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)
        if (bytes.size < 64 || all.getInt(0) != 0x464c457f || all.get(4).toInt() != 2) throw GradleException("$name is no program for 64 bit")
        val heads = List(all.getShort(56).toInt()) { all.slice(all.getLong(32).toInt() + it * all.getShort(54), 56).order(LITTLE_ENDIAN) }
        val dynamic = heads.firstOrNull { it.getInt(0) == 2 } ?: return emptyList()
        val words = (0 until dynamic.getLong(32) step 16).map { at -> (dynamic.getLong(8) + at).toInt().let { all.getLong(it) to all.getLong(it + 8) } }.takeWhile { it.first != 0L }
        val table = words.first { it.first == 5L }.second
        // The table is named by its address in the memory, and a loaded part says where that lies in the file.
        val part = heads.first { it.getInt(0) == 1 && table >= it.getLong(16) && table < it.getLong(16) + it.getLong(32) }
        return words.filter { it.first == 1L }.map { (_, at) -> (table - part.getLong(16) + part.getLong(8) + at).toInt().let { from -> String(bytes, from, bytes.drop(from).indexOf(0), Charsets.US_ASCII) } }
    }

    /** A tar file with [files] in the order of their names, everything runnable by everybody, of nobody and of no day. */
    fun archive(files: Map<String, File>, out: OutputStream) {
        var size = 0L
        fun head(name: String, length: Long, kind: Char) {
            val head = ByteArray(512)
            fun put(at: Int, text: String) = text.toByteArray(Charsets.US_ASCII).copyInto(head, at)
            put(0, name); put(100, "0000755\u0000"); put(108, "0000000\u0000"); put(116, "0000000\u0000"); put(124, "%011o\u0000".format(length)); put(136, "00000000000\u0000"); put(148, "        ")
            put(156, "$kind"); put(257, "ustar\u000000")
            put(148, "%06o\u0000 ".format(head.sumOf { it.toInt() and 0xff }))
            out.write(head)
            size += head.size
        }
        for ((folder, inside) in files.entries.groupBy { it.key.substringBefore('/') }.toSortedMap()) {
            head("$folder/", 0, '5')
            for ((name, file) in inside) {
                head(name, file.length(), '0')
                file.inputStream().use { it.transferTo(out) }
                val fill = ((512 - file.length() % 512) % 512).toInt()
                out.write(ByteArray(fill))
                size += file.length() + fill
            }
        }
        out.write(ByteArray(((size + 1024 + BLOCK - 1) / BLOCK * BLOCK - size).toInt()))
    }

    /** tar writes whole blocks of twenty records. */
    private const val BLOCK = 10240L
}
