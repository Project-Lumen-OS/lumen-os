// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Here
import org.lumen.imageplan.Planner
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.digest
import org.lumen.imageplan.imagepolicy.ImagePolicy
import org.lumen.imageplan.systemlayer.LayerIssue.*

// A neutral recipe with neutral inputs, a neutral base in files and every refusal on the way. No row is executed, and no file of a real base or layer is read. The real tables
// are asked by matrixCheck.

private class LayerLab(registry: Path, val scratch: Path) {
    val layout = AppLayout.resolve(Planner.unreviewed(registry), "eye000")
    var refused = 0

    fun desk(change: LayerDesk.() -> Unit = {}): LayerDesk = LayerDesk(Files.createTempDirectory(scratch, "layer-"), layout).apply(change).write()

    fun refuse(issue: LayerIssue, where: String? = null, path: String? = null, block: () -> Unit) {
        val e = runCatching(block).exceptionOrNull()
        check(e is LayerRefused && e.issue == issue && (where == null || e.where == where || e.where.startsWith("$where ") || e.where.startsWith("$where:")) && (path == null || e.relativePath == path)) {
            "expected $issue $where $path, got ${e ?: "an answer"} ${(e as? LayerRefused)?.relativePath.orEmpty()}"
        }
        check(e.relativePath == null || e.relativePath !in e.message!!) { "the path is in the text: $e" }
        refused++
    }

    fun edit(file: Path, change: (List<String>) -> List<String>) {
        val before = Files.readString(file)
        val after = change(before.removeSuffix("\n").split('\n')).joinToString("\n", postfix = "\n")
        check(after != before) { "no change" }
        Files.writeString(file, after)
    }
    fun swap(file: Path, line: Int, from: String, to: String) = edit(file) { all -> all.toMutableList().also { check(from in it[line - 1]) { "$from in ${it[line - 1]}" }; it[line - 1] = it[line - 1].replaceFirst(from, to) } }

    fun plan(desk: LayerDesk) = LayerPlan.load(desk.layer, desk.model)
    /** The first reason of the contract, which every build asks after the review. */
    fun contract(desk: LayerDesk) = LayerContract.require(plan(desk))

    /** The neutral base in files, with the packages beside it, and what the layer makes of it. */
    fun work(desk: LayerDesk, capable: Set<String> = emptySet(), stale: (Path) -> Unit = {}, tools: LayerTools = LayerDesk.Tools, policy: ImagePolicy = ImagePolicy.NONE, change: (MutableMap<String, Pair<Node, String?>>) -> Unit = {}): LayerChange {
        val below = LayerDesk.base.toMutableMap().also(change).toSortedMap()
        val nodes = linkedMapOf("" to LayerDesk.folder(), "lost+found" to LayerDesk.folder("0700"), "system" to LayerDesk.folder(), "system/app" to LayerDesk.folder()) + below.mapKeys { "system/${it.key}" }
        val tree = Files.createDirectory(desk.root.resolve("tree"))
        for ((path, entry) in nodes.toSortedMap()) if (path.isNotEmpty()) tree.resolve(path).let { if (entry.second != null) Files.writeString(it, entry.second!!) else if (entry.first.attributes.mode != "0777") Files.createDirectory(it) }
        stale(tree)
        val apps = layout.entries.associate { "system/${it.path}" to Files.writeString(desk.root.resolve("${it.app}.package"), "NOT AN APK") }
        val plan = plan(desk)
        val inputs = LayerInputs.load(LayerFiles(desk.checkout), plan)
        return LayerWork(plan, inputs, LayerDesk.values, LayerBase("system", nodes.mapValues { it.value.first }, capable, apps, tree), tools, policy).run()
    }
}

class LayerPlanTest {
    @TempDir lateinit var scratch: Path
    private val lab by lazy { LayerLab(Here.teachingTables, scratch.toRealPath()) }

