// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.live

/** Required clients and variants come from the adapter, never inferred from what happened to be observed. */
class ReadinessRequest(
    expectedHead: Map<CatalogName, PairRevision>, val target: BetaTarget, val expectedBeta: LiveBeta,
    requiredCatalogs: Set<CatalogName>, requiredClients: Map<String, CatalogName>,
) {
    val expectedHead = frozen(expectedHead)
    val requiredCatalogs = frozen(requiredCatalogs.associateWith { Unit }).keys
    val requiredClients = frozen(requiredClients)
}

data class ColdStartObservation(
    val target: BetaTarget,
    val revision: PairRevision?,
    val selected: LiveBeta?,
    val coldStartWithPriorCache: EvidenceVerdict,
)

class ReadinessObservations(readBack: Map<CatalogName, PairEvidence>, clients: Map<String, ColdStartObservation>) {
    val readBack = frozen(readBack)
    val clients = frozen(clients)
}

enum class ReadinessBlock {
    PAIR_PENDING, UNKNOWN_REQUEST, HEAD_CHANGED, UNEXPECTED_HEAD_CONTENT,
    UNVERIFIED_READ_BACK, INCOMPLETE_CLIENT_OBSERVATIONS, UNVERIFIED_COLD_START, STALE_OR_WRONG_CLIENT_RESULT,
}

sealed interface ReadinessDecision {
    /** All requested observations match in the local fixture. No authorization or release verdict. */
    data object ObservationsMatch : ReadinessDecision
    data class Waiting(val reason: ReadinessBlock) : ReadinessDecision
}

internal fun assessPublishedHead(
    head: CatalogHead, request: ReadinessRequest, observations: ReadinessObservations?,
): ReadinessDecision {
    fun wait(reason: ReadinessBlock) = ReadinessDecision.Waiting(reason)
    if (request.expectedHead.isEmpty() || request.requiredCatalogs.isEmpty() || request.requiredClients.isEmpty() ||
        request.requiredClients.keys.any(String::isBlank) ||
        !request.requiredCatalogs.containsAll(request.requiredClients.values) ||
        !request.expectedHead.keys.containsAll(request.requiredCatalogs)
    ) return wait(ReadinessBlock.UNKNOWN_REQUEST)
    if (head.version != request.expectedHead) return wait(ReadinessBlock.HEAD_CHANGED)
    if (request.requiredCatalogs.any { head.documents.getValue(it).slots[request.target] != request.expectedBeta }) {
        return wait(ReadinessBlock.UNEXPECTED_HEAD_CONTENT)
    }
    val required = head.version.filterKeys { it in request.requiredCatalogs }
    if (observations == null || !pairsMatch(required, observations.readBack)) {
        return wait(ReadinessBlock.UNVERIFIED_READ_BACK)
    }
    if (observations.clients.keys != request.requiredClients.keys) {
        return wait(ReadinessBlock.INCOMPLETE_CLIENT_OBSERVATIONS)
    }
    for ((client, catalog) in request.requiredClients) {
        val actual = observations.clients.getValue(client)
        if (actual.coldStartWithPriorCache != EvidenceVerdict.VERIFIED || actual.revision == null || actual.selected == null) {
            return wait(ReadinessBlock.UNVERIFIED_COLD_START)
        }
        if (actual.revision != required.getValue(catalog) || actual.target != request.target || actual.selected != request.expectedBeta) {
            return wait(ReadinessBlock.STALE_OR_WRONG_CLIENT_RESULT)
        }
    }
    return ReadinessDecision.ObservationsMatch
}
