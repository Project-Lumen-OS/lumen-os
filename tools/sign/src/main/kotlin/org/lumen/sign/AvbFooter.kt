// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.RSAKey
import java.security.interfaces.RSAPrivateKey
import java.util.stream.LongStream

/**
 * What avbtool (add_hashtree_footer) writes behind a file system, byte for byte as its version 1.3.0: a tree of hashes over every block, one descriptor about it and the signature over that, and in the
 * last block a footer that says where all of it begins. A system image of Lumen OS Live has it, and the payload of every module.
 */
object AvbFooter {
    private const val BLOCK = 4096
    private const val HASH = 32
    private const val CHUNK = 256L * BLOCK

    /** The public half of a key in the form of AVB: its length, two numbers that make the check faster, and the modulus. */
    fun publicKey(key: RSAKey): ByteArray {
        val bits = key.modulus.bitLength()
        val word = BigInteger.ONE.shiftLeft(32)
        fun fixed(value: BigInteger) = value.toByteArray().let { it.copyOfRange(maxOf(0, it.size - bits / 8), it.size) }.let { ByteArray(bits / 8 - it.size) + it }
        return big(8 + bits / 4) { putInt(bits); putInt(word.subtract(key.modulus.modInverse(word)).toInt()); put(fixed(key.modulus)); put(fixed(BigInteger.ONE.shiftLeft(2 * bits).mod(key.modulus))) }
    }

    /**
     * Appends all of it to [image] and gives the digest of the whole file system. Without [tree] the hashes are only counted and not stored, as in a module that Android checks when it is installed.
     * The file ends with [size] bytes if somebody asks for a length, and as soon as it can otherwise.
     */
    fun append(image: Path, key: RSAPrivateKey, salt: ByteArray, partition: String = "", properties: Map<String, String> = emptyMap(), rollback: Long = 0, tree: Boolean = true, size: Long? = null): ByteArray {
        val files = Files.size(image)
        need(files % BLOCK == 0L && files >= 2 * BLOCK) { "$image has $files bytes, which is no file system in blocks of $BLOCK" }
        val algorithm = when (key.modulus.bitLength()) { 2048 -> 1; 4096 -> 2; else -> throw Refused("a key of ${key.modulus.bitLength()} bits") }
        FileChannel.open(image, READ, WRITE).use { file ->
            val levels = mutableListOf(hashes(files, salt) { at, count -> ByteBuffer.allocate(count).also { while (it.hasRemaining()) need(file.read(it, at + it.position()) > 0) { "$image became shorter" } }.array() })
            while (levels.last().size > BLOCK) levels.last().let { below -> levels += hashes(below.size.toLong(), salt) { at, count -> below.copyOfRange(at.toInt(), at.toInt() + count) } }
            val root = sha(salt, levels.last())
            val hashes = if (tree) levels.reversed().reduce(ByteArray::plus) else ByteArray(0)
            val descriptors = hashtree(files, hashes.size.toLong(), partition, salt, root) + properties.map { (name, value) -> property(name, value) }.fold(ByteArray(0), ByteArray::plus)
            val seal = seal(descriptors, key, algorithm, rollback)
            val start = files + hashes.size
            val end = start + filled(seal, BLOCK).size + BLOCK
            need(size == null || size >= end && size % BLOCK == 0L) { "$size bytes are no room for the footer of $image" }
            val whole = size ?: end
            fun put(bytes: ByteArray, at: Long) = ByteBuffer.wrap(bytes).let { while (it.hasRemaining()) file.write(it, at + it.position()) }
            put(hashes, files)
            put(filled(seal, BLOCK), start)
            put(ByteArray(BLOCK - 64) + big(64) { put("AVBf".toByteArray()); putInt(1); putInt(0); putLong(files); putLong(start); putLong(seal.size.toLong()) }, whole - BLOCK)
            return root
        }
    }

    /** One hash for each block, filled up to the end of the last block that they need. */
    private fun hashes(size: Long, salt: ByteArray, read: (Long, Int) -> ByteArray): ByteArray {
        val all = ByteArray(Math.toIntExact((size / BLOCK * HASH + BLOCK - 1) / BLOCK * BLOCK))
        LongStream.range(0, (size + CHUNK - 1) / CHUNK).parallel().forEach { chunk ->
            val from = chunk * CHUNK
            val bytes = read(from, minOf(CHUNK, size - from).toInt())
            val sha = MessageDigest.getInstance("SHA-256")
            for (at in bytes.indices step BLOCK) { sha.update(salt); sha.update(bytes, at, BLOCK); sha.digest(all, ((from + at) / BLOCK * HASH).toInt(), HASH) }
        }
        return all
    }

    private fun hashtree(files: Long, tree: Long, partition: String, salt: ByteArray, root: ByteArray) = descriptor(1, big(164) {
        putInt(1); putLong(files); putLong(files); putLong(tree); putInt(BLOCK); putInt(BLOCK); position(56); put("sha256".toByteArray())
        position(88); putInt(partition.toByteArray().size); putInt(salt.size); putInt(root.size)
    } + partition.toByteArray() + salt + root)

    private fun property(name: String, value: String): ByteArray {
        val (key, said) = listOf(name, value).map { it.toByteArray() }
        return descriptor(0, big(16) { putLong(key.size.toLong()); putLong(said.size.toLong()) } + key + 0 + said + 0)
    }

    private fun descriptor(kind: Long, body: ByteArray) = filled(body, 8).let { big(16) { putLong(kind); putLong(it.size.toLong()) } + it }

    private fun seal(descriptors: ByteArray, key: RSAPrivateKey, algorithm: Int, rollback: Long): ByteArray {
        val public = publicKey(key)
        val more = filled(descriptors + public, 64)
        val signature = key.modulus.bitLength() / 8
        val own = (HASH + signature + 63) / 64 * 64
        val head = big(256) {
            put("AVB0".toByteArray()); putInt(1); putInt(0); putLong(own.toLong()); putLong(more.size.toLong()); putInt(algorithm)
            for (value in listOf(0, HASH, HASH, signature, descriptors.size, public.size, descriptors.size + public.size, 0, 0, descriptors.size)) putLong(value.toLong())
            putLong(rollback); position(128); put("avbtool 1.3.0".toByteArray())
        }
        return head + filled(sha(head, more) + Signature.getInstance("SHA256withRSA").run { initSign(key); update(head); update(more); sign() }, 64) + more
    }

    private fun filled(bytes: ByteArray, step: Int) = bytes.copyOf((bytes.size + step - 1) / step * step)
    private fun sha(vararg parts: ByteArray) = MessageDigest.getInstance("SHA-256").run { parts.forEach(::update); digest() }
    private fun big(size: Int, fill: ByteBuffer.() -> Unit) = ByteBuffer.allocate(size).apply(fill).array()
}
