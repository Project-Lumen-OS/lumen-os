// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.offers

import com.google.gson.JsonObject
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import org.lumen.imageplan.number
import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.table
import org.lumen.imageplan.tables
import org.lumen.imageplan.text
import org.lumen.imageplan.textOrNull
import org.lumen.imageplan.texts
import org.lumen.models.Decision
import org.lumen.models.Model
import org.lumen.models.Models
import org.lumen.models.OtaEngine
import org.lumen.models.ReleaseVersion
import org.lumen.models.words
import org.lumen.release.Certificate
import org.lumen.release.Channel
import org.lumen.release.REPOSITORY
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.ReleaseTags
import org.lumen.release.SUMS
import org.lumen.release.Wave
import org.lumen.release.catalogue.CatalogueMaker
import org.lumen.release.catalogue.ListChanges
import org.lumen.release.catalogue.LiveList
import org.lumen.release.catalogue.LiveLists
import org.lumen.release.catalogue.Row
import org.lumen.release.catalogue.RowOffer
import org.lumen.release.need
import org.lumen.release.publicAddress
import org.lumen.release.sha256

/** Where a user hears of a version. */
enum class Source { GITHUB, OTA, LIVE, SITE, /** Lumen Store, which has versions of its own beside those of the images, see StoreOffers. Only who names it asks it. */ STORE;
    val word = name.lowercase()
    companion object { fun of(word: String): Source = entries.singleOrNull { it.word == word } ?: throw Refused("there is no source $word: ${entries.joinToString(" ") { it.word }}") }
}

/** LATE is what comes right by itself or with the next release. Only WRONG needs somebody. */
enum class State { RIGHT, LATE, WRONG }

/**
 * What somebody [gets] who has a projector of these [codes] and asks [source] with the program [asker], and what he [should] get. [choice] is stable or beta, [stocks] are the versions of the
 * stock on which he gets it, and [install] those on which he can install it for good.
 */
data class Answer(val source: Source, val codes: String, val name: String, val asker: String, val choice: String, val gets: String, val should: String, val state: State, val why: String = "",
                  val stocks: List<String> = emptyList(), val install: List<String> = emptyList())

/**
 * Asks every place that offers Lumen OS what a user of each model really gets there, and holds it to the rules:
 *  - GitHub has the release with its image and the signed sums, and none of a model that the owner has not opened,
 *  - the update channels name the newest release, whose files are out as the channel describes them. The stable one names the stable. Nobody is offered a version that was taken back,
 *  - the lists of Lumen OS Live say what [CatalogueMaker] makes of the releases and the files of the models now: the versions, the stocks, and where Lumen OS may be installed for good,
 *  - the site shows the same versions as GitHub, a day later at most.
 *
 * Every version of a program that is still in use is asked for by itself: Lumen OS Live has three lists, and older systems ask for their channel at another place. It reads and changes nothing.
 */
