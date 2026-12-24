// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.otastable

import org.lumen.imageplan.Registry
import org.lumen.tracks.releasepick.ModelStock

/** One public release as the release index lists it. */
internal data class IndexedRelease(val label: String, val kind: ReleaseKind, val code: Int)

/**
 * Every public release of [line], read at [revision] from a source other than the history under review.
 * [LineHistory.complete] is only the word of whoever filled the history in. This list has to confirm it.
 */
internal data class ReleaseIndex(
    val line: ModelStock, val origin: Origin, val revision: String?, val head: String?,
    val releases: List<IndexedRelease>,
) {
    /** Null confirms nothing: the list is outdated or has rows that do not identify a release. */
    fun proven(): Map<String, List<IndexedRelease>>? {
        if (revision.isNullOrBlank() || revision != head) return null
        if (releases.any { it.label.isBlank() || it.code <= 0 }) return null
        return releases.distinct().groupBy(IndexedRelease::label)
    }
}

/** Doubts about the evidence itself. Reasons that concern the client or the packages stay in [Block]. */
internal enum class Gap {
    HISTORY_PAIR_MISMATCH, INDEX_PAIR_MISMATCH, INDEX_UNPROVEN, UPDATER_UNCONFIRMED,
    NOT_IN_HISTORY, NOT_IN_INDEX, RECORDS_DISAGREE, OFFERED_BETA_UNRECORDED,
}

internal sealed interface CoverageVerdict {
    /** Published records only. Every public beta and RC of the pair sees this Stable. Not a release permit. */
    data class AllCovered(val code: Int, val releases: Set<String>) : CoverageVerdict

    /** The rules held on test data. Says nothing about any published release. */
    data class RulesHoldOnTestData(val code: Int, val releases: Set<String>) : CoverageVerdict

    /**
     * [gaps] name the releases involved, or none when the doubt concerns the pair as a whole.
     * [line] and [builds] are the reasons given by [assessLine]. The [passing] releases have no
     * objection of their own, which is a diagnostic and approves nothing.
     */
    data class Refused(
        val gaps: Map<Gap, Set<String>>, val line: Set<Block> = emptySet(),
        val builds: Map<String, Set<Block>> = emptyMap(), val passing: Set<String> = emptySet(),
    ) : CoverageVerdict
}

/**
 * Every public beta and RC of [line] must see Stable, whatever [LineHistory.claimed] says.
 * A claim can only add a release that nobody recorded, which is one more reason to refuse.
 */
internal fun assessCoverage(
    registry: Registry, line: ModelStock, history: LineHistory, index: ReleaseIndex, feed: Feed,
): CoverageVerdict {
    // Reasons computed for another pair would mislead, so there is no partial result here.
    if (history.line != line) return CoverageVerdict.Refused(mapOf(Gap.HISTORY_PAIR_MISMATCH to emptySet()))

    val indexed = if (index.line == line) index.proven() else null
    val listed = indexed.orEmpty().values.flatten()
    val affected = buildSet {
        for (build in history.builds) if (build.kind != ReleaseKind.STABLE) add(build.label)
        for (row in listed) if (row.kind != ReleaseKind.STABLE) add(row.label)
        addAll(history.claimed - history.builds.map { it.label }.toSet() - listed.map { it.label }.toSet())
    }
    val gaps = buildMap {
        if (index.line != line) put(Gap.INDEX_PAIR_MISMATCH, emptySet())
        else if (indexed == null) put(Gap.INDEX_UNPROVEN, emptySet())
        else putAll(compare(history, indexed))
        putAll(offeredBeta(history, feed))
        if (updaterUnconfirmed(registry, line)) put(Gap.UPDATER_UNCONFIRMED, affected)
    }
    val doubtful = gaps.values.flatten().toSet()
    val verdict = assessLine(registry, history.copy(claimed = affected), feed)
    if (verdict is LineVerdict.Blocked) {
        return CoverageVerdict.Refused(gaps, verdict.line, verdict.builds, affected - verdict.builds.keys - doubtful)
    }
    if (gaps.isNotEmpty()) return CoverageVerdict.Refused(gaps, passing = affected - doubtful)
    return when (verdict) {
        is LineVerdict.StableVisible ->
            if (index.origin == Origin.PUBLISHED) CoverageVerdict.AllCovered(verdict.code, verdict.from)
            else CoverageVerdict.RulesHoldOnTestData(verdict.code, verdict.from)
        is LineVerdict.RulesHoldOnTestData -> CoverageVerdict.RulesHoldOnTestData(verdict.code, verdict.from)
    }
}

/**
 * The build list says what a new image would contain, not what the public releases installed. Without the
 * Updater in the device list nothing shows that they have a client that could see Stable at all.
 */
private fun updaterUnconfirmed(registry: Registry, line: ModelStock) =
    registry.profiles.values.any { line.model in it.members && "LumenUpdater" !in it.apps.device }

private fun compare(history: LineHistory, indexed: Map<String, List<IndexedRelease>>): Map<Gap, Set<String>> {
    val recorded = history.builds.groupBy(PublicBuild::label)
    val disagree = recorded.filter { (label, builds) ->
        val rows = indexed[label] ?: return@filter false
        // An unrecorded code is a missing fact, reported as such by assessLine, not a contradiction.
        rows.size > 1 || builds.any { it.kind != rows[0].kind || (it.code is BuildCode.Recorded && it.code.value != rows[0].code) }
    }
    return mapOf(
        Gap.NOT_IN_HISTORY to indexed.keys - recorded.keys,
        Gap.NOT_IN_INDEX to recorded.keys - indexed.keys,
        Gap.RECORDS_DISAGREE to disagree.keys,
    ).filterValues { it.isNotEmpty() }
}

/** An older Stable can share a code with a beta. Its record does not account for the beta on offer. */
private fun offeredBeta(history: LineHistory, feed: Feed): Map<Gap, Set<String>> {
    val offered = feed.beta.proven(ClientRules.BETA)?.singleOrNull()?.code ?: return emptyMap()
    val owners = history.builds.filter { (it.code as? BuildCode.Recorded)?.value == offered }
    if (owners.any { it.kind != ReleaseKind.STABLE }) return emptyMap()
    return mapOf(Gap.OFFERED_BETA_UNRECORDED to owners.map { it.label }.toSet())
}
