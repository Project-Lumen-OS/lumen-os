// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packsign

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.Deflater
import org.lumen.imageplan.ext4reader.Ext4Reader
import org.lumen.imageplan.paxreader.PaxReaderArray

// Small packages and modules with real signatures of keys that live as long as the test. It is written from the documents of Android and avbtool and shares no line with the reader under test.
// Every key is made when it is first needed, and none is ever written down.

private fun parts(vararg all: ByteArray) = all.fold(ByteArray(0), ByteArray::plus)
private fun little(size: Int, fill: ByteBuffer.() -> Unit) = ByteBuffer.allocate(size).order(LITTLE_ENDIAN).apply(fill).array()
private fun big(size: Int, fill: ByteBuffer.() -> Unit) = ByteBuffer.allocate(size).apply(fill).array()
private fun number(value: Int) = little(4) { putInt(value) }
/** A part of a signing block with its length in front. */
private fun part(bytes: ByteArray) = number(bytes.size) + bytes
private fun sha(vararg bytes: ByteArray, name: String = "SHA-256"): ByteArray = MessageDigest.getInstance(name).run { bytes.forEach(::update); digest() }

/** A key with a certificate that it has signed itself. */
internal class SignKey(private val name: String, private val bits: Int = 2048) {
    val pair by lazy { KeyPairGenerator.getInstance("RSA").run { initialize(bits); generateKeyPair() } }
    private val public get() = pair.public as RSAPublicKey
    val encoded: ByteArray get() = pair.public.encoded
    fun sign(bytes: ByteArray, algorithm: String = "SHA256withRSA"): ByteArray = Signature.getInstance(algorithm).run { initSign(pair.private); update(bytes); sign() }

    val certificate: SignCertificate by lazy {
        fun one(tag: Int, body: ByteArray): ByteArray = byteArrayOf(tag.toByte()) + (if (body.size < 128) byteArrayOf(body.size.toByte()) else if (body.size < 256) byteArrayOf(0x81.toByte(), body.size.toByte()) else byteArrayOf(0x82.toByte(), (body.size shr 8).toByte(), body.size.toByte())) + body
        val rsa = one(0x30, byteArrayOf(6, 9, 42, -122, 72, -122, -9, 13, 1, 1, 11, 5, 0))
        val named = one(0x30, one(0x31, one(0x30, byteArrayOf(6, 3, 85, 4, 3) + one(12, name.toByteArray()))))
        val years = one(0x30, one(23, "200101000000Z".toByteArray()) + one(23, "490101000000Z".toByteArray()))
        val body = one(0x30, parts(one(0xa0, byteArrayOf(2, 1, 2)), byteArrayOf(2, 1, 1), rsa, named, years, named, encoded))
        SignCertificate(one(0x30, parts(body, rsa, one(3, byteArrayOf(0) + sign(body)))))
    }
    val sha256 get() = certificate.sha256
    val pem get() = "-----BEGIN CERTIFICATE-----\n${Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(certificate.der)}\n-----END CERTIFICATE-----\n"

    /** As apex_pubkey has it: the length, two numbers that make the check faster, and the modulus. */
    val payload: ByteArray by lazy {
        fun fixed(value: BigInteger) = value.toByteArray().let { bytes -> ByteArray(bits / 8).also { bytes.copyInto(it, maxOf(0, it.size - bytes.size), maxOf(0, bytes.size - it.size)) } }
        val word = BigInteger.ONE.shiftLeft(32)
        big(8 + bits / 4) { putInt(bits); putInt(word.subtract(public.modulus.modInverse(word)).toInt()); put(fixed(public.modulus)); put(fixed(BigInteger.ONE.shiftLeft(2 * bits).mod(public.modulus))) }
    }
}

/** An entry of a zip. [step] is what its data begin at a multiple of, and [late] puts its numbers behind them. With [twice] they stand in front of them too, as zipalign writes them. */
internal class SignItem(val name: String, val bytes: ByteArray, val stored: Boolean = true, val step: Int = 4, val late: Boolean = false, val time: Int = 0x2821, val twice: Boolean = false) {
    constructor(name: String, text: String) : this(name, text.toByteArray())
}

internal object SignLab {
    const val APK = 0x0103

