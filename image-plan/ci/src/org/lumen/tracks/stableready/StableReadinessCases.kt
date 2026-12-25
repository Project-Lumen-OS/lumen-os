// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.stableready

import java.nio.file.Path
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Registry
import org.lumen.tracks.live.CatalogName
import org.lumen.tracks.live.CatalogName.*
import org.lumen.tracks.live.ClientView
import org.lumen.tracks.live.EvidenceVerdict
import org.lumen.tracks.live.EvidenceVerdict.VERIFIED
import org.lumen.tracks.live.LiveOffer
import org.lumen.tracks.live.LiveStep
import org.lumen.tracks.live.ModelWrite
import org.lumen.tracks.live.PairEvidence
import org.lumen.tracks.live.PairRevision
import org.lumen.tracks.live.StepBlock
import org.lumen.tracks.live.planModelWrite
import org.lumen.tracks.releasepick.*
import org.lumen.tracks.stableready.PermanentInstall.*
import org.lumen.tracks.stableready.StableIssue.*

// Synthetic observations only. Pairs are declared ones; no real pair is admitted to Stable anywhere.
private val max = ModelStock("h0063", "v1.3.38")
private val maxNext = ModelStock("h0063", "v1.3.44")
private val pro = ModelStock("h0062", "v1.3.38")
private val t10 = ModelStock("g0070", "v1.6.3")
private val liveOnly = ModelStock("kd11cn", "1.1.52.6")

private fun onBeta(number: Long) = LiveOffer(number, "image-beta-$number")
private fun onStable(version: String) = LiveOffer(checkNotNull(StableVersion.parse(version)), "image-stable-$version")
private fun beta(number: Long, vararg pairs: ModelStock) = BetaRelease("fixture-1.0.10-beta$number", number,
    PublicationState.PUBLISHED, pairs.associateWith { "image-beta-$number" })
private fun stable(version: String, vararg pairs: ModelStock) = StableRelease("fixture-$version", version,
    PublicationState.PUBLISHED, pairs.associateWith { "image-stable-$version" })

private data class Source(val betas: List<BetaRelease>, val stables: List<StableRelease>, val admitted: Set<ModelStock>)

/** Stated here, as an adapter would state policy and the declared client list. Two clients share one catalog. */
private val catalogs = setOf(V1, V2)
private val clients = mapOf("1.0.14" to V1, "1.0.16" to V2, "fixture-v2" to V2)
private val firstSerial = mapOf(V1 to 10L, V2 to 20L, V3 to 30L)

private fun StableIssue.at(pair: ModelStock, catalog: CatalogName? = null) = StableFinding(this, pair, catalog)
private fun StableIssue.at(catalog: CatalogName) = StableFinding(this, catalog = catalog)
private fun StableIssue.at(run: ClientRun) = StableFinding(this, run = run)

private fun revision(name: CatalogName, serial: Long) =
    PairRevision(name, serial, (name.ordinal * 1000L + serial).toString(16).padStart(64, '0'))
private fun old(name: CatalogName) = revision(name, firstSerial.getValue(name))
private fun new(name: CatalogName) = revision(name, firstSerial.getValue(name) + 2)

/** The reported choice of an old client with a saved Beta, as in LiveChannelCases, and an assumed default one.
 * A model of the client, not the client.
 */
private fun ClientView.choice(pair: ModelStock, saved: SavedChannel): LiveOffer<*>? = when (saved) {
    SavedChannel.BETA -> beta[pair] ?: stable?.get(pair)
    SavedChannel.DEFAULT -> stable?.get(pair) ?: beta[pair]
}

private class Cases(val registry: Registry, val starts: LiveStarts) {
    private var comparisons = 0
    val compared: Int get() = comparisons

    private val beta26 = beta(26, max, maxNext, pro, t10)
    private val stable1 = stable("1.0.10", max)
    private val wanted = mapOf(max to onStable("1.0.10"))
    private val source = Source(listOf(beta26), listOf(stable1), setOf(max))
    private val rights = mapOf(max to PairRights(ALLOWED, setOf("prior")), maxNext to PairRights(FORBIDDEN, setOf("prior")),
        pro to PairRights(ALLOWED, setOf("prior", "ota")), t10 to PairRights(FORBIDDEN, emptySet()))

