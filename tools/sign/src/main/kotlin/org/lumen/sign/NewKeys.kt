// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import java.math.BigInteger
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.RSAPrivateCrtKey
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import javax.security.auth.x500.X500Principal
import org.lumen.imageplan.digest
import org.lumen.imageplan.packsign.SignCertificate
import org.lumen.imageplan.systemlayer.LayerSigner

/**
 * Makes the keys of a model, once, in the folder below [keys] that keys.tsv names, and lays the public halves of them into another folder, for `devices/<model>/certs`. No key of ours takes the place of
 * another one: whoever has the images of a lost key needs a new installation, and no update reaches him. So nothing that exists is ever written again, and no projector gets a key or a certificate that
 * another one trusts already. [pair] is another maker of keys in a test.
 */
internal class NewKeys(private val keys: Path, private val rules: SigningRules = SigningRules.packed, private val pair: (Int) -> KeyPair = ::pair) {
    /** A key for each package of the model, one for its updates and a spare one for the next. Gives the lines of FINGERPRINTS.txt. */
    fun model(model: String, public: Path): List<String> {
        val folder = folder(model)
        val own = rules.models.getValue(model)
        val updates = if (own.folder == ".") "" else "$OTA/"
        val wanted = own.roles.sorted().map { it to 2048 } + listOf(OTA, "${OTA}_next").map { "$updates$it" to 4096 }
        for ((name, _) in wanted) for (end in listOf(PK8, Key.CERTIFICATE)) need(Files.notExists(folder.resolve(name + end))) { "${folder.resolve(name + end)} exists. A key is never made twice" }
        Files.createDirectories(public)
        val lines = listOf("# Lumen OS $model certificates (public). SHA-256 of the DER certificate.") + wanted.map { (name, bits) ->
            val short = name.substringAfterLast('/')
            val certificate = made(folder, name, bits, "Lumen OS $model $short")
            Files.copy(folder.resolve(name + Key.CERTIFICATE), public.resolve(short + Key.CERTIFICATE))
            "${name.padEnd(13)} ${certificate.sha256}"
        }
        Files.write(public.resolve(PRINTS), lines)
        return lines
    }

    /** The two keys of each of these [modules], for a model that gives keys of their own to its modules. One that has them keeps them. */
    fun modules(model: String, modules: List<String>, public: Path): List<String> {
        need(rules.models[model]?.modules != LayerSigner.KEEPS) { "the modules of $model keep the keys that they have" }
        need(modules.all(name::matches)) { "a module is named like com.android.permission" }
        val folder = closed(folder(model).resolve("apex"))
        for (module in modules) if (PARTS.none { Files.exists(folder.resolve(module + it)) }) {
            val payload = fresh(4096)
            write(folder.resolve(module + ModuleKey.PAYLOAD), pem("PRIVATE KEY", payload.private.encoded).encodeToByteArray(), secret = true)
            write(folder.resolve(module + ModuleKey.PUBLIC), AvbFooter.publicKey(payload.private as RSAPrivateCrtKey))
            made(folder, module, 4096, "Lumen OS $model APEX $module")
        }
        Files.createDirectories(public)
        return modules.map { module ->
            val key = ModuleKey(folder, module, true)
            for (end in listOf(Key.CERTIFICATE, ModuleKey.PUBLIC)) public.resolve(module + end).let { to ->
                if (Files.notExists(to)) Files.copy(folder.resolve(module + end), to) else need(Files.mismatch(folder.resolve(module + end), to) < 0) { "$to is of another key" }
            }
            "${module.padEnd(40)} container ${key.certificate.sha256}  payload ${digest(key.public)}"
        }
    }

    private fun folder(model: String): Path = closed(keyFolder(keys).resolve((rules.models[model] ?: throw Refused("$model has no row in keys.tsv")).folder).normalize())
    /** The folder, made if it is not there. */
    private fun closed(folder: Path) = keyFolder(if (Files.exists(folder)) folder else Files.createDirectories(folder, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))))

    private fun made(folder: Path, name: String, bits: Int, subject: String): SignCertificate {
        val new = fresh(bits)
        val certificate = certificate(new, subject)
        closed(folder.resolve(name).parent)
        write(folder.resolve(name + PK8), new.private.encoded, secret = true)
        write(folder.resolve(name + Key.CERTIFICATE), pem("CERTIFICATE", certificate.der).encodeToByteArray())
        return Key(folder.resolve(name).parent, name.substringAfterLast('/')).certificate
    }

    /** A key that nobody has: a certificate made anew for a key that another projector trusts would be no new one. */
    private fun fresh(bits: Int) = pair(bits).also { new ->
        val all = Files.walk(keys).use { files -> files.filter { "$it".endsWith(Key.CERTIFICATE) }.toList() }.map { "$it" to certificate(it) }
        for ((where, known) in all) need(!(new.private as RSAPrivateCrtKey).belongsTo(known)) { "the new key is that of $where, which another projector trusts" }
    }

    private fun write(file: Path, bytes: ByteArray, secret: Boolean = false) {
        // The mode first, and only then the content. A file that is there already ends it.
        Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(if (secret) "rw-------" else "rw-r--r--")))
        Files.write(file, bytes)
    }

    companion object {
        private const val OTA = "ota"
        private const val PK8 = ".pk8"
        private const val PRINTS = "FINGERPRINTS.txt"
        private val PARTS = listOf(PK8, Key.CERTIFICATE, ModuleKey.PAYLOAD, ModuleKey.PUBLIC)
        private val name = Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")
        private val LIFE = Duration.ofDays(10000)

        fun pair(bits: Int): KeyPair = KeyPairGenerator.getInstance("RSA").run { initialize(bits); generateKeyPair() }

        fun pem(label: String, der: ByteArray) = "-----BEGIN $label-----\n${Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der)}\n-----END $label-----\n"

        /** A certificate that the key has signed for itself. */
        fun certificate(pair: KeyPair, subject: String): SignCertificate {
            fun time(at: Instant) = at.atOffset(ZoneOffset.UTC).let { Der.of(if (it.year < 2050) 0x17 else 0x18, DateTimeFormatter.ofPattern(if (it.year < 2050) "yyMMddHHmmss'Z'" else "yyyyMMddHHmmss'Z'").format(it).toByteArray()) }
            val name = X500Principal("CN=$subject, O=Lumen OS").encoded
            val now = Instant.now()
            val body = Der.sequence(Der.number(BigInteger(1, ByteArray(16).also(SecureRandom()::nextBytes))), Der.SHA256_RSA, name, Der.sequence(time(now), time(now + LIFE)), name, pair.public.encoded)
            val said = Signature.getInstance("SHA256withRSA").run { initSign(pair.private); update(body); sign() }
            return SignCertificate(Der.sequence(body, Der.SHA256_RSA, Der.of(0x03, byteArrayOf(0), said)))
        }
    }
}
