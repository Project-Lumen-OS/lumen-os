// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.imagerun

import java.nio.file.Path
import org.lumen.imageplan.Mark
import org.lumen.imageplan.Profile
import org.lumen.imageplan.Registry
import org.lumen.imageplan.ReleaseVersion
import org.lumen.tracks.imageanswers.RecordVersion
import org.lumen.tracks.releasepick.ModelStock
import org.lumen.tracks.releasepick.PublicationState
import org.lumen.tracks.releasepick.StableVersion
import org.lumen.tracks.releasepick.codeOf

/**
 * Which beta a release is: its [number] inside of the x.y.z [within]. An older list and a neutral image have the number alone. Then
 * [within] is null, and the numbers go on as they did in that list, over all versions of the model.
 */
internal data class BetaName(val within: StableVersion?, val number: Int) {
    override fun toString() = if (within == null) "$number" else "$within-beta$number"

    companion object {
        private val named = Regex("(?:.*[^0-9.])?([0-9.]+-beta[0-9]+)")

        /** From a full name such as 1.0.10-beta4 or from a number alone, null for anything else. */
        fun read(version: String): BetaName? = version.toIntOrNull()?.let { if (it > 0 && "$it" == version) BetaName(null, it) else null }
            ?: RecordVersion.release(version)?.takeIf { it.mark == Mark.BETA }?.run { BetaName(StableVersion(major, minor, patch), number) }

        /** The same for a row of a list. A [tag] such as x50-1.0.10-beta34 completes a number alone. Null if the two do not agree. */
        fun read(version: String, tag: String): BetaName? {
            val own = read(version) ?: return null
            val full = named.matchEntire(tag)?.let { read(it.groupValues[1]) } ?: return own
            return full.takeIf { own == it || own == it.copy(within = null) }
        }
    }
}

internal val KnownRelease.beta: BetaName? get() = if (kind == Kind.BETA) BetaName.read(version, tag) else null
internal val KnownRelease.stable: StableVersion? get() = if (kind == Kind.STABLE) StableVersion.parse(version) else null

/** The pairs that the owner has let into the Stable. Only the word `admitted` does that, so a remark or a refusal in the list opens nothing. */
internal fun admittedPairs(file: Path, registry: Registry): Set<ModelStock> = listed(file, "model", "stock", "decision").map { row ->
    val pair = ModelStock(row.getValue("model"), row.getValue("stock"))
    need(registry.matrix().any { it.key == pair }, "stable-admitted.tsv has a pair that is not declared")
    need(row.getValue("decision") == "admitted", "stable-admitted.tsv has another word than admitted for ${pair.name}")
    pair
}.toSet()

/** Releases of [model] that somebody may have installed and whose code nobody has recorded. A draft was never out. */
private fun uncoded(known: List<KnownRelease>, model: String): List<String> {
    val open = known.filter { it.pair.model == model && it.code == null && it.state !in setOf(PublicationState.DRAFT, PublicationState.STAGED) }.map { it.tag }.distinct()
    return if (open.isEmpty()) emptyList() else listOf("no recorded code of ${open.joinToString(" ")}: a new release could be older than an installed one")
}

/** What the releases [own] of one model say about its next beta. [model] has the rule for the codes, null where only numbers alone are asked. */
private class Line(own: List<KnownRelease>, private val model: Profile?) {
    private val betas = own.filter { it.kind == Kind.BETA }.map { (it.beta ?: refuse("${it.tag} has no number of a beta")) to it.code }
    private val stable = own.mapNotNull { it.stable }.maxOrNull()

    /** The newest beta by its code. One that was never out may have no recorded code, then it is the one of the rule. */
    val newest: BetaName? = betas.maxWithOrNull(compareBy<Pair<BetaName, Int?>>({ (name, code) -> code ?: ruled(name) ?: 0 }, { (name, _) -> name.number }))?.first

    private fun ruled(name: BetaName): Int? = if (name.within == null) null else model?.codeOf("$name")

    /** The highest number of a beta of [within]. A number alone belongs to it if it went out with the code of that beta. */
    private fun last(within: StableVersion): Int? = betas.filter { (name, code) ->
        name.within == within || name.within == null && code != null && code == ruled(name.copy(within = within))
    }.maxOfOrNull { it.first.number }

    /**
     * What a person can do about a refusal. The example is the x.y.z [made] that registry.toml allows if that is higher already, or the one after all
     * known ones and after [tried]. There is none if only numbers alone are known.
     */
    fun raise(made: StableVersion? = null, tried: StableVersion? = null): String {
        val known = (betas.mapNotNull { it.first.within } + listOfNotNull(stable, made?.takeIf { last(it) != null }, tried?.takeIf { RecordVersion.release("$it") != null })).maxOrNull()
        val example = made?.takeIf { known == null || it > known } ?: known?.run {
            // A part of a version has two digits, see ReleaseVersion.
            if (patch < 99) copy(patch = patch + 1) else if (minor < 99) StableVersion(major, minor + 1, 0) else StableVersion(major + 1, 0, 0)
        }
        return "Name a higher number in the field version of the form${example?.let { ", such as $it" }.orEmpty()}"
    }

