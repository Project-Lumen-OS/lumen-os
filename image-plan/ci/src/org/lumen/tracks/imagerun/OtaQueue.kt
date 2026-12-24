// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.imagerun

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.ModelId
import org.lumen.tracks.releasepick.ModelStock
import org.lumen.tracks.releasepick.PublicationState
import org.lumen.tracks.releasepick.StableVersion

/** One form in the queue of one model. [number] is the number of the start, so the form that came first is served first. [version] is written as in [KnownRelease]. */
internal data class Ticket(val number: Long, val plan: String, val kind: Kind, val version: String, val code: Int, val ways: Set<Way>, val stocks: List<String>) {
    /** Its x.y.z, null for a beta with a number alone. */
    val within: StableVersion? get() = if (kind == Kind.BETA) BetaName.read(version)?.within else StableVersion.parse(version)
}

/** A form that is READY has its signed images here and goes out as soon as it is the first one that is open. */
internal enum class Turn { WAITING, READY, STARTED, CONFIRMED, CLOSED }

/** An earlier form of the same model is not finished yet. */
internal class EarlierOpen(val number: Long) : RuntimeException("the form of start $number is still open for this model")

/**
 * The releases of one model, one after the other, as a list of events that is only ever extended. Models do not wait for each other.
 *
 * A repeated event changes nothing. A late one, about something that has gone on meanwhile, is refused. A publication that was
 * started and has no confirmed end stays open and stops the queue of its model: nobody knows its result, so it is neither repeated
 * nor passed by until a person has looked. No job waits in this queue: a form that is ready too early stays here with its images, and
 * the job that ends the form before it goes on with it. The number of a beta and the code of a release are given here, in the order of the queue.
 */
internal class OtaQueue(val model: String, val events: List<List<String>> = emptyList()) {
    val tickets: List<Ticket>
    private val turns: Map<Long, Turn>
    private val receipts: Map<Long, String>
    private val images: Map<Long, Map<String, String>>

    init {
        val found = mutableListOf<Ticket>()
        val turn = mutableMapOf<Long, Turn>()
        val receipt = mutableMapOf<Long, String>()
        val made = mutableMapOf<Long, Map<String, String>>()
        for (e in events) {
            val number = e.getOrNull(1)?.toLongOrNull() ?: refuse("damaged queue of $model")
            val at = turn[number]
            when {
                e[0] == "ticket" && e.size == 8 && at == null && (found.lastOrNull()?.number ?: 0) < number -> {
                    found += Ticket(number, e[2], Kind.valueOf(e[3]), e[4], e[5].toInt(), e[6].split(',').map(Way::valueOf).toSet(), e[7].split(','))
                    turn[number] = Turn.WAITING
                }
                e[0] == "ready" && e.size == 3 && at == Turn.WAITING -> {
                    turn[number] = Turn.READY
                    made[number] = images(e[2])
                }
                e[0] == "start" && (at == Turn.WAITING || at == Turn.READY) -> turn[number] = Turn.STARTED
                e[0] == "confirm" && e.size == 4 && at == Turn.STARTED && images(e[3]).let { it == (made[number] ?: it) } -> {
                    turn[number] = Turn.CONFIRMED
                    receipt[number] = e[2]
                    made[number] = images(e[3])
                }
                e[0] == "close" && e.size == 3 && at != null && at != Turn.CONFIRMED && at != Turn.CLOSED -> turn[number] = Turn.CLOSED
                else -> refuse("damaged queue of $model")
            }
        }
        tickets = found
        turns = turn
        receipts = receipt
        images = made
    }

    fun turn(number: Long): Turn = turns[number] ?: refuse("start $number has no place in the queue of $model")
    fun ticket(number: Long) = tickets.single { it.number == number }
    private fun images(cell: String) = cell.split(',').associate { it.substringBefore('=') to it.substringAfter('=') }
    private fun cell(images: Map<String, String>) = images.entries.joinToString(",") { "${it.key}=${it.value}" }
    fun made(number: Long): Map<String, String> = images.getValue(number)
    private fun with(vararg event: String) = OtaQueue(model, events + listOf(event.toList()))
    fun tag(t: Ticket) = if (t.within == null) "$model-beta${t.version}" else "$model-${t.version}"

    /** Everything that was given out here. A number stays taken even if nothing came of its form. [ahead] counts an open Stable as published. */
    fun known(ahead: Boolean = false): List<KnownRelease> = tickets.flatMap { t ->
        val turn = turn(t.number)
        val state = if (turn == Turn.CONFIRMED || ahead && t.kind == Kind.STABLE && turn != Turn.CLOSED) PublicationState.PUBLISHED else PublicationState.STAGED
        t.stocks.map { KnownRelease(tag(t), ModelStock(model, it), t.kind, t.version, t.code, state) }
    }

    /** Confirmed publications that go to Lumen Live, with the SHA-256 of their images. Nothing else may reach the catalog. */
    fun live(): List<Triple<Ticket, String, Map<ModelStock, String>>> = tickets.filter { turn(it.number) == Turn.CONFIRMED && Way.LIVE in it.ways }
        .map { t -> Triple(t, tag(t), images.getValue(t.number).mapKeys { ModelStock(model, it.key) }) }

