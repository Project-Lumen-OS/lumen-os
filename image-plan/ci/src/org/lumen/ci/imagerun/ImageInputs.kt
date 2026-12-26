// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import org.lumen.ci.pool.Demand
import org.lumen.ci.pool.Health
import org.lumen.ci.pool.Runner
import org.lumen.ci.pool.TrustPool
import org.lumen.ci.releasepick.codeOf
import org.lumen.imageplan.Registry
import org.lumen.imageplan.Target
import org.lumen.models.TrialVersion

/** Stands for a value that the recipe of an image gives, or that is known only when the image is made. */
internal const val LATER = "-"

/** What a computer said about itself at [seen]. [bases] are those that lie there already, so an image on another one takes longer. */
internal data class PoolHost(val runner: Runner, val seen: Instant?, val bases: List<String>)

/**
 * What the jobs ask about the models, the computers and the known releases. A real image comes from the checkout, see [CheckoutInputs], and a rehearsal can
 * have neutral files in its place, see [NeutralInputs].
 */
internal abstract class ImageInputs(private val env: Map<String, String>) {
    /** Neutral inputs of a rehearsal. They are refused in GitHub Actions and never meet real ones. */
    abstract val rehearsal: Boolean
    /** Every model that has inputs here. */
    abstract val models: Map<String, ModelFacts>
    /** Where the list of the known releases is, null if nobody gave one. */
    abstract val releasesFile: Path?
    protected open val poolFile: Path? = null

    /** The same inputs, asked for an image of this [kind], for a trial the one with this number. */
    open fun of(kind: Kind, trial: Int = 1): ImageInputs = this
    /** The version that an image of [model] has inside. */
    abstract fun version(model: String): String
    /** What an image is made of beside the sources. The plan holds it, so no computer makes an image of something else. */
    fun made(model: String): Map<String, String> = (models[model] ?: refuse("no inputs of this model")).let { linkedMapOf("base" to it.baseSha256, "epoch" to it.epoch, "uuid" to it.uuid, "build" to it.build, "layer" to "yes", "version" to version(model)) }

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
     * All known releases, as releaseKnown has asked GitHub about them. A row that could not be counted is refused, because otherwise a new release could get a code below the
     * one of an installed system: a model that [registry] does not declare, or a version without a code.
     */
    fun releases(registry: Registry, kind: Kind = Kind.CHECK): List<KnownRelease> {
        val file = releasesFile ?: return emptyList<KnownRelease>().also { need(kind == Kind.CHECK, "nobody has asked GitHub what is out, and without that a release could be older than an installed one") }
        val rows = listed(file, "tag", "model", "version", "state").map { row ->
            val out = mapOf("out" to true, "gone" to false)[row.getValue("state")]
            need(out != null && row.getValue("tag").matches(NeutralInputs.TAG), "the list of the known releases has a damaged row")
            val profile = registry.profiles[row.getValue("model")] ?: refuse("${row["tag"]} is out for ${row["model"]}, which registry.toml does not declare")
            need(profile.codeOf(row.getValue("version")) != null, "${row["tag"]} is out with a version that has no code")
            KnownRelease(row.getValue("tag"), profile.id, row.getValue("version"), out!!)
        }
        need(rows.distinctBy { it.model to it.version }.size == rows.size, "the list of the known releases has a version twice")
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
 * packages, so the revision of the plan says all of it. Only the known releases come from elsewhere: known.sh asks GitHub and names the file in LUMEN_KNOWN_RELEASES.
 */
internal class CheckoutInputs(private val env: Map<String, String>, private val registry: Registry, private val recipes: Map<String, Recipe>, private val kind: Kind = Kind.CHECK, private val trial: Int = 1) : ImageInputs(env) {
    override val rehearsal = given("LUMEN_IMAGE_REHEARSAL") != null
    init { need(!rehearsal || "GITHUB_ACTIONS" !in env, "inputs of a rehearsal in GitHub Actions") }

    override val models: Map<String, ModelFacts> by lazy {
        registry.profiles.keys.filter { it in recipes }.associateWith { id -> recipes.getValue(id).let { ModelFacts(it.base, LATER, LATER, it.uuid ?: LATER, LATER) } }
    }
    override val releasesFile: Path? get() = given("LUMEN_KNOWN_RELEASES")?.let(Path::of)?.takeIf { Files.exists(it, NOFOLLOW_LINKS) }
    override fun of(kind: Kind, trial: Int) = CheckoutInputs(env, registry, recipes, kind, trial)
    private val known by lazy { releases(registry, kind) }

    /** A check has the version of no release. A release has the newest one that the owner has allowed in registry.toml, and a trial tries the one that comes next. */
    override fun version(model: String): String = registry.model(model).let { profile ->
        val allowed = profile.candidates.lastOrNull()?.version
        when (kind) {
            Kind.CHECK -> LOCAL
            Kind.TRIAL -> "${TrialVersion(triedVersion(known, profile, allowed), trial)}"
            Kind.BETA, Kind.STABLE -> allowed ?: LOCAL
        }
    }
}
