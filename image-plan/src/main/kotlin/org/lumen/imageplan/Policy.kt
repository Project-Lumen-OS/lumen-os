// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Path

enum class Target(val system: String, val primary: String) {
    ARM32("arm32", "armeabi-v7a"), ARM64("arm64", "arm64-v8a");

    // No evidence of a secondary runtime in these inputs. Never infer it from the CPU.
    val appAbis get() = setOf(primary)
    fun requireLibrary(abi: String) = require(abi == primary) { "incompatible system library" }
    fun requireApplication(nativeAbis: Set<String>?) {
        // null explicitly denotes a managed-only artifact, never an unknown native list.
        if (nativeAbis != null) require(nativeAbis.any { it in appAbis }) { "incompatible native app" }
    }
    companion object {
        fun of(value: String) = requireNotNull(entries.singleOrNull { it.system == value }) { "unknown target" }
    }
}

/**
 * What may be written for good on a stock, as the old installer had it: LIVE is the installation, DRY only a check and a dry run of it. None of
 * them says whether Lumen Live may start there. That is a question of its own, see ci/live-starts.tsv.
 */
enum class Verdict { LIVE, DRY, REFUSE, EXPLICIT_REFUSAL, NO_PROFILE }
/** What revisions.tsv says about a [version] of one [member] of an installer [profile]. */
data class Revision(val profile: String, val member: String, val version: String, val verdict: Verdict)

/** Review of version eligibility only. This class has no permit, device or installation API. */
class LivePolicy internal constructor(val rows: List<Revision>) {
    private val byMember = rows.groupBy { it.profile to it.member }
    init {
        require(rows.isNotEmpty()) { "no rules" }
        repeated(rows)?.let { throw IllegalArgumentException(REPEATED) }
    }

    /** A stock without a row of its own is refused, as everything that nobody has decided. */
    fun review(profile: Profile, member: String, stock: String): Verdict {
        if (member !in profile.members) return Verdict.REFUSE
        val id = profile.routes.revision
        if (id == "refused") return Verdict.EXPLICIT_REFUSAL
        val rules = byMember[id to member] ?: return Verdict.NO_PROFILE
        return row(rules, stock)?.verdict ?: Verdict.REFUSE
    }
    private fun row(rules: List<Revision>, stock: String) = version(stock)?.let { key -> rules.firstOrNull { it.version == key } }

    /** Those of [pairs] that are refused, each with the row that says so, or null if there is none. No pair of the registry may be one of them. */
    fun refused(pairs: List<Declaration>): Map<Declaration, Revision?> = pairs.filter { review(it.profile, it.profile.id, it.stock) == Verdict.REFUSE }
        .associateWith { row(byMember[it.profile.routes.revision to it.profile.id].orEmpty(), it.stock) }

    /** The same one with the rows of these profiles and members alone, for a check that goes on with them. No build asks for it. */
    internal fun only(members: Set<Pair<String, String>>) = LivePolicy(rows.filter { it.profile to it.member in members })

    companion object {
        internal const val TABLE = "revisions.tsv"
        private const val REPEATED = "conflicting revision"
        private val given = setOf(Verdict.LIVE, Verdict.DRY, Verdict.REFUSE)
        private val numbers = Regex("[0-9]+[.][0-9]+[.][0-9]+")

        fun load(path: Path): LivePolicy = parse(reviewed(path, "revisions", Reviewed.digests.getValue(TABLE)))

        /** The first line without a # is the header. */
        internal fun parse(data: String): LivePolicy {
            val rows = data.trimEnd().lines().withIndex().filterNot { it.value.startsWith('#') }.drop(1).map { (index, line) ->
                index + 1 to atRow(TABLE, index + 1) {
                    val v = line.split('\t')
                    require(v.size == 4) { "4 cells are needed" }
                    require(numbers.matches(v[2])) { "${v[2]} is no version" }
                    Revision(v[0], v[1], v[2], requireNotNull(given.singleOrNull { it.name == v[3] }) { "unknown verdict ${v[3]}" })
                }
            }
            repeated(rows.map { it.second })?.let { throw RowRefused(TABLE, rows[it].first, REPEATED) }
            return LivePolicy(rows.map { it.second })
        }

        /** The version of the row that speaks about [stock], null if no row can. Normalize only here; registry membership always uses the exact declared stock string. */
        internal fun version(stock: String): String? {
            val literal = stock.trim()
            return (if (literal.startsWith('v', ignoreCase = true)) literal.drop(1) else literal).takeIf(numbers::matches)
        }

        /** The index of the first row about something that an earlier one has decided. */
        private fun repeated(rows: List<Revision>): Int? = mutableSetOf<List<String>>().let { seen -> rows.indices.firstOrNull { !seen.add(rows[it].run { listOf(profile, member, version) }) } }
    }
}

enum class Request { ALL, GROUP, ID, RETRY, LIVE_SYNC }

/** Diagnostic selection, not a publisher. Even a kept item still requires independent release approval. */
fun Registry.betaReview(request: Request, selector: String): Map<String, Beta> {
    val selected = when (request) {
        Request.ALL -> { require(selector.isEmpty()); profiles.values }
        Request.GROUP -> profiles.values.filter { it.hardware.brand == selector }
        Request.ID, Request.RETRY, Request.LIVE_SYNC -> listOfNotNull(profiles[selector])
    }
    require(selected.isNotEmpty()) { "unknown beta selector" }
    return selected.associate { it.id to it.beta }
}

// The only projection for downstream beta planning. Denials are never emitted as candidates.
fun Registry.betaCandidates(request: Request, selector: String): Set<String> =
    betaReview(request, selector).filterValues { it == Beta.REVIEW_ONLY }.keys

/** External Store state is carried through, never consumed as a firmware dependency. */
data class StoreState(val format: Int?, val installed: Int?, val rights: Set<String>)
fun StoreState.checkBoundary() {
    require(format == null || format in 1..4) { "unknown Store format" }
    require(installed == null || installed > 0) { "invalid installed version" }
}

// Diagnostic only. No catalog, or a match with no ABI data, is not proof of compatibility.
enum class StoreMatch { ABSENT, OTHER_MODEL, ABI_UNSPECIFIED, OTHER_ABI, MATCH }
fun StoreState.reviewEntry(profile: Profile, models: Set<String>, abis: Set<String>?): StoreMatch {
    checkBoundary()
    if (format == null) return StoreMatch.ABSENT
    require(models.isNotEmpty() && ("*" !in models || models.size == 1)) { "invalid Store models" }
    require(abis == null || (format == 4 && abis.isNotEmpty())) { "invalid Store ABI field" }
    if ("*" !in models && profile.id !in models) return StoreMatch.OTHER_MODEL
    if (abis == null) return StoreMatch.ABI_UNSPECIFIED
    return if (abis.any { it in profile.capabilities.abi.appAbis }) StoreMatch.MATCH else StoreMatch.OTHER_ABI
}
