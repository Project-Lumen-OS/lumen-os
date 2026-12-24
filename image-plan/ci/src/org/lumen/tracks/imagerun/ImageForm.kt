// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.imagerun

import com.google.gson.Gson
import org.lumen.imageplan.Declaration
import org.lumen.imageplan.Profile
import org.lumen.imageplan.Registry
import org.lumen.tracks.form.FlatJson
import org.lumen.tracks.releasepick.ModelStock
import org.lumen.tracks.releasepick.StableVersion

/** Live is a way to deliver a Beta or a Stable, never a third kind. A check is delivered nowhere. */
enum class Kind { CHECK, BETA, STABLE }
enum class Way { INSTALL, OTA, LIVE }

internal sealed interface Choice {
    data object All : Choice
    data class Brand(val name: String) : Choice
    data class Family(val line: String) : Choice
    data class Model(val id: String) : Choice
    /** Several of the others, from the field `models`. A model that two of them have is built once. */
    data class Several(val all: List<Choice>) : Choice
    /** What an earlier run has planned and not finished. */
    data class Pairs(val all: List<ModelStock>) : Choice

    companion object {
        const val NOTHING = "choose"

        /** Every word that the form offers, in its order. ci/forms/image.yml has the same list, because GitHub takes the words of a list only as text. */
        fun words(registry: Registry): List<String> {
            val rows = registry.profiles.values
            return listOf(NOTHING, "all") + rows.map { "brand-${it.hardware.brand}" }.distinct().sorted() +
                rows.mapNotNull { it.hardware.line }.distinct().sorted().map { "family-$it" } + registry.profiles.keys
        }
    }
}

/**
 * The form of one start: what, for which stock, as what and how it is delivered. A choice that cannot be carried out is refused
 * with its reason. It is never replaced by a similar one. [version] is the one of a Stable. A beta names it only when its x.y.z is raised,
 * as after its last number, and then the queue counts on in that one. [repeat] is an earlier run of which only the images are made that it did not finish.
 */
internal data class ImageForm(val choice: Choice, val stock: String, val kind: Kind, val delivery: Way?, val version: StableVersion?, val repeat: Long? = null) {
    init {
        if (kind == Kind.CHECK) need(delivery == null, "a check build is not delivered, keep delivery as_allowed")
        if (kind == Kind.STABLE) need(version != null, "a stable needs its version, such as 1.0.10")
        if (kind == Kind.CHECK) need(version == null, "only a stable takes a version, or a beta whose number is raised")
    }

    /** A pair that a person named may not be left out: not a stock that was typed, and no stock of a model for want of an input. */
    fun named(answer: Answer) = choice is Choice.Pairs || (choice is Choice.Model || choice is Choice.Several && Choice.Model(answer.row.profile.id) in choice.all) && (stock != ALL || answer.unbuildable.isNotEmpty())

    /** The declared pairs of the choice. What may be built or published is asked afterwards. */
    fun declared(registry: Registry): List<Declaration> {
        if (choice is Choice.Pairs) return choice.all.map { pair ->
            need(pair.stock in registry.profiles[pair.model]?.versions.orEmpty(), "${pair.name} of the earlier run is not declared in these sources")
            registry.plan(pair.model, pair.stock)
        }
        fun Choice.has(p: Profile): Boolean = when (this) {
            Choice.All -> true
            is Choice.Brand -> p.hardware.brand == name
            is Choice.Family -> p.hardware.line == line
            is Choice.Model -> p.id == id
            is Choice.Several -> all.any { it.has(p) }
            is Choice.Pairs -> false
        }
        val models = registry.profiles.values.filter { choice.has(it) }
        need(models.isNotEmpty(), "nothing is declared for this choice")
        val foreign = if (stock == ALL) emptyList() else models.filter { stock !in it.versions }
        if (choice is Choice.Model) need(foreign.isEmpty(), "this stock is not declared for ${models[0].id}, declared are ${models[0].versions.joinToString(" ")}")
        else need(foreign.isEmpty(), "this stock is not declared for every model of the choice, not for ${foreign.joinToString(" ") { it.id }}: choose one model, or stock all")
        return models.flatMap { p -> (if (stock == ALL) p.versions else listOf(stock)).map { registry.plan(p.id, it) } }
    }

