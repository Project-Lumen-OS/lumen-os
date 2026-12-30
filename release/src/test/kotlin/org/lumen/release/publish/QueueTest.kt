// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.models.ReleaseVersion
import org.lumen.release.Certificate
import org.lumen.release.Checkout
import org.lumen.release.NextRelease
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.Wave
import org.lumen.release.Way
import org.lumen.release.hex
import org.lumen.release.sha256
import org.lumen.sign.QuestionKind

/**
 * The queue alone: the programs behind its steps are played here. Asked are the order, the markers, who is waited for, and that nothing is published without the word about exactly this
 * build.
 */
class QueueTest {
    @TempDir lateinit var dir: Path
    private val played = PlayedGitHub().apply { main += Neutral.COMMIT; release("z9x-1.0.10", beta = false); release("x50") }
    private val calls = Collections.synchronizedList(mutableListOf<String>())
    private val said = Collections.synchronizedList(mutableListOf<String>())
    private var red: String? = null
    /** What happens while a program is at work, `g0111 finish`. */
    private var during: (String) -> Unit = {}
    private var answered = false
    /** Asks for the last signature of a stable as the real program does, and may wait for it. */
    private var signatures: Signatures? = null
    private var wave = Neutral.wave
    private val work get() = dir.resolve("work")

    private inner class Played : Work {
        private fun call(facts: ReleaseFacts, step: String) { val name = "${facts.model.id} $step"; calls += name; during(name); if (red == name) throw Refused("all is lost") }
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
        override fun stable(facts: ReleaseFacts, work: Path, say: (String) -> Unit) {
            put(work.resolve("stable.json"), facts.tag)
            signatures?.sign(QuestionKind.STABLE, facts.model.id, "${facts.version}", Certificate(Neutral.certificate), work, listOf("stable.json"))
            answer(facts, "stable")
        }
        override fun <T> patiently(step: () -> T): T = signatures.let { if (it == null) step() else it.patiently(step) }
    }

    @BeforeEach fun images() { for (model in listOf(OTA, LIVE)) image(model, model) }
    @AfterEach fun close() = played.close()

