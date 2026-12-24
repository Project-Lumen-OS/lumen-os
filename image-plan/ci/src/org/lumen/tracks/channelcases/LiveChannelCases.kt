// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.channelcases

import java.nio.file.Path
import org.lumen.ci.parseDocument
import org.lumen.imageplan.Beta
import org.lumen.imageplan.Registry
import org.lumen.tracks.live.*
import org.lumen.tracks.live.EvidenceVerdict.VERIFIED
import org.lumen.tracks.live.LiveStep.*
import org.lumen.tracks.live.StepBlock.*
import org.lumen.tracks.releasepick.*

// Separate package: the existing suites import `main` from releasepick and live by name.
private val max = ModelStock("h0063", "v1.3.38")
private val maxNext = ModelStock("h0063", "v1.3.44")
private val pro = ModelStock("h0062", "v1.3.38")
private val t10 = ModelStock("g0070", "v1.6.3")
private val both = listOf(max, maxNext)

private fun beta(number: Long, vararg pairs: ModelStock) = BetaRelease("fixture-1.0.10-beta$number", number,
    PublicationState.PUBLISHED, pairs.associateWith { "image-beta-$number" })
private fun stable(version: String, vararg pairs: ModelStock) = StableRelease("fixture-$version", version,
    PublicationState.PUBLISHED, pairs.associateWith { "image-stable-$version" })
private fun onBeta(number: Long) = LiveOffer(number, "image-beta-$number")
private fun onStable(version: String) = LiveOffer(checkNotNull(StableVersion.parse(version)), "image-stable-$version")
private fun waiting(reason: StepBlock) = listOf<LiveStep>(Waiting(reason))
private val settled = listOf<LiveStep>(Settled)

/** Local records. By default a test confirms Stable for the attested pairs; no real pair is admitted anywhere. */
private data class Source(val betas: List<BetaRelease>, val stables: List<StableRelease> = emptyList(),
    val admitted: Set<ModelStock> = stables.flatMap { it.verifiedLiveImages.keys }.toSet())
private fun source(vararg betas: BetaRelease) = Source(betas.asList())
private infix fun Source.and(release: StableRelease) = Source(betas, stables + release)

/** Reported for the real Engine.row at f4293233 with a saved Beta choice. A model of that report, not the client. */
private fun ClientView.savedBeta(pair: ModelStock): LiveOffer<*>? = beta[pair] ?: stable?.get(pair)

/** Reported reader limits: a build needs a stock and a model has one build per channel. The encoding itself is unknown. */
private data class Build<V : Comparable<V>>(val model: String, val offer: LiveOffer<V>, val stocks: Set<String>)
private fun <V : Comparable<V>> decode(channel: List<Build<V>>): Map<ModelStock, LiveOffer<V>> {
    require(channel.all { it.stocks.isNotEmpty() }) { "empty stock" }
    require(channel.distinctBy { it.model }.size == channel.size) { "duplicate channel" }
    return channel.flatMap { build -> build.stocks.map { ModelStock(build.model, it) to build.offer } }.toMap()
}
private fun <V : Comparable<V>> encode(offers: Map<ModelStock, LiveOffer<V>>): List<Build<V>> =
    offers.entries.groupBy({ it.key.model to it.value }, { it.key.stock }).map { (key, stocks) -> Build(key.first, key.second, stocks.toSet()) }
private fun reread(view: ClientView) = ClientView(decode(encode(view.beta)), view.stable?.let { decode(encode(it)) })

private class Cases(val registry: Registry, val starts: LiveStarts) {
    val beta26 = beta(26, max, maxNext, pro, t10)
    val beta27 = beta(27, max, maxNext, pro, t10)
    val stable1 = stable("1.0.10", max)
    // Expresses both channels in memory only. No claim about any real catalog encoding.
    val start = ClientView(listOf(max, maxNext, pro, t10).associateWith { onBeta(26) }, emptyMap())

    fun pick(pair: ModelStock, from: Source) = selectLiveCandidates(registry, starts, pair, from.betas, from.stables, from.admitted)
    fun step(view: ClientView, pair: ModelStock, from: Source) = planLiveStep(view, VERIFIED, pair, pick(pair, from), true)
    fun write(view: ClientView, pairs: List<ModelStock>, from: Source, open: Boolean = true) =
        planModelWrite(view, VERIFIED, pairs.associateWith { pick(it, from) }, open)

