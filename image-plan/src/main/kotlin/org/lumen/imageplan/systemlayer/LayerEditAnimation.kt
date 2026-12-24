// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.util.zip.CRC32

/** One entry of an archive, as the directory of the archive has it. */
internal class LayerZipEntry(val name: String, val stored: Boolean, private val content: () -> ByteArray) {
    /** Only of a stored entry. */
    fun bytes(): ByteArray = content()
}

/** The entries of a small archive in memory, in the order of its directory. */
internal fun layerZip(name: String, archive: ByteArray): List<LayerZipEntry> {
    val all = ByteBuffer.wrap(archive).order(LITTLE_ENDIAN)
    fun short(at: Int) = all.getShort(at).toInt() and 0xffff
    val end = (archive.size - 22 downTo maxOf(0, archive.size - 22 - 0xffff)).firstOrNull { all.getInt(it) == 0x06054b50 && it + 22 + short(it + 20) == archive.size } ?: layerRefuse("$name: no zip")
    var at = all.getInt(end + 16)
    return List(short(end + 10)) {
        layerDemand(at in 0..end - 46 && all.getInt(at) == 0x02014b50) { "$name: damaged directory" }
        val (nameLength, extra, comment) = listOf(short(at + 28), short(at + 30), short(at + 32))
        layerDemand(at + 46 + nameLength + extra + comment <= end) { "$name: damaged directory" }
        val entry = String(archive, at + 46, nameLength, Charsets.UTF_8)
        val (method, crc, packed) = listOf(short(at + 10), all.getInt(at + 16), all.getInt(at + 20))
        val size = all.getInt(at + 24)
        val local = all.getInt(at + 42)
        at += 46 + nameLength + extra + comment
        LayerZipEntry(entry, method == 0) {
            layerDemand(method == 0 && size == packed && size >= 0 && local in 0..end - 30 && all.getInt(local) == 0x04034b50) { "$name: $entry is not stored" }
            val from = local + 30 + short(local + 26) + short(local + 28)
            layerDemand(size <= end - from && CRC32().apply { update(archive, from, size) }.value.toInt() == crc) { "$name: $entry is damaged" }
            archive.copyOfRange(from, from + size)
        }
    }.also { layerDemand(at == end) { "$name: damaged directory" } }
}

/**
 * The boot animation as the player of Android 14 takes it: it reads stored entries only and plays the sound of the first part. Without
 * that sound a cold start is silent.
 */
internal object LayerEditAnimation {
    private const val SOUND = "part0/audio.wav"
    private val seconds = 2.0..3.5

    /** One line for everything that the player would not take. */
    fun problems(animation: ByteArray): List<String> {
        val entries = layerZip("boot animation", animation)
        val problems = mutableListOf<String>()
        if (entries.firstOrNull()?.name != "desc.txt") problems += "desc.txt is not the first entry"
        entries.filter { !it.stored }.let { if (it.isNotEmpty()) problems += "${it.size} entries are not stored, first ${it.first().name}" }
        val sounds = entries.filter { it.name.lowercase().endsWith(".wav") }
        if (sounds.map { it.name } != listOf(SOUND)) problems += "the sounds are ${sounds.map { it.name }}, not $SOUND alone"
        else if (sounds.single().stored) problems += sound(sounds.single().bytes())
        return problems
    }

    /** The chunks up to the data, as the player walks over them. */
    private fun sound(wav: ByteArray): List<String> {
        val all = ByteBuffer.wrap(wav).order(LITTLE_ENDIAN)
        fun word(at: Int) = String(wav, at, 4, Charsets.ISO_8859_1)
        if (wav.size < 12 || word(0) != "RIFF" || word(8) != "WAVE") return listOf("$SOUND is no WAVE file")
        var at = 12L
        var format: ByteBuffer? = null
        while (at + 8 <= wav.size) {
            val chunk = at.toInt()
            val size = all.getInt(chunk + 4).toLong() and 0xffffffff
            at += 8
            if (word(chunk) == "fmt ") {
                if (size < 16 || at + 16 > wav.size) return listOf("$SOUND has a short format")
                format = all.slice(chunk + 8, 16).order(LITTLE_ENDIAN)
            } else if (word(chunk) == "data") {
                val (kind, channels, bits) = listOf(0, 2, 14).map { (format ?: return listOf("$SOUND has data before its format")).getShort(it).toInt() }
                val rate = format!!.getInt(4).toLong() and 0xffffffff
                val frame = format.getShort(12).toInt() and 0xffff
                if (size > wav.size - at || rate == 0L || frame == 0) return listOf("$SOUND is damaged")
                val length = size / (frame * rate).toDouble()
                return listOfNotNull("$SOUND is not 16 bit PCM with 48 kHz in stereo".takeIf { listOf(kind, channels, bits) != listOf(1, 2, 16) || rate != 48000L },
                    "$SOUND lasts $length s, not ${seconds.start} to ${seconds.endInclusive} s".takeIf { length !in seconds })
            }
            at += size + size % 2
        }
        return listOf("$SOUND has no data")
    }
}