    private fun image(model: String, text: String) { Files.createDirectories(dir.resolve("images/$model")).let { Files.writeString(it.resolve("system.img"), text); Files.writeString(it.resolve("summary.tsv"), "") } }
    private fun facts(row: NextRelease) = ReleaseFacts.of(Checkout.models[row.model], row.next, wave)
    private fun updates(row: NextRelease) = facts(row) as ReleaseFacts.Updates
    /** With one lane there is one order of all calls. */
    private fun queue(lanes: Int = 1, usable: Long = Long.MAX_VALUE) = Queue(wave, ::facts, work, Played(), said::add, lanes) { usable }
    /** The words of one run about the two models, and whether it has ended well. */
    private fun run(vararg models: String = arrayOf(LIVE, OTA), publish: Boolean = false, until: Step = Step.CLEAN, images: Path = dir.resolve("images"), free: Long = 0, lanes: Int = 1, usable: Long = Long.MAX_VALUE): Boolean {
        calls.clear(); said.clear()
        return runCatching { queue(lanes, usable).run(models.toList(), Queue.Order(images, publish, until, free)) }.isSuccess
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

    @Test fun `who waits for the last signature holds up nobody, and is asked for the word once more behind that`() {
        wave = Wave(listOf(OTA, "g0100").map { NextRelease(it, null, null, ReleaseVersion.read("1.0.10")!!, Way.OTA, 1, "press") })
        image("g0100", "g0100")
        toTheGo(OTA, "g0100")
        for (row in wave.rows) queue().go(row.model, Neutral.COMMIT)
        run(OTA, "g0100", publish = true, until = Step.CHANNEL)
        assertThat(said.filter { it.startsWith("STOPPED") || it.startsWith("WAITS") }).isEmpty()
        answered = true
        val handover = dir.resolve("handover")
        val other = CountDownLatch(1)
        var (clock, free) = 0L to false
        signatures = Signatures(handover, Scene(Files.createDirectory(dir.resolve("scene"))).certificates, Patience(7, 360, { clock }, {
            clock += it
            // The other model has its answer. It gets through while this one waits, or this breaks.
            free = other.await(20, TimeUnit.SECONDS)
            Files.delete(work.resolve("$OTA/GO"))
            answerAll(handover)
        }))
        run(OTA, "g0100", publish = true, lanes = 2)
        assertThat(calls).isEmpty()
        hangOut(handover)
        answerAll(handover)
        Files.delete(Files.list(handover).use { all -> all.filter { "stable-$OTA-" in "$it" }.toList() }.single().resolve("answer.tsv"))
        during = { call -> if (call == "g0100 stable") other.countDown() }
        run(OTA, "g0100", publish = true, lanes = 2)
        assertThat(free to clock).isEqualTo(true to 5L)
        assertThat(calls).containsExactly("g0100 stable")
        assertThat(said.single { it.startsWith("WAITS") }).contains("$OTA at stable for the go: ./gradlew releaseGo")
        assertThat(at("g0100")).isNull()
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
        run(LIVE, free = 1, usable = 10)
        assertThat(said.first()).contains("for room on the disk")
        assertThat(run(LIVE, until = Step.IMAGE, usable = 10)).isTrue() // twice the five bytes of its image
        queue().again(LIVE, Step.IMAGE)
        run(LIVE, images = dir)
        assertThat(said.first()).contains("for its signed image in")
        assertThat(run(*emptyArray(), images = dir)).isTrue()
        assertThat(said).containsExactly("ABSENT   no image here of g0114 g0111 g0109", "0 done, 3 wait, 0 stopped").inOrder()
        refused("no row in tools/release/wave.tsv for g0100") { queue().run(listOf("g0100"), Queue.Order()) }
    }

    /** Three models with updates, the first one in a group of its own. */
    private fun three() {
        wave = Wave(listOf(OTA to 1, "g0100" to 2, "g0063" to 2).map { (model, group) -> NextRelease(model, null, null, ReleaseVersion.read("1.0.10-beta5")!!, Way.OTA, group, "press") })
        for (row in wave.rows) {
            image(row.model, row.model)
            updates(row).channelTag.let { tag -> if (played.releases.none { it.tag == tag }) played.release(tag) }
        }
        answered = true
    }
    /** How many are at work from the call [from] to the call [to], at most. */
    private fun most(from: String, to: String, more: (String) -> Unit = {}): () -> Int {
        val (now, most) = AtomicInteger() to AtomicInteger()
        during = { call ->
            if (call.endsWith(" $from")) most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
            more(call)
            if (call.endsWith(" $to")) { Thread.sleep(50); now.decrementAndGet() }
        }
        return most::get
    }

    @Test fun `some models are on their way at the same time`() {
        three()
        // Two have to be there at once, or this breaks. What takes the whole computer is done for one of them alone.
        val both = CyclicBarrier(2)
        val payloads = most("unsigned", "unsigned") { call -> if (call in listOf("g0111 finish", "g0100 finish")) both.await(20, TimeUnit.SECONDS) }
        assertThat(run(*emptyArray(), lanes = 2)).isTrue()
        assertThat(payloads()).isEqualTo(1)
        assertThat(said.last()).isEqualTo("0 done, 3 wait, 0 stopped")
        assertThat(said.filter { it.startsWith("WAITS") }.map { it.split(Regex(" +"))[1] }).containsExactly("g0111", "g0100", "g0063").inOrder()
        for (row in wave.rows) {
            assertThat(calls.filter { it.startsWith(row.model) }.map { it.substringAfter(' ') }).containsExactly("image", "notes", "unsigned", "digests", "finish", "kit", "sums", "verify", "publication").inOrder()
            assertThat(said.filter { Regex("\\d\\d:\\d\\d:\\d\\d  ${row.model} +1\\.0\\.10-beta5 +[a-z]+ +\\d+ s").matches(it) }).hasSize(9)
            assertThat(Files.readString(work.resolve("${row.model}/log/image.log"))).isEqualTo("it is finished\n")
        }
    }

    @Test fun `a group goes out behind the one before it, and the channels one after the other`() {
        three()
        /** The models whose channel files these changes are about, or whose releases. */
        fun ofChannels() = played.changes.mapNotNull { change -> wave.rows.singleOrNull { row -> updates(row).channels.any { change.startsWith("upload ${updates(row).channelTag}/${it.file}") } }?.model }
        fun ofReleases() = played.changes.mapNotNull { change -> wave.rows.singleOrNull { row -> Regex("(create|upload) ${updates(row).tag}[ /].*").matches(change) }?.model }
        run(*emptyArray(), lanes = 3)
        for (row in wave.rows) queue().go(row.model, Neutral.COMMIT)
        during = { call -> if (call == "g0111 publication") Thread.sleep(200) } // the others would be out by then
        assertThat(run(*emptyArray(), publish = true, lanes = 3)).isTrue()
        val own = listOf(updates(wave.rows.first()).tag, *updates(wave.rows.first()).channels.map { it.file }.toTypedArray())
        assertThat(played.changes.indexOfLast { change -> own.any { it in change } }).isEqualTo(ofReleases().count { it == OTA } + ofChannels().count { it == OTA } - 1)
        for (models in listOf(ofReleases(), ofChannels())) assertThat(models.toSet()).containsExactly("g0111", "g0100", "g0063")
        assertThat(ofChannels().zipWithNext().count { (one, next) -> one != next }).isEqualTo(2)
    }

    @Test fun `a group that stops does not keep the next one`() {
        three()
        run(*emptyArray(), lanes = 3)
        for (row in wave.rows) queue().go(row.model, Neutral.COMMIT)
        red = "g0111 publication"
        assertThat(run(*emptyArray(), publish = true, lanes = 3)).isFalse()
        assertThat(said.single { it.startsWith("STOPPED") }).contains("g0111 at release: all is lost")
        assertThat(said).contains("2 done, 0 wait, 1 stopped")
        assertThat(played.changes.none { "x50-1.0.10-beta5" in it }).isTrue()
    }

    @Test fun `an error of a program stops one model alone`() {
        three()
        during = { call -> if (call == "g0100 finish") throw OutOfMemoryError("played") }
        assertThat(run(*emptyArray(), lanes = 3)).isFalse()
        assertThat(said.filter { it.startsWith("STOPPED") || it.startsWith("WAITS") }.map { it.split(Regex(" +")).take(4).joinToString(" ") }).containsExactly("WAITS g0111 at go", "STOPPED g0100 at finish:", "WAITS g0063 at go")
        assertThat(Files.readString(work.resolve("g0100/log/finish.log"))).startsWith("STOPPED java.lang.OutOfMemoryError: played\n\tat ")
    }

    @Test fun `the disk is counted for all of them together`() {
        // An image has five bytes here, and all that is made of it five times as many.
        for ((usable, free, wanted) in listOf(Triple(75L, 0L, 3), Triple(74L, 0L, 2), Triple(74L, 25L, 1))) {
            work.toFile().deleteRecursively()
            three()
            val met = CyclicBarrier(wanted)
            val there = most("image", "kit") { call -> if (call in listOf("g0111 notes", "g0100 notes", "g0063 notes").take(wanted)) met.await(20, TimeUnit.SECONDS) }
            assertThat(run(*emptyArray(), lanes = 3, usable = usable, free = free)).isTrue()
            assertThat(said.last()).isEqualTo("0 done, 3 wait, 0 stopped")
            assertThat(there()).isEqualTo(wanted)
        }
        // Behind that nobody is refused: one goes on when it is alone, as if there were one lane.
        work.toFile().deleteRecursively()
        run(*emptyArray(), until = Step.DIGESTS, lanes = 3)
        val there = most("finish", "finish")
        assertThat(run(*emptyArray(), until = Step.FINISH, lanes = 3, usable = 1)).isTrue()
        assertThat(there()).isEqualTo(1)
        assertThat(said.last()).isEqualTo("3 done, 0 wait, 0 stopped")
    }

    @Test fun `what comes back for the channels is counted too`() {
        // Twice the five bytes of an image for the model whose release is out, and as many for the other one.
        for ((usable, wanted) in listOf(20L to 2, 19L to 1)) {
            work.toFile().deleteRecursively()
            played.releases.removeIf { it.tag != "z9x-1.0.10" }
            three()
            val models = arrayOf("g0100", "g0063")
            run(*models)
            for (model in models) queue().go(model, Neutral.COMMIT)
            run("g0100", publish = true, until = Step.RELEASE)
            // One is at its channels then and the other one at its release. Where there is room for both they have to meet, or this breaks. Where there is none, a second one would come within the pause.
            val met = CyclicBarrier(wanted)
            val begun = Collections.synchronizedSet(mutableSetOf<String>())
            val there = most("publication", "publication") { call -> if (begun.add(call)) { met.await(20, TimeUnit.SECONDS); if (wanted == 1) Thread.sleep(300) } }
            assertThat(run(*models, publish = true, until = Step.CHANNEL, lanes = 2, usable = usable)).isTrue()
            assertThat(there()).isEqualTo(wanted)
            during = {}
        }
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
