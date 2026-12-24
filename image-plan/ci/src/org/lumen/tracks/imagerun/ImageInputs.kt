// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.imagerun

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import org.lumen.imageplan.Registry
import org.lumen.imageplan.Target
import org.lumen.tracks.pool.Demand
import org.lumen.tracks.pool.Health
import org.lumen.tracks.pool.Runner
import org.lumen.tracks.pool.TrustPool
import org.lumen.tracks.releasepick.ModelStock
import org.lumen.tracks.releasepick.PublicationState

/** Stands for a value that the recipe of an image gives, or that is known only when the image is made. */
internal const val LATER = "-"

/** What a computer said about itself at [seen]. [bases] are those that lie there already, so an image on another one takes longer. */
internal data class PoolHost(val runner: Runner, val seen: Instant?, val bases: List<String>)

/**
 * What the jobs ask about the pairs, the computers and the known releases. A real image comes from the checkout, see [CheckoutInputs], and a rehearsal can
 * have neutral files in its place, see [NeutralInputs].
 */
internal abstract class ImageInputs(private val env: Map<String, String>) {
    /** Neutral inputs of a rehearsal. They are refused in GitHub Actions and never meet real ones. */
    abstract val rehearsal: Boolean
    /** Every pair that has inputs here. */
    abstract val pairs: Map<String, PairFacts>
    /** Where the list of the known releases is, null if nobody gave one. */
    abstract val releasesFile: Path?
    protected open val poolFile: Path? = null

    /** The same inputs, asked for an image of this [kind]. */
    open fun of(kind: Kind): ImageInputs = this
    /** The version that an image of [pair] has inside. */
    abstract fun version(pair: String): String
    /** What an image is made of beside the sources. The plan holds it, so no computer makes an image of something else. */
    fun made(pair: String): Map<String, String> = (pairs[pair] ?: refuse("no inputs of this pair")).let { linkedMapOf("base" to it.baseSha256, "epoch" to it.epoch, "uuid" to it.uuid, "build" to it.build, "layer" to "yes", "version" to version(pair)) }

    protected fun given(name: String): String? = env[name]?.takeIf { it.isNotBlank() }

    /** The computers that said something in the last [FRESH], those of pool.tsv, or this one alone. */
    val hosts: List<PoolHost> by lazy {
        val place = given("LUMEN_IMAGE_POOL")?.let(Path::of)
        when {
            place != null -> hostsOf(place, Instant.now())
            poolFile != null -> rows(poolFile!!).map { PoolHost(it, null, emptyList()) }
            else -> hostNow(Path.of("").toAbsolutePath()).let { now ->
                val slots = given("LUMEN_IMAGE_SLOTS")?.let { it.toIntOrNull()?.takeIf { n -> n in 1..20 } ?: refuse("LUMEN_IMAGE_SLOTS is a number up to 20") } ?: 1
                listOf(PoolHost(runner(given("LUMEN_IMAGE_RUNNER") ?: "r_1", slots, now.total, now.memoryMib, now.diskMib), Instant.now(), emptyList()))
            }
        }
    }
    /** What each computer has when it does nothing. Its free space is asked there, before the image is made. */
    val pool: List<Runner> get() = hosts.map { it.runner.copy(freeMemoryMib = it.runner.total.memoryMib, freeDiskMib = it.runner.total.diskMib) }
    /** How many images at a time are worth a start: the places of the computers that have the disk for one now. */
    val slots: Int get() = hosts.filter { it.runner.freeDiskMib >= IMAGE_DEMAND.diskMib }.sumOf { it.runner.slots }

    private fun rows(file: Path): List<Runner> {
        val rows = listed(file, "runner", "slots", "memory-mib", "disk-mib").map { row -> Demand(row.number("memory-mib"), row.number("disk-mib")).let { runner(row.getValue("runner"), row.number("slots").toInt(), it, it.memoryMib, it.diskMib) } }
        need(rows.isNotEmpty() && rows.distinctBy { it.id }.size == rows.size, "pool.tsv is empty or names a runner twice")
        return rows
    }
    private fun Map<String, String>.number(name: String) = getValue(name).toLongOrNull()?.takeIf { it > 0 } ?: refuse("the list of the computers has a damaged row")
    private fun runner(id: String, slots: Int, total: Demand, memory: Long, disk: Long): Runner {
        need(id.matches(NeutralInputs.RUNNER), "the list of the computers has a damaged row")
        return Runner(id, TrustPool.INTERNAL_ONLY, Health.READY, 0, total, minOf(memory, total.memoryMib), minOf(disk, total.diskMib), slots, 0, Target.entries.toSet())
    }