    @Test fun plan(): Unit = lab.run {
        val desk = desk()
        val sound = plan(desk)
        val start = Files.readAllLines(desk.plan).indexOfFirst { it.startsWith("when\t") } + 1
        check(sound.recipe == "neutral" && sound.model.mark == "# neutral mark" && sound.types == setOf("neutral_exec") && sound.rows.size == 23 && sound.rows.first().line == start + 1 && sound.text == Files.readString(desk.plans))
        // The rows of the part stand where it is included, and the two rows about one directory are one row there.
        check(sound.rows.map { it.table }.distinct() == listOf("recipes/neutral.tsv", "parts/more.tsv") && sound.tables == listOf("recipes/neutral.tsv", "parts/more.tsv") && sound.rows[1].attributes!!.label == "u:object_r:system_file:s0")
        fun bad(issue: LayerIssue, where: String, file: (LayerDesk) -> Path = LayerDesk::plan, change: (Path) -> Unit) = desk().let { change(file(it)); it.review(); refuse(issue, where) { plan(it) } }
        fun cell(issue: LayerIssue, row: Int, column: String, vararg pairs: Pair<String, String>) { for ((from, to) in pairs) {
            val (file, line) = desk.at(row)
            bad(issue, "${file.fileName} line $line" + if (column.isEmpty()) "" else " $column", { it.at(row).first }) { swap(it, line, from, to) }
        } }
        val name = "neutral.tsv"
        for (file in listOf(LayerDesk::plan, LayerDesk::part, LayerDesk::models, LayerDesk::bases, LayerDesk::duties, LayerDesk::left, LayerDesk::plans)) {
            val reviewed = file(desk) == desk.plans
            val at = if (reviewed) LayerTables.planFile(desk.model) else file(desk).fileName.toString()
            desk().let { Files.delete(file(it)); refuse(if (reviewed) REVIEWED else FILE, at) { plan(it) } }
            desk().let { sick -> file(sick).let { Files.move(it, it.resolveSibling("elsewhere")); Files.createSymbolicLink(it, it.resolveSibling("elsewhere")) }; refuse(FILE, at) { plan(sick) } }
            desk().let { Files.write(file(it), ByteArray(0)); refuse(FILE, at) { plan(it) } }
            desk().let { sick -> file(sick).let { Files.write(it, Files.readAllBytes(it) + 0xff.toByte() + '\n'.code.toByte()) }; refuse(TEXT, at) { plan(sick) } }
            desk().let { swap(file(it), 1, "2", "1"); refuse(if (reviewed) REVIEWED else HEAD, "$at line 1") { plan(it) } }
        }
        bad(TEXT, name) { Files.writeString(it, Files.readString(it).dropLast(1)) }
        bad(TEXT, "$name line 1") { Files.writeString(it, Files.readString(it).replace("\n", "\r\n")) }
        bad(CELLS, "$name line 2") { swap(it, 2, "\t", "\t\t") }
        bad(CELLS, "$name line ${start + 2}") { edit(it) { all -> all.toMutableList().also { list -> list[start + 1] = list[start + 1].substringBeforeLast('\t') } } }
        bad(HEADER, name) { swap(it, start, "source", "input") }
        bad(HEAD, "$name line 2") { swap(it, 2, "type", "types") }
        bad(HEAD, "$name line 2") { edit(it) { all -> all.toMutableList().also { list -> list.add(1, "list\told/steps.tsv\t9") } } }
        bad(HEAD, "$name type") { swap(it, 2, "neutral_exec", "neutral:exec") }
        bad(ROWS, name) { edit(it) { all -> all.take(start).filterNot { row -> row.startsWith("type\t") } } }
        bad(TYPE_UNUSED, "$name type other") { edit(it) { all -> all.toMutableList().also { list -> list.add(2, "type\tother") } } }
        // The first removal list, a directory, a file, an empty one and an edit, each with a cell that it may not have or that is wrong.
        cell(VALUE, 0, "when", "pub" to "Pub", "pub" to "pub,", "pub" to "!", "pub" to "**")
        cell(VALUE, 0, "operation", "remove\t" to "delete\t")
        cell(VALUE, 0, "source", "remove\t-\t." to "remove\t-\tetc/stale", "old/remove.txt" to "-")
        cell(VALUE, 0, "path", "remove\t-\t." to "remove\t-\t-")
        cell(VALUE, 1, "path", "etc/neutral\t" to "-\t", "etc/neutral" to "/etc/neutral", "etc/neutral" to "etc/../neutral", "etc/neutral" to "etc/a b", "etc/neutral" to "etc/a,b", "etc/neutral" to "etc/*", "etc/neutral" to ".")
        cell(VALUE, 1, "mode", "0755" to "755", "0755" to "4755", "0755" to "-")
        cell(VALUE, 1, "uid", "\t0\t0\t" to "\t00\t0\t", "\t0\t0\t" to "\t-1\t0\t")
        desk.at(1).let { (file, line) -> bad(VALUE, "${file.fileName} line ${line + 1} label", LayerDesk::part) { swap(it, line + 1, "u:object_r:system_file:s0", "system_file") } }
        cell(VALUE, 4, "label", "u:object_r:system_file:s0" to "-")
        cell(VALUE, 4, "source", "\told/scale.rc\t" to "\t../scale.rc\t", "\told/scale.rc\t" to "\t-\t", "\told/scale.rc\t" to "\told/scale.rc,old/again.rc\t")
        cell(VALUE, 4, "value", "old/scale.rc\t-" to "old/scale.rc\ttext")
        cell(VALUE, 4, "by", "file\t-" to "file\tprops-edits", "file\t-" to "file\tfinal")
        cell(VALUE, 3, "by", "present\t-" to "present\tlater")
        cell(VALUE, 11, "by", "props-edits" to "props")
        cell(VALUE, 18, "source", "keylayout\t-" to "keylayout\told/conf.txt")
        cell(VALUE, 22, "mode", "0644\t0\t0\tu:object_r:system_file:s0" to "-\t-\t-\t-")
        // A row can name a file of the checkout, something that the build makes, or a name of inputs.lock, and nothing else.
        val (scale, at) = desk.at(4)
        fun source(name: String) = desk().also { swap(it.at(4).first, at, "old/scale.rc", name) }.review()
        bad(INPUT_UNKNOWN, "${scale.fileName} line $at source old/scale.rc", { it.place("scale.rc") }, Files::delete)
        bad(INPUT_UNKNOWN, "${scale.fileName} line $at source old/scale.rc", { it.place("scale.rc") }) { Files.delete(it); Files.createDirectory(it) }
        for (name in listOf("old/none.rc", "made/scale.rc", "made/devices/eye000/image/other.zip", "made/arm32-legacy/Neutral.apk")) refuse(INPUT_UNKNOWN, "${scale.fileName} line $at source $name") { plan(source(name)) }
        for (name in listOf("made/arm32-legacy/Neutral.odex", "made/devices/eye000/image/otacerts.zip", "made/devices/eye000/image/capabilities_prop.txt", "inputs/neutral-1")) plan(source(name))
        fun locked(names: String) = source("inputs/neutral-1").also { Files.writeString(it.checkout.resolve("inputs.lock"), "# neutral\nname\tfile\n$names\tneutral.bin\n") }
        plan(locked("neutral-1"))
        refuse(INPUT_UNKNOWN, "${scale.fileName} line $at source inputs/neutral-1") { plan(locked("neutral-2")) }
        // One name with two contents, in two rows.
        fun rows(issue: LayerIssue, row: Int, change: LayerDesk.() -> Unit) = desk(change).let { sick -> refuse(issue, sick.at(row).let { "${it.first.fileName} line ${it.second}" }) { plan(sick) } }
        desk { files["other/x50_prop_pub.txt"] = "other\n"; for (row in 11..12) replace(row, "{PROPF}", "other/x50_prop_pub.txt"); files["other/x50_model_prop.txt"] = "n\n"; replace(15, "stats_apps_prop.txt", "other/x50_model_prop.txt") }.let { refuse(INPUT_DIFFERENT, "$name x50_model_prop.txt") { plan(it) } }
        // One place for two rows. A row that only asks places nothing and may speak about the same path.
        rows(DUPLICATE, 5) { rows.add(5, rows[4]) }
        rows(DUPLICATE, 5) { rows.add(5, "again|empty|-|etc/scale.rc|-|0644|0|0|u:object_r:system_file:s0") }
        // Two files can come to the end of one, but each of them once.
        rows(DUPLICATE, 22) { rows.add(22, "append|append|-|etc/policy.cil|more.cil|-|-|-|-") }
        check(plan(desk { rows.add(22, "append|append|-|etc/policy.cil|conf.txt|-|-|-|-") }).rows.count { it.operation == LayerOperation.APPEND } == 2)
        // A file that takes the place of an earlier one says so, and only then.
        val over = "append|file|over|etc/scale.rc|again.rc|0644|0|0|u:object_r:system_file:s0"
        check(work(desk { rows.add(22, over) }).contents.getValue("system/etc/scale.rc").decodeToString() == "again\n")
        rows(DUPLICATE, 22) { rows.add(22, over.replace("over", "-")) }
        rows(DUPLICATE, 22) { rows.add(22, over.replace("etc/scale.rc", "etc/scale2.rc")) }
        rows(DUPLICATE, 23) { rows.add(22, over); rows.add(23, over) }
        cell(VALUE, 10, "by", "empty\t-" to "empty\tover")
        // Two rows make one directory only if they agree.
        for (other in listOf("0700|0|0|-", "0755|0|2000|-", "0755|0|0|u:object_r:system_lib_file:s0")) rows(DUPLICATE, 3) { rows.add(3, "conf|directory|-|etc/neutral|-|$other") }
        check(plan(desk { rows.add(3, "conf|directory|-|etc/neutral|-|0755|0|0|-") }).rows.size == 23)
        // The inputs of the property files stand together and in one order, for the two files that the first two rows name.
        rows(EDITS, 11) { rows.add(13, rows.removeAt(14)) }
        rows(EDITS, 11) { rows.removeAt(14) }
        rows(EDITS, 11) { rows.add(16, rows.removeAt(15)) }
        rows(EDITS, 11) { replace(12, "{PROPF}", "conf.txt") }
        rows(EDITS, 11) { replace(14, "product/etc/build.prop", "build.prop") }
        rows(EDITS, 11) { rows.add(15, "props|edit|props-word|product/etc/build.prop|-|-|-|-|-|NAME=neutral") }
        rows(EDITS, 22) { rows += "append|present|-|etc/policy.cil|-|-|-|-|-" }
        // The list of the privileged apps rests on every other one, so no file comes behind it.
        rows(EDITS, 22) { rows += "logger|file|-|etc/later|again.rc|0644|0|0|u:object_r:system_file:s0" }
        // The word for the mode of a script gives what the plan of the model has.
        cell(VALUE, 6, "mode", "0755" to "scripts")
        for ((labels, mode) in listOf("recipe" to "0755", "contexts" to "0644")) desk { facts += "labels" to labels; replace(6, "0755", "script") }.let { script -> check(plan(script).rows[6].attributes!!.mode == mode) { labels } }
        rows(EDITS, 17) { rows.add(17, rows[16].replace("product/etc/build.prop", "build.prop")) }
        rows(EDITS, 5) { rows[5] = "again|present|final|etc/again.rc|-|-|-|-|-" }
        check(plan(desk { files["more-props.txt"] = "x\n"; rows.add(16, rows[15].replace("stats_apps_prop.txt", "more-props.txt")) }).rows.count { it.editor == "props-more" } == 2)
        // Without a model file, with other words, and with a condition about the finished tree behind everything.
        check(plan(desk { rows.removeAt(13) }).rows.none { it.editor == "props-model" })
        check(plan(desk { rows.add(16, "props|edit|props-word|product/etc/build.prop|-|-|-|-|-|NAME={codename} {v}"); rows += "append|line|final|build.prop|-|-|-|-|-|\"  a \"" }).rows.let { it[16].value == "NAME=${desk.model} {v}" && it.last().value == "  a " })
        // A word, a model and an included list that nobody knows.
        bad(WORD, "$name line ${desk.at(11).second} source {PROPF}", LayerDesk::models) { edit(it) { all -> all.filterNot { row -> "word.PROPF" in row } } }
        bad(WORD, "$name line ${desk.at(11).second} source", LayerDesk::models) { edit(it) { all -> all.map { row -> row.replace("old/x50_prop_pub.txt", "{MPROPF}").replace("old/x50_model_prop.txt", "{PROPF}") } } }
        refuse(MODEL, "models.tsv") { LayerPlan.load(desk.layer, "g0082") }
        val include = Files.readAllLines(desk.plan).indexOfFirst { "\tinclude\t" in it } + 1
        bad(FILE, "none.tsv") { swap(it, include, "\tmore\t", "\tnone\t") }
        for (source in listOf("old/more.tsv", "../parts/more", "{MORE}", "-")) bad(VALUE, "$name line $include source") { swap(it, include, "\tmore\t", "\t$source\t") }
        bad(INCLUDE, "more.tsv is included twice") { edit(it) { all -> all.toMutableList().also { list -> list.add(include, list[include - 1]) } } }
        bad(INCLUDE, "more.tsv line", LayerDesk::part) { edit(it) { all -> all + Files.readAllLines(desk.plan)[include - 1] } }
        bad(VALUE, "$name line $include path") { swap(it, include, "include\t-\t-", "include\t-\tetc") }
    }

