// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermissions
import java.security.interfaces.RSAPublicKey
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.sign.Lab.refused

/** A new model gets keys that nobody has, once, and only their public halves come out. */
internal class NewKeysTest {
    @TempDir lateinit var t: Path
    private val keys by lazy { Lab.closed(t.resolve("keys")) }
    private val public by lazy { t.resolve("certs") }
    private var made = 0
    /** Ready keys, another one each time. */
    private val maker by lazy { NewKeys(keys) { bits -> Lab.key("new ${made++}", bits).pair } }
    private fun mode(file: Path) = PosixFilePermissions.toString(Files.getPosixFilePermissions(file))

    @Test fun `a model gets a key for its packages and two for its updates`() {
        val lines = maker.model("g0111", public)
        val folder = keys.resolve("g0111")
        for ((name, bits) in mapOf("platform" to 2048, "ota/ota" to 4096, "ota/ota_next" to 4096)) {
            val key = Key(folder.resolve(name).parent, name.substringAfterLast('/')) // asks whether the two belong together
            assertThat(listOf(key.pk8, key.pem, key.pk8.parent).map(::mode)).containsExactly("rw-------", "rw-r--r--", "rwx------").inOrder()
            val certificate = key.certificate.x509
            certificate.verify(certificate.publicKey)
            assertThat((certificate.publicKey as RSAPublicKey).run { modulus.bitLength() to publicExponent.toInt() }).isEqualTo(bits to 65537)
            assertThat(certificate.sigAlgName).isEqualTo("SHA256withRSA")
            assertThat(certificate.subjectX500Principal.name).isEqualTo("CN=Lumen OS g0111 ${key.name},O=Lumen OS")
            assertThat(certificate.notAfter.toInstant()).isGreaterThan(Instant.now().plus(9999, ChronoUnit.DAYS))
            assertThat(Files.readAllBytes(public.resolve(key.pem.fileName))).isEqualTo(Files.readAllBytes(key.pem))
            assertThat(lines).contains("${name.padEnd(13)} ${key.certificate.sha256}")
        }
        assertThat(public.names()).containsExactly("FINGERPRINTS.txt", "ota.x509.pem", "ota_next.x509.pem", "platform.x509.pem")
        assertThat(Files.readAllLines(public.resolve("FINGERPRINTS.txt"))).isEqualTo(lines)
        assertThat(public.names().map { Files.readString(public.resolve(it)) }.filter { "PRIVATE" in it }).isEmpty()

        val before = keys.names().associateWith { FileFact.of(keys.resolve(it)) }
        refused("exists. A key is never made twice") { maker.model("g0111", t.resolve("again")) }
        assertThat(keys.names().associateWith { FileFact.of(keys.resolve(it)) }).isEqualTo(before)
    }

    @Test fun `the Z9X has a key for each role, all of them in the folder itself`() {
        maker.model("g0082", public)
        assertThat(keys.names().filter { it.endsWith(".pk8") }).containsExactly("bluetooth.pk8", "media.pk8", "networkstack.pk8", "nfc.pk8", "ota.pk8", "ota_next.pk8", "platform.pk8", "releasekey.pk8", "sdk_sandbox.pk8", "shared.pk8")
        maker.model("g0063", t.resolve("other"))
        assertWithMessage("a folder beside it is no key of it").that(keys.names().filter { it.startsWith("g0063/") }).hasSize(6)
    }

    @Test fun `a module gets two keys and keeps those that it has`() {
        val lines = maker.modules("g0058", listOf("com.android.permission"), public)
        val key = ModuleKey(keys.resolve("play6/apex"), "com.android.permission", true)
        assertThat(mode(keys.resolve("play6/apex/com.android.permission.pem"))).isEqualTo("rw-------")
        assertThat(public.names()).containsExactly("com.android.permission.avbpubkey", "com.android.permission.x509.pem")
        assertThat(lines.single()).startsWith("com.android.permission                   container ${key.certificate.sha256}  payload ")
        val more = maker.modules("g0058", listOf("com.android.devicelock", "com.android.permission"), public)
        assertThat(more.last()).isEqualTo(lines.single())

        refused("keep the keys that they have") { maker.modules("g0111", listOf("com.android.permission"), public) }
        refused("is named like") { maker.modules("g0058", listOf("../x"), public) }
        Files.copy(public.resolve("com.android.devicelock.avbpubkey"), public.resolve("com.android.permission.avbpubkey"), REPLACE_EXISTING)
        refused("is of another key") { maker.modules("g0058", listOf("com.android.permission"), public) }
        Files.delete(keys.resolve("play6/apex/com.android.permission.pk8"))
        refused("no key file") { maker.modules("g0058", listOf("com.android.permission"), t.resolve("other")) }
    }

    /** A new certificate for a key that another projector trusts would be no new key. */
    @Test fun `a key of another projector is refused`() {
        Lab.lay(keys.resolve("goat_elegant"), "platform", Lab.key("theirs"))
        refused("which another projector trusts") { NewKeys(keys) { Lab.key("theirs").pair }.model("g0111", public) }
        assertThat(keys.resolve("g0111").names()).isEmpty()
    }

    @Test fun `keys lie outside of a checkout, and nobody else can enter their folder`() {
        refused("has no row in keys.tsv") { maker.model("g0999", public) }
        Lab.mode(keys, "rwxr-xr-x")
        refused("its mode must be 700") { maker.model("g0111", public) }
        Lab.mode(keys, "rwx------")
        Lab.write(t.resolve("settings.gradle.kts"), "")
        Files.createDirectory(t.resolve(".git"))
        refused("is inside of a checkout") { maker.model("g0111", public) }
        refused("no folder of keys") { NewKeys(t.resolve("nowhere")).model("g0111", public) }
        assertThat(keys.names()).isEmpty()
    }
}