    /** Repeats event, write and re-read until nothing changes; returns the last view and every step of the first pair. */
    fun run(first: ClientView, pairs: List<ModelStock>, from: Source, open: Boolean = true): Pair<ClientView, List<LiveStep>> {
        var view = first
        val steps = mutableListOf<LiveStep>()
        while (true) {
            val write = write(view, pairs, from, open)
            write.steps[pairs.first()]?.let(steps::add)
            val next = checkNotNull(write.expected) { "held: ${write.steps}" }
            if (next == view) return view to steps
            check(steps.size < 5) { "no fixed point: $steps" }
            check(pairs.all { view.savedBeta(it) == null || next.savedBeta(it) != null }) { "client left without an offer after ${write.steps}" }
            check((view.beta.keys + view.stable.orEmpty().keys - pairs.toSet()).all {
                next.beta[it] == view.beta[it] && next.stable?.get(it) == view.stable?.get(it) }) { "neighbour changed" }
            if (next.stable != null) check(write.confirmed(reread(next), VERIFIED))
            view = next
        }
    }
    fun run(first: ClientView, pair: ModelStock, from: Source, open: Boolean = true) = run(first, listOf(pair), from, open)

    fun beta25to26() {
        val target = BetaTarget(max.model, max.stock)
        val slot25 = mapOf(target to LiveBeta(25, "image-beta-25"))
        val base = CatalogHead.fixture(mapOf(CatalogName.V1 to CatalogDocument.fixture(10, slot25),
            CatalogName.V2 to CatalogDocument.fixture(20, slot25), CatalogName.V3 to CatalogDocument.fixture(30, emptyMap())))
        val beta25 = beta(25, max)
        for (from in listOf(source(beta25, beta26), source(beta26, beta25), source(beta25, beta26, beta25, beta26))) {
            val writer = LocalLiveCatalog(base)
            val writes = base.documents.mapValues { (_, doc) -> write(doc.clientView(), listOf(max), from) }
            fun steps() = writer.head().documents.values.map { step(it.clientView(), max, from) }
            fun edit() = ReconciledEdit(writer.head().version, target,
                writer.head().documents.mapValues { it.value.slots[target] }, LiveBeta(26, "image-beta-26"))
            check(steps().all { it == OfferBeta(onBeta(26)) })
            val pending = (writer.prepare(edit()) as PrepareResult.Staged).pending
            check(writer.finish(pending, pending.expectedPairs.mapValues { PairEvidence(it.value, VERIFIED) }) is CommitResult.Committed)
            for ((name, doc) in writer.head().documents) {
                check(doc.serial == base.documents.getValue(name).serial + 1)
                check(writes.getValue(name).confirmed(doc.clientView(), VERIFIED))
            }
            check(steps().all { it == Settled } && writer.prepare(edit()) is PrepareResult.Unchanged)
            // An incomplete source read cannot move the pair back.
            check(writer.head().documents.values.all { step(it.clientView(), max, source(beta25)) == Waiting(ROLLBACK) })
        }
    }

