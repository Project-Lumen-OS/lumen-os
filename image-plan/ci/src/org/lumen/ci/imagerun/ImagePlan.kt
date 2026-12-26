// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import com.google.gson.Gson
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.time.Instant
import org.lumen.ci.pool.Job
import org.lumen.ci.pool.Mode
import org.lumen.ci.pool.Origin
import org.lumen.ci.pool.PoolInventory
import org.lumen.ci.pool.PoolPlanner
import org.lumen.ci.pool.Snapshot
import org.lumen.ci.releasepick.LiveStarts
import org.lumen.ci.releasepick.ModelStock
import org.lumen.ci.releasepick.StableVersion
import org.lumen.imageplan.Planner
import org.lumen.imageplan.Profile
import org.lumen.imageplan.Request
import org.lumen.imageplan.betaCandidates
import org.lumen.imageplan.systemlayer.LAYER_FORMAT
import org.lumen.imageplan.systemlayer.LayerFact
import org.lumen.imageplan.systemlayer.LayerFacts
import org.lumen.imageplan.systemlayer.LayerStamps
import org.lumen.models.Beta
import org.lumen.models.Boundary
import org.lumen.models.Verdict

/** The version inside of an image that is made for a look and never for a release. */
internal const val LOCAL = "0.0.0"

/**
 * Two separate answers about the image of one [model]. [unbuildable] says why no image can be made of it, [unpublishable] why an image of it may not
 * be published as a Beta or as a Stable. An empty list is a yes to that question alone. [ways] are the declared ways of delivery.
 */
internal data class Answer(val model: Profile, val unbuildable: List<String>, val unpublishable: Map<Kind, List<String>>, val ways: Set<Way>) {
    fun against(kind: Kind) = unbuildable + unpublishable[kind].orEmpty()
}

/** The image has the updater, and the model a way to install what it brings. */
private val Profile.updates get() = routes.engine != "none" && "LumenUpdater" in apps.build

/**
 * The ways that are open for the image of a model: those of any of its stocks. Which stock Lumen Live shows and which one the installer takes is asked there, by the same two tables.
 */
internal fun waysOf(planner: Planner, starts: LiveStarts, profile: Profile): Set<Way> = profile.versions.flatMap { waysOf(planner, starts, profile, it) }.toSet()

/**
 * The ways that are open on one [stock] of a model. A start of Lumen Live writes nothing for good and asks live-starts.tsv alone. An update does, and whoever takes one
 * has installed Lumen OS out of a trial, so it asks revisions.tsv too.
 */
internal fun waysOf(planner: Planner, starts: LiveStarts, profile: Profile, stock: String): Set<Way> = buildSet {
    if (profile.boundary == Boundary.HOLD) return@buildSet
    val start = starts.open(ModelStock(profile.id, stock))
    val lasting = start && planner.policy.review(profile, profile.id, stock) == Verdict.LIVE
    if (lasting && profile.boundary == Boundary.DECLARATION_ONLY && profile.updates) add(Way.OTA)
    if (start) add(Way.LIVE)
}

/** What a plan knows from the tables of a model: the [base] of its images, and the rule for their time and UUID, null if it has none. */
internal data class Recipe(val base: String, val stamps: LayerStamps? = null) {
    /** The UUID of its images if the rows have it in full, as for ext4. An EROFS image has a text with words. */
    val uuid: String? get() = stamps?.fixed
}

/**
 * Each model with a recipe of its system layer. From layer/models.tsv, whose rows are described in layer/FORMAT.md.
 * Whether the tables are right is asked when an image is made.
 */
internal fun recipesOf(layer: Path): Map<String, Recipe> {
    val file = layer.resolve("models.tsv")
    need(Files.isRegularFile(file, NOFOLLOW_LINKS), "no models.tsv of the system layer")
    val text = Files.readString(file)
    need(text.lines().take(2) == listOf("${LayerFacts.KIND}\t$LAYER_FORMAT", LayerFacts.header.joinToString("\t")), "models.tsv has another format than $LAYER_FORMAT")
    val facts = LayerFacts.read(LayerFacts.rows(text)) { _, model, key, _ -> refuse("models.tsv has a damaged row of ${listOfNotNull(model, key).joinToString(" ")}") }
    return facts.mapValues { (model, own) ->
        need(own[LayerFact.RECIPE] != null && own[LayerFact.BASE] != null, "models.tsv has no recipe or no base of $model")
        Recipe(own[LayerFact.BASE]!!, LayerStamps.of(model, own))
    }
}

/** The table of the next releases, from the root of the checkout. */
internal const val WAVE = "tools/release/wave.tsv"

/** How each model of the table [file] goes out. The class Wave of the project release reads all of it, and refuses what is wrong there. */
internal fun waveOf(file: Path): Map<String, Way> = Files.readAllLines(file).filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.split('\t') }
    .associate { cells -> cells[0] to (Way.entries.singleOrNull { it.name.lowercase() == cells.getOrNull(4) } ?: refuse("$WAVE has a damaged row of ${cells[0]}")) }

