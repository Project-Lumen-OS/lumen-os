// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.util.function.BiFunction
import org.lumen.models.Model
import org.lumen.models.Models
import org.lumen.models.ReleaseVersion
import org.lumen.models.TrialVersion
import org.lumen.release.Certificates
import org.lumen.release.REPOSITORY
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.ReleaseTags
import org.lumen.release.Waits
import org.lumen.release.Wave
import org.lumen.release.catalogue.LiveLists
import org.lumen.release.need
import org.lumen.release.ota.OwnUpdates
import org.lumen.release.offers.Answer
import org.lumen.release.offers.OffersCheck
import org.lumen.release.offers.PublicOutside
import org.lumen.release.offers.Source
import org.lumen.release.offers.State
import org.lumen.sign.QuestionKind

/** The properties that somebody has given to a task, `name=value`. */
class Given(private val task: String, words: List<String>) {
    private val said = words.associate { it.substringBefore('=') to it.substringAfter('=').trim() }.filterValues { it.isNotEmpty() }

    operator fun get(name: String): String? = said[name]
    fun list(name: String): List<String> = said[name].orEmpty().split(',').map(String::trim).filter { it.isNotEmpty() }

    /** Those that the task cannot do without, in this order. */
    fun need(vararg names: String): List<String> {
        val lacks = names.filter { it !in said }
        need(lacks.isEmpty()) { "$task needs ${lacks.joinToString(" ") { "-P$it=..." }} (docs/RELEASE.md)" }
        return names.map(said::getValue)
    }
}

/**
 * The steps behind the signed images, as the tasks of `release/build.gradle.kts` start them (docs/RELEASE.md). Nothing here signs. Nothing is published without the word of a person, which
 * names the tag and the commit, and without GH_TOKEN, a token that may write releases.
 */
class ReleaseSteps : BiFunction<File, List<String>, List<String>> {
    /** The name of the task and its properties -> why it has stopped. With `waits=<file>` this file is there afterwards if only a signature is missing. */
    override fun apply(root: File, words: List<String>): List<String> {
        val given = Given(words.first(), words.drop(1))
        val place = root.toPath()
        val waits = given["waits"]?.let(place::resolve)?.also(Files::deleteIfExists)
        return try {
            Release(place, given, System.getenv(), ::println).run(words.first())
            emptyList()
        } catch (stopped: Exception) {
            if (stopped is Unsigned) waits?.let { Files.writeString(it, "${stopped.message}\n") }
            listOf(when (stopped) {
                is Unsigned -> "waits for ${stopped.message}. Start signer.jar on the computer with the keys, and then this task again"
                is Waits -> "waits for ${stopped.message}"
                is Refused, is HubFailed, is IllegalArgumentException -> "${stopped.message}"
                is IOException -> "$stopped"
                else -> throw stopped
            })
        }
    }
}

/** One of the steps on the checkout [root]. */
internal class Release(private val root: Path, private val given: Given, private val env: Map<String, String>, private val say: (String) -> Unit) {
    private val models by lazy { Models.of(root) }
    private val wave by lazy { Wave.read(Files.readString(root.resolve(Wave.FILE))) }
    private val tags by lazy { ReleaseTags(models.all) }
    private val certificates by lazy { Certificates(root, models.all) }

    private fun path(name: String) = root.resolve(given.need(name).single())
    private fun token() = env["GH_TOKEN"]?.takeIf { it.isNotBlank() }
    private fun hub(token: String? = token(), repository: String = REPOSITORY) = GitHub(repository, token)
    private fun facts(model: String, version: String): ReleaseFacts = ReleaseFacts.of(models[model], ReleaseVersion.read(version) ?: throw Refused("$version is no version of a release"), wave)
    private fun handover(work: Path): Path = (given["handover"] ?: env["LUMEN_HANDOVER"]?.takeIf { it.isNotBlank() })?.let(root::resolve) ?: work.resolve("handover")

