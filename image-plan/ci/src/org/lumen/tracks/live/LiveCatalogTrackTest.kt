// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.live

import org.lumen.tracks.live.CatalogName.V1
import org.lumen.tracks.live.CatalogName.V2
import org.lumen.tracks.live.CatalogName.V3
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.system.exitProcess

private val h0063 = BetaTarget("H0063", "fixture-stock-a")
private val second = BetaTarget("fixture-model-b", "fixture-stock-b")
private val oldBeta = LiveBeta(25, "fixture-h0063-25")
private val newBeta = LiveBeta(26, "fixture-h0063-26")
private val secondBeta = LiveBeta(4, "fixture-b-4")

private fun baseline(v2AlreadyNew: Boolean = false): CatalogHead = CatalogHead.fixture(
    mapOf(
        V1 to CatalogDocument.fixture(10, mapOf(h0063 to oldBeta)),
        V2 to CatalogDocument.fixture(20, mapOf(h0063 to if (v2AlreadyNew) newBeta else oldBeta)),
        V3 to CatalogDocument.fixture(30, emptyMap()),
    ),
)

private fun plan(head: CatalogHead, target: BetaTarget, beta: LiveBeta, vararg names: CatalogName) =
    ReconciledEdit(head.version, target, names.associateWith { head.documents.getValue(it).slots[target] }, beta)

private fun verified(revisions: Map<CatalogName, PairRevision>) =
    revisions.mapValues { (_, revision) -> PairEvidence(revision, EvidenceVerdict.VERIFIED) }

private fun publish(catalog: LocalLiveCatalog, plan: ReconciledEdit): CatalogHead {
    val staged = (catalog.prepare(plan) as PrepareResult.Staged).pending
    return (catalog.finish(staged, verified(staged.expectedPairs)) as CommitResult.Committed).head
}

private fun competingChanges() {
    val base = baseline()
    val catalog = LocalLiveCatalog(base)
    // Deterministic interleaving: both plans read before A takes the single writer slot.
    val a = plan(catalog.head(), h0063, newBeta, V1)
    val b = plan(catalog.head(), second, secondBeta, V1, V2)
    val aStage = (catalog.prepare(a) as PrepareResult.Staged).pending
    check(catalog.prepare(b) == PrepareResult.Blocked(UpdateBlock.PAIR_PENDING))
    val aHead = (catalog.finish(aStage, verified(aStage.expectedPairs)) as CommitResult.Committed).head
    check(catalog.prepare(b) == PrepareResult.Blocked(UpdateBlock.BASE_CHANGED))
    check(catalog.head() === aHead && catalog.interruptedPair() == null)
    val final = publish(catalog, plan(catalog.head(), second, secondBeta, V1, V2))
    check(final.documents.getValue(V1).slots == mapOf(h0063 to newBeta, second to secondBeta))
    check(final.documents.getValue(V2).slots == mapOf(h0063 to oldBeta, second to secondBeta))
    check(final.documents.getValue(V1).serial == 12L && final.documents.getValue(V2).serial == 21L)
    check(final.version[V3] == base.version[V3])
}

private fun baseVersion() {
    val base = baseline()
    val catalog = LocalLiveCatalog(base)
    val wrongBytes = CatalogHead.fixture(base.documents + (V3 to CatalogDocument.fixture(30, mapOf(second to secondBeta))))
    check(wrongBytes.version.getValue(V3).serial == base.version.getValue(V3).serial)
    check(wrongBytes.version.getValue(V3).jsonSha256 != base.version.getValue(V3).jsonSha256)
    check(catalog.prepare(plan(wrongBytes, h0063, newBeta, V1)) == PrepareResult.Blocked(UpdateBlock.BASE_CHANGED))
    check(catalog.prepare(ReconciledEdit(base.version - V3, h0063, mapOf(V1 to oldBeta), newBeta)) ==
        PrepareResult.Blocked(UpdateBlock.BASE_CHANGED))
    check(catalog.prepare(ReconciledEdit(base.version, h0063, mapOf(V1 to null), newBeta)) ==
        PrepareResult.Blocked(UpdateBlock.SLOT_CHANGED))
    check(catalog.head() === base && catalog.interruptedPair() == null)
    val left = CatalogDocument.fixture(5, linkedMapOf(h0063 to oldBeta, second to secondBeta))
    val right = CatalogDocument.fixture(5, linkedMapOf(second to secondBeta, h0063 to oldBeta))
    check(left.fixtureJson().contentEquals(right.fixtureJson()))
}

