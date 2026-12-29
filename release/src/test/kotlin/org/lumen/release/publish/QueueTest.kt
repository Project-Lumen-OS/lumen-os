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
import org.lumen.models.ReleaseVersion
import org.lumen.release.Checkout
import org.lumen.release.NextRelease
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.Wave
import org.lumen.release.hex
import org.lumen.release.sha256

/**
 * The queue alone: the programs behind its steps are played here. Asked are the order, the markers, who is waited for, and that nothing is published without the word about exactly this
 * build.
 */
class QueueTest {
    @TempDir lateinit var dir: Path
    private val played = PlayedGitHub().apply { main += Neutral.COMMIT; release("z9x-1.0.10", beta = false); release("x50") }
    private val calls = mutableListOf<String>()
    private val said = mutableListOf<String>()
    private var red: String? = null
    private var answered = false
    private var wave = Neutral.wave
    private val work get() = dir.resolve("work")

    private inner class Played : Work {
        private fun call(facts: ReleaseFacts, step: String) { calls += "${facts.model.id} $step"; if (red == calls.last()) throw Refused("all is lost") }
        private fun put(file: Path, text: String) { Files.createDirectories(file.parent); Files.writeString(file, text) }
        private fun answer(facts: ReleaseFacts, step: String) { if (!answered) throw Unsigned("a question"); call(facts, step) }

        override fun finished(facts: ReleaseFacts, image: Path, say: (String) -> Unit): String { call(facts, "image"); say("it is finished"); return sha256(image).hex() }
        override fun notes(facts: ReleaseFacts, to: Path, say: (String) -> Unit) = call(facts, "notes")
        override fun unsigned(facts: ReleaseFacts, image: Path, out: Path, say: (String) -> Unit) { call(facts, "unsigned"); put(out.resolve("payload.unsigned.bin"), "x") }
        override fun finish(facts: ReleaseFacts, image: Path, out: Path, notes: Path, say: (String) -> Unit) { call(facts, "finish"); put(out.resolve("payload.bin"), "x") }
        override fun kit(facts: ReleaseFacts, image: Path, out: Path, notes: Path, kit: Path, say: (String) -> Unit) {
            call(facts, "kit")
            put(kit.resolve("BUILD_INFO.txt"), "source_commit=${Neutral.COMMIT}\n")
            put(kit.resolve("notes.md"), "notes")
            for (name in facts.assets) put(kit.resolve(name), if (name == facts.image) "x".repeat(1 shl 20) else name)
            for (channel in (facts as? ReleaseFacts.Updates)?.channels.orEmpty()) { put(kit.resolve("channel/${channel.file}"), """{"version_code":${facts.let { it as ReleaseFacts.Updates }.code}}"""); put(kit.resolve("channel/${channel.file}.sig"), "s") }
        }
        override fun delta(facts: ReleaseFacts, image: Path, out: Path, from: Path, say: (String) -> Unit) = answer(facts, "delta")
        override fun digests(facts: ReleaseFacts, out: Path) = answer(facts, "digests")
        override fun sums(facts: ReleaseFacts, kit: Path) = answer(facts, "sums")
        override fun verify(facts: ReleaseFacts, kit: Path, say: (String) -> Unit) = call(facts, "verify")
        override fun publication(facts: ReleaseFacts, kit: Path, say: (String) -> Unit): Publication { call(facts, "publication"); return Publication(facts, kit, played.hub(), { emptyList() }, { _, _ -> }, say) }
        override fun open(facts: ReleaseFacts, say: (String) -> Unit) = call(facts, "open")
        override fun stable(facts: ReleaseFacts, work: Path, say: (String) -> Unit) = answer(facts, "stable")
    }

    @BeforeEach fun images() { for (model in listOf(OTA, LIVE)) image(model, model) }
    @AfterEach fun close() = played.close()

    private fun image(model: String, text: String) { Files.createDirectories(dir.resolve("images/$model")).let { Files.writeString(it.resolve("system.img"), text); Files.writeString(it.resolve("summary.tsv"), "") } }
    private fun queue() = Queue(wave, { ReleaseFacts.of(Checkout.models[it.model], it.next, wave) }, work, Played(), said::add)
    /** The words of one run about the two models, and whether it has ended well. */
    private fun run(vararg models: String = arrayOf(LIVE, OTA), publish: Boolean = false, until: Step = Step.CLEAN, images: Path = dir.resolve("images"), free: Long = 0): Boolean {
        calls.clear(); said.clear()
        return runCatching { queue().run(models.toList(), Queue.Order(images, publish, until, free)) }.isSuccess
    }
    private fun at(model: String) = queue().walk(listOf(model), Queue.Order(until = Step.IMAGE)).getValue(model).step
    private fun toTheGo(vararg models: String = arrayOf(LIVE, OTA)) { answered = true; run(*models); answered = false }
    private fun refused(reason: String, action: () -> Unit) = assertThat(assertThrows<Refused>(action)).hasMessageThat().contains(reason)

