// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.Target
import org.lumen.imageplan.appsource.Pattern
import org.lumen.imageplan.systemlayer.LayerIssue.*
import org.lumen.models.Model

/** One table of rows as it is written: [name] is recipes/<name>.tsv or parts/<name>.tsv. */
internal class LayerTable(val name: String, val types: Set<String>, val rows: List<Line>) {
    /** Its file, as a refusal names it. */ val at = name.substringAfterLast('/')
    /** [operation] is null for a row that includes a part. */
    class Line(val line: Int, val condition: String, val operation: LayerOperation?, val cells: Map<String, String>) {
        operator fun get(column: String) = cells.getValue(column)
        fun has(column: String) = get(column) != "-"
        /** Whether it stands for the files of a folder. In the plan each of them has a row of its own. */
        val folder get() = get("operation") == FOLDER
        /** The row of the file [name] in that folder. */
        fun file(name: String) = Line(line, condition, operation, cells + mapOf("operation" to LayerOperation.FILE.word, "path" to "${get("path")}/$name", "source" to "${get("source")}/$name", "value" to "-"))
    }

    companion object { const val FOLDER = "folder" }
}

/** The tables in layer/ of the module. Which rows a model has and what their words mean is worked out here, and nowhere else. */
internal class LayerTables private constructor(private val directory: Path, /** What the rows can name. */ private val files: LayerFiles, private val all: List<Model>, val bases: Map<String, LayerGround>, private val refused: ((String, LayerRefused) -> Unit)?) {
    /** All of them, for a question about the whole of the tables. What one image needs is asked of its own [model]. */
    val models: Map<String, LayerModel> by lazy { together(all, bases, refused) }
    /** The recipe of every model. */
    val recipes: Map<String, String> = all.mapNotNull { model -> model.image(LayerFact.RECIPE.key)?.let { model.id to it } }.toMap()
    private val tables = mutableMapOf<String, LayerTable>()

    /** recipes/<name>.tsv or parts/<name>.tsv. */
    fun table(kind: String, name: String): LayerTable = tables.getOrPut("$kind/$name") {
        layerNeed(LayerPlan.name.matches(name), VALUE, "name of a table")
        read("$kind/$name.tsv", directory.resolve("$kind/$name.tsv"))
    }

    /** One model, whatever is wrong with the others. */
    fun model(id: String): LayerModel = LayerModel.of(all.singleOrNull { it.id == id } ?: throw LayerRefused(MODEL, "no model $id has a layer"), bases)

    /** The packages of the bases that no release may have as they are. */
    private val signers: List<LayerSigner> = directory.resolve(SIGNING).takeIf { Files.exists(it) }?.let(::signers).orEmpty()

    /** What becomes of the signatures in the images of [recipe]. Empty if nobody has said it, and then no image of it can be signed. */
    fun signers(recipe: String): List<LayerSigner> = signers.filter { it.recipe == recipe }

    private val duties: List<LayerDuty> = duties(directory.resolve(DUTIES))
    private val left: List<LayerLeft> = left(directory.resolve(LEFT))

    /** The plan of a model, if it is the one that somebody reviewed. */
    fun plan(model: String): LayerPlan = resolve(model).also(::requireReviewed)

    /** The same rows on the base of somebody who builds for himself: [own] puts it into the model, and only after the reviewed plan was the one of the tables. */
    fun plan(model: String, own: (LayerModel) -> LayerModel): LayerPlan = plan(model).let { resolve(model, own(it.model)) }

    /**
     * Holds a plan against its file in plans/, which is the review of it: a row that is lost, new or another one shows there as a line of the commit. The first line that differs is named
     * as both have it, so that a person sees what a change of the tables did before he copies the file that layerReport writes.
     */
    private fun requireReviewed(plan: LayerPlan) {
        val at = planFile(plan.model.id)
        layerNeed(Files.exists(directory.resolve(at), NOFOLLOW_LINKS), REVIEWED, "$at: nobody has reviewed this plan. $WRITER")
        val (found, reviewed) = plan.text.removeSuffix("\n").split('\n') to layerCells(directory.resolve(at), at).map { it.joinToString("\t") }
        val line = (0 until maxOf(found.size, reviewed.size)).firstOrNull { found.getOrNull(it) != reviewed.getOrNull(it) } ?: return
        fun said(all: List<String>) = all.getOrNull(line)?.let { "\"${it.replace('\t', ' ')}\"" } ?: "no such line"
        throw LayerRefused(REVIEWED, "$at line ${line + 1}: the tables give ${said(found)}, and the file has ${said(reviewed)}. $WRITER")
    }