    @Test fun models(): Unit = lab.run {
        val desk = desk()
        /**
         * The lines of these rows. `ID|sister|OTHER` stands for every fact of the other model but those for which ID has rows here. It gets a property file of its own, one that the neutral layer has anyway.
         */
        fun whole(models: Path, rows: Array<out String>): List<String> = rows.fold(emptyList()) { made, row ->
            val cells = row.split('|')
            if (cells[1] != "sister") made + row.replace('|', '\t') else {
                val own = rows.map { it.split('|') }.filter { it[0] == cells[0] }.map { it[1] }
                val taken = (Files.readAllLines(models).drop(2) + made).map { it.split('\t') }.filter { it[0] == cells[2] && it[1] !in own && it[1] != "word.MPROPF" }.map { "${cells[0]}\t${it[1]}\t${it[2]}" }
                made + taken + if ("word.MPROPF" in own) emptyList() else listOf("${cells[0]}\tword.MPROPF\told/${if (cells[0] == "g0001") "conf.txt" else "x50_prop_pub.txt"}")
            }
        }
        fun bad(issue: LayerIssue, where: String, vararg rows: String) = desk().let { sick -> edit(sick.models) { it + whole(sick.models, rows) }; refuse(issue, where) { LayerTables.load(sick.layer) } }
        fun other(id: String, vararg rows: String) = desk().let { more -> edit(more.models) { it + whole(more.models, rows) }; LayerTables.load(more.layer).resolve(id) }
        val sound = plan(desk)
        // Every fact of a model stands in rows of its own.
        other("g0001", "g0001|sister|${desk.model}", "g0001|word.PROPF|old/conf.txt").let { plan ->
            check(plan.recipe == "neutral" && plan.model.mark == sound.model.mark && plan.flags == sound.flags && plan.text != sound.text && plan.rows.size == sound.rows.size)
            check(plan.rows.filter { it.editor == "props-edits" }.map { it.input.name } == listOf("conf.txt", "conf.txt")) { "${plan.rows.map { it.inputs }}" }
            check(plan.rows.filterNot { it.editor in LayerEditors.props } == sound.rows.filterNot { it.editor in LayerEditors.props }) { "${(plan.rows - sound.rows.toSet()).take(3)}" }
        }
        other("g0001", "g0001|sister|${desk.model}", "g0001|flag|pub").let { plan -> check(plan.flags == setOf("pub") && plan.rows.none { it.editor in LayerEditors.props } && plan.rows.size == sound.rows.size - 5) }
        for (row in listOf("g0001|like|${desk.model}", "g0001|recipes|neutral", "g0001|word.a b|c", "g0001|word.v|c", "g0001|word.codename|c", "g0001|budget|0", "g0001|uffd|maybe", "g0001|labels|none", "g0001|flag|Pub", "g0001|mark|none", "G0001|recipe|neutral"))
            bad(VALUE, "models.tsv ${row.split('|').let { if (it[0] == "G0001") it[0] else "${it[0]} ${it[1]}" }}", row)
        bad(VALUE, "models.tsv g0001 base", "g0001|recipe|neutral")
        bad(VALUE, "models.tsv g0001 base", "g0001|recipe|neutral", "g0001|base|other")
        fun ground(issue: LayerIssue, change: (List<String>) -> List<String>) = desk().let { edit(it.bases, change); refuse(issue, "bases.tsv") { LayerTables.load(it.layer) } }
        val made = "${digest("n")}\t${digest("n")}\tneutral"
        for (row in listOf("Other\t$made\t-\tarm64\tyes", "other\t${digest("n")}\t-\tneutral\t-\tarm64\tyes", "other\t$made\tnone\tarm64\tyes", "other\t$made\t-\tarm\tyes", "other\t$made\t-\tarm64\tunread", "other\t$made\t-")) ground(VALUE) { it + row }
        // The published file of a base can be another one than the recorded image. The plan and what an image is called after stay the same.
        LayerTables.load(desk().layer).bases.getValue("neutral").let { check(it.file == it.image) }
        desk { published = digest("published") }.let { other -> check(plan(other).run { text == sound.text && model.base.image == digest("image") && model.base.file == digest("published") }) }
        ground(DUPLICATE) { it + it.last() }
        bad(VALUE, "models.tsv g0001 recipe", "g0001|recipe|neutral", "g0001|recipe|neutral", "g0001|base|neutral")
        bad(VALUE, "models.tsv g0001 flag", "g0001|sister|${desk.model}", "g0001|flag|pub", "g0001|flag|pub")
        // The flags of an image for a trial.
        for (flag in listOf("stage", "image", "test")) bad(VALUE, "models.tsv g0001 flag", "g0001|sister|${desk.model}", "g0001|flag|pub", "g0001|flag|$flag")
        bad(ROWS, "models.tsv ${desk.model}", "g0001|sister|${desk.model}", "${desk.model}|uuid|x")
        bad(CELLS, "models.tsv line", "g0001|recipe")
        // Two models can share everything but their names, their key and the place of their updates.
        for (word in listOf("NAME", "MODEL", "TAGP", "PREFIX", "PCERT", "OTADEV", "ota_channel", "PRODUCT", "tag", "build_id", "INCREMENTAL", "LPROPF", "MPROPF"))
            bad(DUPLICATE, "models.tsv g0002 word.$word is that of g0001 too", "g0001|sister|${desk.model}", "g0001|word.$word|{codename}", "g0002|sister|g0001", "g0002|word.$word|g0001")
        other("g0002", "g0001|sister|${desk.model}", "g0001|word.NAME|{codename}", "g0002|sister|g0001")
        // Another variant is still a client of the updates of the same device.
        bad(DUPLICATE, "models.tsv g0002 word.ota_channel is that of g0001 too", "g0001|sister|${desk.model}", "g0001|word.ota_channel|hb-nogms", "g0002|sister|g0001", "g0002|word.ota_channel|hb-test")
        // Only the channel may be none in more than one model.
        other("g0002", "g0001|sister|${desk.model}", "g0001|word.ota_channel|none", "g0002|sister|g0001")
        bad(DUPLICATE, "models.tsv g0002 word.NAME is that of g0001 too", "g0001|sister|${desk.model}", "g0001|word.NAME|none", "g0002|sister|g0001")
        // What an image is called counts as it comes out. The UUID of an ext4 image has no word and is the one of its recipe.
        bad(DUPLICATE, "models.tsv g0002 tag is that of g0001 too", "g0001|sister|${desk.model}", "g0001|word.NAME|g0001", "g0001|tag|a-{NAME}-{v}", "g0002|sister|g0001", "g0002|word.NAME|n2", "g0002|tag|a-g0001-{v}")
        bad(DUPLICATE, "models.tsv g0002 uuid is that of g0001 too", "g0001|sister|${desk.model}", "g0001|uuid|x-{codename}:{v}", "g0002|sister|g0001", "g0002|uuid|x-g0001:{v}")
        other("g0002", "g0001|sister|${desk.model}", "g0001|uuid|00000000-0000-0000-0000-000000000001", "g0002|sister|g0001")
        // The packers and the image workflow read the same table without its other checks, and never one of another format.
        val text = Files.readString(desk.models)
        check(LayerFacts.rows(text).size == text.lines().size - 3 && LayerFacts.rows(text.lines().drop(2).joinToString("\n")) == LayerFacts.rows(text) && LayerFacts.rows("").isEmpty())
        for (first in listOf("layer-models\t3", "layer-model\t2")) check(runCatching { LayerFacts.rows(first + "\n" + text.substringAfter('\n')) }.exceptionOrNull()?.message == "BLOCKED: models.tsv has another format than 2")
        val model = other("g0001", "g0001|sister|${desk.model}", "g0001|flag|a", "g0001|flag|b", "g0001|flag|pub").model
        for ((condition, holds) in listOf("*" to true, "a" to true, "!a" to false, "c" to false, "!c" to true, "a,b" to true, "a,c" to false, "a,!c" to true, "c|b" to true, "c,a|!b" to false, "c|a,b" to true)) check(model.holds(condition) == holds) { condition }
    }