    private fun works(work: Path, hub: GitHub) = Works(root, models, wave, certificates, hub, Signatures(handover(work), certificates))
    private fun own(work: Path) = OwnUpdates(root, models, certificates, Signatures(handover(work), certificates), say)
    /** A trial tries the version that comes next, or the projector would pass over the ones between them. A version that was taken back keeps its number. */
    private fun follows(model: Model, next: ReleaseVersion) {
        val last = hub().let { github -> tags.line(model, github.tags() + github.releases().filter { !it.draft }.map { it.tag }) }.firstOrNull()?.version
        need(WaveCheck.follows(last, next)) { "$next does not follow ${last ?: "nothing"}, the newest version of ${model.id} on GitHub" }
    }
    private fun queue(work: Path, hub: GitHub = hub()) = Queue(wave, { ReleaseFacts.of(models[it.model], it.next, wave) }, work, works(work, hub), say)
    private fun order(images: Path?, publish: Boolean) = Queue.Order(images, publish, given["until"]?.let(Step::of) ?: Step.entries.last(), ((given["freeGib"]?.toDoubleOrNull() ?: 15.0) * (1L shl 30)).toLong())
    /** Such a step only shows what it would do, until somebody types the tag of the release once more. */
    private fun really(facts: ReleaseFacts): Boolean = given["really"].let { word ->
        need(word == null || word == facts.tag) { "-Preally=$word, and this is ${facts.tag}" }
        need(word == null || token() != null) { "GH_TOKEN is not set" }
        word != null
    }
    private fun shown(facts: ReleaseFacts, really: Boolean) = say(if (really) "DONE ${facts.tag}" else "Nothing was changed. -Preally=${facts.tag} does it")

    fun run(task: String): Unit = when (task) {
        "releaseCheck" -> check()
        "releaseRun" -> queue(path("work")).run(given.list("models"), order(given.need("work", "images").last().let(root::resolve), publish = false))
        "releaseStatus" -> queue(path("work")).status(given.list("models"))
        "releaseGo" -> given.need("work", "model", "tag", "commit").let { (work, model, tag, commit) -> queue(root.resolve(work)).go(models[model].id, commit, tag) }
        "releasePublish" -> {
            need(token() != null) { "GH_TOKEN is not set" }
            queue(path("work")).run(given.list("models"), order(null, publish = true))
        }
        "releaseAgain" -> given.need("work", "model", "step").let { (work, model, step) -> queue(root.resolve(work)).again(models[model].id, Step.of(step)) }
        "releaseDelta" -> given.need("work", "model").let { (work, model) ->
            val place = root.resolve(work)
            val from = given["from"]?.let(root::resolve) ?: place.resolve("${models[model].id}/before").also { folder ->
                val facts = wave[models[model].id]?.let { ReleaseFacts.of(models[model], it.next, wave) } as? ReleaseFacts.Updates ?: throw Refused("$model gets no release with updates in ${Wave.FILE}")
                offeredBuild(facts, hub(), certificates.of(facts), folder, say)
            }
            queue(place).delta(models[model].id, from)
        }
        "releaseStable" -> given.need("model", "imageVersion", "work", "handover").let { (model, version, work) ->
            val facts = facts(model, version)
            val really = really(facts)
            val place = Files.createDirectories(root.resolve(work))
            works(place, hub()).stable(facts, place, really, say)
            shown(facts, really)
        }
        "trialUpdate" -> given.need("model", "image", "work").let { (model, image, work) -> own(root.resolve(work)).trial(models[model], root.resolve(image), root.resolve(work), ::follows) }
        "trialLive" -> given.need("model", "image", "work").let { (model, image, work) -> own(root.resolve(work)).live(models[model], root.resolve(image), root.resolve(work)) }
        "wayBack" -> given.need("model", "imageVersion", "work").let { (model, over, work) ->
            val trial = TrialVersion.read(over) ?: throw Refused("-PimageVersion names the trial that the projector has now, such as 1.0.12-beta3-trial1, not $over")
            val place = root.resolve(work)
            val facts = ReleaseFacts.trial(models[model], trial)
            val from = given["from"]?.let(root::resolve) ?: place.resolve("before").also { folder ->
                // It is asked for again after each signature, and an image has a gigabyte.
                if (try { OwnUpdates.published(folder, certificates.of(facts)); false } catch (_: Refused) { true }) offeredBuild(facts, hub(), certificates.of(facts), folder, say)
            }
            own(place).back(models[model], trial, from, place)
        }
        "releaseWithdraw" -> given.need("model", "imageVersion", "before").let { (model, version, before) ->
            val facts = facts(model, version)
            val really = really(facts)
            Withdrawal(facts, before.takeIf { it != "-" }?.let(root::resolve), given["first"] == "true", hub(), certificates.of(facts), tags, say).run(really)
            say("Left to do: liveCatalogue once more, because until then the lists name ${facts.version} and the app finds no file. A word to the users. The next beta of ${facts.model.id} gets the next number in ${Wave.FILE}")
            shown(facts, really)
        }
        "liveCatalogue" -> {
            val (work, handover) = given.need("work", "handover")
            val really = given["really"] == "true"
            need(!really || token() != null) { "GH_TOKEN is not set" }
            val changed = lists(Files.createDirectories(root.resolve(work)), root.resolve(handover), token(), really)
            say(if (!changed) "The lists say all of it already" else if (really) "DONE" else "Nothing was changed. -Preally=true does it")
        }
        "releaseOffers" -> offers(red = false)
        "releaseOffersCheck" -> offers(red = true)
        "releaseStage" -> stage()
        "releaseKnown" -> known()
        "signedFiles" -> given.need("model", "imageVersion", "order", "handover", "to").let { (model, version, order, handover, to) -> signedFiles(root.resolve(handover), model, version, root.resolve(order), root.resolve(to)) }
        "releasePrune" -> prune()
        else -> throw Refused("there is no step $task")
    }