    /** Without the review. Only for a report about the tables themselves and for [plan]. */
    fun resolve(id: String, model: LayerModel = model(id)): LayerPlan {
        val tables = mutableListOf<String>()
        val types = mutableSetOf<String>()
        val rows = mutableListOf<LayerRow>()
        fun walk(kind: String, name: String, above: List<String>) {
            val table = table(kind, name)
            layerNeed(table.name !in tables, INCLUDE, "${table.at} is included twice")
            tables += table.name
            types += table.types
            for (line in table.rows) if (model.holds(line.condition)) {
                if (line.operation == null) {
                    val part = line["source"]
                    layerNeed(part !in above, INCLUDE, "${table.at} line ${line.line}")
                    walk("parts", part, above + part)
                } else if (line.folder) {
                    val folder = model.expand(line["source"], "${table.at} line ${line.line} source")
                    val names = files.names(folder).filter { !line.has("value") || Pattern(line["value"]).means(it) }
                    layerNeed(names.isNotEmpty(), INPUT_UNKNOWN, "${table.at} line ${line.line}: no file ${line["value"]} in $folder")
                    for (name in names) rows += row(table, line.file(name), model)
                } else rows += row(table, line, model)
            }
        }
        walk("recipes", model.recipe, emptyList())
        val merged = merged(rows)
        val used = merged.mapNotNull { it.attributes?.label }.map(LayerPlan::type).toSet()
        return LayerPlan(model, types intersect used, tables, merged, LayerReadings(merged, files), duties.filter { it.recipe == model.recipe && model.holds(it.condition) }, left.filter { it.recipe == model.recipe && model.holds(it.condition) }).also(::consistent)
    }

    private fun row(table: LayerTable, line: LayerTable.Line, model: LayerModel): LayerRow {
        val at = "${table.at} line ${line.line}"
        fun cell(column: String) = model.expand(line[column], "$at $column")
        fun refuse(column: String): Nothing = throw LayerRefused(VALUE, "$at $column")
        val operation = line.operation!!
        val place = if (line["path"] == ".") "." else cell("path").also {
            // Only a directory can be one beside the system directory, with "/" in front of its name.
            if (!LayerPlan.direct(if (operation == LayerOperation.DIRECTORY && it.lastIndexOf('/') == 0) it.drop(1) else it) || '*' in it && operation != LayerOperation.ABSENT && operation != LayerOperation.NO_LINE) refuse("path")
        }
        val sources = if (!line.has("source")) emptyList() else cell("source").split(',').map { file ->
            if (!LayerPlan.direct(file)) refuse("source")
            if (!this.files.knows(file)) throw LayerRefused(INPUT_UNKNOWN, "$at source $file")
            LayerInput(file)
        }
        val editor = if (operation == LayerOperation.EDIT || operation == LayerOperation.CHECK) LayerEditors[line["by"]] else null
        if (editor != null && sources.size !in editor.sources || editor == null && sources.size > 1) refuse("source")
        val label = if (line.has("label")) cell("label").also { if (!LayerPlan.label.matches(it)) refuse("label") } else null
        val attributes = if (!line.has("mode")) null else {
            fun id(column: String) = line[column].toIntOrNull()?.takeIf { it >= 0 && "$it" == line[column] } ?: refuse(column)
            val mode = if (line["mode"] == LayerModel.SCRIPT) model.script else line["mode"]
            if (!Regex("0[0-7]{3}").matches(mode)) refuse("mode")
            ImageAttributes(mode, id("uid"), id("gid"), label)
        }
        // A word that names an input stands for the name of that file, as in the texts.
        val value = if (line.has("value")) text(line["value"], "$at value").let { model.expand(it, "$at value") { word -> if (this.files.knows(word)) LayerInput(word).name else word } } else null
        return LayerRow(table.name, line.line, operation, editor?.word, if (operation.changes || editor != null) LayerMoment.NOW else LayerMoment.entries.single { it.word == line["by"] }, place, sources, value, line["by"] == LayerPlan.OVER, attributes)
    }

