// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.line
import org.lumen.release.Certificate
import org.lumen.release.Checkout
import org.lumen.release.ReleaseFacts
import org.lumen.release.Wave
import org.lumen.release.publicAddress
import org.lumen.release.refusal
import org.lumen.release.version

/** The key is the one that Android itself publishes for tests. */
class OfferedBuildTest {
    @TempDir lateinit var folder: Path
    private val played = PlayedGitHub()
    private val own = Certificate(Checkout.root.resolve("apps/sdk/testkeys/platform.x509.pem"))
    private val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(Files.readAllBytes(Checkout.root.resolve("apps/sdk/testkeys/platform.pk8"))))
    private fun facts(said: String) = ReleaseFacts.of(Checkout.models["g0130"], version(said), Wave(emptyList())) as ReleaseFacts.Updates
    private val old = facts("1.0.10-beta40")

    @AfterEach fun close() = played.close()

    private fun offer(version: String = "1.0.10-beta40", url: String = publicAddress(old.tag, old.fullPackage)) {
        played.releases.clear()
        val bytes = jsonObject("version" to version, "packages" to listOf(jsonObject("type" to "full", "url" to url))).line().encodeToByteArray()
        played.release("z9x-hb").files += mapOf("update-hb-test.json" to bytes, "update-hb-test.json.sig" to Signature.getInstance("SHA256withRSA").run { initSign(key); update(bytes); sign() })
        played.release(old.tag, "SHA256SUMS" to "sums", "SHA256SUMS.sig" to "signature", old.image to "image")
    }
    private fun bring(to: String = "1.0.10-beta41") = offeredBuild(facts(to), played.hub(), own, folder.resolve("before")) {}

    @Test fun `the image that people run now comes with its sums`() {
        offer()
        bring()
        assertThat(Files.list(folder.resolve("before")).use { all -> all.map { "${it.fileName} ${Files.readString(it)}" }.toList() }).containsExactly("SHA256SUMS sums", "SHA256SUMS.sig signature", "${old.image} image")
    }

    @Test fun `there is nothing to start from without a sound offer of an older build`() {
        assertThat(refusal { bring() }).isEqualTo("z9x-hb/update-hb-test.json is not out, so there is no build to start from")
        offer()
        assertThat(refusal { bring("1.0.10-beta40") }).contains("which is not older than 1.0.10-beta40")
        offer(url = publicAddress("z9x-hb-1.0.10-beta39", old.fullPackage))
        assertThat(refusal { bring() }).contains("does not name the package of z9x-hb-1.0.10-beta40")
        offer()
        played.of("z9x-hb").files["update-hb-test.json"] = "{}".encodeToByteArray()
        assertThat(refusal { bring() }).startsWith("the live update-hb-test.json is not signed with")
    }
}