    // A change of the tables needs a second one in the plan of each model that has it, and nothing may lie in layer/ that no model uses.
    @Test fun review(): Unit = lab.run {
        val reviewed = LayerTables.planFile(layout.profile.id)
        fun changed(file: (LayerDesk) -> Path, change: (Path) -> Unit) = desk().also { change(file(it)) }
        val desk = desk()
        val (part, line) = desk.at(4)
        check(part == desk.part)
        // One cell of each kind of table, each still sound in its form.
        for ((table, from, to) in listOf(Triple(LayerDesk::part, "\t0644\t", "\t0600\t"), Triple(LayerDesk::part, "\t0644\t0\t0\t", "\t0644\t0\t2000\t"), Triple(LayerDesk::part, "system_file:s0", "system_lib_file:s0"), Triple(LayerDesk::part, "old/scale.rc", "old/again.rc")))
            changed(table) { swap(it, line, from, to) }.let { sick -> refuse(REVIEWED, "$reviewed line") { plan(sick) }; plan(sick.review()) }
        changed(LayerDesk::models) { path -> edit(path) { all -> all.map { row -> row.replace("# neutral mark", "# another mark") } } }.let { refuse(REVIEWED, "$reviewed line") { plan(it) } }
        changed(LayerDesk::bases) { swap(it, 3, digest("image"), digest("other")) }.let { refuse(REVIEWED, "$reviewed line 4") { plan(it) } }
        changed(LayerDesk::plans) { swap(it, 2, desk.model, "g0082") }.let { refuse(REVIEWED, "$reviewed line 2: the tables give \"model ${desk.model}\", and the file has \"model g0082\". layerReport writes the file") { plan(it) } }
        changed(LayerDesk::plans) { swap(it, 2, "\t", "\t\t") }.let { refuse(CELLS, "$reviewed line 2") { plan(it) } }
        // Another content of a file needs no second change anywhere. The plan has the name alone, and only the digest that an image names is another one.
        fun inputs(desk: LayerDesk) = plan(desk).let { it.text to LayerInputs.load(LayerFiles(desk.checkout), it).sha256 }
        val sound = inputs(desk)
        check(inputs(desk()) == sound)
        inputs(changed({ it.place("scale.rc") }) { Files.writeString(it, "other\n") }).let { check(it.first == sound.first && it.second != sound.second) }

        // The desk itself is sound but for the document about the format.
        fun audit(desk: LayerDesk) = LayerTables.load(desk.layer).audit()
        fun LayerDesk.described() = also { Files.writeString(it.layer.resolve("FORMAT.md"), "neutral\n") }
        refuse(FILE, "FORMAT.md") { audit(desk()) }
        fun whole(change: LayerDesk.() -> Unit = {}) = desk(change).described()
        check(audit(whole()).size == 8)
        for (path in listOf("notes.txt", "other.tsv", "recipes/other.tsv", "parts/other.tsv", "plans/g0082.tsv", "plans.tsv", "coverage/neutral.tsv", "inputs.tsv", "deep/left.tsv"))
            whole().let { desk -> desk.layer.resolve(path).let { Files.createDirectories(it.parent); Files.copy(desk.part, it) }; refuse(UNUSED, "$path is no known table") { audit(desk) } }
        whole().let { desk -> edit(desk.bases) { it + "other\t${digest("n")}\t${digest("n")}\tneutral\t-\tarm64\tyes" }; refuse(UNUSED, "bases.tsv other") { audit(desk) } }
        whole().let { Files.delete(it.plans); refuse(FILE, reviewed) { audit(it) } }
        whole().let { desk -> edit(desk.plan) { it + it.last().replace("pub", "nobody") }; refuse(UNUSED, "neutral.tsv line") { audit(desk) } }
        // A flag that no model has says nothing, also where its opposite holds for everybody. The same in a text that a row names.
        whole().let { desk -> edit(desk.plan) { it.dropLast(1) + it.last().replaceFirst("pub", "pub,!nobody") }; refuse(UNUSED, "neutral.tsv line ${Files.readAllLines(desk.plan).size}: no model has the flag nobody") { audit(desk) } }
        fun asked(condition: String) = whole { files["verify.tsv"] = "*\tabsent\ta\n$condition\tabsent\tx\n"; rows += "verify|check|image-asked|.|old/verify.tsv|-|-|-|-" }
        audit(asked("!xgimi"))
        refuse(UNUSED, "old/verify.tsv: no model has the flag nobody") { audit(asked("ota|!nobody")) }
        whole { facts += "flag" to "otaa" }.let { refuse(UNUSED, "flag otaa of models.tsv") { audit(it) } }
        whole().let { desk -> edit(desk.models) { it + sister(desk.models, desk.model, "g0082", "word.MPROPF" to "old/conf.txt") }; refuse(FILE, LayerTables.planFile("g0082")) { audit(desk) } }
    }

    // How somebody adds a file to the system: the file, its row and its line in the plan, each written by hand here. Then the image has it.
    @Test fun newRow(): Unit = lab.run {
        val label = "u:object_r:system_file:s0"
        val desk = desk()
        val (recipe, last) = desk.at(desk.row("logger"))
        edit(recipe) { all -> all.toMutableList().also { it.add(last, "pub\tfile\t-\tetc/new.conf\told/new.conf\t-\t0644\t0\t0\t$label") } }
        Files.writeString(desk.place("new.conf"), "new\n")
        val next = Files.readAllLines(desk.plans).indexOfFirst { it.startsWith("append\t-\tetc/policy.cil\t") }
        refuse(REVIEWED, "${LayerTables.planFile(desk.model)} line ${next + 1}: the tables give \"file - etc/new.conf old/new.conf - 0644 0 0 $label\", and the file has \"append - etc/policy.cil") { plan(desk) }
        edit(desk.plans) { all -> all.toMutableList().also { it.add(next, "file\t-\tetc/new.conf\told/new.conf\t-\t0644\t0\t0\t$label") } }
        contract(desk)
        val change = work(desk)
        check(change.contents.getValue("system/etc/new.conf").decodeToString() == "new\n" && change.after.keys == LayerDesk.after(layout).keys.map { "system/$it" }.toSet() + "system/etc/new.conf")
    }

    // A row can stand for the files of a folder. The plan names each of them, so one that comes into the folder is a line for the review.
    @Test fun folder(): Unit = lab.run {
        val (keys, label) = "product/usr/keylayout" to "u:object_r:system_file:s0"
        fun folder(names: String) = desk { for (name in listOf("One.kl", "Two.kl", "notes.txt")) files["old/keys/$name"] = "$name\n"; rows.add(row("logger"), "folder|folder|-|$keys|old/keys|0644|0|0|$label|$names") }
        fun placed(desk: LayerDesk) = Files.readAllLines(desk.plans).filter { "old/keys" in it }
        fun rows(vararg names: String) = names.map { "file\t-\t$keys/$it\told/keys/$it\t-\t0644\t0\t0\t$label" }
        check(placed(folder("-")) == rows("One.kl", "Two.kl", "notes.txt"))
        val desk = folder("*.kl")
        check(placed(desk) == rows("One.kl", "Two.kl"))
        check(work(desk).contents.getValue("system/$keys/Two.kl").decodeToString() == "Two.kl\n")
        Files.writeString(desk.place("old/keys/Three.kl"), "three\n")
        refuse(REVIEWED, "${LayerTables.planFile(desk.model)} line") { plan(desk) }
        contract(desk.review())
        check(placed(desk) == rows("One.kl", "Three.kl", "Two.kl"))
        refuse(INPUT_UNKNOWN, "neutral.tsv line ${desk.at(desk.row("folder")).second}: no file *.idc in old/keys") { plan(folder("*.idc")) }
    }

