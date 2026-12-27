// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import org.lumen.imageplan.systemlayer.LayerIssue.CONTRACT
import org.lumen.models.Mark
import org.lumen.models.ReleaseVersion
import org.lumen.models.VersionCode

/** What one row needs before it can run: its [inputs], the [terms] that need a value, the files that it reads as the [base] has them, and the ones of the [tree] that the rows before it left. */
internal class LayerNeeds(val inputs: List<LayerInput>, val terms: Set<LayerTerm>, val base: Set<String>, val tree: Set<String>)

/** One reason why a row cannot run for a model. */
internal data class LayerProblem(val model: String, val where: String, val what: String) { override fun toString() = "$model $where: $what" }

/**
 * Whether the rows of a plan fit the texts among their inputs, the words of their model and the functions behind them. It reads no base and no package, so it
 * answers for every model in the time that the tables need. Each build asks it before it reads a tree.
 */
internal object LayerContract {
    /** In front of a fact of the model, where a problem is about none of the rows. */
    const val FACT = "[image]"

    fun needs(row: LayerRow, plan: LayerPlan): LayerNeeds {
        val editor = row.editor?.let(LayerEditors::get)
        val files = editor?.files?.invoke(row).orEmpty()
        return LayerNeeds(row.inputs, handed(row, plan, editor?.hands), files.filter { it.base }.map { it.path }.toSet(), files.filter { !it.base }.map { it.path }.toSet())
    }

    fun require(plan: LayerPlan) = problems(plan).let { all -> layerNeed(all.isEmpty(), CONTRACT, "${all.size} problems, first ${all.firstOrNull()}") }

    /**
     * Every reason, in the order of the rows. With the [paths] of the recorded base it is also asked whether the files that a row needs are there, and with the [code] that the
     * model has whether the image counts its version so. The [editors] are other ones only in a test.
     */
    fun problems(plan: LayerPlan, paths: Set<String>? = null, code: VersionCode? = null, editors: (String) -> LayerEditor? = LayerEditors::get): List<LayerProblem> {
        val found = mutableListOf<LayerProblem>()
        val words = LayerWords(plan.model, neutral)
        fun say(where: String, what: String) { found += LayerProblem(plan.model.id, where, what) }
        for ((name, known) in image(plan.model)) for (word in name.second?.let(::layerNames).orEmpty())
            if (word !in plan.model.words && known.none { it.table == word }) say("$FACT ${name.first}", "nobody says what {$word} is")
        // The image of a model with ext4 is made and compared with these facts, and of any other one with none of them.
        for (term in listOf(LayerTerm.HASH_SEED, LayerTerm.RESERVE)) if ((words.value(term) != null) != plan.model.ext4) say("$FACT word.${term.table}", if (plan.model.ext4) "an ext4 image needs it" else "only an ext4 image has it")
        words.value(LayerTerm.RESERVE)?.let { if (it.toLongOrNull()?.let(::layerReserveFits) != true) say("$FACT word.${LayerTerm.RESERVE.table}", "$it is no number of bytes that the packer can keep free") }

        if (code != null) for (own in codes(plan)) if (own.inside(marked) != code.inside(marked)) say("$FACT ${LayerFact.RECIPE.key}", "the texts of ${plan.recipe} count the version by the rule $own, and the model has $code")

        // A check that looks for the release name in another file than the recipe writes refuses every image, and only when there is one.
        val written = release(plan)
        for (row in plan.rows) if (text(row)?.looks == true) release(row, plan).let { places ->
            if (places.isNotEmpty() && places != written) say(row.where, "${row.inputs.first().file} looks for ${LayerPlaces.VERSION} in ${places.sorted().joinToString(" ")}, and the recipe writes it into ${written.sorted().joinToString(" ").ifEmpty { "no file" }}")
        }

        // Whoever takes a question out of a recipe writes a new plan too, and the review can miss that one line is gone. The table says the same a second time.
        val asked = plan.rows.filter { it.operation == LayerOperation.CHECK }.groupBy { it.editor!! }
        for ((question, rows) in plan.duties.groupBy { it.question }) rows.sumOf { it.times }.let { times ->
            asked[question].orEmpty().size.let { if (it != times) say("${LayerTables.DUTIES} line ${rows.first().line}", "the recipe ${plan.recipe} has to ask $question $times times, and it does so $it times") }
        }
        for ((question, rows) in asked - plan.duties.map { it.question }.toSet()) say(rows.first().where, "asks $question, and ${LayerTables.DUTIES} does not know it of the recipe ${plan.recipe} for this model")

        val made = mutableSetOf<String>()
        val gone = mutableSetOf<String>()
        for (row in plan.rows) {
            row.editor?.let(editors)?.wrong?.invoke(row)?.let { say(row.where, it) }
            val hands = row.editor?.let(editors)?.hands
            val handed = try { handed(row, plan, hands) } catch (refusal: LayerRefused) { say(row.where, refusal.where); continue }
            for (term in hands?.all(null).orEmpty()) if (words.value(term) == null) say(row.where, if (term.origin == LayerOrigin.FACT) "the model has no word.${term.table}, which ${row.editor} hands on" else "nobody says what $term is, which ${row.editor} hands on")
            text(row)?.let { text ->
                val input = row.inputs.first()
                val uses = uses(plan, input, text, row.where, ::say) ?: return@let
                val names = handed.map { it.spelled(text) }
                for (name in asked(plan, uses.words)) if (name !in names) say(row.where, "${input.file} uses the word $name, and ${row.editor} does not hand it on")
                for (name in asked(plan, uses.files)) file(row, plan, name).let { if (it !in row.further) say(row.where, "${input.file} reads the file $it, which is no input of the row") }
                val known = LayerTexts.known(text) ?: return@let
                for (name in asked(plan, uses.asks)) if (name !in known) say(row.where, "${input.file} has the operation $name, which no function knows")
            }
            val needs = needs(row, plan)
            for (path in needs.base) if (path in made || below(path, gone)) say(row.where, "needs $path as the base has it, and an earlier row changes it")
            for (path in needs.tree) if (below(path, gone)) say(row.where, "needs $path, which an earlier row takes away")
            if (paths != null) for (path in needs.base + (needs.tree - made)) if (path !in paths) say(row.where, "needs $path, which the base does not have")
            val path = row.path
            if (row.operation == LayerOperation.REMOVE && row.inputs.isEmpty()) { gone += path; made.removeAll { it == path || it.startsWith("$path/") } }
            else if (row.operation.changes && row.operation != LayerOperation.REMOVE) { made += path; gone -= path }
        }
        return found
    }

