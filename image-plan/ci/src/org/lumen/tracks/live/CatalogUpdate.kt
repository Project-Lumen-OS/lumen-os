// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.live

import java.security.MessageDigest
import java.util.Collections
import java.util.HexFormat

private val fixtureToken = Regex("[A-Za-z0-9._-]{1,128}")

// Synthetic values only; these types neither admit targets nor elect eligible releases.
data class BetaTarget(val model: String, val stock: String) {
    init { require(fixtureToken.matches(model) && fixtureToken.matches(stock)) }
}

data class LiveBeta(val number: Int, val imageId: String) {
    init { require(number > 0 && fixtureToken.matches(imageId)) }
}

enum class CatalogName(val jsonFile: String) {
    V1("catalog.json"), V2("catalog-v2.json"), V3("catalog-v3.json"),
}

data class PairRevision(val catalog: CatalogName, val serial: Long, val jsonSha256: String)

internal fun <K, V> frozen(map: Map<K, V>): Map<K, V> = Collections.unmodifiableMap(LinkedHashMap(map))

class CatalogDocument private constructor(val serial: Long, slots: Map<BetaTarget, LiveBeta>) {
    init { require(serial >= 0) }
    val slots: Map<BetaTarget, LiveBeta> = frozen(slots)

    /** Canonical local fixture bytes, NOT a production catalog schema. */
    fun fixtureJson(): ByteArray = buildString {
        append("{\"serial\":").append(serial).append(",\"beta\":[")
        slots.entries.sortedWith(compareBy({ it.key.model }, { it.key.stock }))
            .forEachIndexed { index, (target, beta) ->
                if (index > 0) append(',')
                append("{\"model\":\"").append(target.model).append("\",\"stock\":\"").append(target.stock)
                append("\",\"version\":").append(beta.number).append(",\"image\":\"").append(beta.imageId)
                append("\"}")
            }
        append("]}\n")
    }.encodeToByteArray()

    internal fun revision(name: CatalogName): PairRevision = PairRevision(
        name, serial, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(fixtureJson())),
    )

    companion object {
        fun fixture(serial: Long, slots: Map<BetaTarget, LiveBeta>): CatalogDocument = CatalogDocument(serial, slots)
    }
}

class CatalogHead private constructor(documents: Map<CatalogName, CatalogDocument>) {
    init { require(documents.isNotEmpty()) }
    val documents: Map<CatalogName, CatalogDocument> = frozen(documents)
    val version: Map<CatalogName, PairRevision> = frozen(this.documents.mapValues { (name, doc) -> doc.revision(name) })

    companion object {
        fun fixture(documents: Map<CatalogName, CatalogDocument>): CatalogHead = CatalogHead(documents)
    }
}

/** A fresh, already verified cilive decision bound to the exact head used for planning.
 * `before` lists precisely the affected names; null value means known absent, not a read error.
 */
class ReconciledEdit(
    base: Map<CatalogName, PairRevision>, val target: BetaTarget,
    before: Map<CatalogName, LiveBeta?>, val desired: LiveBeta,
) {
    val base = frozen(base)
    val before = frozen(before)
}

enum class EvidenceVerdict { VERIFIED, REJECTED, UNKNOWN }

/** Trusted input to the local model; not a signature, nor a signature verifier. */
data class PairEvidence(val revision: PairRevision, val signatureCheck: EvidenceVerdict)

internal fun pairsMatch(expected: Map<CatalogName, PairRevision>, observed: Map<CatalogName, PairEvidence>): Boolean =
    expected.isNotEmpty() && observed.keys == expected.keys && expected.all { (name, revision) ->
        observed[name] == PairEvidence(revision, EvidenceVerdict.VERIFIED)
    }

// Handle scoped to this writer instance. Identity, rather than a reusable numeric id, gates completion.
class PendingPair internal constructor(
    val base: CatalogHead, internal val candidate: CatalogHead, names: Set<CatalogName>,
) {
    val expectedPairs = frozen(candidate.version.filterKeys { it in names })
    // Copies of candidate bytes for the local JSON-written / signature-missing observation.
    fun stagedJson(name: CatalogName): ByteArray? =
        if (name in expectedPairs) candidate.documents.getValue(name).fixtureJson() else null
}

enum class UpdateBlock { UNKNOWN_INPUT, BASE_CHANGED, PAIR_PENDING, SLOT_CHANGED, SERIAL_EXHAUSTED }

sealed interface PrepareResult {
    data class Staged(val pending: PendingPair) : PrepareResult
    data class Unchanged(val head: CatalogHead) : PrepareResult
    data class Blocked(val reason: UpdateBlock) : PrepareResult
}

sealed interface CommitResult {
    data class Committed(val head: CatalogHead) : CommitResult
    data object NotCurrentAttempt : CommitResult
    data object BaseChanged : CommitResult
    data object PairNotVerified : CommitResult
}

/** One local fixture writer. Staging never changes the head readers see. No files, signing or remote I/O. */
class LocalLiveCatalog(initial: CatalogHead) {
    private var published = initial
    private var pending: PendingPair? = null

    @Synchronized fun head(): CatalogHead = published
    @Synchronized fun interruptedPair(): PendingPair? = pending

    @Synchronized fun prepare(edit: ReconciledEdit?): PrepareResult {
        fun blocked(reason: UpdateBlock) = PrepareResult.Blocked(reason)
        if (edit == null || edit.base.isEmpty() || edit.before.isEmpty()) return blocked(UpdateBlock.UNKNOWN_INPUT)
        if (edit.base != published.version) return blocked(UpdateBlock.BASE_CHANGED)
        if (pending != null) return blocked(UpdateBlock.PAIR_PENDING)
        if (!published.documents.keys.containsAll(edit.before.keys)) return blocked(UpdateBlock.UNKNOWN_INPUT)
        if (edit.before.any { (name, before) -> published.documents.getValue(name).slots[edit.target] != before }) {
            return blocked(UpdateBlock.SLOT_CHANGED)
        }
        val changed = edit.before.filterValues { it != edit.desired }.keys
        if (changed.isEmpty()) return PrepareResult.Unchanged(published)
        if (changed.any { published.documents.getValue(it).serial == Long.MAX_VALUE }) {
            return blocked(UpdateBlock.SERIAL_EXHAUSTED)
        }
        val docs = published.documents.mapValues { (name, doc) ->
            if (name !in changed) doc else CatalogDocument.fixture(doc.serial + 1, doc.slots + (edit.target to edit.desired))
        }
        val attempt = PendingPair(published, CatalogHead.fixture(docs), changed)
        pending = attempt
        return PrepareResult.Staged(attempt)
    }

    @Synchronized fun finish(attempt: PendingPair, evidence: Map<CatalogName, PairEvidence>): CommitResult {
        if (pending !== attempt) return CommitResult.NotCurrentAttempt
        if (published.version != attempt.base.version) return CommitResult.BaseChanged
        if (!pairsMatch(attempt.expectedPairs, evidence)) return CommitResult.PairNotVerified
        published = attempt.candidate
        pending = null
        return CommitResult.Committed(published)
    }

    @Synchronized fun abandon(attempt: PendingPair): Boolean {
        if (pending !== attempt) return false
        pending = null
        return true
    }

    @Synchronized fun assess(request: ReadinessRequest, observations: ReadinessObservations?): ReadinessDecision =
        if (pending != null) ReadinessDecision.Waiting(ReadinessBlock.PAIR_PENDING)
        else assessPublishedHead(published, request, observations)
}
