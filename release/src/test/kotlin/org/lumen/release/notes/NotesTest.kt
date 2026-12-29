// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.notes

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.time.LocalDate
import org.junit.jupiter.api.Test
import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.text
import org.lumen.release.Checkout
import org.lumen.release.Guides
import org.lumen.release.NextRelease
import org.lumen.release.Wave
import org.lumen.release.Way
import org.lumen.release.refusal
import org.lumen.release.version

class NotesTest {
    private fun row(model: String, day: String? = "2026-12-19", way: Way = Way.OTA) = NextRelease(model, day?.let { version("1.0.10-beta4") }, day?.let(LocalDate::parse), version("1.0.10-beta5"), way, 1, null)
    private fun note(id: String, day: String = "2026-12-24", whom: String = "all", more: String = "") = "[[note]]\nid = \"$id\"\nday = \"$day\"\nfor = \"$whom\"\nen = \"English $id.\"\nru = \"Русский $id.\"\n$more\n"
    private val families = "[families]\nx50 = \"g0111 g0100\"\nrs30 = \"g0114 g0155\"\nhb = \"g0130\"\n"
    private fun notes(source: String, vararg rows: NextRelease) = Notes.read(source, Checkout.models, Wave(rows.toList()), Guides(setOf("mt9681-aidl")))
    private fun told(source: String, row: NextRelease) = notes(source, row).of(row).map { it.id }

    @Test fun `a model is told what is younger than its last beta and about itself`() {
        val source = families + note("all") + note("older", "2026-12-18") + note("same", "2026-12-19") + note("x50", whom = "x50") + note("one", whom = "rs30 -g0155") +
            note("ota", more = "way = \"ota\"") + note("live", more = "way = \"live\"") + note("moved", more = "had = \"2026-12-18\"")
        assertThat(told(source, row("g0111"))).containsExactly("all", "x50", "ota", "moved").inOrder()
        assertThat(told(source, row("g0114", way = Way.LIVE))).containsExactly("all", "one", "live", "moved").inOrder()
        assertThat(told(source, row("g0155", "2026-12-13", Way.LIVE))).containsExactly("all", "older", "same", "live").inOrder()
        assertThat(told(source, row("g0130", null))).isEmpty()
        assertThat(told(source + note("hb", "2026-01-01", "hb"), row("g0130", null))).containsExactly("hb")
    }

    @Test fun `the page has both languages, and the updater one line in each`() {
        val row = row("g0111")
        val notes = notes(families + note("a", more = "short = [\"Short a.\", \"Коротко а.\"]") + note("b"), row)
        val (ru, en) = notes.page(row).split("\n\n---\n\n")
        assertThat(ru).startsWith("**Бета 5 для XGIMI X50 Ultra (G0111).**\n\nНа установленной Lumen OS бета приходит через интернет")
        assertThat(en).startsWith("**Beta 5 for XGIMI X50 Ultra (G0111).**\n\nAn installed Lumen OS gets this beta over the internet")
        assertThat(ru).contains("Что нового с беты 4\n* Русский a.\n* Русский b.\n\n")
        assertThat(en).contains("What is new since beta 4\n* English a.\n* English b.\n\n")
        assertThat(ru).contains("с прошивкой XGIMI V1.2.54, V1.2.64, V1.2.66 или V1.3.38. Насовсем ставится на прошивку XGIMI V1.2.66 или V1.3.38. Установка стирает")
        val stable = NextRelease("g0111", version("1.0.10"), LocalDate.parse("2026-12-19"), version("1.0.11-beta1"), Way.OTA, 1, null)
        assertThat(notes.page(stable)).contains("Что нового с 1.0.10\n* Русский a.")
        assertThat(notes.page(stable)).contains("What is new since 1.0.10\n* English a.")
        assertThat(en).endsWith("How to install, update and go back to the system of XGIMI: https://github.com/Project-Lumen-OS/lumen-os/blob/main/docs/install/mt9681-aidl/en.md\n")
        assertThat(notes.updater(row)).containsExactly(Language.EN, "Lumen OS 1.0.10 beta 5. Short a. The full update is downloaded, your data stays.",
            Language.RU, "Lumen OS 1.0.10 бета 5. Коротко а. Обновление скачивается целиком, ваши данные сохраняются.")
        assertThat(readJsonObject(notes.changelog(row).encodeToByteArray()).text("en")).isEqualTo(notes.updater(row)[Language.EN])
    }

    @Test fun `a release of Lumen OS Live alone promises no installation, and a first beta nothing new`() {
        val live = row("g0114", way = Way.LIVE)
        notes(families + note("a"), live).page(live).let { page ->
            assertThat(page).contains("Только Lumen OS Live.")
            assertThat(page).contains("This beta cannot be installed for good.")
            for (word in listOf("Насовсем ставится", "It can be installed", "Lumen OS update in the settings")) assertThat(page).doesNotContain(word)
        }
        val first = row("g0111", null)
        notes(families + note("a"), first).page(first).let { page ->
            assertThat(page).contains("Первая бета для этого проектора. Что внутри\n* ")
            for (word in listOf("English a", "Что нового", "What is new since")) assertThat(page).doesNotContain(word)
        }
    }