    @Test fun `each kind goes its way as far as it gets`() {
        assertThat(run()).isTrue()
        assertThat(calls).containsExactly("g0114 image", "g0114 notes", "g0114 kit", "g0111 image", "g0111 notes", "g0111 unsigned").inOrder()
        assertThat(said).containsAtLeast("WAITS    g0114 at sums for the signature: a question", "WAITS    g0111 at digests for the signature: a question")
        run()
        assertThat(calls).isEmpty() // nothing is made twice
        answered = true
        run()
        assertThat(calls).containsExactly("g0114 sums", "g0114 verify", "g0114 publication", "g0111 digests", "g0111 finish", "g0111 kit", "g0111 sums", "g0111 verify", "g0111 publication").inOrder()
        assertThat(Files.exists(work.resolve("$OTA/out/payload.bin"))).isFalse()
        assertThat(played.changes).isEmpty()
    }

    @Test fun `no further than somebody says`() {
        answered = true
        run(until = Step.DIGESTS) // a release of Live alone has no such step, and ends before it
        assertThat(calls).containsExactly("g0114 image", "g0114 notes", "g0111 image", "g0111 notes", "g0111 unsigned", "g0111 digests").inOrder()
        run(until = Step.DRY)
        queue().go(OTA, Neutral.COMMIT, "x50-1.0.10-beta5")
        run(OTA, publish = true, until = Step.RELEASE)
        assertThat(at(OTA)).isEqualTo(Step.CHANNEL)
        assertThat(played.of("x50").files).isEmpty()
        run(OTA, publish = true, until = Step.CHANNEL)
        assertThat(at(OTA)).isEqualTo(Step.CLEAN)
        assertThat(played.of("x50").files).hasSize(4)
    }

    @Test fun `nothing goes out without the word about this build`() {
        toTheGo()
        run(publish = true)
        assertThat(said.count { "the go: ./gradlew releaseGo" in it }).isEqualTo(2)
        refused("g0114 is held back with the word open") { queue().go(LIVE, Neutral.COMMIT) }
        refused("this is x50-1.0.10-beta5 of the commit") { queue().go(OTA, Neutral.COMMIT, "x50-1.0.10-beta6") }
        refused("this is x50-1.0.10-beta5 of the commit") { queue().go(OTA, "f".repeat(40)) }
        queue().go(OTA, Neutral.COMMIT, "x50-1.0.10-beta5")
        run()
        assertThat(said).contains("WAITS    g0111 at release for releasePublish with GH_TOKEN, the go is there")
        assertThat(played.changes).isEmpty()
        run(publish = true)
        assertThat(played.changes.first()).startsWith("create x50-1.0.10-beta5 ")
        assertThat(said.last()).isEqualTo("1 done, 1 wait, 0 stopped")
        // The large files are gone, and what a withdrawal needs is there.
        assertThat(Files.exists(work.resolve("$OTA/image")) || Files.exists(work.resolve("$OTA/kit/lumen-os-x50-1.0.10-beta5-nogms-system.img"))).isFalse()
        assertThat(Files.exists(work.resolve("$OTA/kit/SHA256SUMS")) && Files.exists(work.resolve("$OTA/kit/live_before"))).isTrue()
        refused("is out. Take it back") { queue().again(OTA, Step.KIT) }
    }

    @Test fun `a word about another build`() {
        toTheGo()
        queue().go(OTA, Neutral.COMMIT)
        Files.writeString(work.resolve("$OTA/GO"), "x50-1.0.10-beta5 ${Neutral.COMMIT} ${"0".repeat(64)}\n")
        assertThat(run(publish = true)).isFalse()
        assertThat(said.single { it.startsWith("STOPPED") }).contains("is about another build")
        assertThat(played.changes).isEmpty()
    }

