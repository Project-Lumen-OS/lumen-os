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

    companion object {
        const val FOLDER = "folder"
        const val INCLUDE = "include"
    }
}

/** The tables in layer/ of the module. Which rows a model has and what their words mean is worked out here, and nowhere else. */
internal class LayerTables private constructor(private val directory: Path, /** What the rows can name. */ val files: LayerFiles, private val all: List<Model>, val bases: Map<String, LayerGround>, private val refused: ((String, LayerRefused) -> Unit)?) {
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
    val signers: List<LayerSigner> = directory.resolve(SIGNING).takeIf { Files.exists(it) }?.let(::signers).orEmpty()

    /** What becomes of the signatures in the images of [recipe]. Empty if nobody has said it, and then no image of it can be signed. */
    fun signers(recipe: String): List<LayerSigner> = signers.filter { it.recipe == recipe }

    val duties: List<LayerDuty> = duties(directory.resolve(DUTIES))
    val left: List<LayerLeft> = left(directory.resolve(LEFT))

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
                } else if (line.folder) names(table, line, model).mapTo(rows) { row(table, line.file(it), model) }
                else rows += row(table, line, model)
            }
        }
        walk("recipes", model.recipe, emptyList())
        val merged = merged(rows)
        val used = merged.mapNotNull { it.attributes?.label }.map(LayerPlan::type).toSet()
        return LayerPlan(model, types intersect used, tables, merged, LayerReadings(merged, files), duties.filter { it.recipe == model.recipe && model.holds(it.condition) }, left.filter { it.recipe == model.recipe && model.holds(it.condition) }).also(::consistent)
    }

    /** The files that a row about a whole folder stands for. */
    private fun names(table: LayerTable, line: LayerTable.Line, model: LayerModel): List<String> {
        val folder = model.expand(line["source"], "${table.at} line ${line.line} source")
        return files.names(folder).filter { !line.has("value") || Pattern(line["value"]).means(it) }.ifEmpty { throw LayerRefused(INPUT_UNKNOWN, "${table.at} line ${line.line}: no file ${line["value"]} in $folder") }
    }

    /** One row with every word of the [model] in it. */
    private fun row(table: LayerTable, line: LayerTable.Line, model: LayerModel): LayerRow {
        val at = "${table.at} line ${line.line}"
        fun cell(column: String) = model.expand(line[column], "$at $column")
        fun refuse(column: String): Nothing = throw LayerRefused(VALUE, "$at $column")
        val operation = line.operation!!
        val editor = if (operation.edits) LayerEditors[line["by"]] else null
        fun place(path: String): String {
            // Only a directory can be one beside the system directory, with "/" in front of its name, and only a question about nothing or about lines can be about many files.
            val direct = if (operation == LayerOperation.DIRECTORY && path.lastIndexOf('/') == 0) path.drop(1) else path
            if (!LayerPlan.direct(direct) || '*' in path && operation != LayerOperation.ABSENT && operation != LayerOperation.NO_LINE) refuse("path")
            return path
        }
        fun sources() = cell("source").split(',').map { file ->
            if (!LayerPlan.direct(file)) refuse("source")
            if (!files.knows(file)) throw LayerRefused(INPUT_UNKNOWN, "$at source $file")
            LayerInput(file)
        }
        fun attributes(): ImageAttributes {
            fun id(column: String) = line[column].toIntOrNull()?.takeIf { it >= 0 && "$it" == line[column] } ?: refuse(column)
            val mode = if (line["mode"] == LayerModel.SCRIPT) model.script else line["mode"]
            if (!mode(mode)) refuse("mode")
            return ImageAttributes(mode, id("uid"), id("gid"), if (line.has("label")) cell("label").also { if (!LayerPlan.label.matches(it)) refuse("label") } else null)
        }
        val inputs = if (line.has("source")) sources() else emptyList()
        if (inputs.size !in (editor?.sources ?: 0..1)) refuse("source")
        // A word that names an input stands for the name of that file, as in the texts.
        val value = if (line.has("value")) text(line["value"], "$at value").let { model.expand(it, "$at value") { word -> if (files.knows(word)) LayerInput(word).name else word } } else null
        return LayerRow(table.name, line.line, operation, editor?.word, if (operation.changes || editor != null) LayerMoment.NOW else LayerMoment.entries.single { it.word == line["by"] }, if (line["path"] == ".") "." else place(cell("path")), inputs, value,
            line["by"] == LayerPlan.OVER, if (line.has("mode")) attributes() else null)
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

    /** What the rows of a plan say about each other. */
    private fun consistent(plan: LayerPlan) {
        layerNeed(plan.rows.isNotEmpty(), ROWS, "${plan.recipe}.tsv")
        for ((name, same) in plan.rows.flatMap { it.inputs }.distinct().groupBy { it.name }) layerNeed(same.size == 1, INPUT_DIFFERENT, "${plan.recipe}.tsv $name")
        requireOnce(plan.rows)
        requireProperties(plan.rows)
        requireOrder(plan.rows)
    }

    private fun requireOnce(rows: List<LayerRow>) {
        val seen = mutableSetOf<List<Any?>>()
        val placed = mutableSetOf<String>()
        var changes = 0
        for (row in rows) {
            // Two files can come to the end of one, and the same file twice is a mistake.
            val more = if (row.editor?.let(LayerEditors::get)?.many == true || row.operation == LayerOperation.APPEND || row.path == "." || !row.operation.changes) row.inputs else null
            // A question about a tree that nothing has changed has its answer already, so a second row for it is a mistake.
            layerNeed(seen.add(listOf(row.operation, row.editor, row.moment, row.path, more, row.value, row.over, if (row.operation == LayerOperation.CHECK) changes else null)), DUPLICATE, row.where)
            if (row.operation.changes) changes++
            // Two rows that place something in one path would hide one of them, so the second one has to say that it does.
            if (row.attributes != null) layerNeed(placed.add(row.path) != row.over, DUPLICATE, row.where)
        }
    }

    /** One call writes both property files, so its inputs stand together: the edits for each file, the model, the vendor, then the rest. */
    private fun requireProperties(rows: List<LayerRow>) {
        val props = rows.filter { it.editor in LayerEditors.props }
        if (props.isEmpty()) return
        val (edits, model, vendor) = LayerEditors.props
        val kinds = props.map { it.editor!! }
        val wanted = listOf(edits, edits) + listOfNotNull(model.takeIf { it in kinds }, vendor) + kinds.filter { it in LayerEditors.props.drop(3) }.sortedBy(LayerEditors.props::indexOf)
        val start = rows.indexOf(props.first())
        val together = rows.subList(start, start + props.size) == props
        val twoFiles = props[0].inputs == props.getOrNull(1)?.inputs && props.drop(1).map { it.path }.distinct().size == 1
        layerNeed(kinds == wanted && together && twoFiles, EDITS, props.first().where)
    }

    /** The list of the privileged apps rests on every list before it, and a question about the finished tree on every change. */
    private fun requireOrder(rows: List<LayerRow>) {
        for ((index, row) in rows.withIndex()) {
            val behind = rows.subList(index + 1, rows.size)
            if (row.editor == LayerEditors.PRIV_APPS) layerNeed(behind.all { it.moment != LayerMoment.NOW || it.operation == LayerOperation.CHECK }, EDITS, row.where)
            if (row.moment == LayerMoment.FINAL) layerNeed(behind.none { it.operation.changes }, EDITS, row.where)
        }
        for ((word, own) in rows.filter { it.editor != null }.groupBy { it.editor!! }) if (!LayerEditors[word]!!.many) own.getOrNull(1)?.let { throw LayerRefused(EDITS, it.where) }
    }

    /** Every file in layer/, by its path there. */
    fun files(): Set<String> = Files.walk(directory).use { all -> all.filter { !Files.isDirectory(it) }.map { directory.relativize(it).toString() }.sorted().toList().toSet() }

    /** What no plan asks, see [LayerAudit]. Gives the paths of the tables below layer/. */
    fun audit(): Set<String> = LayerAudit(this).ask()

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
        private fun mode(text: String) = text.length == 4 && text.startsWith('0') && text.all { it in '0'..'7' }

        /**
         * [files] are those of the checkout around [directory], unless somebody brings the made and the fetched ones too, or has only a copy of the tables. The models are those of that checkout. If all of
         * them are asked for, the first one that is wrong ends it, unless [refused] hears of it. Then it is left out, and the others go on.
         */
        fun load(directory: Path, files: LayerFiles = LayerFiles.around(directory), all: List<Model> = files.models(), refused: ((String, LayerRefused) -> Unit)? = null): LayerTables {
            return LayerTables(directory, files, all, bases(directory.resolve("bases.tsv")), refused)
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

        /** The rows of a table that has nothing in front of its header, each with its line. */
        private fun rows(file: Path, kind: String, vararg header: String): List<Pair<Int, List<String>>> {
            val (head, rows, at) = head(file, kind, header.toList())
            layerNeed(head.isEmpty(), HEAD, "$at line 2")
            return rows.mapIndexed { index, cells -> index + FIRST to cells }
        }
        private const val FIRST = 3

        /** Two bases may share the product, but never the image or the sources: nothing else would notice that they were mixed up. */
        private fun bases(file: Path): Map<String, LayerGround> {
            val at = "${file.fileName}"
            val lines = rows(file, "layer-bases", "base", "image", "source", "product", "published", "abi", "uffd")
            for ((line, cells) in lines) layerNeed(cells.size == 7 && LayerFact.BASE.shape.matches(cells[0]) && cells.subList(1, 3).all(LayerPlan.sha::matches) && product.matches(cells[3]) && (cells[4] == "-" || LayerPlan.sha.matches(cells[4])) &&
                Target.entries.any { it.system == cells[5] } && cells[6] in setOf("yes", "no"), VALUE, "$at line $line")
            val rows = lines.map { it.second }
            for ((column, name) in listOf("base", "image", "source").withIndex()) layerNeed(rows.distinctBy { it[column] }.size == rows.size, DUPLICATE, "$at has a $name twice")
            return rows.associate { cells ->
                val (name, image, source, product, published) = cells
                name to LayerGround(name, image, source, product, if (published == "-") image else published, cells[5], cells[6] == "yes")
            }
        }

        private fun signers(file: Path): List<LayerSigner> {
            return LayerSigner.rows("${file.fileName}", FIRST, rows(file, "layer-signing", *LayerSigner.header.toTypedArray()).map { it.second })
        }

        private fun duties(file: Path): List<LayerDuty> {
            val rows = rows(file, "layer-questions", "question", "recipe", "when", "times")
            for ((line, cells) in rows) layerNeed(cells.size == 4 && LayerEditors[cells[0]]?.asks == true && LayerFact.RECIPE.shape.matches(cells[1]) && LayerModel.condition.matches(cells[2]) && number.matches(cells[3]), VALUE, "${file.fileName} line $line")
            requireOnce(file, rows) { it.take(3) }
            return rows.map { (line, cells) -> LayerDuty(line, cells[0], cells[1], cells[2], cells[3].toInt()) }
        }

        private fun left(file: Path): List<LayerLeft> {
            val rows = rows(file, "layer-left", "recipe", "when", "state", "what")
            for ((line, cells) in rows) layerNeed(cells.size == 4 && LayerFact.RECIPE.shape.matches(cells[0]) && LayerModel.condition.matches(cells[1]) && LayerState.entries.any { it.word == cells[2] } && cells[3].endsWith('.'), VALUE, "${file.fileName} line $line")
            requireOnce(file, rows) { it }
            return rows.map { (line, cells) -> LayerLeft(line, cells[0], cells[1], LayerState.entries.single { it.word == cells[2] }, cells[3]) }
        }

        private fun requireOnce(file: Path, rows: List<Pair<Int, List<String>>>, about: (List<String>) -> List<String>) {
            val seen = mutableSetOf<List<String>>()
            for ((line, cells) in rows) layerNeed(seen.add(about(cells)), DUPLICATE, "${file.fileName} line $line")
        }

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

        /** The form of a row, for every model alike: which cells its operation or its editor needs. What its words mean comes later. */
        private fun line(at: String, line: Int, cells: List<String>): LayerTable.Line {
            layerNeed(cells.size == header.size, CELLS, "$at line $line")
            val row = header.zip(cells).toMap()
            fun cell(column: String) = row.getValue(column)
            fun need(ok: Boolean, column: String) { if (!ok) throw LayerRefused(VALUE, "$at line $line $column") }
            /** Null leaves it to the row. */
            fun expect(wanted: Boolean?, vararg columns: String) { for (column in columns) need(wanted == null || (cell(column) != "-") == wanted, column) }

            need(LayerModel.condition.matches(cell("when")), "when")
            val word = cell("operation")
            if (word == LayerTable.INCLUDE) {
                expect(false, "by", "path", "value", "mode", "uid", "gid", "label")
                need(LayerPlan.name.matches(cell("source")), "source")
                return LayerTable.Line(line, cell("when"), null, row)
            }
            val operation = if (word == LayerTable.FOLDER) LayerOperation.FILE else LayerOperation.entries.singleOrNull { it.word == word }
            need(operation != null, "operation")
            val result = LayerTable.Line(line, cell("when"), operation!!, row)
            // The list that a removal can have speaks about the whole system directory.
            val listed = operation == LayerOperation.REMOVE && cell("path") == "."
            if (operation.edits) {
                val editor = LayerEditors[cell("by")]
                need(editor?.asks == (operation == LayerOperation.CHECK), "by")
                expect(true, "path")
                expect(if (0 in editor!!.sources && editor.sources.last > 0) null else editor.sources.first > 0, "source")
                expect(editor.value, "value")
                expect(editor.placed, "mode", "uid", "gid", "label")
            } else {
                need(if (operation.changes) cell("by") == "-" || operation == LayerOperation.FILE && cell("by") == LayerPlan.OVER else LayerMoment.entries.any { it.word == cell("by") }, "by")
                expect(true, "path")
                need(cell("path") != "." || listed || operation == LayerOperation.NO_NAME, "path")
                expect(operation.sourced || listed, "source")
                // The files of a folder can be some of it, by a pattern of their names.
                expect(if (result.folder) null else operation.valued, "value")
                expect(operation.placed, "mode", "uid", "gid")
                // A directory can get its label from another row, or keep the one that it has.
                expect(if (operation == LayerOperation.DIRECTORY) null else operation.placed, "label")
            }
            return result
        }

        /** A text with blanks at an end, or with nothing in it, stands between two quotation marks. */
        private fun text(cell: String, at: String): String = if (!cell.startsWith('"')) cell else {
            layerNeed(cell.length >= 2 && cell.endsWith('"'), VALUE, at)
            cell.substring(1, cell.length - 1)
        }
    }
}