    /**
     * The next beta. [asked] is the x.y.z that the form names, [made] the beta that the image has inside, null for a neutral one. Without
     * [asked] the newest beta goes on until a Stable has closed its x.y.z, and the first release of a model takes the one that registry.toml allows.
     */
    fun next(asked: StableVersion?, made: BetaName?): BetaName {
        val now = newest
        val closed = stable != null && if (now == null) made != null else now.within != null && now.within <= stable
        if (asked == null && closed) refuse("Stable $stable is known, and a beta after it needs a higher number. ${raise(made?.within)}")
        val within = asked ?: now?.within ?: made?.within
        val before = if (asked == null && now != null && now.within == null) betas.maxOf { it.first.number } else within?.let(::last) ?: 0
        val name = BetaName(within, before + 1)
        val wrong = when {
            model == null -> null
            within != null -> RecordVersion.uncounted("$name", model.id, model.parts.versionCode)
            // A number alone has the limit too, whatever x.y.z it stands for.
            else -> if (model.parts.versionCode.inside(ReleaseVersion(1, 0, 0, Mark.BETA, name.number)) == null) "no version has a code for a beta${name.number}" else null
        }
        if (wrong != null) refuse("$wrong. ${raise(made?.within, within)}")
        return name
    }
}

/**
 * The rules between the two channels, on the releases that are known. Empty when nothing speaks against [kind] for [pair]. [version] is
 * the one of the form: of a Stable, or the raised x.y.z of a beta. [inside] is the image, of which a plan asks only the model.
 *
 * Stable follows a published beta of the same pair and is newer than every earlier Stable. After a published Stable only a beta of a
 * higher number follows: a client that follows betas takes any beta before a Stable, so another one would lead it back. What holds for
 * all stocks of the model is asked of [nextNumbers]. The queue may know a newer beta than a list. Then the form names its x.y.z.
 */
internal fun channelReasons(known: List<KnownRelease>, pair: ModelStock, kind: Kind, version: StableVersion?, inside: ImageVersion?): List<String> {
    if (kind == Kind.CHECK) return emptyList()
    val model = known.filter { it.pair.model == pair.model }
    val published = model.filter { it.pair == pair && it.state == PublicationState.PUBLISHED }
    val reasons = uncoded(known, pair.model) + if (kind == Kind.BETA) {
        val line = Line(model, inside?.model)
        val within = version ?: line.newest?.within
        listOfNotNull(published.mapNotNull { it.stable }.maxOrNull()?.takeIf { within == null || within <= it }?.let { "Stable $it of this pair is published, a beta after it would take its place. ${line.raise()}" })
    } else buildList<String> {
        if (published.none { it.kind == Kind.BETA }) add("no published beta of this pair that a Stable could follow")
        // A version that was once given stays taken, even if the release was withdrawn.
        val newest = model.mapNotNull { it.stable }.maxOrNull()
        if (version != null && newest != null && version <= newest) add("Stable $newest is known, a new one has to be newer")
    }
    if (reasons.isNotEmpty() || kind == Kind.STABLE && version == null) return reasons
    return try { nextNumbers(known, pair.model, kind, version, inside?.copy(name = null)); emptyList() }
        catch (refused: ImageRefused) { listOf(refused.message.orEmpty().removePrefix("BLOCKED: ")) }
}

/** The model of an image and the version [name] that it has inside, null for a neutral one. The registry says how the model counts, so nobody who asks for the code can choose a rule. */
internal data class ImageVersion(val model: Profile, val name: String?) {
    val code: Int get() {
        val own = name ?: refuse("a neutral image has no version inside")
        RecordVersion.uncounted(own, model.id, model.parts.versionCode)?.let(::refuse)
        return checkNotNull(model.codeOf(own))
    }
}

/** What a new release gets: the full name of its version and the code that an installed Updater compares. */
internal data class NextNumbers(val version: String, val code: Int)

/**
 * The next free version and a code above every code of the model in both channels. So an installed beta sees a later Stable, and
 * nobody is offered an older system. A release that was out and has no recorded code leaves that open and is refused.
 *
 * [inside] is the image. An installed system compares the code of the version that it has, so that is the code of the release too, and the
 * image is refused if it is for another beta or not above the others. A neutral image gets the code that the version would have. Where the
 * known betas are numbers alone it follows from none, so it is the next free one.
 *
 * By the rule UNMARKED of the Play 6 a beta has the code of its release. So nothing orders two releases of one x.y.z there: a second beta
 * and the Stable of it are refused, and every release needs a higher x.y.z.
 */
internal fun nextNumbers(known: List<KnownRelease>, model: String, kind: Kind, version: StableVersion?, inside: ImageVersion? = null): NextNumbers {
    need(inside == null || inside.model.id == model, "a version of ${inside?.model?.id} for a release of $model")
    val own = known.filter { it.pair.model == model }
    uncoded(known, model).firstOrNull()?.let(::refuse)
    val line = Line(own, inside?.model)
    val made = inside?.name?.let { BetaName.read(it) }
    val beta = if (kind == Kind.BETA) line.next(version, made) else null
    val name = "${beta ?: requireNotNull(version)}"
    if (beta != null && inside?.name != null && inside.name != name) {
        // registry.toml alone does not raise it, a person names it in the form.
        val raised = made?.within?.takeIf { version == null && beta.within != null && it > beta.within }?.let { ". ${line.raise(it)}" }.orEmpty()
        refuse("registry.toml allows ${inside.name} for $model, and its next beta has the number ${beta.number}: $name$raised")
    }
    val highest = own.mapNotNull { it.code }.maxOrNull() ?: 0
    val image = when {
        inside?.name != null -> inside
        (beta ?: line.newest)?.within == null -> null
        else -> ImageVersion(inside?.model ?: refuse("nobody says how $model counts"), name)
    }
    val code = image?.code ?: (highest + 1)
    if (code <= highest) refuse("${image?.name} has the code $code, and $highest is known: an installed system would not see it. ${line.raise(tried = beta?.within ?: version)}")
    return NextNumbers(name, code)
}
