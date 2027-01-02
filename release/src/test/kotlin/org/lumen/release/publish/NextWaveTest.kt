// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import java.time.Instant
import org.junit.jupiter.api.Test
import org.lumen.imageplan.Registry
import org.lumen.release.Checkout
import org.lumen.release.Wave
import org.lumen.release.refusal

/** The table of the next releases, made of what is out. Nobody types it. */
class NextWaveTest {
    private val registry by lazy { Registry.load(Checkout.root.resolve("image-plan")) }
    private fun release(tag: String, day: String = "2026-12-25", draft: Boolean = false) = HubRelease(1, tag, draft, true, emptyList(), Instant.parse("${day}T03:44:00Z"))
    private fun wave(vararg rows: String) = Wave.read(rows.joinToString("\n") { it.replace(' ', '\t') })
    private fun next(wave: Wave, releases: List<HubRelease>, tags: List<String> = releases.map { it.tag }) = NextWave(wave, Checkout.models, registry, releases, tags)
    private fun moved(row: String, vararg releases: HubRelease, tags: List<String> = releases.map { it.tag }): String = NextWave.text("", next(wave(row), releases.toList(), tags).rows()).trim().replace('\t', ' ')

    @Test fun `what is out moves on, and what is not stays`() {
        val row = "g0111 1.0.10-beta35 2026-12-19 1.0.10-beta36 ota 1 yes"
        assertThat(moved(row, release("x50-1.0.10-beta35", "2026-12-19"), release("x50-1.0.10-beta36"))).isEqualTo("g0111 1.0.10-beta36 2026-12-25 1.0.10-beta37 ota 1 press")
        assertThat(moved(row, release("x50-1.0.10-beta35", "2026-12-19"))).isEqualTo(row)
        assertThat(moved(row)).isEqualTo(row)
        assertThat(moved(row, release("wave-36"), tags = listOf("wave-36", "wave-37"))).isEqualTo(row)
        // Whoever holds a model back does not lose his word when its version has gone out in another way.
        assertThat(moved(row.replace(" yes", " open"), release("x50-1.0.10-beta36"))).isEqualTo("g0111 1.0.10-beta36 2026-12-25 1.0.10-beta37 ota 1 open")
        // The first beta of a model, the last one that a version has room for, and a stable.
        assertThat(moved("g0168 - - 1.0.10-beta1 ota 5 yes", release(tag("g0168", "1.0.10-beta1")))).isEqualTo("g0168 1.0.10-beta1 2026-12-25 1.0.10-beta2 ota 5 press")
        assertThat(moved("g0111 1.0.10-beta48 2026-12-19 1.0.10-beta49 ota 1 yes", release("x50-1.0.10-beta49"))).isEqualTo("g0111 1.0.10-beta49 2026-12-25 1.0.11-beta1 ota 1 press")
        assertThat(moved("g0111 1.0.10-beta36 2026-12-19 1.0.10 ota 1 yes", release("x50-1.0.10"))).isEqualTo("g0111 1.0.10 2026-12-25 1.0.11-beta1 ota 1 press")
    }
    private fun tag(model: String, version: String) = "${Checkout.models[model].slugs.first()}-$version"

    /** Its number is used up, and whoever has the beta before it is told everything since the day of that one. */
    @Test fun `a beta that was taken back is not made again`() {
        assertThat(moved("g0111 1.0.10-beta35 2026-12-19 1.0.10-beta36 ota 1 yes", release("x50-1.0.10-beta35", "2026-12-19"), tags = listOf("x50-1.0.10-beta35", "x50-1.0.10-beta36")))
            .isEqualTo("g0111 1.0.10-beta36 2026-12-19 1.0.10-beta37 ota 1 press")
    }

    @Test fun `the real table follows its own rules after it has moved`() {
        val real = Checkout.wave
        val out = real.rows.map { release(tag(it.model, "${it.next}")) }
        val rows = next(real, out).rows()
        assertThat(rows.map { it.model }).isEqualTo(real.rows.map { it.model })
        // The next press may take each of them, but for those that a person holds back. Nobody has to write anything before it.
        assertThat(rows.map { it.decision }).isEqualTo(real.rows.map { row -> row.decision?.let { NextWave.PRESS } })
        val text = NextWave.text(Checkout.text(Wave.FILE), rows)
        assertThat(WaveCheck(Wave.read(text), Checkout.models.all).problems(out.map { it.tag })).isEmpty()
        assertThat(text.lines().filter { it.startsWith("#") }).isEqualTo(Checkout.text(Wave.FILE).lines().filter { it.startsWith("#") })
        // The file of each model that moves on allows the same version by the same word, so that the plan of the button builds it.
        val row = next(wave("g0111 1.0.10-beta35 2026-12-19 1.0.10-beta36 ota 1 yes"), listOf(release("x50-1.0.10-beta36"))).rows().single()
        val file = NextWave.allowed(Checkout.text("devices/${row.model}/model.toml"), row)
        assertThat(Checkout.with("devices/${row.model}/model.toml") { file }[row.model].release.candidates).containsExactly("${row.next} press")
    }

    @Test fun `a decision opens the version in the file of the model`() {
        val table = next(wave("g0111 1.0.10-beta35 2026-12-19 1.0.10-beta36 ota 1 open", "g0100 1.0.10-beta35 2026-12-19 1.0.10-beta36 ota 2 open"), emptyList())
        val rows = table.decided(table.rows(), "owner-20270102", listOf("g0111"))
        assertThat(rows.map { it.decision }).containsExactly("owner-20270102", null).inOrder()
        val file = NextWave.allowed(Checkout.text("devices/g0111/model.toml"), rows[0])
        assertThat(Checkout.with("devices/g0111/model.toml") { file }["g0111"].release.candidates).containsExactly("1.0.10-beta36 owner-20270102")
        assertThat(refusal { table.decided(rows, "owner-20270102", listOf("g9999")) }).contains("no row in")
        for (word in listOf("open", "Two words", "")) assertThat(refusal { table.decided(rows, word, emptyList()) }).contains("the word of a decision")
        assertThat(refusal { NextWave.allowed("[release]\n", rows[0]) }).contains("has not the one line candidates")
    }
}
