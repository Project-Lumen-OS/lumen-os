// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.stableready

import org.lumen.tracks.live.CatalogName
import org.lumen.tracks.live.ClientView
import org.lumen.tracks.live.EvidenceVerdict
import org.lumen.tracks.live.LiveOffer
import org.lumen.tracks.live.PairEvidence
import org.lumen.tracks.live.PairRevision
import org.lumen.tracks.live.pairsMatch
import org.lumen.tracks.releasepick.LiveCandidates
import org.lumen.tracks.releasepick.ModelStock
import org.lumen.tracks.releasepick.StableVersion
import org.lumen.tracks.stableready.StableIssue.*

/** The channel setting saved on a client. DEFAULT: the user never chose one. */
internal enum class SavedChannel { BETA, DEFAULT }

/** Whether a pair may be installed permanently. Seeing a compatible trial Live image neither grants nor needs this. */
internal enum class PermanentInstall { ALLOWED, FORBIDDEN }

/** Compared, never interpreted. An empty [other] is a known answer, like in StoreState.rights. */
internal data class PairRights(val install: PermanentInstall, val other: Set<String>)

/** One catalog as its reader decoded it, bound to the revision and signature check of the same bytes. [view] cannot
 * express rights, so they are observed next to it. A pair absent from [rights] is unknown, not forbidden.
 */
internal data class CatalogRead(
    val evidence: PairEvidence, val view: ClientView, val rights: Map<ModelStock, PairRights>,
)

/** What must hold. Policy and the declared client list state it before anything is observed; nothing here may be
 * filled in from the answers. [catalogs] are the mandatory catalog versions, [head] their finished writes, [before] the
 * last verified read of each one before the transition, which is also the cache an old client still holds.
 */
internal data class StableRequest(
    val pairs: Map<ModelStock, LiveOffer<StableVersion>>,
    val catalogs: Set<CatalogName>,
    val clients: Map<String, CatalogName>,
    val head: Map<CatalogName, PairRevision>,
    val before: Map<CatalogName, CatalogRead>,
)

internal data class ClientRun(val client: String, val saved: SavedChannel, val pair: ModelStock)

/** One restart over the [cached] catalog, without a manual channel change. [selected] is the trial image the client
 * shows, [install] what it lets the user do beyond the trial. A null field means it was not observed.
 */
internal data class StableColdStart(
    val verdict: EvidenceVerdict, val cached: PairRevision?, val loaded: PairRevision?,
    val selected: LiveOffer<*>?, val install: PermanentInstall?, val savedAfter: SavedChannel?,
)

/** [candidates] are picked again for this check: a release can be withdrawn after the catalogs were written. */
internal data class StableObservations(
    val candidates: Map<ModelStock, LiveCandidates>,
    val catalogs: Map<CatalogName, CatalogRead>,
    val coldStarts: Map<ClientRun, StableColdStart>,
)

internal enum class StableIssue {
    INCOMPLETE_REQUEST, NO_OBSERVATIONS, MISSING_OBSERVATION, UNREQUESTED_OBSERVATION,
    STABLE_NOT_ADMITTED, STABLE_NOT_PROVEN, RELEASE_CHANGED,
    REVISION_NOT_ADVANCED, UNVERIFIED_READ_BACK, STABLE_NOT_OFFERED, BETA_STILL_OFFERED, NEIGHBOUR_CHANGED,
    PERMANENT_INSTALL_CHANGED, RIGHTS_CHANGED,
    UNVERIFIED_COLD_START, PRIOR_CACHE_NOT_USED, STALE_CATALOG, WRONG_SELECTION, SAVED_CHANNEL_CHANGED,
}

internal data class StableFinding(
    val issue: StableIssue, val pair: ModelStock? = null, val catalog: CatalogName? = null, val run: ClientRun? = null,
)

private fun ClientView.pairs(): Set<ModelStock> = beta.keys + stable.orEmpty().keys

/** Both catalog versions are mandatory and each has a declared reader, so a shorter request is a mistake, not a policy. */
private fun StableRequest.isComplete(): Boolean =
    pairs.isNotEmpty() && catalogs.size >= 2 && clients.keys.none(String::isBlank) &&
        clients.values.toSet() == catalogs && head.keys == catalogs && before.keys == catalogs &&
        before.all { (name, old) ->
            head.getValue(name).catalog == name && old.evidence.revision.catalog == name &&
                old.evidence.signatureCheck == EvidenceVerdict.VERIFIED &&
                old.rights.keys.containsAll(old.view.pairs() + pairs.keys)
        }

/** Compares normalized observations of one Beta to Stable transition with the request. Empty means only that these
 * observations match: not release readiness, nor permission to publish or announce.
 *
 * A planner step is deliberately no input. ModelWrite.confirmed also holds after Waiting left everything as it was, and
 * Settled also describes a pair that stays on beta. Only the state itself shows a finished transition.
 */
