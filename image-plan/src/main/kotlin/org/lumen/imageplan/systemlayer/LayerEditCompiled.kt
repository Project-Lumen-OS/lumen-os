// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * The compiled code of a package that the image brings beside it. Android takes it only if it was made against the boot classes of this
 * base and from exactly this package. Otherwise it says nothing and runs the package without it, so both are asked before. It does not
 * compare the features of the CPU: code for another one runs until it comes to an instruction that the device does not have.
 */
internal object LayerEditCompiled {
    /** One code file of a package, with the checksum that the archive has for it. */
    internal class Dex(val name: String, val checksum: Int)

    /** The notes that have to be the ones of a package that the base itself has. The last three are compared with it. */
    private val shared = listOf("apex-versions", "bootclasspath", "bootclasspath-checksums", "concurrent-copying", "debuggable")
    /** The command line of the compiler would bring the paths of the build host into the image. */
    private const val COMMAND = "dex2oat-cmdline"
    private const val LOCAL = 30
    private const val DEX = "dex\n"
    private const val SECTION = 12
    private const val VDEX = "vdex027\u0000"
    private const val BASE = "the compiled package of the base"
    private const val TARGET = 0x01010270
    private const val OWN = 30

    /** The code files in the order in which Android loads them. The compiled code has no copy, so each lies in the package as it is, at a multiple of four bytes. */
    fun dexes(apk: Path): List<Dex> {
        val entries = ZipFile(apk.toFile()).use { zip -> zip.entries().asSequence().filter { Regex("classes[0-9]*\\.dex").matches(it.name) }.toList() }
        val names = entries.map { it.name }
        layerDemand(names.isNotEmpty() && names.toSet() == names.indices.map { "classes${if (it == 0) "" else "${it + 1}"}.dex" }.toSet()) { "${apk.fileName}: code files $names" }
        val starts = starts(apk)
        for (entry in entries) layerDemand(entry.method == ZipEntry.STORED && starts.getValue(entry.name) % 4 == 0L) { "${apk.fileName}: ${entry.name} is compressed or not aligned" }
        return entries.sortedBy { number(it.name) }.map { Dex(it.name, it.crc.toInt()) }
    }

    /**
     * The code was made for a package without a shared library, and Android compares that. A package names its libraries itself, and one for an
     * older Android than 11 gets some that it does not name.
     */
    fun requireAlone(apk: Path) {
        var target = 0
        LayerManifest.read(apk) { tag ->
            when (tag.name) {
                "uses-library", "uses-static-library", "uses-sdk-library" -> layerRefuse("the package needs a shared library")
                "uses-sdk" -> target = tag.number(TARGET, "targetSdkVersion") ?: 0
            }
        }
        layerDemand(target >= OWN) { "${apk.fileName}: the package is for Android API $target" }
    }

    private fun number(name: String) = name.removePrefix("classes").removeSuffix(".dex").ifEmpty { "1" }.toInt()

    /** Where the content of each entry begins. */
    private fun starts(apk: Path): Map<String, Long> = RandomAccessFile(apk.toFile(), "r").use { file ->
        fun read(at: Long, size: Int) = ByteArray(size).also { file.seek(at); file.readFully(it) }.let { ByteBuffer.wrap(it).order(LITTLE_ENDIAN) }
        val tail = minOf(file.length(), 65557L).toInt()
        val end = read(file.length() - tail, tail)
        val at = (tail - 22 downTo 0).firstOrNull { end.getInt(it) == 0x06054b50 && it + 22 + (end.getShort(it + 20).toInt() and 0xffff) == tail } ?: layerRefuse("${apk.fileName}: no archive")
        val list = read(end.getInt(at + 16).toLong() and 0xffffffffL, end.getInt(at + 12))
        val starts = mutableMapOf<String, Long>()
        var entry = 0
        while (entry < list.capacity()) {
            fun short(at: Int) = list.getShort(entry + at).toInt() and 0xffff
            val local = list.getInt(entry + 42).toLong() and 0xffffffffL
            val head = read(local, LOCAL)
            starts[String(list.array(), entry + 46, short(28), Charsets.UTF_8)] = local + LOCAL + (head.getShort(26).toInt() and 0xffff) + (head.getShort(28).toInt() and 0xffff)
            entry += 46 + short(28) + short(30) + short(32)
        }
        starts
    }

    /** The .odex: made as [filter] says, for the CPU and against the boot classes that [reference], a compiled package of the base, was made for, and for [dexes] at [place]. */
    fun odex(name: String, bytes: ByteArray, place: String, dexes: List<Dex>, filter: String, reference: ByteArray) {
        val (made, wanted) = LayerEditOat.target(name, bytes) to LayerEditOat.target(BASE, reference)
        layerDemand(made == wanted) { "$name: is for $made, not for $wanted" }
        val notes = LayerEditOat.notes(name, bytes)
        val known = LayerEditOat.notes(BASE, reference)
        fun same(key: String, wanted: String?) = layerDemand(notes[key] == wanted) { "$name: $key is ${notes[key]}, not $wanted" }
        for (key in shared) same(key, known[key] ?: layerRefuse("$BASE has no $key"))
        same("compiler-filter", filter)
        same("classpath", "PCL[]")
        same("compilation-reason", "prebuilt")
        same(COMMAND, null)
        val text = String(bytes, Charsets.ISO_8859_1)
        for (dex in dexes) {
            // The length of the place, the place, the first eight bytes of the code file and its checksum.
            val at = (place + if (dex.name == "classes.dex") "" else "!${dex.name}").let { "${int(it.length)}$it$DEX" }
            val found = text.indexOf(at)
            layerDemand(found >= 0 && text.indexOf(at, found + 1) < 0) { "$name: not one entry for ${dex.name} of $place" }
            layerDemand(text.startsWith(int(dex.checksum), found + at.length + 8 - DEX.length)) { "$name: was made from another ${dex.name}" }
        }
        layerDemand(text.split("$place!").size + text.split("$place$DEX").size - 2 == dexes.size) { "$name: has code of more files than the package" }
    }

    /** The .vdex: its first part has the checksum of every code file, and it has no copy of them. */
    fun vdex(name: String, bytes: ByteArray, dexes: List<Dex>) {
        val data = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)
        layerDemand(bytes.size > VDEX.length + 4 + 4 * SECTION && String(bytes, 0, VDEX.length, Charsets.ISO_8859_1) == VDEX && data.getInt(VDEX.length) == 4) { "$name: not a file of this Android" }
        fun section(kind: Int) = (VDEX.length + 4 + kind * SECTION).let { at -> layerDemand(data.getInt(at) == kind) { "$name: damaged header" }; data.getInt(at + 4) to data.getInt(at + 8) }
        val (from, size) = section(0)
        layerDemand(from >= 0 && size >= 0 && from.toLong() + size <= bytes.size && size % 4 == 0) { "$name: damaged header" }
        layerDemand((0 until size / 4).map { data.getInt(from + 4 * it) } == dexes.map { it.checksum }) { "$name: was made from another package" }
        layerDemand(section(1).second == 0) { "$name: has a copy of the code files" }
    }

    private fun int(value: Int) = String(ByteBuffer.allocate(4).order(LITTLE_ENDIAN).putInt(value).array(), Charsets.ISO_8859_1)
}
