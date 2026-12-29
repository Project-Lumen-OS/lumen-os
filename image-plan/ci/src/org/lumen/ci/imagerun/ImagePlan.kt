// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import com.google.gson.Gson
import java.nio.file.Files
import java.nio.file.Path
import org.lumen.ci.releasepick.LiveStarts
import org.lumen.ci.releasepick.ModelStock
import org.lumen.ci.releasepick.StableVersion
import org.lumen.imageplan.Planner
import org.lumen.imageplan.Profile
import org.lumen.imageplan.Registry
import org.lumen.imageplan.approval.Pressed
import org.lumen.imageplan.systemlayer.LayerFact
import org.lumen.imageplan.systemlayer.LayerFacts
import org.lumen.imageplan.systemlayer.LayerRefused
import org.lumen.imageplan.systemlayer.LayerStamps
import org.lumen.models.Beta
import org.lumen.models.Boundary
import org.lumen.models.Model
import org.lumen.models.Verdict

/** The version inside of an image that is made for a look and never for a release. */
internal const val LOCAL = "0.0.0"

/**
 * Two separate answers about the image of one [model]. [unbuildable] says why no image can be made of it, [unpublishable] why an image of it may not
 * be published as a Beta or as a Stable. An empty list is a yes to that question alone. [ways] are the declared ways of delivery.
 */
internal data class Answer(val model: Profile, val unbuildable: List<String>, val unpublishable: Map<Kind, List<String>>, val ways: Set<Way>) {
    fun against(kind: Kind) = unbuildable + unpublishable[kind].orEmpty()
    fun reasons(kind: Kind) = against(kind).distinct().joinToString(", ")
}

/** The image has the updater, and the model a way to install what it brings. */
private val Profile.updates get() = routes.engine != "none" && "LumenUpdater" in apps.build

/**
 * The ways that are open for the image of a model: those of any of its stocks. Which stock Lumen Live shows and which one the installer takes is asked there, by the same two lists of the model.
 */
internal fun waysOf(starts: LiveStarts, profile: Profile): Set<Way> = profile.versions.flatMap { waysOf(starts, profile, it) }.toSet()

/**
 * The ways that are open on one [stock] of a model. A start of Lumen Live writes nothing for good and asks its `starts` alone. An update does, and whoever takes one
 * has installed Lumen OS out of a trial, so it asks `install` too.
 */
internal fun waysOf(starts: LiveStarts, profile: Profile, stock: String): Set<Way> = buildSet {
    if (profile.boundary == Boundary.HOLD) return@buildSet
    val start = starts.open(profile, stock)
    val lasting = start && profile.verdict(stock) == Verdict.LIVE
    if (lasting && profile.boundary == Boundary.DECLARATION_ONLY && profile.updates) add(Way.OTA)
    if (start) add(Way.LIVE)
}

/** What a plan knows of the images of a model: their [base], and their [uuid] if the model has it in full, as for ext4. An EROFS image has a text with words. */
internal data class Recipe(val base: String, val uuid: String? = null)

/** The [Recipe] of every model that gets an image. Whether the rest of its layer is right is asked when the image is made. */
internal fun recipesOf(registry: Registry): Map<String, Recipe> = registry.models().associate { model ->
    val facts = try { LayerFacts.of(model) } catch (refused: LayerRefused) { refuse(refused.where) }
    model.id to Recipe(facts[LayerFact.BASE] ?: refuse("${model.id} has no base in [${Model.IMAGE}]"), LayerStamps.of(model.id, facts).fixed)
}

/** The table of the next releases, from the root of the checkout. */
internal const val WAVE = "tools/release/wave.tsv"

/** What that table says about a model: the [way] of its next release, and whether a person has [held] it back with the word open. */
internal data class NextOut(val way: Way, val held: Boolean = false)

/** The rows of the table [file] by their models. The class Wave of the project release reads all of it, and refuses what is wrong there. */
internal fun waveOf(file: Path): Map<String, NextOut> = Files.readAllLines(file).filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.split('\t') }
    .associate { cells -> cells[0] to NextOut(Way.entries.singleOrNull { it.word == cells.getOrNull(4) } ?: refuse("$WAVE has a damaged row of ${cells[0]}"), held = cells.getOrNull(6) == "open") }

