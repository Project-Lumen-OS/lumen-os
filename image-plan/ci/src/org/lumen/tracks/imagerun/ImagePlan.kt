// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.imagerun

import com.google.gson.Gson
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.time.Instant
import org.lumen.imageplan.Beta
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Declaration
import org.lumen.imageplan.Planner
import org.lumen.imageplan.Profile
import org.lumen.imageplan.Request
import org.lumen.imageplan.Verdict
import org.lumen.imageplan.betaCandidates
import org.lumen.imageplan.systemlayer.LAYER_FORMAT
import org.lumen.imageplan.systemlayer.LayerFact
import org.lumen.imageplan.systemlayer.LayerFacts
import org.lumen.imageplan.systemlayer.LayerStamps
import org.lumen.tracks.pool.Job
import org.lumen.tracks.pool.Mode
import org.lumen.tracks.pool.Origin
import org.lumen.tracks.pool.PoolInventory
import org.lumen.tracks.pool.PoolPlanner
import org.lumen.tracks.pool.Snapshot
import org.lumen.tracks.pool.ModelStock as PoolPair
import org.lumen.tracks.releasepick.LiveStarts
import org.lumen.tracks.releasepick.ModelStock
import org.lumen.tracks.releasepick.StableVersion
import org.lumen.tracks.releasepick.hasTrial

/** The version inside of an image that is made for a look and never for a release. */
internal const val LOCAL = "0.0.0"

internal val Declaration.key get() = ModelStock(profile.id, stock)
internal val ModelStock.name get() = "$model-$stock"

/**
 * Two separate answers about one pair. [unbuildable] says why no image can be made of it, [unpublishable] why an image of it may not
 * be published as a Beta or as a Stable. An empty list is a yes to that question alone. [ways] are the declared ways of delivery.
 */
internal data class Answer(val row: Declaration, val unbuildable: List<String>, val unpublishable: Map<Kind, List<String>>, val ways: Set<Way>) {
    fun against(kind: Kind) = unbuildable + unpublishable[kind].orEmpty()
}

/** The image has the updater, and the model a way to install what it brings. */
private val Profile.updates get() = routes.engine != "none" && "LumenUpdater" in apps.device.ifEmpty { apps.build }

/**
 * The ways that are open for a pair. A start of Lumen Live writes nothing for good and asks live-starts.tsv alone. An installation and an update do,
 * so they ask revisions.tsv too. That table is about what a trial may write and has no rule for a projector without one, which a computer installs.
 */
internal fun waysOf(planner: Planner, starts: LiveStarts, row: Declaration): Set<Way> = buildSet {
    if (row.boundary == Boundary.HOLD) return@buildSet
    val start = starts.open(row.key)
    val lasting = !row.profile.hasTrial || start && planner.policy.review(row.profile, row.profile.id, row.stock).verdict == Verdict.LIVE
    if (lasting && row.boundary != Boundary.LIVE_ONLY && row.profile.routes.flow != "live") add(Way.INSTALL)
    if (lasting && row.boundary == Boundary.DECLARATION_ONLY && row.profile.updates) add(Way.OTA)
    if (start) add(Way.LIVE)
}

/** What a plan knows from the tables of a model: the [base] of its images, and the rule for their time and UUID, null if it has none. */
internal data class Recipe(val base: String, val stamps: LayerStamps? = null) {
    /** The UUID of its images if the rows have it in full, as for ext4. An EROFS image has a text with words. */
    val uuid: String? get() = stamps?.fixed
}

/**
 * Each model with a recipe of its system layer. From layer/models.tsv, whose rows are described in layer/FORMAT.md: `like` takes the
 * facts of an earlier model over. Whether the tables are right is asked when an image is made.
 */
internal fun recipesOf(layer: Path): Map<String, Recipe> {
    val file = layer.resolve("models.tsv")
    need(Files.isRegularFile(file, NOFOLLOW_LINKS), "no models.tsv of the system layer")
    val text = Files.readString(file)
    need(text.lines().take(2) == listOf("${LayerFacts.KIND}\t$LAYER_FORMAT", LayerFacts.header.joinToString("\t")), "models.tsv has another format than $LAYER_FORMAT")
    val facts = LayerFacts.read(LayerFacts.rows(text)) { _, model, key, _ -> refuse(if (key == LayerFact.LIKE.key) "models.tsv takes $model from a model that is not there" else "models.tsv has a damaged row of ${listOfNotNull(model, key).joinToString(" ")}") }
    return facts.mapValues { (model, own) ->
        need(own[LayerFact.RECIPE] != null && own[LayerFact.BASE] != null, "models.tsv has no recipe or no base of $model")
        Recipe(own[LayerFact.BASE]!!, LayerStamps.of(model, own))
    }
}