/** [recipes] are the models of the layer tables, [admitted] those of stable-admitted.tsv, [starts] the stocks of live-starts.tsv and [wave] the ways of [WAVE], all parts of the reviewed sources. */
internal class Rules(val planner: Planner, val recipes: Map<String, Recipe>, val admitted: Set<String>, val starts: LiveStarts, val wave: Map<String, Way> = emptyMap()) {
    private val betas = planner.registry.betaCandidates(Request.ALL, "")

    fun answer(profile: Profile, form: ImageForm, inputs: ImageInputs, releases: List<KnownRelease>): Answer {
        val id = profile.id
        val ways = waysOf(planner, starts, profile)
        val held = profile.boundary == Boundary.HOLD || profile.beta == Beta.HOLD
        val facts = inputs.models[id]
        val unbuildable = buildList {
            if (held) add("on hold")
            else {
                // The neutral ones of a rehearsal stand for models whose recipe may not be there yet.
                if (id !in recipes && !(inputs.rehearsal && facts != null)) add("no recipe of its system layer in the sources")
                else if (facts == null) add("no inputs of this model here")
            }
        }
        val never = buildList {
            if (held) add("on hold")
            if (profile.beta == Beta.DENY_BETA) add("never published")
            val closed = profile.versions.firstNotNullOfOrNull { starts.closed(profile, it) }
            if (!held && ways.isEmpty() && profile.beta != Beta.DENY_BETA) add((if (profile.boundary == Boundary.LIVE_ONLY || profile.routes.flow == "live") "only for Lumen Live" else "no way of delivery") + ", and $closed")
            form.delivery?.let { if (!held && ways.isNotEmpty() && it !in ways) add("delivery ${it.name.lowercase()} is not open for this model, only ${ways.joinToString(" ") { way -> way.name.lowercase() }}" + if (it == Way.LIVE) ", and $closed" else "") }
            // Nothing but that table decides how a release goes out, so another word in the form would be a promise that nobody keeps.
            form.delivery?.let { asked -> wave[id]?.let { way -> if (!held && asked in ways && way != asked) add("$WAVE gives it out as ${way.name.lowercase()}, not ${asked.name.lowercase()}: change its row, or leave delivery on as_allowed") } }
        }
        // An image says inside which release it is. Neutral inputs have a version too, but it means nothing.
        val known = !inputs.rehearsal && facts != null && unbuildable.isEmpty()
        val inside = if (known && form.kind != Kind.TRIAL) inputs.version(id) else null
        fun other(fits: (String) -> Boolean, wanted: String) = if (inside == null || fits(inside)) emptyList() else listOf("registry.toml gives its image the version $inside, not $wanted")
        fun asked(kind: Kind) = form.version.takeIf { form.kind == kind }
        fun channel(kind: Kind) = channelReasons(releases, profile, kind, asked(kind), inside.takeIf { form.kind == kind && it != LOCAL })
        val beta = if (id in betas || never.isNotEmpty()) emptyList() else listOf("outside of the betas")
        val stable = if (id in admitted) emptyList() else listOf("no confirmed Stable policy")
        // Nobody decides about a trial, and it goes nowhere. It only needs a version that it can try.
        val trial = if (!known || form.kind != Kind.TRIAL) emptyList() else try { inputs.version(id); emptyList() } catch (refused: ImageRefused) { listOf(refused.message.orEmpty().removePrefix("BLOCKED: ")) }
        return Answer(profile, unbuildable, mapOf(
            Kind.TRIAL to trial,
            Kind.BETA to never + beta + other({ name -> BetaName.read(name)?.within.let { it != null && it == (asked(Kind.BETA) ?: it) } }, asked(Kind.BETA)?.let { "a beta of $it" } ?: "a beta") + channel(Kind.BETA),
            Kind.STABLE to never + stable + other({ name -> asked(Kind.STABLE)?.let { name == "$it" } ?: (name != LOCAL && StableVersion.parse(name) != null) }, "${asked(Kind.STABLE) ?: "a stable"}") + channel(Kind.STABLE)), form.delivery?.let { ways.intersect(setOf(it)) } ?: ways)
    }
}

/** What the plan of one start says about one image. [made] is what [NeutralInputs.made] gave on the runner of the plan. */
internal data class PlannedImage(val model: String, val abi: String, val base: String, val container: String, val ways: Set<Way>, val beta: String, val stable: String, val made: Map<String, String>) {
    /** How long one image takes, measured on 26 December 2026 with all 33 of them. It follows from the size of the base, and ext4 is packed more slowly. Only the order and the size of the jobs hang on it. */
    val seconds: Int get() = if (container == "ext4") 125 else if (abi == "arm64") 95 else 75
}

/**
 * The plan of one start. Every later job reads this file and compares its SHA-256 with the output of the plan job, so all of them
 * work for the same form, sources and models. [releases] is the SHA-256 of the list of known releases that the answers rest on. [approval] is the run of the public button that has started this one.
 */