    // Different neighbours: one catalog's answer cannot stand in for the other.
    private val onBetaViews = mapOf(
        V1 to ClientView(listOf(max, maxNext, pro).associateWith { onBeta(26) }, emptyMap()),
        V2 to ClientView(listOf(max, maxNext, pro).associateWith { onBeta(26) }, mapOf(t10 to onStable("1.0.9"))),
    )
    private val finished = settle(onBetaViews, listOf(max), source)
    private val request = request()
    private val good = observe(finished)

    private fun pick(pair: ModelStock, from: Source) =
        selectLiveCandidates(registry, starts, pair, from.betas, from.stables, from.admitted)
    private fun write(view: ClientView, pairs: List<ModelStock>, from: Source, readBack: EvidenceVerdict = VERIFIED,
        open: Boolean = true) =
        planModelWrite(view, readBack, pairs.associateWith { pick(it, from) }, open)

    /** Runs the /47 planner on every catalog until it changes nothing more. */
    private fun settle(views: Map<CatalogName, ClientView>, pairs: List<ModelStock>, from: Source) = views.mapValues { (_, first) ->
        generateSequence(first) { view -> checkNotNull(write(view, pairs, from).expected).takeIf { it != view } }.last()
    }

    private fun read(revision: PairRevision, view: ClientView, granted: Map<ModelStock, PairRights>) =
        CatalogRead(PairEvidence(revision, VERIFIED), view, granted)
    private fun request(pairs: Map<ModelStock, LiveOffer<StableVersion>> = wanted, before: Map<CatalogName, ClientView> = onBetaViews,
        granted: Map<ModelStock, PairRights> = rights) =
        StableRequest(pairs, catalogs, clients, catalogs.associateWith(::new),
            before.mapValues { (name, view) -> read(old(name), view, granted) })

    /** What an adapter would report if the catalogs read as [views] and every client restarted over its old cache. */
    private fun observe(views: Map<CatalogName, ClientView>, from: Source = source, pairs: List<ModelStock> = listOf(max),
        granted: Map<ModelStock, PairRights> = rights): StableObservations {
        val runs = clients.keys.flatMap { client ->
            listOf(SavedChannel.BETA, SavedChannel.DEFAULT).flatMap { saved -> pairs.map { ClientRun(client, saved, it) } }
        }
        return StableObservations(
            pairs.associateWith { pick(it, from) },
            views.mapValues { (name, view) -> read(new(name), view, granted) },
            runs.associateWith { run ->
                val name = clients.getValue(run.client)
                StableColdStart(VERIFIED, old(name), new(name), views.getValue(name).choice(run.pair, run.saved),
                    granted.getValue(run.pair).install, run.saved)
            },
        )
    }
    private fun StableObservations.catalog(name: CatalogName, edit: CatalogRead.() -> CatalogRead) =
        copy(catalogs = catalogs + (name to catalogs.getValue(name).edit()))
    private fun StableObservations.view(name: CatalogName, edit: ClientView.() -> ClientView) = catalog(name) { copy(view = view.edit()) }
    private fun StableObservations.start(run: ClientRun, edit: StableColdStart.() -> StableColdStart) =
        copy(coldStarts = coldStarts + (run to coldStarts.getValue(run).edit()))

    private fun expect(request: StableRequest?, observed: StableObservations?, findings: Collection<StableFinding>) {
        comparisons++
        val actual = compareStableTransition(request, observed)
        check(actual == findings.toSet()) { "expected ${findings.toSet()}, got $actual" }
    }
    private fun expect(request: StableRequest?, observed: StableObservations?, vararg findings: StableFinding) =
        expect(request, observed, findings.asList())

    /** Every catalog still offers beta and nothing else, so every client stays on it. */
    private val unchanged = catalogs.flatMap { listOf(STABLE_NOT_OFFERED.at(max, it), BETA_STILL_OFFERED.at(max, it)) } +
        good.coldStarts.keys.map { WRONG_SELECTION.at(it) }

    fun finishedTransition() {
        check(finished.values.all { max !in it.beta && it.stable?.get(max) == wanted[max] && it.beta[maxNext] == onBeta(26) })
        expect(request, good)
        // Both stocks of one model in one request, with a newer beta still in the release history.
        val both = listOf(max, maxNext)
        val wide = Source(listOf(beta26, beta(27, max, maxNext)), listOf(stable("1.0.10", max, maxNext)), both.toSet())
        expect(request(both.associateWith { onStable("1.0.10") }), observe(settle(onBetaViews, both, wide), wide, both))
        // From an older Stable that still had an overriding beta.
        val earlier = onBetaViews.mapValues { it.value.copy(stable = it.value.stable.orEmpty() + (max to onStable("1.0.9"))) }
        expect(request(before = earlier), observe(settle(earlier, listOf(max), source)))
    }