    /** Beta permission and Stable confirmation are independent, and neither widens the common Live limits. */
    fun stableAdmission() {
        val attested = Source(listOf(beta26, beta27), listOf(stable("1.0.10", max, maxNext)), emptySet())
        // Beta is allowed, Stable is not confirmed: nothing moves, not even to a newer beta.
        check(pick(max, attested).let { it.beta?.number == 27L && it.stable != null && !it.stableAdmitted })
        check(run(start, both, attested) == start to waiting(STABLE_NOT_ADMITTED))
        // Confirmation is per model and stock.
        val (one, _) = run(start, both, attested.copy(admitted = setOf(max)))
        check(both.map { one.savedBeta(it) } == listOf(onStable("1.0.10"), onBeta(26)))
        for (foreign in listOf(pro, max.copy(stock = "1.3.38"), max.copy(model = "H0063"))) {
            check(run(start, both, attested.copy(admitted = setOf(foreign))) == start to waiting(STABLE_NOT_ADMITTED))
        }
        // Losing the confirmation later does not bring beta back.
        check(run(one, max, attested) == one to waiting(STABLE_NOT_ADMITTED))

        // Beta refused by the registry, Stable confirmed. Synthetic hardware; the real G0058 stays refused below.
        val closed = ModelStock("g0058", "v1.2.3")
        val fixture = Registry.parse("""
            [model_g0058]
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
            members = 'g0058'
            recipe = 'fixture'
            beta = 'OUTSIDE_WAVE'
            stock = 'v1.2.3'
            buildApps = 'Fixture'
        """.trimIndent())
        val rows = LiveStarts.parse("${LiveStarts.HEAD}\n${closed.model}\t${closed.stock}\tcatalog 1, 1.0.0-beta1\n", fixture)
        check(fixture.profiles.getValue(closed.model).beta != Beta.REVIEW_ONLY)
        fun closedPick(admitted: Set<ModelStock>) =
            selectLiveCandidates(fixture, rows, closed, listOf(beta(27, closed)), listOf(stable("1.0.10", closed)), admitted)
        val empty = ClientView(emptyMap(), emptyMap())
        check(closedPick(setOf(closed)).beta == null)
        check(planLiveStep(empty, VERIFIED, closed, closedPick(setOf(closed)), false) == OfferStable(onStable("1.0.10")))
        check(planLiveStep(empty, VERIFIED, closed, closedPick(emptySet()), true) == Waiting(STABLE_NOT_ADMITTED))

        // Even confirming every declared pair opens nothing beyond the rows of live-starts.tsv.
        val pairs = registry.matrix().flatMap { row -> row.profile.members.map { ModelStock(it, row.stock) } }
        val every = Source(listOf(beta(27, *pairs.toTypedArray())), listOf(stable("1.0.10", *pairs.toTypedArray())))
        val compatible = pairs.filter { pick(it, every).stable != null }
        check(compatible.isNotEmpty() && compatible == pairs.filter(starts::open))
        check(compatible.none { it.model in setOf("g0153", "kd11cn", "g0058") } && ModelStock("g0118", "v6.16.24") !in compatible)
        check(pairs.none { pick(it, every.copy(admitted = emptySet())).stableAdmitted })
        println("livechannel pairs=${pairs.size} live-compatible=${compatible.size} beta=${pairs.count { pick(it, every).beta != null }}")
    }

    fun stableOrder() {
        val old = stable("1.0.9", max)
        for (from in listOf(source(beta26) and old and stable1, source(beta26) and stable1 and old)) {
            check(pick(max, from).stable?.version == StableVersion(1, 0, 10))
            check(run(start, max, from).first.savedBeta(max) == onStable("1.0.10"))
        }
        val (shown, _) = run(start, max, source(beta26) and old)
        check(shown.savedBeta(max) == onStable("1.0.9"))
        val (next, steps) = run(shown, max, source(beta26) and old and stable1)
        check(steps == listOf(OfferStable(onStable("1.0.10")), Settled) && next.savedBeta(max) == onStable("1.0.10"))
        check(run(next, max, source(beta26) and old) == next to waiting(ROLLBACK))
        val ordered = listOf("1.0.9", "1.0.10", "1.0.11", "1.1.0", "1.9.9", "1.10.0", "2.0.0").map { checkNotNull(StableVersion.parse(it)) }
        check(ordered.reversed().sorted() == ordered)
        for (bad in listOf("", "1.0", "1.0.10-beta35", "1.0.10 ", "v1.0.10", "1.0.010", "1.0.-1", "1.0.10.1", "35")) {
            check(StableVersion.parse(bad) == null) { bad }
        }
        // Two tags with one version have no known precedence.
        check(pick(max, source(beta26) and old and stable1 and stable1.copy(tag = "other")).stable == null)
    }

    fun savedBetaClient() {
        check(start.savedBeta(max) == onBeta(26))
        val from = source(beta26) and stable1
        val (done, steps) = run(start, max, from)
        check(steps == listOf(OfferStable(onStable("1.0.10")), RetireBeta(onBeta(26), onStable("1.0.10")), Settled))
        // Stable alone does not reach this client while the finished beta is still listed.
        check(write(start, listOf(max), from).expected?.savedBeta(max) == onBeta(26))
        check(done.savedBeta(max) == onStable("1.0.10") && max !in done.beta)
        // The release history still proves beta26; only the offer ended.
        check(pick(max, from).beta?.number == 26L)
    }

