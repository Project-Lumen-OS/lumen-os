// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.notes

import com.google.common.truth.Truth.assertThat
import java.time.Instant
import java.time.LocalDate
import org.junit.jupiter.api.Test
import org.lumen.release.Checkout
import org.lumen.release.Guides
import org.lumen.release.NextRelease
import org.lumen.release.ReleaseFacts
import org.lumen.release.Wave
import org.lumen.release.Way
import org.lumen.release.publicAddress
import org.lumen.release.refusal
import org.lumen.release.version

/** What people read on the page of a wave. */
class WavePageTest {
    private val page = WavePage(Checkout.models, Guides(setOf("mt9681-aidl", "hidl")))
    private val families = "[families]\nx50 = \"g0111 g0100\"\nrs20 = \"g0063\"\nz6x5 = \"g0113\"\ndangbei = \"g0153\"\n"
    private fun note(id: String, whom: String = "all", words: String = id, more: String = "") = "[[note]]\nid = \"$id\"\nday = \"2027-01-02\"\nfor = \"$whom\"\nen = \"English $words.\"\nru = \"Русский $words.\"\n$more\n"
    private fun row(model: String, last: String? = "2027-01-01", way: Way = Way.OTA) = NextRelease(model, last?.let { version("1.0.10-beta4") }, last?.let(LocalDate::parse), version(if (last == null) "1.0.10-beta1" else "1.0.10-beta5"), way, 1, null)
    /** The release of a [row] whose commit has the notes [source]. */
    private fun member(row: NextRelease, source: String, at: String = "2027-01-03T10:00:00Z"): Member {
        val tag = "${Checkout.models[row.model].slugs.first()}-${row.next}"
        return Member(tag, row, Notes.read(source, Checkout.models, Wave(listOf(row)), Guides(emptySet())).has(row), Instant.parse(at), publicAddress(tag, "system.img"), 627_294_208)
    }
    private fun halves(vararg members: Member): List<String> = page.text(members.toList()).split("\n\n---\n\n").also { assertThat(it).hasSize(2) }
    private fun titles(half: String) = half.lines().filter { it.startsWith("### ") }.map { it.removePrefix("### ") }
    /** What is new for a part of the projectors, as `whom: notes`. */
    private fun some(half: String) = half.substringAfter("### Новое для части проекторов\n\n", "").substringBefore("\n\n###").split("\n\n").filter { it.isNotEmpty() }.map { it.replace("\n* Русский", "") }

    @Test fun `first what all have, then what some have, the first betas, the versions and how to get them`() {
        val source = families + note("rs20", "rs20") + note("most", "all -g0153") + note("all") + note("x50", "x50")
        val (ru, en) = halves(member(row("g0111"), source), member(row("g0063"), source), member(row("g0153", way = Way.LIVE), source), member(row("g0100"), source), member(row("g0113", null, Way.LIVE), source))
        assertThat(titles(ru)).containsExactly("Что нового", "Новое для части проекторов", "Первая бета для Z6X 5th Gen Highlight. Что внутри", "Версии", "Как получить").inOrder()
        assertThat(titles(en)).containsExactly("What is new", "New for some projectors", "The first beta for Z6X 5th Gen Highlight. What is inside", "Versions", "How to get it").inOrder()
        assertThat(some(ru)).containsExactly("Новое для всех, кроме Dangbei S9 Ultra Max: most.", "Новое для X50 Ultra, X50 Ultra Max: x50.", "Новое для RS 20 Plus: rs20.").inOrder()
        assertThat(ru).startsWith("**Новые беты Lumen OS**\n\n### Что нового\n* Русский all.\n\n### Новое для части проекторов\n\nНовое для всех, кроме")
        assertThat(en).startsWith("**New betas of Lumen OS**\n\n### What is new\n* English all.\n\n### New for some projectors\n\nNew for all but Dangbei S9 Ultra Max:\n* English most.\n\nNew for X50")
        // By the name of the projector, so that everybody finds his own.
        assertThat(ru).contains("""
            ### Версии
            | Проектор | Версия | Образ для Lumen OS Live | Инструкция |
            | --- | --- | --- | --- |
            | Dangbei S9 Ultra Max (G0153) | [1.0.10-beta5](https://github.com/Project-Lumen-OS/lumen-os/releases/tag/dangbeis9ultramax-1.0.10-beta5), только Lumen OS Live | [598 МБ](https://github.com/Project-Lumen-OS/lumen-os/releases/download/dangbeis9ultramax-1.0.10-beta5/system.img) | [инструкция](https://github.com/Project-Lumen-OS/lumen-os/blob/main/docs/install/ru.md) |
            | XGIMI RS 20 Plus (G0063) | [1.0.10-beta5](""".trimIndent())
        // A model without a guide of its own has the overview, and so has each one of another maker, whatever system it has.
        assertThat(en).contains("[598 MB](https://github.com/Project-Lumen-OS/lumen-os/releases/download/z6x5highlight-1.0.10-beta1/system.img) | [guide](https://github.com/Project-Lumen-OS/lumen-os/blob/main/docs/install/en.md) |")
        assertThat(en).contains("/x50-1.0.10-beta5/system.img) | [guide](https://github.com/Project-Lumen-OS/lumen-os/blob/main/docs/install/mt9681-aidl/en.md) |")
        assertThat(en).endsWith("\n\n<!-- wave: dangbeis9ultramax-1.0.10-beta5 rs20plus-1.0.10-beta5 x50-1.0.10-beta5 x50max-1.0.10-beta5 z6x5highlight-1.0.10-beta1 -->\n")
        for (half in listOf(ru, en)) for (sign in listOf("\u2014", "\u2013", "{", "null")) assertThat(half).doesNotContain(sign)
    }