internal class ImagePlan(val run: Run, val kind: Kind, val version: String, val rehearsal: Boolean, val slots: Int, val releases: String, val images: List<PlannedImage>, val left: Map<String, String>, val approval: Long? = null) {
    val abis get() = images.map { it.abi }.distinct().sorted()

    val table: Table get() = Table(KIND, run.rows + listOf(listOf("approval", approval?.toString() ?: LATER), listOf("kind", kind.name), listOf("version", version),
        listOf("origin", if (rehearsal) NeutralInputs.MARK else "RUNNER"), listOf("slots", "$slots"), listOf("releases", releases)) +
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
        const val KIND = "imageplan-v3"
        /** With four of them a job is over in some minutes also on a computer that makes one image after the other on its disk. */
        const val MOST = 4
        private val WORD = Regex("[a-z0-9]{1,20}")

        fun read(file: Path, sha256: String?): ImagePlan {
            val seen = look(file)
            need(sha256 != null && seen.sha256 == sha256, "the plan is not the one of the plan job")
            val table = Table.read(KIND, file)
            val run = Run(table.one("run"), table.one("number").toLong(), 1, table.one("revision"))
            val made = table.all("made", 3).groupBy({ it[0] }) { it[1] to it[2] }
            return ImagePlan(run, Kind.valueOf(table.one("kind")), table.one("version"), table.one("origin") == NeutralInputs.MARK, table.one("slots").toInt(), table.one("releases"),
                table.all("image", 7).map { v ->
                    // These words go on into names of files and into the matrix of the workflow.
                    need(v[0].matches(MODEL) && v[1].matches(WORD) && v[2].matches(NeutralInputs.BASE) && v[3] in setOf("erofs", "ext4"), "the plan has a damaged image")
                    PlannedImage(v[0], v[1], v[2], v[3], if (v[4] == "-") emptySet() else v[4].split(',').map(Way::valueOf).toSet(), v[5], v[6],
                        made[v[0]]?.toMap() ?: refuse("the plan does not say what ${v[0]} is made of"))
                }, table.all("left", 2).associate { it[0] to it[1] }, table.one("approval").takeIf { it != LATER }?.let { it.toLongOrNull() ?: refuse("the plan has a damaged row approval") })
        }
    }
}

/**
 * From the form to the plan. A model that was named is never left out: the form is refused with the reasons. Of a family, a brand or all
 * only the supported models are taken, as these words say. Every other one is written down with its reason.
 */
internal fun planImages(rules: Rules, form: ImageForm, given: ImageInputs, run: Run): ImagePlan {
    val inputs = given.of(form.kind, form.trial)
    val releases = inputs.releases(rules.planner.registry, form.kind)
    val answers = form.declared(rules.planner.registry).map { rules.answer(it, form, inputs, releases) }
    val (open, closed) = answers.partition { it.against(form.kind).isEmpty() }
    fun reasons(rows: List<Answer>) = rows.joinToString("; ") { "${it.model.id}: ${it.against(form.kind).distinct().joinToString(", ")}" }
    need(open.isNotEmpty() && closed.none { form.named(it.model.id) }, "refused as ${form.kind.name.lowercase()}: ${reasons(closed.take(8))}${if (closed.size > 8) "; and ${closed.size - 8} more" else ""}")
    val pool = PoolPlanner(rules.planner)
    for (one in open) {
        // An empty pool, one job: what does not fit here fits never, and is said before the first job starts.
        val job = Job("j_0", one.model.id, Mode.LOCAL_IMAGE, Instant.EPOCH, 0, IMAGE_DEMAND, requiresTrustedRunner = true)
        val seen = pool.place(Snapshot(Origin.INTERNAL, Instant.EPOCH, listOf(job), PoolInventory.validated(inputs.pool)))
        need(seen.assignments.size == 1, "no runner of the pool can hold ${one.model.id}: ${seen.blocked.singleOrNull()?.reason ?: seen.issue}")
    }
    fun said(answer: Answer, kind: Kind) = if (answer.unbuildable.isEmpty() && answer.unpublishable.getValue(kind).isEmpty()) "yes" else "no: " + answer.unpublishable.getValue(kind).joinToString(", ")
    return ImagePlan(run, form.kind, form.version?.toString() ?: if (form.kind == Kind.TRIAL) "trial${form.trial}" else "auto", inputs.rehearsal, maxOf(1, inputs.slots), inputs.releasesSha256, open.map {
        PlannedImage(it.model.id, it.model.capabilities.abi.system, inputs.models.getValue(it.model.id).base, it.model.capabilities.fs, if (form.kind.goesOut) it.ways else emptySet(),
            said(it, Kind.BETA), said(it, Kind.STABLE), inputs.made(it.model.id))
    }, closed.associate { it.model.id to it.against(form.kind).distinct().joinToString(", ") }, form.approval)
}
