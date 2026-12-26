// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.offers

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.lumen.models.Model
import org.lumen.release.Checkout
import org.lumen.release.SUMS
import org.lumen.release.publish.HubFile
import org.lumen.release.publish.HubRelease
import org.lumen.release.refusal
import org.lumen.release.version

/** An RS30 Pro, which had releases of Lumen OS Live alone before it got updates, and a MIRA 4K, which never gets any. */
class ReleasedTest {
    private val updates = Checkout.models["g0125"]
    private val live = Checkout.models["g0109"]

    private fun out(model: Model, version: String, alone: Boolean = false, beta: Boolean = true, image: Boolean = true): HubRelease {
        val name = if (alone) "system_dsu.img" else model.need(Model.CATALOG, "image").replace("{version}", version)
        return HubRelease(0, "${model.slugs.first()}-$version", false, beta, (listOf(SUMS, "$SUMS.sig") + if (image) listOf(name) else emptyList()).map { HubFile(0, it, 4096, true, null, "") })
    }

    private fun released(model: Model, vararg releases: HubRelease, tags: List<String> = emptyList()) = Released.of(Checkout.models, releases.toList(), releases.map { it.tag } + tags).getValue(model.id)

    /** What the channels of [stable] and [beta] make of it. */
    private fun Released.asked(stable: String?, beta: String?): String = offered { address -> (if (address == model[Model.CATALOG, Released.STABLE]) stable else beta)?.let(::version) }
        .let { said -> "${said.stable?.version} ${said.beta?.version}${said.halfway.joinToString("") { " | $it" }}" }

    @Test fun `people are offered what the channels name, and a beta only while it is newer than the stable`() {
        val all = released(updates, out(updates, "1.0.10-beta10"), out(updates, "1.0.10-beta9", alone = true), out(updates, "1.0.9", beta = false))
        assertThat(all.asked("1.0.9", "1.0.10-beta10")).isEqualTo("1.0.9 1.0.10-beta10")
        assertThat(released(updates, out(updates, "1.0.10", beta = false), out(updates, "1.0.10-beta10")).asked("1.0.10", "1.0.10")).isEqualTo("1.0.10 null")
    }

    @Test fun `a beta that becomes the stable is the beta until the stable channel names it`() {
        val all = released(updates, out(updates, "1.0.10-beta10", beta = false), out(updates, "1.0.10-beta9"), out(updates, "1.0.9", beta = false))
        assertThat(all.asked("1.0.9", "1.0.10-beta10")).isEqualTo("1.0.9 1.0.10-beta10 | rs30pro-1.0.10-beta10 is out, and update-g0125-nogms.json still offers 1.0.9")
        assertThat(all.asked("1.0.10-beta10", "1.0.10-beta10")).isEqualTo("1.0.10-beta10 null")
        // The first stable of a model has no channel yet.
        assertThat(released(updates, out(updates, "1.0.10-beta10", beta = false), out(updates, "1.0.10-beta9")).asked(null, "1.0.10-beta10")).startsWith("null 1.0.10-beta10 | ")
    }

    @Test fun `a publication that broke off before its channel leaves everybody where he was`() {
        val two = arrayOf(out(updates, "1.0.10-beta11"), out(updates, "1.0.10-beta10"))
        assertThat(released(updates, *two).asked(null, "1.0.10-beta10")).isEqualTo("null 1.0.10-beta10 | rs30pro-1.0.10-beta11 is out, and update-g0125-beta.json still offers 1.0.10-beta10")
        // The first release with updates: Lumen OS Live stays at the one before it.
        assertThat(released(updates, two[1], out(updates, "1.0.10-beta9", alone = true)).asked(null, null)).isEqualTo("null 1.0.10-beta9 | rs30pro-1.0.10-beta10 is out, and update-g0125-beta.json is not there yet")
        // The first release of all: nothing is offered yet, and no other model has to wait for it.
        assertThat(released(updates, two[1]).asked(null, null)).startsWith("null null | rs30pro-1.0.10-beta10 is out, and ")
        // A channel that was there before and is not for a moment says nothing.
        assertThat(refusal { released(updates, *two).asked(null, null) }).isEqualTo("g0125: update-g0125-beta.json is not there, and rs30pro-1.0.10-beta11 is not the first release with updates")
        assertThat(released(updates, out(updates, "1.0.10-beta11", image = false), two[1]).asked(null, "1.0.10-beta10")).isEqualTo("null 1.0.10-beta10 | rs30pro-1.0.10-beta11 has no lumen-os-rs30pro-1.0.10-beta11-nogms-system.img with its signed sums, so it is no build")
    }

    @Test fun `nobody is offered a version that was taken back`() {
        val left = released(updates, out(updates, "1.0.10-beta10"), tags = listOf("rs30pro-1.0.10-beta11", "g0125-1.0.10-beta2", "x50-1.0.10-beta3", "x50"))
        assertThat(left.gone.map { "$it" }).containsExactly("1.0.10-beta11", "1.0.10-beta2")
        assertThat(left.asked(null, "1.0.10-beta10")).isEqualTo("null 1.0.10-beta10")
        assertThat(refusal { left.asked(null, "1.0.10-beta11") }).isEqualTo("g0125: update-g0125-beta.json offers 1.0.10-beta11, and there is no such release that people can take. It was taken back, and its channel was not")
        assertThat(released(live, out(live, "1.0.10-beta2"), tags = listOf("mira4k-1.0.10-beta3")).asked(null, null)).isEqualTo("null 1.0.10-beta2")
    }

    @Test fun `a release without a channel is offered by itself`() {
        assertThat(released(live, out(live, "1.0.10-beta3"), out(live, "1.0.10-beta2"), out(live, "1.0.9", beta = false)).asked("1.0.1", "1.0.1")).isEqualTo("1.0.9 1.0.10-beta3")
        // One of Lumen OS Live alone after a release with updates.
        assertThat(released(updates, out(updates, "1.0.10-beta11", alone = true), out(updates, "1.0.10-beta10")).asked(null, "1.0.10-beta10")).isEqualTo("null 1.0.10-beta11")
    }
}