    @Test fun `a note of two commits stands there once, with its newest words`() {
        val (old, new) = listOf("old", "new").map { families + note("same", words = it) }
        val late = member(row("g0063"), new, "2027-01-04T10:00:00Z")
        for (members in listOf(arrayOf(member(row("g0111"), old), late), arrayOf(late, member(row("g0111"), old)))) halves(*members).let { (ru, en) ->
            assertThat(ru).contains("### Что нового\n* Русский new.\n\n### Версии")
            assertThat(en).doesNotContain("English old.")
        }
    }

    /** A stable, or a beta whose news are all for other models: it has its version in the table, and the page promises it nothing. */
    @Test fun `a model that has nothing new is not among those who have all`() {
        val (ru, _) = halves(member(row("g0111"), families + note("x50", "x50") + note("a")), member(row("g0100"), families + note("a")), member(row("g0063", "2027-01-02"), families + note("a")))
        assertThat(some(ru)).containsExactly("Новое для всех, кроме RS 20 Plus: a.", "Новое для X50 Ultra: x50.").inOrder()
        assertThat(ru).contains("| XGIMI RS 20 Plus (G0063) |")
        val (alone, _) = halves(member(row("g0063", "2027-01-02"), families))
        assertThat(titles(alone)).containsExactly("Версии", "Как получить").inOrder()
    }

    /** The others had it with the beta before, so nobody may read that they lack it. */
    @Test fun `a model that is late is told more than the others`() {
        val source = families + note("old").replace("2027-01-02", "2026-12-30") + note("all")
        val (ru, en) = halves(member(row("g0111"), source), member(row("g0100"), source), member(row("g0063", "2026-12-28"), source))
        assertThat(ru).contains("### Что нового\n* Русский all.\n\n")
        assertThat(some(ru)).containsExactly("Новое для RS 20 Plus: old.")
        assertThat(en).contains("\n\nNew for RS 20 Plus:\n* English old.\n\n")
    }

    @Test fun `a first beta with a note of its own, alone and with others`() {
        val source = families + note("own", "z6x5") + note("all") + note("ota", more = "way = \"ota\"")
        val first = member(row("g0113", null, Way.LIVE), source)
        assertThat(titles(halves(first)[0])).containsExactly("Что нового", "Первая бета для Z6X 5th Gen Highlight. Что внутри", "Версии", "Как получить").inOrder()
        assertThat(halves(first)[0]).doesNotContain("Русский all") // new for nobody here
        // What is told about every model is in its first beta too, and what came with the updates is not.
        halves(first, member(row("g0111"), source))[0].let { ru ->
            assertThat(ru).contains("### Что нового\n* Русский all.\n\n")
            assertThat(some(ru)).containsExactly("Новое для X50 Ultra: ota.", "Новое для Z6X 5th Gen Highlight: own.")
        }
    }

    @Test fun `a line for several makers names all of them`() {
        val source = families + note("maker", words = "of {maker}")
        assertThat(halves(member(row("g0111"), source), member(row("g0153"), source))[1]).contains("* English of Dangbei or XGIMI.")
        assertThat(halves(member(row("g0153"), source))[1]).contains("* English of Dangbei.")
    }

    @Test fun `a stable is no beta`() {
        val stable = NextRelease("g0111", version("1.0.10-beta4"), LocalDate.parse("2027-01-01"), version("1.0.10"), Way.OTA, 1, null)
        assertThat(halves(member(stable, families))[0]).startsWith("**Новая версия Lumen OS**")
    }

    @Test fun `a page that GitHub would not take is refused`() {
        val source = families + note("long", words = "x".repeat(60_000))
        assertThat(refusal { page.text(listOf(member(row("g0111"), source))) }).contains("make the notes of 1 releases shorter")
    }

    @Test fun `the last line names the releases`() {
        val text = page.text(listOf(member(row("g0111"), families), member(row("g0063"), families)))
        val tags = listOf("rs20plus-1.0.10-beta5", "x50-1.0.10-beta5")
        // Whoever edits the page in a browser changes the ends of its lines.
        for (same in listOf(text, text.trim(), text.replace("\n", "\r\n"))) assertThat(WavePage.tags(same)).isEqualTo(tags)
        for (lost in listOf("", "words", text.substringBefore("<!--"), "$text\nmore")) assertThat(WavePage.tags(lost)).isEmpty()
    }

    /** What is in the tree today, as the page of one press for all models. */
    @Test fun `the next releases of all models fit on one page`() {
        val notes = Notes.of(Checkout.root)
        val text = page.text(Checkout.wave.rows.map { row -> "${Checkout.models[row.model].slugs.first()}-${row.next}".let { Member(it, row, notes.has(row), Instant.EPOCH, publicAddress(it, ReleaseFacts.of(Checkout.models[row.model], row.next, Checkout.wave).image), 1_000_000_000) } })
        assertThat(text.lines().count { it.startsWith("| ") }).isEqualTo(2 * (Checkout.wave.rows.size + 2))
        assertThat(text).doesNotContainMatch("[\u2013\u2014{}]|null")
    }
}
