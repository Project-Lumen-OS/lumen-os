// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.line
import org.lumen.release.Certificates
import org.lumen.release.Checkout
import org.lumen.release.REPOSITORY
import org.lumen.release.ReleaseFacts
import org.lumen.release.ReleaseTags
import org.lumen.release.Wave
import org.lumen.release.ota.FieldUpdates
import org.lumen.release.ota.Keys
import org.lumen.release.ota.MadeImage
import org.lumen.release.ota.MadePrograms
import org.lumen.release.ota.ReleaseFiles
import org.lumen.release.ota.SmallCheckout
import org.lumen.release.ota.refused
import org.lumen.release.ota.signDigests

/**
 * The whole way of two releases, from the signed image to what an installed system is offered, and back. Only what no test can have is played: the file system of the image, the programs of Android, GitHub, the
 * Store and the computer with the keys.
 */
class WorksTest {
    @TempDir lateinit var dir: Path
    private val played = PlayedGitHub(REPOSITORY).apply { main += MadeImage.COMMIT; release("z9x-1.0.10", beta = false) }
    @AfterEach fun close() = played.close()

    private inner class Way(private val model: String, version: String, way: String) {
        val checkout = SmallCheckout(dir, model).apply {
            write(Wave.FILE, "$model\t1.0.10-beta1\t2026-12-01\t$version\t$way\t1\tyes\n")
            for (name in listOf("changes/notes.toml") + Files.walk(Checkout.root.resolve("docs/install")).use { all -> all.filter { "$it".endsWith(".md") }.map { "${Checkout.root.relativize(it)}" }.toList() }) write(name, Checkout.text(name))
        }
        val facts = checkout.facts(model, version)
        val place: Path = dir.resolve("work")
        private val handover = Files.createDirectory(dir.resolve("handover"))
        private val certificates = Certificates(checkout.root, checkout.models.all)
        private val hub = played.hub()
        private val said = mutableListOf<String>()
        private val files = ReleaseFiles(checkout.root, checkout.models, checkout.wave, certificates, MadeImage::read, { MadePrograms() }, hub::file)
        private val queue = Queue(checkout.wave, { facts }, place, Works(checkout.root, checkout.models, checkout.wave, certificates, hub, Signatures(handover, certificates), files) { emptyList() }, said::add)

        init { MadeImage(dir.resolve("images/$model"), checkout, model, version).write() }

        /** One start of the queue -> the step at which the model stands. */
        fun run(publish: Boolean = false): Step? = queue.walk(listOf(model), Queue.Order(dir.resolve("images"), publish)).getValue(model).let { stand ->
            if (stand.why !is org.lumen.release.Waits?) throw AssertionError("stopped at ${stand.step}", stand.why)
            stand.step
        }
        fun answer() = answerAll(handover) { name, bytes ->
            if (!name.endsWith(".hash")) Keys.updates.sign(bytes) else Files.createTempDirectory(dir, "digest").let { folder ->
                for (other in listOf("payload", "metadata")) Files.write(folder.resolve("$other.hash"), bytes)
                signDigests(folder, Keys.updates)
                Files.readAllBytes(folder.resolve("payload.sig"))
            }
        }
        fun go() = queue.go(model, MadeImage.COMMIT, facts.tag)
        fun withdraw(before: Path?) = Withdrawal(facts, before, false, hub, certificates.of(facts), ReleaseTags(checkout.models.all), said::add).run(really = true)
    }

    @Test fun `a beta with updates`() {
        val way = Way("g0111", "1.0.10-beta36", "ota")
        val facts = way.facts as ReleaseFacts.Updates
        // What the channels say today, signed by the key of the model.
        val before = facts.channels.associate { it.file to jsonObject("device" to facts.wire, "channel" to it.name, "model" to "G0111", "version" to "1.0.10-beta35", "version_code" to 1001035, *if (it.packages) emptyArray() else arrayOf("trial_only" to true)).line().toByteArray() }
        played.release(facts.channelTag).files.putAll(before.flatMap { (name, text) -> listOf(name to text, "$name.sig" to Keys.updates.sign(text)) })

        assertThat(way.run()).isEqualTo(Step.DIGESTS)
        way.answer()
        assertThat(way.run()).isEqualTo(Step.SUMS)
        way.answer()
        assertThat(way.run()).isEqualTo(Step.GO)
        assertThat(played.changes).isEmpty()
        way.go()
        val kit = way.place.resolve("g0111/kit")
        val offered = facts.channels.associate { it.file to Files.readAllBytes(kit.resolve("channel/${it.file}")) }
        assertThat(way.run(publish = true)).isNull()

        assertThat(played.of(facts.tag).files.keys).containsExactlyElementsIn(listOf("BUILD_INFO.txt") + facts.assets)
        assertThat(played.tags[facts.tag]).isEqualTo(MadeImage.COMMIT)
        for ((name, text) in offered) assertThat(played.of(facts.channelTag).files[name]).isEqualTo(text)
        way.withdraw(kit.resolve(Publication.BEFORE))
        for ((name, text) in before) assertThat(played.of(facts.channelTag).files[name]).isEqualTo(text)
        assertThat(played.of(facts.tag).draft).isTrue()
    }

    /** The dry run of a stable asks it, so nobody is offered one whose own channel is closed. */
    @Test fun `whether the stable channel is open`() {
        val checkout = SmallCheckout(dir, "g0130")
        val certificates = Certificates(checkout.root, checkout.models.all)
        fun open(model: String, pairs: String = "") = Works(checkout.root, checkout.models, checkout.wave, certificates, played.hub(), Signatures(dir, certificates), field = FieldUpdates { """{"day":"2026-12-28","pairs":[$pairs]}""".toByteArray() }).open(checkout.facts(model, "1.0.10")) {}
        refused("the statistics know no update over the air") { open("g0130") }
        open("g0130", """{"model":"${checkout.models["g0130"].knownAs}","method":"ota_full","from_version":"1.0.10-beta1","to_version":"1.0.10-beta2","units":1}""")
        open("g0109") // it has no channel
    }

    @Test fun `a beta of Lumen OS Live alone`() {
        val way = Way("g0109", "1.0.10-beta16", "live")
        assertThat(way.run()).isEqualTo(Step.SUMS)
        way.answer()
        assertThat(way.run()).isEqualTo(Step.GO)
        way.go()
        assertThat(way.run(publish = true)).isNull()
        assertThat(played.changes.map { it.substringBefore(' ') to it.substringAfter('/', "") }).containsExactlyElementsIn(listOf("create" to "") + (listOf("BUILD_INFO.txt") + way.facts.assets).map { "upload" to it }).inOrder()
        way.withdraw(null)
        assertThat(played.of(way.facts.tag).draft).isTrue()
    }
}
