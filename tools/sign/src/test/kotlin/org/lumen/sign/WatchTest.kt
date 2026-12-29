// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.approval.Asked
import org.lumen.imageplan.jsonObject

/** One look after the other without a person: what is signed, what is refused so that nobody waits for it, and what is left for later or for a person. */
internal class WatchTest {
    @TempDir lateinit var t: Path
    private val place by lazy { Files.createDirectory(t.resolve("handover")) }
    private val handover by lazy { Handover(place) }
    private val keys by lazy { Lab.closed(t.resolve("keys")) }
    private lateinit var key: Key
    private var now = Pages.NOW
    private val pages = mutableMapOf<Long, Pages>()
    private var questionsToGitHub = 0

    @BeforeEach fun lay() { key = Lab.lay(Lab.closed(keys.resolve("one")).resolve("ota"), "ota", Lab.key("one", 4096)) }

    private fun ask(text: String, model: String = "g0111", own: Key = key): Question = Files.createTempDirectory(t, "source").let { source -> Lab.write(source.resolve("SHA256SUMS"), text); handover.ask(QuestionKind.SUMS, model, "1.0.10-beta5", own.certificate.sha256, source, listOf("SHA256SUMS")) }
    /** The table of a run of the button that has made its images itself. */
    private fun run(approval: Long, vararg questions: Question): Pages = Asked(approval, Pages.COMMIT, Pages.WORD, "take", questions.associate { it.name to it.sha256 }).let { table ->
        Lab.write(place.resolve(table.name + Asked.ENDING), table.text)
        Pages(table, Pages.FORM, "build ${Pages.COMMIT}").also { pages[approval] = it }
    }
    private fun look(minutes: Long = 1): Pair<Boolean, String> {
        now = now.plusSeconds(60 * minutes)
        val out = ByteArrayOutputStream()
        val proof = Proof({ path -> questionsToGitHub++; pages.values.firstNotNullOfOrNull { page -> try { page.ask(path) } catch (_: IllegalStateException) { null } } }, { Pages.NOW })
        val good = Watch(handover, proof, t.resolve("notes"), PrintStream(out)) { now }.look(null) { names, approved, refused -> Answers(handover, place, keys, { _, _, _ -> error("no order") }, PrintStream(out), approved, refused).answer(names, false) }
        return good to out.toString()
    }

    @Test fun `what the button was pressed for is signed, once, and a minute without news is silent`() {
        assertThat(look()).isEqualTo(true to "")
        assertThat(Files.exists(place.resolve(Handover.SEEN))).isTrue()
        val question = ask("a kit\n")
        run(77, question)
        val (good, said) = look()
        assertThat(good).isTrue()
        assertThat(said).contains("PRESSED  take of ${Pages.WORD} by")
        assertThat(said).contains("SIGNED   ${question.name}")
        assertThat(handover.answered(question)).isTrue()
        questionsToGitHub = 0
        assertThat(look() to questionsToGitHub).isEqualTo((true to "") to 0)
    }

    @Test fun `a question that no press is about is left alone and said once`() {
        val question = ask("a kit\n")
        assertThat(look().second).contains("WAITS    ${question.name}: no run of the button asks it yet")
        assertThat(look() to questionsToGitHub).isEqualTo((true to "") to 0)
        assertThat(handover.answered(question) || handover.refused(question.name)).isFalse()
        // The table comes, and with it the press.
        run(77, question)
        assertThat(look().second).contains("SIGNED   ${question.name}")
        // Another question beside those of the run gets nothing of it.
        val other = ask("another kit\n")
        run(78, ask("a third kit\n"))
        look()
        assertThat(handover.answered(other)).isFalse()
    }

    @Test fun `a table that its run has not hung out yet is looked for again, less and less often`() {
        val question = ask("a kit\n")
        val page = run(77, question).also { it.other["actions/runs/77/artifacts"] = jsonObject("artifacts" to emptyList<Any>()) }
        assertThat(look().second).contains("LATER    asked-")
        repeat(59) { assertThat(look()).isEqualTo(true to "") }
        assertThat(questionsToGitHub).isLessThan(15) // of the sixty that everybody has in an hour
        page.other.clear()
        assertThat(look(30).second).contains("SIGNED   ${question.name}")
    }

    @Test fun `what is wrong gets its reason in the place of an answer, and whoever asks reads it once`() {
        val (unpressed, foreign, good) = listOf(ask("a kit\n"), ask("another kit\n", own = Lab.lay(keys.resolve("one"), "platform", Lab.key("packages", 4096))), ask("a good kit\n"))
        run(77, unpressed).let { it.other["actions/runs/77"] = it.changed("actor" to it.person("somebody", 9)) }
        run(78, foreign, good)
        val (fine, said) = look()
        assertThat(fine).isFalse()
        assertThat(said).contains("REFUSED  ${unpressed.name}: run 77: it was started by somebody, who may not release")
        assertThat(handover.answered(good)).isTrue()
        assertThat(look()).isEqualTo(true to "") // it is not asked again as long as the reason lies there
        assertThat(handover.refusal(unpressed)).contains("started by somebody")
        assertThat(handover.refusal(foreign)).contains("has the certificate")
        assertThat(handover.refusal(unpressed)).isNull()
        assertThat(handover.refusal(good)).isNull()
        // The owner has pressed the button for the same files. The old one says no as before, and the new one counts.
        run(79, unpressed)
        assertThat(look().second).contains("SIGNED   ${unpressed.name}")
    }

    @Test fun `a table that somebody has written there himself opens nothing`() {
        val question = ask("a kit\n")
        run(77, question)
        // Its own run has hung out another one, and a changed one is no table at all.
        val table = Files.list(place).use { all -> all.filter { Asked.FILE.matches("${it.fileName}") }.toList() }.single()
        val forged = Asked.read("${table.fileName}", Files.readString(table)).let { Asked(77, it.commit, it.images, it.stage, it.questions + ask("a forged kit\n").let { more -> more.name to more.sha256 }) }
        Files.delete(table)
        Lab.write(place.resolve(forged.name + Asked.ENDING), forged.text)
        Lab.write(place.resolve("asked-${"0".repeat(64)}.tsv"), forged.text)
        assertThat(look().second).contains("LATER    ${forged.name}, 2 questions: run 77 does not say that it asks this")
        assertThat(handover.questions().none(handover::answered)).isTrue()
    }
}
