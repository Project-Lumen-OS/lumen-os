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
data class Finding(val verdict: Verdict, val sourceLine: Int = 0)
data class Revision(val profile: String, val member: String, val version: String, val outcome: Verdict?, val source: Int, val switch: Int)

/** Review of version eligibility only. This class has no permit, device or installation API. */
class LivePolicy internal constructor(val rows: List<Revision>, private val switches: Map<Int, Boolean>) {
    private val byMember = rows.groupBy { it.profile to it.member }
    init {
        require(rows.isNotEmpty()) { "ambiguous rule source" }
        fault(rows, switches)?.let { (_, what) -> throw IllegalArgumentException(what) }
    }
    fun evaluate(rule: Revision): Finding {
        val verdict = rule.outcome ?: if (switches.getValue(rule.switch)) Verdict.LIVE else Verdict.DRY
        return Finding(verdict, rule.source)
    }
    fun review(profile: Profile, member: String, stock: String): Finding {
        if (member !in profile.members) return Finding(Verdict.REFUSE)
        val id = profile.routes.revision
        if (id == "refused") return Finding(Verdict.EXPLICIT_REFUSAL)
        val rules = byMember[id to member] ?: return Finding(Verdict.NO_PROFILE)
        val key = version(stock)
        return evaluate(rules.firstOrNull { it.version == key } ?: rules.single { it.version == ANY })
    }
    /** Those of [pairs] that are refused, each with the row that says so. For a stock without a row of its own that is the one of ANY. No pair of the registry may be one of them. */
    fun refused(pairs: List<Declaration>): Map<Declaration, Revision> = pairs.associateWith { review(it.profile, it.profile.id, it.stock) }
        .filterValues { it.verdict == Verdict.REFUSE }.mapValues { (_, finding) -> rows.single { it.source == finding.sourceLine } }

    /** The same one with the rows of these profiles and members alone, for a check that goes on with them. No build asks for it. */
    internal fun only(members: Set<Pair<String, String>>) = LivePolicy(rows.filter { it.profile to it.member in members }, switches)

    companion object {
        internal const val TABLE = "revisions.tsv"
        /** The version of the row about every stock without a row of its own. */
        internal const val ANY = "ANY"

        fun load(path: Path): LivePolicy = parse(reviewed(path, "revisions", Reviewed.digests.getValue(TABLE)))

        internal fun parse(data: String): LivePolicy {
            val rows = data.trimEnd().lines().withIndex().drop(1).map { (index, line) ->
                atRow(TABLE, index + 1) {
                    val v = line.split('\t')
                    require(v.size == 6) { "6 cells are needed" }
                    fun number(cell: String) = requireNotNull(cell.toIntOrNull()) { "unknown number $cell" }
                    Revision(v[0], v[1], v[2], if (v[3] == "CONDITIONAL") null else requireNotNull(Verdict.entries.singleOrNull { it.name == v[3] }) { "unknown verdict ${v[3]}" }, number(v[4]), number(v[5]))
                }
            }
            val switches = mapOf(131 to true, 164 to true)
            fault(rows, switches)?.let { (index, what) -> throw RowRefused(TABLE, index + 2, what) }
            return LivePolicy(rows, switches)
        }

        /** The version of the row that speaks about [stock]. Normalize only here; registry membership always uses the exact declared stock string. */
        internal fun version(stock: String): String {
            val literal = stock.trim()
            val digits = if (literal.startsWith('v', ignoreCase = true)) literal.drop(1) else literal
            return when {
                digits.matches(Regex("[0-9]+[.][0-9]+[.][0-9]+")) -> digits
                stock == "SPECIAL_REFUSAL" -> stock // redacted non-stock negative fixture
                else -> ANY
            }
        }

        /** The index of the first row that does not fit the others, and why. A member that nothing refuses has the fault in its last row. */
        private fun fault(rows: List<Revision>, switches: Map<Int, Boolean>): Pair<Int, String>? {
            val all = rows.withIndex().toList()
            fun <K> List<IndexedValue<Revision>>.repeated(key: (Revision) -> K): IndexedValue<Revision>? = mutableSetOf<K>().let { seen -> firstOrNull { !seen.add(key(it.value)) } }
            all.repeated { it.source }?.let { return it.index to "ambiguous rule source" }
            for (group in all.groupBy { it.value.profile to it.value.member }.values) {
                group.repeated { it.version }?.let { return it.index to "conflicting revision" }
                val (index, refusal) = group.firstOrNull { it.value.version == ANY } ?: group.last()
                if (refusal.version != ANY || refusal.outcome != Verdict.REFUSE) return index to "missing refusal"
            }
            return all.firstOrNull { (_, row) -> if (row.outcome == null) row.switch !in switches else row.outcome !in setOf(Verdict.LIVE, Verdict.DRY, Verdict.REFUSE) || row.switch != 0 }
                ?.let { it.index to "unknown switch" }
        }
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