internal fun compareStableTransition(request: StableRequest?, observed: StableObservations?): Set<StableFinding> = buildSet {
    if (request == null || !request.isComplete()) {
        add(StableFinding(INCOMPLETE_REQUEST))
        return@buildSet
    }
    if (observed == null) {
        add(StableFinding(NO_OBSERVATIONS))
        return@buildSet
    }
    for ((pair, offer) in request.pairs) compareSource(pair, offer, observed.candidates[pair])
    for (name in request.catalogs) compareCatalog(name, request, observed.catalogs[name])
    val runs = request.clients.keys.flatMap { client ->
        SavedChannel.entries.flatMap { saved -> request.pairs.keys.map { ClientRun(client, saved, it) } }
    }
    for (run in runs) compareColdStart(run, request, observed.coldStarts[run])

    // Answers to some other request say nothing about this one.
    for (pair in observed.candidates.keys - request.pairs.keys) add(StableFinding(UNREQUESTED_OBSERVATION, pair))
    for (name in observed.catalogs.keys - request.catalogs) add(StableFinding(UNREQUESTED_OBSERVATION, catalog = name))
    for (run in observed.coldStarts.keys - runs.toSet()) add(StableFinding(UNREQUESTED_OBSERVATION, run = run))
}

private fun MutableSet<StableFinding>.compareSource(pair: ModelStock, offer: LiveOffer<StableVersion>, found: LiveCandidates?) {
    fun report(issue: StableIssue) = add(StableFinding(issue, pair))
    if (found == null) {
        report(MISSING_OBSERVATION)
        return
    }
    if (!found.stableAdmitted) report(STABLE_NOT_ADMITTED)
    val stable = found.stable
    if (stable == null) report(STABLE_NOT_PROVEN)
    else if (LiveOffer(stable.version, stable.liveImage) != offer) report(RELEASE_CHANGED)
}

private fun MutableSet<StableFinding>.compareCatalog(name: CatalogName, request: StableRequest, now: CatalogRead?) {
    fun report(issue: StableIssue, pair: ModelStock? = null) = add(StableFinding(issue, pair, name))
    val old = request.before.getValue(name)
    val prior = old.evidence.revision
    val expected = request.head.getValue(name)
    // A reused serial or unchanged bytes cannot carry a transition, and would leave no older cache to start from.
    if (expected.serial <= prior.serial || expected.jsonSha256 == prior.jsonSha256) report(REVISION_NOT_ADVANCED)
    if (now == null) {
        report(MISSING_OBSERVATION)
        return
    }
    if (!pairsMatch(mapOf(name to expected), mapOf(name to now.evidence))) {
        report(UNVERIFIED_READ_BACK)
        return
    }
    for ((pair, offer) in request.pairs) {
        if (now.view.stable?.get(pair) != offer) report(STABLE_NOT_OFFERED, pair)
        // A client with a saved Beta choice takes any listed beta over Stable.
        if (pair in now.view.beta) report(BETA_STILL_OFFERED, pair)
    }
    // Other stocks of the same model are neighbours too.
    for (pair in old.view.pairs() + now.view.pairs() - request.pairs.keys) {
        if (now.view.beta[pair] != old.view.beta[pair] || now.view.stable?.get(pair) != old.view.stable?.get(pair)) {
            report(NEIGHBOUR_CHANGED, pair)
        }
    }
    for (pair in old.rights.keys + now.rights.keys) {
        val was = old.rights[pair]
        val shown = now.rights[pair]
        // Forbidden stays forbidden and does not block the trial; allowed stays allowed. Neither follows from the offer.
        if (shown?.install != was?.install) report(PERMANENT_INSTALL_CHANGED, pair)
        if (shown?.other != was?.other) report(RIGHTS_CHANGED, pair)
    }
}

private fun MutableSet<StableFinding>.compareColdStart(run: ClientRun, request: StableRequest, start: StableColdStart?) {
    fun report(issue: StableIssue) = add(StableFinding(issue, run = run))
    val catalog = request.clients.getValue(run.client)
    val old = request.before.getValue(catalog)
    if (start == null) {
        report(MISSING_OBSERVATION)
        return
    }
    if (start.verdict != EvidenceVerdict.VERIFIED) {
        report(UNVERIFIED_COLD_START)
        return
    }
    // Starting from an empty or already current cache proves nothing about an old one.
    if (start.cached != old.evidence.revision) report(PRIOR_CACHE_NOT_USED)
    if (start.loaded != request.head.getValue(catalog)) report(STALE_CATALOG)
    if (start.selected != request.pairs.getValue(run.pair)) report(WRONG_SELECTION)
    if (start.install != old.rights.getValue(run.pair).install) report(PERMANENT_INSTALL_CHANGED)
    if (start.savedAfter != run.saved) report(SAVED_CHANNEL_CHANGED)
}
