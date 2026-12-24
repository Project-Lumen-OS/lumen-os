// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.releasepick

import org.lumen.imageplan.Registry

/** A release version such as 1.0.10. Parts compare as numbers: 1.0.9 precedes 1.0.10. */
data class StableVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<StableVersion> {
    override fun compareTo(other: StableVersion): Int = compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })
    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        private val pattern = Regex("(0|[1-9][0-9]{0,5})[.](0|[1-9][0-9]{0,5})[.](0|[1-9][0-9]{0,5})")
        /** Null for anything else, including a beta such as 1.0.10-beta35. */
        fun parse(text: String): StableVersion? = pattern.matchEntire(text)?.destructured
            ?.let { (major, minor, patch) -> StableVersion(major.toInt(), minor.toInt(), patch.toInt()) }
    }
}

/** Stable release from the current source-of-truth snapshot. The upstream verifier attests its channel, not the tag. */
data class StableRelease(
    override val tag: String,
    val version: String,
    override val state: PublicationState,
    override val verifiedLiveImages: Map<ModelStock, String>
) : LiveRelease<StableVersion> {
    override val order: StableVersion? get() = StableVersion.parse(version)
}

/** [code] is the one of its version by the rule of the model, to compare a beta with it. Null if the rule has none. */
data class SelectedStable(val tag: String, val version: StableVersion, val liveImage: String, val code: Int?)

/** Newest proven release per channel for one pair. A Stable without its own admission is reported, never usable. */
data class LiveCandidates(val beta: SelectedBeta?, val stable: SelectedStable?, val stableAdmitted: Boolean)

/** [stableAdmitted] lists pairs explicitly confirmed for Stable. The registry declares none and its beta policy is not
 * a substitute in either direction: open betas do not admit Stable, and closed betas do not refuse it.
 */
fun selectLiveCandidates(
    registry: Registry,
    starts: LiveStarts,
    target: ModelStock,
    betas: List<BetaRelease>,
    stables: List<StableRelease>,
    stableAdmitted: Set<ModelStock>
): LiveCandidates {
    // One tag claimed by both channels proves neither.
    val shared = betas.map { it.tag }.toSet() intersect stables.map { it.tag }.toSet()
    val stable = liveProfile(registry, starts, target)?.let { model ->
        newestProven(target, stables.filter { it.tag !in shared })?.let {
            SelectedStable(it.tag, checkNotNull(it.order), it.verifiedLiveImages.getValue(target), model.codeOf(it.version))
        }
    }
    return LiveCandidates(
        selectLatestBeta(registry, starts, target, betas.filter { it.tag !in shared }),
        stable,
        target in stableAdmitted
    )
}
