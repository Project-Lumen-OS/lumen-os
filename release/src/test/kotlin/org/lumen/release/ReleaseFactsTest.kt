// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import org.junit.jupiter.api.Test
import org.lumen.models.InstallFlow
import org.lumen.models.Models
import org.lumen.models.OtaEngine
import org.lumen.release.publish.Step

/** What installed systems, the installer and the site already read, and what a release that nobody can make is refused with. */
class ReleaseFactsTest {
    private val nothing = Wave(emptyList())
    private fun facts(model: String, version: String, wave: Wave = nothing, models: Models = Checkout.models) = ReleaseFacts.of(models[model], version(version), wave)
    private fun updates(model: String, version: String, models: Models = Checkout.models) = facts(model, version, models = models) as ReleaseFacts.Updates

    @Test fun `a title has the names with their codes, and says Live where nobody installs`() {
        assertThat(facts("g0082", "1.1.0-beta4").title).isEqualTo("Lumen OS 1.1.0-beta4 \u00b7 Z9X (G0082)")
        assertThat(facts("g0130", "1.0.10-beta24").title).isEqualTo("Lumen OS 1.0.10-beta24 \u00b7 Z9X HB (G0130, G0148), Z9X Flagship (G0118)")
        assertThat(facts("g0104", "1.0.10-beta1").title).isEqualTo("Lumen OS 1.0.10-beta1 \u00b7 AURA 3 Max (G0104) \u00b7 Live")
        assertThat(facts("g0153", "1.0.10-beta1").title).isEqualTo("Lumen OS 1.0.10-beta1 \u00b7 Dangbei S9 Ultra Max (G0153) \u00b7 Live")
    }

    @Test fun `the table of the next releases can give out one version as Lumen OS Live alone`() {
        val wave = Wave.read("g0114\t1.0.10-beta1\t2026-12-01\t1.0.10-beta2\tlive\t1\topen\n")
        val live = facts("g0114", "1.0.10-beta2", wave)
        assertThat(live.assets).containsExactly("SHA256SUMS", "SHA256SUMS.sig", "trial.sh", "system_dsu.img").inOrder()
        assertThat(live.title).endsWith(" \u00b7 Live")
        assertThat(live.tag).isEqualTo("rs30ultra-g0114-1.0.10-beta2")
        assertThat(facts("g0114", "1.0.10-beta3", wave)).isInstanceOf(ReleaseFacts.Updates::class.java)
    }

    @Test fun `a model without a table of its updates has one channel, and its package is named after the image`() {
        val z9x = updates("g0082", "1.1.0-beta17")
        assertThat(z9x.assets).containsExactly("SHA256SUMS", "SHA256SUMS.sig", "lumen-os-1.1.0-beta17-nogms-full-payload_metadata.bin", "lumen-os-1.1.0-beta17-nogms-full-ota.zip", "lumen-os-1.1.0-beta17-nogms-system.img").inOrder()
        assertThat(listOf(z9x.tag, z9x.wire, z9x.channelTag, z9x.group, z9x.certificate, z9x.stable.file)).containsExactly("z9x-1.1.0-beta17", "z9x", "z9x", "group_oem=4613734400", "keys/public/ota.x509.pem", "update-public-nogms.json").inOrder()
        assertThat(z9x.channels).containsExactly(Channel("public-beta", true))
        assertThat(z9x.code).isEqualTo(1010017)
    }

    @Test fun `the installer and the updater can share a channel or have one each`() {
        val hb = updates("g0130", "1.0.10-beta36")
        assertThat(hb.channels).containsExactly(Channel("hb-test", true))
        assertThat(listOf(hb.tag, hb.wire, hb.channelTag, hb.image, hb.stable.name)).containsExactly("z9x-hb-1.0.10-beta36", "hb", "z9x-hb", "lumen-os-hb-1.0.10-beta36-nogms-system.img", "hb-nogms").inOrder()
        for ((model, wire) in listOf("g0111" to "x50", "g0100" to "x50max", "h0061" to "titannoir", "h0063" to "titanmax")) updates(model, "1.0.10-beta29").run {
            assertThat(channels).containsExactly(Channel("$wire-beta", false), Channel("$wire-test", true)).inOrder()
            assertThat(listOf(channelTag, certificate, stable.name)).containsExactly("x50", "devices/$model/certs/ota.x509.pem", "$wire-nogms").inOrder()
        }
    }

