// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.stableready

import org.lumen.tracks.live.*
import org.lumen.tracks.releasepick.*

/**
 * Two consecutive writes on every required catalog: Stable is added, read back, and only then the beta is retired.
 * [compareStableTransition] alone accepts a request shortened together with its answer, a catalog that never
 * offered the beta and a newer earlier Stable. This plan is agreed before the answer and refuses all three.
 * Not an issuer or a parser: every input is a normalized observation.
 */
internal data class StableTransitionPlan(
    val readers: Map<String, CatalogName>,
    val old: Map<CatalogName, CatalogRead>,
    val middle: Map<CatalogName, PairRevision>,
    val final: Map<CatalogName, PairRevision>,
    val goals: Map<ModelStock, LiveOffer<StableVersion>>,
) {
    private fun valid(name: CatalogName, r: PairRevision) =
        name == r.catalog && r.serial >= 0L && Regex("[a-f0-9]{64}").matches(r.jsonSha256)

    fun compare(mid: Map<CatalogName, CatalogRead>, observed: StableObservations): String {
        val required = readers.values.toSet()
        if (required.size < 2 || readers.keys.any(String::isBlank) || goals.isEmpty() ||
            goals.keys.map { it.model }.distinct().size != 1 ||
            listOf(old.keys, middle.keys, final.keys, mid.keys, observed.catalogs.keys).any { it != required }) return "SCOPE"
        val request = StableRequest(goals, required, readers, final, old)
        val issues = compareStableTransition(request, observed)
        if (issues.isNotEmpty()) return "READBACK_" + issues.first().issue.name
        for (name in required) {
            val a = old.getValue(name)
            val b = mid.getValue(name)
            val c = observed.catalogs.getValue(name)
            val seq = listOf(a.evidence.revision, middle.getValue(name), final.getValue(name))
            if (!seq.all { valid(name, it) } || seq.map { it.jsonSha256 }.distinct().size != 3 ||
                !seq.zipWithNext().all { (x,y) -> x.serial < y.serial }) return "REVISION"
            if (b.evidence != PairEvidence(seq[1], EvidenceVerdict.VERIFIED)) return "MIDDLE_EVIDENCE"
            if (goals.keys.any { it !in a.view.beta }) return "NO_PRIOR_BETA"
            if (b.rights != a.rights || c.rights != a.rights) return "RIGHTS"
            val first = planModelWrite(a.view, a.evidence.signatureCheck, observed.candidates, false)
            if (first.steps.keys != goals.keys || first.steps.any { (p,s) -> s != LiveStep.OfferStable(goals.getValue(p)) }) return "FIRST_STEP"
            if (!first.confirmed(b.view, b.evidence.signatureCheck)) return "MIDDLE_VIEW"
            val next = planModelWrite(b.view, b.evidence.signatureCheck, observed.candidates, false)
            if (next.steps.keys != goals.keys || next.steps.any { (p,s) ->
                    s != LiveStep.RetireBeta(a.view.beta.getValue(p), goals.getValue(p))
                } || !next.confirmed(c.view, c.evidence.signatureCheck)) return "SECOND_STEP"
            val repeat = planModelWrite(c.view, c.evidence.signatureCheck, observed.candidates, false)
            if (repeat.steps.keys != goals.keys || repeat.steps.values.any { it != LiveStep.Settled } ||
                !repeat.confirmed(c.view, c.evidence.signatureCheck)) return "REPEAT"
        }
        return "CONSISTENT_FIXTURE"
    }
}
