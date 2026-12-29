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
    /** What becomes of a model behind its dry run. */
    private var later = mapOf<String, Queue.Stand>()

    /** A queue that says what it was asked. */
    private inner class Asked : Line {
        override fun walk(models: List<String>, order: Queue.Order): Map<String, Queue.Stand> {
            calls += "walk $models ${dir.relativize(order.images!!)} publish=${order.publish} until=${order.until.word}"
            return models.associateWith { stands[it] ?: later[it]?.takeIf { order.until > Step.DRY } ?: Queue.Stand(null, null) }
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
        assertThat(calls).containsExactly("walk [g0111, g0109] images publish=true until=dry", "go g0111 c0", "go g0109 c0", "walk [g0111, g0109] images publish=true until=release").inOrder()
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

    /** A family was pressed, and one model of it alone as well. Whichever of them comes second goes on with the models that are left, through all of its stages. */
    @Test fun `a version that another press has published drops out alone`() {
        val out = "g0111 1.0.10-beta5: another press has published this version first, and it stays as it is"
        fun gone(step: Step) = mapOf("g0111" to Queue.Stand(step, Overtaken("x50-1.0.10-beta5/a is out with other bytes")))
        // Between the dry run and the publication, or before both.
        for (begin in listOf<() -> Unit>({ later = gone(Step.RELEASE); stands = emptyMap() }, { stands = gone(Step.DRY); later = emptyMap() })) {
            Files.createDirectories(dir.resolve("images"))
            begin()
            for (stage in listOf(Stage.RELEASE, Stage.OTA)) run(stage).let { report ->
                assertThat(report.lines).containsExactly(out, "g0109 1.0.10-beta2: done").inOrder()
                assertThat(report.done to report.waits).isEqualTo(true to false)
            }
            assertThat(Files.exists(dir.resolve("images"))).isFalse()
        }
        assertThat(run(Stage.TAKE).lines).containsExactly(out, "g0109 1.0.10-beta2: done").inOrder()
        run(Stage.RELEASE)
        assertThat(calls).doesNotContain("go g0111 c0") // it has had no dry run
        // If nothing is left the press ends red.
        stands = stands + ("g0109" to Queue.Stand(Step.DRY, Overtaken("out")))
        for (stage in listOf(Stage.TAKE, Stage.RELEASE, Stage.OTA)) run(stage).let { assertThat(it.done || it.waits).isFalse() }
    }

    @Test fun `whatever else is wrong is heard before the first change`() {
        stands = mapOf("g0109" to Queue.Stand(Step.DRY, Refused("all is lost")))
        val report = run(Stage.RELEASE)
        assertThat(report.done).isFalse()
        assertThat(report.lines.last()).isEqualTo("g0109 1.0.10-beta2: stopped at dry, the reason is in the log")
        assertThat(calls).containsExactly("walk [g0111, g0109] images publish=true until=dry")
    }

    @Test fun `an image that the table does not give out`() {
        for ((text, reason) in listOf("g0111\t1.0.10-beta4\n" to "is 1.0.10-beta4, and tools/release/wave.tsv gives out 1.0.10-beta5", "g0100\t1.0.10-beta5\n" to "gives out nothing")) {
            models(text)
            assertThat(assertThrows<Refused> { run(Stage.RELEASE) }).hasMessageThat().contains(reason)
            assertThat(calls).isEmpty()
        }
    }
}