/** [recipes] and [starts] are said by the models, and [wave] is the table [WAVE], all parts of the reviewed sources. */
internal class Rules(val planner: Planner, val recipes: Map<String, Recipe>, val starts: LiveStarts, val wave: Map<String, NextOut> = emptyMap()) {
    private val betas = planner.registry.betas()

    fun answer(profile: Profile, form: ImageForm, inputs: ImageInputs, releases: List<KnownRelease>): Answer {
        val ways = waysOf(starts, profile)
        val unbuildable = unbuildable(profile, inputs)
        // An image says inside which release it is. Neutral inputs have a version too, but it means nothing.
        val known = !inputs.rehearsal && unbuildable.isEmpty()
        val inside = if (known && form.kind != Kind.TRIAL) inputs.version(profile.id) else null
        // Like a version, the word of a person about the next release means nothing for neutral files.
        val never = never(profile, form, ways) + listOfNotNull("held back with the word open in $WAVE".takeIf { !inputs.rehearsal && wave[profile.id]?.held == true })
        // Nobody decides about a trial, and it goes nowhere. It only needs a version that it can try.
        val trial = if (!known || form.kind != Kind.TRIAL) emptyList() else try { inputs.version(profile.id); emptyList() } catch (refused: ImageRefused) { listOf(refused.message.orEmpty().removePrefix("BLOCKED: ")) }
        return Answer(profile, unbuildable, mapOf(Kind.TRIAL to trial, Kind.BETA to never + beta(profile, form, inside, releases, open = never.isEmpty()), Kind.STABLE to never + stable(profile, form, inside, releases)),
            form.delivery?.let { ways.intersect(setOf(it)) } ?: ways)
    }

    private val Profile.held get() = boundary == Boundary.HOLD || beta == Beta.HOLD

    private fun unbuildable(profile: Profile, inputs: ImageInputs): List<String> {
        val facts = inputs.models[profile.id]
        return listOfNotNull(when {
            profile.held -> "on hold"
            // The neutral ones of a rehearsal stand for models whose recipe may not be there yet.
            profile.id !in recipes && !(inputs.rehearsal && facts != null) -> "no recipe of its system layer in the sources"
            facts == null -> "no inputs of this model here"
            else -> null
        })
    }

    /** What speaks against every release of the model, whatever its version is. */
    private fun never(profile: Profile, form: ImageForm, ways: Set<Way>): List<String> {
        val denied = "never published".takeIf { profile.beta == Beta.DENY_BETA }
        if (profile.held) return listOfNotNull("on hold", denied)
        val closed = profile.versions.firstNotNullOfOrNull { starts.closed(profile, it) }
        val live = profile.boundary == Boundary.LIVE_ONLY || profile.routes.flow == "live"
        val asked = form.delivery?.takeIf { ways.isNotEmpty() }
        // Nothing but that table decides how a release goes out, so another word in the form would be a promise that nobody keeps.
        val way = wave[profile.id]?.way?.takeIf { asked in ways && it != asked }
        return listOfNotNull(denied,
            "${if (live) "only for Lumen Live" else "no way of delivery"}, and $closed".takeIf { ways.isEmpty() && denied == null },
            asked?.takeIf { it !in ways }?.let { "delivery ${it.word} is not open for this model, only ${ways.joinToString(" ") { way -> way.word }}" + if (it == Way.LIVE) ", and $closed" else "" },
            way?.let { "$WAVE gives it out as ${it.word}, not ${asked!!.word}: change its row, or leave delivery on as_allowed" })
    }

    private fun beta(profile: Profile, form: ImageForm, inside: String?, releases: List<KnownRelease>, open: Boolean): List<String> {
        val asked = form.version.takeIf { form.kind == Kind.BETA }
        val fits = inside == null || BetaName.read(inside)?.within.let { it != null && it == (asked ?: it) }
        return listOfNotNull("outside of the betas".takeIf { open && profile.id !in betas }, other(inside, asked?.let { "a beta of $it" } ?: "a beta").takeIf { !fits }) + channel(profile, form, Kind.BETA, inside, releases)
    }