    @Test fun `a file of changes that nobody has thought of is found, and a release without news`() {
        val good = "[families]\nx50 = \"g0111\"\nrs30 = \"g0114\"\n[left_out]\n\"b.md\" = \"for developers\"\n" + note("a", more = "from = \"a.md\"")
        val rows = arrayOf(row("g0111"), row("g0114", way = Way.LIVE))
        val changed = setOf("a.md", "b.md")
        assertThat(notes(good, *rows).problems(changed)).isEmpty()
        assertThat(notes(good, *rows).problems(changed + "c.md")).containsExactly("changes/c.md is in no note and not in [left_out]")
        assertThat(notes(good, *rows).problems(setOf("a.md"))).containsExactly("there is no changes/b.md")
        assertThat(notes(good.replace("b.md", "a.md"), *rows).problems(setOf("a.md"))).containsExactly("changes/a.md is told and left out")
        assertThat(notes(good.replace("g0114", "g0155"), *rows).problems(changed)).containsExactly("[families]: g0114 is there 0 times", "g0114: nothing is new since 1.0.10-beta4")
        assertThat(notes(good.replace("2026-12-24", "2026-12-01"), *rows).problems(changed)).containsExactly("g0111: nothing is new since 1.0.10-beta4", "g0114: nothing is new since 1.0.10-beta4")
        assertThat(notes(good + "short = [\"${"x".repeat(1400)}.\", \"ы.\"]\n", *rows).problems(changed).single()).contains("there is room for 1400")
        val stable = NextRelease("g0111", version("1.0.10-beta4"), LocalDate.of(2026, 12, 19), version("1.0.10"), Way.OTA, 1, null)
        assertThat(notes(good.replace("rs30 = \"g0114\"\n", ""), stable).problems(changed).single()).contains("1.0.10 is no beta")
    }

    @Test fun `a note that a reader would stumble over is refused`() {
        for ((source, why) in listOf(note("a", whom = "x51") to "x51 is no family and no model", note("a") + note("a") to "there are two of it", note("a", more = "who = \"x\"") to "no other key than", note("a", "2026-12-32") to "day is no day",
            note("a", more = "had = \"soon\"") to "had is no day", note("a", more = "way = \"usb\"") to "way is ota or live", note("a", more = "short = [\"One.\"]") to "short has the English words and the Russian ones",
            note("a").replace("English a.", "One \u2014 two.") to "without a dash", note("a").replace("Русский a.", "Русский") to "ends with a full stop", note("a").replace("Русский a.", "English.") to "ru is Russian",
            note("a").replace("English a.", "Русский.") to "en is English", note("a").replace("ru = ", "from = ") to "has no ru", "[[note]]\nday = \"2026-12-24\"\n" to "a note without an id"))
            assertThat(refusal { notes(families + source, row("g0111")) }).contains(why)
    }

    @Test fun `the words of the next releases are complete, for every model`() {
        val notes = Notes.of(Checkout.root)
        assertThat(notes.problems(Changes(Checkout.root).names.toSet())).isEmpty()
        for (release in Checkout.wave.rows) {
            val page = notes.page(release)
            assertWithMessage(release.model).that(page.split("\n\n---\n\n")).hasSize(2)
            assertWithMessage(release.model).that(page).doesNotContainMatch("[\u2013\u2014{}]|null")
            assertWithMessage(release.model).that(page).containsMatch("^\\*\\*Бета \\d+ для [A-Z][A-Za-z]+ ")
        }
    }

    @Test fun `behind a wave goes what is new for nobody any more, and nothing else`() {
        val source = families + "\n[left_out]\n\"untold.md\" = \"a reason\"\n\"later.md\" = \"another\"\n\n" + note("old", more = "from = \"old.md both.md\"") + "\n# a remark\n" + note("young", "2026-12-28", more = "from = \"young.md both.md\"") + note("hb", "2026-12-24", "hb", "from = \"hb.md\"")
        val before = arrayOf(row("g0111"), row("g0130"))
        val changed = setOf("old.md", "both.md", "young.md", "hb.md", "untold.md")
        val (x50, hb) = row("g0111", "2026-12-26") to row("g0130", "2026-12-26")
        // Only the X50 is out: the HB still waits for its news.
        val half = notes(source, *before).told(source, changed, listOf(x50, row("g0130")), mapOf("g0111" to setOf("old", "hb")))
        assertThat(half.files).containsExactly("untold.md")
        assertThat(half.source).isEqualTo(source.replace("\"untold.md\" = \"a reason\"\n", ""))
        val all = notes(source, *before).told(source, changed, listOf(x50, hb), mapOf("g0111" to setOf("old", "hb"), "g0130" to setOf("old", "hb")))
        assertThat(all.files).containsExactly("untold.md", "old.md", "hb.md")
        assertThat(all.source).contains("# a remark\n[[note]]\nid = \"young\"")
        for (gone in listOf("id = \"old\"", "id = \"hb\"", "untold.md")) assertThat(all.source).doesNotContain(gone)
        // The note of the HB came on the day of its release and after its commit. Nobody has read it, so it is for the next one.
        val late = notes(source, *before).told(source, changed, listOf(x50, hb), mapOf("g0111" to setOf("old"), "g0130" to setOf("old")))
        assertThat(late.files).containsExactly("untold.md", "old.md")
        assertThat(late.source).contains("id = \"hb\"\nday = \"2026-12-27\"\n")
        assertThat(Notes.ids(source)).containsExactly("old", "young", "hb")
        val left = all.source
        assertThat(notes(left, *before).problems(changed - all.files).filter { "changes/" in it && "later.md" !in it }).isEmpty()
    }
}
