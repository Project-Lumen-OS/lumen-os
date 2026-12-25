// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.otastable

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.Registry
import org.lumen.tracks.otastable.Block.*
import org.lumen.tracks.readback.SignatureCheck
import org.lumen.tracks.releasepick.ModelStock

// Codes of the historical Z9X line are given facts, never computed from the labels.
private const val BETA1 = 10013
private const val BETA2 = 1001102
private const val STABLE = 1001199
private val z9x = ModelStock("g0082", "v6.15.58")

private fun recorded(code: Int) = BuildCode.Recorded(code, "fixture-record")
private fun build(label: String, code: Int, kind: ReleaseKind = ReleaseKind.BETA) =
    PublicBuild(label, kind, recorded(code), InstalledClient.FIXED_CONTRACT)
private fun full(vararg bases: Int, target: ModelStock = z9x, available: Boolean? = true) =
    OtaPackage.Full(target, available, bases.toSet())
private fun manifest(channel: String, code: Int, vararg packages: OtaPackage) =
    Manifest(channel, code, SignatureCheck.VERIFIED, packages.asList())
private fun read(state: ChannelState) = ChannelRead("rev-2", "rev-2", state)
private fun published(manifest: Manifest) = read(ChannelState.Published(manifest))
private fun stable(code: Int, vararg packages: OtaPackage) = published(manifest("stable", code, *packages))
private fun beta(code: Int) = published(manifest("beta", code))

private val absent = read(ChannelState.NotPublished)
private val feed = Feed(Origin.SYNTHETIC, stable(STABLE, full(BETA1, BETA2)), absent)
private val history = LineHistory(z9x, Origin.SYNTHETIC, true,
    listOf(build("1.0.11-beta1", BETA1), build("1.0.11-beta2", BETA2)), setOf("1.0.11-beta1", "1.0.11-beta2"))

private fun same(actual: Any?, wanted: Any?) = check(actual == wanted) { "expected $wanted, got $actual" }

