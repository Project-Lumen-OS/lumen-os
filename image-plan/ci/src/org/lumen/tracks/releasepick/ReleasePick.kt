// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.releasepick

import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Profile
import org.lumen.imageplan.Registry
import org.lumen.imageplan.ReleaseVersion
import org.lumen.imageplan.Request
import org.lumen.imageplan.betaCandidates

data class ModelStock(val model: String, val stock: String)

/**
 * The code of the release [name] of this model: the one that it went out with, or the one that its image gets now. The queue of the
 * releases, the pick for Live and its catalog order all releases of a model by it, betas and Stable versions on one scale, as an
 * installed system does. Null for what is no version or has no code.
 */
internal fun Profile.codeOf(name: String): Int? = ReleaseVersion.read(name)?.let { parts.versionCode.before(it) ?: parts.versionCode.inside(it) }

enum class PublicationState { DRAFT, STAGED, HOLD, PUBLISHED, REVOKED }

/** Facts common to both channels. A null [order] marks an invalid version. It orders one channel; a beta and a Stable compare by their codes. */
sealed interface LiveRelease<V : Comparable<V>> {
    val tag: String
    val state: PublicationState
    /** Exact pairs attested by the upstream verifier, each bound to its verified Live image reference. */
    val verifiedLiveImages: Map<ModelStock, String>
    val order: V?
}

/**
 * Beta release from the current source-of-truth snapshot, not an event payload. [number] is the code of its version, not the number of the
 * beta: 1.0.11-beta1 is newer than 1.0.10-beta49. The neutral releases of ciRecovery have no version, only numbers that grow.
 */
data class BetaRelease(
    override val tag: String,
    val number: Long,
    override val state: PublicationState,
    override val verifiedLiveImages: Map<ModelStock, String>
) : LiveRelease<Long> {
    override val order: Long? get() = number.takeIf { it > 0 }
}

data class SelectedBeta(val tag: String, val number: Long, val liveImage: String)

/** Limits that hold for every channel: a declared pair, no held model, a stock that Live may start. Admits no channel itself. */
internal fun liveProfile(registry: Registry, starts: LiveStarts, target: ModelStock): Profile? {
    val profile = registry.profiles.values.singleOrNull { target.model in it.members } ?: return null
    return profile.takeIf {
        target.stock in it.versions && registry.plan(it.id, target.stock).boundary != Boundary.HOLD && starts.open(target)
    }
}

internal fun <V : Comparable<V>, R : LiveRelease<V>> newestProven(target: ModelStock, snapshot: Iterable<R>): R? {
    val candidates = snapshot.groupBy { it.tag }.values.mapNotNull { rows ->
        // Identical repeats are harmless. Conflicting records cannot prove this tag's current state.
        rows.distinct().singleOrNull()?.takeIf {
            it.state == PublicationState.PUBLISHED && it.order != null && it.tag.isNotBlank() &&
                !it.verifiedLiveImages[target].isNullOrBlank()
        }
    }
    val newest = candidates.mapNotNull { it.order }.maxOrNull() ?: return null
    // No documented precedence between distinct tags carrying the same version for this pair.
    return candidates.singleOrNull { it.order == newest }
}

/** Picks a reference only. Null authorizes no change; no catalog or event state is consulted. */
fun selectLatestBeta(
    registry: Registry,
    starts: LiveStarts,
    target: ModelStock,
    snapshot: Iterable<BetaRelease>
): SelectedBeta? {
    val profile = liveProfile(registry, starts, target) ?: return null
    if (profile.id !in registry.betaCandidates(Request.LIVE_SYNC, profile.id)) return null
    val release = newestProven(target, snapshot) ?: return null
    return SelectedBeta(release.tag, release.number, release.verifiedLiveImages.getValue(target))
}