    // A row that is gone from the recipe is still a line of the plan, also if it was the last one.
    @Test fun lostRow(): Unit = lab.run {
        for ((tag, line) in listOf("rm" to "remove - etc/stale - - - - - -", "list" to "edit priv-apps etc/permissions/neutral-list.xml - - 0644 0 0 u:object_r:system_file:s0")) {
            val desk = desk()
            val at = Files.readAllLines(desk.plans).indexOfFirst { it.replace('\t', ' ') == line } + 1
            val (recipe, number) = desk.at(desk.row(tag))
            edit(recipe) { all -> all.filterIndexed { index, _ -> index != number - 1 } }
            val refusal = runCatching { plan(desk) }.exceptionOrNull()
            check(at > 0 && refusal is LayerRefused && refusal.issue == REVIEWED && refusal.where.startsWith("${LayerTables.planFile(desk.model)} line $at: the tables give ") && "and the file has \"$line\"." in refusal.where) { "$line: $refusal" }
            refused++
        }
    }

    // The questions that a recipe has to ask stand a second time in questions.tsv, so nobody loses one by taking it out of the recipe and out of the plan.
    @Test fun questions(): Unit = lab.run {
        val row = "append|check|roles|.|-|-|-|-|-|app/Old/Old.apk:a.b:plain"
        val file = "neutral.tsv line"
        /** A desk whose plan is the reviewed one, whatever it asks. */
        fun asking(vararg rows: String, table: List<String>) = desk { this.rows.addAll(20, rows.toList()); asked = table }
        contract(asking(row, table = listOf("roles|*|1")))
        contract(asking(row, "logger|file|-|etc/later|again.rc|0644|0|0|u:object_r:system_file:s0", row, table = listOf("roles|ota|1", "roles|pub,xgimi|1", "roles|!ota|5")))
        fun wrong(where: String, desk: LayerDesk) = runCatching { contract(desk) }.exceptionOrNull().let { check(it is LayerRefused && it.issue == CONTRACT && where in it.where) { "$where: $it" }; refused++ }
        wrong("questions.tsv line 3: the recipe neutral has to ask roles 1 times, and it does so 0 times", asking(table = listOf("roles|*|1")))
        for ((table, times) in listOf(listOf("roles|*|2") to 2, listOf("roles|ota|1", "roles|pub|1") to 2)) wrong("questions.tsv line 3: the recipe neutral has to ask roles $times times, and it does so 1 times", asking(row, table = table))
        wrong("asks roles, and questions.tsv does not know it of the recipe neutral for this model", asking(row, table = emptyList()))
        wrong("asks roles, and questions.tsv does not know it of the recipe neutral for this model", asking(row, table = listOf("roles|!ota|1")))
        // One tree gives the same answer twice, so a second row for it is one too many, whatever the table wants.
        for (times in 1..2) asking(row, row, table = listOf("roles|*|$times")).let { refuse(DUPLICATE, file) { plan(it) } }
        for (bad in listOf("roles|*|0", "roles|*|01", "roles|*|-", "roles|Ota|1", "first-start|*|1", "nobody|*|1", "roles|*|1|x")) refuse(VALUE, "questions.tsv line 3") { LayerTables.load(asking(table = listOf(bad)).layer) }
        refuse(DUPLICATE, "questions.tsv line 4") { LayerTables.load(asking(table = listOf("roles|*|1", "roles|*|2")).layer) }
        fun audit(table: List<String>) = asking(row, table = table).let { Files.writeString(it.layer.resolve("FORMAT.md"), "neutral\n"); LayerTables.load(it.layer).audit() }
        audit(listOf("roles|*|1"))
        refuse(UNUSED, "questions.tsv line 4: no model takes this row") { audit(listOf("roles|*|1", "roles|!ota|1")) }
        refuse(UNUSED, "questions.tsv line 3: no model has the flag otaa") { audit(listOf("roles|!otaa|1")) }
    }

    // What nobody does yet, one sentence for each fact. The answer about an image counts those of its model.
    @Test fun left(): Unit = lab.run {
        fun table(vararg rows: String) = desk { lacks.clear(); lacks += rows }
        plan(desk()).left.let { all -> check(all.map { it.state } == listOf(LayerState.KEY, LayerState.STOCK_DATA, LayerState.INPUT_MISSING, LayerState.OPEN) && all[1].what == "A neutral file is not compared with a device.") }
        check(plan(table("!xgimi|open|Another image.", "*|in-part|This image.")).left.single().what == "This image.")
        for (bad in listOf("*|done|A sentence.", "*|chain|A sentence.", "Ota|open|A sentence.", "*|open|no sentence", "*|open|A sentence.|x")) refuse(VALUE, "left.tsv line 3") { LayerTables.load(table(bad).layer) }
        refuse(DUPLICATE, "left.tsv line 4") { LayerTables.load(table("*|open|A sentence.", "*|open|A sentence.").layer) }
        fun audit(desk: LayerDesk) = Files.writeString(desk.layer.resolve("FORMAT.md"), "neutral\n").let { LayerTables.load(desk.layer).audit() }
        audit(desk())
        refuse(UNUSED, "left.tsv line 3: no model takes this row") { audit(table("!xgimi|open|A sentence.")) }
        refuse(UNUSED, "left.tsv line 3: no model has the flag xgimmi") { audit(table("!xgimmi|open|A sentence.")) }
        refuse(UNUSED, "left.tsv line 3: no model takes this row") { audit(desk().also { swap(it.left, 3, "neutral", "other") }) }
    }

    @Test fun inputs(): Unit = lab.run {
        val desk = desk()
        val plan = plan(desk)
        fun files(desk: LayerDesk, made: List<Path> = emptyList(), fetched: Map<String, Path> = emptyMap()) = LayerFiles(desk.checkout, made, fetched)
        val inputs = LayerInputs.load(files(desk), plan)
        check(inputs.size == 12 && inputs[plan.inputs.getValue("logger.sh")].decodeToString() == "PK old\n")
        inputs[plan.inputs.getValue("logger.sh")].fill(0)
        check(inputs[plan.inputs.getValue("logger.sh")].decodeToString() == "PK old\n") { "a reader changed an input" }
        check(inputs.files(files(desk)).let { all -> all.size == 12 && desk.place("scale.rc").toRealPath().toString() to digest("scaled\n") in all })
        // Whoever lacks files hears of all of them at once, also if they are gone only after the tables were read.
        for (name in listOf("scale.rc", "more.cil")) Files.delete(desk.place(name))
        refuse(OBJECT_MISSING, "old/more.cil: not in the checkout, old/scale.rc: not in the checkout") { LayerInputs.load(files(desk), plan) }
        /** One file, read alone. */
        fun read(files: LayerFiles, name: String) = files.read(LayerInput(name)).decodeToString()
        fun bad(issue: LayerIssue, where: String, change: (Path) -> Unit) = desk().let { change(it.place("scale.rc")); refuse(issue, where) { read(files(it), "old/scale.rc") } }
        bad(OBJECT_KIND, "old/scale.rc") { Files.move(it, it.resolveSibling("elsewhere")); Files.createSymbolicLink(it, it.resolveSibling("elsewhere")) }
        bad(OBJECT_KIND, "old/scale.rc") { Files.delete(it); Files.createDirectory(it) }
        bad(OBJECT_KIND, "old/scale.rc: 0 bytes") { Files.write(it, ByteArray(0)) }
        bad(OBJECT_KIND, "old/scale.rc: ${LayerFiles.MAX + 1} bytes") { Files.write(it, ByteArray(LayerFiles.MAX + 1)) }
        bad(OBJECT_KIND, "old/scale.rc: a link leads there") { Files.move(it.parent, it.parent.resolveSibling("elsewhere")); Files.createSymbolicLink(it.parent, it.parent.resolveSibling("elsewhere")) }
        // What the build makes has the first of its directories, and what was fetched the file that belongs to its name.
        val (one, two) = listOf("one", "two").map { name -> desk.root.resolve(name).also { Files.createDirectories(it.resolve("arm32-legacy")) } }
        Files.writeString(two.resolve("arm32-legacy/Neutral.odex"), "second\n")
        val fetched = Files.writeString(desk.root.resolve("0123"), "fetched\n")
        check(read(files(desk, listOf(one, two)), "made/arm32-legacy/Neutral.odex") == "second\n" && read(files(desk, fetched = mapOf("neutral-1" to fetched)), "inputs/neutral-1") == "fetched\n")
        Files.writeString(one.resolve("arm32-legacy/Neutral.odex"), "first\n")
        files(desk, listOf(one, two)).let { all ->
            check(read(all, "made/arm32-legacy/Neutral.odex") == "first\n")
            // One reading for whoever asks a text and whoever places it.
            Files.writeString(one.resolve("arm32-legacy/Neutral.odex"), "later\n")
            check(read(all, "made/arm32-legacy/Neutral.odex") == "first\n")
        }
        refuse(OBJECT_MISSING, "made/arm32-legacy/Other.odex: no task has made it") { read(files(desk, listOf(one)), "made/arm32-legacy/Other.odex") }
        refuse(OBJECT_MISSING, "inputs/neutral-2: not fetched, see inputs.lock") { read(files(desk, fetched = mapOf("neutral-1" to fetched)), "inputs/neutral-2") }
    }

