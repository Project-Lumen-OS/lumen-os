// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release

import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.nio.file.Path
import java.security.cert.CertificateFactory
import java.security.interfaces.RSAPublicKey
import org.junit.jupiter.api.Test

/** An image takes the updates of whoever has the keys to its two certificates. So they are those of this model alone, and nobody has put them there by mistake. */
class CertificatesTest {
    private fun certificates(folder: String): Map<String, Path> = Files.walk(Checkout.root.resolve(folder)).use { all -> all.filter { "$it".endsWith(".x509.pem") }.toList() }.associateBy { "${Checkout.root.relativize(it)}" }
    private fun digest(file: Path) = sha256(CertificateFactory.getInstance("X.509").generateCertificate(Files.newInputStream(file)).encoded).hex()

    @Test fun `the certificates of a model belong to no other key set`() {
        val every = listOf("devices", "keys/public", "tools/sign/testcerts", "apps/sdk/testkeys").flatMap { certificates(it).entries }.associate { it.key to digest(it.value) }
        val models = Checkout.models.all.filter { Files.exists(Checkout.root.resolve("devices/${it.id}/certs/ota.x509.pem")) }
        assertWithMessage("models with certificates of their own").that(models.size).isAtLeast(25)
        for (model in models) {
            val folder = "devices/${model.id}/certs"
            val own = listOf("ota", "ota_next", "platform").map { "$folder/$it.x509.pem" }.filter { it in every } // the Play 6 has no spare one
            assertWithMessage(folder).that(every.filterKeys { it in own }.values.toSet()).hasSize(own.size)
            assertWithMessage("$folder and another key set").that(every.filter { (name, sha) -> !name.startsWith("$folder/") && sha in own.map(every::getValue) }.keys).isEmpty()
            val prints = Checkout.text("$folder/FINGERPRINTS.txt").lowercase().replace(":", "")
            for (name in own) assertWithMessage("$name in FINGERPRINTS.txt").that(prints).contains(every.getValue(name))
            for (name in own.filter { "/ota" in it }) assertWithMessage(name).that((CertificateFactory.getInstance("X.509").generateCertificate(Files.newInputStream(Checkout.root.resolve(name))).publicKey as RSAPublicKey).modulus.bitLength()).isEqualTo(4096)
        }
    }
}
