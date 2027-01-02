// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.function.BiFunction
import org.lumen.ci.imagerun.StoreMade
import org.lumen.imageplan.Registry
import org.lumen.imageplan.approval.StorePress
import org.lumen.imageplan.storelist.StoreUnread
import org.lumen.models.Model
import org.lumen.models.Models
import org.lumen.models.ReleaseVersion
import org.lumen.models.TrialVersion
import org.lumen.release.Certificate
import org.lumen.release.Certificates
import org.lumen.release.Git
import org.lumen.release.Guides
import org.lumen.release.NextRelease
import org.lumen.release.REPOSITORY
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.ReleaseTags
import org.lumen.release.Waits
import org.lumen.release.Wave
import org.lumen.release.catalogue.LiveLists
import org.lumen.release.need
import org.lumen.release.notes.Changes
import org.lumen.release.notes.News
import org.lumen.release.notes.Notes
import org.lumen.release.offers.OffersStep
import org.lumen.release.ota.OwnUpdates
import org.lumen.release.store.ModulesBuild
import org.lumen.release.store.ModulesSource
import org.lumen.release.store.StoreAfter
import org.lumen.release.store.StoreAsk
import org.lumen.release.store.StoreBuild
import org.lumen.release.store.StoreCodes
import org.lumen.release.store.StoreCore
import org.lumen.release.store.StoreDesk
import org.lumen.release.store.StoreForm
import org.lumen.release.store.StoreOffers
import org.lumen.release.store.StoreReaders
import org.lumen.release.store.StoreReport
import org.lumen.release.store.StoreStage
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
    /** The name of the task and its properties -> why it has stopped. With `waits=<file>` this file is there afterwards if only signatures are missing: the name and the SHA-256 of each question. */
    override fun apply(root: File, words: List<String>): List<String> {
        val given = Given(words.first(), words.drop(1))
        val place = root.toPath()
        val waits = given["waits"]?.let(place::resolve)?.also(Files::deleteIfExists)
        return try {
            Release(place, given, System.getenv(), ::println).run(words.first())
            emptyList()
        } catch (stopped: Exception) {
            if (stopped is Unsigned) waits?.let { Files.writeString(it, stopped.questions.entries.joinToString("") { (name, sha256) -> "$name\t$sha256\n" }) }
            listOf(when (stopped) {
                is Unsigned -> "waits for ${stopped.message}. Start signer.jar on the computer with the keys, and then this task again"
                is Waits -> "waits for ${stopped.message}"
                is Refused, is HubFailed, is StoreUnread, is IllegalArgumentException -> "${stopped.message}"
                is IOException -> "$stopped"
                else -> throw stopped
            })
        }
    }
}

/** One that brings the lists of Lumen OS Live to what is out, see [LiveLists.renew]. */
internal typealias Renew = (root: Path, work: Path, token: String?, really: Boolean, only: Collection<String>?, gone: Collection<String>, sign: (Certificate, Path, Long, List<String>) -> Unit, say: (String) -> Unit) -> Boolean

/**
 * One of the steps on the checkout [root]. A test has a [renew] of its own, because the lists that are out lie on GitHub, does something in the [rest] between two looks for a signature, and plays the [github] with
 * a repository, a token, and whether that is only good for asking.
 */