    fun noInputs() {
        expect(null, good, StableFinding(INCOMPLETE_REQUEST))
        expect(null, null, StableFinding(INCOMPLETE_REQUEST))
        expect(request, null, StableFinding(NO_OBSERVATIONS))
        val before = request.before
        fun priorV2(edit: CatalogRead.() -> CatalogRead) = request.copy(before = before + (V2 to before.getValue(V2).edit()))
        val incomplete = listOf(
            request.copy(pairs = emptyMap()), request.copy(catalogs = emptySet()), request.copy(clients = emptyMap()),
            request.copy(head = emptyMap()), request.copy(before = emptyMap()),
            // One of the two mandatory catalogs is forgotten everywhere, consistently.
            StableRequest(wanted, setOf(V1), mapOf("1.0.14" to V1), request.head - V2, before - V2),
            request.copy(clients = mapOf("1.0.14" to V1)), request.copy(clients = clients + ("fixture-v3" to V3)),
            request.copy(clients = clients + (" " to V1)), request.copy(head = request.head - V2),
            request.copy(before = before - V2), request.copy(head = request.head + (V2 to new(V1))),
            priorV2 { copy(evidence = PairEvidence(old(V1), VERIFIED)) },
            priorV2 { copy(evidence = evidence.copy(signatureCheck = EvidenceVerdict.UNKNOWN)) },
            priorV2 { copy(evidence = evidence.copy(signatureCheck = EvidenceVerdict.REJECTED)) },
            priorV2 { copy(rights = rights - max) }, priorV2 { copy(rights = rights - pro) }, priorV2 { copy(rights = rights - t10) },
        )
        for (bad in incomplete) expect(bad, good, StableFinding(INCOMPLETE_REQUEST))
        // Nothing observed: the gaps are named from the request, one per pair, catalog and client run.
        expect(request, StableObservations(emptyMap(), emptyMap(), emptyMap()), listOf(MISSING_OBSERVATION.at(max)) +
            listOf(V1, V2).map { MISSING_OBSERVATION.at(it) } +
            listOf("1.0.14", "1.0.16", "fixture-v2").flatMap { client ->
                SavedChannel.entries.map { MISSING_OBSERVATION.at(ClientRun(client, it, max)) }
            })
    }

    fun missingOrForeign() {
        expect(request, good.copy(candidates = emptyMap()), MISSING_OBSERVATION.at(max))
        for (name in catalogs) expect(request, good.copy(catalogs = good.catalogs - name), MISSING_OBSERVATION.at(name))
        check(good.coldStarts.size == 6)
        for (run in good.coldStarts.keys) {
            expect(request, good.copy(coldStarts = good.coldStarts - run), MISSING_OBSERVATION.at(run))
        }
        // A second requested pair is demanded even though every answer is about the first one.
        val both = listOf(max, maxNext).associateWith { onStable("1.0.10") }
        expect(request(both), good, listOf(MISSING_OBSERVATION.at(maxNext)) +
            catalogs.flatMap { listOf(STABLE_NOT_OFFERED.at(maxNext, it), BETA_STILL_OFFERED.at(maxNext, it)) } +
            good.coldStarts.keys.map { MISSING_OBSERVATION.at(it.copy(pair = maxNext)) })
        val foreign = ClientRun("1.0.99", SavedChannel.BETA, max)
        expect(request, good.copy(coldStarts = good.coldStarts + (foreign to good.coldStarts.values.first())),
            UNREQUESTED_OBSERVATION.at(foreign))
        expect(request, good.copy(catalogs = good.catalogs + (V3 to read(new(V3), finished.getValue(V2), rights))),
            UNREQUESTED_OBSERVATION.at(V3))
        expect(request, good.copy(candidates = good.candidates + (pro to pick(pro, source))), UNREQUESTED_OBSERVATION.at(pro))
    }

