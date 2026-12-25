// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.Registry
import org.lumen.imageplan.digest
import org.lumen.imageplan.packinputs.PackBase
import org.lumen.imageplan.packinputs.PackInputsRefused
import org.lumen.imageplan.packinputs.PackReviews
import org.lumen.imageplan.packinputs.RestoredBases
import org.lumen.imageplan.publicFlags
import org.lumen.imageplan.systemlayer.LayerContract
import org.lumen.imageplan.systemlayer.LayerEditors
import org.lumen.imageplan.systemlayer.LayerFact
import org.lumen.imageplan.systemlayer.LayerFiles
import org.lumen.imageplan.systemlayer.LayerIssue
import org.lumen.imageplan.systemlayer.LayerOperation
import org.lumen.imageplan.systemlayer.LayerOrigin
import org.lumen.imageplan.systemlayer.LayerPlaces
import org.lumen.imageplan.systemlayer.LayerPlan
import org.lumen.imageplan.systemlayer.LayerRefused
import org.lumen.imageplan.systemlayer.LayerState
import org.lumen.imageplan.systemlayer.LayerTables
import org.lumen.imageplan.systemlayer.LayerTerm
import org.lumen.imageplan.systemlayer.LayerText
import org.lumen.imageplan.systemlayer.LayerTexts

/** The recipe of the Play 6 places a file for an experiment, and no image has one. */
private const val EXPERIMENT = "install"
private const val MODELS = "models.tsv"
private const val GUIDE = "FORMAT.md"

/**
 * What only all tables of a [module] together can answer, so nobody asks it of neutral ones but the test of this function: that they agree with the [registry], the flags of the public images and
 * the restored bases, that no model can take over what another one is called, and that whatever the code knows is used in some table and named in the guide. [plans] has the sound plan of
 * every model, because a lost row uses nothing.
 */