    // The whole neutral recipe on the neutral base. The result was written by hand in LayerDesk.
    @Test fun change(): Unit = lab.run {
        val change = work(desk())
        val wanted = LayerDesk.after(layout).mapKeys { "system/${it.key}" }
        val nodes = wanted.mapValues { it.value?.first }
        check(change.after == nodes) { "${(change.after.entries - nodes.entries).take(3)} ${(nodes.entries - change.after.entries).take(3)}" }
        check(change.contents.mapValues { it.value.decodeToString() } == wanted.filterValues { it?.second != null }.mapValues { it.value!!.second }) { "${change.contents.keys}" }
        check(change.added == LayerCount(6, 2) && change.removed == LayerCount(4, 3) && change.edited == LayerCount(5, 0) && change.unchanged == 1 && change.types == setOf("neutral_exec")) {
            "${change.added} ${change.removed} ${change.edited} ${change.unchanged}"
        }
        check(change.pathsSha256 == digest(wanted.keys.sorted().joinToString("") { "$it\n" }))
        // An attribute alone is a change without a new content.
        work(desk()) { it["etc/again.rc"] = LayerDesk.file("again\n", "0600"); it["etc/neutral"] = LayerDesk.folder("0700") }.let { other ->
            check(other.unchanged == 0 && "system/etc/again.rc" in other.after && "system/etc/again.rc" !in other.contents && other.edited == LayerCount(6, 1))
        }
        // The denials come from the lists of the system partition alone, the question at the end from every partition.
        work(desk()) { it["etc/permissions/base.xml"] = LayerDesk.file("Base\ndeny a.b neutral.A\n"); it["product/etc/sysconfig/own.xml"] = LayerDesk.file("Own\ndeny c.d neutral.A\n") }.let { other ->
            check(other.contents.getValue("system/etc/permissions/neutral-list.xml").decodeToString().endsWith(" [neutral.A] {a.b=[neutral.A]}\n"))
        }
    }

    // The questions about a tree: the one at that place of the plan, the one of the base and the finished one with the packages.
    @Test fun conditions(): Unit = lab.run {
        fun ask(row: String, change: LayerDesk.() -> Unit = {}) = desk { change(); val (operation, moment, path, source, value) = row.split('|'); rows += "privileged|$operation|$moment|$path|$source|-|-|-|-|$value" }
        val home = "priv-app/LumenHome"
        for (row in listOf("line|final|etc/policy.cil|-|(more)", "line|base|etc/policy.cil|-|(base)", "line|base|etc/old.conf|-|old", "line-start|final|build.prop|-|s=", "line-start|base|product/etc/build.prop|-|p", "no-line|final|product/usr/keylayout/*.kl|-|^key +STB",
            "link|base|app/Old/lib/link|-|../Old.apk", "present|final|$home/LumenHome.apk|-|-", "present|base|etc/old.conf|-|-", "absent|final|app/Old|-|-", "absent|final|*/Old|-|-", "absent|base|etc/neutral|-|-",
            "no-name|final|.|-|*.bak", "no-name|final|etc|-|Old*")) work(ask(row))
        fun no(row: String, path: String?, issue: LayerIssue = CONDITION, change: LayerDesk.() -> Unit = {}) = ask(row, change).let { refuse(issue, "neutral.tsv line", path?.let { "system/$it" }) { work(it) } }
        no("line|final|etc/policy.cil|-|more)", "etc/policy.cil")
        no("line|base|etc/policy.cil|-|(more)", "etc/policy.cil")
        no("line-start|final|build.prop|-|p=", "build.prop")
        no("no-line|final|product/usr/keylayout/*.kl|-|POWER$", "product/usr/keylayout/Base.kl")
        no("no-line|final|product/usr/keylayout/*.idc|-|POWER", "product/usr/keylayout/*.idc")
        no("link|base|app/Old/lib/link|-|Old.apk", "app/Old/lib/link")
        no("link|final|etc/neutral/conf.txt|-|x", "etc/neutral/conf.txt")
        no("present|final|etc/old.conf|-|-", "etc/old.conf", NODE_REMOVED)
        no("present|final|etc/none|-|-", "etc/none", NODE_MISSING)
        no("present|base|etc/neutral|-|-", "etc/neutral", NODE_MISSING)
        no("absent|final|$home|-|-", home, ALREADY_THERE)
        no("absent|final|priv-app/*/LumenHome.apk|-|-", "$home/LumenHome.apk", ALREADY_THERE)
        no("no-name|final|.|-|conf*", "etc/neutral/conf.txt")
        no("no-name|final|.|-|LumenHome.apk", "$home/LumenHome.apk")
        // Before the packages are there, their places are free.
        work(desk { rows.add(20, "logger|absent|-|$home|-|-|-|-|-") })
    }

