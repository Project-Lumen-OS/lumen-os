// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.imagerun

import java.nio.file.Path
import org.lumen.imageplan.Mark
import org.lumen.imageplan.Profile
import org.lumen.imageplan.Registry
import org.lumen.tracks.imageanswers.RecordVersion
import org.lumen.tracks.releasepick.ModelStock
import org.lumen.tracks.releasepick.StableVersion
import org.lumen.tracks.releasepick.codeOf

/**
 * One version of a model as GitHub has it, see tools/release/known.py. A release is for all stocks of its model. One that is not [out] any more was withdrawn or
 * tidied away, and keeps its number: somebody may still run it.
 */
internal data class KnownRelease(val tag: String, val model: String, val version: String, val out: Boolean)

/** Which beta a release is: its [number] inside of the x.y.z [within]. */
internal data class BetaName(val within: StableVersion, val number: Int) {
    override fun toString() = "$within-beta$number"

    companion object {
        /** From a full name such as 1.0.10-beta4, null for anything else. */
        fun read(version: String): BetaName? = RecordVersion.release(version)?.takeIf { it.mark == Mark.BETA }?.run { BetaName(StableVersion(major, minor, patch), number) }
    }
}

/** The pairs that the owner has let into the Stable. Only the word `admitted` does that, so a remark or a refusal in the list opens nothing. */
internal fun admittedPairs(file: Path, registry: Registry): Set<ModelStock> = listed(file, "model", "stock", "decision").map { row ->
    val pair = ModelStock(row.getValue("model"), row.getValue("stock"))
    need(registry.matrix().any { it.key == pair }, "stable-admitted.tsv has a pair that is not declared")
    need(row.getValue("decision") == "admitted", "stable-admitted.tsv has another word than admitted for ${pair.name}")
    pair
}.toSet()

/**
 * The version that the next release of [model] has to have behind the [known] ones of all models. [asked] is the x.y.z of the form: of a Stable, or of a beta whose
 * number is raised. [made] is the version that the image has inside, by `candidates` in registry.toml, null where nobody has made one yet. Refused is what an installed
 * system would not take for newer, whatever channel it follows.
 *
 * Betas are counted inside of one x.y.z. The newest one goes on until a Stable has closed its x.y.z, and only a person raises it. The first release of a model takes the
 * x.y.z of its image. A Stable follows a beta that is out. By the rule UNMARKED of the Play 6 a beta has the code of its release, so there every release
 * needs a higher x.y.z. Null if nothing is out and nobody says a number.
 */
internal fun nextVersion(known: List<KnownRelease>, model: Profile, kind: Kind, asked: StableVersion?, made: String?): String? {
    val own = known.filter { it.model == model.id }.associateWith { model.codeOf(it.version) ?: refuse("${it.tag} is out with a version that has no code") }
    val betas = own.mapNotNull { (release, code) -> BetaName.read(release.version)?.let { it to code } }
    val stable = own.keys.mapNotNull { StableVersion.parse(it.version) }.maxOrNull()
    val inside = made?.let(BetaName::read)

    /** What a person can do: the x.y.z that registry.toml allows if it is higher than all known ones already, or the one after them and after [tried]. */
    fun raise(tried: StableVersion? = null): String {
        val highest = (betas.map { it.first.within } + listOfNotNull(stable, tried?.takeIf { RecordVersion.release("$it") != null })).maxOrNull()
        val example = inside?.within?.takeIf { highest == null || it > highest } ?: highest?.run {
            // A part of a version has two digits, see ReleaseVersion.
            if (patch < 99) copy(patch = patch + 1) else if (minor < 99) StableVersion(major, minor + 1, 0) else StableVersion(major + 1, 0, 0)
        }
        return "Name a higher number in the field version of the form${example?.let { ", such as $it" }.orEmpty()}"
    }

    val within = asked ?: betas.maxByOrNull { it.second }?.first?.within ?: inside?.within ?: return null
    val name = if (kind == Kind.STABLE) {
        need(stable == null || within > stable, "Stable $stable is known, a new one has to be newer")
        need(own.keys.any { it.out && BetaName.read(it.version) != null }, "no published beta that a Stable could follow")
        "$within"
    } else {
        need(stable == null || within > stable, "Stable $stable is known, and a beta after it needs a higher number. ${raise()}")
        val beta = BetaName(within, (betas.filter { it.first.within == within }.maxOfOrNull { it.first.number } ?: 0) + 1)
        RecordVersion.uncounted("$beta", model.id, model.parts.versionCode)?.let { refuse("$it. ${raise(within)}") }
        // registry.toml alone does not raise it, a person names it in the form.
        val raised = if (asked == null && inside != null && inside.within > within) ". ${raise()}" else ""
        need(made == null || made == "$beta", "registry.toml allows $made for ${model.id}, and its next beta is $beta$raised")
        "$beta"
    }
    val code = checkNotNull(model.codeOf(name)) { "$name has no code" }
    val highest = own.values.maxOrNull() ?: 0
    need(code > highest, "$name has the code $code, and $highest is known: an installed system would not see it. ${raise(within)}")
    return name
}

/** What speaks against a release of this [kind] behind the known ones, for the table of the answers. Empty when nothing does. */
internal fun channelReasons(known: List<KnownRelease>, model: Profile, kind: Kind, asked: StableVersion?, made: String?): List<String> = when {
    kind == Kind.CHECK -> emptyList()
    // Nobody has said which Stable. So only that is asked which no number could change.
    kind == Kind.STABLE && asked == null -> if (known.any { it.model == model.id && it.out && BetaName.read(it.version) != null }) emptyList() else listOf("no published beta that a Stable could follow")
    else -> try { nextVersion(known, model, kind, asked, made); emptyList() } catch (refused: ImageRefused) { listOf(refused.message.orEmpty().removePrefix("BLOCKED: ")) }
}