    /** [gap] zeros stand behind the last entry, and [more] of them behind the whole zip, as its comment. */
    fun zip(items: List<SignItem>, gap: Int = 0, more: Int = 0): ByteArray {
        val out = ByteArrayOutputStream()
        val directory = ByteArrayOutputStream()
        for (item in items) {
            val data = if (item.stored) item.bytes else ByteArrayOutputStream().also { packed -> java.util.zip.DeflaterOutputStream(packed, Deflater(9, true)).use { it.write(item.bytes) } }.toByteArray()
            val crc = CRC32().apply { update(item.bytes) }.value.toInt()
            val (name, place) = item.name.toByteArray() to out.size()
            val extra = if (!item.stored) ByteArray(0) else (6 + Math.floorMod(-(place + 30 + name.size + 6), item.step)).let { size -> little(size) { putShort(0xd935.toShort()); putShort((size - 4).toShort()); putShort(item.step.toShort()) } }
            fun ByteBuffer.said(late: Boolean) { putShort(if (item.late) 8 else 0); putShort(if (item.stored) 0 else 8); putShort(item.time.toShort()); putShort(0x2821); if (late) repeat(3) { putInt(0) } else { putInt(crc); putInt(data.size); putInt(item.bytes.size) }; putShort(name.size.toShort()) }
            out.write(parts(little(30) { putInt(0x04034b50); putShort(20); said(item.late && !item.twice); putShort(extra.size.toShort()) }, name, extra, data, if (item.late) little(16) { putInt(0x08074b50); putInt(crc); putInt(data.size); putInt(item.bytes.size) } else ByteArray(0)))
            directory.write(little(46) { putInt(0x02014b50); putShort(20); putShort(20); said(false); position(42); putInt(place) } + name)
        }
        out.write(ByteArray(gap))
        val start = out.size()
        return parts(out.toByteArray(), directory.toByteArray(), little(22) { putInt(0x06054b50); putInt(0); repeat(2) { putShort(items.size.toShort()) }; putInt(directory.size()); putInt(start); putShort(more.toShort()) }, ByteArray(more))
    }

    private fun end(zip: ByteArray) = (zip.size - 22 downTo 0).first { at -> ByteBuffer.wrap(zip).order(LITTLE_ENDIAN).run { getInt(at) == 0x06054b50 && at + 22 + getShort(at + 20) == zip.size } }
    private fun directory(zip: ByteArray) = ByteBuffer.wrap(zip).order(LITTLE_ENDIAN).getInt(end(zip) + 16)

    /** What a signature is about, worked out on the whole file at once. */
    private fun digest(zip: ByteArray, hash: String): ByteArray {
        val pieces = listOf(0 to directory(zip), directory(zip) to end(zip), end(zip) to zip.size).flatMap { (from, to) -> (from until to step (1 shl 20)).map { at -> zip.copyOfRange(at, minOf(at + (1 shl 20), to)) } }
        return sha(byteArrayOf(0x5a), number(pieces.size), *pieces.map { sha(byteArrayOf(0xa5.toByte()), number(it.size), it, name = hash) }.toTypedArray(), name = hash)
    }

    /** The value of the signing block for one scheme: 2 or 3. [change] alters what is signed before the signature is made. */
    fun scheme(zip: ByteArray, scheme: Int, keys: List<SignKey>, androids: IntRange = 28..Int.MAX_VALUE, attributes: ByteArray = ByteArray(0), long: Boolean = false, change: (ByteArray) -> ByteArray = { it }): ByteArray = part(keys.map { key ->
        val (id, algorithm, hash) = if (long) Triple(0x0104, "SHA512withRSA", "SHA-512") else Triple(APK, "SHA256withRSA", "SHA-256")
        val range = if (scheme == 3) little(8) { putInt(androids.first); putInt(androids.last) } else ByteArray(0)
        val signed = change(parts(part(part(number(id) + part(digest(zip, hash)))), part(part(key.certificate.der)), range, part(attributes)))
        part(parts(part(signed), range, part(part(number(id) + part(key.sign(signed, algorithm)))), part(key.encoded)))
    }.fold(ByteArray(0), ByteArray::plus))