    fun exactRelease() {
        val others = listOf(onStable("1.0.9"), onStable("1.0.11"), onStable("1.0.10").copy(image = "other-image"),
            onStable("1.0.11").copy(image = "image-stable-1.0.10"))
        for (other in others) {
            val chosen = good.candidates.getValue(max)
            val moved = checkNotNull(chosen.stable).copy(version = other.version, liveImage = other.image)
            expect(request, good.copy(candidates = mapOf(max to chosen.copy(stable = moved))), RELEASE_CHANGED.at(max))
            for (name in catalogs) {
                expect(request, good.view(name) { copy(stable = stable.orEmpty() + (max to other)) }, STABLE_NOT_OFFERED.at(max, name))
            }
            for (run in good.coldStarts.keys) {
                expect(request, good.start(run) { copy(selected = other) }, WRONG_SELECTION.at(run))
            }
        }
        for (name in catalogs) {
            expect(request, good.view(name) { copy(beta = beta + (max to onBeta(26))) }, BETA_STILL_OFFERED.at(max, name))
            expect(request, good.view(name) { copy(stable = stable.orEmpty() - max) }, STABLE_NOT_OFFERED.at(max, name))
        }
        for (run in good.coldStarts.keys) {
            for (selected in listOf(null, onBeta(26))) {
                expect(request, good.start(run) { copy(selected = selected) }, WRONG_SELECTION.at(run))
            }
        }
    }

    fun signaturesAndRevisions() {
        for (name in catalogs) {
            val finding = UNVERIFIED_READ_BACK.at(name)
            for (verdict in EvidenceVerdict.entries - VERIFIED) {
                expect(request, good.catalog(name) { copy(evidence = evidence.copy(signatureCheck = verdict)) }, finding)
            }
            // The other catalog, the older one, the same serial over other bytes, the same bytes under another serial.
            val twin = new(name).copy(jsonSha256 = "f".repeat(64))
            for (revision in listOf(new((catalogs - name).single()), old(name), twin, new(name).copy(serial = 99))) {
                expect(request, good.catalog(name) { copy(evidence = PairEvidence(revision, VERIFIED)) }, finding)
            }
            // Expected heads that never moved past the prior read, followed consistently by every observation.
            val prior = old(name)
            for (head in listOf(prior, twin.copy(serial = prior.serial), twin.copy(serial = prior.serial - 1),
                new(name).copy(jsonSha256 = prior.jsonSha256))) {
                val follow = good.catalog(name) { copy(evidence = PairEvidence(head, VERIFIED)) }.let { seen ->
                    seen.copy(coldStarts = seen.coldStarts.mapValues { (run, start) ->
                        if (clients[run.client] == name) start.copy(loaded = head) else start
                    })
                }
                expect(request.copy(head = request.head + (name to head)), follow, REVISION_NOT_ADVANCED.at(name))
            }
        }
    }

    fun oldCache() {
        for (run in good.coldStarts.keys) {
            val name = clients.getValue(run.client)
            // The restarted client kept its old catalog while both catalogs already read back correctly.
            expect(request, good.start(run) { copy(loaded = old(name), selected = onBeta(26)) },
                STALE_CATALOG.at(run), WRONG_SELECTION.at(run))
            for (loaded in listOf(null, old(name), new((catalogs - name).single()))) {
                expect(request, good.start(run) { copy(loaded = loaded) }, STALE_CATALOG.at(run))
            }
            // An empty, already updated or foreign cache is not the old one.
            for (cached in listOf(null, new(name), old((catalogs - name).single()))) {
                expect(request, good.start(run) { copy(cached = cached) }, PRIOR_CACHE_NOT_USED.at(run))
            }
            for (verdict in EvidenceVerdict.entries - VERIFIED) {
                expect(request, good.start(run) { copy(verdict = verdict) }, UNVERIFIED_COLD_START.at(run))
            }
            // Seen only after the saved choice was switched, or no longer known.
            for (after in listOf(null, SavedChannel.entries.single { it != run.saved })) {
                expect(request, good.start(run) { copy(savedAfter = after) }, SAVED_CHANNEL_CHANGED.at(run))
            }
        }
    }

    private class Held(val views: Map<CatalogName, ClientView>, val from: Source, val findings: List<StableFinding>,
        val offer: LiveOffer<StableVersion> = onStable("1.0.10"), val readBack: EvidenceVerdict = VERIFIED, val open: Boolean = true)

    private fun confirmsWithoutChange(view: ClientView, write: ModelWrite, step: LiveStep) {
        check(write.steps == mapOf(max to step)) { "${write.steps}" }
        check(write.expected == view && write.confirmed(view, VERIFIED)) { "the /47 confirmation no longer has this gap" }
    }