    private fun stable(profile: Profile, form: ImageForm, inside: String?, releases: List<KnownRelease>): List<String> {
        val asked = form.version.takeIf { form.kind == Kind.STABLE }
        val fits = inside == null || if (asked != null) inside == "$asked" else inside != LOCAL && StableVersion.parse(inside) != null
        return listOfNotNull(other(inside, "${asked ?: "a stable"}").takeIf { !fits }) + channel(profile, form, Kind.STABLE, inside, releases)
    }

    private fun other(inside: String?, wanted: String) = "its model.toml gives the image the version $inside, not $wanted"
    private fun channel(profile: Profile, form: ImageForm, kind: Kind, inside: String?, releases: List<KnownRelease>) =
        channelReasons(releases, profile, kind, form.version.takeIf { form.kind == kind }, inside.takeIf { form.kind == kind && it != LOCAL })
}

/** What the plan of one start says about one image. [made] is what [NeutralInputs.made] gave on the runner of the plan. */
internal data class PlannedImage(val model: String, val abi: String, val base: String, val container: String, val ways: Set<Way>, val beta: String, val stable: String, val made: Map<String, String>) {
    /** How long one image takes, measured on 26 December 2026 with all 33 of them. It follows from the size of the base, and ext4 is packed more slowly. Only the order and the size of the jobs hang on it. */
    val seconds: Int get() = if (container == "ext4") 125 else if (abi == "arm64") 95 else 75
}

/**
 * The plan of one start. Every later job reads this file and compares its SHA-256 with the output of the plan job, so all of them
 * work for the same form, sources and models. [releases] is the SHA-256 of the list of known releases that the answers rest on. [approval] is the run of the public button that has started this one.
 * [words] and [delivery] are those of the form: a stage compares them with what the owner has pressed for.
 */
internal class ImagePlan(val run: Run, val kind: Kind, val version: String, val rehearsal: Boolean, val slots: Int, val releases: String, val images: List<PlannedImage>, val left: Map<String, String>, val approval: Long? = null,
                         val words: Set<String> = emptySet(), val delivery: String = AS_ALLOWED) {
    val abis get() = images.map { it.abi }.distinct().sorted()
    /** The form as the title of a run of the button would have it. */
    val form get() = Pressed(kind.name.lowercase(), words, delivery, version)

    val table: Table get() = Table(KIND, run.rows + listOf(listOf("approval", approval?.toString() ?: LATER), listOf("kind", kind.name), listOf("version", version),
        listOf("form", words.joinToString(" "), delivery), listOf("origin", if (rehearsal) NeutralInputs.MARK else "RUNNER"), listOf("slots", "$slots"), listOf("releases", releases)) +
        images.map { listOf("image", it.model, it.abi, it.base, it.container, it.ways.sorted().joinToString(",").ifEmpty { "-" }, it.beta, it.stable) } +
        images.flatMap { image -> image.made.map { (name, value) -> listOf("made", image.model, name, value) } } +
        left.map { (model, reason) -> listOf("left", model, reason) })

    /** What the later jobs get: the digest of this plan, how many jobs with images may run at a time, and which images each of them makes. */
    fun outputs(sha256: String): Map<String, String> {
        val rows = batches().mapIndexed { i, batch -> mapOf("batch" to "${i + 1}", "models" to batch.joinToString(" ") { it.model }) }
        return linkedMapOf("plan" to sha256, "slots" to "$slots", "images" to Gson().toJson(mapOf("include" to rows)))
    }

    /**
     * The images of each job. What a job does before its first image, from the sources to the tree of the base, takes as long as an image, so it makes about [MOST] of them. There is a job for each
     * place of a computer, and more of them for many images: then a slow computer takes one less, and one that goes away has little to give back. Images of one version and one base stand together, because
     * one call of Gradle makes them out of one tree. All jobs take about as long as each other, and the longest one is the first.
     */
    fun batches(): List<List<PlannedImage>> {
        val count = maxOf(minOf(slots, images.size), (images.size + MOST - 1) / MOST)
        val total = images.sumOf { it.seconds }
        var before = 0
        return images.sortedWith(compareBy({ it.made["version"] }, { it.base }, { it.model })).groupBy { image -> ((2 * before + image.seconds) * count / (2 * total)).also { before += image.seconds } }
            .values.sortedByDescending { batch -> batch.sumOf { it.seconds } }
    }

    companion object {
        const val KIND = "imageplan-v4"
        /** With four of them a job is over in some minutes also on a computer that makes one image after the other on its disk. */
        const val MOST = 4
        private val WORD = Regex("[a-z0-9]{1,20}")

        fun read(file: Path, sha256: String?): ImagePlan {
            val seen = look(file)
            need(sha256 != null && seen.sha256 == sha256, "the plan is not the one of the plan job")
            val table = Table.read(KIND, file)
            val run = Run(table.one("run"), table.one("number").toLong(), 1, table.one("revision"))
            val made = table.all("made", 3).groupBy({ it[0] }) { it[1] to it[2] }
            val (words, delivery) = table.all("form", 2).single()
            return ImagePlan(run, Kind.valueOf(table.one("kind")), table.one("version"), table.one("origin") == NeutralInputs.MARK, table.one("slots").toInt(), table.one("releases"),
                table.all("image", 7).map { v ->
                    // These words go on into names of files and into the matrix of the workflow.
                    need(v[0].matches(MODEL) && v[1].matches(WORD) && v[2].matches(NeutralInputs.BASE) && v[3] in setOf("erofs", "ext4"), "the plan has a damaged image")
                    PlannedImage(v[0], v[1], v[2], v[3], if (v[4] == "-") emptySet() else v[4].split(',').map(Way::valueOf).toSet(), v[5], v[6],
                        made[v[0]]?.toMap() ?: refuse("the plan does not say what ${v[0]} is made of"))
                }, table.all("left", 2).associate { it[0] to it[1] }, table.one("approval").takeIf { it != LATER }?.let { it.toLongOrNull() ?: refuse("the plan has a damaged row approval") },
                Pressed.words(words), delivery)
        }
    }
}

