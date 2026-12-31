// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import java.nio.file.Files
import java.nio.file.Path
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
    /** The rows of these models in the lists of Lumen OS Live, made of what is out now. All other rows stay as they are. */
    LIVE_CATALOGUE(null);

    val word = name.lowercase().replace('_', '-')

    companion object { fun of(word: String): Stage = entries.singleOrNull { it.word == word } ?: throw Refused("there is no stage $word: ${entries.joinToString(" ") { it.word }}") }
}

/**
 * Does one [Stage] for the images that the owner has pressed the button for. The task imageStage has asked GitHub about that before, made room here and laid the images down (ReleaseRoom.kt):
 * `models.tsv` in [place] has a model and its version in each line, and beside it lie `images` and the work folder of the queue. [commit] is the one that they were made from.
 *
 * The press stands for the word of `releaseGo`: its job names the digest of exactly these images, and the word that is written here has the digest of each. A new question ends the stage, because only the
 * public run can say to the computer with the keys whose press it is. The same stage starts again then, waits some minutes for the answer if it is not there yet ([Patience]), and does what is left.
 *
 * Two presses may have a model in common. The version of the one that comes first stays out, and the other one goes on without this model ([Overtaken]): its other models would be out without their
 * channels and lists if it stopped. Whatever else is wrong with a model is heard before the first change.
 */
class Stages(private val wave: Wave, private val place: Path, private val commit: String, private val queue: (Path) -> Line, private val say: (String) -> Unit) {
    /** What everybody may read about a stage, without a path and the name of a computer. [waits] says that only signatures are missing, those of the [questions]. */
    class Report(val lines: List<String>, val done: Boolean, val waits: Boolean, val questions: Map<String, String>)

    fun run(stage: Stage): Report {
        val until = requireNotNull(stage.until)
        val models = models()
        val line = queue(place.resolve("work"))
        fun walk(until: Step) = line.walk(models.keys.toList(), Queue.Order(place.resolve("images"), publish = stage != Stage.TAKE, until = until))
        val stands = if (stage != Stage.RELEASE) walk(until) else walk(Step.DRY).let { before ->
            if (before.values.any { it.why != null && it.why !is Overtaken }) return@let before
            for ((model, stand) in before) if (stand.why == null) line.go(model, commit)
            walk(until)
        }
        for ((model, stand) in stands) say("$model at ${stand.step?.word}: ${stand.why?.message ?: "done"}")
        val left = stands.values.mapNotNull { it.why }.filter { it !is Overtaken }
        val done = left.isEmpty() && stands.values.any { it.why == null }
        if (done && stage == Stage.OTA) place.resolve("images").toFile().deleteRecursively()
        return Report(stands.map { (model, stand) ->
            "$model ${models[model]}: " + when (stand.why) {
                null -> "done"
                is Unsigned -> "waits for the signature (${stand.step?.word})"
                is Overtaken -> "another press has published this version first, and it stays as it is"
                else -> "stopped at ${stand.step?.word}, the reason is in the log"
            }
        }, done, left.isNotEmpty() && left.all { it is Unsigned }, left.filterIsInstance<Unsigned>().flatMap { it.questions.entries }.associate { it.key to it.value })
    }

    /** The models of these images with their versions. Each has to be the one that the table gives out next: one table decides, not two. */
    private fun models(): Map<String, String> = versions(place).onEach { (model, version) ->
        need("${wave[model]?.next}" == version) { "the image of $model is $version, and ${Wave.FILE} gives out ${wave[model]?.next ?: "nothing"}" }
    }

    companion object {
        /** The models in [place] with the versions of their images. */
        fun versions(place: Path): Map<String, String> = Files.readAllLines(place.resolve("models.tsv")).filter { it.isNotBlank() }.associate { it.substringBefore('\t') to it.substringAfter('\t') }
    }
}
