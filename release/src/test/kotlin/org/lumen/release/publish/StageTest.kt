// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.release.Refused
import org.lumen.release.Waits

/** How far each stage of a release lets the queue go, and what it says about that where everybody can read it. */
class StageTest {
    @TempDir lateinit var dir: Path
    private val calls = mutableListOf<String>()
    private val said = mutableListOf<String>()
    private var stands = mapOf<String, Queue.Stand>()

    /** A queue that says what it was asked. */
    private inner class Asked : Line {
        override fun walk(models: List<String>, order: Queue.Order): Map<String, Queue.Stand> {
            calls += "walk $models ${dir.relativize(order.images!!)} publish=${order.publish} until=${order.until.word}"
            return models.associateWith { stands[it] ?: Queue.Stand(null, null) }
        }
        override fun go(model: String, commit: String, tag: String?) { calls += "go $model $commit" }
    }

    @BeforeEach fun images() { Files.createDirectories(dir.resolve("images")); models("g0111\t1.0.10-beta5\ng0109\t1.0.10-beta2\n") }
    private fun models(text: String) { Files.writeString(dir.resolve("models.tsv"), text) }
    private fun run(stage: Stage): Stages.Report { calls.clear(); return Stages(Neutral.wave, dir, "c0", { place -> assertThat(place).isEqualTo(dir.resolve("work")); Asked() }, said::add).run(stage) }

    @Test fun `how far each one goes`() {
        val done = listOf("g0111 1.0.10-beta5: done", "g0109 1.0.10-beta2: done")
        assertThat(run(Stage.TAKE).lines).isEqualTo(done)
        assertThat(calls).containsExactly("walk [g0111, g0109] images publish=false until=dry") // nothing goes out
        assertThat(run(Stage.RELEASE).done).isTrue()
        assertThat(calls).containsExactly("go g0111 c0", "go g0109 c0", "walk [g0111, g0109] images publish=true until=release").inOrder()
        assertThat(Files.isDirectory(dir.resolve("images"))).isTrue()
        run(Stage.OTA)
        assertThat(calls).containsExactly("walk [g0111, g0109] images publish=true until=clean")
        assertThat(Files.exists(dir.resolve("images"))).isFalse()
    }

    @Test fun `a signature that is missing is no fault, and everything else is one`() {
        stands = mapOf("g0111" to Queue.Stand(Step.DIGESTS, Unsigned("/srv/neutral/x", mapOf("digests-g0111-0" to "0"))))
        run(Stage.TAKE).let { report ->
            assertThat(report.lines).containsExactly("g0111 1.0.10-beta5: waits for the signature (digests)", "g0109 1.0.10-beta2: done").inOrder()
            assertThat(report.waits to report.done).isEqualTo(true to false)
            assertThat(report.questions).containsExactly("digests-g0111-0", "0")
        }
        assertThat(said.first()).contains("/srv/neutral/x") // in the log alone
        for (other in listOf(Refused("all is lost in /srv/neutral"), Waits("room on the disk"), java.io.IOException("x"))) {
            stands = stands + ("g0109" to Queue.Stand(Step.KIT, other))
            run(Stage.OTA).let { report ->
                assertThat(report.lines.last()).isEqualTo("g0109 1.0.10-beta2: stopped at kit, the reason is in the log")
                assertThat(report.waits || report.done).isFalse()
            }
        }
        assertThat(Files.isDirectory(dir.resolve("images"))).isTrue()
    }

    @Test fun `the work of an old release goes, and nothing else does`() {
        val now = java.time.Instant.parse("2026-12-26T12:00:00Z")
        val (old, young) = listOf("9001.${"a".repeat(40)}", "9002.${"b".repeat(40)}")
        for ((name, days) in listOf(old to 31L, young to 29L, "catalogue" to 99L)) dir.resolve(name).let { folder ->
            Files.createDirectories(folder.resolve("images/g0111"))
            Files.setLastModifiedTime(Files.writeString(folder.resolve("models.tsv"), "g0111\t1.0.10-beta5\n"), java.nio.file.attribute.FileTime.from(now.minusSeconds(days * 86_400)))
        }
        assertThat(Stages.tidy(dir, now)).containsExactly(old)
        assertThat(listOf(old, young, "catalogue").map { Files.exists(dir.resolve(it)) }).containsExactly(false, true, true).inOrder()
    }

    @Test fun `an image that the table does not give out`() {
        for ((text, reason) in listOf("g0111\t1.0.10-beta4\n" to "is 1.0.10-beta4, and tools/release/wave.tsv gives out 1.0.10-beta5", "g0100\t1.0.10-beta5\n" to "gives out nothing")) {
            models(text)
            assertThat(assertThrows<Refused> { run(Stage.RELEASE) }).hasMessageThat().contains(reason)
            assertThat(calls).isEmpty()
        }
    }
}
