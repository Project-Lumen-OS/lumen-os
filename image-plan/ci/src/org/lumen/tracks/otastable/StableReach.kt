// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.otastable

import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Registry
import org.lumen.tracks.readback.SignatureCheck
import org.lumen.tracks.releasepick.ModelStock

/** Published records or neutral test data. Only the former can support a statement about real systems. */
internal enum class Origin { PUBLISHED, SYNTHETIC }

/** The integer an installed Updater compares. There is deliberately no conversion from a version name. */
internal sealed interface BuildCode {
    /** [record] names the published build record the value was read from. */
    data class Recorded(val value: Int, val record: String) : BuildCode
    data object Unrecorded : BuildCode
}

internal enum class ReleaseKind { BETA, RC, STABLE }

/**
 * The Updater shipped inside that release, not the one in the current tree. The reviewed contract
 * covers the FIXED channel rule only, so any other or unidentified client proves nothing.
 */
internal enum class InstalledClient { FIXED_CONTRACT, OTHER, UNKNOWN }

internal data class PublicBuild(
    val label: String, val kind: ReleaseKind, val code: BuildCode, val client: InstalledClient,
)

/** All public releases of one model and stock, and the labels promised a path to the new Stable. */
internal data class LineHistory(
    val line: ModelStock, val origin: Origin, val complete: Boolean,
    val builds: List<PublicBuild>, val claimed: Set<String>,
)

/** Usable only from bases it was verified against. [available] is null when nobody checked. */
internal sealed interface OtaPackage {
    val target: ModelStock
    val available: Boolean?
    fun fits(base: Int): Boolean

    data class Full(
        override val target: ModelStock, override val available: Boolean?, val verifiedBases: Set<Int>,
    ) : OtaPackage {
        override fun fits(base: Int) = base in verifiedBases
    }

    data class Delta(override val target: ModelStock, override val available: Boolean?, val base: Int) : OtaPackage {
        override fun fits(base: Int) = base == this.base
    }
}

internal data class Manifest(
    val channel: String, val code: Int, val signature: SignatureCheck, val packages: List<OtaPackage>,
)

internal sealed interface ChannelState {
    data object NotPublished : ChannelState
    /** A read, parse or access failure. Never the same as an unpublished channel. */
    data object Unreadable : ChannelState
    data class Published(val manifest: Manifest) : ChannelState
}

/** What was read at [revision], next to the channel [head] known at decision time. */
internal data class ChannelRead(val revision: String?, val head: String?, val state: ChannelState) {
    /** Null proves nothing. An empty list is a proven absence. */
    fun proven(channel: String): List<Manifest>? {
        if (revision.isNullOrBlank() || revision != head) return null
        return when (state) {
            ChannelState.NotPublished -> emptyList()
            ChannelState.Unreadable -> null
            is ChannelState.Published -> listOf(state.manifest).takeIf {
                state.manifest.run { this.channel == channel && code > 0 && signature == SignatureCheck.VERIFIED }
            }
        }
    }
}

internal data class Feed(val origin: Origin, val stable: ChannelRead, val beta: ChannelRead)

/** UNSET covers both saved values: the default of the installed app is outside the reviewed contract. */
internal enum class BetaChoice(val follows: List<Boolean>) {
    ENABLED(listOf(true)), DISABLED(listOf(false)), UNSET(listOf(true, false))
}
internal enum class AutoChecks { ENABLED, DISABLED, UNKNOWN }
internal enum class Notice { BACKGROUND_CHECK, MANUAL_CHECK_ONLY, UNCONFIRMED }

/** Restates Channels.accepts/pick and Outcome.offerStale. Checked against the vectors in the tests of the Updater. */
internal object ClientRules {
    const val STABLE = "stable"
    const val BETA = "beta"

    fun channels(beta: Boolean) = if (beta) listOf(STABLE, BETA) else listOf(STABLE)

    /** The newest code wins and the earlier entry, Stable, wins a tie. -1 when every code is missing. */
    fun pick(codes: List<Int?>): Int = codes.filterNotNull().maxOrNull()?.let { codes.indexOf(it) } ?: -1

    fun offerStale(offered: Int, installed: Int) = offered <= installed
}

internal enum class Block {
    UNKNOWN_LINE, NO_OTA_ROUTE,
    HISTORY_INCOMPLETE, NOTHING_CLAIMED, CLAIM_UNRECORDED, CONFLICTING_RECORDS, CODE_UNRECORDED, CLIENT_UNREVIEWED,
    STABLE_UNPROVEN, STABLE_NOT_PUBLISHED, BETA_UNPROVEN,
    BETA_OUTRANKS_STABLE, SAME_CODE, LOWER_CODE,
    NO_PACKAGE_FOR_STOCK, NO_PACKAGE_FOR_BASE, PACKAGE_UNAVAILABLE,
}

/** A notice is null unless Stable is visible, and is never promised with automatic checks off or unknown. */
internal data class ClientView(val blocks: Set<Block>, val notice: Notice?)

internal fun clientView(
    registry: Registry, line: ModelStock, installed: PublicBuild, beta: BetaChoice, checks: AutoChecks, feed: Feed,
): ClientView {
    val blocks = stableBlocks(registry, line, installed, beta, feed)
    val notice = when (checks) {
        AutoChecks.ENABLED -> Notice.BACKGROUND_CHECK
        AutoChecks.DISABLED -> Notice.MANUAL_CHECK_ONLY
        AutoChecks.UNKNOWN -> Notice.UNCONFIRMED
    }
    return ClientView(blocks, notice.takeIf { blocks.isEmpty() })
}