    /** Brings the lists of Lumen OS Live to what is out now. False if they say it already. */
    private fun lists(work: Path, handover: Path, token: String?, really: Boolean): Boolean = LiveLists.renew(root, work, token, really, { certificate, folder, serial, names ->
        Signatures(handover, certificates).sign(QuestionKind.CATALOGUE, "live", "$serial", certificate, folder, names)
    }, say)

    /**
     * What users really get now, see [OffersCheck]. If it has to be right ([red]), it is asked again for the minutes of -Pwait: GitHub shows an old copy of a file for a while. Whoever asks
     * without a token may ask GitHub only sixty times in an hour, so there is more time in between.
     */
    private fun offers(red: Boolean) {
        val sources = given.list("sources").map(Source::of).toSet().ifEmpty { Source.entries.toSet() }
        val only = given.list("models").map { models[it].id }.toSet()
        val memory = Files.createDirectories(given["work"]?.let(root::resolve) ?: root.resolve("release/build/offers")).resolve("images.json")
        val until = Instant.now().plus(Duration.ofMinutes(given["wait"]?.let { it.toLongOrNull() ?: throw Refused("-Pwait=$it is no number of minutes") } ?: 0))
        var answers: List<Answer>
        while (true) {
            answers = OffersCheck(root, models, PublicOutside(hub(), hub(repository = LiveLists.REPOSITORY), memory)).answers(sources, only)
            val wrong = answers.count { it.state == State.WRONG }
            val rest = Duration.ofMinutes(if (token() == null) 10 else 2)
            if (!red || wrong == 0 || Instant.now().plus(rest) > until) break
            say("$wrong answers are not right yet, asking again in ${rest.toMinutes()} minutes")
            Thread.sleep(rest)
        }
        val wrong = OffersCheck.lines(answers, State.WRONG)
        val lines = listOf("${answers.size} answers to ${sources.joinToString(" ") { it.word }}: ${State.entries.joinToString(", ") { state -> "${answers.count { it.state == state }} ${state.name.lowercase()}" }}") +
            wrong.map { "wrong: $it" } + OffersCheck.lines(answers, State.LATE).map { "later: $it" }
        lines.forEach(say)
        given["to"]?.let { Files.writeString(root.resolve(it), OffersCheck.table(answers)) }
        given["report"]?.let { file -> Files.writeString(root.resolve(file), lines.joinToString("") { "* $it\n" }) }
        need(!red || wrong.isEmpty()) { "users do not get what is released:\n${wrong.joinToString("\n")}" }
    }