    /** Beta covers stocks A and B; the reported old generator drops beta for the whole model once Stable is out. */
    fun partialCoverage() {
        fun oldGenerator(view: ClientView) = view.copy(beta = view.beta.filterKeys { it.model != max.model })
        fun shown(view: ClientView) = both.map { view.savedBeta(it) }
        // Two signed catalog versions with different neighbours are planned and read back separately.
        val catalogs = listOf(start, start.copy(beta = start.beta - t10))
        val from = source(beta26) and stable1
        for (catalog in catalogs) {
            val (full, _) = run(catalog, both, source(beta26) and stable("1.0.10", max, maxNext))
            check(shown(full) == listOf(onStable("1.0.10"), onStable("1.0.10")))
            check(encode(full.beta).none { it.model == max.model }) { "empty beta build kept" }

            val (part, _) = run(catalog, both, from)
            check(shown(part) == listOf(onStable("1.0.10"), onBeta(26)))
            check(encode(part.beta).single { it.model == max.model }.stocks == setOf(maxNext.stock))
            // B keeps receiving compatible betas after A has moved.
            check(shown(run(part, both, source(beta26, beta27) and stable1).first) == listOf(onStable("1.0.10"), onBeta(27)))

            val offered = checkNotNull(write(catalog, both, from).expected)
            val retire = write(offered, both, from)
            check(retire.steps == mapOf(max to RetireBeta(onBeta(26), onStable("1.0.10")), maxNext to Settled))
            check(shown(oldGenerator(offered)) == listOf(onStable("1.0.10"), null))
            check(!retire.confirmed(oldGenerator(offered), VERIFIED)) { "lost stock accepted" }
        }
        val writes = catalogs.map { write(checkNotNull(write(it, both, from).expected), both, from) }
        val read = writes.map { checkNotNull(it.expected) }
        check(writes.indices.all { writes[it].confirmed(read[it], VERIFIED) })
        // The second catalog version still being old, or answering with the first one's content, is not confirmed.
        check(!writes[1].confirmed(catalogs[1], VERIFIED) && !writes[1].confirmed(read[0], VERIFIED))
    }

    fun oneBuildPerChannel() {
        // Stable and a newer beta for the other stock never share a write that would list two beta builds.
        val (moved, _) = run(start, both, source(beta26, beta(27, maxNext)) and stable1)
        check(both.map { moved.savedBeta(it) } == listOf(onStable("1.0.10"), onBeta(27)))
        // Newer releases that cover only one stock are held instead of dropping the other stock.
        check(write(start, both, source(beta26, beta(27, max))).expected == null)
        // Another model in that state does not hold this one.
        val foreign = start.copy(beta = start.beta + (max to onBeta(27)))
        check(write(foreign, listOf(pro), source(beta27)).expected?.beta?.get(pro) == onBeta(27))
        val wide = stable("1.0.10", max, maxNext)
        val (shown, _) = run(start, both, source() and wide)
        val held = write(shown, both, source() and wide and stable("1.0.11", max))
        check(held.expected == null && !held.confirmed(shown, VERIFIED))
        check(runCatching { decode(listOf(Build("h0063", onBeta(26), emptySet()))) }.isFailure)
        check(runCatching { decode(encode(mapOf(max to onBeta(27), maxNext to onBeta(26)))) }.isFailure)
        check(runCatching { write(start, listOf(max, pro), source(beta26)) }.isFailure)
    }

    fun lateBeta() {
        val from = source(beta26) and stable1
        val (done, _) = run(start, max, from)
        val between = checkNotNull(write(start, listOf(max), from).expected)
        for (betas in listOf(listOf(beta26, beta27), listOf(beta27, beta26), listOf(beta27, beta27), listOf(beta27))) {
            for (view in listOf(start, between, done)) {
                val (end, taken) = run(view, max, Source(betas, listOf(stable1)))
                check(end == done && taken.none { it is OfferBeta }) { "$taken" }
            }
        }
    }