    /** For every reason to wait, ModelWrite.confirmed accepts the untouched catalog. The transition is refused each time. */
    fun waitingButConfirmed() {
        val stable2 = stable("1.0.11", max)
        val onStable2 = settle(onBetaViews, listOf(max), source.copy(stables = listOf(stable2)))
        val otherImage = stable1.copy(verifiedLiveImages = mapOf(max to "other-image"))
        val mute = onBetaViews.mapValues { it.value.copy(stable = null) }
        val unproven = STABLE_NOT_PROVEN.at(max)
        val changed = RELEASE_CHANGED.at(max)
        val held = mapOf(
            StepBlock.UNVERIFIED_READ_BACK to listOf(Held(onBetaViews, source, unchanged, readBack = EvidenceVerdict.UNKNOWN)),
            StepBlock.STABLE_NOT_ADMITTED to listOf(
                Held(onBetaViews, source.copy(admitted = emptySet()), unchanged + STABLE_NOT_ADMITTED.at(max)),
                Held(finished, source.copy(admitted = setOf(maxNext, pro)), listOf(STABLE_NOT_ADMITTED.at(max)))),
            StepBlock.STABLE_NOT_EXPRESSIBLE to listOf(Held(mute, source, unchanged)),
            StepBlock.STABLE_WITHDRAWN to listOf(Held(finished, source.copy(stables = emptyList()), listOf(unproven))),
            StepBlock.NO_COMPATIBLE_RELEASE to listOf(Held(onBetaViews, source.copy(emptyList(), emptyList()), unchanged + unproven)),
            StepBlock.BETA_CLOSED to listOf(Held(onBetaViews, source.copy(stables = emptyList()), unchanged + unproven, open = false)),
            StepBlock.ROLLBACK to listOf(Held(onStable2, source, listOf(changed), onStable("1.0.11"))),
            StepBlock.COLLISION to listOf(Held(finished, source.copy(stables = listOf(otherImage)), listOf(changed))),
        )
        check(held.keys == StepBlock.entries.toSet()) { "uncovered: ${StepBlock.entries - held.keys}" }
        for ((reason, rows) in held) for (row in rows) {
            for (view in row.views.values) {
                confirmsWithoutChange(view, write(view, listOf(max), row.from, row.readBack, row.open), LiveStep.Waiting(reason))
            }
            val before = if (row.views === mute) mute else onBetaViews
            expect(request(mapOf(max to row.offer), before), observe(row.views, row.from), row.findings)
        }
        // No write at all: the head is still the prior read.
        val still = request.copy(head = catalogs.associateWith(::old))
        val seen = observe(onBetaViews, source.copy(admitted = emptySet()))
        val idle = seen.copy(catalogs = request.before,
            coldStarts = seen.coldStarts.mapValues { (run, start) -> start.copy(loaded = old(clients.getValue(run.client))) })
        expect(still, idle, unchanged + STABLE_NOT_ADMITTED.at(max) + catalogs.map { REVISION_NOT_ADVANCED.at(it) })
    }

    fun settledOnBeta() {
        val betaOnly = source.copy(stables = emptyList())
        for (view in onBetaViews.values) confirmsWithoutChange(view, write(view, listOf(max), betaOnly), LiveStep.Settled)
        expect(request, observe(onBetaViews, betaOnly), unchanged + STABLE_NOT_PROVEN.at(max))
        // The same settled catalogs next to a source that already proves Stable.
        expect(request, observe(onBetaViews), unchanged)

        // Halfway: Stable is written and confirmed, the finished beta still hides it from a saved Beta choice.
        val offered = onBetaViews.mapValues { (_, view) ->
            val write = write(view, listOf(max), source)
            checkNotNull(write.expected).also { check(write.steps.values.single() is LiveStep.OfferStable && write.confirmed(it, VERIFIED)) }
        }
        val hidden = good.coldStarts.keys.filter { it.saved == SavedChannel.BETA }
        check(hidden.size == clients.size)
        expect(request, observe(offered), catalogs.map { BETA_STILL_OFFERED.at(max, it) } + hidden.map { WRONG_SELECTION.at(it) })

        // One catalog is finished, the other still settled on beta: named precisely, not averaged.
        for (name in catalogs) {
            expect(request, observe(finished + (name to onBetaViews.getValue(name))),
                unchanged.filter { it.catalog == name || (it.run != null && clients[it.run.client] == name) })
        }
    }

