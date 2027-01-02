// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import java.time.Duration
import java.time.Instant
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.lumen.release.Checkout
import org.lumen.release.Guides
import org.lumen.release.REPOSITORY
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.Wave
import org.lumen.release.notes.Notes
import org.lumen.release.notes.WavePage

/** Which page a release gets, and that people never find a wrong one, whatever happens between two presses. */
class WavesTest {
    private val played = PlayedGitHub(REPOSITORY)
    private val said = mutableListOf<String>()
    /** The files of each commit. */
    private val files = HashMap<String, String>()
    @AfterEach fun close() = played.close()

    private val waves get() = Waves(played.hub(), Checkout.models, Guides(emptySet()), { commit, name -> files["$commit/$name"] ?: throw Refused("no $name of $commit") }, said::add) { played.now }
    private fun address(number: Int) = "https://github.com/$REPOSITORY/releases/tag/wave-$number"
    private fun page(number: Int) = played.of("wave-$number")
    private fun on(number: Int) = WavePage.tags(page(number).text)
    private fun pages() = played.releases.map { it.tag }.filter { it.startsWith("wave-") }
    private fun later(days: Long) { played.now += Duration.ofDays(days) }

    /** A commit that gives out [next], `g0111 beta5` each, and has these notes, `id for` each. */
    private fun commit(name: String, next: List<String>, vararg notes: String): String {
        files["$name/${Wave.FILE}"] = next.joinToString("\n") { row -> row.split(' ').let { (model, beta) -> beta.removePrefix("beta").toInt().let { n -> "$model\t${if (n == 1) "-\t-" else "1.0.10-beta${n - 1}\t2027-01-01"}\t1.0.10-beta$n\t${if (model in LIVE) "live" else "ota"}\t1\tpress" } } }
        files["$name/${Notes.FILE}"] = "[families]\nx50 = \"g0111 g0100\"\nrs20 = \"g0063 g0087\"\nmira = \"g0109\"\nz6x5 = \"g0113\"\n" +
            notes.joinToString("") { note -> note.split(' ').let { (id, whom) -> "[[note]]\nid = \"$id\"\nday = \"2027-01-02\"\nfor = \"$whom\"\nen = \"English $id of $name.\"\nru = \"Русский $id of $name.\"\n" } }
        return name
    }
    private fun tag(row: String) = row.split(' ').let { (model, beta) -> "${Checkout.models[model].slugs.first()}-1.0.10-$beta" }
    /** Brings these releases of [commit] out, as the stages before the page do, and answers with their tags. */
    private fun out(commit: String, vararg rows: String): List<String> = rows.map { row ->
        val wave = Wave.read(files.getValue("$commit/${Wave.FILE}"))
        val facts = row.substringBefore(' ').let { ReleaseFacts.of(Checkout.models[it], wave[it]!!.next, wave) }
        check(facts.tag == tag(row))
        played.release(facts.tag, facts.image to "image", "SHA256SUMS" to "x").published = played.now
        played.tags[facts.tag] = commit
        facts.tag
    }
    private fun press(commit: String, vararg rows: String, notes: Array<String> = arrayOf("all all")): List<String> = out(commit(commit, rows.toList(), *notes), *rows)

