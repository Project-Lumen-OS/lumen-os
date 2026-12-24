// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.releasepick

import java.nio.file.Path
import org.lumen.imageplan.Registry

private val titan = ModelStock("h0063", "v1.3.38")

private fun beta(number: Long, vararg targets: ModelStock) = BetaRelease(
    "fixture-beta$number", number, PublicationState.PUBLISHED, targets.associateWith { "image-$number" }
)

private fun cases(registry: Registry, starts: LiveStarts): Map<String, () -> Unit> {
    val old = beta(25, titan)
    val new = beta(26, titan)
    fun pick(target: ModelStock, vararg entries: BetaRelease) = selectLatestBeta(registry, starts, target, entries.asList())
    return linkedMapOf(
        "event-order" to {
            check(pick(titan, old) == SelectedBeta(old.tag, 25, "image-25"))
            // Old wakeup can recur or be the only delivery; the new tag is already in the current snapshot.
            for (snapshot in listOf(listOf(old, new), listOf(new, old), listOf(old, new, old, new), listOf(new, old))) {
                check(selectLatestBeta(registry, starts, titan, snapshot) == SelectedBeta(new.tag, 26, "image-26"))
            }
            check(pick(titan, beta(9, titan), beta(10, titan))?.number == 10L)
            check(pick(titan, beta(10, titan), beta(9, titan))?.number == 10L)
        },
        "publication-and-proof" to {
            val rejected = listOf(
                beta(27, titan).copy(state = PublicationState.REVOKED),
                beta(28, titan).copy(state = PublicationState.STAGED),
                beta(29, titan).copy(state = PublicationState.DRAFT),
                beta(30, titan).copy(state = PublicationState.HOLD),
                beta(31),
                beta(32, titan).copy(verifiedLiveImages = mapOf(titan to " ")),
                beta(33, ModelStock(titan.model, "v1.3.44")),
                beta(34, ModelStock("h0062", titan.stock)),
                beta(35, titan).copy(tag = ""),
                beta(36, titan).copy(number = 0)
            )
            for (bad in rejected) {
                check(pick(titan, bad) == null)
                check(pick(titan, bad, old)?.tag == old.tag)
            }
            check(pick(titan, old, new.copy(state = PublicationState.REVOKED))?.tag == old.tag)
        },
        "shared-image" to {
            val x50 = ModelStock("g0111", "v1.3.38")
            val rs20 = ModelStock("g0063", "v1.6.52")
            val first = beta(25, titan, x50, rs20)
            val shared = beta(26, titan, rs20)
            check(pick(titan, first, shared)?.liveImage == "image-26")
            check(pick(rs20, first, shared)?.liveImage == "image-26")
            check(pick(x50, first, shared)?.liveImage == "image-25")
            check(pick(x50, shared) == null)
            val member = ModelStock("g0118", "v6.17.12")
            val owner = ModelStock("g0130", "v6.17.12")
            check(pick(member, beta(26, member, owner))?.liveImage == "image-26")
            check(pick(member, beta(26, owner)) == null)
            val refusedMemberStock = ModelStock(member.model, "v6.16.24")
            check(pick(refusedMemberStock, beta(26, refusedMemberStock)) == null)
        },
        "registry-boundaries" to {
            for (blocked in listOf(
                ModelStock("g0153", "v6.9.26"), ModelStock("kd11cn", "1.1.52.6"),
                ModelStock("g0058", "v1.7.116"), ModelStock("g0092", "v1.6.52"),
                // Never started on a projector. A row with its source in live-starts.tsv opens it, and then this line goes.
                ModelStock("g0147", "v3.2.1"),
                titan.copy(stock = "v0.0.0"), titan.copy(stock = "1.3.38"), titan.copy(model = "H0063")
            )) check(pick(blocked, beta(26, blocked)) == null) { blocked.toString() }
            // An earlier stock that nothing may be installed on for good is open too.
            val liveOnly = listOf(ModelStock("g0171", "v1.2.11"), ModelStock("g0171", "v1.1.78"))
            for (one in liveOnly) check(pick(one, beta(26, one)) == SelectedBeta("fixture-beta26", 26, "image-26"))
            // Without its row every stock is closed, whatever revisions.tsv says about it.
            val none = LiveStarts.parse(LiveStarts.HEAD, registry)
            for (one in liveOnly + titan + ModelStock("g0147", "v3.2.1")) check(selectLatestBeta(registry, none, one, listOf(beta(26, one))) == null) { one.toString() }
        },
        "conflicting-snapshot" to {
            val revoked = new.copy(state = PublicationState.REVOKED)
            check(pick(titan, old, new, revoked)?.tag == old.tag)
            check(pick(titan, old, revoked, new)?.tag == old.tag)
            check(pick(titan, new, new.copy(verifiedLiveImages = mapOf(titan to "different-image"))) == null)
            val tied = new.copy(tag = "distinct-tag")
            check(pick(titan, old, new, tied) == null && pick(titan, tied, new, old) == null)
        },
        "first-entry-t10-fixture" to { firstEntry() }
    )
}

private fun firstEntry() {
    // Synthetic identity for the T10 scenario; the real model mapping is not asserted.
    val target = ModelStock("g9999", "v1.2.3")
    val fixture = Registry.parse("""
        [model_g9999]
        vendor = 'fixture'
        platform = 'fixture'
        abi = 'arm64'
        fs = 'erofs'
        hal = 'fixture'
        transport = 'fixture'
        slots = 'fixture'
        flow = 'live'
        engine = 'fixture'
        brand = 'fixture'
        revision = 'fixture'
        members = 'g9999'
        recipe = 'fixture'
        beta = 'REVIEW_ONLY'
        stock = 'v1.2.3'
        buildApps = 'Fixture'
        deviceApps = 'Fixture'
    """.trimIndent())
    val starts = LiveStarts.parse("${LiveStarts.HEAD}\n${target.model}\t${target.stock}\tcatalog 1, 1.0.0-beta1\n", fixture)
    check(selectLatestBeta(fixture, starts, target, emptyList()) == null)
    check(selectLatestBeta(fixture, starts, target, listOf(beta(1))) == null)
    check(selectLatestBeta(fixture, starts, target, listOf(beta(1, target))) ==
        SelectedBeta("fixture-beta1", 1, "image-1"))
}

fun main(args: Array<String>) {
    require(args.size == 2) { "expected registry path and comma-separated cases" }
    val path = Path.of(args[0])
    val registry = Registry.load(path)
    val cases = cases(registry, LiveStarts.load(path, registry))
    val selected = args[1].split(',')
    require(selected.size == selected.toSet().size && selected.all { it in cases }) {
        "BLOCKED: no matching releasepick cases"
    }
    for (name in selected) {
        cases.getValue(name).invoke()
        println("releasepick $name OK")
    }
    println("releasepick executed=${selected.size}")
}