    /** Both catalogs and every client show the requested Stable; only the source or the admission moved on. */
    fun withdrawn() {
        val unproven = STABLE_NOT_PROVEN.at(max)
        val states = PublicationState.entries - PublicationState.PUBLISHED
        val records = states.map { listOf(stable1.copy(state = it)) } + listOf(
            listOf(stable1, stable1.copy(state = PublicationState.REVOKED)), listOf(stable1, stable1.copy(tag = "other")),
            listOf(stable1.copy(tag = beta26.tag)), listOf(stable("1.0.10", maxNext)))
        for (rows in records) expect(request, observe(finished, source.copy(stables = rows)), unproven)
        expect(request, observe(finished, source.copy(admitted = emptySet())), STABLE_NOT_ADMITTED.at(max))
        expect(request, observe(finished, Source(listOf(beta26), emptyList(), emptySet())), unproven, STABLE_NOT_ADMITTED.at(max))
        // Withdrawn with an older or newer proven release left.
        for (version in listOf("1.0.9", "1.0.11")) {
            expect(request, observe(finished, source.copy(stables = listOf(stable(version, max)))), RELEASE_CHANGED.at(max))
        }
        // Common Live limits still apply when someone admits a pair that was never started or an unsupported one and lists it anyway.
        for (blocked in listOf(ModelStock("g0147", "v3.2.1"), ModelStock("g0118", "v6.16.24"), max.copy(stock = "v0.0.0"))) {
            val claimed = Source(emptyList(), listOf(stable("1.0.10", blocked)), setOf(blocked))
            val empty = catalogs.associateWith { ClientView(emptyMap(), emptyMap()) }
            val listed = empty.mapValues { it.value.copy(stable = mapOf(blocked to onStable("1.0.10"))) }
            // Neither state of the permanent install stands in for the row that is not there.
            for (install in PermanentInstall.entries) {
                val granted = mapOf(blocked to PairRights(install, emptySet()))
                expect(request(mapOf(blocked to onStable("1.0.10")), empty, granted), observe(listed, claimed, listOf(blocked), granted),
                    STABLE_NOT_PROVEN.at(blocked))
            }
        }
    }

    fun changedRights() {
        for (name in catalogs) for ((pair, granted) in rights) {
            val changed = RIGHTS_CHANGED.at(pair, name)
            val install = PERMANENT_INSTALL_CHANGED.at(pair, name)
            for (other in listOf(granted.other + "added", setOf("other"), emptySet()).filter { it != granted.other }) {
                expect(request, good.catalog(name) { copy(rights = rights + (pair to granted.copy(other = other))) }, changed)
            }
            val opposite = PermanentInstall.entries.single { it != granted.install }
            expect(request, good.catalog(name) { copy(rights = rights + (pair to granted.copy(install = opposite))) }, install)
            // No longer reported is unknown, even where nothing was granted before.
            expect(request, good.catalog(name) { copy(rights = rights - pair) }, install, changed)
        }
        val stranger = ModelStock("g0111", "v1.3.38")
        expect(request, good.catalog(V1) { copy(rights = rights + (stranger to PairRights(ALLOWED, emptySet()))) },
            PERMANENT_INSTALL_CHANGED.at(stranger, V1), RIGHTS_CHANGED.at(stranger, V1))
    }

