// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packsign

import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import org.lumen.imageplan.paxreader.PaxReaderArray
import org.lumen.imageplan.paxreader.PaxReaderSource

/**
 * The seal of the [payload] of a module, as avbtool writes it behind the file system: a tree of hashes over every block, one descriptor about it, the signature over that, and a footer in the last
 * 64 bytes that says where all of it begins. Android starts a module only if the whole of it is right, and refuses the start of the device if one is not.
 */
internal class SignAvb(private val payload: PaxReaderSource) {
    /** The length of the file system. The rest of the payload is the seal. */
    val files: Long
    /** The digest of the whole file system. The packed form of a module names it too. */
    val root: ByteArray
    /** What a new signature leaves as it is: how the tree is made, and what the seal says beside it. */
    val facts: Map<String, String>
    private val algorithm: Algorithm
    private val head: ByteArray
    private val more: ByteArray
    private val hash: ByteArray
    private val signature: ByteArray
    private val key: ByteArray
    private val salt: ByteArray
    private val tree: Pair<Long, Long>

    /** Those of AVB, by their number there. */
    private enum class Algorithm(val hash: String, val bits: Int) { NONE("", 0), RSA_2048("256", 2048), RSA_4096("256", 4096), RSA_8192("256", 8192), RSA_2048_LONG("512", 2048), RSA_4096_LONG("512", 4096), RSA_8192_LONG("512", 8192) }

    init {
        signNeed(payload.size >= 2 * BLOCK && payload.size % BLOCK == 0L) { "a payload of ${payload.size} bytes" }
        val footer = big(payload.bytes(payload.size - FOOTER, FOOTER))
        signNeed(footer.text(4) == "AVBf") { "the payload has no footer" }
        files = footer.getLong(12)
        val (start, size) = footer.getLong(20) to footer.getLong(28)
        signNeed(files > 0 && files % BLOCK == 0L && start >= files && size in HEAD..payload.size - FOOTER - start) { "the footer of the payload is wrong" }
        head = payload.bytes(start, HEAD.toInt())
        val said = big(head)
        signNeed(said.text(4) == "AVB0") { "the payload has no signature" }
        val (own, rest) = said.getLong(12) to said.getLong(20)
        signNeed(own in 0..size && rest in 0..size && HEAD + own + rest <= size) { "the signature of the payload is damaged" }
        val authentication = payload.copy(start + HEAD, own, "the signature of the payload")
        more = payload.copy(start + HEAD + own, rest, "the descriptor of the payload")
        fun ByteArray.piece(at: Int): ByteArray = said.getLong(at).let { from -> said.getLong(at + 8).let { count -> signNeed(from >= 0 && count >= 0 && from <= this.size - count) { "the signature of the payload is damaged" }; copyOfRange(from.toInt(), (from + count).toInt()) } }
        algorithm = Algorithm.entries.getOrNull(said.getInt(28))?.takeIf { it != Algorithm.NONE } ?: throw SignRefused("the payload is signed by the algorithm ${said.getInt(28)}")
        hash = authentication.piece(32)
        signature = authentication.piece(48)
        key = more.piece(64)
        signNeed(more.piece(80).isEmpty()) { "the seal of the payload has more than a key" }

        val descriptors = big(more.piece(96))
        val words = sortedMapOf<String, String>()
        var found: ByteBuffer? = null
        while (descriptors.hasRemaining()) {
            val kind = descriptors.long
            val length = descriptors.long
            signNeed(length in 0..descriptors.remaining()) { "the descriptor of the payload is damaged" }
            val one = big(ByteArray(length.toInt()).also(descriptors::get))
            when (kind) {
                PROPERTY -> { val (name, value) = one.long.toInt() to one.long.toInt(); signNeed(words.put("property ${one.text(name).also { one.get() }}", one.text(value)) == null) { "a property is there twice" } }
                TREE -> { signNeed(found == null) { "the payload has two trees" }; found = one }
                else -> throw SignRefused("the payload has a descriptor of the kind $kind")
            }
        }
        val one = found ?: throw SignRefused("the payload has no tree")
        signNeed(one.getLong(4) == files) { "the tree of the payload is about ${one.getLong(4)} bytes, and its file system has $files" }
        tree = one.getLong(12) to one.getLong(20)
        signNeed(one.getInt(28) == BLOCK.toInt() && one.getInt(32) == BLOCK.toInt() && one.getInt(36) == 0) { "the tree of the payload has other blocks" }
        val (name, saltSize, rootSize) = listOf(TREE_WORDS, TREE_WORDS + 4, TREE_WORDS + 8).map(one::getInt)
        val method = ByteArray(32).also { one.get(56, it) }.takeWhile { it.toInt() != 0 }.toByteArray().decodeToString()
        one.position(TREE_TEXT)
        words["partition"] = one.text(name)
        salt = ByteArray(saltSize).also(one::get)
        root = ByteArray(rootSize).also(one::get)
        signNeed(method == "sha256") { "the tree of the payload is made with $method" }
        facts = words + mapOf("algorithm" to algorithm.name, "rollback" to "${said.getLong(112)} ${said.getInt(124)}", "flags" to "${said.getInt(120)} ${one.getInt(TREE_WORDS + 12)}", "salt" to hex(salt), "version" to "${one.getInt(0)}", "tree" to "${tree.second > 0}")
        // Nothing but zeros lies between the parts.
        val behind = files + tree.second
        signNeed((tree.second == 0L || tree.first == files) && behind <= start && payload.isZero(behind, start) && payload.isZero(start + size, payload.size - FOOTER)) { "something lies between the parts of the payload" }
    }