    // What an editor gives back: contents, new files, removals, and nothing that its row does not speak about.
    @Test fun editors(): Unit = lab.run {
        val label = "u:object_r:system_file:s0"
        val keys = "product/usr/keylayout"
        fun tools(editor: LayerEditor) = object : LayerTools by LayerDesk.Tools { override fun editor(word: String) = if (word == editor.word) editor else LayerEditors[word]!! }
        val attributes = LayerDesk.folder("0640", 0, 1000).first.attributes
        val hands = LayerHands(LayerText.BLOCK, setOf(LayerTerm.PROPF, LayerTerm.MPROPF))
        var lent: Path? = null
        val change = work(desk(), tools = tools(LayerEditor("power-keys", 0..0, hands = hands) { call, given ->
            // What an earlier row has changed is no file of the base any more. Whoever wants to look into it gets one of its own, as long as the rows work.
            call.archive("etc/scale.rc").let { file -> check(Files.readString(file) == "scaled\n" && call.archive("etc/scale.rc") == file); lent = file }
            check(Files.readString(call.archive("$keys/Other.kl")) == "key OTHER\n" && (runCatching { call.file("etc/scale.rc") }.exceptionOrNull() as? LayerRefused)?.issue == BASE_FILE)
            check(call.path == keys && call.files() == listOf("Base", "Extra", "Other").map { "$keys/$it.kl" } + "$keys/notes.txt" && call.node("etc/old.conf") == null && "lost+found" in call.whole && call.prefix == "system" && call.apps.size == layout.entries.size)
            check(call.bytes("$keys/Extra.kl").decodeToString() == "key STB\n" && Files.readString(call.file("$keys/Other.kl")) == "key OTHER\n" && given.flags == setOf("ota", "pub", "xgimi") && given.names == mapOf("PROPF" to "x50_prop_pub.txt", "MPROPF" to "x50_model_prop.txt"))
            mapOf("$keys/deep.kl" to LayerMade.File(LayerContent { out -> repeat(3) { out.write("n\n".toByteArray()) } }, attributes), "$keys/Other.kl" to LayerMade.Gone, "$keys/Base.kl" to LayerMade.File("b\n".toByteArray()))
        }))
        check(Files.notExists(checkNotNull(lent)) && Files.notExists(lent.parent))
        // The row is named if a word has no value for this model.
        refuse(WORD, "neutral.tsv line") { work(desk(), tools = tools(LayerEditor("power-keys", 0..0, hands = LayerHands(LayerText.BLOCK, setOf(LayerTerm.VPROPF))) { _, _ -> emptyMap() })) }
        check(change.after.getValue("system/$keys/deep.kl")!!.attributes == attributes && change.contents.getValue("system/$keys/deep.kl").decodeToString() == "n\nn\nn\n" && change.after.getValue("system/$keys/Other.kl") == null)
        check(change.contents.getValue("system/$keys/Base.kl").run { size == 2L && sha256 == digest("b\n") } && change.after.getValue("system/$keys/Base.kl")!!.attributes.mode == "0640")
        fun bad(issue: LayerIssue, path: String?, asks: Boolean = false, made: Map<String, LayerMade>) = refuse(issue, "neutral.tsv line", path) { work(desk(), tools = tools(LayerEditor("power-keys", asks = asks) { made })) }
        val some = LayerMade.File("n\n".toByteArray())
        for (path in listOf("etc/old.conf", "product/usr", "${keys}2/a", "/lost+found")) bad(EDIT, null, made = mapOf(path to some))
        bad(EDIT, null, asks = true, made = mapOf("$keys/Base.kl" to some))
        bad(NODE_MISSING, "system/$keys/new.kl", made = mapOf("$keys/new.kl" to some))
        bad(NODE_MISSING, "system/$keys/new.kl", made = mapOf("$keys/new.kl" to LayerMade.Gone))
        bad(NOT_A_FILE, "system/$keys", made = mapOf(keys to some))
        bad(PARENT_MISSING, "system/$keys/a/b", made = mapOf("$keys/a/b" to LayerMade.File(LayerContent(ByteArray(1)), attributes)))
        bad(LABEL, "system/$keys/a", made = mapOf("$keys/a" to LayerMade.File(LayerContent(ByteArray(1)), attributes.copy(label = "u:object_r:neutral_other:s0"))))
        // A content that comes from a file is made again when it is written. It has to be the same one.
        var times = 0
        LayerContent { out -> out.write(times++) }.let { content -> refuse(BASE_FILE) { content.bytes() } }

        // The init file of the model properties is asked against its table.
        fun props(file: String = "ab_model_prop_x.txt", init: (String) -> String = { it }) = desk {
            val table = "# neutral\nM0001\tv1.0.1\tab_model_prop_x.txt\t${digest("x")}\tD1\trule\n"
            files += listOf("ab_model_props.tsv" to table, file to "ro.x.a=1\n", "ab_model_props.rc" to init(LayerModelProps.rc("ab_model_props.tsv", table.toByteArray(), mapOf("ab_model_prop_x.txt" to "ro.x.a=1\n".toByteArray())).decodeToString()))
            rows += "verify|check|model-props|.|old/ab_model_props.tsv,old/$file,old/ab_model_props.rc|-|-|-|-"
        }
        check(work(props()).after == work(desk()).after)
        refuse(EDIT, "neutral.tsv line") { work(props { it.replace("ro.x.a 1", "ro.x.a 2") }) }
        refuse(EDIT, "neutral.tsv line") { work(props("ab_model_prop_y.txt")) }

        // A directory that keeps the one it has, and one beside the system directory.
        work(desk { rows.add(20, "logger|directory|-|lib|-|0700|0|0|-"); rows.add(21, "logger|directory|-|/lost+found|-|0755|0|0|-") }).let { other ->
            check(other.after.getValue("system/lib") == LayerDesk.folder("0700", label = "u:object_r:system_lib_file:s0").first && other.after.getValue("lost+found") == LayerDesk.folder().first)
        }
        desk { rows.add(20, "logger|directory|-|etc/new|-|0755|0|0|-") }.let { refuse(LABEL, "neutral.tsv line", "system/etc/new") { work(it) } }
        // Two lists do the same as one.
        check(work(desk { files["below.txt"] = LayerDesk.removal("etc/old.conf"); files["remove.txt"] = LayerDesk.removal("app/Old"); rows.add(1, "remove|remove|-|.|below.txt|-|-|-|-") }).after == work(desk()).after)
    }

    // One list for all recipes. What a recipe keeps stays with everything below it, and no module goes that the class path of the system needs.
    @Test fun debloat(): Unit = lab.run {
        val before = LayerDesk.after(layout).filterValues { it == null }.keys
        fun gone(vararg rows: String, change: (MutableMap<String, Pair<Node, String?>>) -> Unit = {}) =
            work(desk { files["remove.txt"] = LayerDesk.removal() + rows.joinToString("") { it.replace('|', '\t') + "\n" } }, change = change).after.filterValues { it == null }.keys.map { it.removePrefix("system/") }.toSet()
        check(gone("app/Old|-|n", "etc/old.conf|other|n") == before)
        check(gone("app/Old|other neutral|n", "etc/old.conf|-|n") == before - before.filter { it.startsWith("app/Old") }.toSet())
        fun modules(services: String?): (MutableMap<String, Pair<Node, String?>>) -> Unit = { base ->
            for (path in listOf("framework/oat", "framework/oat/arm", "system_ext", "system_ext/apex")) base[path] = LayerDesk.folder()
            for (name in listOf("com.a.apex", "com.b.capex")) base["system_ext/apex/$name"] = LayerDesk.file("$name\n")
            services?.let { base["framework/oat/arm/services.odex"] = LayerDesk.file(it) }
        }
        val rows = arrayOf("etc/old.conf|-|n", "system_ext/apex/com.a.apex|-|n", "system_ext/apex/com.b.capex|-|n")
        check(gone(*rows, change = modules("x /apex/com.a.b/javalib/a.jar:/apex/com/b.jar y")).containsAll(listOf("system_ext/apex/com.a.apex", "system_ext/apex/com.b.capex")))
        val line = "neutral.tsv line ${desk().at(0).second}"
        refuse(REMOVAL, "$line: com.b has jars on the class path") { gone(*rows, change = modules("/apex/com.a.b/javalib/a.jar:/apex/com.b/javalib/b.jar")) }
        refuse(REMOVAL, "$line: no compiled services in the base") { gone(*rows, change = modules(null)) }
        // A module that this recipe keeps is not asked about.
        check("system_ext/apex/com.b.capex" !in gone(*rows.dropLast(1).toTypedArray(), "system_ext/apex/com.b.capex|neutral|n", change = modules("/apex/com.b/javalib/b.jar")))
        // A recipe that no model has, and a row that nobody follows.
        for ((kept, what) in listOf("neutral other" to "no model has the recipe other", "neutral" to "every recipe keeps it"))
            desk { files["remove.txt"] = LayerDesk.removal("app/Old") + "etc/old.conf\t$kept\tn\n" }.let { sick -> Files.writeString(sick.layer.resolve("FORMAT.md"), "neutral\n"); refuse(UNUSED, "$line: removal list line 4: $what") { LayerTables.load(sick.layer).audit() } }
    }