internal class Release(private val root: Path, private val given: Given, private val env: Map<String, String>, private val say: (String) -> Unit, private val renew: Renew = LiveLists.Companion::renew, private val rest: (Long) -> Unit = { Thread.sleep(it * 1000) },
    private val github: (String, String?, Boolean) -> GitHub = { repository, token, asksOnly -> GitHub(repository, token, asksOnly = asksOnly) }) {
    private val models by lazy { Models.of(root) }
    private val wave by lazy { Wave.read(Files.readString(root.resolve(Wave.FILE))) }
    private val tags by lazy { ReleaseTags(models.all) }
    private val certificates by lazy { Certificates(root, models.all) }
    /** The scripts of the workflows name the press and the seconds that are left. Whoever starts a step by hand names none, and hears at once what it waits for. */
    private val patience by lazy { Patience(given["approval"]?.toLongOrNull(), given["patience"]?.toLongOrNull() ?: 0, rest = rest, say = say) }

    private fun path(name: String) = root.resolve(given.need(name).single())
    private fun token() = env["GH_TOKEN"]?.takeIf { it.isNotBlank() }
    private fun hub(token: String? = token(), repository: String = REPOSITORY, asksOnly: Boolean = false) = github(repository, token, asksOnly)
    /** For the steps of Lumen Store, whose modules lie in a repository of their own. -PlumenModules is a checkout of it, for a rehearsal without GitHub. */
    private fun desk(hub: GitHub = hub()) = StoreDesk(root, models, env, hub, ModulesSource(hub(repository = ModulesSource.REPOSITORY), given["lumenModules"]?.let(root::resolve)), say)
    private fun facts(model: String, version: String): ReleaseFacts = ReleaseFacts.of(models[model], ReleaseVersion.read(version) ?: throw Refused("$version is no version of a release"), wave)
    private fun handover(work: Path): Path = (given["handover"] ?: env["LUMEN_HANDOVER"]?.takeIf { it.isNotBlank() })?.let(root::resolve) ?: work.resolve("handover")

    private fun works(work: Path, hub: GitHub) = Works(root, models, wave, certificates, hub, Signatures(handover(work), certificates, patience))
    private fun own(work: Path) = OwnUpdates(root, models, certificates, Signatures(handover(work), certificates), say)
    /** A trial tries the version that comes next, or the projector would pass over the ones between them. A version that was taken back keeps its number. */
    private fun follows(model: Model, next: ReleaseVersion) {
        val last = hub().let { github -> tags.line(model, github.tags() + github.releases().filter { !it.draft }.map { it.tag }) }.firstOrNull()?.version
        need(WaveCheck.follows(last, next)) { "$next does not follow ${last ?: "nothing"}, the newest version of ${model.id} on GitHub" }
    }
    private fun queue(work: Path, hub: GitHub = hub()) = Queue(wave, { ReleaseFacts.of(models[it.model], it.next, wave) }, work, works(work, hub), say)
    private fun order(images: Path?, publish: Boolean) = Queue.Order(images, publish, given["until"]?.let(Step::of) ?: Step.entries.last(), ((given["freeGib"]?.toDoubleOrNull() ?: 15.0) * (1L shl 30)).toLong())
    /** The file [name] as it was at [commit]. What a release has told stands in the files of its own commit, and not in those of today. */
    private fun then(commit: String, name: String): String = Git(root).file(commit, name) ?: throw Refused("this clone does not have $name of $commit, get the whole history with git fetch --unshallow")
    private fun waves(hub: GitHub = hub()) = Waves(hub, models, Guides.of(root), ::then, say)
    /** What is left to do for the page of a wave. By then the releases are right without it, so whatever goes wrong here is said and stops nothing. */
    private fun <T> page(act: () -> T): T? = try { act() } catch (failed: Exception) { say("the page of the wave: $failed"); null }
    /** Such a step only shows what it would do, until somebody types the [tag] of the release once more. */
    private fun really(tag: String): Boolean = given["really"].let { word ->
        need(word == null || word == tag) { "-Preally=$word, and this is $tag" }
        need(word == null || token() != null) { "GH_TOKEN is not set" }
        word != null
    }
    private fun shown(tag: String, really: Boolean) = say(if (really) "DONE $tag" else "Nothing was changed. -Preally=$tag does it")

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
            val really = really(facts.tag)
            val place = Files.createDirectories(root.resolve(work))
            works(place, hub()).stable(facts, place, really, say)
            shown(facts.tag, really)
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
            val really = really(facts.tag)
            Withdrawal(facts, before.takeIf { it != "-" }?.let(root::resolve), given["first"] == "true", hub(), certificates.of(facts), tags, say).run(really)
            say("Left to do: liveCatalogue once more, because until then the lists name ${facts.version} and the app finds no file. A word to the users. The next beta of ${facts.model.id} gets the next number in ${Wave.FILE}")
            page { waves().without(facts.tag, really) } ?: say("The page of the wave still names ${facts.tag}. The same task once more makes it anew")
            shown(facts.tag, really)
        }
        "wavePage" -> {
            given.need("models")
            val waves = waves()
            val (press, plan) = waves.newest(given.list("models"))
            say(plan.text!!)
            val really = really(plan.tag)
            if (really) say("ok   ${waves.put(press)}")
            shown(plan.tag, really)
        }
        "liveCatalogue" -> {
            val (work, handover) = given.need("work", "handover")
            val really = given["really"] == "true"
            need(!really || token() != null) { "GH_TOKEN is not set" }
            val only = given.list("models").ifEmpty { null }?.map { models[it].id }
            val changed = lists(Files.createDirectories(root.resolve(work)), root.resolve(handover), token(), really, only, given.list("gone"))
            say(if (!changed) "The lists say all of it already" else if (really) "DONE" else "Nothing was changed. -Preally=true does it")
        }
        "releaseOffers", "releaseOffersCheck" -> OffersStep(root, models, given, token() != null, { hub(repository = it) }, { StoreOffers(desk()) }, say).run(red = task == "releaseOffersCheck")
        "releaseStage" -> stage()
        "releaseKnown" -> known()
        "releaseNext" -> next()
        "releaseAfter" -> after()
        "storeAsk" -> StoreAsk(desk()).ask()
        "storePlan" -> StoreAsk(desk()).plan()
        "storeCore" -> StoreCore(desk(), root.resolve(given.need("packages").single())).record()
        "storeBuild" -> given.need("packages", "sdk").let { (packages, sdk) -> StoreBuild(desk(), ModulesBuild(root.resolve("release/build/lumen-modules"), given["gradle"]?.let(Path::of), sdk, say), root.resolve(packages)).build() }
        "storeAfter" -> StoreAfter(desk()).run()
        "releaseReport" -> given.need("kind", "ends", "to").let { (kind, ends, to) -> if (kind == StoreForm.KIND) StoreReport(desk()).write(given["store"].orEmpty(), given["storeVersion"] ?: StorePress.AUTO, given.list("models"), ends, Files.createDirectories(root.resolve(to))) else RunReport(models, wave, Notes.of(root, models, wave)) { press -> page { waves().of(press) } }.write(kind, given["word"], given.list("models"), ends, Files.createDirectories(root.resolve(to))) }
        "signedFiles" -> given.need("imageVersion", "order", "handover", "to").let { (version, order, handover, to) ->
            val waits = signedFiles(root.resolve(handover), given.list("models").ifEmpty { given.need("model") }, version, root.resolve(order), root.resolve(to), patience)
            // For signed.sh: one file for each model that waits, with its question.
            given["waiting"]?.let { folder -> for ((model, question) in waits) Files.writeString(Files.createDirectories(root.resolve(folder)).resolve(model), "${question.first}\t${question.second}\n") }
            if (waits.isNotEmpty()) throw Unsigned(waits.keys.joinToString(" "))
        }
        "releasePrune" -> prune()
        else -> throw Refused("there is no step $task")
    }

    /** Brings the lists of Lumen OS Live to what is out now, with [only] for these models alone, and without the projectors in [gone] if nothing is out for them. False if they say it already. */
    private fun lists(work: Path, handover: Path, token: String?, really: Boolean, only: Collection<String>? = null, gone: Collection<String> = emptyList()): Boolean = Signatures(handover, certificates, patience).run {
        // A list is made of what is out. Behind a wait for its signature that is asked again, or the list would name a release that somebody has taken back meanwhile.
        patiently { renew(root, work, token, really, only, gone, { certificate, folder, serial, names -> sign(QuestionKind.CATALOGUE, "live", "$serial", certificate, folder, names) }, say) }
    }

    private fun check() {
        val out = given["tags"]?.let { Files.readString(root.resolve(it)).split(Regex("\\s+")).filter(String::isNotEmpty) }
        val table = WaveCheck(wave, models.all)
        val problems = table.problems(out)
        for (line in table.undecided()) say("no version of a release is built without its decision, write into $line")
        need(problems.isEmpty()) { "${Wave.FILE}:\n${problems.joinToString("\n")}" }
        say("${wave.rows.size} models, ${wave.rows.count { it.decision == null }} of them held back")
    }

    /**
     * One stage behind the press of the owner, see image-plan/ci/release.sh. Its report is for everybody, so it has no reason and no path. The token comes out of a file here, which is on the one
     * computer that publishes, and no stage that publishes nothing reads it.
     */
    private fun stage() {
        val (word, releases, images, handover, commit, report) = given.need("stage", "releases", "images", "handover", "commit", "report")
        val stage = Stage.of(word)
        val lines = mutableListOf<String>()
        try {
            // `take` writes nothing out there. Without any token GitHub answers an address sixty questions an hour, and all computers of the project share one. That of the job can only read.
            val token = if (stage == Stage.TAKE) env["LUMEN_ASK_TOKEN"]?.takeIf { it.isNotBlank() } else env["LUMEN_PUBLISH_TOKEN_FILE"]?.let(Path::of)?.takeIf { Files.isRegularFile(it) }?.let { Files.readString(it).trim() } ?: throw Refused("this computer has no LUMEN_PUBLISH_TOKEN_FILE, and nothing goes out")
            val github = hub(token, asksOnly = stage == Stage.TAKE)
            val place = root.resolve(releases)
            val store = place.resolve(images).resolve(StoreMade.PLACE)
            if (StoreStage.isOne(place.resolve(images))) {
                val desk = desk(github)
                val step = StoreStage(desk, store, root.resolve(handover), patience) { set -> StoreReaders(Git(root), Git(Path.of(given.need("programs").single())), Files.createDirectories(store.resolve("readers")), desk.certificate.sha256).wrong(set) }
                lines += try { when (stage) { Stage.TAKE -> step.take(); Stage.RELEASE -> step.release(); else -> throw Refused("a press for the Store has no stage $word") } } catch (unsigned: Unsigned) { lines += "${unsigned.message?.substringAfter(": ")} wait for their signature"; throw unsigned }
            } else if (stage == Stage.LIVE_CATALOGUE) {
                // The owner has pressed for these models. What is out for another one may wait for his word, so its row stays as it is.
                val pressed = Stages.versions(place.resolve(images))
                val changed = try { lists(Files.createDirectories(place.resolve("catalogue")), root.resolve(handover), token, really = true, only = pressed.keys.map { models[it].id }) } catch (unsigned: Unsigned) { lines += "the lists of Lumen OS Live wait for their signature"; throw unsigned }
                lines += "the lists of Lumen OS Live are ${if (changed) "out" else "right already"}"
                lines += page { waves(github).put(pressed.map { (model, version) -> facts(model, version).tag }) }?.let { "the page of the wave: $it" } ?: "the page of the wave could not be written, the reason is in the log. Everything else is out, and `wavePage` writes it"
                // The last stage. A `take` that was started again for images that are out has copied them once more.
                place.resolve(images).resolve("images").toFile().deleteRecursively()
            } else {
                val said = Stages(wave, place.resolve(images), commit, { work -> queue(work, github) }, say).run(stage)
                lines += said.lines
                if (said.waits) throw Unsigned("some models, they are named above", said.questions)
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
        val (hub, table) = try { hub().let { it to knownReleases(it, tags) } } catch (failed: HubFailed) { if (token() == null) throw failed; hub(null).let { it to knownReleases(it, tags) } }
        Files.writeString(file, table)
        say("${table.lines().size - 2} versions are known")
        val desk = desk(hub)
        StoreCodes(desk).ask()
        desk.asked(News(Registry.load(root.resolve("image-plan")), models, Guides.of(root), Git(root)::file)::check)
    }

    private fun nextWave() = hub().let { hub -> NextWave(wave, models, Registry.load(root.resolve("image-plan")), hub.releases(), hub.tags()) }
    /** The table, and the files of the models that may now be built with another version: both say the same word about it. */
    private fun write(rows: List<NextRelease>) {
        val file = root.resolve(Wave.FILE)
        Files.writeString(file, NextWave.text(Files.readString(file), rows))
        for (row in rows.filter { it.decision != null && it !== wave[it.model] }) root.resolve("devices/${row.model}/model.toml").let { model -> Files.writeString(model, NextWave.allowed(Files.readString(model), row)) }
        NextWave.changed(wave, rows).ifEmpty { listOf("the table says all of it already") }.forEach(say)
    }

    private fun next() {
        val table = nextWave()
        val rows = table.rows()
        write(given["decision"]?.let { table.decided(rows, it, given.list("models")) } ?: rows)
    }

    /** Only what is out moves on, so after half a wave the other half stays, with what is new for it. */
    private fun after() {
        val rows = nextWave().rows()
        if (rows.zip(wave.rows).all { (new, old) -> new === old }) return say("Nothing of the table is out yet")
        val changes = Changes(root)
        val source = root.resolve(Notes.FILE)
        val commits = hub().commits()
        val written = HashMap<String, Set<String>>()
        val released = rows.filter { it.last != null }.associate { row ->
            val tag = "${models[row.model].slugs.first()}-${row.last}"
            val commit = commits[tag] ?: throw Refused("GitHub has no tag $tag")
            row.model to written.getOrPut(commit) { Notes.ids(then(commit, Notes.FILE)) }
        }
        val told = Notes.of(root, models, wave).told(Files.readString(source), changes.names.toSet(), rows, released)
        changes.fold(told.files)
        Files.writeString(source, told.source)
        write(rows)
        say("${told.files.size} files of ${Changes.FOLDER} are in ${Changes.NEXT} now, ${changes.names.size - told.files.size} stay")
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