    /** [zip] with a signing block that has these [values], filled up to a page as apksigner does it, or not at all. */
    fun block(zip: ByteArray, values: Map<Int, ByteArray>, fill: Int = 4096): ByteArray {
        fun pair(id: Int, value: ByteArray) = little(12) { putLong(value.size + 4L); putInt(id) } + value
        val own = values.map { pair(it.key, it.value) }.fold(ByteArray(0), ByteArray::plus)
        val pairs = if (fill == 0) own else own + pair(0x42726577, ByteArray(Math.floorMod(-(own.size + 32 + 12), fill)))
        val size = little(8) { putLong(pairs.size + 24L) }
        val start = directory(zip)
        return parts(zip.copyOf(start), size, pairs, size, "APK Sig Block 42".toByteArray(), zip.copyOfRange(start, zip.size)).also { ByteBuffer.wrap(it).order(LITTLE_ENDIAN).run { putInt(end(it) + 16, start + 32 + pairs.size) } }
    }

    /** The same zip without its signing block. */
    fun bare(zip: ByteArray): ByteArray {
        val start = directory(zip)
        if (start < 32 || String(zip, start - 16, 16, Charsets.ISO_8859_1) != "APK Sig Block 42") return zip
        val from = start - 8 - ByteBuffer.wrap(zip).order(LITTLE_ENDIAN).getLong(start - 24).toInt()
        return (zip.copyOf(from) + zip.copyOfRange(start, zip.size)).also { ByteBuffer.wrap(it).order(LITTLE_ENDIAN).putInt(end(it) + 16, from) }
    }

    const val SECOND = 0x7109871a
    const val THIRD = 0xf05368c0.toInt()
    /** What the second scheme says about the third one. */
    val beside: ByteArray = part(number(0xbeeff00d.toInt()) + number(3))
    fun sign(zip: ByteArray, key: SignKey, long: Boolean = false, fill: Int = 4096): ByteArray = block(zip, mapOf(SECOND to scheme(zip, 2, listOf(key), attributes = beside, long = long), THIRD to scheme(zip, 3, listOf(key), long = long)), fill)

    /**
     * A package for the file [INNER], of whose pages only every second one lies in the file system. What it holds is in the first page, the two ends of its signing block are in the pages 14 and 16
     * with zeros between them, and the directory comes behind that.
     */
    fun inner(items: List<SignItem>, key: SignKey): ByteArray {
        val plain = zip(items)
        val start = 14 * 4096 + 1000
        return innerAgain(zip(items, start - directory(plain), INNER_SIZE - start - 2 * 4096 - (plain.size - directory(plain))), key)
    }
    fun innerAgain(zip: ByteArray, key: SignKey) = sign(bare(zip), key, fill = 2 * 4096).also { all -> check(all.size == INNER_SIZE && (1..17 step 2).all { page -> (page * 4096 until page * 4096 + 4096).all { all[it].toInt() == 0 } }) { "${all.size}" } }

    /** The file system [files] with the seal of avbtool behind it. */
    fun seal(files: ByteArray, key: SignKey, salt: ByteArray = ByteArray(8) { 7 }, properties: Map<String, String> = mapOf("apex.key" to "neutral"), rollback: Long = 0, tree: Boolean = true, change: (ByteArray) -> Unit = {}): ByteArray {
        fun full(bytes: ByteArray, step: Int) = bytes.copyOf((bytes.size + step - 1) / step * step)
        fun level(bytes: ByteArray) = full((bytes.indices step 4096).map { sha(salt, bytes.copyOfRange(it, it + 4096)) }.reduce(ByteArray::plus), 4096)
        val levels = generateSequence(level(files)) { if (it.size > 4096) level(it) else null }.toList()
        val hashes = if (tree) levels.reversed().reduce(ByteArray::plus) else ByteArray(0)
        fun descriptor(tag: Long, body: ByteArray) = full(body, 8).let { big(16) { putLong(tag); putLong(it.size.toLong()) } + it }
        val about = big(164) { putInt(1); putLong(files.size.toLong()); putLong(files.size.toLong()); putLong(hashes.size.toLong()); putInt(4096); putInt(4096); position(56); put("sha256".toByteArray()); position(92); putInt(salt.size); putInt(32) } + salt + sha(salt, levels.last())
        val descriptors = descriptor(1, about) + properties.map { (name, value) -> descriptor(0, big(16) { putLong(name.length.toLong()); putLong(value.length.toLong()) } + "$name\u0000$value\u0000".toByteArray()) }.fold(ByteArray(0), ByteArray::plus)
        val more = full(descriptors + key.payload, 64)
        val head = big(256) {
            put("AVB0".toByteArray()); putInt(1); putInt(0); putLong(320); putLong(more.size.toLong()); putInt(1); putLong(0); putLong(32); putLong(32); putLong(256)
            putLong(descriptors.size.toLong()); putLong(key.payload.size.toLong()); putLong(0); putLong(0); putLong(0); putLong(descriptors.size.toLong()); putLong(rollback); position(128); put("avbtool 1.3.0".toByteArray())
        }
        val seal = parts(head, full(sha(head, more) + key.sign(head + more), 64), more)
        val whole = parts(files, hashes, full(seal, 4096), ByteArray(4096 - 64), big(64) { put("AVBf".toByteArray()); putInt(1); putInt(0); putLong(files.size.toLong()); putLong((files.size + hashes.size).toLong()); putLong(seal.size.toLong()) })
        return whole.also(change)
    }

