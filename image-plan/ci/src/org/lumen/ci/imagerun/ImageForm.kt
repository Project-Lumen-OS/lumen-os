// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import com.google.gson.Gson
import com.google.gson.JsonPrimitive
import org.lumen.ci.releasepick.StableVersion
import org.lumen.imageplan.Profile
import org.lumen.imageplan.Registry
import org.lumen.imageplan.approval.Button
import org.lumen.imageplan.approval.Pressed
import org.lumen.imageplan.readJsonObject

/** The word of the form for every way of delivery that is open. */
internal const val AS_ALLOWED = "as_allowed"

/**
 * Live is a way to deliver a Beta or a Stable, never a kind of its own. Only these two go out ([goesOut]). A check is made for a look. A trial has signed files and a version that takes no number of
 * a beta, for our own projectors, see TrialVersion.
 */
enum class Kind(val goesOut: Boolean) { CHECK(false), TRIAL(false), BETA(true), STABLE(true) }
/** Lumen Live starts the image, and an installed system updates itself to it. Whoever has started it live may install it for good where `install` of its model allows that. */
enum class Way { OTA, LIVE; val word = name.lowercase() }

internal sealed interface Choice {
    /** It in the words of the form. */
    val words: Set<String>

    data object All : Choice { override val words = setOf("all") }
    data class Brand(val name: String) : Choice { override val words get() = setOf("brand-$name") }
    data class Family(val line: String) : Choice { override val words get() = setOf("family-$line") }
    data class Model(val id: String) : Choice { override val words get() = setOf(id) }
    /** Several of the others, from the field `models`. A model that two of them have is built once. */
    data class Several(val all: List<Choice>) : Choice { override val words get() = all.flatMap { it.words }.toSet() }
    /** What an earlier run has planned and not finished. */
    data class Former(val models: List<String>) : Choice { override val words get() = models.toSet() }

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
 * The form of one start: what, as what and how it is delivered. A model has one image for all of its stocks, so nobody chooses one. A choice that cannot be carried out is refused
 * with its reason. It is never replaced by a similar one. [version] is the one of a Stable. A beta names it only when its x.y.z is raised,
 * as after its last number, and then the queue counts on in that one. [repeat] is an earlier run of which only the images are made that it did not finish. [trial] is the number of a trial.
 * [approval] is the run of a button of the public repository that has started this one, null where a person did it. [images] is the word of images that are made already: then nothing is built, and the
 * other fields say what they were made for.
 */
internal data class ImageForm(val choice: Choice, val kind: Kind, val delivery: Way?, val version: StableVersion?, val repeat: Long? = null, val trial: Int = 1, val approval: Long? = null, val images: String? = null) {
    init {
        if (!kind.goesOut) need(delivery == null, "a ${kind.name.lowercase()} build is not delivered, keep delivery as_allowed")
        if (kind == Kind.STABLE) need(version != null, "a stable needs its version, such as 1.0.10")
        if (!kind.goesOut) need(version == null, "only a stable takes a version, or a beta whose number is raised")
        if (kind != Kind.TRIAL) need(trial == 1, "only a trial has the number of a trial")
    }

    /** The two fields as the form has them. */
    val words get() = choice.words
    val way get() = ways.entries.single { it.value == delivery }.key

    /** A model that a person named may not be left out. */
    fun named(model: String) = choice is Choice.Former || choice == Choice.Model(model) || choice is Choice.Several && Choice.Model(model) in choice.all

    /** The declared models of the choice. What may be built or published is asked afterwards. */
    fun declared(registry: Registry): List<Profile> {
        if (choice is Choice.Former) return choice.models.map { registry.profiles[it] ?: refuse("$it of the earlier run is not declared in these sources") }
        fun Choice.has(p: Profile): Boolean = when (this) {
            Choice.All -> true
            is Choice.Brand -> p.hardware.brand == name
            is Choice.Family -> p.hardware.line == line
            is Choice.Model -> p.id == id
            is Choice.Several -> all.any { it.has(p) }
            is Choice.Former -> false
        }
        return registry.profiles.values.filter { choice.has(it) }.also { need(it.isNotEmpty(), "nothing is declared for this choice") }
    }

