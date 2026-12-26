// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Path
import java.security.MessageDigest
import org.lumen.release.Refused
import org.lumen.release.hex
import org.lumen.release.need

/** [size] bytes of a file from [start] on: a whole payload, or the one that lies in a package as it is. */
class Slice(val file: Path, val start: Long, val size: Long) {
    constructor(file: Path) : this(file, 0, file.toFile().length())

    fun bytes(at: Long, count: Int): ByteArray = ByteArrayOutputStream(count).also { copy(at, count.toLong(), it) }.toByteArray()

    fun copy(at: Long, count: Long, to: OutputStream) {
        need(at >= 0 && count >= 0 && at <= size - count) { "${file.fileName}: $count bytes at $at of $size" }
        FileChannel.open(file).use { channel ->
            val window = ByteBuffer.allocate(WINDOW)
            var next = start + at
            val end = next + count
            while (next < end) {
                window.clear().limit(minOf(WINDOW.toLong(), end - next).toInt())
                val read = channel.read(window, next)
                need(read > 0) { "${file.fileName} ends too early" }
                to.write(window.array(), 0, read)
                next += read
            }
        }
    }

    fun sha256(): String = MessageDigest.getInstance("SHA-256").also { copy(0, size, into(it)) }.digest().hex()

    companion object {
        private const val WINDOW = 1 shl 20
        /** Whatever is written here goes into [sha]. */
        internal fun into(sha: MessageDigest) = object : OutputStream() {
            override fun write(one: Int) = sha.update(one.toByte())
            override fun write(bytes: ByteArray, from: Int, count: Int) = sha.update(bytes, from, count)
        }
    }
}

/** A message of protocol buffers, read without its schema: which numbers stand for what is said by whoever asks. */
internal class Message(private val raw: ByteArray) {
    /** A field in the order of the message. A number has a [value], everything else [bytes]. [from] and [to] are where the whole of it lies. */
    class Field(val number: Int, val value: Long, val bytes: ByteArray, val from: Int, val to: Int)

    val fields: List<Field>

    init {
        val all = ByteBuffer.wrap(raw)
        fun varint(): Long {
            var value = 0L
            for (shift in 0..63 step 7) {
                need(all.hasRemaining()) { "a damaged payload: a number without its end" }
                val byte = all.get().toInt()
                value = value or ((byte and 0x7f).toLong() shl shift)
                if (byte and 0x80 == 0) return value
            }
            need(false) { "a damaged payload: a number of more than 64 bits" }
            return 0
        }
        fields = buildList {
            while (all.hasRemaining()) {
                val from = all.position()
                val head = varint()
                var value = 0L
                val length = when (val kind = (head and 7).toInt()) {
                    0 -> { value = varint(); 0L }
                    1 -> 8L
                    2 -> varint()
                    5 -> 4L
                    else -> { need(false) { "a damaged payload: a field of the kind $kind" }; 0L }
                }
                need(length in 0..all.remaining()) { "a damaged payload: a field without its end" }
                add(Field((head ushr 3).toInt(), value, ByteArray(length.toInt()).also(all::get), from, all.position()))
            }
        }
    }

    fun has(number: Int) = fields.any { it.number == number }
    /** The first number of this field, null if the message has none. */
    fun number(number: Int): Long? = fields.firstOrNull { it.number == number }?.value
    fun bytes(number: Int): ByteArray? = fields.firstOrNull { it.number == number }?.bytes
    fun text(number: Int): String? = bytes(number)?.decodeToString()
    fun messages(number: Int): List<Message> = fields.filter { it.number == number }.map { Message(it.bytes) }
    /** The fields that [wanted] takes, as they stand in the message. */
    fun part(wanted: (Int) -> Boolean): ByteArray = ByteArrayOutputStream().also { out -> fields.filter { wanted(it.number) }.forEach { out.write(raw, it.from, it.to - it.from) } }.toByteArray()

    companion object {
        fun varint(value: Long): ByteArray {
            val out = ByteArrayOutputStream()
            var rest = value
            while (rest and 0x7f.inv() != 0L) { out.write((rest and 0x7f or 0x80).toInt()); rest = rest ushr 7 }
            out.write(rest.toInt())
            return out.toByteArray()
        }
        /** A field that is a number. */
        fun number(number: Int, value: Long): ByteArray = varint(number.toLong() shl 3) + varint(value)
    }
}

/** The size and the SHA-256 of a whole partition. */
data class Content(val size: Long, val sha256: String)

/** The partitions of the group in super that an update may resize, and how large the group can become. */
data class Group(val name: String, val size: Long, val partitions: List<String>)

/** What the two signatures of a payload are made over. */
class Digests(val payload: ByteArray, val metadata: ByteArray)

/**
 * A payload of update_engine, format 2: a header, its manifest (the message DeltaArchiveManifest), the data. Everything here is read out of the payload itself, and nothing of it is
 * believed because a file beside it says the same.
 */
class Payload(private val source: Slice) {
    private val signed: Int
    private val raw: ByteArray
    private val manifest: Message
    private val partition: Message
    private val dynamic: Message