/**
 * The models of the [form] that get an image, and those that are left out. A model that was named is never left out: the form is refused with the reasons. Of a family, a brand or all only the
 * supported models are taken, as these words say. The button asks this before it waits for anything, and the plan asks it again.
 */
internal fun chosen(rules: Rules, form: ImageForm, inputs: ImageInputs): Pair<List<Answer>, List<Answer>> {
    need(form.images == null, "images names some that are made already, so nothing is left to make")
    val releases = inputs.releases(rules.planner.registry, form.kind)
    val (open, closed) = form.declared(rules.planner.registry).map { rules.answer(it, form, inputs, releases) }.partition { it.against(form.kind).isEmpty() }
    need(open.isNotEmpty() && closed.none { form.named(it.model.id) }, "refused as ${form.kind.name.lowercase()}: ${closed.take(8).joinToString("; ") { "${it.model.id}: ${it.reasons(form.kind)}" }}${if (closed.size > 8) "; and ${closed.size - 8} more" else ""}")
    return open to closed
}

/** From the form to the plan. Every model that is left out is written down with its reason. */
internal fun planImages(rules: Rules, form: ImageForm, given: ImageInputs, run: Run): ImagePlan {
    val inputs = given.of(form.kind, form.trial)
    val (open, closed) = chosen(rules, form, inputs)
    for (one in open) {
        // An empty pool, one job: what does not fit here fits never, and is said before the first job starts.
        val refused = inputs.pool.map { it.refuses(IMAGE_DEMAND) }
        need(null in refused, "no runner of the pool can hold ${one.model.id}: ${refused.filterNotNull().distinct().sorted().joinToString(", ")}")
    }
    fun said(answer: Answer, kind: Kind) = if (answer.unbuildable.isEmpty() && answer.unpublishable.getValue(kind).isEmpty()) "yes" else "no: " + answer.unpublishable.getValue(kind).joinToString(", ")
    return ImagePlan(run, form.kind, form.version?.toString() ?: if (form.kind == Kind.TRIAL) "trial${form.trial}" else "auto", inputs.rehearsal, maxOf(1, inputs.slots), inputs.releasesSha256, open.map {
        PlannedImage(it.model.id, it.model.capabilities.abi.system, inputs.models.getValue(it.model.id).base, it.model.capabilities.fs, if (form.kind.goesOut) it.ways else emptySet(),
            said(it, Kind.BETA), said(it, Kind.STABLE), inputs.made(it.model.id))
    }, closed.associate { it.model.id to it.reasons(form.kind) }, form.approval, form.words, form.way)
}
