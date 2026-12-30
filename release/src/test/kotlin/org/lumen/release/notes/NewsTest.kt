// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.notes

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.lumen.imageplan.Registry
import org.lumen.release.Checkout
import org.lumen.release.Guides
import org.lumen.release.Refused
import org.lumen.release.Wave

/** The button makes no beta that has nothing to say. */
class NewsTest {
    private val registry = Registry.load(Checkout.root.resolve("image-plan"))
    private fun row(model: String, day: String, word: String = "press") = "$model\t${if (day == "-") "-" else "1.0.10-beta4"}\t$day\t1.0.10-beta5\tota\t1\t$word"
    // The note is of the 24th: the X50 has had its last beta before, the others behind it.
    private val files = mapOf(
        Wave.FILE to listOf(row("g0111", "2026-12-19"), row("g0063", "2026-12-24"), row("g0087", "2026-12-30"), row("g0070", "2026-12-30", "open"), row("g0147", "-")).joinToString("\n"),
        Notes.FILE to "[families]\nall_of_them = \"g0111 g0063 g0087 g0070 g0147\"\n[[note]]\nid = \"a\"\nday = \"2026-12-24\"\nfor = \"all\"\nen = \"English a.\"\nru = \"Русский a.\"\n")

    private fun ask(models: String, kind: String = "beta", more: String = "", files: Map<String, String> = this.files) =
        News(registry, Checkout.models, Guides.of(Checkout.root)) { commit, name -> files[name].takeIf { commit == COMMIT } }.check("""{"models":"$models","kind":"$kind"$more}""", COMMIT)

    @Test fun `a beta without news is refused, and the others are named`() {
        assertThat(assertThrows<Refused> { ask("g0111 g0063 g0087") }).hasMessageThat()
            .isEqualTo("Nothing is new for g0063 since 1.0.10-beta4, g0087 since 1.0.10-beta4. Press again with the models g0111, or write into changes/notes.toml what is new for the others")
        assertThat(assertThrows<Refused> { ask("g0063") }).hasMessageThat().isEqualTo("Nothing is new for g0063 since 1.0.10-beta4. What such a beta brings has to stand in changes/notes.toml first")
    }

    @Test fun `news, a first beta and a model that is held back anyway go through`() {
        for (models in listOf("g0111", "g0111 g0147", "g0070 g0111", "g0070")) ask(models)
    }

    @Test fun `nothing else is asked`() {
        for (kind in listOf("trial", "check", "stable")) ask("g0063", kind)
        ask("", more = ""","repeat":"9001"""")
        ask("g0063", more = ""","images":"9001.${"a".repeat(40)}"""")
        // The step behind it says what is wrong with a form.
        ask("g9999"); ask("g0063", "store")
        // A commit from before there were such files.
        for (name in files.keys) ask("g0063", files = files - name)
    }

    private companion object { val COMMIT = "c".repeat(40) }
}