    @Test fun `a stable goes the way of a beta and becomes the stable at the end`() {
        val row = Neutral.wave[OTA]!!
        wave = Wave(listOf(NextRelease(OTA, row.last, row.day, ReleaseVersion.read("1.0.10")!!, row.way, row.group, row.decision)))
        // Whether everybody may get it is asked before the first change: behind the beta channel it would be too late.
        red = "g0111 open"
        toTheGo(OTA)
        assertThat(calls.takeLast(2)).containsExactly("g0111 verify", "g0111 open").inOrder()
        assertThat(at(OTA)).isEqualTo(Step.DRY)
        assertThat(played.changes).isEmpty()
        red = null
        toTheGo(OTA)
        assertThat(calls).containsExactly("g0111 open", "g0111 publication").inOrder()
        queue().go(OTA, Neutral.COMMIT, "x50-1.0.10")
        run(OTA, publish = true)
        assertThat(played.of("x50").files).hasSize(4) // whoever follows the betas gets it first
        assertThat(said).contains("WAITS    g0111 at stable for the signature: a question")
        answered = true
        run(OTA, publish = true)
        assertThat(calls).containsExactly("g0111 stable")
        assertThat(at(OTA)).isNull()
    }

    @Test fun `a version that is out from another run says so`() {
        toTheGo(OTA)
        queue().go(OTA, Neutral.COMMIT)
        played.release("x50-1.0.10-beta5", "BUILD_INFO.txt" to "of another run")
        val stand = queue().walk(listOf(OTA), Queue.Order(publish = true, until = Step.RELEASE)).getValue(OTA)
        assertThat(stand.step).isEqualTo(Step.RELEASE)
        assertThat(stand.why).isInstanceOf(Overtaken::class.java)
        assertThat(played.changes).isEmpty()
    }

    @Test fun `one that stops does not stop the others`() {
        red = "g0114 kit"
        assertThat(run()).isFalse()
        assertThat(said.single { it.startsWith("STOPPED") }).isEqualTo("STOPPED  g0114 at kit: all is lost (${work.resolve("g0114/log/kit.log")})")
        assertThat(calls).contains("g0111 unsigned")
        assertThat(Files.readString(work.resolve("g0114/log/image.log"))).isEqualTo("it is finished\n")
        red = null
        run()
        assertThat(calls).containsExactly("g0114 kit")
    }

    @Test fun `a delta belongs between the package and the kit`() {
        answered = true
        run(until = Step.DIGESTS)
        refused("g0111 is at finish. A delta is made when the package is finished") { queue().delta(OTA, dir) }
        run(until = Step.FINISH)
        queue().delta(OTA, dir)
        assertThat(calls.last()).isEqualTo("g0111 delta")
        refused("g0114 is at kit") { queue().delta(LIVE, dir) }
        run(until = Step.KIT)
        refused("g0111 is at sums") { queue().delta(OTA, dir) }
    }

    @Test fun `another image begins again`() {
        run()
        Files.delete(work.resolve("$LIVE/image/system.img"))
        Files.writeString(work.resolve("$LIVE/image/system.img"), "another image")
        assertThat(run(LIVE)).isFalse()
        assertThat(said.single { it.startsWith("STOPPED") }).contains("is no longer the image of the steps before")
        said.clear()
        queue().again(LIVE, Step.IMAGE)
        assertThat(said).containsExactly("forgot g0114 image", "forgot g0114 notes", "forgot g0114 kit")
        assertThat(run(LIVE)).isTrue()
        assertThat(calls).containsExactly("g0114 image", "g0114 notes", "g0114 kit").inOrder()
        refused("has the steps image notes kit") { queue().again(LIVE, Step.UNSIGNED) }
    }

    @Test fun `room and images that are missing`() {
        run(LIVE, free = Long.MAX_VALUE / 2)
        assertThat(said.first()).contains("for room on the disk")
        run(LIVE, images = dir)
        assertThat(said.first()).contains("for its signed image in")
        assertThat(run(*emptyArray(), images = dir)).isTrue()
        assertThat(said).containsExactly("ABSENT   no image here of g0114 g0111 g0109", "0 done, 3 wait, 0 stopped").inOrder()
        refused("no row in tools/release/wave.tsv for g0100") { queue().run(listOf("g0100"), Queue.Order()) }
    }

    @Test fun `one queue works in a folder`() {
        java.nio.channels.FileChannel.open(Files.createDirectories(work).resolve("lock"), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE).use { file ->
            file.lock()
            refused("another queue works") { queue().walk(listOf(OTA), Queue.Order()) }
        }
    }

    @Test fun `how far each one is`() {
        run()
        said.clear()
        queue().status(listOf(LIVE, OTA))
        assertThat(said.map { it.substringBefore(' ') to it.substringAfterLast(' ') }).containsExactly(LIVE to "sums", OTA to "digests").inOrder()
    }

    private companion object { const val OTA = "g0111"; const val LIVE = "g0114" }
}