class OffersCheck(private val root: Path, private val models: Models, private val outside: Outside, private val now: Instant = Instant.now(),
                  private val certificate: Certificate = Certificate(root.resolve(LiveLists.CERTIFICATE))) {
    private val out = outside.releases().filter { !it.draft }.associateBy { it.tag }
    private val released = Released.of(models, outside.releases(), outside.tags())
    private val names = ReleaseTags(models.all)

    /** The answers of [sources] for the models [only], or for all without a name. */
    fun answers(sources: Set<Source> = OF_IMAGES, only: Set<String> = emptySet()): List<Answer> {
        val asked = released.values.filter { only.isEmpty() || it.model.id in only }
        ahead(asked, sources)
        return sources.sorted().flatMap { source ->
            when (source) {
                Source.GITHUB -> (if (only.isEmpty()) strange() else emptyList()) + asked.flatMap { one -> said(source, one.model, "releases") { github(one) } }
                Source.OTA -> asked.flatMap { one -> said(source, one.model, "updater") { ota(one) } }
                Source.LIVE -> live(asked, all = only.isEmpty())
                Source.SITE -> site(asked)
                Source.STORE -> emptyList()
            }
        }
    }

    /** One answer that nobody can give stops no other one. */
    private fun said(source: Source, model: Model, asker: String, ask: () -> List<Answer>): List<Answer> = try { ask() } catch (stopped: Exception) {
        if (stopped !is Refused && stopped !is IllegalArgumentException) throw stopped
        listOf(answer(source, model, asker, NEWEST, UNKNOWN, NEWEST, State.WRONG, "${stopped.message}"))
    }

    private fun answer(source: Source, model: Model, asker: String, choice: String, gets: Any?, should: Any?, state: State, why: String = "", stocks: List<String> = emptyList()) =
        Answer(source, model.codes.joinToString(" "), model.name, asker, choice, "${gets ?: NOTHING}", "${should ?: NOTHING}", state, why, stocks)

    /** What is needed in any case, all at once. */
    private fun ahead(asked: Collection<Released>, sources: Set<Source>) {
        if (Source.OTA !in sources && Source.LIVE !in sources) return
        val channels = asked.filter { one -> one.whole.isNotEmpty() }.flatMap { one ->
            val model = one.model
            listOfNotNull(model[Model.CATALOG, Released.BETA], model[Model.CATALOG, Released.STABLE]).map { it.split('/').takeLast(2).let { (tag, name) -> tag to name } } +
                (updates(one)?.let { facts -> facts.channels.map { facts.channelTag to it.file } }.orEmpty())
        }.distinct()
        val sums = asked.mapNotNull { it.whole.firstOrNull() }.map { it.release.tag to SUMS }
        outside.ahead((channels + sums).flatMap { (tag, name) -> listOf(tag to name, tag to "$name.sig") }, asked.mapNotNull { it.whole.firstOrNull() }.map { it.release.tag to it.image })
    }

    // ---- the releases on GitHub

    /** What is public under the name of a model and is no version of a release, such as an image for our own projectors. */
    private fun strange(): List<Answer> = models.all.flatMap { it.slugs }.let { slugs -> out.keys.filter { tag -> names.of(tag) == null && slugs.any { Regex("${Regex.escape(it)}-[0-9].*").matches(tag) } } }.sorted()
        .map { Answer(Source.GITHUB, "*", it, "releases", NEWEST, it, NOTHING, State.WRONG, "it is public, and its name is no version of a release") }

    private fun github(one: Released): List<Answer> {
        val model = one.model
        val closed = if (!model.hasImage) "the model has no image" else model.release.decision.takeIf { it == Decision.HOLD || it == Decision.NEVER_PUBLISHED }?.let { "the owner has not opened this model ($it)" }
        if (one.out.isEmpty()) return listOf(answer(Source.GITHUB, model, "releases", NEWEST, null, null, State.RIGHT, closed ?: "it has no release yet"))
        val stable = one.out.firstOrNull { !it.second.beta }?.first
        return listOf(false, true).mapNotNull { beta ->
            val (version, release) = one.out.firstOrNull { it.second.beta == beta } ?: return@mapNotNull null
            if (beta && stable != null && version < stable) return@mapNotNull null
            val whole = one.whole.firstOrNull { it.release.beta == beta }
            val stops = whole?.takeIf { it.version == version }?.let { outside.stops(release.tag, it.image) }
            val wrong = listOfNotNull(closed, one.broken.firstOrNull { it.first == version }?.second, stops)
            val back = one.gone.filter { it > version }.maxOrNull()?.let { "$it was taken back" }
            answer(Source.GITHUB, model, "releases", choice(beta), version, if (closed == null) whole?.version else null, if (wrong.isEmpty()) State.RIGHT else State.WRONG, (wrong + listOfNotNull(back)).joinToString(". "))
        }
    }

    // ---- the update channels

    /** What the updates of a model are called, null as long as it has none. */
    private fun updates(one: Released): ReleaseFacts.Updates? = one.whole.firstOrNull { !it.alone }?.takeIf { one.model.engine != OtaEngine.NONE }?.let { ReleaseFacts.of(one.model, it.version, Wave(emptyList())) as? ReleaseFacts.Updates }

    private fun ota(one: Released): List<Answer> {
        val model = one.model
        val facts = updates(one) ?: return listOf(withoutUpdates(model))
        val keys = model.certificates.map { Certificate(root.resolve(it)) }
        fun read(tag: String, file: String) = outside.channel(publicAddress(tag, file), keys)
        val updates = one.whole.filter { !it.alone }
        val (newest, stable) = updates.first().version to updates.firstOrNull { !it.release.beta }?.version

        val everybody = read(facts.channelTag, facts.stable.file)
        val offers = facts.channels.associateWith { read(facts.channelTag, it.file) }
        fun offer(asker: String, choice: String, channel: Channel, said: JsonObject?, should: ReleaseVersion?) = offer(one, facts, asker, choice, channel, said, should)
        val updater = facts.channels.single { it.packages }
        // The updater of a system with the switch Beta reads both files and takes the higher code.
        val higher = listOf(updater to offers[updater], facts.stable to everybody).filter { it.second != null }.maxByOrNull { it.second!!.number("version_code") } ?: (updater to null)
        val answers = mutableListOf(offer("updater without Beta", STABLE, facts.stable, everybody, stable), offer("updater with Beta", BETA, higher.first, higher.second, newest))
        for ((channel, said) in offers) if (!channel.packages) answers += offer("Lumen Installer before 1.0.3", BETA, channel, said, newest)
        val places = words(model[Model.CATALOG, "channels_before"].orEmpty())
        if (stable != null) for (place in places) answers += before(one, facts, place, stable) { tag -> read(tag, facts.stable.file) }
        if (everybody != null && places.isNotEmpty()) {
            val leads = outside.former(facts.channelTag, facts.stable.file).contentEquals(outside.file(facts.channelTag, facts.stable.file))
            answers += answer(Source.OTA, model, "older updater, asks the former address of the repository", STABLE, if (leads) everybody.text("version") else null, stable, if (leads) State.RIGHT else State.WRONG,
                if (leads) "" else "${PublicOutside.FORMER} does not lead to this repository any more. Nobody may make a new one of this name", stocks(everybody))
        }
        return answers
    }

    /** A model whose systems update themselves in no way, or not yet. No channel may say something else. */
    private fun withoutUpdates(model: Model): Answer {
        val open = listOf(Released.BETA, Released.STABLE).mapNotNull { model[Model.CATALOG, it] }.filter { outside.file(it.split('/').takeLast(2).first(), it.substringAfterLast('/')) != null }
        if (open.isNotEmpty()) return answer(Source.OTA, model, "updater", NEWEST, UNKNOWN, null, State.WRONG, "${open.joinToString(" ") { it.substringAfterLast('/') }} is out, and no release of this model has updates")
        return answer(Source.OTA, model, "updater", NEWEST, null, null, State.RIGHT, if (model.engine != OtaEngine.NONE) "it has no release with updates yet" else "it takes no updates over the air")
    }

    /** What [asker] gets of a [channel], whose file says [said], and whether that is the version that he [should] get. */
    private fun offer(one: Released, facts: ReleaseFacts.Updates, asker: String, choice: String, channel: Channel, said: JsonObject?, should: ReleaseVersion?): Answer {
        val gets = said?.text("version")
        val behind = when {
            gets == should?.toString() -> null
            should == null -> "${channel.file} offers $gets, and no such release is a stable"
            else -> "${one.whole.first { it.version == should }.release.tag} is out, and ${channel.file} ${if (gets == null) "is not there" else "offers $gets"}"
        }
        val wrong = listOfNotNull(behind) + said?.let { faults(one, facts, channel, it) }.orEmpty()
        // A stock that came after the release is no fault of it.
        val new = said?.let { one.model.stocks - stocks(it).toSet() }.orEmpty()
        return answer(Source.OTA, one.model, asker, choice, gets, should, if (wrong.isNotEmpty()) State.WRONG else if (new.isNotEmpty()) State.LATE else State.RIGHT,
            (wrong + listOfNotNull("${new.joinToString(" ")} came after this release, and the next one names it".takeIf { new.isNotEmpty() })).joinToString(". "), said?.let(::stocks).orEmpty())
    }

    /** Older systems ask for the stable channel at another [place]. What they get there has a system inside that asks at the right one, so it may be an earlier version, but it has to be there. */
    private fun before(one: Released, facts: ReleaseFacts.Updates, place: String, stable: ReleaseVersion, read: (String) -> JsonObject?): Answer {
        val tag = if (place == LATEST) outside.latest() else place
        val said = read(tag)
        val asker = if (place == LATEST) "older updater, asks the release marked Latest" else "older updater, asks $place"
        val gets = said?.text("version")
        val wrong = if (said == null) listOf("${facts.stable.file} is not on $tag, and systems of that time find no update any more") else faults(one, facts, facts.stable, said)
        return answer(Source.OTA, one.model, asker, STABLE, gets, stable, if (wrong.isNotEmpty()) State.WRONG else if (gets != "$stable") State.LATE else State.RIGHT,
            wrong.joinToString(". ").ifEmpty { if (gets == "$stable") "" else "this system comes to $gets first, and that one asks ${facts.channelTag}" }, said?.let(::stocks).orEmpty())
    }

    private fun stocks(said: JsonObject) = said.table("requires").texts("vendor_incremental")

    /** What keeps somebody from taking the offer [said] of a channel. */
    private fun faults(one: Released, facts: ReleaseFacts.Updates, channel: Channel, said: JsonObject): List<String> {
        val version = ReleaseVersion.read(said.text("version"))
        val files = listOf("packages", "incremental").filter(said::has).flatMap(said::tables) + listOfNotNull(said["image"] as? JsonObject)
        val whole = if (channel.packages) files.any { it["type"].textOrNull() == "full" } else said["image"] is JsonObject
        return listOfNotNull(
            "${channel.file} is one of ${said.text("device")} ${said.text("channel")}".takeIf { said.text("device") != facts.wire || said.text("channel") != channel.name },
            "$version was taken back, and ${channel.file} still offers it".takeIf { version in one.gone },
            "${channel.file} names no ${if (channel.packages) "whole package" else "image"}".takeIf { !whole },
            (stocks(said) - one.model.stocks.toSet()).takeIf { it.isNotEmpty() }?.let { "${channel.file} names ${it.joinToString(" ")}, which the model does not have any more" },
        ) + files.mapNotNull(::fault)
    }

    /** What is wrong with a file that a channel names. */
    private fun fault(file: JsonObject): String? {
        val (tag, name) = address.matchEntire(file.text("url"))?.destructured ?: return "${file.text("url")} is none of our addresses"
        val there = out[tag]?.file(name)
        return when {
            there == null || !there.whole -> "$tag/$name is not out"
            there.size != file.number("size") || there.sha256 != null && there.sha256 != file.text("sha256") -> "$tag/$name is another file than the channel says"
            else -> outside.stops(tag, name)
        }
    }

    // ---- Lumen OS Live

    private fun live(asked: Collection<Released>, all: Boolean): List<Answer> {
        val lists: Map<LiveList, JsonObject> = try { LiveList.entries.associateWith { list ->
            val (file, signature) = listOf(list.file, "${list.file}.sig").map { name -> outside.list(name) ?: throw Refused("$name is not out") }
            need(certificate.signed(sha256(file), signature)) { "${list.file} has no right signature, so every app stays at the list that it has. Its publication has broken off" }
            readJsonObject(file)
        }.also { read -> need(read.values.map { it.number("serial") }.distinct().size == 1) { "the lists have different serials, so their publication has broken off" } } } catch (refused: Refused) {
            return listOf(Answer(Source.LIVE, "*", "every projector", "Lumen OS Live", NEWEST, UNKNOWN, NEWEST, State.WRONG, "${refused.message}"))
        }
        val maker = CatalogueMaker(root, models, outside) {}
        val known = models.all.flatMap { it.codes }.toSet()
        val strange = if (all) lists.flatMap { (list, said) -> (ListChanges.rows(said).keys - known).map { Answer(Source.LIVE, it, "?", app(list), NEWEST, UNKNOWN, NOTHING, State.WRONG, "${list.file} has a projector that no model has") } } else emptyList()
        return strange + asked.filter { it.model.hasImage }.flatMap { one -> said(Source.LIVE, one.model, "Lumen OS Live") {
            val rows = maker.rows(one).associateBy { it.code }
            one.model.codes.flatMap { code -> LiveList.entries.flatMap { list -> live(one.model, code, list, ListChanges.rows(lists.getValue(list))[code], rows[code]) } }
        } }
    }

    private fun app(list: LiveList) = "Lumen OS Live ${list.apps}"

    private fun live(model: Model, code: String, list: LiveList, now: JsonObject?, row: Row?): List<Answer> {
        val right = row?.takeIf(list::takes)?.json(list)
        val changes = ListChanges.row(now, right)
        val (gets, should) = listOf(now, right).map { RowOffer.of(it).associateBy { offer -> offer.channel } }
        fun answer(choice: String, gets: RowOffer?, should: RowOffer?, why: String) =
            Answer(Source.LIVE, code, model.nameOf(code), app(list), choice, gets?.version ?: NOTHING, should?.version ?: NOTHING, if (changes.isEmpty()) State.RIGHT else State.WRONG, why, gets?.starts.orEmpty(), gets?.installs.orEmpty())
        val why = if (changes.isNotEmpty()) "the list is behind: ${changes.joinToString(", ")}" else if (row != null && right == null) "these apps cannot read the row of this projector" else if (row == null) "there is no build for it" else ""
        return (gets.keys + should.keys).sorted().reversed().ifEmpty { listOf(NEWEST) }.map { answer(it, gets[it], should[it], why) }
    }

    // ---- the site

    private fun site(asked: Collection<Released>): List<Answer> {
        val page = outside.site()
        val shown = page?.let { block.find(it)?.value }?.let { list -> link.findAll(list).map { it.groupValues[1] }.toSet() }
        if (shown.isNullOrEmpty()) return listOf(Answer(Source.SITE, "*", "every projector", "site", NEWEST, UNKNOWN, NEWEST, State.WRONG, if (page == null) "the site does not answer" else "the page has no list of the newest releases"))
        return asked.filter { it.whole.isNotEmpty() }.flatMap { one ->
            val stable = one.whole.firstOrNull { !it.release.beta }
            val beta = one.whole.firstOrNull { it.release.beta }?.takeIf { stable == null || it.version > stable.version }
            val versions = shown.mapNotNull(names::of).filter { it.model == one.model }.map { it.version }
            listOfNotNull(stable, beta).map { whole ->
                // A version keeps its place on the page until the next one of its kind.
                val gets = versions.filter { version -> version == whole.version || (one.out.firstOrNull { it.first == version }?.second?.beta ?: (version.mark != null)) == whole.release.beta }.maxOrNull()
                val fresh = whole.release.published?.let { Duration.between(it, now) < SITE_LATER } == true
                val why = if (gets == whole.version) "" else "the site ${if (gets == null) "does not show it" else "shows $gets"}" + if (gets in one.gone) ", which was taken back" else if (fresh) ", and it is made anew within a day" else ""
                answer(Source.SITE, one.model, "site", choice(whole.release.beta), gets, whole.version, if (gets == whole.version) State.RIGHT else if (fresh && gets !in one.gone) State.LATE else State.WRONG, why)
            }
        }
    }

    companion object {
        /** The places where somebody hears of an image. */
        val OF_IMAGES = Source.entries.toSet() - Source.STORE
        const val STABLE = "stable"
        const val BETA = "beta"
        const val NEWEST = "newest"
        const val NOTHING = "nothing"
        const val UNKNOWN = "?"
        private const val LATEST = "latest"
        /** The site is made anew every night, or when somebody presses its button. */
        val SITE_LATER: Duration = Duration.ofHours(26)
        /** Files of the time before the repository moved name it with its former owner. */
        private val address = Regex("https://github[.]com/(?:$REPOSITORY|${PublicOutside.FORMER})/releases/download/([^/]+)/([^/]+)")
        private val block = Regex("<ul class=\"rl\">.*?</ul>", RegexOption.DOT_MATCHES_ALL)
        private val link = Regex("/lumen-os/releases/tag/([A-Za-z0-9._-]+)\"")

        private fun choice(beta: Boolean) = if (beta) BETA else STABLE

        /** The answers as a table. */
        fun table(answers: List<Answer>): String = (listOf(listOf("state", "source", "code", "projector", "asked with", "choice", "gets", "should get", "starts on", "installs for good on", "why")) + answers.map {
            listOf(it.state.name.lowercase(), it.source.word, it.codes, it.name, it.asker, it.choice, it.gets, it.should, it.stocks.joinToString(" "), it.install.joinToString(" "), it.why)
        }).joinToString("") { cells -> cells.joinToString("\t", postfix = "\n") { it.replace(Regex("\\s+"), " ").ifEmpty { "-" } } }

        /** What a person reads, the answers of one kind for several programs or codes in one line. */
        fun lines(answers: List<Answer>, state: State): List<String> = answers.filter { it.state == state }.groupBy { listOf(it.source, it.name, it.codes, it.why) }.values.map { same ->
            val one = same.first()
            "${one.name}${if (one.codes == "*") "" else " (${one.codes})"}, ${same.map { it.asker }.distinct().joinToString(", ")}: ${same.map { if (it.gets == it.should) it.gets else "${it.gets} and not ${it.should}" }.distinct().joinToString(", ")}${if (one.why.isEmpty()) "" else ". ${one.why}"}"
        }
    }
}
