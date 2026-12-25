// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.otastable

import java.nio.file.Path
import org.lumen.imageplan.Decision
import org.lumen.imageplan.Registry
import org.lumen.tracks.otastable.Block.*
import org.lumen.tracks.otastable.Gap.*
import org.lumen.tracks.readback.SignatureCheck
import org.lumen.tracks.releasepick.ModelStock

// Labels and codes are invented. Only the pair is a registry entry, because the route check needs one.
private const val NEXT = 200
private val pair = ModelStock("g0082", "v6.15.58")
private val b1 = release("b1", 110)
private val b2 = release("b2", 120)
private val rc = release("rc", 130, ReleaseKind.RC)
private val s0 = release("s0", 100, ReleaseKind.STABLE)
private val everyone = setOf("b1", "b2", "rc")

private fun release(label: String, code: Int, kind: ReleaseKind = ReleaseKind.BETA) =
    PublicBuild(label, kind, BuildCode.Recorded(code, "fixture-record"), InstalledClient.FIXED_CONTRACT)
private fun history(vararg builds: PublicBuild) = LineHistory(pair, Origin.SYNTHETIC, true, builds.asList(), emptySet())
private fun index(vararg builds: PublicBuild) = ReleaseIndex(pair, Origin.SYNTHETIC, "index-3", "index-3",
    builds.map { IndexedRelease(it.label, it.kind, (it.code as BuildCode.Recorded).value) })
private fun full(vararg bases: Int, target: ModelStock = pair, available: Boolean? = true) =
    OtaPackage.Full(target, available, bases.toSet())
private fun channel(name: String, code: Int, vararg packages: OtaPackage) = ChannelRead("feed-5", "feed-5",
    ChannelState.Published(Manifest(name, code, SignatureCheck.VERIFIED, packages.asList())))
private fun stable(code: Int, vararg packages: OtaPackage) = channel("stable", code, *packages)

private val absent = ChannelRead("feed-5", "feed-5", ChannelState.NotPublished)
private val records = history(b1, b2, rc, s0)
private val listing = index(b1, b2, rc, s0)
private val ready = Feed(Origin.SYNTHETIC, stable(NEXT, full(110, 120, 130)), channel("beta", 130))

private fun same(actual: Any?, wanted: Any?) = check(actual == wanted) { "expected $wanted, got $actual" }
private fun holds(vararg labels: String) = CoverageVerdict.RulesHoldOnTestData(NEXT, labels.toSet())
private fun refused(
    gaps: Map<Gap, Set<String>> = emptyMap(), line: Set<Block> = emptySet(),
    builds: Map<String, Set<Block>> = emptyMap(), passing: Set<String> = emptySet(),
) = CoverageVerdict.Refused(gaps, line, builds, passing)

