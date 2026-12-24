// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Files
import java.nio.file.Path

/**
 * What the compiler notes in the compiled boot classes of a base. If they were compiled for another garbage collector than the one
 * of the device, every first start would compile them again.
 */
internal object LayerEditOat {
    private const val PAGE = 4096
    private const val SIZE = 64
    private const val LIMIT = 64L shl 20
    private val head = Regex("oat\n[0-9]{3}\u0000", RegexOption.DOT_MATCHES_ALL)

    /** The note [key] of an .oat file of Android 14: its header lies at the start of a page and has the size of the notes, then the notes. */
    fun note(compiled: Path, key: String): String {
        val name = compiled.fileName
        layerDemand(Files.isRegularFile(compiled) && Files.size(compiled) <= LIMIT) { "$name: no compiled classes" }
        val found = text("$name", Files.readAllBytes(compiled)).split("\u0000$key\u0000")
        layerDemand(found.size == 2 && '\u0000' in found[1]) { "$name: not one note $key" }
        return found[1].substringBefore('\u0000')
    }

    /** All notes of such a file, a key and its value each. */
    fun notes(name: String, bytes: ByteArray): Map<String, String> {
        val cells = text(name, bytes).drop(1).removeSuffix("\u0000").split('\u0000')
        layerDemand(cells.size % 2 == 0) { "$name: damaged notes" }
        val notes = cells.chunked(2).associate { (key, value) -> key to value }
        layerDemand(notes.size == cells.size / 2) { "$name: a note stands twice" }
        return notes
    }

    /** What such a file was made for, by its header: the version of its form, the instruction set and the features of the CPU. */
    fun target(name: String, bytes: ByteArray): String {
        val start = start(name, bytes)
        val (set, features) = listOf(12, 16).map { ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN).getInt(start + it) }
        return "version ${String(bytes, start + 4, 3, Charsets.ISO_8859_1)}, instruction set $set, CPU features $features"
    }

    private fun start(name: String, bytes: ByteArray): Int = (0 until bytes.size - SIZE - 4 step PAGE).filter { head.matches(String(bytes, it, 8, Charsets.ISO_8859_1)) }.singleOrNull() ?: layerRefuse("$name: not one header")

    /** The notes with a zero byte before each key and behind each value. */
    private fun text(name: String, bytes: ByteArray): String {
        val start = start(name, bytes)
        val from = start + SIZE + 4
        val size = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN).getInt(start + SIZE)
        layerDemand(size in 1..bytes.size - from) { "$name: damaged header" }
        return "\u0000" + String(bytes, from, size, Charsets.ISO_8859_1)
    }
}
