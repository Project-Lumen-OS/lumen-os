// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.stableready

import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import org.lumen.imageplan.*
import org.lumen.tracks.live.*
import org.lumen.tracks.live.CatalogName.*
import org.lumen.tracks.live.EvidenceVerdict.*
import org.lumen.tracks.releasepick.*

private val readers = mapOf("1.0.14" to V1, "1.0.16" to V2, "fixture-v3" to V3)
private val formats = setOf(V1, V2, V3)
private val pairA = ModelStock("h0063", "v1.3.38")
private val pairB = ModelStock("h0063", "v1.3.44")
private val otherModel = ModelStock("h0062", "v1.3.38")
private val liveOnly = ModelStock("kd11cn", "1.1.52.6")
private val allowed = PairRights(PermanentInstall.ALLOWED, setOf("prior"))
private val denied = PairRights(PermanentInstall.FORBIDDEN, setOf("prior"))
private val holdings = mapOf(pairA to allowed, pairB to denied, otherModel to allowed, liveOnly to denied)
private val priorBeta = LiveOffer(26L, "fixture-beta")
private val goal = LiveOffer(StableVersion(1,0,10), "fixture-stable")
private fun revision(name: CatalogName, n: Long): PairRevision {
    val label = listOf("synthetic-not-document",name,n).joinToString("/").encodeToByteArray()
    return PairRevision(name, n, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(label)))
}
private fun checkTransition(reg: Registry, starts: LiveStarts, name: String, targets: Set<ModelStock>) {
    val betaView = holdings.keys.associateWith { priorBeta }
    val goals = targets.associateWith { goal }
    val prior = formats.associateWith { CatalogRead(PairEvidence(revision(it,10), VERIFIED), ClientView(betaView,emptyMap()), holdings) }
    val midHeads = formats.associateWith { revision(it,11) }
    val heads = formats.associateWith { revision(it,12) }
    val fixed = StableTransitionPlan(readers,prior,midHeads,heads,goals)
    val request = StableRequest(goals,formats,readers,heads,prior)
    val mid = formats.associateWith { CatalogRead(PairEvidence(midHeads.getValue(it), VERIFIED), ClientView(betaView,goals),holdings) }
    val end = formats.associateWith { CatalogRead(PairEvidence(heads.getValue(it), VERIFIED), ClientView(betaView-targets,goals),holdings) }
    val approvedFixture = StableRelease("fixture-1.0.10","1.0.10",PublicationState.PUBLISHED,goals.mapValues { it.value.image })
    val source = targets.associateWith { selectLiveCandidates(reg,starts,it,emptyList(),listOf(approvedFixture),targets) }
    check(source.values.all { it.beta == null && it.stableAdmitted && it.stable != null })
    val runs = readers.keys.flatMap { c -> SavedChannel.entries.flatMap { s -> targets.map { ClientRun(c,s,it) } } }
    val cold = runs.associateWith { run ->
        val fmt=readers.getValue(run.client)
        StableColdStart(VERIFIED, prior.getValue(fmt).evidence.revision,heads.getValue(fmt),goal,holdings.getValue(run.pair).install,run.saved)
    }
    val obs=StableObservations(source,end,cold)
    var count=0
    fun expect(case: String, expected: String, observed: StableObservations=obs, halfway: Map<CatalogName,CatalogRead> = mid,
               spec: StableTransitionPlan=fixed) {
        val result=spec.compare(halfway,observed)
        check(result==expected) { listOf(name,case,expected,result).joinToString(":") }
        println(listOf("CASE transition",name,case,result).joinToString(" ")); count++
    }
    expect("both-writes","CONSISTENT_FIXTURE")
    check(runs.size==6*targets.size)
    val target=targets.first()
    for (fmt in formats) {
        val tag=fmt.name+"-"
        val b=mid.getValue(fmt);val c=end.getValue(fmt)
        expect(tag+"absent-middle","SCOPE",halfway=mid-fmt)
        expect(tag+"absent-end","SCOPE",obs.copy(catalogs=end-fmt))
        expect(tag+"invalid-mid","MIDDLE_EVIDENCE",halfway=mid+(fmt to b.copy(evidence=b.evidence.copy(signatureCheck=UNKNOWN))))
        expect(tag+"rights-mid","RIGHTS",halfway=mid+(fmt to b.copy(rights=holdings-target)))
        expect(tag+"retired-early","MIDDLE_VIEW",halfway=mid+(fmt to b.copy(view=c.view)))
        expect(tag+"final-invalid","READBACK_UNVERIFIED_READ_BACK",obs.copy(catalogs=end+(fmt to c.copy(evidence=c.evidence.copy(signatureCheck=REJECTED)))))
        expect(tag+"beta-remains","READBACK_BETA_STILL_OFFERED",obs.copy(catalogs=end+(fmt to c.copy(view=b.view))))
        expect(tag+"neighbour","READBACK_NEIGHBOUR_CHANGED",obs.copy(catalogs=end+(fmt to c.copy(view=c.view.copy(beta=c.view.beta-otherModel)))))
        expect(tag+"serial","REVISION",spec=fixed.copy(middle=midHeads+(fmt to heads.getValue(fmt))))
        for (run in runs.filter { readers.getValue(it.client)==fmt }) {
            val id=tag+run.saved.name+"-"+run.pair.stock+"-";val cur=cold.getValue(run)
            fun change(s:StableColdStart)=obs.copy(coldStarts=cold+(run to s))
            expect(id+"absent","READBACK_MISSING_OBSERVATION",obs.copy(coldStarts=cold-run))
            expect(id+"stale","READBACK_STALE_CATALOG",change(cur.copy(loaded=cur.cached)))
            expect(id+"cache","READBACK_PRIOR_CACHE_NOT_USED",change(cur.copy(cached=null)))
            expect(id+"install","READBACK_PERMANENT_INSTALL_CHANGED",change(cur.copy(install=null)))
            expect(id+"channel","READBACK_SAVED_CHANNEL_CHANGED",change(cur.copy(savedAfter=null)))
        }
    }
    val reduced = request.copy(catalogs=formats-V3,clients=readers-"fixture-v3",head=heads-V3,before=prior-V3)
    val reducedObs = obs.copy(catalogs=end-V3,coldStarts=cold.filterKeys { it.client!="fixture-v3" })
    check(compareStableTransition(reduced,reducedObs).isEmpty())
    expect("shortened-request","SCOPE",reducedObs,mid-V3)
    val missingBeta = prior.mapValues { (_,v) -> v.copy(view=ClientView(betaView-targets,emptyMap())) }
    check(compareStableTransition(request.copy(before=missingBeta),obs).isEmpty())
    expect("no-prior-beta","NO_PRIOR_BETA",spec=fixed.copy(old=missingBeta))
    val newer = prior.mapValues { (_,v) -> v.copy(view=ClientView(betaView,goals.mapValues { goal.copy(version=StableVersion(1,0,11)) })) }
    check(compareStableTransition(request.copy(before=newer), obs).isEmpty())
    expect("would-downgrade","FIRST_STEP",spec=fixed.copy(old=newer))
    val changed = obs.copy(candidates=source+(target to source.getValue(target).copy(stableAdmitted=false)))
    expect("no-stable-grant","READBACK_STABLE_NOT_ADMITTED",changed)
    println(listOf("TOTAL transition",name,count,runs.size).joinToString(" "))
}
internal fun stableTransitionCases(f: Path) {
    check(readers==org.lumen.ci.clients && formats==org.lumen.ci.variants)
    val reg=Registry.load(f); val starts=LiveStarts.load(f,reg)
    check(reg.plan(liveOnly.model,liveOnly.stock).boundary==Boundary.LIVE_ONLY)
    checkTransition(reg,starts,"partial-A",setOf(pairA))
    checkTransition(reg,starts,"full-AB",setOf(pairA,pairB))
    checkTransition(reg,starts,"only-live",setOf(liveOnly))
}