private fun unchangedRepeat() {
    val base = baseline(v2AlreadyNew = true)
    val catalog = LocalLiveCatalog(base)
    val updated = publish(catalog, plan(base, h0063, newBeta, V1, V2))
    check(updated.version.getValue(V1).serial == 11L)
    check(updated.version.getValue(V2) == base.version.getValue(V2))
    check(updated.version.getValue(V3) == base.version.getValue(V3))
    val bytesBeforeRepeat = updated.documents.mapValues { (_, doc) -> doc.fixtureJson() }
    repeat(2) {
        val result = catalog.prepare(plan(catalog.head(), h0063, newBeta, V1, V2))
        check(result == PrepareResult.Unchanged(updated) && catalog.interruptedPair() == null)
        check(catalog.head().version == updated.version)
        check(catalog.head().documents.all { (name, doc) -> doc.fixtureJson().contentEquals(bytesBeforeRepeat.getValue(name)) })
    }
}

private fun splitWrite() {
    val base = baseline()
    val catalog = LocalLiveCatalog(base)
    val update = plan(base, h0063, newBeta, V1, V2)
    val staged = (catalog.prepare(update) as PrepareResult.Staged).pending
    val bytes = checkNotNull(staged.stagedJson(V1))
    val sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
    check(sha == staged.expectedPairs.getValue(V1).jsonSha256)
    check(!bytes.contentEquals(base.documents.getValue(V1).fixtureJson()) && staged.stagedJson(V3) == null)
    // Stop after staged JSON with no signature evidence; even one validated pair cannot publish the batch.
    check(catalog.finish(staged, emptyMap()) == CommitResult.PairNotVerified)
    val good = verified(staged.expectedPairs)
    check(catalog.finish(staged, good - V2) == CommitResult.PairNotVerified)
    check(catalog.finish(staged, good + (V2 to good.getValue(V1))) == CommitResult.PairNotVerified)
    check(catalog.finish(staged, good + (V2 to PairEvidence(base.version.getValue(V2), EvidenceVerdict.VERIFIED))) ==
        CommitResult.PairNotVerified)
    check(catalog.head() === base && catalog.interruptedPair() === staged)
    val priorRequest = request(base, oldBeta)
    check(catalog.assess(priorRequest, observed(base, oldBeta)) == ReadinessDecision.Waiting(ReadinessBlock.PAIR_PENDING))
    val resumed = checkNotNull(catalog.interruptedPair())
    val committed = (catalog.finish(resumed, good) as CommitResult.Committed).head
    check(committed.version.filterKeys { it != V3 } == staged.expectedPairs)
    check(catalog.finish(resumed, good) == CommitResult.NotCurrentAttempt && catalog.interruptedPair() == null)

    val retryStore = LocalLiveCatalog(base)
    val discarded = (retryStore.prepare(update) as PrepareResult.Staged).pending
    check(retryStore.abandon(discarded) && !retryStore.abandon(discarded) && retryStore.head() === base)
    val retry = (retryStore.prepare(update) as PrepareResult.Staged).pending
    check(retry.expectedPairs == discarded.expectedPairs)
    check(retryStore.finish(discarded, good) == CommitResult.NotCurrentAttempt)
    check(retryStore.finish(retry, good) is CommitResult.Committed)
}

private val clients = mapOf("1.0.14" to V1, "1.0.16" to V2)
private fun request(head: CatalogHead, beta: LiveBeta = newBeta) =
    ReadinessRequest(head.version, h0063, beta, setOf(V1, V2), clients)

private fun observed(head: CatalogHead, beta: LiveBeta = newBeta) = ReadinessObservations(
    verified(head.version.filterKeys { it != V3 }),
    clients.mapValues { (_, catalog) -> ColdStartObservation(h0063, head.version.getValue(catalog), beta, EvidenceVerdict.VERIFIED) },
)

