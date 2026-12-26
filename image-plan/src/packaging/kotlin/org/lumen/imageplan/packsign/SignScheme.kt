// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packsign

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import org.lumen.imageplan.digest

/** A public certificate, by which everybody knows whose key has signed something. */
internal class SignCertificate(val der: ByteArray) {
    val sha256 = digest(der)
    val x509: X509Certificate by lazy { CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate }
    override fun toString() = "$sha256 (${x509.subjectX500Principal.name})"

    companion object {
        fun pem(bytes: ByteArray) = SignCertificate(CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(bytes)).encoded)
    }
}

/**
 * The second and the third signature scheme of Android, read out of the signing block of a package or of the container of a module. Both sign a digest of every byte but those of the signing block
 * itself. Whatever our signatures do not have is refused by its name: a second signer, a history of keys, another algorithm than RSA with PKCS 1.
 */
internal object SignScheme {
    private const val V2 = 0x7109871a
    private const val V3 = 0xf05368c0.toInt()
    /** Zeros that fill the signing block up to the next page. */
    private const val PADDING = 0x42726577
    /** The word in the second scheme that says that the third one is there too, so that nobody can take that one away. */
    private const val STRIPPED = 0xbeeff00d.toInt()
    private const val CHUNK = 1 shl 20
    /** The Android of the images, and the one that brought the third scheme. */
    private const val ANDROID = 34
    private const val THIRD = 28

    private enum class Algorithm(val id: Int, val signature: String, val hash: String) { RSA_256(0x0103, "SHA256withRSA", "SHA-256"), RSA_512(0x0104, "SHA512withRSA", "SHA-512") }

    private class Signer(val scheme: Int, all: ByteBuffer) {
        val signed: ByteArray
        val digests: Map<Int, ByteArray>
        val certificate: SignCertificate
        val signatures: Map<Int, ByteArray>

        init {
            val name = if (scheme == V2) "second scheme" else "third scheme"
            val one = all.part().let { signers -> signers.part().also { signNeed(!signers.hasRemaining() && !all.hasRemaining()) { "more than one signer in the $name" } } }
            val said = one.part()
            signed = said.duplicate().rest()
            val range = if (scheme == V3) one.int to one.int else null
            signatures = one.part().numbered()
            val key = one.part().rest()
            digests = said.part().numbered()
            val certificates = said.part()
            certificate = SignCertificate(certificates.part().rest())
            signNeed(!certificates.hasRemaining()) { "more than one certificate in the $name" }
            if (range != null) signNeed((said.int to said.int) == range && ANDROID in range.first..range.second) { "the third scheme is for Android ${range.first} to ${range.second}" }
            val more = said.part()
            while (more.hasRemaining()) more.part().let { word -> signNeed(scheme == V2 && word.int == STRIPPED && word.int == 3) { "the $name has an attribute, as the one of a key that was changed" } }
            signNeed(said.rest().all { it.toInt() == 0 } && !one.hasRemaining()) { "the $name has more than a signature" }
            signNeed(certificate.x509.publicKey.encoded.contentEquals(key)) { "the $name has another key than its certificate" }
        }
    }

    private fun signers(zip: SignZip): List<Signer> {
        (zip.signatures.keys - setOf(V2, V3, PADDING)).firstOrNull()?.let { throw SignRefused("the signing block has ${Integer.toHexString(it)}, which no signature of ours has") }
        signNeed(zip.signatures[PADDING]?.all { it.toInt() == 0 } != false) { "something lies in the padding of the signing block" }
        val all = listOf(V2, V3).mapNotNull { id -> zip.signatures[id]?.let { Signer(id, it.little()) } }
        signNeed(all.map { it.certificate.sha256 }.distinct().size < 2) { "the two schemes have another certificate" }
        return all
    }