    companion object {
        /** A form of the private repository that is older than these sources still sends it, see docs/CI.md. */
        private const val STOCK = "stock"
        /** What the button of a release has beside the fields of a form: the word of images that are there already. */
        private const val IMAGES = Button.IMAGES
        /** What goes into Lumen Store, for the kind of the same name. It has a plan of its own, storePlan of the project release, and no image. */
        private const val STORE = Pressed.STORE
        /** lumen.sh writes the number of its run into this field of the private form. Nobody types it. */
        const val APPROVAL = "approval"
        /** Every field with the value of one that is left out. The form of a fork has only some of them. */
        val defaults = linkedMapOf("target" to Choice.NOTHING, "models" to "", "kind" to "check", "delivery" to AS_ALLOWED, "version" to "auto", "revision" to "main", "repeat" to "")
        val ways = linkedMapOf(AS_ALLOWED to null, "live" to Way.LIVE, "ota" to Way.OTA)
        /** What Git may be asked for: a branch, a tag or a commit. The job plan asks whether it is on main. */
        private val REVISION = Regex("[A-Za-z0-9][A-Za-z0-9._/-]{0,99}")
        private val TRIAL = Regex("trial([1-9][0-9]?)")

        /** What a form has sent: one table, in which every field is a text or a switch. */
        fun fields(raw: String): Map<String, Any> = readJsonObject(raw.encodeToByteArray()).asMap().mapValues { (name, value) ->
            (value as? JsonPrimitive)?.takeIf { !it.isNumber }?.run { if (isBoolean) asBoolean else asString } ?: throw IllegalArgumentException("$name is no text and no switch")
        }

        /** [unfinished] are the images that the run of this number has planned and not made. */
        fun read(raw: String, registry: Registry, unfinished: (Long) -> List<String> = { refuse("nobody gave the plan of the earlier run") }): ImageForm {
            need(raw.length in 2..2048, "the form is empty or too long")
            // A field that is there twice is refused by the reader, whatever its values are.
            val sent = try { fields(raw) } catch (_: IllegalArgumentException) { refuse("the form is not one flat object with each field once") }
            need(sent[STOCK].let { it == null || it == "all" }, "a model has one image for all of its stocks: leave the field stock on all")
            need(sent[STORE].let { it == null || it == "" }, "the field store is for the kind store alone, and that one takes no image")
            val images = (sent[IMAGES] ?: "").let { if (it == "") null else "$it".takeIf(Button.word::matches) ?: refuse("images is the number of a run, a dot and 40 signs of its digest, as its report has it") }
            val given = sent - STOCK - IMAGES - STORE - APPROVAL
            val approval = (sent[APPROVAL] ?: "").let { if (it == "") null else "$it".takeIf(Regex("[1-9][0-9]{0,17}")::matches)?.toLong() ?: refuse("approval is the number of a run, and only a button of the public repository writes it") }
            need(defaults.keys.containsAll(given.keys), "the form has other fields than ${defaults.keys.joinToString(" ")}")
            fun text(name: String) = (given[name] ?: defaults.getValue(name)) as? String ?: refuse("$name is not a text")
            need(REVISION.matches(text("revision")) && ".." !in text("revision"), "revision is main, a tag or a commit")
            val repeat = text("repeat").let { if (it.isEmpty()) null else it.toLongOrNull()?.takeIf { run -> run > 0 } ?: refuse("repeat is the number in the address of an earlier run") }
            val kind = when (text("kind")) {
                "check" -> Kind.CHECK
                "trial" -> Kind.TRIAL
                "beta" -> Kind.BETA
                "stable" -> Kind.STABLE
                "live" -> refuse("Lumen Live is a way to deliver, not a kind: choose beta or stable, and delivery live")
                STORE -> refuse("the kind store has no images: its form is read by storeAsk and storePlan")
                else -> refuse("kind is check, trial, beta or stable")
            }
            val delivery = text("delivery").let { need(it in ways, "delivery is ${ways.keys.joinToString(", ")}"); ways[it] }
            val trial = TRIAL.matchEntire(text("version"))?.groupValues?.get(1)?.toInt()
            val version = text("version").let { if (it == "auto" || trial != null) null else StableVersion.parse(it) ?: refuse("version is auto, three numbers such as 1.0.10, or trial2 for the second trial of a version") }
            val choice = if (repeat == null) choice(text("target"), text("models"), registry) else {
                need(text("target") == Choice.NOTHING && text("models").isBlank(), "repeat takes its images from the earlier run: leave target and models as they are")
                Choice.Former(unfinished(repeat)).also { need(it.models.isNotEmpty(), "the earlier run has made every image of its plan") }
            }
            return ImageForm(choice, kind, delivery, version, repeat, trial ?: 1, approval, images)
        }

        /**
         * The form [raw], which [read] has taken, as one line for the form of the private repository. A word of the list goes into the text field: GitHub refuses
         * a word that the list over there does not have yet, such as that of a new model. [commit] is the one that the button has named, whatever main is later.
         */
        fun handOn(raw: String, commit: String): String = (defaults + (fields(raw) - STOCK - IMAGES - STORE) + ("revision" to commit)).let { form ->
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
            need(word !in registry.described, "$word is only described and has no image")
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