internal fun matrixModule(module: Path, scratch: Path, registry: Registry, plans: Collection<LayerPlan>, report: MatrixReport) {
    val layer = module.resolve("layer")
    val tables = LayerTables.load(layer)
    fun say(issue: Enum<*>, table: String, what: String, model: String? = null, line: Int? = null) = report.add(MatrixProblem(issue, model, null, table, line, what))
    fun rows(table: String) = Files.readAllLines(layer.resolve(table)).map { it.split('\t') }

    for (plan in plans) plan.model.let { model ->
        // The switches of the apps follow from the same flags, and no table says so.
        if (model.flags !in registry.publicFlags(model.id)) rows(MODELS).let { all ->
            val line = all.indexOfFirst { it[0] == model.id && it[1] == LayerFact.FLAG.key }.takeIf { it >= 0 } ?: all.indexOfFirst { it[0] == model.id }
            say(MatrixIssue.FACT, "layer/$MODELS", "${model.flags.sorted().joinToString(" ")} are not the flags of its public image, or of one with this recipe", model.id, line + 1)
        }
        // Where a check looks for the release name is a question of the contract. Every recipe writes it, and into one file, and has one rule for its number.
        for ((what, found) in listOf(LayerPlaces.VERSION to LayerContract.release(plan), "the number of the version" to LayerContract.codes(plan)))
            if (found.size != 1) say(MatrixIssue.FACT, "layer/recipes/${plan.recipe}.tsv", "an image has $what once, and this recipe has it in $found", model.id)
    }

    // A new model with nothing of its own has to be refused, whatever family it is from. An image with ext4 has its name from the recipe.
    val sister = MatrixCopy.of(layer, scratch.resolve("sister")).directory
    val text = Files.readString(sister.resolve(MODELS))
    for (model in tables.models.values.filterNot { it.ext4 }) {
        Files.writeString(sister.resolve(MODELS), text + text.lines().filter { it.startsWith("${model.id}\t") }.joinToString("") { "g0999\t${it.substringAfter('\t')}\n" })
        val refused = try { LayerTables.load(sister, LayerFiles.around(layer)).let { null } } catch (refused: LayerRefused) { refused }
        if (refused?.issue != LayerIssue.DUPLICATE || !refused.where.endsWith(" is that of ${model.id} too")) say(MatrixIssue.FACT, "layer/$MODELS", "a new model with the words of this one would be taken for it: ${refused?.message ?: "nobody refuses it"}", model.id)
    }

    // The records of every base are whole, and the ones of a restored base are what its decision accepts.
    for (ground in tables.bases.values) try { PackBase.load(module.resolve("bases").resolve(ground.name).toRealPath(), ground).let(RestoredBases.load(module)::require) }
        catch (refused: Exception) { report.add(refused, null, null, "bases/${ground.name}" to null) }

    // A decision accepts a restored base for the image and the sources that the models of this base name.
    for ((name, row) in RestoredBases.load(module).names) tables.models.values.map { it.base }.filter { it.name == name }.let { own ->
        if (own.isEmpty()) say(MatrixIssue.NOT_DECLARED, RESTORED, "no model has the base $name")
        else if (own.any { it.image != row.imageSha256 || it.source != row.sourceId }) say(MatrixIssue.FACT, RESTORED, "$name is another base than the one in layer/bases.tsv")
    }

    // A review of a pair that is no longer built, and the ones that nobody has looked at. Those are no fault: a checking build says it, and a release is refused.
    val pairs = registry.planned().map { it.pair }.toSet()
    try { PackReviews.load(module).pairs.let { reviewed ->
        for (pair in (reviewed - pairs).sorted()) say(MatrixIssue.NOT_DECLARED, PackReviews.TABLE, "$pair is no pair of the registry that is built")
        if ((pairs - reviewed).isNotEmpty()) println("MATRIX CHECK nobody has reviewed ${(pairs - reviewed).size} pairs, so no release can be made of them: ${(pairs - reviewed).sorted().joinToString(" ")}")
    } } catch (refused: PackInputsRefused) { report.add(refused, null, null, PackReviews.TABLE to null) }

    /** Each of [known] that nobody has [used]. The tables themselves refuse what nobody knows, but for the operations of a text. */
    fun idle(table: String, what: String, known: Collection<String>, used: Collection<String>) = (known.toSet() - used.toSet()).sorted().forEach { say(LayerIssue.UNUSED, table, "$what $it, which no model needs") }
    val rows = plans.flatMap { it.rows }
    idle("layer/recipes", "an editor", LayerEditors.every.map { it.word }, rows.mapNotNull { it.editor })
    val (facts, others) = LayerTerm.entries.partition { it.origin == LayerOrigin.FACT }
    idle("layer/$MODELS", "a word", facts.map { it.table!! }, tables.models.values.flatMap { it.words.keys })
    // Only the UUID of an image names the base.
    idle("layer/recipes", "a word", others.map { it.name } - LayerTerm.BASE_SHA256.name, plans.flatMap { plan -> plan.rows.flatMap { LayerContract.needs(it, plan).terms } }.map { it.name })
    for (kind in LayerText.entries) LayerTexts.known(kind)?.let { known ->
        val asked = plans.flatMap { it.uses.values }.filter { it.text == kind }.flatMap { it.asks.keys }.toSet()
        idle("layer/recipes", "an operation of ${kind.word}", known, asked)
        for (other in asked - known - if (kind == LayerText.BLOCK) setOf(EXPERIMENT) else emptySet()) say(LayerIssue.CONTRACT, "layer/recipes", "an operation of ${kind.word} $other, which no function knows")
    }
    // No recipe has asked yet whether something is a directory.
    val written = tables.files().filter { it.startsWith("recipes/") || it.startsWith("parts/") }.flatMap { file -> rows(file).dropWhile { it != LayerTables.header }.drop(1).map { it[1] } }
    idle("layer/recipes", "an operation", LayerOperation.entries.map { it.word } - LayerOperation.IS_DIRECTORY.word + "include", written)

    // The guide names everything that a person can write into a table.
    val guide = Files.readString(layer.resolve(GUIDE))
    for (name in (LayerOperation.entries.map { it.word } + LayerState.entries.map { it.word } + LayerText.entries.map { it.word } + LayerFact.entries.map { it.key }).distinct())
        if ("`$name`" !in guide) say(LayerIssue.UNUSED, "layer/$GUIDE", "the guide does not name `$name`")
}

private const val RESTORED = "restored-bases.tsv"
private val word = Regex("[a-z]+")