    /** Whose signature a package says that it has, without a look at the rest of it. Null if it has none of any scheme. */
    fun claimed(zip: SignZip): SignCertificate? = signers(zip).firstOrNull()?.certificate
        ?: null.also { signNeed(zip.signatures.isEmpty() && zip.entries.none { SignProof.signature.matches(it.name) }) { "it is only signed by the first scheme" } }

    /** The one certificate behind both schemes, after every signature and every digest was worked out again. [least] is the oldest Android that a package is for: from 9 on the third scheme is enough. */
    fun verified(zip: SignZip, least: () -> Int?): SignCertificate {
        val all = signers(zip)
        signNeed(all.any { it.scheme == V3 }) { "it is not signed by the third scheme" }
        signNeed(all.any { it.scheme == V2 } || (least() ?: 1) >= THIRD) { "it is not signed by the second scheme, which an Android before 9 needs" }
        return held(zip, all)
    }

    /** The same for a file that is not ours yet, whichever of the two schemes it has. */
    fun held(zip: SignZip): SignCertificate = held(zip, signers(zip).also { signNeed(it.isNotEmpty()) { "it has no signature" } })

    private fun held(zip: SignZip, all: List<Signer>): SignCertificate {
        val known = mutableMapOf<String, ByteArray>()
        for (signer in all) {
            signNeed(signer.signatures.isNotEmpty() && signer.signatures.keys == signer.digests.keys) { "its signatures are not those of its digests" }
            for ((id, value) in signer.signatures) {
                val algorithm = Algorithm.entries.singleOrNull { it.id == id } ?: throw SignRefused("it is signed by the algorithm ${Integer.toHexString(id)}, which our keys do not use")
                signNeed(Signature.getInstance(algorithm.signature).run { initVerify(signer.certificate.x509.publicKey); update(signer.signed); verify(value) }) { "its signature is not one of ${signer.certificate}" }
                signNeed(known.getOrPut(algorithm.hash) { digest(zip, algorithm.hash) }.contentEquals(signer.digests[id])) { "its signature is about another content" }
            }
        }
        return all.first().certificate
    }

    /** The digest of the entries, the directory and the end record, in pieces of one megabyte. The end record counts as if the directory began where the signing block does. */
    private fun digest(zip: SignZip, hash: String): ByteArray {
        val sha = MessageDigest.getInstance(hash)
        val source = zip.source
        val end = source.copy(zip.end, source.size - zip.end, "the end record").also { it.little().putInt(16, zip.block.toInt()) }
        val pieces = mutableListOf<ByteArray>()
        fun piece(count: Int, fill: () -> Unit) { sha.update(0xa5.toByte()); sha.update(number(count)); fill(); pieces += sha.digest() }
        for ((from, to) in listOf(0L to zip.block, zip.directory to zip.end)) {
            for (at in from until to step CHUNK.toLong()) minOf(CHUNK.toLong(), to - at).let { count -> piece(count.toInt()) { source.windows(at, count) { bytes, _ -> sha.update(bytes) } } }
        }
        for (at in end.indices step CHUNK) minOf(CHUNK, end.size - at).let { count -> piece(count) { sha.update(end, at, count) } }
        sha.update(0x5a.toByte())
        sha.update(number(pieces.size))
        pieces.forEach(sha::update)
        return sha.digest()
    }

    private fun number(value: Int) = ByteArray(4).also { it.little().putInt(value) }

    /** The next part with its length in front. Every part of a signing block has one. */
    private fun ByteBuffer.part(): ByteBuffer {
        val size = int
        signNeed(size in 0..remaining()) { "a damaged signature" }
        return slice(position(), size).order(order()).also { position(position() + size) }
    }
    private fun ByteBuffer.rest() = ByteArray(remaining()).also(::get)
    /** Parts that begin with the number of an algorithm, each with one more part behind it. */
    private fun ByteBuffer.numbered(): Map<Int, ByteArray> = buildMap {
        while (hasRemaining()) part().let { one -> val id = one.int; signNeed(put(id, one.part().rest()) == null && !one.hasRemaining()) { "a damaged signature" } }
    }
}
