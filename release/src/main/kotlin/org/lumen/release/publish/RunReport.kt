// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.models.Models
import org.lumen.release.NextRelease
import org.lumen.release.REPOSITORY
import org.lumen.release.ReleaseFacts
import org.lumen.release.Wave
import org.lumen.release.need
import org.lumen.release.notes.Announcement
import org.lumen.release.notes.Notes

/** The last page of a run of the button `release`: how far each of its jobs is, what is out now, and what is left for a person. It stands on a public page, so it has nothing about a computer. */
class RunReport(private val models: Models, private val wave: Wave, private val notes: Notes) {
    /** [ends] is `ask=success,build=failure,...` in the words of GitHub. [released] are the models whose images are ready, [word] is the word of these images. */
    fun write(kind: String, word: String?, released: List<String>, ends: String, to: Path) {
        val said = ends.split(',').associate { it.substringBefore('=') to it.substringAfter('=') }
        need(said.keys.containsAll(JOBS.keys)) { "-Pends names the jobs ${JOBS.keys.joinToString(" ")}" }
        val rows = released.map { model -> wave[model] ?: throw IllegalArgumentException("no row in ${Wave.FILE} for $model") }
        val out = said["publish"] == GOOD
        Files.writeString(to.resolve("summary.md"), summary(kind, word, rows, said, out))
        if (out && rows.isNotEmpty()) for ((language, text) in Announcement(models, notes).texts(rows)) Files.writeString(to.resolve("announcement.${language.name.lowercase()}.md"), text)
    }

    private fun summary(kind: String, word: String?, rows: List<NextRelease>, said: Map<String, String>, out: Boolean) = buildString {
        appendLine("## ${if (kind == TRIAL) "A trial" else if (out) "Released" else "Not released"}\n")
        appendLine("| what | how it ended |\n|---|---|")
        for ((job, what) in JOBS) if (kind != TRIAL || job !in listOf("publish", "offers")) appendLine("| $what | ${ENDS[said[job]] ?: said[job]} |")
        if (word != null) appendLine("\nThe images are `$word`.")
        if (rows.isNotEmpty()) {
            appendLine("\n| projector | version | ${if (out) "release" else "would be"} |\n|---|---|---|")
            for (row in rows) ReleaseFacts.of(models[row.model], row.next, wave).let { facts ->
                appendLine("| ${models[row.model].label()} | ${row.next} | ${if (out) "[${facts.tag}](https://github.com/$REPOSITORY/releases/tag/${facts.tag})" else facts.tag} |")
            }
        }
        appendLine("\n### What is left for a person\n")
        for (line in left(kind, word, said, out)) appendLine("* $line")
    }

    private fun left(kind: String, word: String?, said: Map<String, String>, out: Boolean): List<String> = when {
        said["ask"] != GOOD -> listOf("The form cannot be done, the reason is above. Fill in another one.")
        said["build"] != GOOD -> listOf("Nothing went out. The reason is above. `Re-run failed jobs` goes on where it stopped, and what is made already is not made again.")
        kind == TRIAL -> listOf("The images are signed and lie on the computers of the project. `trialUpdate` makes the update for one of our projectors, see docs/RELEASE.md.")
        !out -> listOf("`Re-run failed jobs` goes on with the publication where it stopped. A model that is out already is left alone.",
            "Later, or when that is not possible any more: `release` with `$word` in the field `images`, and the other fields as they are in the title of this run.")
        else -> listOfNotNull("What users get is not right yet, the reasons are above. `Re-run failed jobs` asks once more, and `./gradlew releaseOffersCheck` does at any time.".takeIf { said["offers"] != GOOD },
            "The artifact `after-release` has the drafts of the announcements in Russian and English. Read them, and send them yourself: nothing was sent.",
            "The table of the next releases, the changelog and the tables of the projectors are changed on a branch of their own: open the pull request by the link of the job `next` on this page, and merge it when it is green. Then the button is ready for the next versions.")
    }

    internal companion object {
        const val GOOD = "success"
        private const val TRIAL = "trial"
        private val JOBS = linkedMapOf("ask" to "The form", "build" to "Images, signatures, update packages, dry run", "publish" to "Publication: files, update channels, lists of Lumen OS Live", "offers" to "What users get, asked as they do")
        val ENDS = mapOf(GOOD to "done", "failure" to "**failed**", "cancelled" to "cancelled", "skipped" to "not reached")
    }
}