    /** Counted inside of its x.y.z, 1.0.11-beta1 follows 1.0.10-beta49 and the Stable 1.0.10. The code says so, the number of the beta does not. */
    fun raisedBeta() {
        fun named(version: String, code: Long) = BetaRelease("fixture-$version", code, PublicationState.PUBLISHED, both.associateWith { "image-beta-$code" })
        val last = named("1.0.10-beta49", 1001049)
        val first = named("1.0.11-beta1", 1001101)
        check(listOf(last, first).all { registry.profiles.getValue(max.model).codeOf(it.tag.removePrefix("fixture-"))?.toLong() == it.number })
        val shown = ClientView(both.associateWith { onBeta(last.number) }, emptyMap())
        for (from in listOf(source(last, first), source(first, last))) check(run(shown, both, from).second == listOf(OfferBeta(onBeta(first.number)), Settled))

        // Beside a Stable: whoever follows betas gets it, everybody else stays on the Stable. An older beta still ends with it.
        val from = source(last, first) and stable("1.0.10", max, maxNext)
        val (done, steps) = run(shown, both, from)
        check(steps == listOf(OfferStable(onStable("1.0.10")), OfferBeta(onBeta(first.number)), Settled)) { "$steps" }
        check(both.all { done.savedBeta(it) == onBeta(first.number) && done.stable?.get(it) == onStable("1.0.10") })
        check(run(shown, both, from, open = false).first.let { closed -> both.all { closed.savedBeta(it) == onStable("1.0.10") && it !in closed.beta } })
        // Withdrawn, it is neither taken away nor replaced by an older one.
        val stable10 = stable("1.0.10", max, maxNext)
        check(run(done, both, source(last) and stable10) == done to waiting(ROLLBACK))
        check(run(done, both, source() and stable10) == done to waiting(NO_COMPATIBLE_RELEASE))
        val (end, _) = run(done, both, from and stable("1.0.11", max, maxNext))
        check(both.all { end.savedBeta(it) == onStable("1.0.11") && it !in end.beta })
    }

    fun repeatedEvent() {
        val from = source(beta26) and stable1
        val (done, _) = run(start, max, from)
        repeat(2) { check(run(done, max, Source(from.betas + from.betas, from.stables + from.stables)) == done to settled) }
    }

    fun stocksAndNeighbours() {
        val from = source(beta26, beta27) and stable("1.0.10", maxNext)
        var view = start
        for (pairs in listOf(listOf(maxNext, max), listOf(pro), listOf(t10))) view = run(view, pairs, from).first
        check(view.beta == listOf(max, pro, t10).associateWith { onBeta(27) })
        check(view.stable == mapOf(maxNext to onStable("1.0.10")))
        // Attested and confirmed pairs without a row in live-starts.tsv gain nothing from either channel.
        for (blocked in listOf(ModelStock("g0118", "v6.16.24"), max.copy(stock = "v0.0.0"), ModelStock("g0153", "v6.9.26"),
            ModelStock("kd11cn", "1.1.52.6"), ModelStock("g0058", "v1.7.116"))) {
            val claimed = source(beta(27, blocked)) and stable("1.0.10", blocked)
            check(pick(blocked, claimed) == LiveCandidates(null, null, true)) { "$blocked" }
            check(step(view, blocked, claimed) == Waiting(NO_COMPATIBLE_RELEASE))
        }
        val liveOnly = ModelStock("g0171", "v1.2.11")
        check(pick(liveOnly, source() and stable("1.0.10", liveOnly)).stable != null)
    }

    fun noStable() {
        val from = source(beta26, beta27) and stable1
        check(run(start, t10, from).first.savedBeta(t10) == onBeta(27))
        check(run(start, t10, from, open = false) == start to waiting(BETA_CLOSED))
        check(run(start, t10, source() and stable1) == start to waiting(NO_COMPATIBLE_RELEASE))
        // A closed beta period does not affect a confirmed Stable.
        check(run(start, max, from, open = false).first.savedBeta(max) == onStable("1.0.10"))
    }

    fun rejectedStable() {
        val confirmed = setOf(max, maxNext)
        val states = PublicationState.entries - PublicationState.PUBLISHED
        val bad = states.map { listOf(stable1.copy(state = it)) } + listOf(
            listOf(stable1.copy(version = "1.0.10-beta35")), listOf(stable1.copy(version = "")), listOf(stable1.copy(tag = " ")),
            listOf(stable1.copy(verifiedLiveImages = mapOf(max to ""))), listOf(stable("1.0.10")),
            listOf(stable("1.0.10", maxNext)), listOf(stable1, stable1.copy(state = PublicationState.REVOKED)))
        for (rows in bad) {
            check(pick(max, Source(listOf(beta26), rows, confirmed)).let { it.stable == null && it.beta?.number == 26L }) { "$rows" }
            check(run(start, max, Source(listOf(beta26), rows, confirmed)) == start to settled) { "$rows" }
        }
        // One tag claimed by both channels proves neither.
        val claimed = pick(max, Source(listOf(beta26, beta27), listOf(stable1.copy(tag = beta27.tag)), confirmed))
        check(claimed.stable == null && claimed.beta?.number == 26L)
    }