/** [recipes] are the models of the layer tables, [admitted] the pairs of stable-admitted.tsv and [starts] those of live-starts.tsv, all parts of the reviewed sources. */
internal class Rules(val planner: Planner, val recipes: Map<String, Recipe>, val admitted: Set<ModelStock>, val starts: LiveStarts) {
    private val betas = planner.registry.betaCandidates(Request.ALL, "")

    fun answer(row: Declaration, form: ImageForm, inputs: ImageInputs, releases: List<KnownRelease>): Answer {
        val id = row.profile.id
        val ways = waysOf(planner, starts, row)
        val held = row.boundary == Boundary.HOLD || row.profile.beta == Beta.HOLD
        val facts = inputs.pairs[row.key.name]
        val unbuildable = buildList {
            if (held) add("on hold")
            else {
                // The neutral pairs of a rehearsal stand for models whose recipe may not be there yet.
                if (id !in recipes && !(inputs.rehearsal && row.key.name in inputs.pairs)) add("no recipe of its system layer in the sources")
                else if (facts == null) add("no inputs of this pair here")
            }
        }
        val never = buildList {
            if (held) add("on hold")
            if (row.profile.beta == Beta.DENY_BETA) add("never published")
            val closed = starts.closed(row.profile, row.stock)
            if (!held && ways.isEmpty() && row.profile.beta != Beta.DENY_BETA) add((if (row.boundary == Boundary.LIVE_ONLY || row.profile.routes.flow == "live") "only for Lumen Live" else "no way of delivery") + ", and $closed")
            form.delivery?.let { if (!held && ways.isNotEmpty() && it !in ways) add("delivery ${it.name.lowercase()} is not open for this pair, only ${ways.joinToString(" ") { way -> way.name.lowercase() }}" + if (it == Way.LIVE) ", and $closed" else "") }
        }
        // An image says inside which release it is. Neutral inputs have a version too, but it means nothing.
        val inside = if (inputs.rehearsal || facts == null || unbuildable.isNotEmpty()) null else inputs.version(row.key.name)
        fun other(fits: (String) -> Boolean, wanted: String) = if (inside == null || fits(inside)) emptyList() else listOf("registry.toml gives its image the version $inside, not $wanted")
        fun asked(kind: Kind) = form.version.takeIf { form.kind == kind }
        fun channel(kind: Kind) = channelReasons(releases, row.key, kind, asked(kind), ImageVersion(row.profile, null))
        val beta = if (id in betas || never.isNotEmpty()) emptyList() else listOf("outside of the betas")
        val stable = if (row.key in admitted) emptyList() else listOf("no confirmed Stable policy")
        return Answer(row, unbuildable, mapOf(
            Kind.BETA to never + beta + other({ name -> BetaName.read(name)?.within.let { it != null && it == (asked(Kind.BETA) ?: it) } }, asked(Kind.BETA)?.let { "a beta of $it" } ?: "a beta") + channel(Kind.BETA),
            Kind.STABLE to never + stable + other({ name -> asked(Kind.STABLE)?.let { name == "$it" } ?: (name != LOCAL && StableVersion.parse(name) != null) }, "${asked(Kind.STABLE) ?: "a stable"}") + channel(Kind.STABLE)), form.delivery?.let { ways.intersect(setOf(it)) } ?: ways)
    }
}

/** What the plan of one start says about one image. [made] is what [NeutralInputs.made] gave on the runner of the plan. */
internal data class PlannedImage(val pair: ModelStock, val abi: String, val base: String, val container: String, val ways: Set<Way>, val beta: String, val stable: String, val made: Map<String, String>)

/**
 * The plan of one start. Every later job reads this file and compares its SHA-256 with the output of the plan job, so all of them
 * work for the same form, sources and pairs. [releases] is the SHA-256 of the list of known releases that the answers rest on.
 */
internal class ImagePlan(val run: Run, val kind: Kind, val version: String, val rehearsal: Boolean, val slots: Int, val releases: String, val images: List<PlannedImage>, val left: Map<ModelStock, String>) {
    val abis get() = images.map { it.abi }.distinct().sorted()
    val models get() = images.map { it.pair.model }.distinct()

    val table: Table get() = Table(KIND, run.rows + listOf(listOf("kind", kind.name), listOf("version", version),
        listOf("origin", if (rehearsal) NeutralInputs.MARK else "RUNNER"), listOf("slots", "$slots"), listOf("releases", releases)) +
        images.map { listOf("image", it.pair.model, it.pair.stock, it.abi, it.base, it.container, it.ways.sorted().joinToString(",").ifEmpty { "-" }, it.beta, it.stable) } +
        images.flatMap { image -> image.made.map { (name, value) -> listOf("made", image.pair.name, name, value) } } +
        left.map { (pair, reason) -> listOf("left", pair.model, pair.stock, reason) })