    /** A recipe and its parts can name the same directory, one of them without its label. Together they are one row, in the place of the first. */
    private fun merged(rows: List<LayerRow>): List<LayerRow> {
        val all = mutableListOf<LayerRow>()
        for (row in rows) {
            val at = if (row.operation == LayerOperation.DIRECTORY) all.indexOfFirst { it.operation == LayerOperation.DIRECTORY && it.path == row.path } else -1
            if (at < 0) { all += row; continue }
            val first = all[at]
            val before = first.attributes!!
            val label = row.attributes!!.label
            layerNeed((label == null || before.label == null || label == before.label) && row.attributes.copy(label = null) == before.copy(label = null), DUPLICATE, "${row.where}: another answer than ${first.where}")
            all[at] = first.copy(attributes = before.copy(label = before.label ?: label))
        }
        return all
    }

    private fun consistent(plan: LayerPlan) {
        val rows = plan.rows
        layerNeed(rows.isNotEmpty(), ROWS, "${plan.recipe}.tsv")
        val known = mutableMapOf<String, LayerInput>()
        for (input in rows.flatMap { it.inputs }) layerNeed(known.getOrPut(input.name) { input } == input, INPUT_DIFFERENT, "${plan.recipe}.tsv ${input.name}")
        val seen = mutableSetOf<List<Any?>>()
        val placed = mutableSetOf<String>()
        var changes = 0
        for (row in rows) {
            val editor = row.editor?.let(LayerEditors::get)
            // Two files can come to the end of one, and the same file twice is a mistake.
            val more = if (editor?.many == true || row.operation == LayerOperation.APPEND || row.path == "." || !row.operation.changes) row.inputs else null
            // A question about a tree that nothing has changed has its answer already, so a second row for it is a mistake.
            layerNeed(seen.add(listOf(row.operation, row.editor, row.moment, row.path, more, row.value, row.over, if (row.operation == LayerOperation.CHECK) changes else null)), DUPLICATE, row.where)
            if (row.operation.changes) changes++
            // Two rows that place something in one path would hide one of them, so the second one has to say that it does.
            if (row.attributes != null) layerNeed(placed.add(row.path) != row.over, DUPLICATE, row.where)
        }

        // One call writes both property files, so its inputs stand together: the edits for each file, the model, the vendor, then the rest.
        val props = rows.filter { it.editor in LayerEditors.props }
        if (props.isNotEmpty()) {
            val kinds = props.map { it.editor }
            val fixed = LayerEditors.props.take(3).let { (edits, model, vendor) -> listOf(edits, edits) + listOfNotNull(model.takeIf { it in kinds }, vendor) }
            val rest = kinds.drop(fixed.size)
            val start = rows.indexOf(props.first())
            layerNeed(kinds.take(fixed.size) == fixed && rest == LayerEditors.props.drop(3).flatMap { kind -> rest.filter { it == kind } } && rows.subList(start, start + props.size) == props && props[0].inputs == props[1].inputs && props.drop(1).map { it.path }.distinct() == listOf(props[1].path), EDITS, props.first().where)
        }
        // The list of the privileged apps rests on every list before it, and a question about the finished tree on every change.
        for ((index, row) in rows.withIndex()) {
            if (row.editor == LayerEditors.PRIV_APPS) layerNeed(rows.drop(index + 1).all { it.moment != LayerMoment.NOW || it.operation == LayerOperation.CHECK }, EDITS, row.where)
            if (row.moment == LayerMoment.FINAL) layerNeed(rows.drop(index + 1).none { it.operation.changes }, EDITS, row.where)
        }
        for ((word, own) in rows.filter { it.editor != null }.groupBy { it.editor!! }) if (!LayerEditors[word]!!.many) own.getOrNull(1)?.let { throw LayerRefused(EDITS, it.where) }
    }