/** Data-driven checks on invented records. No network, device, catalog, signing or product class. */
internal fun lineCoverageCases(registry: Registry): Map<String, () -> Unit> {
    fun assess(
        from: LineHistory = records, against: ReleaseIndex = listing, feed: Feed = ready, line: ModelStock = pair,
    ) = assessCoverage(registry, line, from, against, feed)
    /** What the claim-based check alone concludes from the same records. */
    fun subset(from: LineHistory, feed: Feed = ready, claimed: Set<String> = everyone) =
        assessLine(registry, from.copy(claimed = claimed), feed)
    fun subsetHolds(from: LineHistory, feed: Feed = ready, claimed: Set<String> = everyone) =
        check(subset(from, feed, claimed) is LineVerdict.RulesHoldOnTestData)
    /** The same invented releases, moved as a whole to another registry pair. */
    fun feedAt(line: ModelStock) = ready.copy(stable = stable(NEXT, full(110, 120, 130, target = line)))
    fun at(line: ModelStock) = assess(records.copy(line = line), listing.copy(line = line), feedAt(line), line)
    fun subsetAt(line: ModelStock) = subset(records.copy(line = line), feedAt(line))

    return linkedMapOf(
        "whole-line" to {
            for (beta in listOf(ready.beta, channel("beta", 120), absent)) {
                same(assess(feed = ready.copy(beta = beta)), holds("b1", "b2", "rc"))
            }
            // Identical repeats of a record are harmless in both sources.
            same(assess(history(b1, b1, b2, rc, s0), index(b1, b2, b2, rc, s0)), holds("b1", "b2", "rc"))
        },
        "claims-cannot-narrow" to {
            val noOldPackage = ready.copy(stable = stable(NEXT, full(120, 130)))
            // The gap this function closes: b1 has no package, yet the claimed subset is accepted.
            same(subset(records, noOldPackage, setOf("b2", "rc")), LineVerdict.RulesHoldOnTestData(NEXT, setOf("b2", "rc"),
                mapOf("b1" to setOf(NO_PACKAGE_FOR_BASE), "s0" to setOf(NO_PACKAGE_FOR_BASE))))
            for (claimed in listOf(emptySet(), setOf("b2", "rc"), setOf("rc"), setOf("s0"), everyone, everyone + "s0")) {
                val listed = records.copy(claimed = claimed)
                same(assess(listed), holds("b1", "b2", "rc"))
                same(assess(listed, feed = noOldPackage),
                    refused(builds = mapOf("b1" to setOf(NO_PACKAGE_FOR_BASE)), passing = setOf("b2", "rc")))
            }
            // A claim nobody recorded is a sign of a missing release.
            same(assess(records.copy(claimed = setOf("b9"))),
                refused(builds = mapOf("b9" to setOf(CLAIM_UNRECORDED)), passing = everyone))
        },
        "missing-record" to {
            val short = history(b2, rc, s0)
            subsetHolds(short, claimed = setOf("b2", "rc"))
            same(assess(short), refused(mapOf(NOT_IN_HISTORY to setOf("b1")),
                builds = mapOf("b1" to setOf(CLAIM_UNRECORDED)), passing = setOf("b2", "rc")))
            same(assess(history(b1, b2, rc)), refused(mapOf(NOT_IN_HISTORY to setOf("s0")), passing = everyone))
            same(assess(against = index(b2, rc, s0)), refused(mapOf(NOT_IN_INDEX to setOf("b1")), passing = setOf("b2", "rc")))
            same(assess(against = index()), refused(mapOf(NOT_IN_INDEX to everyone + "s0")))
            // An unconfirmed record stays out of the passing list when another release is refused as well.
            same(assess(against = index(b2, rc, s0), feed = ready.copy(stable = stable(NEXT, full(110, 120)))),
                refused(mapOf(NOT_IN_INDEX to setOf("b1")), builds = mapOf("rc" to setOf(NO_PACKAGE_FOR_BASE)),
                    passing = setOf("b2")))
            same(assess(records.copy(complete = false)), refused(line = setOf(HISTORY_INCOMPLETE), passing = everyone))
        },
        "index-unproven" to {
            subsetHolds(records)
            val unproven = refused(mapOf(INDEX_UNPROVEN to emptySet()), passing = everyone)
            for ((seen, head) in listOf("index-2" to "index-3", "index-3" to null, null to "index-3", null to null, " " to " ")) {
                same(assess(against = listing.copy(revision = seen, head = head)), unproven)
            }
            for (bad in listOf(IndexedRelease("b3", ReleaseKind.BETA, 0), IndexedRelease(" ", ReleaseKind.BETA, 140))) {
                same(assess(against = listing.copy(releases = listing.releases + bad)), unproven)
            }
        },
        "pair-mismatch" to {
            for (other in listOf(pair.copy(stock = "v6.15.62"), ModelStock("g0111", pair.stock))) {
                same(assess(records.copy(line = other)), refused(mapOf(HISTORY_PAIR_MISMATCH to emptySet())))
                same(assess(line = other), refused(mapOf(HISTORY_PAIR_MISMATCH to emptySet())))
                // Releases of the other pair do not become releases of this one.
                same(assess(against = index(b1, b2, rc, s0, release("b7", 140)).copy(line = other)),
                    refused(mapOf(INDEX_PAIR_MISMATCH to emptySet()), passing = everyone))
                same(assess(feed = feedAt(other)), refused(builds = everyone.associateWith { setOf(NO_PACKAGE_FOR_STOCK) }))
            }
            same(at(pair.copy(stock = "v6.15.62")), holds("b1", "b2", "rc"))
            // A model for Lumen Live alone has neither the route nor the Updater.
            same(at(ModelStock("kd11cn", "1.1.52.6")), refused(mapOf(UPDATER_UNCONFIRMED to everyone), builds = everyone.associateWith { setOf(NO_OTA_ROUTE) }))
            same(at(pair.copy(stock = "v6.15.59")), refused(builds = everyone.associateWith { setOf(UNKNOWN_LINE) }))
        },
        "updater-unconfirmed" to {
            // The registry gives a model outside of the wave a build list with the Updater and no device list. The route check accepts that.
            val noDeviceList = registry.matrix().filter { it.profile.decision == Decision.OUTSIDE_WAVE }.map { ModelStock(it.profile.id, it.stock) }
            check(noDeviceList.containsAll(listOf("v1.7.116", "v1.8.127").map { ModelStock("g0058", it) }))
            for (line in noDeviceList) {
                check(subsetAt(line) is LineVerdict.RulesHoldOnTestData)
                same(at(line), refused(mapOf(UPDATER_UNCONFIRMED to everyone)))
            }
            // No other pair with an open route is held back by this.
            val open = registry.matrix().map { ModelStock(it.profile.id, it.stock) }
                .filter { subsetAt(it) is LineVerdict.RulesHoldOnTestData }
            same(open.filter { at(it) != holds("b1", "b2", "rc") }, noDeviceList)
            check(open.size > noDeviceList.size)
        },
        "record-conflict" to {
            val disputed = mapOf(RECORDS_DISAGREE to setOf("b1"))
            val recoded = release("b1", 111)
            val wide = ready.copy(stable = stable(NEXT, full(110, 111, 120, 130)))
            same(assess(history(b1, recoded, b2, rc, s0), feed = wide),
                refused(disputed, builds = mapOf("b1" to setOf(CONFLICTING_RECORDS)), passing = setOf("b2", "rc")))
            for (against in listOf(index(recoded, b2, rc, s0), index(b1, recoded, b2, rc, s0))) {
                same(assess(against = against, feed = wide), refused(disputed, passing = setOf("b2", "rc")))
            }
            // A beta filed as Stable leaves the affected set of the history, but not that of the index.
            val hidden = history(b1.copy(kind = ReleaseKind.STABLE), b2, rc, s0)
            val noOldPackage = ready.copy(stable = stable(NEXT, full(120, 130)))
            subsetHolds(hidden, noOldPackage, setOf("b2", "rc"))
            same(assess(hidden, feed = noOldPackage),
                refused(disputed, builds = mapOf("b1" to setOf(NO_PACKAGE_FOR_BASE)), passing = setOf("b2", "rc")))
            same(assess(history(b1.copy(code = BuildCode.Unrecorded), b2, rc, s0)),
                refused(builds = mapOf("b1" to setOf(CODE_UNRECORDED)), passing = setOf("b2", "rc")))
        },
        "equal-and-lower-code" to {
            fun next(code: Int) = assess(feed = ready.copy(stable = stable(code, full(110, 120, 130))))
            // Stable wins the tie with the beta manifest and is still not offered to the installed rc.
            same(next(130), refused(builds = mapOf("rc" to setOf(SAME_CODE)), passing = setOf("b1", "b2")))
            same(next(131), CoverageVerdict.RulesHoldOnTestData(131, everyone))
            val calm = ready.copy(stable = stable(129, full(110, 120, 130)), beta = absent)
            same(assess(feed = calm), refused(builds = mapOf("rc" to setOf(LOWER_CODE)), passing = setOf("b1", "b2")))
        },
        "package-gap" to {
            fun offer(vararg packages: OtaPackage) = assess(feed = ready.copy(stable = stable(NEXT, *packages)))
            same(offer(OtaPackage.Delta(pair, true, 130)),
                refused(builds = setOf("b1", "b2").associateWith { setOf(NO_PACKAGE_FOR_BASE) }, passing = setOf("rc")))
            same(offer(OtaPackage.Delta(pair, true, 130), full(110, 120)), holds("b1", "b2", "rc"))
            for (state in listOf(false, null)) {
                same(offer(full(120, 130), full(110, available = state)),
                    refused(builds = mapOf("b1" to setOf(PACKAGE_UNAVAILABLE)), passing = setOf("b2", "rc")))
            }
            same(offer(), refused(builds = everyone.associateWith { setOf(NO_PACKAGE_FOR_STOCK) }))
        },
        "newer-beta" to {
            val b3 = release("b3", 140)
            val offered = ready.copy(beta = channel("beta", 140))
            val unlisted = OFFERED_BETA_UNRECORDED to emptySet<String>()
            same(assess(feed = offered), refused(mapOf(unlisted), setOf(HISTORY_INCOMPLETE), passing = everyone))
            same(assess(against = index(b1, b2, rc, s0, b3), feed = offered),
                refused(mapOf(NOT_IN_HISTORY to setOf("b3"), unlisted), setOf(HISTORY_INCOMPLETE),
                    mapOf("b3" to setOf(CLAIM_UNRECORDED)), everyone))
            val withB3 = history(b1, b2, rc, s0, b3)
            same(assess(withB3, index(b1, b2, rc, s0, b3), offered),
                refused(builds = mapOf("b3" to setOf(NO_PACKAGE_FOR_BASE)), passing = everyone))
            val packed = stable(NEXT, full(110, 120, 130, 140))
            same(assess(withB3, index(b1, b2, rc, s0, b3), offered.copy(stable = packed)), holds("b1", "b2", "rc", "b3"))
            // Withdrawn from the channel, but some installations already run a beta newer than Stable.
            val late = release("late", NEXT + 1)
            val gone = Feed(Origin.SYNTHETIC, stable(NEXT, full(110, 120, 130, NEXT + 1)), absent)
            same(assess(history(b1, b2, rc, s0, late), index(b1, b2, rc, s0, late), gone),
                refused(builds = mapOf("late" to setOf(LOWER_CODE)), passing = everyone))
        },
        "offered-beta-matches-only-stable" to {
            val s1 = release("s1", 150, ReleaseKind.STABLE)
            val feed = Feed(Origin.SYNTHETIC, stable(NEXT, full(110, 120, 130, 150)), channel("beta", 150))
            val from = history(b1, b2, rc, s0, s1)
            val against = index(b1, b2, rc, s0, s1)
            subsetHolds(from, feed)
            same(assess(from, against, feed), refused(mapOf(OFFERED_BETA_UNRECORDED to setOf("s1")), passing = everyone))
            for (kind in listOf(ReleaseKind.BETA, ReleaseKind.RC)) {
                val own = release("b3", 150, kind)
                same(assess(history(b1, b2, rc, s0, s1, own), index(b1, b2, rc, s0, s1, own), feed), holds("b1", "b2", "rc", "b3"))
            }
        },
        "client-and-channels" to {
            for (client in listOf(InstalledClient.OTHER, InstalledClient.UNKNOWN)) {
                same(assess(history(b1.copy(client = client), b2, rc, s0)),
                    refused(builds = mapOf("b1" to setOf(CLIENT_UNREVIEWED)), passing = setOf("b2", "rc")))
            }
            val unread = ready.beta.copy(state = ChannelState.Unreadable)
            same(assess(feed = ready.copy(beta = unread)), refused(builds = everyone.associateWith { setOf(BETA_UNPROVEN) }))
            same(assess(feed = ready.copy(stable = unread)), refused(builds = everyone.associateWith { setOf(STABLE_UNPROVEN) }))
            same(assess(feed = ready.copy(stable = absent)), refused(builds = everyone.associateWith { setOf(STABLE_NOT_PUBLISHED) }))
        },
        "nothing-affected" to {
            // Without a public beta or RC there is no transition to confirm.
            val calm = ready.copy(beta = absent)
            same(assess(history(s0).copy(claimed = setOf("s0")), index(s0), calm), refused(line = setOf(NOTHING_CLAIMED)))
            same(assess(history(), index(), calm), refused(line = setOf(NOTHING_CLAIMED)))
        },
        "origin-separation" to {
            // The all-published combination is left out on purpose: these records were never published.
            for (a in Origin.entries) for (b in Origin.entries) for (c in Origin.entries) {
                if (Origin.SYNTHETIC !in setOf(a, b, c)) continue
                same(assess(records.copy(origin = a), listing.copy(origin = b), ready.copy(origin = c)), holds("b1", "b2", "rc"))
            }
        },
    )
}

fun main(args: Array<String>) {
    require(args.size == 2) { "expected registry path and comma-separated cases" }
    val cases = lineCoverageCases(Registry.load(Path.of(args[0]).toAbsolutePath()))
    val selected = args[1].split(',')
    require(selected.size == selected.toSet().size && selected.all { it in cases }) { "BLOCKED: no matching otacoverage cases" }
    for (name in selected) {
        cases.getValue(name).invoke()
        println("otacoverage $name OK")
    }
    println("otacoverage executed=${selected.size} of=${cases.size} data=SYNTHETIC")
}