    @Test fun refused(): Unit = lab.run {
        val label = "u:object_r:system_file:s0"
        /** One more row before the last one, or other rows. */
        fun rows(issue: LayerIssue, path: String?, vararg more: String, base: (MutableMap<String, Pair<Node, String?>>) -> Unit = {}) =
            desk { for (row in more) rows.add(rows.size - 1, row.replaceFirst("again|", "logger|")) }.let { desk -> refuse(issue, null, path) { work(desk, change = base) } }
        for (path in listOf("priv-app/LumenHome/LumenHome.apk", "priv-app/LumenHome")) rows(APP_PATH, "system/$path", "again|${if (path.endsWith("apk")) "file" else "directory"}|-|$path|${if (path.endsWith("apk")) "again.rc" else "-"}|0644|0|0|$label")
        rows(APP_PATH, "system/priv-app", "again|directory|-|priv-app|-|0700|0|0|$label")
        rows(APP_PATH, null, "rm|remove|-|priv-app|-|-|-|-|-")
        val removal = "neutral.tsv line ${desk().at(0).second}"
        desk { files["remove.txt"] = LayerDesk.removal("priv-app") }.let { refuse(APP_PATH, removal) { work(it) } }
        rows(PARENT_MISSING, "system/etc/none/a", "again|file|-|etc/none/a|again.rc|0644|0|0|$label")
        // The directory of a package that the base does not have comes with the package, and no row makes it. A row can place something in it, but nothing below the package.
        val beside = "system/priv-app/LumenHome"
        work(desk { rows.add(rows.size - 1, "logger|directory|-|priv-app/LumenHome/oat|-|0755|0|0|$label"); rows.add(rows.size - 1, "logger|file|-|priv-app/LumenHome/oat/a|again.rc|0644|0|0|$label") }).let { made ->
            check(beside !in made.after && made.after.keys.filter { it.startsWith("$beside/") } == listOf("$beside/oat", "$beside/oat/a"))
        }
        rows(PARENT_MISSING, "$beside/LumenHome.apk/a", "again|file|-|priv-app/LumenHome/LumenHome.apk/a|again.rc|0644|0|0|$label")
        rows(PARENT_MISSING, "$beside/none/a", "again|file|-|priv-app/LumenHome/none/a|again.rc|0644|0|0|$label")
        rows(PARENT_REMOVED, "system/etc/stale/b", "again|file|-|etc/stale/b|again.rc|0644|0|0|$label")
        rows(NOT_A_DIRECTORY, "system/etc/scale.rc/a", "again|file|-|etc/scale.rc/a|again.rc|0644|0|0|$label")
        rows(NOT_A_DIRECTORY, "system/etc/policy.cil", "again|directory|-|etc/policy.cil|-|0755|0|0|$label")
        desk { rows.removeAt(row("extra")); files -= "Extra.kl" }.let { desk ->
            refuse(NOT_A_DIRECTORY, "neutral.tsv line", "system/product/usr/keylayout") { work(desk) { base -> base.keys.removeAll { it.startsWith("product/usr/keylayout") }; base["product/usr/keylayout"] = LayerDesk.file("n\n") } }
        }
        rows(NOT_A_FILE, "system/framework", "again|file|-|framework|again.rc|0644|0|0|$label")
        rows(NOT_A_FILE, "system/framework", "append|append|-|framework|again.rc|-|-|-|-")
        // A link is no file, and nothing is written through it.
        rows(NOT_A_FILE, "system/etc/scale.rc") { it["etc/scale.rc"] = LayerDesk.link("old.conf") }
        for (operation in listOf("remove|-|etc/none|-", "present|-|etc/none|-", "append|-|etc/none|again.rc")) rows(NODE_MISSING, "system/etc/none", "again|$operation|-|-|-|-")
        for (operation in listOf("remove|-|etc/old.conf|-", "present|-|etc/old.conf|-", "append|-|etc/old.conf|again.rc")) rows(NODE_REMOVED, "system/etc/old.conf", "again|$operation|-|-|-|-")
        rows(ALREADY_THERE, "system/lib/absent.so") { it["lib/absent.so"] = LayerDesk.file("there\n") }
        // The comment line above the properties of the model has to be said, like every other input of the call.
        desk { facts.removeIf { it.first == "mark" } }.let { refuse(EDIT, "neutral.tsv line") { work(it) } }
        rows(LABEL, "system/etc/other", "again|file|-|etc/other|again.rc|0644|0|0|u:object_r:neutral_other:s0")
        for (path in listOf("system/build.prop", "system/etc/scale.rc", "system/etc/stale/a", "system/app/Old/Old.apk", "system/etc/policy.cil")) refuse(CAPABILITY, path = path) { work(desk(), capable = setOf(path)) }
        check(work(desk(), capable = setOf("system/etc/again.rc")).unchanged == 1)

        // Functions that give something else back than whole directories or known files, and ones that refuse.
        fun tools(issue: LayerIssue, path: String?, tools: LayerTools) = refuse(issue, "neutral.tsv line", path) { work(desk(), tools = tools) }
        for (found in listOf(emptySet(), setOf("app/Old"), setOf("etc/none")))
            tools(REMOVAL, null, object : LayerTools by LayerDesk.Tools { override fun debloat(list: ByteArray, recipe: String, paths: Set<String>) = found })
        for (changed in listOf(emptyMap(), mapOf("Foreign.kl" to ByteArray(1))))
            tools(EDIT, null, object : LayerTools by LayerDesk.Tools { override fun powerKeys(layouts: Map<String, ByteArray>) = changed })
        desk { files["logger.sh"] = "other\n" }.let { refuse(EDIT, "neutral.tsv line", "system/etc/neutral/logger.sh") { work(it) } }
        // The functions of the build are behind the same rule. No entry of this list is in the base.
        desk { files["remove.txt"] = LayerDesk.removal("etc/none") }.let { refuse(EDIT, removal) { work(it, tools = LayerTools.Real) } }

        // Every file of the base that is read has to be the recorded one, whether it is edited, asked or only looked into.
        fun stale(path: String, change: (Path) -> Unit) = refuse(BASE_FILE, "neutral.tsv line", "system/$path") { work(desk(), stale = { change(it.resolve("system/$path")) }) }
        for (path in listOf("build.prop", "product/usr/keylayout/Other.kl", "etc/policy.cil", "etc/permissions/base.xml", "product/etc/sysconfig/own.xml", "framework/framework-res.apk", "priv-app/Base/Base.apk", "product/priv-app/Own/Own.apk"))
            stale(path) { Files.writeString(it, Files.readString(it).uppercase().replace("=", "-").replace("(", "[")) }
        stale("build.prop") { Files.delete(it) }
        stale("build.prop") { Files.writeString(it, "s=1\n\n") }
        stale("build.prop") { Files.move(it, it.resolveSibling("elsewhere")); Files.createSymbolicLink(it, it.resolveSibling("elsewhere")) }
        // A layer that edits the framework itself would ask another one than the base has.
        rows(BASE_FILE, "system/framework/framework-res.apk", "append|append|-|framework/framework-res.apk|again.rc|-|-|-|-")
        for (path in listOf("etc/permissions/base.xml", "product/etc/sysconfig/own.xml"))
            refuse(PRIVILEGED, "neutral.tsv line") { work(desk()) { it[path] = LayerDesk.file("nothing\n") } }
        // One line about the statistics in all property files together, with the recorded apps.
        for (path in listOf("product/default.prop", "etc/prop.default", "lib/build.prop")) refuse(STATISTICS, "neutral.tsv") { work(desk()) { it[path] = LayerDesk.file("a=b\n  ro.lumen.stats.apps = \n") } }
        refuse(STATISTICS, "neutral.tsv") { work(desk { files["stats_apps_prop.txt"] = "ro.lumen.stats.apps=@,e.f\n" }) }
        refuse(STATISTICS, "neutral.tsv") { work(desk { files["stats_apps_prop.txt"] = "# nothing\n" }) }
        check(work(desk()) { it["etc/stats.conf"] = LayerDesk.file("ro.lumen.stats.apps=x\n"); it["product/default.prop"] = LayerDesk.file("xro.lumen.stats.apps=\n") }.unchanged == 1)
        // A file that is too long to be edited is refused by its record, before it is read.
        refuse(BASE_FILE, "neutral.tsv line", "system/etc/policy.cil") { work(desk()) { it["etc/policy.cil"] = LayerDesk.file("n".repeat((8 shl 20) + 1)) } }
    }

    // The words, the operations, the texts and the functions behind the rows, and what happens if one of them does not know another.
    @Test fun contract(): Unit = lab.run { layerContract(scratch) }

    @Test fun contractFaults(): Unit = lab.run { layerContractFaults(::desk) }
}