/** Data-driven checks on neutral fixtures. No network, device, catalog, signing or product class. */
internal fun stableReachCases(registry: Registry, module: Path): Map<String, () -> Unit> {
    fun blocks(code: Int, choice: BetaChoice = BetaChoice.UNSET, from: Feed = feed, line: ModelStock = z9x) =
        stableBlocks(registry, line, build("fixture", code), choice, from)
    fun blocked(verdict: LineVerdict) = verdict as? LineVerdict.Blocked ?: error("expected a refusal, got $verdict")

    return linkedMapOf(
        "updater-contract" to { updaterContract(module) },
        "z9x-history" to {
            // Old and new numbering on one line. The manifest still offers beta2, then the channel is empty.
            for (rival in listOf(beta(BETA2), beta(BETA1), absent)) {
                val now = feed.copy(beta = rival)
                for (code in listOf(BETA1, BETA2)) for (choice in BetaChoice.entries) same(blocks(code, choice, now), emptySet<Block>())
                same(assessLine(registry, history, now),
                    LineVerdict.RulesHoldOnTestData(STABLE, history.claimed, emptyMap()))
            }
        },
        "equal-and-lower-code" to {
            // Old numbering can give a beta and its Stable one code: Stable wins the pair, yet nothing is offered.
            val tie = Feed(Origin.SYNTHETIC, stable(BETA1, full(BETA1)), beta(BETA1))
            same(ClientRules.pick(listOf(BETA1, BETA1)), 0)
            for (choice in BetaChoice.entries) same(blocks(BETA1, choice, tie), setOf(SAME_CODE))
            same(blocked(assessLine(registry, history.copy(claimed = setOf("1.0.11-beta1")), tie)).builds,
                mapOf("1.0.11-beta1" to setOf(SAME_CODE)))
            // One less is enough to hide Stable, one more is enough to show it.
            same(blocks(BETA1, from = tie.copy(stable = stable(BETA1 - 1, full(BETA1)), beta = absent)), setOf(LOWER_CODE))
            same(blocks(BETA1, from = tie.copy(stable = stable(BETA1 + 1, full(BETA1)))), emptySet<Block>())
            // Newer than beta1 only: the whole line stays blocked by beta2.
            val between = feed.copy(stable = stable(BETA1 + 1, full(BETA1, BETA2)))
            same(blocked(assessLine(registry, history, between)).builds, mapOf("1.0.11-beta2" to setOf(LOWER_CODE)))
        },
        "names-give-no-code" to {
            val renamed = history.builds.map { it.copy(label = "9.9.9-" + it.label) }
            val verdict = assessLine(registry, history.copy(builds = renamed, claimed = renamed.map { it.label }.toSet()), feed)
            check(verdict is LineVerdict.RulesHoldOnTestData)
            val unknown = history.builds.map { it.copy(code = BuildCode.Unrecorded) }
            same(blocked(assessLine(registry, history.copy(builds = unknown), feed)).builds,
                history.claimed.associateWith { setOf(CODE_UNRECORDED) })
            for (bad in listOf(recorded(0), recorded(-1), BuildCode.Recorded(BETA1, " "))) {
                same(stableBlocks(registry, z9x, build("fixture", BETA1).copy(code = bad), BetaChoice.UNSET, feed),
                    setOf(CODE_UNRECORDED))
            }
        },
        "unreviewed-client" to {
            // An old release carries its own Updater. The current contract is not evidence for another rule.
            for (client in listOf(InstalledClient.OTHER, InstalledClient.UNKNOWN)) {
                val older = history.builds.first().copy(client = client)
                val mixed = history.copy(builds = listOf(older, history.builds.last()))
                same(blocked(assessLine(registry, mixed, feed)),
                    LineVerdict.Blocked(emptySet(), mapOf(older.label to setOf(CLIENT_UNREVIEWED)), emptyMap()))
                same(clientView(registry, z9x, older, BetaChoice.DISABLED, AutoChecks.ENABLED, feed),
                    ClientView(setOf(CLIENT_UNREVIEWED), null))
            }
        },
        "beta-channel-choice" to {
            val newer = feed.copy(beta = beta(STABLE + 1))
            same(blocks(BETA2, BetaChoice.DISABLED, newer), emptySet<Block>())
            same(blocks(BETA2, BetaChoice.ENABLED, newer), setOf(BETA_OUTRANKS_STABLE))
            same(blocks(BETA2, BetaChoice.UNSET, newer), setOf(BETA_OUTRANKS_STABLE))
            same(blocked(assessLine(registry, history, newer)).builds,
                history.claimed.associateWith { setOf(BETA_OUTRANKS_STABLE) })
            same(blocks(BETA2, BetaChoice.ENABLED, feed.copy(beta = beta(STABLE))), emptySet<Block>())
        },
        "auto-checks-off" to {
            fun view(checks: AutoChecks, code: Int = BETA1) =
                clientView(registry, z9x, build("fixture", code), BetaChoice.DISABLED, checks, feed)
            same(view(AutoChecks.ENABLED), ClientView(emptySet(), Notice.BACKGROUND_CHECK))
            same(view(AutoChecks.DISABLED), ClientView(emptySet(), Notice.MANUAL_CHECK_ONLY))
            same(view(AutoChecks.UNKNOWN), ClientView(emptySet(), Notice.UNCONFIRMED))
            for (checks in AutoChecks.entries) same(view(checks, STABLE), ClientView(setOf(SAME_CODE, NO_PACKAGE_FOR_BASE), null))
        },
        "beta-feed-absent-or-unknown" to {
            same(blocks(BETA2, BetaChoice.ENABLED), emptySet<Block>())
            val unread = feed.copy(beta = read(ChannelState.Unreadable))
            same(blocks(BETA2, BetaChoice.ENABLED, unread), setOf(BETA_UNPROVEN))
            same(blocks(BETA2, BetaChoice.DISABLED, unread), emptySet<Block>())
            same(blocked(assessLine(registry, history, unread)).builds, history.claimed.associateWith { setOf(BETA_UNPROVEN) })
        },
        "first-stable" to {
            // No earlier Stable exists. An RC is held to the same rule as a beta.
            val first = history.copy(builds = history.builds + build("1.0.11-rc1", STABLE - 1, ReleaseKind.RC),
                claimed = history.claimed + "1.0.11-rc1")
            val ready = feed.copy(stable = stable(STABLE, full(BETA1, BETA2, STABLE - 1)))
            check(assessLine(registry, first, ready) is LineVerdict.RulesHoldOnTestData)
            val before = feed.copy(stable = absent, beta = beta(BETA2))
            same(blocked(assessLine(registry, first, before)).builds,
                first.claimed.associateWith { setOf(STABLE_NOT_PUBLISHED) })
            // Without a pre-release there is no transition to confirm.
            val none = LineHistory(z9x, Origin.SYNTHETIC, true, emptyList(), emptySet())
            same(blocked(assessLine(registry, none, feed)).line, setOf(NOTHING_CLAIMED))
            val oldStable = none.copy(builds = listOf(build("1.0.10", BETA1, ReleaseKind.STABLE)), claimed = setOf("1.0.10"))
            same(blocked(assessLine(registry, oldStable, feed)).line, setOf(NOTHING_CLAIMED))
        },
        "incomplete-evidence" to {
            same(blocked(assessLine(registry, history.copy(complete = false), feed)).line, setOf(HISTORY_INCOMPLETE))
            same(blocked(assessLine(registry, history, feed.copy(beta = beta(BETA2 + 1)))),
                LineVerdict.Blocked(setOf(HISTORY_INCOMPLETE), emptyMap(), emptyMap()))
            same(blocked(assessLine(registry, history.copy(claimed = history.claimed + "1.0.11-beta3"), feed)),
                LineVerdict.Blocked(emptySet(), mapOf("1.0.11-beta3" to setOf(CLAIM_UNRECORDED)), emptyMap()))
            val repeated = history.copy(builds = history.builds + history.builds)
            check(assessLine(registry, repeated, feed) is LineVerdict.RulesHoldOnTestData)
            val conflict = history.copy(builds = history.builds + build("1.0.11-beta1", BETA2))
            same(blocked(assessLine(registry, conflict, feed)).builds, mapOf("1.0.11-beta1" to setOf(CONFLICTING_RECORDS)))
            val good = manifest("stable", STABLE, full(BETA1, BETA2))
            for (bad in listOf(read(ChannelState.Unreadable), published(good.copy(channel = "beta")), published(good.copy(code = 0)),
                published(good.copy(signature = SignatureCheck.INVALID)), published(good.copy(signature = SignatureCheck.UNKNOWN)))) {
                same(blocks(BETA1, from = feed.copy(stable = bad)), setOf(STABLE_UNPROVEN))
            }
            val foreign = published(manifest("stable", BETA2))
            same(blocks(BETA1, from = feed.copy(beta = foreign)), setOf(BETA_UNPROVEN))
        },
        "outdated-evidence" to {
            for ((seen, head) in listOf("rev-1" to "rev-2", "rev-2" to null, null to "rev-2", null to null, "" to "")) {
                val oldStable = feed.copy(stable = feed.stable.copy(revision = seen, head = head))
                same(blocks(BETA1, from = oldStable), setOf(STABLE_UNPROVEN))
                // An outdated empty beta channel does not prove that no newer beta exists.
                val oldBeta = feed.copy(beta = absent.copy(revision = seen, head = head))
                same(blocks(BETA1, BetaChoice.ENABLED, oldBeta), setOf(BETA_UNPROVEN))
                same(blocks(BETA1, BetaChoice.DISABLED, oldBeta), emptySet<Block>())
            }
        },
        "old-base-package" to {
            fun offer(vararg packages: OtaPackage) = feed.copy(stable = stable(STABLE, *packages))
            val delta = OtaPackage.Delta(z9x, true, BETA2)
            same(blocked(assessLine(registry, history, offer(delta))),
                LineVerdict.Blocked(emptySet(), mapOf("1.0.11-beta1" to setOf(NO_PACKAGE_FOR_BASE)), emptyMap()))
            check(assessLine(registry, history, offer(delta, full(BETA1))) is LineVerdict.RulesHoldOnTestData)
            // A full package that was not verified from the old base is not a proof either.
            same(blocks(BETA1, from = offer(full(BETA2))), setOf(NO_PACKAGE_FOR_BASE))
            same(blocks(BETA1, from = offer(full())), setOf(NO_PACKAGE_FOR_BASE))
            for (state in listOf(false, null)) {
                same(blocks(BETA1, from = offer(delta, full(BETA1, available = state))), setOf(PACKAGE_UNAVAILABLE))
            }
        },
        "stock-mismatch" to {
            val other = z9x.copy(stock = "v6.15.62")
            val foreign = feed.copy(stable = stable(STABLE, full(BETA1, BETA2, target = other)))
            same(blocks(BETA1, from = foreign), setOf(NO_PACKAGE_FOR_STOCK))
            same(blocks(BETA1, from = foreign, line = other), emptySet<Block>())
            same(blocks(BETA1, from = feed.copy(stable = stable(STABLE))), setOf(NO_PACKAGE_FOR_STOCK))
            same(blocks(BETA1, from = feed.copy(stable = stable(STABLE, full(BETA1, target = ModelStock("g0111", z9x.stock))))),
                setOf(NO_PACKAGE_FOR_STOCK))
            val undeclared = z9x.copy(stock = "v6.15.59")
            same(blocks(BETA1, from = feed.copy(stable = stable(STABLE, full(BETA1, target = undeclared))), line = undeclared),
                setOf(UNKNOWN_LINE))
        },
        "registry-route" to {
            fun at(line: ModelStock) = blocks(BETA1, line = line, from = feed.copy(stable = stable(STABLE, full(BETA1, target = line))))
            for (open in listOf(z9x, ModelStock("h0063", "v1.3.38"), ModelStock("g0118", "v6.17.12"))) same(at(open), emptySet<Block>())
            // Live only, with an update engine and without one, and held. A package alone does not open a route.
            for (shut in listOf(ModelStock("g0171", "v1.2.11"), ModelStock("g0153", "v6.9.26"), ModelStock("kd11cn", "1.1.52.6"),
                ModelStock("g0104", "v1.3.1"))) same(at(shut), setOf(NO_OTA_ROUTE))
            for (unknown in listOf("g0092", "o1", "G0082", "")) same(at(ModelStock(unknown, z9x.stock)), setOf(UNKNOWN_LINE))
        },
        "unclaimed-release" to {
            val older = build("1.0.10-beta4", BETA1 - 1)
            val withOlder = history.copy(builds = history.builds + older)
            same(assessLine(registry, withOlder, feed), LineVerdict.RulesHoldOnTestData(STABLE, history.claimed,
                mapOf(older.label to setOf(NO_PACKAGE_FOR_BASE))))
            same(blocked(assessLine(registry, withOlder.copy(claimed = history.claimed + older.label), feed)).builds,
                mapOf(older.label to setOf(NO_PACKAGE_FOR_BASE)))
        },
        "origin-separation" to {
            // Type check only: these remain fixtures, no published record is read here.
            for (a in Origin.entries) for (b in Origin.entries) {
                val verdict = assessLine(registry, history.copy(origin = a), feed.copy(origin = b))
                same(verdict is LineVerdict.StableVisible, a == Origin.PUBLISHED && b == Origin.PUBLISHED)
                same(verdict is LineVerdict.RulesHoldOnTestData, a == Origin.SYNTHETIC || b == Origin.SYNTHETIC)
            }
        },
    )
}

