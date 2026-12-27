// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import org.lumen.imageplan.systemlayer.LayerIssue.CONTRACT
import org.lumen.models.Mark
import org.lumen.models.ReleaseVersion
import org.lumen.models.VersionCode

/** What one row needs before it can run: the [terms] that need a value, the files that it reads as the [base] has them, and the ones of the [tree] that the rows before it left. */
internal class LayerNeeds(val terms: Set<LayerTerm>, val base: Set<String>, val tree: Set<String>)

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
        return LayerNeeds(handed(row, plan, editor?.hands), files.filter { it.base }.map { it.path }.toSet(), files.filter { !it.base }.map { it.path }.toSet())
    }

    fun require(plan: LayerPlan) = problems(plan).let { all -> layerNeed(all.isEmpty(), CONTRACT, "${all.size} problems, first ${all.firstOrNull()}") }

    /**
     * Every reason, in the order of the rows. With the [paths] of the recorded base it is also asked whether the files that a row needs are there, and with the [code] that the
     * model has whether the image counts its version so. The [editors] are other ones only in a test.
     */
    fun problems(plan: LayerPlan, paths: Set<String>? = null, code: VersionCode? = null, editors: (String) -> LayerEditor? = LayerEditors::get): List<LayerProblem> =
        (words(plan) + ext4(plan) + versions(plan, code) + releases(plan) + duties(plan) + LayerContractRows(plan, paths, editors).problems()).map { (where, what) -> LayerProblem(plan.model.id, where, what) }

    /** A fact about the image that names a word which nobody has. */
    private fun words(plan: LayerPlan) = image(plan.model).flatMap { (fact, known) ->
        fact.second?.let(::layerNames).orEmpty().filter { word -> word !in plan.model.words && known.none { it.table == word } }.map { "$FACT ${fact.first}" to "nobody says what {$it} is" }
    }

    /** The image of a model with ext4 is made and compared with these facts, and of any other one with none of them. */
    private fun ext4(plan: LayerPlan): List<Pair<String, String>> {
        val (model, words) = plan.model to LayerWords(plan.model, neutral)
        val lacks = listOf(LayerTerm.HASH_SEED, LayerTerm.RESERVE).filter { (words.value(it) != null) != model.ext4 }.map { "$FACT word.${it.table}" to if (model.ext4) "an ext4 image needs it" else "only an ext4 image has it" }
        val reserve = words.value(LayerTerm.RESERVE)?.takeIf { it.toLongOrNull()?.let(::layerReserveFits) != true }
        return lacks + listOfNotNull(reserve?.let { "$FACT word.${LayerTerm.RESERVE.table}" to "$it is no number of bytes that the packer can keep free" })
    }

    private fun versions(plan: LayerPlan, code: VersionCode?) = if (code == null) emptyList() else
        codes(plan).filter { it.inside(marked) != code.inside(marked) }.map { "$FACT ${LayerFact.RECIPE.key}" to "the texts of ${plan.recipe} count the version by the rule $it, and the model has $code" }

    /** A check that looks for the release name in another file than the recipe writes refuses every image, and only when there is one. */
    private fun releases(plan: LayerPlan): List<Pair<String, String>> {
        val written = release(plan)
        return plan.rows.filter { text(it)?.looks == true }.map { it to release(it, plan) }.filter { (_, places) -> places.isNotEmpty() && places != written }.map { (row, places) ->
            row.where to "${row.inputs.first().file} looks for ${LayerPlaces.VERSION} in ${places.sorted().joinToString(" ")}, and the recipe writes it into ${written.sorted().joinToString(" ").ifEmpty { "no file" }}"
        }
    }

    /** Whoever takes a question out of a recipe writes a new plan too, and the review can miss that one line is gone. The table says the same a second time. */
    private fun duties(plan: LayerPlan): List<Pair<String, String>> {
        val asked = plan.rows.filter { it.operation == LayerOperation.CHECK }.groupBy { it.editor!! }
        val wanted = plan.duties.groupBy { it.question }
        return wanted.map { (question, rows) -> Triple(question, rows, asked[question].orEmpty().size) }.filter { (_, rows, found) -> rows.sumOf { it.times } != found }
            .map { (question, rows, found) -> "${LayerTables.DUTIES} line ${rows.first().line}" to "the recipe ${plan.recipe} has to ask $question ${rows.sumOf { it.times }} times, and it does so $found times" } +
            (asked - wanted.keys).map { (question, rows) -> rows.first().where to "asks $question, and ${LayerTables.DUTIES} does not know it of the recipe ${plan.recipe} for this model" }
    }

    /** What the first input of a row is read as, null if the row has none that is a text with words. */
    fun text(row: LayerRow): LayerText? = row.editor?.let(LayerEditors::get)?.hands?.text

    /** What the texts of a row get. The property files have one call for all of their rows. */
    fun handed(row: LayerRow, plan: LayerPlan, hands: LayerHands?): Set<LayerTerm> = hands?.all(if (hands === LayerEditors.edits) LayerEditors.named(plan.rows) else row.value).orEmpty()

    /** The rules by which the texts of a plan turn the version into the number that an installed system compares. */
    fun codes(plan: LayerPlan): Set<VersionCode> = plan.rows.flatMap { row ->
        val terms = row.editor?.let(LayerEditors::get)?.hands?.all(null).orEmpty().filter { it in LayerWords.codes }
        text(row)?.let { text -> asked(plan, plan.uses[row.inputs.first().file]?.words.orEmpty()).mapNotNull { name -> terms.firstOrNull { it.spelled(text) == name }?.let(LayerWords.codes::get) } }.orEmpty()
    }.toSet()

    /** The property files into which the recipe of a plan writes the release name. */
    fun release(plan: LayerPlan): Set<String> = plan.rows.filter { text(it)?.looks == false }.flatMap { release(it, plan) }.toSet()
    /** The ones that the text of a row speaks about. */
    private fun release(row: LayerRow, plan: LayerPlan): Set<String> = asked(plan, plan.uses[row.inputs.first().file]?.release.orEmpty()).map { if (it == LayerUses.OWN) row.path else it }.toSet()

    /** Records that say nothing and still give every term of theirs a value, and a version that a rule with marks and one without them count differently. */
    val neutral = LayerValues("neutral", "0.0.0", "200001010000", "-")
    private val marked = ReleaseVersion(1, 2, 3, Mark.BETA, 4)

    /** The names whose condition holds for the model of a plan. */
    fun asked(plan: LayerPlan, all: Map<String, String>) = all.filterValues(plan.model::holds).keys

    /** The facts about the image that can name a word, and what they can rest on beside the words of the model. */
    private fun image(model: LayerModel): Map<Pair<String, String?>, Set<LayerTerm>> {
        val named = LayerTerm.image.filter { it != LayerTerm.TAG || model.tag != null }.toSet()
        return mapOf(("epoch" to model.epoch) to setOf(LayerTerm.SECONDS), ("tag" to model.tag) to LayerTerm.open + LayerTerm.CODENAME, ("uuid" to model.uuid) to named)
    }
}