    fun withdrawnStable() {
        val stable2 = stable("1.0.11", max)
        val revoked2 = stable2.copy(state = PublicationState.REVOKED)
        val (done, _) = run(start, max, source(beta26) and stable1 and stable2)
        check(done.savedBeta(max) == onStable("1.0.11"))
        check(run(done, max, source(beta27) and stable1 and revoked2) == done to waiting(ROLLBACK))
        check(run(done, max, source(beta27) and revoked2) == done to waiting(STABLE_WITHDRAWN))
        check(run(done, max, source() and stable2.copy(verifiedLiveImages = mapOf(max to "other-image"))) == done to waiting(COLLISION))
        // Withdrawn between the two writes: beta is still listed and must not be retired.
        val between = checkNotNull(write(start, listOf(max), source(beta26) and stable2).expected)
        check(run(between, max, source(beta26) and revoked2) == between to waiting(STABLE_WITHDRAWN))
        check(between.savedBeta(max) == onBeta(26))
    }

    fun unverifiedReadBack() {
        val from = source(beta26) and stable1
        val between = checkNotNull(write(start, listOf(max), from).expected)
        val retire = write(between, listOf(max), from)
        val done = checkNotNull(retire.expected)
        check(retire.steps.values.single() is RetireBeta)
        for (verdict in EvidenceVerdict.entries - VERIFIED) {
            check(planLiveStep(between, verdict, max, pick(max, from), true) == Waiting(UNVERIFIED_READ_BACK))
            check(!retire.confirmed(done, verdict))
        }
        // An old cache after restart still decodes beta26 and is not a completed transition.
        check(!retire.confirmed(between, VERIFIED) && !retire.confirmed(start, VERIFIED) && retire.confirmed(done, VERIFIED))
        check(!retire.confirmed(done.copy(stable = emptyMap()), VERIFIED)) { "lost Stable accepted" }
    }

    fun priorFormat() {
        val slots = listOf(max, pro).associate { BetaTarget(it.model, it.stock) to LiveBeta(26, "image-beta-26") }
        val bytes = CatalogDocument.fixture(40, slots).fixtureJson()
        val view = parseDocument(bytes).clientView()
        for (betas in listOf(listOf(beta26), listOf(beta26, beta27))) {
            check(run(view, max, Source(betas, listOf(stable1))) == view to waiting(STABLE_NOT_EXPRESSIBLE))
        }
        check(view.savedBeta(max) == onBeta(26) && parseDocument(bytes).fixtureJson().contentEquals(bytes))
        check(run(view, pro, source(beta26, beta27) and stable1).first.savedBeta(pro) == onBeta(27))
        // The existing local reader refuses an unknown field; Stable cannot be slipped into the current document.
        val invented = bytes.decodeToString().replace("]}\n", "],\"stable\":[]}\n")
        check(invented != bytes.decodeToString() && runCatching { parseDocument(invented.encodeToByteArray()) }.isFailure)
    }

    val all: Map<String, () -> Unit> = linkedMapOf(
        "beta25-to-26" to ::beta25to26, "stable-admission" to ::stableAdmission, "stable-order" to ::stableOrder,
        "saved-beta-client" to ::savedBetaClient, "partial-coverage" to ::partialCoverage,
        "one-build-per-channel" to ::oneBuildPerChannel, "late-beta" to ::lateBeta, "raised-beta" to ::raisedBeta, "repeated-event" to ::repeatedEvent,
        "stocks-and-neighbours" to ::stocksAndNeighbours, "no-stable" to ::noStable,
        "rejected-stable" to ::rejectedStable, "withdrawn-stable" to ::withdrawnStable,
        "unverified-read-back" to ::unverifiedReadBack, "prior-format" to ::priorFormat,
    )
}

fun main(args: Array<String>) {
    require(args.size == 2) { "expected registry path and comma-separated cases, or all" }
    val path = Path.of(args[0])
    val registry = Registry.load(path)
    val cases = Cases(registry, LiveStarts.load(path, registry)).all
    val selected = if (args[1] == "all") cases.keys.toList() else args[1].split(',')
    require(selected.size == selected.toSet().size && selected.all { it in cases }) { "BLOCKED: no matching livechannel cases" }
    for (name in selected) {
        cases.getValue(name).invoke()
        println("livechannel $name OK")
    }
    println("livechannel executed=${selected.size}")
}