    /** The digest that the seal of [payload] names, for the manifest of a packed module. */
    fun root(payload: ByteArray): String = hex(SignAvb(PaxReaderArray(payload)).root)

    private fun field(number: Int, bytes: ByteArray) = byteArrayOf((number shl 3 or 2).toByte(), bytes.size.toByte()) + bytes
    /** apex_manifest.pb with a name and a version, and for a packed module with the digest of the plain one. */
    fun manifest(name: String, digest: String? = null): ByteArray = parts(field(1, name.toByteArray()), byteArrayOf(16, 1), digest?.let { field(12, field(1, it.toByteArray())) } ?: ByteArray(0))

    /** The entries of a module around a sealed [payload]. */
    fun module(payload: ByteArray, key: SignKey, name: String = "neutral.module", more: List<SignItem> = emptyList(), step: Int = 4096) = listOf(SignItem(SignModule.PAYLOAD, payload, step = step), SignItem("AndroidManifest.xml", "neutral".toByteArray(), stored = false), SignItem(SignModule.MANIFEST, manifest(name), stored = false),
        SignItem(SignModule.KEY, key.payload, stored = false)) + more
    /** The module [plain] in its packed form. */
    fun packed(plain: ByteArray, payload: ByteArray, key: SignKey, name: String = "neutral.module") = listOf(SignItem(SignModule.MANIFEST, manifest(name, root(payload)), stored = false), SignItem(SignModule.KEY, key.payload, stored = false), SignItem(SignModule.ORIGINAL, plain, stored = false))

    /** The place of a package in the small file system of ext4ReadTest that [filesystem] makes. */
    const val INNER = "ab.apk"
    const val INNER_SIZE = 73736

    /** The neutral file system [raw] whose file "pieces" is called [INNER] and has the content [inner]. It lies there in several pieces, and nothing promises a checksum of the data. */
    fun filesystem(raw: ByteArray, inner: ByteArray): ByteArray {
        val all = raw.clone()
        val name = "pieces".toByteArray()
        val at = (0..all.size - name.size).filter { from -> name.indices.all { all[from + it] == name[it] } }
        check(at.size == 1 && inner.size == INNER_SIZE) { "$at ${inner.size}" }
        INNER.toByteArray().copyInto(all, at.single())
        return put(all, INNER, inner)
    }

    /** The file system [files], in which somebody has changed the file [path] one second later. */
    fun touched(files: ByteArray, path: String): ByteArray = files.clone().also { all ->
        val fields = ByteBuffer.wrap(all).order(LITTLE_ENDIAN)
        val inode = Ext4Reader(PaxReaderArray(files)).read().names.single { it.path == path }.inode.number.toInt()
        val time = fields.getInt(4096 + 8) * 4096 + (inode - 1) * fields.getShort(1024 + 88) + 0x10
        fields.putInt(time, fields.getInt(time) + 1)
    }

    /** The file system [files] with other [bytes] in the file [path], as many as before. */
    fun put(files: ByteArray, path: String, bytes: ByteArray): ByteArray {
        val all = files.clone()
        val file = Ext4Reader(PaxReaderArray(files)).read().names.single { it.path == path }.inode
        check(file.size == bytes.size.toLong())
        for (run in file.runs) for (block in 0 until run.count) { val from = ((run.logical + block) * 4096).toInt(); bytes.copyInto(all, ((run.physical + block) * 4096).toInt(), from, minOf(from + 4096, bytes.size)) }
        return all
    }
}