/** The vectors come from the tests of the Updater beside its sources, not from a second copy here. */
private fun updaterContract(module: Path) {
    fun test(path: String) = Files.readString(module.parent.resolve(path))
    val channels = test("apps/updater/test/fixed/org/lumen/updater/BetaTest.java")
    val outcome = test("apps/core/lumen-updater/test/org/lumen/updater/OutcomeTest.java")
    /** What every call of [call] in [text] is held to there. One that is written in another way is not passed over. */
    fun vectors(text: String, call: String, arguments: String): List<List<String>> {
        val found = Regex("""eq\("[^"]*", (-?\w+), ${Regex.escape(call)}\($arguments\)\);""").findAll(text).map { it.groupValues.drop(1) }.toList()
        check(found.isNotEmpty())
        same(found.size, text.split("$call(").size - 1)
        return found
    }

    for ((wanted, codes) in vectors(channels, "Channels.pick", """new int\[] \{([^}]*)}"""))
        same(ClientRules.pick(codes.split(", ").map { if (it == "M") null else it.toInt() }), wanted.toInt())
    // -1 is no offer at all, which has no code here.
    for ((wanted, offered, installed) in vectors(outcome, "Outcome.offerStale", """(-?\d+), (\d+)""").filter { it[1] != "-1" })
        same(ClientRules.offerStale(offered.toInt(), installed.toInt()), wanted.toBooleanStrict())
    // The published edition names its two channels public-nogms and public-beta.
    val names = mapOf("public-nogms" to ClientRules.STABLE, "public-beta" to ClientRules.BETA)
    for ((wanted, choice, channel) in vectors(channels, "Channels.accepts", """(on|off), "([^"]+)""""))
        same((names[channel] ?: channel) in ClientRules.channels(choice == "on"), wanted.toBooleanStrict())
    val files = Regex("""eq\("files on", "([^"]+)",""").find(channels)!!.groupValues[1].split(' ')
    same(files.map { names[it.removeSurrounding("update-", ".json")] }, ClientRules.channels(true))
}

fun main(args: Array<String>) {
    require(args.size == 2) { "expected registry path and comma-separated cases" }
    val path = Path.of(args[0]).toAbsolutePath()
    val cases = stableReachCases(Registry.load(path), path.parent)
    val selected = args[1].split(',')
    require(selected.size == selected.toSet().size && selected.all { it in cases }) { "BLOCKED: no matching otastable cases" }
    for (name in selected) {
        cases.getValue(name).invoke()
        println("otastable $name OK")
    }
    println("otastable executed=${selected.size} of=${cases.size} data=SYNTHETIC")
}
