// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.offers

import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import org.lumen.models.Models
import org.lumen.release.REPOSITORY
import org.lumen.release.Refused
import org.lumen.release.catalogue.LiveLists
import org.lumen.release.need
import org.lumen.release.publish.GitHub
import org.lumen.release.publish.Given
import org.lumen.release.store.StoreOffers

/**
 * The tasks `releaseOffers` and `releaseOffersCheck`: what users really get now, see [OffersCheck]. If it has to be right, it is asked again for the minutes of -Pwait, because GitHub shows an
 * old copy of a file for a while. Whoever asks without a token may put sixty questions to GitHub in an hour, so there is more time in between.
 */
internal class OffersStep(private val root: Path, private val models: Models, private val given: Given, private val token: Boolean, private val hub: (String) -> GitHub, private val store: () -> StoreOffers, private val say: (String) -> Unit) {
    fun run(red: Boolean) {
        val sources = given.list("sources").map(Source::of).toSet().ifEmpty { OffersCheck.OF_IMAGES }
        val only = given.list("models").map { models[it].id }.toSet()
        val memory = Files.createDirectories(given["work"]?.let(root::resolve) ?: root.resolve("release/build/offers")).resolve("images.json")
        val until = Instant.now().plus(Duration.ofMinutes(given["wait"]?.let { it.toLongOrNull() ?: throw Refused("-Pwait=$it is no number of minutes") } ?: 0))
        val rest = Duration.ofMinutes(if (token) 2 else 10)
        var answers: List<Answer>
        while (true) {
            answers = (if (sources == setOf(Source.STORE)) emptyList() else OffersCheck(root, models, PublicOutside(hub(REPOSITORY), hub(LiveLists.REPOSITORY), memory)).answers(sources, only)) +
                if (Source.STORE in sources) store().answers(only) else emptyList()
            val wrong = answers.count { it.state == State.WRONG }
            if (!red || wrong == 0 || Instant.now().plus(rest) > until) break
            say("$wrong answers are not right yet, asking again in ${rest.toMinutes()} minutes")
            Thread.sleep(rest)
        }
        val wrong = OffersCheck.lines(answers, State.WRONG)
        val lines = listOf("${answers.size} answers to ${sources.joinToString(" ") { it.word }}: ${State.entries.joinToString(", ") { state -> "${answers.count { it.state == state }} ${state.name.lowercase()}" }}") +
            wrong.map { "wrong: $it" } + OffersCheck.lines(answers, State.LATE).map { "late: $it" }
        lines.forEach(say)
        given["to"]?.let { Files.writeString(root.resolve(it), OffersCheck.table(answers)) }
        given["report"]?.let { file -> Files.writeString(root.resolve(file), lines.joinToString("") { "* $it\n" }) }
        need(!red || wrong.isEmpty()) { "users do not get what is released:\n${wrong.joinToString("\n")}" }
    }
}