    init {
        val head = if (source.size < HEADER) ByteBuffer.allocate(HEADER) else ByteBuffer.wrap(source.bytes(0, HEADER))
        need(ByteArray(4).also(head::get).contentEquals(MAGIC) && head.getLong() == MAJOR) { "${source.file.fileName}: no payload of update_engine" }
        val length = head.getLong()
        signed = head.getInt()
        need(length in 1..minOf(LIMIT, source.size - HEADER) && signed >= 0 && signed <= source.size - HEADER - length) { "${source.file.fileName}: a damaged header" }
        raw = source.bytes(HEADER.toLong(), length.toInt())
        manifest = Message(raw)
        val partitions = manifest.messages(13)
        need(partitions.size == 1) { "a payload with ${partitions.size} partitions, and an update has the system alone" }
        partition = partitions.single()
        need(partition.text(1) == SYSTEM) { "a payload for ${partition.text(1)}, and an update has the system alone" }
        need((partition.number(2) ?: 0L) == 0L && !partition.has(3)) { "a payload that starts a program behind the installation" }
        dynamic = manifest.bytes(15)?.let(::Message) ?: Message(ByteArray(0))
    }

    /** The system that it installs. update_engine compares it with what it has written. */
    val new: Content = content(7) ?: throw Refused("a payload that does not say what it installs")
    /** The system that it starts from, null for a whole one. */
    val old: Content? = content(6)
    /** Without this word a system without the partitions that the payload does not name would be left behind, the one with the files of the projector among them. */
    val partial: Boolean = manifest.number(16) == 1L
    /** Nothing older than this is installed over it. */
    val timestamp: Long? = manifest.number(14)
    /** The same for the partition, which a partial update needs. */
    val version: String? = partition.text(17)
    val groups: List<Group> = dynamic.messages(1).map { group -> Group(group.text(1).orEmpty(), group.number(2) ?: 0, group.fields.filter { it.number == 3 }.map { it.bytes.decodeToString() }) }
    val snapshots: Boolean = dynamic.number(2) == 1L
    /** How the snapshots are compressed, null if they are not. */
    val compression: String? = dynamic.text(4).takeIf { dynamic.number(3) == 1L }
    /** Whether anything about a compression is said, also only a version of it. */
    val mentionsCompression: Boolean = (dynamic.number(3) ?: 0L) != 0L || listOf(4, 5, 6).any(dynamic::has)

    /** The header, the manifest and the signature over both: what an updater loads first. */
    val metadataSize: Long = HEADER + raw.size.toLong() + signed
    fun metadata(): ByteArray = source.bytes(0, metadataSize.toInt())

    private fun content(number: Int): Content? = partition.bytes(number)?.let(::Message)?.let { said -> Content(said.number(1) ?: -1, said.bytes(2)?.hex().orEmpty()) }

    /**
     * What a signature of [length] bytes has to be about, worked out as delta_generator does it (HashPayloadForSigning): the payload as it will be, with the place and the length of its signatures
     * already in the manifest.
     */
    fun digests(length: Int): Digests {
        need(manifest.fields.zipWithNext().all { (one, next) -> one.number <= next.number }) { "a payload whose manifest update_engine did not write" }
        val blob = signatures(length)
        var data = source.size - metadataSize
        val whole = if (manifest.has(4) || manifest.has(5)) {
            need(manifest.number(5) == blob.toLong() && manifest.number(4) in 0L..data) { "a payload with room for other signatures" }
            data = manifest.number(4)!!
            raw
        } else manifest.part { it < 4 } + Message.number(4, data) + Message.number(5, blob.toLong()) + manifest.part { it > 5 }
        val sha = MessageDigest.getInstance("SHA-256")
        sha.update(ByteBuffer.allocate(HEADER).put(MAGIC).putLong(MAJOR).putLong(whole.size.toLong()).putInt(blob).array())
        sha.update(whole)
        val metadata = (sha.clone() as MessageDigest).digest()
        source.copy(metadataSize, data, Slice.into(sha))
        return Digests(sha.digest(), metadata)
    }

    /** The signature over the whole payload and the one over its metadata, null if it has none yet. */
    fun signatures(): Pair<ByteArray, ByteArray>? {
        val (from, length) = (manifest.number(4) ?: return null) to (manifest.number(5) ?: return null)
        need(signed > 0 && from >= 0 && length in 1..LIMIT && from + length == source.size - metadataSize) { "a payload with something behind its signature" }
        fun one(blob: ByteArray): ByteArray = Message(blob).messages(1).singleOrNull()?.bytes(2) ?: throw Refused("a payload with more than one signature")
        return one(source.bytes(metadataSize + from, length.toInt())) to one(source.bytes(metadataSize - signed, signed))
    }

    companion object {
        const val SYSTEM = "system"
        private const val HEADER = 24
        private const val MAJOR = 2L
        private const val LIMIT = 64L shl 20
        private val MAGIC = "CrAU".toByteArray()

        /** The length of the message with one signature of [length] bytes: the signature, and its length once more as four bytes. */
        internal fun signatures(length: Int): Int {
            val inner = 1 + Message.varint(length.toLong()).size + length + 1 + 4
            return 1 + Message.varint(inner.toLong()).size + inner
        }
    }
}
