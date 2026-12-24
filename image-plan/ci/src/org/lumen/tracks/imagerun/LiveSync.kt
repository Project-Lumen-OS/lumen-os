// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.imagerun

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.tracks.live.ClientView
import org.lumen.tracks.live.EvidenceVerdict
import org.lumen.tracks.live.LiveOffer
import org.lumen.tracks.live.LiveStep
import org.lumen.tracks.live.StepBlock
import org.lumen.tracks.live.planModelWrite
import org.lumen.tracks.releasepick.BetaRelease
import org.lumen.tracks.releasepick.LiveCandidates
import org.lumen.tracks.releasepick.ModelStock
import org.lumen.tracks.releasepick.PublicationState
import org.lumen.tracks.releasepick.StableRelease
import org.lumen.tracks.releasepick.StableVersion
import org.lumen.tracks.releasepick.selectLiveCandidates

/**
 * The Live catalog after a publication. The next state follows from all confirmed publications of the queue and never from the event
 * that started this, so a repeated or a late event finds nothing to do. [planModelWrite] decides every step: a Stable is offered
 * first and the beta retired only when the Stable was read back, so an installed beta always has an offer to go on to. The version of a
 * beta in the catalog is its code, by which the queue orders the releases too.
 */
internal class LiveSync(private val rules: Rules) {
    private fun candidates(queue: OtaQueue): Map<ModelStock, LiveCandidates> {
        val registry = rules.planner.registry
        val (betas, stables) = queue.live().partition { it.first.kind == Kind.BETA }
        return registry.profiles.getValue(queue.model).versions.map { ModelStock(queue.model, it) }.filter(rules.starts::open).associateWith { pair ->
            selectLiveCandidates(registry, rules.starts, pair, betas.map { (t, tag, images) -> BetaRelease(tag, t.code.toLong(), PublicationState.PUBLISHED, images) },
                stables.map { (t, tag, images) -> StableRelease(tag, t.version, PublicationState.PUBLISHED, images) }, rules.admitted)
        }
    }

    /** [steps] are those that were written, [open] says for every pair without an offer why it has none. */
    class Result(val view: ClientView, val steps: List<LiveStep>, val open: Map<ModelStock, StepBlock>)

    /** Runs all steps for one model. [write] keeps a state and gives back what was read again. */
    fun run(view: ClientView, queue: OtaQueue, write: (ClientView) -> ClientView): Result {
        val found = candidates(queue)
        val done = mutableListOf<LiveStep>()
        var now = view
        if (found.isEmpty()) return Result(now, done, emptyMap())
        while (true) {
            // The delivery that a person chose in the form is the decision that this beta is open in Live.
            val next = planModelWrite(now, EvidenceVerdict.VERIFIED, found, betaOpen = true)
            val steps = next.steps.values.filter { it !is LiveStep.Settled && it !is LiveStep.Waiting }
            if (steps.isEmpty()) return Result(now, done, next.steps.mapNotNull { (pair, step) -> (step as? LiveStep.Waiting)?.let { pair to it.reason } }.toMap())
            val expected = next.expected ?: refuse("Lumen Live shows one build of a channel for all stocks of ${queue.model}: choose stock all")
            now = write(expected)
            need(next.confirmed(now, EvidenceVerdict.VERIFIED), "the catalog reads back other than it was written")
            done += steps
            check(done.size < 100)
        }
    }

    companion object {
        private const val KIND = "livecatalog-v1"

        fun read(place: Path): ClientView {
            val file = place.resolve("catalog.tsv")
            if (!Files.exists(file)) return ClientView(emptyMap(), emptyMap())
            val table = Table.read(KIND, file)
            fun <V : Comparable<V>> offers(kind: String, version: (String) -> V) = table.all(kind, 4).associate { (model, stock, number, image) -> ModelStock(model, stock) to LiveOffer(version(number), image) }
            return ClientView(offers("beta") { it.toLong() }, offers("stable") { requireNotNull(StableVersion.parse(it)) })
        }

        fun write(place: Path, view: ClientView): ClientView {
            fun rows(kind: String, offers: Map<ModelStock, LiveOffer<*>>) = offers.entries.sortedBy { it.key.name }.map { (pair, offer) -> listOf(kind, pair.model, pair.stock, "${offer.version}", offer.image) }
            Table(KIND, rows("beta", view.beta) + rows("stable", view.stable.orEmpty())).write(place.resolve("catalog.tsv"))
            return read(place)
        }
    }
}
