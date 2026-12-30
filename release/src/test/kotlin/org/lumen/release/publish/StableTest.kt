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
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.sign.QuestionKind

/** What is asked before a release becomes the stable of its model, in which order what is changed, and that a run which stopped goes on. */
class StableTest {
    @TempDir lateinit var dir: Path
    private val played = PlayedGitHub()
    private lateinit var scene: Scene
    private lateinit var facts: ReleaseFacts
    private var answered = true
    private var open: (ReleaseFacts.Updates) -> Unit = {}

    @BeforeEach fun begin() = begin("g0111")
    @AfterEach fun close() = played.close()

    private fun begin(model: String) {
        scene = Scene(Files.createTempDirectory(dir, "scene"), model)
        facts = Neutral.facts(model, if (model == "g0109") "1.0.10-beta2" else "1.0.10-beta5")
        played.releases.clear()
        played.changes.clear()
        played.release("z9x-1.0.10", beta = false)
        played.release(facts.tag)
        (facts as? ReleaseFacts.Updates)?.let { facts ->
            scene.kit(facts)
            played.release(facts.channelTag)
            offer(facts.channels.single { it.packages }.name)
            offer(facts.stable.name, "1.0.9", 1000999)
        }
    }

    private val updates get() = facts as ReleaseFacts.Updates
    private fun offer(channel: String, version: String = "${facts.version}", code: Int = updates.code, more: Map<String, Any> = emptyMap()) {
        val file = scene.signed("out/update-$channel.json", scene.offer(updates, channel, version, code, more))
        for (name in listOf("${file.fileName}", "${file.fileName}.sig")) played.of(updates.channelTag).files[name] = Files.readAllBytes(file.resolveSibling(name))
    }
    private fun stable(really: Boolean = true, token: String? = "t") = Stable(facts, scene.dir.resolve("work"), played.hub(token), scene.certificates.of(facts), { open(it) }, { source, name ->
        if (!answered) throw Unsigned("a question")
        Files.write(source.resolve("$name.sig"), Neutral.signature(Files.readAllBytes(source.resolve(name))))
    }, scene::say).run(really)
    private fun refused(reason: String, action: () -> Unit = { stable() }) {
        assertThat(assertThrows<Exception>(action)).hasMessageThat().contains(reason)
        assertThat(played.changes).isEmpty()
    }

    @Test fun `without the last word it only shows what it would do`() {
        stable(really = false, token = null)
        assertThat(scene.said).containsAtLeast("would make x50-1.0.10-beta5 a normal release", "would put update-x50-nogms.json on x50")
        assertThat(played.changes).isEmpty()
    }

    @Test fun `the way of a stable`() {
        val before = played.text("x50", "update-x50-nogms.json")
        stable()
        assertThat(played.changes).containsExactly("change x50-1.0.10-beta5 prerelease=false make_latest=\"false\"", "remove x50/update-x50-nogms.json", "upload x50/update-x50-nogms.json", "remove x50/update-x50-nogms.json.sig", "upload x50/update-x50-nogms.json.sig").inOrder()
        // Only one word is another one than in the beta channel.
        assertThat(played.text("x50", "update-x50-nogms.json")).isEqualTo(played.text("x50", "update-x50-test.json")!!.replace("\"x50-test\"", "\"x50-nogms\""))
        assertThat(scene.read("work/live_before/update-x50-nogms.json")).isEqualTo(before)
        played.changes.clear()
        stable()
        assertThat(played.changes).isEmpty()
        assertThat(scene.read("work/live_before/update-x50-nogms.json")).isEqualTo(before)
    }

    @Test fun `it goes on where it stopped`() {
        played.fault = { if (it.startsWith("POST uploads") && played.changes.last() == "remove x50/update-x50-nogms.json.sig") 502 else null }
        assertThrows<HubFailed> { stable() }
        played.fault = { null }
        played.changes.clear()
        stable()
        assertThat(played.changes).containsExactly("upload x50/update-x50-nogms.json.sig")
    }

    @Test fun `without the signature nothing changes`() {
        answered = false
        assertThrows<Unsigned> { stable() }
        assertThat(played.changes).isEmpty()
    }

    /** With the real question, while the computer with the keys needs some seconds for it. */
    @Test fun `what is taken back while it waits for the signature does not go out`() {
        for ((reason, back) in listOf<Pair<String?, () -> Unit>>(
            null to {},
            "is not out" to { played.of(facts.tag).draft = true },
            "the beta channel offers 1.0.10-beta4, not" to { offer("x50-test", "1.0.10-beta4", 1001004) },
            "it stays closed" to { open = { throw Refused("it stays closed") } })) {
            begin()
            val handover = scene.dir.resolve("handover")
            var clock = 0L
            val signatures = Signatures(handover, scene.certificates, Patience(7, 360, { clock }, { clock += it; back(); answerAll(handover) }))
            fun stable() = signatures.patiently { Stable(facts, scene.dir.resolve("work"), played.hub(), scene.certificates.of(facts), { open(it) },
                { source, name -> signatures.sign(QuestionKind.STABLE, facts.model.id, "${facts.version}", scene.certificates.of(facts), source, listOf(name)) }, scene::say).run(true) }
            assertThrows<Unsigned> { stable() }
            hangOut(handover)
            if (reason == null) stable().also { assertThat(played.changes).hasSize(5) } else refused(reason) { stable() }
            assertThat(clock).isEqualTo(5)
        }
    }

    @Test fun `old images of the Z9X read the release marked Latest`() {
        begin("g0082")
        played.of("z9x-1.0.10").files.putAll(mapOf("update-public-nogms.json" to "old".encodeToByteArray(), "update-public-nogms.json.sig" to "old".encodeToByteArray()))
        stable()
        assertThat(played.changes.takeLast(1)).containsExactly("upload z9x-1.0.10/update-public-nogms.json.sig")
        assertThat(played.text("z9x-1.0.10", "update-public-nogms.json")).isEqualTo(played.text("z9x", "update-public-nogms.json"))
    }

    @Test fun `the first stable of a model`() {
        played.of("x50").files -= listOf("update-x50-nogms.json", "update-x50-nogms.json.sig")
        stable()
        assertThat(played.changes).hasSize(3)
        assertThat(Files.exists(scene.dir.resolve("work/live_before"))).isFalse()
    }

    @Test fun `a model without updates`() {
        begin("g0109")
        stable()
        assertThat(played.changes).containsExactly("change ${facts.tag} prerelease=false make_latest=\"false\"")
    }

    @Test fun `what stops it`() {
        val beta = "x50-test"
        for ((reason, fault) in listOf<Pair<String, () -> Unit>>(
            "is not out" to { played.releases -= played.of(facts.tag) },
            "is not out" to { played.of(facts.tag).draft = true },
            "is not out with its signature" to { played.of("x50").files -= "update-$beta.json.sig" },
            "has no signature of g0111" to { played.of("x50").files["update-$beta.json.sig"] = ByteArray(256) },
            "the beta channel offers 1.0.10-beta6, not" to { offer(beta, "1.0.10-beta6", 1001006) },
            "is one of x50max" to { offer(beta, more = mapOf("device" to "x50max")) },
            "version_code 1001005 is below the live 1001006" to { offer("x50-nogms", "1.0.10-beta6", 1001006) },
            "trial_only absent differs from the live true" to { offer("x50-nogms", "1.0.9", 1000999, mapOf("trial_only" to true)) },
            "it stays closed" to { open = { throw Refused("it stays closed") } })) {
            begin()
            fault()
            refused(reason)
        }
        open = {}
        begin()
        refused("GH_TOKEN is not set") { stable(token = null) }
    }
}