    fun enqueue(number: Long, plan: String, kind: Kind, version: StableVersion?, ways: Set<Way>, stocks: List<String>, releases: List<KnownRelease>, inside: ImageVersion? = null): OtaQueue {
        need(number > 0 && plan.matches(SHA) && kind != Kind.CHECK && ways.isNotEmpty() && stocks.isNotEmpty() && stocks.distinct() == stocks, "not a form for a release")
        tickets.singleOrNull { it.number == number }?.let { old ->
            need(old.plan == plan && old.kind == kind && old.ways == ways && old.stocks == stocks && (version == null || version == old.within), "start $number has a place in the queue of $model for another form")
            // A repeat of the whole run would make every image again, only to be refused at the end.
            when (val now = turn(number)) {
                Turn.WAITING -> Unit
                Turn.CLOSED -> refuse("the place of start $number is closed: begin a new form")
                else -> refuse("the images of start $number are ${if (now == Turn.CONFIRMED) "published" else "handed in"} already: a new release needs a new form")
            }
            return this
        }
        val last = tickets.lastOrNull()?.number ?: 0
        need(number > last, "a later form of $model came first, start $last: begin this form again")
        for (stock in stocks) {
            // A Stable that is before this form in the queue is out when its turn comes.
            val reasons = channelReasons(releases + known(ahead = kind == Kind.BETA), ModelStock(model, stock), kind, version, inside)
            need(reasons.isEmpty(), "$model-$stock: ${reasons.joinToString(", ")}")
        }
        val next = nextNumbers(releases + known(), model, kind, version, inside)
        return with("ticket", "$number", plan, kind.name, next.version, "${next.code}", ways.sorted().joinToString(","), stocks.joinToString(","))
    }

    /** Hands in the signed images of a form. From here on no job of its run is needed for the publication. */
    fun ready(number: Long, made: Map<String, String>): OtaQueue {
        val now = turn(number)
        need(now != Turn.CLOSED, "the place of start $number is closed")
        need(made.keys.toList() == ticket(number).stocks && made.values.all(SHA::matches), "not an image for every stock of the form")
        if (now == Turn.WAITING) return with("ready", "$number", cell(made))
        need(images[number] == made, "start $number was handed in with other images")
        return this
    }

    /** The first form that is open, or null. Everything behind it waits for it. */
    fun first(): Ticket? = tickets.firstOrNull { turn(it.number) !in setOf(Turn.CONFIRMED, Turn.CLOSED) }

    /** Only the first open form may start. Nobody passes by, also not a later form that is ready sooner. */
    fun start(number: Long): OtaQueue {
        val now = turn(number)
        need(now != Turn.CLOSED, "the place of start $number is closed")
        if (now == Turn.CONFIRMED) return this
        first()?.let { if (it.number < number) throw EarlierOpen(it.number) }
        need(now != Turn.STARTED, "start $number was published with an unknown result: a person has to look before anything is repeated")
        return with("start", "$number")
    }

    /** [receipt] is the SHA-256 of the confirmation that was read back after the publication, [made] the image of every stock. */
    fun confirm(number: Long, receipt: String, made: Map<String, String>): OtaQueue {
        val now = turn(number)
        need(receipt.matches(SHA) && made.keys.toList() == ticket(number).stocks && made.values.all(SHA::matches), "not a complete confirmation")
        if (now == Turn.CONFIRMED) {
            need(receipts[number] == receipt && images[number] == made, "start $number was confirmed with another receipt")
            return this
        }
        need(now == Turn.STARTED, "a confirmation for a form that is ${now.name.lowercase()}")
        need(made == (images[number] ?: made), "a confirmation of other images than those that were handed in")
        return with("confirm", "$number", receipt, cell(made))
    }

    /**
     * [looked] says that a person has seen that nothing was published. Without that a started publication cannot be closed, and a form
     * that is ready keeps its place, because the end of its run is not the end of its way.
     */
    fun close(number: Long, looked: Boolean = false): OtaQueue = when (turn(number)) {
        Turn.CONFIRMED, Turn.CLOSED -> this
        Turn.WAITING -> with("close", "$number", "not-published")
        Turn.READY -> if (looked) with("close", "$number", "looked-not-published") else this
        Turn.STARTED -> if (looked) with("close", "$number", "looked-not-published") else refuse("start $number was published with an unknown result: a person has to look")
    }

    /** The queue as if every open form had been published, to see a refusal of the catalog before anything is built. */
    fun foreseen(): OtaQueue = tickets.fold(this) { queue, t ->
        val started = if (queue.turn(t.number) in setOf(Turn.WAITING, Turn.READY)) queue.start(t.number) else queue
        if (started.turn(t.number) != Turn.STARTED) started
        else "%064x".format(t.number).let { image -> started.confirm(t.number, image, images[t.number] ?: t.stocks.associateWith { image }) }
    }

    fun shown(number: Long) = ticket(number).run { "$model ${kind.name.lowercase()} ${tag(this)} code=$code ${turn(number)}" }

    companion object {
        private const val KIND = "otaqueue-v1"

        private fun read(place: Path, model: String): OtaQueue {
            need(ModelId.read(model) != null, "not a model")
            val file = place.resolve("$model.tsv")
            return OtaQueue(model, if (Files.exists(file)) Table.read(KIND, file).rows else emptyList())
        }

        /** Reads the queue of [model], applies one event and keeps the result, while no other job of this host can do the same. */
        fun change(state: HostState, model: String, event: (OtaQueue) -> OtaQueue): OtaQueue = state.locked("queue") { place ->
            val old = read(place, model)
            event(old).also { new -> if (new !== old) Table(KIND, new.events).write(place.resolve("$model.tsv")) }
        }
    }
}