    private fun hostsOf(place: Path, now: Instant): List<PoolHost> {
        need(place.isAbsolute && Files.isDirectory(place, NOFOLLOW_LINKS), "the list of the computers is missing")
        val all = Files.list(place).use { it.toList() }.filter { "${it.fileName}".endsWith(".tsv") && !"${it.fileName}".startsWith(".") }.sorted().map { file ->
            val row = listed(file, "runner", "seen", "slots", "memory-mib", "disk-mib", "free-disk-mib", "bases").singleOrNull() ?: refuse("the list of the computers has a damaged row")
            need("${file.fileName}" == "${row["runner"]}.tsv", "the list of the computers has a damaged row")
            val total = Demand(row.number("memory-mib"), row.number("disk-mib"))
            PoolHost(runner(row.getValue("runner"), row.number("slots").toInt(), total, total.memoryMib, row.number("free-disk-mib")), Instant.ofEpochSecond(row.number("seen")),
                row.getValue("bases").split(',').filter { it != LATER })
        }
        return all.filter { Duration.between(it.seen, now).abs() < FRESH }.also { need(it.isNotEmpty(), "no computer of the pool has said anything for ${FRESH.toMinutes()} minutes: ${all.joinToString(" ") { host -> "${host.runner.id} at ${host.seen}" }.ifEmpty { "none is listed" }}") }
    }

    /**
     * All known releases. A row that the numbering could not count is refused: the name of another model of the same image, or a pair
     * that [registry] does not declare. Otherwise a new release could get a code below the one of an installed system.
     */
    fun releases(registry: Registry, kind: Kind = Kind.CHECK): List<KnownRelease> {
        val file = releasesFile ?: return emptyList<KnownRelease>().also { need(kind == Kind.CHECK, "nobody gave the list of the known releases, and without it a release could be older than an installed one") }
        val rows = listed(file, "tag", "model", "stock", "kind", "version", "code", "state").map { row ->
            fun cell(name: String) = row.getValue(name)
            val own = mapOf("beta" to Kind.BETA, "stable" to Kind.STABLE)[cell("kind")]
            val state = PublicationState.entries.singleOrNull { it.name == cell("state") }
            val code = cell("code").toIntOrNull()?.takeIf { it > 0 }
            need(own != null && state != null && "${cell("model")}-${cell("stock")}".matches(PAIR) && (code != null || cell("code") == "-") && cell("tag").matches(NeutralInputs.TAG), "releases.tsv has a damaged row")
            val profile = registry.profiles[cell("model")]
            if (profile == null) registry.profiles.values.singleOrNull { cell("model") in it.members }?.let { refuse("releases.tsv names ${cell("model")} for ${cell("tag")}, which runs the image of ${it.id}: write ${it.id}") }
            need(profile != null && cell("stock") in profile.versions, "releases.tsv has a pair for ${cell("tag")} that is not declared")
            KnownRelease(cell("tag"), ModelStock(cell("model"), cell("stock")), own!!, cell("version"), code, state!!).also { need(it.beta != null || it.stable != null, "releases.tsv has a damaged row") }
        }
        rows.groupBy { it.tag }.forEach { (tag, same) -> need(same.distinctBy { listOf(it.pair.model, it.kind, it.version, it.code) }.size == 1, "releases.tsv has two different releases $tag") }
        return rows
    }

    /** By this the later jobs know that they count on the same list. */
    val releasesSha256: String get() = releasesFile?.let { look(it).sha256 } ?: "0".repeat(64)

    companion object {
        /** A computer says something every few minutes, see the guard of the runners. */
        val FRESH: Duration = Duration.ofMinutes(15)

        /** [recipes] and [registry] are asked only for the checkout. */
        fun of(env: Map<String, String>, registry: () -> Registry, recipes: () -> Map<String, Recipe>): ImageInputs =
            if (env["LUMEN_IMAGE_INPUTS"].isNullOrBlank()) CheckoutInputs(env, registry(), recipes()) else NeutralInputs.of(env)
    }
}

/**
 * The checkout is the input. Records, reviews and the layer are in the repository, `fetchInputs` brings what Git cannot hold and `apps` makes the
 * packages, so the revision of the plan says all of it. Only the known releases lie elsewhere, in LUMEN_IMAGE_RELEASES.
 */
internal class CheckoutInputs(private val env: Map<String, String>, private val registry: Registry, private val recipes: Map<String, Recipe>, private val kind: Kind = Kind.CHECK) : ImageInputs(env) {
    override val rehearsal = given("LUMEN_IMAGE_REHEARSAL") != null
    init { need(!rehearsal || "GITHUB_ACTIONS" !in env, "inputs of a rehearsal in GitHub Actions") }

    override val pairs: Map<String, PairFacts> by lazy {
        registry.matrix().filter { it.profile.id in recipes }.associate { row -> recipes.getValue(row.profile.id).let { row.key.name to PairFacts(it.base, LATER, LATER, it.uuid ?: LATER, LATER) } }
    }
    override val releasesFile: Path? get() = given("LUMEN_IMAGE_RELEASES")?.let(Path::of)?.takeIf { Files.exists(it, NOFOLLOW_LINKS) }
    override fun of(kind: Kind) = CheckoutInputs(env, registry, recipes, kind)

    /** A check has the version of no release. A release has the newest one that the owner has allowed for this stock in registry.toml. */
    override fun version(pair: String): String = if (kind == Kind.CHECK) LOCAL else {
        val (model, stock) = pair.substringBefore('-') to pair.substringAfter('-')
        registry.profiles.getValue(model).candidates.lastOrNull { it.stock == stock }?.version ?: LOCAL
    }
}
