// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.release.Checkout
import org.lumen.release.ReleaseFacts
import org.lumen.release.ReleaseTags

/** A bad beta is taken back: the channels first, and nothing at all if anything speaks against it. */
class WithdrawalTest {
    @TempDir lateinit var dir: Path
    private val played = PlayedGitHub()
    private lateinit var scene: Scene
    private val facts = Neutral.facts("g0111", "1.0.10-beta5") as ReleaseFacts.Updates
    private val files = facts.channels.map { it.file }

    @BeforeEach fun begin() {
        scene = Scene(Files.createTempDirectory(dir, "scene"))
        scene.kit(facts)
        played.releases.clear()
        played.changes.clear()
        played.latest = "z9x-1.0.10"
        played.release(facts.tag)
        val out = played.release("x50")
        for (channel in facts.channels) {
            saved(channel.name)
            for (name in listOf(channel.file, "${channel.file}.sig")) out.files[name] = Files.readAllBytes(scene.dir.resolve("kit/channel/$name"))
        }
    }
    @AfterEach fun close() = played.close()

    private fun saved(channel: String, version: String = "1.0.10-beta4", code: Int = 1001004) = scene.signed("before/update-$channel.json", scene.offer(facts, channel, version, code))
    private fun withdraw(really: Boolean = true, first: Boolean = false, before: Path? = scene.dir.resolve("before"), of: ReleaseFacts = facts, token: String? = "t") =
        Withdrawal(of, before, first, played.hub(token), scene.certificates.of(facts), ReleaseTags(Checkout.models.all), scene::say).run(really)
    private fun live(name: String) = played.of("x50").files[name]
    private fun before(name: String) = Files.readAllBytes(scene.dir.resolve("before/$name"))
    private fun refused(reason: String, action: () -> Unit) {
        assertThat(assertThrows<Exception>(action)).hasMessageThat().contains(reason)
        assertThat(played.changes).isEmpty()
    }

    @Test fun `without the last word it only shows what it would do`() {
        withdraw(really = false, token = null)
        assertThat(scene.said).containsAtLeast("would put ${files[0]} of 1.0.10-beta4 back on x50", "would turn ${facts.tag} into a draft: its links answer with 404, and its files stay")
        assertThat(played.changes).isEmpty()
    }

    @Test fun `the channels go first, and a second run finds nothing to do`() {
        withdraw()
        assertThat(played.changes.last()).isEqualTo("change ${facts.tag} draft=true")
        assertThat(played.changes.dropLast(1).filter { it.startsWith("upload") }).isEqualTo(files.flatMap { listOf("upload x50/$it", "upload x50/$it.sig") })
        for (name in files) assertThat(live(name)).isEqualTo(before(name))
        assertThat(played.of(facts.tag).draft).isTrue()
        played.changes.clear()
        withdraw()
        assertThat(played.changes).isEmpty()
    }

    @Test fun `a run that stopped goes on`() {
        played.fault = { if (it.startsWith("PATCH")) 502 else null }
        assertThrows<HubFailed> { withdraw() }
        assertThat(played.of(facts.tag).draft).isFalse()
        // An upload broke off between the two files, and another one between removing and writing.
        played.of("x50").files -= listOf("${files[0]}.sig", files[1])
        played.fault = { null }
        withdraw()
        for (name in files.flatMap { listOf(it, "$it.sig") }) assertThat(live(name)).isEqualTo(before(name))
        assertThat(played.of(facts.tag).draft).isTrue()
    }

    @Test fun `before the first beta with updates there was no channel`() {
        refused("(-Pfirst=true)") { withdraw(before = null) }
        refused("so this was not the first") { withdraw(first = true) }
        val older = played.release("x50-1.0.9-beta1", "lumen-os-x50-1.0.9-beta1-nogms-full-ota.zip" to "x")
        refused("x50-1.0.9-beta1 had updates already") { withdraw(first = true, before = null) }
        played.releases -= older
        withdraw(first = true, before = null)
        assertThat(played.of("x50").files).isEmpty()
        assertThat(played.of(facts.tag).draft).isTrue()
    }

    @Test fun `a release of Lumen OS Live alone has no channel`() {
        val live = Neutral.facts("g0109", "1.0.10-beta2")
        played.release(live.tag)
        withdraw(before = null, of = live)
        assertThat(played.changes).containsExactly("change ${live.tag} draft=true")
    }

    @Test fun `what stops it`() {
        val beta = facts.channels[0]
        val newer = """{"version":"1.0.10-beta6"}""".encodeToByteArray()
        for ((reason, fault) in listOf<Pair<String, () -> Unit>>(
            "somebody has published since" to { played.of("x50").files[beta.file] = newer },
            "is not an earlier file of this channel" to { saved(beta.name, code = facts.code) },
            "is not an earlier file of this channel" to { scene.signed("before/${beta.file}", scene.read("before/${beta.file}")!!.replace("\"x50\"", "\"x50max\"")) },
            "has no signature of g0111" to { Files.write(scene.dir.resolve("before/${beta.file}.sig"), before("${files[1]}.sig")) },
            "has no ${beta.file}.sig" to { Files.delete(scene.dir.resolve("before/${beta.file}.sig")) },
            "is a stable release" to { played.of(facts.tag).beta = false },
            "is marked Latest" to { played.latest = facts.tag },
            "GitHub shows no release" to { played.releases -= played.of(facts.tag) },
            "cannot be read" to { played.fault = { if (it.endsWith("${files[1]}.sig")) 500 else null } })) {
            begin()
            fault()
            refused(reason) { withdraw() }
        }
        played.fault = { null }
        begin()
        refused("GH_TOKEN is not set") { withdraw(token = null) }
    }
}