    /** What the first input of a row is read as, null if the row has none that is a text with words. */
    fun text(row: LayerRow): LayerText? = row.editor?.let(LayerEditors::get)?.hands?.text

    /** The name of the input that a text of the row means by [name], which can hold words too. */
    private fun file(row: LayerRow, plan: LayerPlan, name: String): String =
        layerFill(name) { word -> row.editor?.let(LayerEditors::get)?.hands?.value(LayerWords(plan.model, null), row.value, word) ?: "{$word}" } ?: name

    /** What the texts of a row get. The property files have one call for all of their rows. */
    private fun handed(row: LayerRow, plan: LayerPlan, hands: LayerHands?): Set<LayerTerm> = hands?.all(value(row, plan, hands)).orEmpty()
    private fun value(row: LayerRow, plan: LayerPlan, hands: LayerHands) = if (hands === LayerEditors.edits) LayerEditors.named(plan.rows) else row.value

    /** The rules by which the texts of a plan turn the version into the number that an installed system compares. */
    fun codes(plan: LayerPlan): Set<VersionCode> = plan.rows.flatMap { row ->
        val terms = row.editor?.let(LayerEditors::get)?.hands?.all(null).orEmpty().filter { it in LayerWords.codes }
        text(row)?.let { text -> asked(plan, plan.uses[row.inputs.first().file]?.words.orEmpty()).mapNotNull { name -> terms.firstOrNull { it.spelled(text) == name }?.let(LayerWords.codes::get) } }.orEmpty()
    }.toSet()

    /** The property files into which the recipe of a plan writes the release name. */
    fun release(plan: LayerPlan): Set<String> = plan.rows.filter { text(it)?.looks == false }.flatMap { release(it, plan) }.toSet()
    /** The ones that the text of a row speaks about. */
    private fun release(row: LayerRow, plan: LayerPlan): Set<String> = asked(plan, plan.uses[row.inputs.first().file]?.release.orEmpty()).map { if (it == LayerUses.OWN) row.path else it }.toSet()

    private fun uses(plan: LayerPlan, input: LayerInput, text: LayerText, where: String, say: (String, String) -> Unit): LayerUses? {
        plan.unread[input.file]?.let { why -> say(where, "${input.file}: $why"); return null }
        val uses = plan.uses[input.file]
        if (uses != null && uses.text != text) say(where, "reads ${input.file} as ${text.word}, and another row as ${uses.text.word}")
        return uses?.takeIf { it.text == text }
    }

    /** Records that say nothing and still give every term of theirs a value, and a version that a rule with marks and one without them count differently. */
    private val neutral = LayerValues("neutral", "0.0.0", "200001010000", "-")
    private val marked = ReleaseVersion(1, 2, 3, Mark.BETA, 4)

    private fun asked(plan: LayerPlan, all: Map<String, String>) = all.filterValues(plan.model::holds).keys
    private fun below(path: String, roots: Set<String>) = roots.any { path == it || path.startsWith("$it/") }

    /** The facts about the image that can name a word, and what they can rest on beside the words of the model. */
    private fun image(model: LayerModel): Map<Pair<String, String?>, Set<LayerTerm>> {
        val named = LayerTerm.image.filter { it != LayerTerm.TAG || model.tag != null }.toSet()
        return mapOf(("epoch" to model.epoch) to setOf(LayerTerm.SECONDS), ("tag" to model.tag) to LayerTerm.open + LayerTerm.CODENAME, ("uuid" to model.uuid) to named)
    }
}
