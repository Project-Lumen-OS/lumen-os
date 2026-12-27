// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.Profile
import org.lumen.imageplan.packinputs.PackBase
import org.lumen.imageplan.packinputs.PackInputsRefused
import org.lumen.imageplan.packinputs.PackReviews
import org.lumen.imageplan.systemlayer.LayerContract
import org.lumen.imageplan.systemlayer.LayerEditors
import org.lumen.imageplan.systemlayer.LayerFact
import org.lumen.imageplan.systemlayer.LayerIssue
import org.lumen.imageplan.systemlayer.LayerOperation
import org.lumen.imageplan.systemlayer.LayerOrigin
import org.lumen.imageplan.systemlayer.LayerPlaces
import org.lumen.imageplan.systemlayer.LayerPlan
import org.lumen.imageplan.systemlayer.LayerState
import org.lumen.imageplan.systemlayer.LayerTable
import org.lumen.imageplan.systemlayer.LayerTables
import org.lumen.imageplan.systemlayer.LayerTerm
import org.lumen.imageplan.systemlayer.LayerText
import org.lumen.imageplan.systemlayer.LayerTexts

private const val GUIDE = "FORMAT.md"

/**
 * What only all tables of a [module] together can answer, so nobody asks it of neutral ones but the test of this function: that every recipe writes the name of the release once, that the records and the reviews are
 * about something, and that whatever the code knows is used in some table and named in the guide. [plans] has the sound plan of each of the [models], because a lost row uses nothing.
 */
internal fun matrixModule(module: Path, models: List<Profile>, plans: Collection<LayerPlan>, report: MatrixReport) {
    val layer = module.resolve("layer")
    val tables = LayerTables.load(layer)
    fun say(issue: Enum<*>, table: String, what: String, model: String? = null) = report.add(MatrixProblem(issue, model, null, table, null, what))

    // Where a check looks for the release name is a question of the contract. Every recipe writes it, and into one file, and has one rule for its number.
    for (plan in plans) for ((what, found) in listOf(LayerPlaces.VERSION to LayerContract.release(plan), "the number of the version" to LayerContract.codes(plan)))
        if (found.size != 1) say(MatrixIssue.FACT, "layer/recipes/${plan.recipe}.tsv", "an image has $what once, and this recipe has it in $found", plan.model.id)

    // The records of every base are whole.
    for (ground in tables.bases.values) try { PackBase.load(module.resolve("bases").resolve(ground.name).toRealPath(), ground) }
        catch (refused: Exception) { report.add(refused, null, "bases/${ground.name}" to null) }

    // A review of a model that is no longer built, and the ones that nobody has looked at. Those are no fault: a checking build says it, and a release is refused.
    val built = models.map { it.id }.toSet()
    try { PackReviews.load(module).models.let { reviewed ->
        for (model in (reviewed - built).sorted()) say(MatrixIssue.NOT_DECLARED, PackReviews.TABLE, "$model is no model that gets an image")
        if ((built - reviewed).isNotEmpty()) println("MATRIX CHECK nobody has reviewed ${(built - reviewed).size} models, so no release can be made of them: ${(built - reviewed).sorted().joinToString(" ")}")
    } } catch (refused: PackInputsRefused) { report.add(refused, null, PackReviews.TABLE to null) }

    /** Each of [known] that nobody has [used]. The tables themselves refuse what nobody knows, but for the operations of a text. */
    fun idle(table: String, what: String, known: Collection<String>, used: Collection<String>) = (known.toSet() - used.toSet()).sorted().forEach { say(LayerIssue.UNUSED, table, "$what $it, which no model needs") }
    val rows = plans.flatMap { it.rows }
    idle("layer/recipes", "an editor", LayerEditors.every.map { it.word }, rows.mapNotNull { it.editor })
    val (facts, others) = LayerTerm.entries.partition { it.origin == LayerOrigin.FACT }
    idle("LayerTerm.kt", "a word", facts.map { it.table!! }, tables.models.values.flatMap { it.words.keys })
    // Only the UUID of an image names the base.
    idle("layer/recipes", "a word", others.map { it.name } - LayerTerm.BASE_SHA256.name, plans.flatMap { plan -> plan.rows.flatMap { LayerContract.needs(it, plan).terms } }.map { it.name })
    for (kind in LayerText.entries) LayerTexts.known(kind)?.let { known ->
        val asked = plans.flatMap { it.uses.values }.filter { it.text == kind }.flatMap { it.asks.keys }.toSet()
        idle("layer/recipes", "an operation of ${kind.word}", known, asked)
        for (other in asked - known) say(LayerIssue.CONTRACT, "layer/recipes", "an operation of ${kind.word} $other, which no function knows")
    }
    val written = tables.files().filter { it.startsWith("recipes/") || it.startsWith("parts/") }.flatMap { file -> Files.readAllLines(layer.resolve(file)).map { it.split('\t') }.dropWhile { it != LayerTables.header }.drop(1).map { it[1] } }
    idle("layer/recipes", "an operation", LayerOperation.entries.map { it.word } + LayerTable.INCLUDE + LayerTable.FOLDER, written)

    // The guide names everything that a person can write into a table.
    val guide = Files.readString(layer.resolve(GUIDE))
    for (name in (LayerOperation.entries.map { it.word } + LayerTable.INCLUDE + LayerTable.FOLDER + LayerState.entries.map { it.word } + LayerText.entries.map { it.word } + LayerFact.entries.map { it.key }).distinct())
        if ("`$name`" !in guide) say(LayerIssue.UNUSED, "layer/$GUIDE", "the guide does not name `$name`")
}
