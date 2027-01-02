// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.release.Checkout
import org.lumen.release.Guides
import org.lumen.release.notes.Notes
import org.lumen.release.refusal

/** What stands at the end of a run of the button, and the drafts of the announcement. */
class RunReportTest {
    @TempDir lateinit var dir: Path
    private fun note(id: String, whom: String) = "[[note]]\nid = \"$id\"\nday = \"2026-12-24\"\nfor = \"$whom\"\nen = \"English $id of {maker}.\"\nru = \"Русский $id.\"\n"
    private val notes = Notes.read("[families]\nx50 = \"g0111\"\nrs30 = \"g0114\"\nmira = \"g0109\"\n" + note("one", "x50") + note("all", "all"), Checkout.models, Neutral.wave, Guides(emptySet()))
    private fun report(ends: String, kind: String = "beta", models: List<String> = listOf("g0111", "g0109"), word: String? = "9001.abc", page: String? = "https://github.com/a/b/releases/tag/wave-3"): String { asked = null; RunReport(Checkout.models, Neutral.wave, notes) { asked = it; page }.write(kind, word, models, ends, dir); return Files.readString(dir.resolve("summary.md")) }
    /** The releases whose page somebody wanted. */
    private var asked: List<String>? = null
    private fun files() = Files.list(dir).use { all -> all.map { "${it.fileName}" }.sorted().toList() }

    @Test fun `everything is out`() {
        val said = report("ask=success,build=success,publish=success,offers=success")
        assertThat(said).startsWith("## Released\n")
        assertThat(said).contains("| XGIMI X50 Ultra (G0111) | 1.0.10-beta5 | [x50-1.0.10-beta5](https://github.com/Project-Lumen-OS/lumen-os/releases/tag/x50-1.0.10-beta5) |")
        assertThat(said).contains("by the link of the job `next`")
        assertThat(asked).containsExactly("x50-1.0.10-beta5", "mira4k-1.0.10-beta2").inOrder()
        assertThat(said).contains("All of them on one page, for everybody: https://github.com/a/b/releases/tag/wave-3\n")
        assertThat(said).doesNotContain("wavePage")
        assertThat(files()).containsExactly("announcement.en.md", "announcement.ru.md", "summary.md")
        val (en, ru) = listOf("en", "ru").map { Files.readString(dir.resolve("announcement.$it.md")) }
        assertThat(ru).startsWith("**Новые беты Lumen OS**\n\n* XGIMI X50 Ultra: бета 5\n* XGIMI MIRA 4K: бета 2, только Lumen OS Live\n\nЧто нового\n* Русский all.\n\nТолько для XGIMI X50 Ultra\n* Русский one.\n\n")
        assertThat(en).contains("What is new\n* English all of XGIMI.\n\nOnly for XGIMI X50 Ultra\n* English one of XGIMI.\n\nAll versions with their files and guides: https://github.com/a/b/releases/tag/wave-3\n\nLumen OS is installed")
        assertThat(ru).contains("\n\nВсе версии с файлами и инструкциями: https://github.com/a/b/releases/tag/wave-3\n\n")
        for (text in listOf(en, ru)) for (sign in listOf("\u2014", "\u2013", "{maker}", "G0111")) assertThat(text).doesNotContain(sign)
    }

    @Test fun `releases without a page of their wave are released all the same`() {
        val said = report("ask=success,build=success,publish=success,offers=success", page = null)
        assertThat(said).startsWith("## Released\n")
        assertThat(said).contains("`./gradlew wavePage -Pmodels=g0111,g0109` shows the page")
        assertThat(Files.readString(dir.resolve("announcement.en.md"))).doesNotContain("All versions")
    }

    @Test fun `it says how to go on from every place where it can stop`() {
        val publish = report("ask=success,build=success,publish=failure,offers=skipped")
        assertThat(publish).startsWith("## Not released\n")
        assertThat(publish).contains("`Re-run failed jobs` goes on with the publication")
        assertThat(publish).doesNotContain("approv") // the press was for all of it
        assertThat(publish).contains("with `9001.abc` in the field `images`, and the other fields as they are in the title")
        assertThat(publish).doesNotContain("releases/tag") // nobody looks for what is not there
        assertThat(files()).containsExactly("summary.md") // and nobody announces it
        assertThat(asked).isNull()
        assertThat(report("ask=success,build=failure,publish=skipped,offers=skipped", models = emptyList(), word = null)).contains("Nothing went out.")
        assertThat(report("ask=failure,build=skipped,publish=skipped,offers=skipped", models = emptyList(), word = null)).contains("The form cannot be done")
        assertThat(report("ask=success,build=success,publish=success,offers=failure")).contains("What users get is not right yet")
        val trial = report("ask=success,build=success,publish=skipped,offers=skipped", "trial", emptyList(), null)
        assertThat(trial).startsWith("## A trial\n")
        assertThat(trial).doesNotContain("Publication")
        assertThat(asked).isNull()
        assertThat(refusal { report("ask=success") }).contains("-Pends names the jobs ask build publish offers")
    }
}
