// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import org.lumen.release.hex
import org.lumen.release.sha256

/** Makes payloads as delta_generator does, with the whole system as the one block of data. [spoil] plants a fault. Written from update_metadata.proto, and it shares no line with the reader under test. */
internal class MadePrograms(private val spoil: Set<String> = emptySet()) : OtaPrograms {
    val asked = mutableListOf<PayloadOrder>()

    private fun number(value: Long): ByteArray = generateSequence(value) { it ushr 7 }.takeWhile { it != 0L }.toList().ifEmpty { listOf(0L) }.let { parts -> ByteArray(parts.size) { ((parts[it] and 0x7f) or (if (it < parts.lastIndex) 0x80 else 0)).toByte() } }
    private fun field(id: Int, value: Long) = number(id * 8L) + number(value)
    private fun field(id: Int, value: ByteArray) = number(id * 8L + 2) + number(value.size.toLong()) + value
    private fun field(id: Int, value: String) = field(id, value.toByteArray())
    private fun content(bytes: ByteArray) = field(1, bytes.size.toLong()) + field(2, sha256(bytes))
    private fun head(manifest: Int, signature: Int) = ByteBuffer.allocate(24).put("CrAU".toByteArray()).putLong(2).putLong(manifest.toLong()).putInt(signature).array()
    /** Signatures of one key: the signature, and its length once more. */
    private fun signature(bytes: ByteArray) = field(1, field(2, bytes) + byteArrayOf(29) + ByteBuffer.allocate(4).putInt(Integer.reverseBytes(bytes.size)).array())

    override fun generate(order: PayloadOrder, to: Path) {
        asked += order
        val system = Files.readAllBytes(order.new)
        val partition = field(1, "system") + (if ("postinstall" in spoil) field(2, 1) else ByteArray(0)) + (order.old?.let { field(6, content(Files.readAllBytes(it))) } ?: ByteArray(0)) +
            field(7, content(system)) + field(8, field(1, 0) + field(2, 0) + field(3, system.size.toLong())) + field(17, "${order.timestamp}")
        val group = field(1, field(1, order.group.name) + field(2, order.group.size) + order.group.partitions.map { field(3, it) }.fold(ByteArray(0), ByteArray::plus)) + field(2, 1) +
            (if (order.compressed || "compressed" in spoil) field(3, 1) + field(4, "lz4") + field(5, 2) else ByteArray(0))
        val manifest = field(3, 4096) + field(12, 9) + field(13, partition) + (if ("vendor" in spoil) field(13, field(1, "vendor") + field(7, content(ByteArray(4096)))) else ByteArray(0)) + field(14, order.timestamp) + field(15, group) +
            (if ("whole" in spoil) ByteArray(0) else field(16, 1))
        Files.write(to, head(manifest.size, 0) + manifest + system)
    }

    /** The manifest without its last fields, the ones behind the place of the signatures, and the data. A made payload has them where the numbers 13 and higher begin. */
    private fun parts(unsigned: Path): Triple<ByteArray, ByteArray, ByteArray> {
        val all = Files.readAllBytes(unsigned)
        val size = ByteBuffer.wrap(all).getLong(12).toInt()
        val manifest = all.copyOfRange(24, 24 + size)
        return Triple(manifest.copyOf(3), manifest.copyOfRange(3, size), all.copyOfRange(24 + size, all.size))
    }

    /** What goes before the signatures: header and manifest with room for one of [length] bytes, then the data. */
    private fun signable(unsigned: Path, length: Int): Pair<ByteArray, ByteArray> {
        val (first, rest, data) = parts(unsigned)
        val room = signature(ByteArray(length)).size
        val manifest = first + field(4, data.size.toLong()) + field(5, room.toLong()) + rest
        return head(manifest.size, room) + manifest to data
    }

    override fun digests(unsigned: Path, length: Int): Digests = signable(unsigned, length).let { (metadata, data) -> Digests(sha256(metadata + data), sha256(metadata)) }

    override fun sign(unsigned: Path, payload: Path, metadata: Path, length: Int, to: Path) {
        val (first, data) = signable(unsigned, length)
        Files.write(to, first + signature(Files.readAllBytes(metadata)) + data + signature(Files.readAllBytes(payload)))
    }

    override fun verifies(payload: Path, public: Path): Boolean {
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getMimeDecoder().decode(Files.readString(public).lines().filter { "-----" !in it }.joinToString(""))))
        val all = Files.readAllBytes(payload)
        val (size, room) = ByteBuffer.wrap(all).let { it.getLong(12).toInt() to it.getInt(20) }
        val first = all.copyOf(24 + size)
        val data = all.copyOfRange(24 + size + room, all.size - room)
        fun sound(signed: ByteArray, blob: ByteArray) = java.security.Signature.getInstance("SHA256withRSA").run { initVerify(key); update(signed); verify(blob.copyOfRange(blob.size - 5 - 512, blob.size - 5)) }
        return sound(first, all.copyOfRange(24 + size, 24 + size + room)) && sound(first + data, all.copyOfRange(all.size - room, all.size))
    }

    override fun properties(payload: Path): List<String> = Files.readAllBytes(payload).let { listOf("FILE_HASH=${sha256(it).hex()}", "FILE_SIZE=${it.size}", "METADATA_HASH=neutral", "METADATA_SIZE=neutral") }

    override fun rebuild(payload: Path, old: Path?, to: Path) {
        val all = ByteArrayOutputStream().also { Files.copy(payload, it) }.toByteArray()
        val (size, room) = ByteBuffer.wrap(all).let { it.getLong(12).toInt() to it.getInt(20) }
        Files.write(to, all.copyOfRange(24 + size + room, all.size - room).also { if ("other" in spoil) it[0]++ })
    }
}

/** The answer of the computer with the keys to the two digests in [folder]. */
internal fun signDigests(folder: Path, key: org.lumen.imageplan.packsign.SignKey) {
    for (name in listOf("payload", "metadata")) Files.write(folder.resolve("$name.sig"), key.signDigest(Files.readAllBytes(folder.resolve("$name.hash"))))
}

/** PKCS #1 over a digest that somebody else has worked out, as the other computer signs it. */
private fun org.lumen.imageplan.packsign.SignKey.signDigest(digest: ByteArray): ByteArray = sign(java.util.HexFormat.of().parseHex("3031300d060960864801650304020105000420") + digest, "NONEwithRSA")