    companion object {
        const val ALL = "all"
        /** Every field with the value of one that is left out. The form of a fork has only some of them. */
        val defaults = linkedMapOf("target" to Choice.NOTHING, "models" to "", "stock" to ALL, "kind" to "check", "delivery" to "as_allowed", "version" to "auto", "revision" to "main", "repeat" to "")
        val ways = linkedMapOf("as_allowed" to null, "computer" to Way.INSTALL, "live" to Way.LIVE, "ota" to Way.OTA)
        /** What Git may be asked for: a branch, a tag or a commit. The job plan asks whether it is on main. */
        /** Where a run by hand builds. Behind that word nobody asks for it any more. */
        private const val WHERE = "where"
        private val REVISION = Regex("[A-Za-z0-9][A-Za-z0-9._/-]{0,99}")

        /** [unfinished] are the images that the run of this number has planned and not made. */
        fun read(raw: String, registry: Registry, unfinished: (Long) -> List<ModelStock> = { refuse("nobody gave the plan of the earlier run") }): ImageForm {
            need(raw.length in 2..2048, "the form is empty or too long")
            // A field that is there twice is refused by the reader, whatever its values are.
            val given = try { FlatJson(raw).parse() } catch (_: RuntimeException) { refuse("the form is not one flat object with each field once") }
            need((defaults.keys + WHERE).containsAll(given.keys), "the form has other fields than ${defaults.keys.joinToString(" ")}")
            fun text(name: String) = (given[name] ?: defaults.getValue(name)) as? String ?: refuse("$name is not a text")
            need(REVISION.matches(text("revision")) && ".." !in text("revision"), "revision is main, a tag or a commit")
            val repeat = text("repeat").let { if (it.isEmpty()) null else it.toLongOrNull()?.takeIf { run -> run > 0 } ?: refuse("repeat is the number in the address of an earlier run") }
            val kind = when (text("kind")) {
                "check" -> Kind.CHECK
                "beta" -> Kind.BETA
                "stable" -> Kind.STABLE
                "live" -> refuse("Lumen Live is a way to deliver, not a kind: choose beta or stable, and delivery live")
                else -> refuse("kind is check, beta or stable")
            }
            when (given[WHERE]) {
                null, "lumen" -> Unit
                "github" -> {
                    need(kind == Kind.CHECK, "runners of GitHub make only a check, choose where = lumen for a ${kind.name.lowercase()}")
                    need(text("revision") == "main", "on runners of GitHub the branch of the button is built, leave revision on main")
                }
                else -> refuse("where is github or lumen")
            }
            val delivery = text("delivery").let { need(it in ways, "delivery is ${ways.keys.joinToString(", ")}"); ways[it] }
            val version = text("version").let { if (it == "auto") null else StableVersion.parse(it) ?: refuse("version is auto or three numbers such as 1.0.10") }
            val stock = text("stock").also { need(it.isNotBlank(), "stock is all or one exact version") }
            val choice = if (repeat == null) choice(text("target"), text("models"), registry) else {
                need(text("target") == Choice.NOTHING && text("models").isBlank() && stock == ALL, "repeat takes its images from the earlier run: leave target, models and stock as they are")
                Choice.Pairs(unfinished(repeat)).also { need(it.all.isNotEmpty(), "the earlier run has made every image of its plan") }
            }
            return ImageForm(choice, stock, kind, delivery, version, repeat)
        }

        /**
         * The form [raw], which [read] has taken, as one line for the form of the private repository. A word of the list goes into the text field: GitHub refuses
         * a word that the list over there does not have yet, such as that of a new model. [commit] is the one that somebody approves, whatever main is later.
         */
        fun handOn(raw: String, commit: String): String = (defaults + FlatJson(raw).parse().filterKeys { it != WHERE } + ("revision" to commit)).let { form ->
            Gson().toJson(if (form["target"] == Choice.NOTHING) form else form + mapOf("target" to Choice.NOTHING, "models" to form["target"]))
        }

        /** Either one word of the list [target] or what somebody typed into [models], never both. */
        private fun choice(target: String, models: String, registry: Registry): Choice {
            val typed = models.split(',', ' ').filter(String::isNotEmpty)
            if (typed.isEmpty()) return choice(target, registry)
            need(target == Choice.NOTHING, "target and models are both filled in: leave target on ${Choice.NOTHING}")
            need(typed.distinct().size == typed.size, "models names something twice")
            return typed.map { choice(it, registry) }.let { it.singleOrNull() ?: Choice.Several(it) }
        }

        private fun choice(word: String, registry: Registry): Choice {
            need(word != Choice.NOTHING && word.isNotBlank(), "choose a model, a family, a brand or all")
            need(word.none { it in ",;+ \t\n" }, "target is one word, several belong into the field models")
            need(word !in registry.excluded, "$word is excluded")
            registry.profiles.values.singleOrNull { word in it.members && word != it.id }?.let { refuse("$word runs the image of ${it.id}, choose ${it.id}") }
            need(word in Choice.words(registry), "unknown model or family")
            return when {
                word == "all" -> Choice.All
                word.startsWith("brand-") -> Choice.Brand(word.removePrefix("brand-"))
                word.startsWith("family-") -> Choice.Family(word.removePrefix("family-"))
                else -> Choice.Model(word)
            }
        }
    }
}