private fun h0063StaleCache(): ReadinessDecision {
    val base = baseline()
    val catalog = LocalLiveCatalog(base)
    val updated = publish(catalog, plan(base, h0063, newBeta, V1, V2))
    val requested = request(updated)
    val fresh = observed(updated)
    check(catalog.assess(requested, fresh) == ReadinessDecision.ObservationsMatch)
    val old = observed(base, oldBeta)
    for (client in clients.keys) {
        val stale = fresh.clients + (client to old.clients.getValue(client))
        check(catalog.assess(requested, ReadinessObservations(fresh.readBack, stale)) ==
            ReadinessDecision.Waiting(ReadinessBlock.STALE_OR_WRONG_CLIENT_RESULT))
        val wrongSelection = fresh.clients + (client to fresh.clients.getValue(client).copy(selected = oldBeta))
        check(catalog.assess(requested, ReadinessObservations(fresh.readBack, wrongSelection)) ==
            ReadinessDecision.Waiting(ReadinessBlock.STALE_OR_WRONG_CLIENT_RESULT))
    }
    // A cached beta25 even with a correct beta26 read-back must reject readiness.
    return catalog.assess(requested, ReadinessObservations(fresh.readBack, old.clients))
}

private fun unknownEvidence() {
    val base = baseline()
    val catalog = LocalLiveCatalog(base)
    check(catalog.prepare(null) == PrepareResult.Blocked(UpdateBlock.UNKNOWN_INPUT))
    val head = publish(catalog, plan(base, h0063, newBeta, V1, V2))
    val requested = request(head)
    val obs = observed(head)
    fun checkReadBack(readBack: Map<CatalogName, PairEvidence>) {
        check(catalog.assess(requested, ReadinessObservations(readBack, obs.clients)) ==
            ReadinessDecision.Waiting(ReadinessBlock.UNVERIFIED_READ_BACK))
    }
    check(catalog.assess(requested, null) == ReadinessDecision.Waiting(ReadinessBlock.UNVERIFIED_READ_BACK))
    checkReadBack(obs.readBack - V1)
    checkReadBack(obs.readBack + (V1 to obs.readBack.getValue(V1).copy(signatureCheck = EvidenceVerdict.UNKNOWN)))
    checkReadBack(obs.readBack + (V1 to obs.readBack.getValue(V1).copy(signatureCheck = EvidenceVerdict.REJECTED)))
    checkReadBack(obs.readBack + (V1 to PairEvidence(base.version.getValue(V1), EvidenceVerdict.VERIFIED)))
    check(catalog.assess(requested, ReadinessObservations(obs.readBack, obs.clients - "1.0.16")) ==
        ReadinessDecision.Waiting(ReadinessBlock.INCOMPLETE_CLIENT_OBSERVATIONS))
    val current = obs.clients.getValue("1.0.16")
    for (unknown in listOf(current.copy(revision = null), current.copy(selected = null),
        current.copy(coldStartWithPriorCache = EvidenceVerdict.UNKNOWN))) {
        check(catalog.assess(requested, ReadinessObservations(obs.readBack, obs.clients + ("1.0.16" to unknown))) ==
            ReadinessDecision.Waiting(ReadinessBlock.UNVERIFIED_COLD_START))
    }
    val noClients = ReadinessRequest(head.version, h0063, newBeta, setOf(V1, V2), emptyMap())
    check(catalog.assess(noClients, obs) == ReadinessDecision.Waiting(ReadinessBlock.UNKNOWN_REQUEST))
    publish(catalog, plan(head, second, secondBeta, V3))
    check(catalog.assess(requested, obs) == ReadinessDecision.Waiting(ReadinessBlock.HEAD_CHANGED))
}

fun main(args: Array<String>) {
    val test = args.singleOrNull()
    when (test) {
        "competing-changes" -> competingChanges()
        "base-version" -> baseVersion()
        "unchanged-repeat" -> unchangedRepeat()
        "split-write" -> splitWrite()
        "unknown-evidence" -> unknownEvidence()
        "h0063-stale-cache" -> {
            val decision = h0063StaleCache()
            check(decision == ReadinessDecision.Waiting(ReadinessBlock.STALE_OR_WRONG_CLIENT_RESULT))
            println("EXPECTED_REJECTION $test $decision")
            exitProcess(3)
        }
        else -> error("Exactly one known 06L case is required")
    }
    println("ASSERTIONS_OK $test")
}