    /** Works out the whole tree and the signature again. [wanted] is the public key in the form that apex_pubkey has. */
    fun verify(wanted: ByteArray) {
        signNeed(key.contentEquals(wanted)) { "the payload is signed by another key than ${SignModule.KEY} has" }
        val levels = mutableListOf(hashes(SignPart(payload, 0, files)))
        while (levels.last().size > BLOCK) levels += hashes(PaxReaderArray(levels.last()))
        signNeed(MessageDigest.getInstance("SHA-256").run { update(salt); digest(levels.last()) }.contentEquals(root)) { "the seal of the payload is about other files" }
        if (tree.second > 0) {
            var at = tree.first
            for (level in levels.reversed()) { signNeed(payload.same(at, PaxReaderArray(level), 0, minOf(level.size.toLong(), tree.first + tree.second - at))) { "the tree of the payload is damaged" }; at += level.size }
            signNeed(at == tree.first + tree.second) { "the tree of the payload has another length" }
        }
        val bits = big(key).getInt(0)
        signNeed(bits == algorithm.bits && key.size == 8 + bits / 4) { "a key of $bits bits, and the payload is signed by ${algorithm.name}" }
        val public = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(BigInteger(1, key.copyOfRange(8, 8 + bits / 8)), BigInteger.valueOf(65537)))
        signNeed(MessageDigest.getInstance("SHA-${algorithm.hash}").run { update(head); digest(more) }.contentEquals(hash) &&
            Signature.getInstance("SHA${algorithm.hash}withRSA").run { initVerify(public); update(head); update(more); verify(signature) }) { "the signature of the payload is wrong" }
    }

    /** One hash for each block, up to the end of the last block that they need. */
    private fun hashes(source: PaxReaderSource): ByteArray {
        val count = source.size / BLOCK
        val all = ByteArray(((count * HASH + BLOCK - 1) / BLOCK * BLOCK).toInt())
        val sha = MessageDigest.getInstance("SHA-256")
        source.windows(0, source.size) { bytes, start ->
            for (at in bytes.indices step BLOCK.toInt()) { sha.update(salt); sha.update(bytes, at, BLOCK.toInt()); sha.digest(all, ((start + at) / BLOCK * HASH).toInt(), HASH) }
        }
        return all
    }

    private fun big(bytes: ByteArray) = ByteBuffer.wrap(bytes)
    private fun ByteBuffer.text(count: Int): String { signNeed(count in 0..remaining()) { "the seal of the payload is damaged" }; return ByteArray(count).also(::get).decodeToString() }

    private companion object {
        const val BLOCK = 4096L
        const val HASH = 32
        const val FOOTER = 64
        const val HEAD = 256L
        const val PROPERTY = 0L
        const val TREE = 1L
        /** Where the lengths of the name, the salt and the digest stand in the descriptor of a tree, and where these three begin. */
        const val TREE_WORDS = 88
        const val TREE_TEXT = 164
    }
}
