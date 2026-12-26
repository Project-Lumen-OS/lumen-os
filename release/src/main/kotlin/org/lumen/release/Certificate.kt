// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release

import java.io.OutputStream
import java.math.BigInteger
import java.nio.file.Files
import java.nio.file.Path
import java.security.DigestInputStream
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.HexFormat
import org.lumen.models.Model

/** The SHA-256 of a file of any size. */
fun sha256(file: Path): ByteArray = MessageDigest.getInstance("SHA-256").let { digest -> DigestInputStream(Files.newInputStream(file), digest).use { it.transferTo(OutputStream.nullOutputStream()) }; digest.digest() }
fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
fun ByteArray.hex(): String = HexFormat.of().formatHex(this)

/** A public certificate, a PEM file. It says whether its key has signed something: RSA with PKCS #1 v1.5 over a SHA-256, as every signature of a release is. */
class Certificate(val file: Path) {
    private val certificate = Files.newInputStream(file).use { CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate }
    private val key = certificate.publicKey as? RSAPublicKey ?: throw Refused("$file has no RSA key")
    /** The SHA-256 of the certificate, by which the computer with the keys finds the key. */
    val sha256: String = sha256(certificate.encoded).hex()

    /** The signature opened by the key has to be exactly the block that this digest makes, down to the last byte. */
    fun signed(digest: ByteArray, signature: ByteArray): Boolean {
        val length = (key.modulus.bitLength() + 7) / 8
        val said = BigInteger(1, signature)
        if (digest.size != 32 || signature.size != length || said >= key.modulus) return false
        val block = byteArrayOf(0, 1) + ByteArray(length - 3 - SHA256.size - digest.size) { -1 } + 0 + SHA256 + digest
        return said.modPow(key.publicExponent, key.modulus) == BigInteger(1, block)
    }

    fun signed(file: Path, signature: Path): Boolean = signed(sha256(file), Files.readAllBytes(signature))

    private companion object {
        /** What PKCS #1 puts before a SHA-256. */
        val SHA256: ByteArray = HexFormat.of().parseHex("3031300d060960864801650304020105000420")
    }
}

/** The public certificates of the checkout [root] that updates and sums are held to. */
class Certificates(private val root: Path, models: List<Model>) {
    /** One of each. Several models can have the same certificate, and each that takes updates has one of its own at least. */
    private val all: List<Certificate> by lazy { (models.map { "devices/${it.id}/certs/ota.x509.pem" } + "keys/public/ota.x509.pem").map(root::resolve).filter { Files.isRegularFile(it) }.map(::Certificate).distinctBy { it.sha256 } }

    fun of(facts: ReleaseFacts): Certificate = Certificate(root.resolve(facts.certificate))
    /** Those that have to refuse what [own] has signed. */
    fun others(own: Certificate): List<Certificate> = all.filter { it.sha256 != own.sha256 }
}