    @Test fun `the first press opens a page, which is a pre-release without files and never the latest`() {
        val tags = press("c1", "g0111 beta5", "g0063 beta5", notes = arrayOf("all all", "own rs20"))
        assertThat(waves.put(tags)).isEqualTo(address(1))
        assertThat(played.changes).containsExactly("""create wave-1 target_commitish="c1" name="Lumen OS · wave 1 · 3 January 2027" draft=false prerelease=true make_latest="false"""")
        assertThat(page(1).files).isEmpty()
        assertThat(on(1)).containsExactlyElementsIn(tags)
        assertThat(page(1).text).contains("\n\nНовое для RS 20 Plus:\n* Русский own of c1.")
        // The stage is started again, and finds the page as it has to be.
        assertThat(waves.put(tags)).isEqualTo(address(1))
        assertThat(played.changes).hasSize(1)
        assertThat(waves.of(tags)).isEqualTo(address(1))
    }

    @Test fun `a second press fills the same page, and a note of both commits stands there once`() {
        val first = press("c1", "g0111 beta5", "g0100 beta5", notes = arrayOf("all all", "gone x50"))
        waves.put(first)
        later(1)
        val second = press("c2", "g0063 beta5", "g0109 beta2")
        assertThat(waves.of(second)).isNull()
        assertThat(waves.put(second)).isEqualTo(address(1))
        assertThat(pages()).containsExactly("wave-1")
        assertThat(played.changes.last()).isEqualTo("""change wave-1 body prerelease=true make_latest="false"""")
        assertThat(page(1).title).endsWith("3 January 2027")
        assertThat(on(1)).containsExactlyElementsIn(first + second)
        val ru = page(1).text.substringBefore("\n---\n")
        assertThat(ru).contains("### Что нового\n* Русский all of c2.\n\n### Новое для части проекторов\n\nНовое для X50 Ultra, X50 Ultra Max:\n* Русский gone of c1.\n\n### Версии")
        assertThat(Regex("Русский all").findAll(ru).count()).isEqualTo(1)
        assertThat(waves.of(first + second)).isEqualTo(address(1))
    }

    /** One beta a model on a page: the next one of any model of the press begins the next page, also for its other models. */
    @Test fun `another version of a model and a page of four days ago begin the next one`() {
        waves.put(press("c1", "g0111 beta5", "g0063 beta5"))
        assertThat(waves.put(press("c2", "g0111 beta6", "g0109 beta2"))).isEqualTo(address(2))
        assertThat(on(1)).hasSize(2)
        // A model that joins late goes with the newest wave, though the one before it is young too.
        assertThat(waves.put(press("c3", "g0087 beta7"))).isEqualTo(address(2))
        assertThat(on(2)).containsExactly(tag("g0111 beta6"), tag("g0109 beta2"), tag("g0087 beta7"))
        later(3)
        assertThat(waves.put(press("c4", "g0100 beta5"))).isEqualTo(address(3))
    }

    /** The release of the first one stays as it is, see [Overtaken], and stands on one page. */
    @Test fun `two presses with a model in common`() {
        val common = press("c1", "g0111 beta5")
        waves.put(common)
        assertThat(waves.put(common + press("c2", "g0063 beta5"))).isEqualTo(address(1))
        waves.put(press("c3", "g0063 beta6"))
        // The RS 20 has gone on meanwhile, so the page of the other one is not that of this press.
        later(5)
        val mixed = common + press("c4", "g0063 beta7")
        assertThat(waves.put(mixed)).isEqualTo(address(3))
        assertThat(pages().map { on(it.removePrefix("wave-").toInt()) }).containsExactly(listOf(tag("g0063 beta5"), tag("g0111 beta5")), listOf(tag("g0063 beta6")), listOf(tag("g0063 beta7"))).inOrder()
        assertThat(waves.of(mixed)).isEqualTo(address(3))
    }

    @Test fun `a press that was red for a week goes on with its own page`() {
        val tags = press("c1", "g0111 beta5", "g0063 beta5")
        waves.put(tags.take(1))
        later(7)
        assertThat(waves.put(tags)).isEqualTo(address(1))
        assertThat(on(1)).containsExactlyElementsIn(tags)
    }

    @Test fun `an answer that did not come makes no second page`() {
        val tags = press("c1", "g0111 beta5")
        played.fault = { if (it == "GET releases/tags/wave-1") 502 else null }
        assertThat(assertThrows<HubFailed> { waves.put(tags) }).hasMessageThat().contains("the page of the wave cannot be written, GitHub does not answer about releases/tags/wave-1")
        played.fault = { null }
        assertThat(waves.put(tags)).isEqualTo(address(1))
        // GitHub has made the next one and shows nothing but its tag for a while.
        val next = press("c2", "g0111 beta6")
        var looks = 0
        played.unlisted += "wave-2"
        played.fault = { if (it == "GET releases/tags/wave-2" && looks++ < 3) 404 else null }
        assertThat(waves.put(next)).isEqualTo(address(2))
        assertThat(pages()).containsExactly("wave-1", "wave-2")
        // It makes the third one and answers with an error, and does not show that one at once either.
        val last = press("c3", "g0111 beta7")
        looks = 0
        played.unlisted += "wave-3"
        played.fault = { asked ->
            if (asked == "POST releases") 502.also { played.release("wave-3").let { it.published = played.now; it.text = "<!-- wave: ${last.single()} -->" } }
            else if (asked == "GET releases/tags/wave-3" && looks++ < 1) 404 else null
        }
        assertThat(waves.put(last)).isEqualTo(address(3))
        assertThat(pages()).containsExactly("wave-1", "wave-2", "wave-3")
        assertThat(page(3).text).startsWith("**Новые беты")
    }

    @Test fun `what another run has written over is written again`() {
        waves.put(press("c0", "g0109 beta2"))
        val (ours, theirs) = press("c1", "g0111 beta5") + press("c2", "g0063 beta5")
        // It has read the page before ours was on it, and writes behind us.
        played.fault = { asked ->
            if (asked == "GET releases/tags/wave-1" && ours in on(1) && theirs !in on(1)) page(1).text = "words\n<!-- wave: ${tag("g0109 beta2")} $theirs -->"
            null
        }
        assertThat(waves.put(listOf(ours))).isEqualTo(address(1))
        assertThat(on(1)).containsExactly(tag("g0109 beta2"), ours, theirs)
        assertThat(page(1).text).doesNotContain("words")
    }

    /** Both have read the same page, and the other one has written and looked before this one writes: it would never hear of it. */
    @Test fun `nobody writes over a page that has changed since he has read it`() {
        val first = press("c0", "g0109 beta2").single()
        waves.put(listOf(first))
        val (ours, theirs) = press("c1", "g0111 beta5") + press("c2", "g0063 beta5")
        fun meanwhile(text: String) { var times = 1; played.fault = { asked -> if (asked == "GET tags" && times-- > 0) page(1).text = text; null } }
        meanwhile("<!-- wave: $first $theirs -->")
        assertThat(waves.put(listOf(ours))).isEqualTo(address(1))
        assertThat(on(1)).containsExactly(first, ours, theirs)
        // A withdrawal has seen its release alone on the page, which would be a draft now.
        page(1).text = "<!-- wave: $first -->"
        played.of(first).draft = true
        meanwhile("<!-- wave: $first $theirs -->")
        waves.without(first, really = true)
        assertThat(page(1).draft).isFalse()
        assertThat(on(1)).containsExactly(theirs)
    }

    @Test fun `of two runs that open the same number one joins the other`() {
        val (ours, theirs) = press("c1", "g0111 beta5") + press("c2", "g0063 beta5")
        played.meanwhile = { if (it.startsWith("create wave-1") && pages().isEmpty()) played.release("wave-1").let { page -> page.published = played.now; page.text = "<!-- wave: $theirs -->" } }
        assertThat(waves.put(listOf(ours))).isEqualTo(address(1))
        assertThat(pages()).containsExactly("wave-1")
        assertThat(on(1)).containsExactly(ours, theirs)
    }

    @Test fun `the number of a page that is gone is not given twice`() {
        waves.put(press("c1", "g0111 beta5"))
        page(1).draft = true
        assertThat(waves.put(press("c2", "g0063 beta5"))).isEqualTo(address(2))
        played.releases -= page(2)
        played.tags["wave-2"] = "c2"
        assertThat(waves.put(press("c3", "g0109 beta2"))).isEqualTo(address(3))
    }

    /** As it did with a beta of 25 December 2026, see [GitHub.releases]. */
    @Test fun `a page that the list of GitHub leaves out is found`() {
        waves.put(press("c1", "g0111 beta5"))
        played.unlisted += "wave-1"
        assertThat(waves.put(press("c2", "g0063 beta5"))).isEqualTo(address(1))
        assertThat(on(1)).hasSize(2)
    }

    @Test fun `a page that somebody has changed by hand`() {
        val tags = press("c1", "g0111 beta5")
        waves.put(tags)
        val text = page(1).text
        // His words go with the next press. It reads the last line as his browser has left it.
        page(1).text = "Hello\r\n${text.replace("\n", "\r\n")}"
        waves.put(press("c2", "g0063 beta5"))
        assertThat(on(1)).hasSize(2)
        assertThat(page(1).text).doesNotContain("Hello")
        // Without that line nobody knows what the page is about, so it stays as it is and the next one begins.
        page(1).text = "Hello"
        assertThat(waves.put(press("c3", "g0109 beta2"))).isEqualTo(address(2))
        assertThat(page(1).text).isEqualTo("Hello")
    }

    /** An old run that is started again reads the tables of its own day. */
    @Test fun `a run that does not know a model of the page leaves the page as it is`() {
        waves.put(press("c1", "g0111 beta5"))
        played.release("newprojector-1.0.10-beta1", "system_dsu.img" to "x")
        page(1).text = "words\n<!-- wave: ${tag("g0111 beta5")} newprojector-1.0.10-beta1 -->"
        val tags = press("c2", "g0063 beta5")
        assertThat(assertThrows<Refused> { waves.put(tags) }).hasMessageThat().contains("newprojector-1.0.10-beta1 is no release of a model that this checkout has")
        assertThat(page(1).text).startsWith("words")
    }

    @Test fun `a release that its commit does not give out, and one without its image`() {
        val tags = press("c1", "g0111 beta5")
        commit("c1", listOf("g0111 beta6"))
        assertThat(assertThrows<Refused> { waves.put(tags) }).hasMessageThat().contains("${Wave.FILE} of c1 does not give out ${tags.single()}")
        commit("c1", listOf("g0111 beta5"))
        played.of(tags.single()).files.keys.removeIf { it.endsWith(".img") }
        assertThat(assertThrows<Refused> { waves.put(tags) }).hasMessageThat().contains("${tags.single()} has no image")
        assertThat(pages()).isEmpty()
    }

    @Test fun `a first beta, and a model with no note of its own`() {
        waves.put(press("c1", "g0113 beta1", "g0111 beta5", "g0100 beta5", notes = arrayOf("x50 x50")))
        assertThat(page(1).text.substringBefore("\n---\n").lines().filter { it.startsWith("### ") }).containsExactly("### Новое для части проекторов", "### Первая бета для Z6X 5th Gen Highlight. Что внутри", "### Версии", "### Как получить").inOrder()
        assertThat(page(1).text).contains("\n\nНовое для всех, кроме Z6X 5th Gen Highlight:\n* Русский x50 of c1.\n\n")
        assertThat(page(1).text).contains("только Lumen OS Live | [0 МБ](https://github.com/$REPOSITORY/releases/download/z6x5highlight-1.0.10-beta1/system_dsu.img) |")
    }

    /** Its image was made before the change, whatever the note of a later commit says about all models. */
    @Test fun `a first beta is not promised what came after it`() {
        waves.put(press("c1", "g0113 beta1", "g0111 beta5"))
        later(1)
        waves.put(press("c2", "g0063 beta5", notes = arrayOf("all all", "late all")))
        assertThat(page(1).text).contains("### Что нового\n* Русский all of c2.\n\n### Новое для части проекторов\n\nНовое для RS 20 Plus:\n* Русский late of c2.\n\n### Первая бета для Z6X 5th Gen Highlight.")
    }

    @Test fun `a page over the limit is not written, and the one of before stays`() {
        waves.put(press("c1", "g0111 beta5"))
        val before = page(1).text
        later(1)
        val tags = press("c2", "g0063 beta5")
        files["c2/${Notes.FILE}"] = files.getValue("c2/${Notes.FILE}").replace("English all", "English ${"all ".repeat(30_000)}")
        assertThat(assertThrows<Refused> { waves.put(tags) }).hasMessageThat().contains("GitHub takes 125000")
        assertThat(page(1).text).isEqualTo(before)
    }

    @Test fun `GitHub answers with an error`() {
        val tags = press("c1", "g0111 beta5")
        for (error in listOf("GET releases", "GET tags", "POST releases")) {
            played.fault = { if (it == error) 503 else null }
            assertThat(assertThrows<HubFailed> { waves.put(tags) }).hasMessageThat().contains("it says 503")
            assertThat(pages()).isEmpty()
        }
        // One that passes stops nothing.
        var times = 1
        played.fault = { if (it == "POST releases" && times-- > 0) 503 else null }
        assertThat(waves.put(tags)).isEqualTo(address(1))
    }

    @Test fun `what is taken back leaves its page, and its next beta may come there`() {
        val tags = press("c1", "g0111 beta5", "g0063 beta5", notes = arrayOf("all all", "own rs20"))
        waves.put(tags)
        played.changes.clear()
        waves.without(tags[1], really = false)
        assertThat(said.last()).isEqualTo("would make the page wave-1 anew without ${tags[1]}")
        assertThat(played.changes).isEmpty()
        played.of(tags[1]).draft = true
        waves.without(tags[1], really = true)
        assertThat(said.last()).isEqualTo("ok   the page wave-1 was made anew without ${tags[1]}")
        assertThat(on(1)).containsExactly(tags[0])
        for (gone in listOf("RS 20", "own of c1")) assertThat(page(1).text).doesNotContain(gone)
        waves.without(tags[1], really = true)
        assertThat(said.last()).isEqualTo("ok   no page of a wave names ${tags[1]}")
        assertThat(played.changes).hasSize(1)
        assertThat(waves.put(press("c2", "g0063 beta6"))).isEqualTo(address(1))
    }

    /** Its withdrawal broke off in front of the page, and another press comes before somebody starts it again. */
    @Test fun `nobody is sent to a release that is not out any more`() {
        val tags = press("c1", "g0111 beta5", "g0063 beta5")
        waves.put(tags)
        played.of(tags[1]).draft = true
        waves.put(press("c2", "g0109 beta2"))
        assertThat(on(1)).containsExactly(tags[0], tag("g0109 beta2"))
        assertThat(said).contains("${tags[1]} is not out, and the page does without it")
    }

    @Test fun `a page whose only release is taken back becomes a draft`() {
        val tags = press("c1", "g0111 beta5")
        waves.put(tags)
        waves.without(tags.single(), really = false)
        assertThat(said.last()).isEqualTo("would make the page wave-1 into a draft, because ${tags.single()} was alone on it")
        played.of(tags.single()).draft = true
        waves.without(tags.single(), really = true)
        assertThat(page(1).draft).isTrue()
        assertThat(assertThrows<Refused> { waves.put(tags) }).hasMessageThat().contains("nothing of ${tags.single()} is out")
    }

    @Test fun `a person names models and gets their newest releases`() {
        press("c1", "g0111 beta9", "g0063 beta5")
        val newest = press("c2", "g0111 beta10")
        played.of(tag("g0063 beta5")).draft = true
        waves.newest(listOf("g0111")).let { (press, plan) -> assertThat(press).isEqualTo(newest); assertThat(plan.tag).isEqualTo("wave-1"); assertThat(WavePage.tags(plan.text!!)).isEqualTo(newest) }
        assertThat(played.changes).isEmpty()
        assertThat(assertThrows<Refused> { waves.newest(listOf("g0063")) }).hasMessageThat().contains("no release of g0063 is out")
    }

    @Test fun `no tag is ever taken for that of a page`() {
        assertThat(listOf("wave-1", "wave-12").map(Waves::number)).containsExactly(1, 12).inOrder()
        for (tag in listOf("wave-0", "wave-01", "wave-1.0", "wave-1-beta1", "wave", "x50-1.0.10", "store", "wave-99999999999")) assertThat(Waves.number(tag)).isNull()
    }

    private companion object { val LIVE = setOf("g0109", "g0113") }
}
