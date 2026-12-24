// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.live

import org.lumen.tracks.releasepick.LiveCandidates
import org.lumen.tracks.releasepick.ModelStock
import org.lumen.tracks.releasepick.StableVersion

data class LiveOffer<V : Comparable<V>>(val version: V, val image: String)

/** What one client's reader decodes from one catalog. A view for checks, NOT a document schema. The version of a beta is its code.
 * A null [stable] means this reader cannot express Stable at all, unlike an empty map.
 */
data class ClientView(
    val beta: Map<ModelStock, LiveOffer<Long>>, val stable: Map<ModelStock, LiveOffer<StableVersion>>?,
)

/** The local fixture document carries betas only; this tree does not show how the real catalogs carry Stable. */
fun CatalogDocument.clientView(): ClientView = ClientView(
    slots.entries.associate { (key, beta) ->
        ModelStock(key.model, key.stock) to LiveOffer(beta.number.toLong(), beta.imageId)
    },
    stable = null,
)

enum class StepBlock {
    UNVERIFIED_READ_BACK, STABLE_NOT_ADMITTED, STABLE_NOT_EXPRESSIBLE, STABLE_WITHDRAWN,
    NO_COMPATIBLE_RELEASE, BETA_CLOSED, ROLLBACK, COLLISION,
}

sealed interface LiveStep {
    data class OfferBeta(val offer: LiveOffer<Long>) : LiveStep
    data class OfferStable(val offer: LiveOffer<StableVersion>) : LiveStep
    /** Ends one pair's beta offer in one catalog. Releases, files and every other pair stay. */
    data class RetireBeta(val retired: LiveOffer<Long>, val stable: LiveOffer<StableVersion>) : LiveStep
    data object Settled : LiveStep
    data class Waiting(val reason: StepBlock) : LiveStep
}

// One type parameter: the code of a beta cannot be compared with the three numbers of a Stable, only with the code of that.
private fun <V : Comparable<V>> refusal(current: LiveOffer<V>?, next: LiveOffer<V>): StepBlock? = when {
    current == null || next == current || next.version > current.version -> null
    next.version < current.version -> StepBlock.ROLLBACK
    else -> StepBlock.COLLISION
}

/** The next step for one pair in one catalog, recomputed from its re-read after every write or event. Writes nothing.
 * A client with a saved Beta choice takes any compatible beta over Stable. Stable is therefore offered first, and beta
 * retired only once the same catalog reads Stable back: keeping beta hides Stable, removing it early leaves no offer.
 * A beta with a higher code than the Stable, one of a higher number, is offered beside it: only who follows betas takes it.
 * [betaOpen] is the owner's decision for pairs without Stable, never inferred from releases or events.
 */
fun planLiveStep(
    view: ClientView, readBack: EvidenceVerdict, target: ModelStock, candidates: LiveCandidates, betaOpen: Boolean,
): LiveStep {
    fun wait(reason: StepBlock) = LiveStep.Waiting(reason)
    if (readBack != EvidenceVerdict.VERIFIED) return wait(StepBlock.UNVERIFIED_READ_BACK)
    val shown = view.stable?.get(target)
    val current = view.beta[target]
    val stable = candidates.stable?.let { LiveOffer(it.version, it.liveImage) }
    if (stable != null) {
        // Beta admission is no substitute: the whole offer stays as it is.
        if (!candidates.stableAdmitted) return wait(StepBlock.STABLE_NOT_ADMITTED)
        if (view.stable == null) return wait(StepBlock.STABLE_NOT_EXPRESSIBLE)
        refusal(shown, stable)?.let { return wait(it) }
        if (stable != shown) return LiveStep.OfferStable(stable)
        val end = candidates.stable.code
        fun after(beta: Long?) = end != null && beta != null && beta > end
        if (!after(current?.version) && !(betaOpen && after(candidates.beta?.number)))
            return current?.let { LiveStep.RetireBeta(it, stable) } ?: LiveStep.Settled
    }
    // A pair that already shows Stable never returns to beta on its own.
    else if (shown != null) return wait(StepBlock.STABLE_WITHDRAWN)
    val beta = candidates.beta?.let { LiveOffer(it.number, it.liveImage) } ?: return wait(StepBlock.NO_COMPATIBLE_RELEASE)
    if (!betaOpen) return wait(StepBlock.BETA_CLOSED)
    refusal(current, beta)?.let { return wait(it) }
    return if (beta == current) LiveStep.Settled else LiveStep.OfferBeta(beta)
}

private fun ClientView.after(target: ModelStock, step: LiveStep): ClientView = when (step) {
    is LiveStep.OfferBeta -> copy(beta = beta + (target to step.offer))
    is LiveStep.OfferStable -> copy(stable = checkNotNull(stable) + (target to step.offer))
    is LiveStep.RetireBeta -> copy(beta = beta - target)
    LiveStep.Settled, is LiveStep.Waiting -> this
}

/** One write for one model in one catalog. A null [expected] means the reader would reject the result: hold it. */
class ModelWrite internal constructor(val steps: Map<ModelStock, LiveStep>, val expected: ClientView?) {
    /** Rejects a stale cache and an encoder that drops other stocks or models along with the retired beta. */
    fun confirmed(reread: ClientView, readBack: EvidenceVerdict): Boolean =
        readBack == EvidenceVerdict.VERIFIED && expected != null && reread == expected
}

/** Plans every stock of one model together. The real reader is reported to refuse a second build of the same channel
 * for a model, so stocks cannot show different releases of one channel. Stable is written on its own first; beta
 * offers change only after it is read back.
 */
fun planModelWrite(
    view: ClientView, readBack: EvidenceVerdict, candidates: Map<ModelStock, LiveCandidates>, betaOpen: Boolean,
): ModelWrite {
    val model = requireNotNull(candidates.keys.map(ModelStock::model).distinct().singleOrNull()) { "one model per write" }
    val steps = candidates.mapValues { (pair, found) -> planLiveStep(view, readBack, pair, found, betaOpen) }
    val now = steps.filterValues { it is LiveStep.OfferStable }.ifEmpty { steps }
    val next = now.entries.fold(view) { acc, (pair, step) -> acc.after(pair, step) }
    val single = listOf(next.beta, next.stable.orEmpty()).all { offers ->
        offers.filterKeys { it.model == model }.values.distinct().size <= 1
    }
    return ModelWrite(now, next.takeIf { single })
}