    /** The name of the updates and that of the image differ for some models, and an updater asks for the first one. */
    @Test fun `a package is named by what the model is called in its updates`() {
        assertThat(updates("g0155", "1.0.10-beta16").run { listOf(image, fullPackage) }).containsExactly("lumen-os-rs30ultramaxflagship-1.0.10-beta16-nogms-system.img", "lumen-os-rs30-1.0.10-beta16-nogms-full-ota.zip").inOrder()
    }

    /** Nothing in its package waits for a signature, and no updater loads the beginning of a payload. */
    @Test fun `a projector with one half gets its image as the package`() {
        val play = updates("g0058", "1.0.11-beta1")
        assertThat(play.assets).containsExactly("SHA256SUMS", "SHA256SUMS.sig", "lumen-os-play6-1.0.11-beta1-nogms-full-ota.zip", "lumen-os-play6-1.0.11-beta1-nogms-system.img").inOrder()
        assertThat(listOf(play.tag, play.wire, play.channelTag, play.certificate, play.stable.file)).containsExactly("play6-1.0.11-beta1", "play6", "play6", "devices/g0058/certs/ota.x509.pem", "update-play6-nogms.json").inOrder()
        assertThat(play.channels).containsExactly(Channel("play6-test", true))
        assertThat(Step.of(play)).containsNoneOf(Step.UNSIGNED, Step.DIGESTS)
        assertThat(Step.of(play)).containsAtLeast(Step.FINISH, Step.KIT, Step.CHANNEL).inOrder()
    }

    @Test fun `every model with an image has a release, a certificate that is there, and a stable channel that no beta writes`() {
        for (model in Checkout.models.built.filter { it.flow != InstallFlow.NONE }) {
            val facts = facts(model.id, "9.0.0-beta3")
            assertWithMessage(model.id).that(Files.isRegularFile(Checkout.root.resolve(facts.certificate))).isTrue()
            assertWithMessage(model.id).that(facts.assets.last()).isEqualTo(facts.image)
            assertWithMessage(model.id).that(facts is ReleaseFacts.Updates).isEqualTo(model.engine != OtaEngine.NONE)
            if (facts is ReleaseFacts.Updates) {
                assertWithMessage(model.id).that(facts.channels.count { it.packages }).isEqualTo(1)
                assertWithMessage(model.id).that(facts.channels.map { it.name }).doesNotContain(facts.stable.name)
                assertWithMessage(model.id).that(model.channels).contains(facts.stable.name)
            }
        }
    }

    @Test fun `what a beta would write in the channel for everybody is refused, and a channel of another place`() {
        fun wrong(key: String, address: String) = refusal { updates("g0111", "1.0.10-beta3", Checkout.with("devices/g0111/model.toml") { it.replace("[catalog]\n", "[catalog]\n$key = '$address'\n") }) }
        val place = "https://github.com/Project-Lumen-OS/lumen-os/releases/download"
        assertThat(wrong("stable_manifest", "")).contains("[catalog] stable_manifest")
        for (address in listOf("$place/z9x-hb/update-x50-nogms.json", "$place/x50/update-x50-test.json", "$place/x50/update-x50-beta.json")) assertThat(wrong("stable_manifest", address)).contains("is a channel of its own on x50")
        for (address in listOf("https://github.com/somebody/lumen-os/releases/download/x50/update-x50-nogms.json", "$place/x50/update-x50-nogms.json.sig")) assertThat(wrong("stable_manifest", address)).contains("not $address")
        assertThat(wrong("beta_manifest", "$place/z9x/update-x50-beta.json")).contains("is another one than the z9x of")
        assertThat(wrong("image", "system.img")).contains("[catalog] image is lumen-os-")
    }

    @Test fun `a model without an image or a way onto the projector has nothing to release, and a version without a code is none`() {
        assertThat(refusal { facts("g0092", "1.0.10-beta1") }).isEqualTo("g0092 has no image, so there is nothing to release")
        assertThat(refusal { ReleaseFacts.of(Checkout.with("devices/g0104/model.toml") { it.replace("[device]\n", "[device]\ninstall_flow = 'none'\n") }["g0104"], version("1.0.10-beta5"), Wave(emptyList())) }).isEqualTo("g0104: no way onto the projector is open, so there is nothing to release")
        assertThat(refusal { updates("g0111", "1.0.10-beta50") }).isEqualTo("1.0.10-beta50 has no version code")
    }
}