    /** Matrices for the later jobs. The packages of one ABI, its bases and layer inputs are looked at once for all of its images. */
    fun outputs(sha256: String): Map<String, String> {
        fun matrix(rows: List<Map<String, String>>) = Gson().toJson(mapOf("include" to rows))
        return linkedMapOf("plan" to sha256, "slots" to "$slots", "common" to matrix(abis.map { mapOf("abi" to it) }),
            "images" to matrix(images.map { mapOf("pair" to it.pair.name, "abi" to it.abi, "container" to it.container) }), "models" to matrix(models.map { mapOf("model" to it) }))
    }

    companion object {
        const val KIND = "imageplan-v1"
        private val WORD = Regex("[a-z0-9]{1,20}")

        fun read(file: Path, sha256: String?): ImagePlan {
            val seen = look(file)
            need(sha256 != null && seen.sha256 == sha256, "the plan is not the one of the plan job")
            val table = Table.read(KIND, file)
            val run = Run(table.one("run"), table.one("number").toLong(), 1, table.one("revision"))
            val made = table.all("made", 3).groupBy({ it[0] }) { it[1] to it[2] }
            return ImagePlan(run, Kind.valueOf(table.one("kind")), table.one("version"), table.one("origin") == NeutralInputs.MARK, table.one("slots").toInt(), table.one("releases"),
                table.all("image", 8).map { v ->
                    // These words go on into names of files and into the matrix of the workflow.
                    need("${v[0]}-${v[1]}".matches(PAIR) && v[2].matches(WORD) && v[3].matches(WORD) && v[4] in setOf("erofs", "ext4"), "the plan has a damaged image")
                    PlannedImage(ModelStock(v[0], v[1]), v[2], v[3], v[4], if (v[5] == "-") emptySet() else v[5].split(',').map(Way::valueOf).toSet(), v[6], v[7],
                        made["${v[0]}-${v[1]}"]?.toMap() ?: refuse("the plan does not say what ${v[0]}-${v[1]} is made of"))
                }, table.all("left", 3).associate { ModelStock(it[0], it[1]) to it[2] })
        }
    }
}

/**
 * From the form to the plan. A pair that was named is never left out: the form is refused with the reasons. Of a family, a brand or all
 * only the supported pairs are taken, as these words say, and of all stocks of a model those that have a way of delivery. Every other
 * pair is written down with its reason.
 */
internal fun planImages(rules: Rules, form: ImageForm, given: ImageInputs, run: Run): ImagePlan {
    val inputs = given.of(form.kind)
    val releases = inputs.releases(rules.planner.registry, form.kind)
    val answers = form.declared(rules.planner.registry).map { rules.answer(it, form, inputs, releases) }
    val (open, closed) = answers.partition { it.against(form.kind).isEmpty() }
    fun reasons(rows: List<Answer>) = rows.joinToString("; ") { "${it.row.key.name}: ${it.against(form.kind).distinct().joinToString(", ")}" }
    need(open.isNotEmpty() && closed.none(form::named), "refused as ${form.kind.name.lowercase()}: ${reasons(closed.take(8))}${if (closed.size > 8) "; and ${closed.size - 8} more" else ""}")
    val pool = PoolPlanner(rules.planner)
    for (one in open) {
        // An empty pool, one job: what does not fit here fits never, and is said before the first job starts.
        val job = Job("j_0", PoolPair(one.row.profile.id, one.row.stock), Mode.LOCAL_IMAGE, Instant.EPOCH, 0, IMAGE_DEMAND, requiresTrustedRunner = true)
        val seen = pool.place(Snapshot(Origin.INTERNAL, Instant.EPOCH, listOf(job), PoolInventory.validated(inputs.pool)))
        need(seen.assignments.size == 1, "no runner of the pool can hold ${one.row.key.name}: ${seen.blocked.singleOrNull()?.reason ?: seen.issue}")
    }
    fun said(answer: Answer, kind: Kind) = if (answer.unbuildable.isEmpty() && answer.unpublishable.getValue(kind).isEmpty()) "yes" else "no: " + answer.unpublishable.getValue(kind).joinToString(", ")
    return ImagePlan(run, form.kind, form.version?.toString() ?: "auto", inputs.rehearsal, maxOf(1, inputs.slots), inputs.releasesSha256, open.map {
        PlannedImage(it.row.key, it.row.profile.capabilities.abi.system, inputs.pairs.getValue(it.row.key.name).base, it.row.profile.capabilities.fs, if (form.kind == Kind.CHECK) emptySet() else it.ways,
            said(it, Kind.BETA), said(it, Kind.STABLE), inputs.made(it.row.key.name))
    }, closed.associate { it.row.key to it.against(form.kind).distinct().joinToString(", ") })
}