internal sealed interface LineVerdict {
    /** Published releases without a claim, with their own blocks. They are reported, never counted as covered. */
    val uncovered: Map<String, Set<Block>>

    /** Published records only. Stable is visible in the Updater. Not a download, installation or release permit. */
    data class StableVisible(
        val code: Int, val from: Set<String>, override val uncovered: Map<String, Set<Block>>,
    ) : LineVerdict

    /** The rules held on test data. Says nothing about any installed system. */
    data class RulesHoldOnTestData(
        val code: Int, val from: Set<String>, override val uncovered: Map<String, Set<Block>>,
    ) : LineVerdict

    data class Blocked(
        val line: Set<Block>, val builds: Map<String, Set<Block>>, override val uncovered: Map<String, Set<Block>>,
    ) : LineVerdict
}

/** Every claimed release must see Stable with the beta channel either on or off, without switching it. */
internal fun assessLine(registry: Registry, history: LineHistory, feed: Feed): LineVerdict {
    val records = history.builds.distinct().groupBy(PublicBuild::label)
    val results = (records.keys + history.claimed).associateWith { label ->
        val rows = records[label].orEmpty()
        val build = rows.singleOrNull()
        when {
            rows.isEmpty() -> setOf(Block.CLAIM_UNRECORDED)
            build == null -> setOf(Block.CONFLICTING_RECORDS)
            else -> stableBlocks(registry, history.line, build, BetaChoice.UNSET, feed)
        }
    }
    val claimed = results.filterKeys { it in history.claimed }
    val uncovered = results - history.claimed
    val shared = buildSet {
        // A beta offered right now but missing from the records disproves a "complete" history.
        val offered = feed.beta.proven(ClientRules.BETA)?.singleOrNull()?.code
        val listed = history.builds.map { (it.code as? BuildCode.Recorded)?.value }
        if (!history.complete || (offered != null && offered !in listed)) add(Block.HISTORY_INCOMPLETE)
        // A claim for older Stable releases alone says nothing about installed betas.
        if (claimed.keys.all { label -> records[label]?.all { it.kind == ReleaseKind.STABLE } == true }) {
            add(Block.NOTHING_CLAIMED)
        }
    }
    val failed = claimed.filterValues { it.isNotEmpty() }
    val stable = feed.stable.proven(ClientRules.STABLE)?.singleOrNull()
    if (shared.isNotEmpty() || failed.isNotEmpty() || stable == null) {
        return LineVerdict.Blocked(shared, failed, uncovered)
    }
    return if (history.origin == Origin.PUBLISHED && feed.origin == Origin.PUBLISHED) {
        LineVerdict.StableVisible(stable.code, claimed.keys, uncovered)
    } else LineVerdict.RulesHoldOnTestData(stable.code, claimed.keys, uncovered)
}

/** Empty when Stable is the offer this installed build would see. */
internal fun stableBlocks(
    registry: Registry, line: ModelStock, installed: PublicBuild, beta: BetaChoice, feed: Feed,
): Set<Block> = buildSet {
    route(registry, line)?.let(::add)
    if (installed.client != InstalledClient.FIXED_CONTRACT) add(Block.CLIENT_UNREVIEWED)
    val base = (installed.code as? BuildCode.Recorded)?.takeIf { it.value > 0 && it.record.isNotBlank() }?.value
    if (base == null) add(Block.CODE_UNRECORDED)

    val stable = feed.stable.proven(ClientRules.STABLE)
    if (stable == null) add(Block.STABLE_UNPROVEN)
    else if (stable.isEmpty()) add(Block.STABLE_NOT_PUBLISHED)
    val offer = stable?.singleOrNull()

    for (follows in beta.follows) {
        val rival = if (ClientRules.BETA in ClientRules.channels(follows)) feed.beta.proven(ClientRules.BETA) else emptyList()
        if (rival == null) add(Block.BETA_UNPROVEN)
        else if (offer != null && ClientRules.pick(listOf(offer.code, rival.singleOrNull()?.code)) != 0) {
            add(Block.BETA_OUTRANKS_STABLE)
        }
    }
    if (offer == null) return@buildSet

    // Winning the choice between two manifests is not enough: the client also drops an equal code.
    if (base != null && ClientRules.offerStale(offer.code, base)) {
        add(if (offer.code == base) Block.SAME_CODE else Block.LOWER_CODE)
    }
    val onStock = offer.packages.filter { it.target == line }
    if (onStock.isEmpty()) add(Block.NO_PACKAGE_FOR_STOCK)
    else if (base != null) {
        val fitting = onStock.filter { it.fits(base) }
        if (fitting.isEmpty()) add(Block.NO_PACKAGE_FOR_BASE)
        else if (fitting.none { it.available == true }) add(Block.PACKAGE_UNAVAILABLE)
    }
}

/** Null if the registry declares an update path for this pair. */
internal fun route(registry: Registry, line: ModelStock): Block? {
    val profile = registry.profiles.values.singleOrNull { line.model in it.members }
    if (profile == null || line.stock !in profile.versions) return Block.UNKNOWN_LINE
    val apps = profile.apps.device.ifEmpty { profile.apps.build }
    val declared = registry.plan(profile.id, line.stock).boundary == Boundary.DECLARATION_ONLY &&
        profile.routes.engine != "none" && "LumenUpdater" in apps
    return if (declared) null else Block.NO_OTA_ROUTE
}
