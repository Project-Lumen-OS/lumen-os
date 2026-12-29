// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import org.lumen.release.Refused
import org.lumen.release.Wave
import org.lumen.release.need

/** One stage of a release on the computer that publishes, and the last step of the queue that it takes. */
enum class Stage(val until: Step?) {
    /** Update packages, notes, sums and a dry run. Nothing goes out. */
    TAKE(Step.DRY),
    /** The files of each model. */
    RELEASE(Step.RELEASE),
    /** The update channels, the stable channel of a version without a mark, and then the large files here are thrown away. */
    OTA(Step.CLEAN),
    /** The lists of Lumen OS Live, made of what is out now. */
    LIVE_CATALOGUE(null);

    val word = name.lowercase().replace('_', '-')

    companion object { fun of(word: String): Stage = entries.singleOrNull { it.word == word } ?: throw Refused("there is no stage $word: ${entries.joinToString(" ") { it.word }}") }
}

/**
 * Does one [Stage] for the images that the owner has pressed the button for. The task imageStage has asked GitHub about that before and laid the images down: `models.tsv` in [place] has a model
 * and its version in each line, and beside it lie `images` and the work folder of the queue. [commit] is the one that they were made from.
 *
 * The press stands for the word of `releaseGo`: its job names the digest of exactly these images, and the word that is written here has the digest of each. A signature that is missing holds
 * nobody. The same stage starts again when the computer with the keys has answered, and does what is left.
 */
class Stages(private val wave: Wave, private val place: Path, private val commit: String, private val queue: (Path) -> Line, private val say: (String) -> Unit) {
    /** What everybody may read about a stage, without a path and the name of a computer. [waits] says that only signatures are missing, those of the [questions]. */
    class Report(val lines: List<String>, val done: Boolean, val waits: Boolean, val questions: Map<String, String>)

    fun run(stage: Stage): Report {
        val until = requireNotNull(stage.until)
        val models = models()
        val line = queue(place.resolve("work"))
        if (stage == Stage.RELEASE) for (model in models.keys) line.go(model, commit)
        val stands = line.walk(models.keys.toList(), Queue.Order(place.resolve("images"), publish = stage != Stage.TAKE, until = until))
        for ((model, stand) in stands) say("$model at ${stand.step?.word}: ${stand.why?.message ?: "done"}")
        val left = stands.values.mapNotNull { it.why }
        if (left.isEmpty() && stage == Stage.OTA) place.resolve("images").toFile().deleteRecursively()
        return Report(stands.map { (model, stand) ->
            "$model ${models[model]}: " + when (stand.why) {
                null -> "done"
                is Unsigned -> "waits for the signature (${stand.step?.word})"
                else -> "stopped at ${stand.step?.word}, the reason is in the log"
            }
        }, left.isEmpty(), left.isNotEmpty() && left.all { it is Unsigned }, left.filterIsInstance<Unsigned>().flatMap { it.questions.entries }.associate { it.key to it.value })
    }

    companion object {
        private val KEEP: Duration = Duration.ofDays(30)
        private val WORD = Regex("[0-9]{1,19}\\.[0-9a-f]{40}")

        /** Takes the work of releases away that nobody has started a stage of for [KEEP]: images that were never let go, and what is left of those that are out. Only folders with the word of images go. */
        fun tidy(releases: Path, now: Instant = Instant.now()): List<String> = Files.list(releases).use { it.toList() }
            .filter { WORD.matches("${it.fileName}") && Files.getLastModifiedTime(it.resolve("models.tsv").takeIf(Files::exists) ?: it).toInstant() < now - KEEP }
            .map { old -> check(old.toFile().deleteRecursively()) { "$old cannot be taken away" }; "${old.fileName}" }
    }

    /** The models of these images with their versions. Each has to be the one that the table gives out next: one table decides, not two. */
    private fun models(): Map<String, String> = Files.readAllLines(place.resolve("models.tsv")).associate { it.substringBefore('\t') to it.substringAfter('\t') }.onEach { (model, version) ->
        need("${wave[model]?.next}" == version) { "the image of $model is $version, and ${Wave.FILE} gives out ${wave[model]?.next ?: "nothing"}" }
    }
}
