// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.math.BigInteger
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE
import java.nio.file.attribute.PosixFilePermission.OWNER_READ
import java.nio.file.attribute.PosixFilePermission.OWNER_WRITE
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.Signature
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import org.lumen.imageplan.packsign.SignCertificate
import org.lumen.imageplan.systemlayer.LayerSigner

/** Whether nobody but the owner can do anything with it. */
private fun Path.closed() = Files.getPosixFilePermissions(this).all { it == OWNER_READ || it == OWNER_WRITE || it == OWNER_EXECUTE }

/** A folder of keys as it has to be: outside of every checkout and of this program, and nobody else can enter it. */
internal fun keyFolder(folder: Path): Path {
    val real = try { folder.toRealPath() } catch (_: IOException) { throw Refused("no folder of keys $folder") }
    need(Files.isDirectory(real)) { "no folder of keys $real" }
    need(generateSequence(real) { it.parent }.none { Files.exists(it.resolve(".git")) && Files.exists(it.resolve("settings.gradle.kts")) } && !real.startsWith(Signer.home)) { "the folder of keys $real is inside of a checkout or of the signer. Keys lie outside of both" }
    need(real.closed()) { "$real can be entered by others, its mode must be 700" }
    return real
}

/** A file that nobody else may read. */
internal fun closedFile(file: Path): Path = file.also { need(Files.isRegularFile(it)) { "no key file $it" }; need(it.closed()) { "$it must have the mode 600" } }

/** The one block with this [label] in a PEM file, which may have text around it. Null if there is none. */
private fun pem(bytes: ByteArray, label: String): ByteArray? = Regex("-----BEGIN $label-----(.*?)-----END $label-----", RegexOption.DOT_MATCHES_ALL).find(bytes.toString(Charsets.ISO_8859_1))?.let { Base64.getMimeDecoder().decode(it.groupValues[1]) }

internal fun certificate(file: Path): SignCertificate = SignCertificate(pem(Files.readAllBytes(file), "CERTIFICATE") ?: throw Refused("$file is no certificate"))

private fun private(der: ByteArray, file: Path) = try { KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(der)) as RSAPrivateCrtKey } catch (_: GeneralSecurityException) { throw Refused("$file is no RSA key") }

/** A key as openssl writes it into a PEM file: in the form of PKCS 8, or in the older one, which only lacks the frame that says what it is. */
private fun privatePem(file: Path): RSAPrivateCrtKey {
    val bytes = Files.readAllBytes(file)
    val der = pem(bytes, "PRIVATE KEY") ?: pem(bytes, "RSA PRIVATE KEY")?.let { Der.sequence(Der.number(BigInteger.ZERO), Der.RSA, Der.of(0x04, it)) }
    return private(der ?: throw Refused("$file is no RSA key"), file)
}

internal fun RSAPrivateCrtKey.belongsTo(certificate: SignCertificate) = (certificate.x509.publicKey as? RSAPublicKey)?.let { it.modulus == modulus && it.publicExponent == publicExponent } == true

/** The pair [folder]/[name].pk8 and .x509.pem. A public key of AOSP may be open to others, a [secret] one may not. Nothing of a private key is printed or copied. */
internal open class Key(folder: Path, val name: String, secret: Boolean = true) {
    val pk8: Path = folder.resolve("$name.pk8")
    val pem: Path = folder.resolve("$name$CERTIFICATE")
    val certificate: SignCertificate
    val private: RSAPrivateCrtKey

    init {
        for (file in listOf(pk8, pem)) need(Files.isRegularFile(file)) { "no key file $file" }
        if (secret) closedFile(pk8)
        certificate = certificate(pem)
        private = private(Files.readAllBytes(pk8), pk8)
        need(private.belongsTo(certificate)) { "$pk8 does not belong to $pem" }
    }

    /** The signature of [bytes] by PKCS 1, or of a digest that somebody else has worked out. */
    fun sign(bytes: ByteArray, digest: Boolean = false): ByteArray = Signature.getInstance(if (digest) "NONEwithRSA" else "SHA256withRSA").run { initSign(private); update(if (digest) SHA256 + bytes else bytes); sign() }
        .also { said -> need(verifies(bytes, said, digest)) { "the signature by $pk8 does not hold" } }

    private fun verifies(bytes: ByteArray, said: ByteArray, digest: Boolean) = Signature.getInstance(if (digest) "NONEwithRSA" else "SHA256withRSA").run { initVerify(certificate.x509.publicKey); update(if (digest) SHA256 + bytes else bytes); verify(said) }

    companion object {
        const val CERTIFICATE = LayerSigner.CERTIFICATE
        /** What stands before a SHA-256 in a signature by PKCS 1, to say that it is one. */
        private val SHA256 = Der.sequence(Der.sequence(Der.of(0x06, byteArrayOf(0x60, 0x86.toByte(), 0x48, 1, 0x65, 3, 4, 2, 1)), Der.of(0x05)), Der.of(0x04, ByteArray(32))).copyOf(19)
    }
}

/** The two keys of a module: the pair signs the container, and [name].pem the payload. [public] is the public half of the second one, as the module names it. */
internal class ModuleKey(folder: Path, name: String, secret: Boolean) : Key(folder, name, secret) {
    val payload: RSAPrivateCrtKey
    val public: ByteArray

    init {
        val (own, half) = listOf(PAYLOAD, PUBLIC).map { folder.resolve(name + it) }
        for (file in listOf(own, half)) need(Files.isRegularFile(file)) { "no key file $file" }
        if (secret) closedFile(own)
        payload = privatePem(own)
        public = Files.readAllBytes(half)
        need(payload.modulus.bitLength() == 4096 && public.contentEquals(AvbFooter.publicKey(payload))) { "$half is not the public half of $own, or no RSA key of 4096 bits" }
    }

    companion object {
        const val PAYLOAD = ".pem"
        const val PUBLIC = LayerSigner.PAYLOAD_KEY
    }
}

/** The few words of ASN.1 that a key and a certificate are written in. */
internal object Der {
    fun of(tag: Int, vararg parts: ByteArray): ByteArray {
        val size = parts.sumOf { it.size }
        val length = if (size < 128) byteArrayOf(size.toByte()) else BigInteger.valueOf(size.toLong()).toByteArray().dropWhile { it.toInt() == 0 }.toByteArray().let { byteArrayOf((0x80 + it.size).toByte()) + it }
        return ByteArrayOutputStream().also { out -> out.write(tag); out.write(length); parts.forEach(out::write) }.toByteArray()
    }
    fun sequence(vararg parts: ByteArray) = of(0x30, *parts)
    fun number(value: BigInteger) = of(0x02, value.toByteArray())
    /** What a key or a signature is of: RSA encryption, and the same with SHA-256. */
    val RSA = algorithm(1)
    val SHA256_RSA = algorithm(11)
    private fun algorithm(last: Int) = sequence(of(0x06, byteArrayOf(0x2a, 0x86.toByte(), 0x48, 0x86.toByte(), 0xf7.toByte(), 0x0d, 1, 1, last.toByte())), of(0x05))
}
