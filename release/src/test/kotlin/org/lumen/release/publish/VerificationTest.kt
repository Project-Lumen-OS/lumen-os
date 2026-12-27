// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.pretty
import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.table
import org.lumen.imageplan.tables
import org.lumen.release.Certificate
import org.lumen.release.Checkout
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.SUMS
import org.lumen.release.with

/** What a release does not pass with. The kit is whole and signed by the test key, until something is changed. */
class VerificationTest {
    @TempDir lateinit var dir: Path
    private var signer: (List<Certificate>) -> Certificate? = { it.first() }
    private val packages = Packages { _, keys -> signer(keys) }

    private fun scene(model: String) = Scene(Files.createTempDirectory(dir, "scene"), model)
    private fun demand(scene: Scene, facts: ReleaseFacts) = scene.dir.resolve("kit").let { Verification(facts, it, it.resolve("channel"), scene.certificates, packages, scene::say).demand() }
    private fun refused(facts: ReleaseFacts, reason: String, fault: (Scene) -> Unit) {
        val scene = scene(facts.model.id).also { it.kit(facts) }
        fault(scene)
        assertThat(assertThrows<Refused> { demand(scene, facts) }).hasMessageThat().contains(reason)
    }

    @Test fun `each kind of a release passes as it was made`() {
        for (facts in listOf(Neutral.facts("g0111", "1.0.10-beta5"), Neutral.facts("g0109", "1.0.10-beta2"))) demand(scene(facts.model.id).also { it.kit(facts) }, facts)
    }

    @Test fun `the sums and their signature`() {
        val facts = Neutral.facts("g0111", "1.0.10-beta5")
        refused(facts, "is missing or another file than $SUMS says") { it.write("kit/${facts.image}", "another image") }
        refused(facts, "names ${facts.image} notes.md, and not") { scene -> scene.signed("kit/$SUMS", scene.read("kit/$SUMS")!! + "${"0".repeat(64)}  notes.md\n") }
        refused(facts, "$SUMS.sig is not by the key of g0111") { it.write("kit/$SUMS.sig", "x".repeat(256)) }
        refused(facts, "there is no $SUMS.sig") { Files.delete(it.dir.resolve("kit/$SUMS.sig")) }
    }

    @Test fun `a signature by the key of another model`() {
        val facts = Neutral.facts("g0100", "1.0.10-beta5")
        val scene = scene("g0111") // the test key is that of the X50 Ultra here, and the kit is one of the X50 Ultra Max
        Files.copy(Checkout.root.resolve(facts.certificate), scene.dir.resolve("checkout/${facts.certificate}").also { Files.createDirectories(it.parent) }, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        scene.kit(facts)
        assertThat(assertThrows<Refused> { demand(scene, facts) }).hasMessageThat().contains("$SUMS.sig is by the key of ${scene.dir.resolve("checkout/devices/g0111")}")
    }

    @Test fun `the script of Lumen OS Live`() {
        val facts = Neutral.facts("g0109", "1.0.10-beta2")
        for (word in listOf("SUM=", "SIZE=", "MODEL=G0109")) refused(facts, "trial.sh does not name this image or G0109") { scene -> scene.write("kit/trial.sh", scene.read("kit/trial.sh")!!.lines().filter { !it.startsWith(word) }.joinToString("\n")) }
    }

    @Test fun `the files of the channels`() {
        val facts = Neutral.facts("g0111", "1.0.10-beta5") as ReleaseFacts.Updates
        val (live, packed) = facts.channels.map { it.name }
        fun other(reason: String, channel: String, change: (JsonObject) -> JsonObject) = refused(facts, reason) { scene ->
            scene.signed("kit/channel/update-$channel.json", change(readJsonObject(scene.offer(facts, channel).encodeToByteArray())).pretty(2))
        }
        fun delta(vararg more: Pair<String, Any?>) = jsonObject("type" to "delta", "from_build_id" to "b", "from_version_code" to 1001004, "url" to "https://github.com/Project-Lumen-OS/lumen-os/releases/download/${facts.tag}/x-from-y-ota.zip",
            "metadata_url" to "https://github.com/Project-Lumen-OS/lumen-os/releases/download/${facts.tag}/x-from-y-payload_metadata.bin", *more)
        other("version is \"1.0.10-beta4\" and not", live) { it.with("version", "1.0.10-beta4") }
        other("version_code is 1 and not", packed) { it.with("version_code", 1) }
        other("device is \"x50max\"", packed) { it.with("device", "x50max") }
        other("channel is \"$live\"", packed) { it.with("channel", live) }
        other("it names https://example.org/x", live) { it.with("image", it.table("image").with("url", "https://example.org/x")) }
        other("it names another ${facts.image}", live) { it.with("image", it.table("image").with("sha256", "0".repeat(64))) }
        other("it has not one package", packed) { it.with("packages", emptyList<Any>()) }
        other("its package is no full one", packed) { it.with("packages", listOf(it.tables("packages")[0].with("type", "delta"))) }
        other("a delta is not from an older build", packed) { it.with("incremental", listOf(delta("from_version_code" to facts.code))) }
        other("the metadata of a delta is", packed) { it.with("incremental", listOf(delta("metadata_url" to "https://example.org/x-from-y"))) }
        refused(facts, "there is no update-$live.json") { Files.delete(it.dir.resolve("kit/channel/update-$live.json")) }
        refused(facts, "update-$packed.json.sig is not by the key of g0111") { it.write("kit/channel/update-$packed.json.sig", "x") }
        signer = { it.last() }
        refused(facts, "the update package is signed by") {}
        signer = { null }
        refused(facts, "the update package is signed by no key of ours") {}
    }
}