/** The questions about every single row of a [plan]: whether its texts get what they use, and whether its files are still there when its turn comes. */
private class LayerContractRows(private val plan: LayerPlan, private val paths: Set<String>?, private val editors: (String) -> LayerEditor?) {
    private val words = LayerWords(plan.model, LayerContract.neutral)
    /** What the rows so far have made or changed, and what they have taken away. */
    private val made = mutableSetOf<String>()
    private val gone = mutableSetOf<String>()

    fun problems(): List<Pair<String, String>> = plan.rows.flatMap { row -> row(row).map { row.where to it } }

    private fun row(row: LayerRow): List<String> {
        val editor = row.editor?.let(editors)
        val wrong = listOfNotNull(editor?.wrong?.invoke(row))
        val handed = try { LayerContract.handed(row, plan, editor?.hands) } catch (refusal: LayerRefused) { return wrong + refusal.where }
        return wrong + unsaid(row, editor?.hands) + texts(row, handed) + files(row).also { follow(row) }
    }

    /** The terms that an editor hands on and that have no value for this model. */
    private fun unsaid(row: LayerRow, hands: LayerHands?) = hands?.all(null).orEmpty().filter { words.value(it) == null }
        .map { if (it.origin == LayerOrigin.FACT) "the model has no word.${it.table}, which ${row.editor} hands on" else "nobody says what $it is, which ${row.editor} hands on" }

    /** What the text of a row uses and does not get. */
    private fun texts(row: LayerRow, handed: Set<LayerTerm>): List<String> {
        val text = LayerContract.text(row) ?: return emptyList()
        val name = row.inputs.first().file
        plan.unread[name]?.let { return listOf("$name: $it") }
        val uses = plan.uses[name] ?: return emptyList()
        if (uses.text != text) return listOf("reads $name as ${text.word}, and another row as ${uses.text.word}")
        fun asked(all: Map<String, String>) = LayerContract.asked(plan, all)
        val names = handed.map { it.spelled(text) }
        return asked(uses.words).filter { it !in names }.map { "$name uses the word $it, and ${row.editor} does not hand it on" } +
            asked(uses.files).map { file(row, it) }.filter { it !in row.further }.map { "$name reads the file $it, which is no input of the row" } +
            LayerTexts.known(text)?.let { known -> asked(uses.asks).filter { it !in known }.map { "$name has the operation $it, which no function knows" } }.orEmpty()
    }

    /** The name of the input that a text of the row means by [name], which can hold words too. */
    private fun file(row: LayerRow, name: String): String =
        layerFill(name) { word -> row.editor?.let(LayerEditors::get)?.hands?.value(LayerWords(plan.model, null), row.value, word) ?: "{$word}" } ?: name

    /** The files that a row reads, as the rows before it have left them. */
    private fun files(row: LayerRow): List<String> {
        val needs = LayerContract.needs(row, plan)
        return needs.base.filter { it in made || taken(it) }.map { "needs $it as the base has it, and an earlier row changes it" } + needs.tree.filter(::taken).map { "needs $it, which an earlier row takes away" } +
            if (paths == null) emptyList() else (needs.base + (needs.tree - made)).filter { it !in paths }.map { "needs $it, which the base does not have" }
    }
    private fun taken(path: String) = gone.any { path == it || path.startsWith("$it/") }

    private fun follow(row: LayerRow) {
        val path = row.path
        if (row.operation == LayerOperation.REMOVE) {
            if (row.inputs.isEmpty()) { gone += path; made.removeAll { it == path || it.startsWith("$path/") } }
        } else if (row.operation.changes) { made += path; gone -= path }
    }
}