    /** Every file in layer/, by its path there. */
    fun files(): Set<String> = Files.walk(directory).use { all -> all.filter { !Files.isDirectory(it) }.map { directory.relativize(it).toString() }.sorted().toList().toSet() }

    /**
     * What no plan asks: every file in layer/ is a known table, every table and row is used by some model, every word of a model by the
     * rows, texts or facts of some model with its recipe, and every condition asks for something that a model can have. Gives the paths of the tables below layer/.
     */
    fun audit(): Set<String> {
        val recipes = models.values.map { it.recipe }.toSortedSet()
        val parts = sortedSetOf<String>()
        val taken = mutableSetOf<LayerTable.Line>()
        val named = mutableMapOf<String, MutableSet<String>>()
        fun note(kind: String, name: String, by: List<LayerModel>) {
            val table = table(kind, name)
            for (model in by) named.getOrPut(model.id) { mutableSetOf() } += table.rows.filter { model.holds(it.condition) }.flatMap { row -> row.cells.values.flatMap(::layerNames) }
            for (line in table.rows) {
                val own = by.filter { it.holds(line.condition) }.groupBy { if (line.has("source")) it.expand(line["source"], table.at) else "" }
                if (own.isNotEmpty()) taken += line
                if (line.operation == null) for ((source, models) in own) { parts += source; note("parts", source, models) }
            }
        }
        for (recipe in recipes) note("recipes", recipe, models.values.filter { it.recipe == recipe })
        val rows = recipes.map { table("recipes", it) } + parts.map { table("parts", it) }
        for (table in rows) {
            table.rows.firstOrNull { it !in taken }?.let { throw LayerRefused(UNUSED, "${table.at} line ${it.line}: no model takes this row") }
        }
        // The list that says for each recipe what its images leave out of the base.
        for (table in rows) for (line in table.rows) if (line.operation == LayerOperation.REMOVE && line.has("source")) LayerDebloat.read(files.read(LayerInput(line["source"]))).wrong(recipes)?.let { throw LayerRefused(UNUSED, "${table.at} line ${line.line}: $it") }
        fun takes(model: LayerModel): Set<String> {
            // The packer of ext4 and the check of its image take these two, and the UUID stands there as it is.
            val image = if (model.ext4) listOf(LayerTerm.HASH_SEED.table!!, LayerTerm.RESERVE.table!!) else emptyList()
            val asked = named[model.id].orEmpty() + image + listOfNotNull(model.uuid, model.tag, model.epoch).flatMap(::layerNames)
            return generateSequence(asked.toSet()) { names -> (names + names.flatMap { layerNames(model.words[it].orEmpty()) }).takeIf { it != names } }.last()
        }
        // A family can bring a word along that one of its models leaves, but none that every model of the recipe leaves.
        for (all in models.values.groupBy { it.recipe }.values) {
            val taken = all.flatMap(::takes).toSet()
            all.flatMap { model -> (model.words.keys - taken).sorted().map { "${LayerFact.WORD}$it of ${model.id}" } }.let { idle -> layerNeed(idle.isEmpty(), UNUSED, "${idle.joinToString(", ")}: no row, text or fact of the recipe takes it") }
        }
        (bases.keys - models.values.map { it.base.name }.toSet()).firstOrNull()?.let { throw LayerRefused(UNUSED, "bases.tsv $it") }
        val wanted = setOf("FORMAT.md", "bases.tsv", DUTIES, LEFT) + models.keys.map(::planFile) + recipes.map { "recipes/$it.tsv" } + parts.map { "parts/$it.tsv" }
        val found = files()
        (found - wanted - SIGNING).minOrNull()?.let { throw LayerRefused(UNUSED, "$it is no known table") }
        (wanted - found).minOrNull()?.let { throw LayerRefused(FILE, it) }
        signers.firstOrNull { it.recipe !in recipes }?.let { throw LayerRefused(UNUSED, "$SIGNING line ${it.line}: no model has the recipe ${it.recipe}") }
        for (model in models.values) for (row in signers(model.recipe)) if (row.found != LayerSigner.MODULE) row.certificate(model.id)?.let { layerNeed(files.knows(it), FILE, "$SIGNING line ${row.line}: $it") }
        // A row about nobody, or with a flag that no model has, would say nothing, and nobody would hear of it.
        val flags = models.values.flatMap { it.flags }.toSet()
        for ((at, recipe, condition) in duties.map { Triple("$DUTIES line ${it.line}", it.recipe, it.condition) } + left.map { Triple("$LEFT line ${it.line}", it.recipe, it.condition) }) {
            layerNeed(models.values.any { it.recipe == recipe && it.holds(condition) }, UNUSED, "$at: no model takes this row")
            (layerFlags(condition) - flags).firstOrNull()?.let { throw LayerRefused(UNUSED, "$at: no model has the flag $it") }
        }
        // A flag that is written wrong switches rows off, or it does nothing at all, and nobody would hear of it.
        for (table in rows) for (line in table.rows) (layerFlags(line.condition) - flags).minOrNull()?.let { throw LayerRefused(UNUSED, "${table.at} line ${line.line}: no model has the flag $it") }
        val texts = models.keys.flatMap { resolve(it).uses.entries }.associate { it.toPair() }
        for ((file, uses) in texts) (uses.flags - flags).minOrNull()?.let { throw LayerRefused(UNUSED, "$file: no model has the flag $it") }
        return found
    }