    private fun check() {
        val out = given["tags"]?.let { Files.readString(root.resolve(it)).split(Regex("\\s+")).filter(String::isNotEmpty) }
        val table = WaveCheck(wave, models.all)
        val problems = table.problems(out)
        for (line in table.undecided()) say("no version of a release is built without its decision, write into $line")
        need(problems.isEmpty()) { "${Wave.FILE}:\n${problems.joinToString("\n")}" }
        say("${wave.rows.size} models, ${wave.rows.count { it.decision == null }} of them without a decision")
    }

    /**
     * One stage behind the approval of the owner, see image-plan/ci/release.sh. Its report is for everybody, so it has no reason and no path. The token comes out of a file here, which is on the one
     * computer that publishes, and no stage that publishes nothing reads it.
     */
    private fun stage() {
        val (word, releases, images, handover, commit, report) = given.need("stage", "releases", "images", "handover", "commit", "report")
        val stage = Stage.of(word)
        val lines = mutableListOf<String>()
        try {
            val token = if (stage == Stage.TAKE) null else env["LUMEN_PUBLISH_TOKEN_FILE"]?.let(Path::of)?.takeIf { Files.isRegularFile(it) }?.let { Files.readString(it).trim() } ?: throw Refused("this computer has no LUMEN_PUBLISH_TOKEN_FILE, and nothing goes out")
            val place = root.resolve(releases)
            if (stage == Stage.LIVE_CATALOGUE) {
                val changed = try { lists(Files.createDirectories(place.resolve("catalogue")), root.resolve(handover), token, really = true) } catch (unsigned: Unsigned) { lines += "the lists of Lumen OS Live wait for their signature"; throw unsigned }
                lines += "the lists of Lumen OS Live are ${if (changed) "out" else "right already"}"
            } else {
                val said = Stages(wave, place.resolve(images), commit, { work -> queue(work, hub(token)) }, say).run(stage)
                lines += said.lines
                if (said.waits) throw Unsigned("some models, they are named above")
                need(said.done) { "the stage $word is not done, the reasons are above" }
            }
        } catch (stopped: Exception) {
            if (lines.isEmpty()) lines += "$word stopped, the reason is in the log"
            throw stopped
        } finally { Files.writeString(root.resolve(report), lines.joinToString("") { "* $it\n" }) }
    }
    private operator fun List<String>.component6() = this[5]

    /** The token of a job is that of another repository. If GitHub does not take it, everybody may ask too. */
    private fun known() {
        val file = path("to")
        val table = try { knownReleases(hub(), tags) } catch (failed: HubFailed) { if (token() == null) throw failed; knownReleases(hub(null), tags) }
        Files.writeString(file, table)
        say("${table.lines().size - 2} versions are known")
    }

    private fun prune() {
        val step = Prune(Retention.shelves.associateWith { hub(repository = "${Retention.OWNER}/${it.repository}") }, Retention(tags), say)
        if (given["addresses"] == "true") return step.check()
        val plan = step.plan(given.list("texts").map(root::resolve), given.list("but"))
        val archive = given["archive"] ?: return say("Nothing was deleted. -Parchive=<INDEX.tsv> deletes what is saved there")
        need(token() != null) { "GH_TOKEN is not set" }
        step.delete(plan, Archive(Files.readString(root.resolve(archive))))
        step.check()
    }
}