    /** A pair whose trial Live image is allowed and whose permanent install is forbidden, both before and after Stable. */
    fun trialWithoutInstall() {
        check(registry.plan(liveOnly.model, liveOnly.stock).boundary == Boundary.LIVE_ONLY)
        val forbidden = rights + (liveOnly to PairRights(FORBIDDEN, setOf("prior")))
        val permitted = forbidden + (liveOnly to PairRights(ALLOWED, setOf("prior")))
        val views = onBetaViews.mapValues { it.value.copy(beta = it.value.beta + (liveOnly to onBeta(26))) }
        val from = Source(listOf(beta(26, max, maxNext, pro, t10, liveOnly)), listOf(stable("1.0.10", liveOnly)), setOf(liveOnly))
        val after = settle(views, listOf(liveOnly), from)
        val asked = request(mapOf(liveOnly to onStable("1.0.10")), views, forbidden)
        val seen = observe(after, from, listOf(liveOnly), forbidden)
        // The ban alone does not spoil the check of the permitted trial, and it is still a ban afterwards.
        expect(asked, seen)
        check(seen.catalogs.values.all { it.rights.getValue(liveOnly).install == FORBIDDEN })
        check(seen.coldStarts.values.all { it.install == FORBIDDEN })

        // The /47 confirmation compares offers only, so it cannot tell a preserved ban from a granted install.
        for ((name, view) in after) check(write(view, listOf(liveOnly), from).confirmed(seen.catalogs.getValue(name).view, VERIFIED))
        for (name in catalogs) {
            expect(asked, seen.catalog(name) { copy(rights = permitted) }, PERMANENT_INSTALL_CHANGED.at(liveOnly, name))
        }
        for (run in seen.coldStarts.keys) for (install in listOf(ALLOWED, null)) {
            expect(asked, seen.start(run) { copy(install = install) }, PERMANENT_INSTALL_CHANGED.at(run))
        }
        expect(asked, observe(after, from, listOf(liveOnly), permitted), catalogs.map { PERMANENT_INSTALL_CHANGED.at(liveOnly, it) } +
            seen.coldStarts.keys.map { PERMANENT_INSTALL_CHANGED.at(it) })
        // A preserved ban excuses nothing else: no admission, a finished beta still listed.
        expect(asked, observe(after, from.copy(admitted = emptySet()), listOf(liveOnly), forbidden), STABLE_NOT_ADMITTED.at(liveOnly))
        expect(asked, seen.view(V1) { copy(beta = beta + (liveOnly to onBeta(26))) }, BETA_STILL_OFFERED.at(liveOnly, V1))
    }

    fun changedNeighbours() {
        for (name in catalogs) {
            for (pair in listOf(maxNext, pro)) {
                val finding = NEIGHBOUR_CHANGED.at(pair, name)
                expect(request, good.view(name) { copy(beta = beta - pair) }, finding)
                expect(request, good.view(name) { copy(beta = beta + (pair to onBeta(27))) }, finding)
                expect(request, good.view(name) { copy(stable = stable.orEmpty() + (pair to onStable("1.0.10"))) }, finding)
            }
            // The reported old generator drops beta for the whole model, other stocks included.
            expect(request, good.view(name) { copy(beta = beta.filterKeys { it.model != max.model }) }, NEIGHBOUR_CHANGED.at(maxNext, name))
            val stranger = ModelStock("g0111", "v1.3.38")
            expect(request, good.view(name) { copy(beta = beta + (stranger to onBeta(1))) }, NEIGHBOUR_CHANGED.at(stranger, name))
        }
        val neighbour = NEIGHBOUR_CHANGED.at(t10, V2)
        expect(request, good.view(V2) { copy(stable = stable.orEmpty() - t10) }, neighbour)
        expect(request, good.view(V2) { copy(stable = stable.orEmpty() + (t10 to onStable("1.0.8"))) }, neighbour)
        // The other catalog's content under this catalog's own revision.
        expect(request, good.catalog(V2) { copy(view = finished.getValue(V1)) }, neighbour)
    }

    val all: Map<String, () -> Unit> = linkedMapOf(
        "finished-transition" to ::finishedTransition, "no-inputs" to ::noInputs, "missing-or-foreign" to ::missingOrForeign,
        "exact-release" to ::exactRelease, "signatures-and-revisions" to ::signaturesAndRevisions, "old-cache" to ::oldCache,
        "waiting-but-confirmed" to ::waitingButConfirmed, "settled-on-beta" to ::settledOnBeta, "withdrawn" to ::withdrawn,
        "changed-rights" to ::changedRights, "trial-without-install" to ::trialWithoutInstall, "changed-neighbours" to ::changedNeighbours,
    )
}

fun main(args: Array<String>) {
    require(args.size == 2) { "expected registry path and comma-separated cases, or all" }
    val path = Path.of(args[0])
    val registry = Registry.load(path)
    val cases = Cases(registry, LiveStarts.load(path, registry))
    val selected = if (args[1] == "all") cases.all.keys.toList() else args[1].split(',')
    require(selected.size == selected.toSet().size && selected.all { it in cases.all }) { "BLOCKED: no matching stableready cases" }
    for (name in selected) {
        val before = cases.compared
        cases.all.getValue(name).invoke()
        println("stableready $name OK comparisons=${cases.compared - before}")
    }
    println("stableready executed=${selected.size} comparisons=${cases.compared} synthetic-observations-only")
}