    companion object {
        const val SIGNING = "signing.tsv"
        const val DUTIES = "questions.tsv"
        const val LEFT = "left.tsv"
        private const val WRITER = "layerReport writes the file"
        /** Where the reviewed plan of a [model] lies below layer/. */
        fun planFile(model: String) = "plans/$model.tsv"
        val header = "when operation by path source value mode uid gid label".split(' ')
        private val id = Regex("[a-z][a-z0-9_-]*")
        private val number = Regex("[1-9][0-9]{0,5}")
        private val product = Regex("[a-z][a-z0-9_]*")
        private val conditions = LayerOperation.entries.filter { !it.changes && it != LayerOperation.CHECK }.toSet()

        /**
         * [files] are those of the checkout around [directory], unless somebody brings the made and the fetched ones too, or has only a copy of the tables. The models are those of that checkout. If all of
         * them are asked for, the first one that is wrong ends it, unless [refused] hears of it. Then it is left out, and the others go on.
         */
        fun load(directory: Path, files: LayerFiles = LayerFiles.around(directory), all: List<Model> = files.models(), refused: ((String, LayerRefused) -> Unit)? = null): LayerTables {
            val bases = bases(directory.resolve("bases.tsv"))
            return LayerTables(directory, files, all, bases, refused)
        }

        /** The head of a table, line by line, as far as its header, then the other lines. */
        private fun head(file: Path, kind: String, header: List<String>): Triple<List<List<String>>, List<List<String>>, String> {
            val lines = layerCells(file)
            val at = file.fileName.toString()
            val start = lines.indexOf(header)
            layerNeed(start > 0, HEADER, "$at needs ${header.joinToString(" ")}")
            layerNeed(lines.first() == listOf(kind, LAYER_FORMAT), HEAD, "$at line 1")
            return Triple(lines.subList(1, start), lines.drop(start + 1), at)
        }

        /** Two bases may share the product, but never the image or the sources: nothing else would notice that they were mixed up. */
        private fun bases(file: Path): Map<String, LayerGround> {
            val (head, rows, at) = head(file, "layer-bases", listOf("base", "image", "source", "product", "published", "abi", "uffd"))
            layerNeed(head.isEmpty(), HEAD, "$at line 2")
            for ((index, cells) in rows.withIndex()) layerNeed(cells.size == 7 && LayerFact.BASE.shape.matches(cells[0]) && cells.subList(1, 3).all(LayerPlan.sha::matches) && product.matches(cells[3]) && (cells[4] == "-" || LayerPlan.sha.matches(cells[4])) &&
                Target.entries.any { it.system == cells[5] } && cells[6] in setOf("yes", "no"), VALUE, "$at line ${index + 3}")
            for ((column, name) in listOf("base", "image", "source").withIndex()) layerNeed(rows.distinctBy { it[column] }.size == rows.size, DUPLICATE, "$at has a $name twice")
            return rows.associate { cells ->
                val (name, image, source, product, published) = cells
                name to LayerGround(name, image, source, product, if (published == "-") image else published, cells[5], cells[6] == "yes")
            }
        }

        private fun signers(file: Path): List<LayerSigner> {
            val (head, rows, at) = head(file, "layer-signing", LayerSigner.header)
            layerNeed(head.isEmpty(), HEAD, "$at line 2")
            return LayerSigner.rows(at, 3, rows)
        }

        private fun duties(file: Path): List<LayerDuty> {
            val (head, rows, at) = head(file, "layer-questions", listOf("question", "recipe", "when", "times"))
            layerNeed(head.isEmpty(), HEAD, "$at line 2")
            for ((index, cells) in rows.withIndex()) layerNeed(cells.size == 4 && LayerEditors[cells[0]]?.asks == true && LayerFact.RECIPE.shape.matches(cells[1]) && LayerModel.condition.matches(cells[2]) && number.matches(cells[3]), VALUE, "$at line ${index + 3}")
            twice(rows.map { it.take(3) }, at)
            return rows.mapIndexed { index, (question, recipe, condition, times) -> LayerDuty(index + 3, question, recipe, condition, times.toInt()) }
        }

        private fun left(file: Path): List<LayerLeft> {
            val (head, rows, at) = head(file, "layer-left", listOf("recipe", "when", "state", "what"))
            layerNeed(head.isEmpty(), HEAD, "$at line 2")
            for ((index, cells) in rows.withIndex()) layerNeed(cells.size == 4 && LayerFact.RECIPE.shape.matches(cells[0]) && LayerModel.condition.matches(cells[1]) && LayerState.entries.any { it.word == cells[2] } && cells[3].endsWith('.'), VALUE, "$at line ${index + 3}")
            twice(rows, at)
            return rows.mapIndexed { index, (recipe, condition, state, what) -> LayerLeft(index + 3, recipe, condition, LayerState.entries.single { it.word == state }, what) }
        }

        private fun twice(rows: List<List<String>>, at: String) = rows.indices.firstOrNull { rows[it] in rows.subList(0, it) }?.let { throw LayerRefused(DUPLICATE, "$at line ${it + 3}") }

        private fun together(all: List<Model>, bases: Map<String, LayerGround>, refused: ((String, LayerRefused) -> Unit)?): Map<String, LayerModel> {
            // Two models of a family that say the same here would be taken for each other.
            val seen = mutableMapOf<Pair<String, String>, String>()
            val models = linkedMapOf<String, LayerModel>()
            for (one in all) try {
                val model = LayerModel.of(one, bases)
                val own = own(model)
                own.entries.firstNotNullOfOrNull { (key, value) -> seen[key to value]?.let { key to it } }?.let { (key, other) -> throw LayerRefused(DUPLICATE, "${one.own.file}: $key is that of $other too") }
                for ((key, value) in own) seen[key to value] = model.id
                models[model.id] = model
            } catch (wrong: LayerRefused) { if (refused == null) throw wrong else refused(one.id, wrong) }
            return models
        }

        /**
         * What no two models may share, with every word of the model filled in: [LayerTerm.ofOneModel], and what its image is called. A channel is the device that asks for updates and a variant, and another
         * variant is still the same device. The UUID of an ext4 image is the one of the recipe.
         */
        private fun own(model: LayerModel): Map<String, String> = buildMap {
            for (term in LayerTerm.ofOneModel) model.words[term.table]?.takeUnless { term == LayerTerm.OTA_CHANNEL && it == LayerTerm.NO_CHANNEL }?.let { put(LayerFact.WORD + term.table, if (term == LayerTerm.OTA_CHANNEL) it.substringBeforeLast('-') else it) }
            model.tag?.let { put(LayerFact.TAG.key, it) }
            model.uuid?.takeUnless { model.ext4 }?.let { put(LayerFact.UUID.key, it) }
        }.mapValues { (_, text) ->
            layerFill(text) { name -> if (name == LayerTerm.CODENAME.table) model.id else model.words[name] ?: model.tag?.takeIf { name == LayerFact.TAG.key } ?: "{$name}" } ?: text // MatrixCheck names a word that never ends
        }

        private fun read(name: String, file: Path): LayerTable {
            val (head, lines, at) = head(file, "layer-recipe", header)
            for ((index, cells) in head.withIndex()) layerNeed(cells.size == 2 && cells[0] == "type", HEAD, "$at line ${index + 2}")
            val types = head.map { it[1] }
            layerNeed(types.distinct().size == types.size && types.all(id::matches), HEAD, "$at type")
            val rows = lines.mapIndexed { index, cells -> line(at, head.size + index + 3, cells) }
            (types - rows.map { it["label"] }.filter(LayerPlan.label::matches).map(LayerPlan::type).toSet()).firstOrNull()?.let { throw LayerRefused(TYPE_UNUSED, "$at type $it") }
            return LayerTable(name, types.toSet(), rows)
        }

        /** The form of a row, for every model alike. What its words mean comes later. */
        private fun line(at: String, line: Int, cells: List<String>): LayerTable.Line {
            layerNeed(cells.size == header.size, CELLS, "$at line $line")
            fun cell(column: String) = cells[header.indexOf(column)]
            fun refuse(column: String): Nothing = throw LayerRefused(VALUE, "$at line $line $column")
            fun expect(wanted: Boolean?, vararg columns: String) { for (column in columns) if (wanted != null && (cell(column) != "-") != wanted) refuse(column) }

            if (!LayerModel.condition.matches(cell("when"))) refuse("when")
            val result = LayerTable.Line(line, cell("when"), when (val word = cell("operation")) { "include" -> null; LayerTable.FOLDER -> LayerOperation.FILE; else -> LayerOperation.entries.singleOrNull { it.word == word } ?: refuse("operation") }, header.zip(cells).toMap())
            val operation = result.operation ?: run {
                expect(false, "by", "path", "value", "mode", "uid", "gid", "label")
                if (!LayerPlan.name.matches(cell("source"))) refuse("source")
                return result
            }
            val editor = if (operation != LayerOperation.EDIT && operation != LayerOperation.CHECK) null else LayerEditors[cell("by")]?.takeIf { it.asks == (operation == LayerOperation.CHECK) } ?: refuse("by")
            if (editor == null && if (operation in conditions) LayerMoment.entries.none { it.word == cell("by") } else cell("by") != "-" && (operation != LayerOperation.FILE || cell("by") != LayerPlan.OVER)) refuse("by")
            expect(true, "path")
            val listed = operation == LayerOperation.REMOVE && cell("path") == "."
            if (cell("path") == "." && !listed && editor == null && operation != LayerOperation.NO_NAME) refuse("path")
            val single = operation == LayerOperation.FILE || operation == LayerOperation.APPEND || listed
            expect(if (editor == null) single else if (0 in editor.sources && editor.sources.last > 0) null else editor.sources.first > 0, "source")
            // The files of a folder can be some of it, by a pattern of their names.
            expect(if (result.folder) null else if (editor == null) operation in setOf(LayerOperation.LINK, LayerOperation.LINE, LayerOperation.LINE_START, LayerOperation.NO_LINE, LayerOperation.NO_NAME) else editor.value, "value")
            val placed = operation in setOf(LayerOperation.DIRECTORY, LayerOperation.FILE, LayerOperation.EMPTY) || editor?.placed == true
            expect(placed, "mode", "uid", "gid")
            // A directory can get its label from another row, or keep the one that it has.
            expect(if (operation == LayerOperation.DIRECTORY) null else placed, "label")
            return result
        }

        /** A text with blanks at an end, or with nothing in it, stands between two quotation marks. */
        private fun text(cell: String, at: String): String = if (!cell.startsWith('"')) cell else {
            layerNeed(cell.length >= 2 && cell.endsWith('"'), VALUE, at)
            cell.substring(1, cell.length - 1)
        }
    }
}
