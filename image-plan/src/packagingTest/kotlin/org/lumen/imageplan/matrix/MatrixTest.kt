// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.Security
import java.util.HexFormat
import org.lumen.imageplan.AppLabels
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Declaration
import org.lumen.imageplan.PackageIdentity
import org.lumen.imageplan.Planner
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PublishedCodes
import org.lumen.imageplan.Reviewed
import org.lumen.imageplan.StandIns
import org.lumen.imageplan.Target
import org.lumen.imageplan.allowing
import org.lumen.imageplan.digest
import org.lumen.imageplan.PACKAGES
import org.lumen.imageplan.publishedPackages
import org.lumen.imageplan.packinputs.Desk
import org.lumen.imageplan.packinputs.InputsLab
import org.lumen.imageplan.packinputs.PackInputsIssue
import org.lumen.imageplan.packinputs.PackReviews
import org.lumen.imageplan.quietly
import org.lumen.imageplan.systemlayer.LayerDesk
import org.lumen.imageplan.systemlayer.LayerIssue
import org.lumen.imageplan.systemlayer.LayerTables
import org.lumen.imageplan.systemlayer.LayerTools
import org.lumen.tracks.gateproof.GateReceipt

// Faults of every kind in the neutral tables of LayerDesk, more than one at a time, and all of them have to be named with their lines
// in one run. Then the neutral base of PackInputsTest for the trees. No real table, base, package or record is read here.
private const val MODEL = "g0111"

private class MatrixLab(val module: Path, private val scratch: Path) {
    /** The packages of the real models, see [publishedPackages]. */
    val table: Path = publishedPackages(module, scratch)
    val planner = Planner.load(module.resolve("registry.toml"))
    private val labels = AppLabels.load(planner.registry, module.resolve("app-labels.tsv"))
    val own = planner.registry.matrix().filter { it.profile.id == MODEL }.map { it.copy(profile = it.profile.copy(recipe = "neutral")) }
    fun pairs(model: String) = planner.registry.matrix().filter { it.profile.id == model }
    /** The rows of a model on hold. No real one is there today. */
    fun held() = pairs("g0153").map { it.copy(boundary = Boundary.HOLD) }
    fun layout(row: Declaration) = AppLayout.resolve(planner, row.profile.id, row.stock).also(labels::attributes)
    val packages = layout(own.first()).entries.map { it.path }
    fun fresh(): Path = Files.createTempDirectory(scratch, "matrix-")
    /** The neutral module with the published version codes too, which only the matrix asks for. */
    fun Desk.tables(): Path = module.also { to ->
        to.resolve(PublishedCodes.TABLE).let { if (Files.notExists(it)) Files.copy(this@MatrixLab.module.resolve(PublishedCodes.TABLE), it.also { Files.createDirectories(it.parent) }) }
    }
    /** What matrixCheck finds in [module], row by row. */
    fun found(module: Path, table: Path = this.table): List<List<String>> {
        var rows = emptyList<List<String>>()
        matrixCheck(module, table, fresh()) { report -> rows = report.rows().map { it.split('\t') } }
        return rows
    }
    var named = 0

    /** Sound tables of one neutral recipe with everything that an image needs. */
    fun desk(change: LayerDesk.() -> Unit = {}) = LayerDesk(fresh(), layout(own.first())).apply { image() }.apply(change).write().also { Files.writeString(it.layer.resolve("FORMAT.md"), "neutral\n") }

    fun LayerDesk.image() { facts += listOf("uuid" to "neutral:{tag}:{bid}:{base_sha256}", "tag" to "neutral-{v}", "epoch" to "1", "budget" to "4096") }

    /** One more row, before the last one. */
    fun LayerDesk.add(tag: String, row: String) { rows.add(rows.size - 1, "$tag|$row") }

    fun edit(file: Path, line: Int, from: String, to: String) {
        val all = Files.readAllLines(file).toMutableList()
        check(from in all[line - 1]) { "$from in ${all[line - 1]}" }
        all[line - 1] = all[line - 1].replaceFirst(from, to)
        Files.write(file, all)
    }
    /** The number of the only line with this text. */
    fun line(file: Path, text: String) = Files.readAllLines(file).withIndex().single { text in it.value }.index + 1

    class Answer(val report: MatrixReport, val pairs: List<MatrixPair>, val unasked: List<String>)
    fun ask(desk: LayerDesk, declared: List<Declaration> = own, layouts: (Declaration) -> AppLayout = ::layout): Answer {
        val report = MatrixReport(declared)
        val check = MatrixCheck(desk.layer, fresh(), declared, layouts, report)
        return Answer(report, check.run(), check.unasked)
    }

    /** A question that no base answers with yes. */
    fun LayerDesk.nobody(name: String) {
        rows.add(rows.size - 1, "$name|present|-|etc/none.$name|-|-|-|-|-")
    }

    /** Exactly these problems in problems.tsv, with their pairs, and trees for exactly the pairs of these numbers. */
    fun expect(answer: MatrixRunner.Answer, trees: Set<Int> = setOf(0, 1), vararg wanted: List<Any?>) {
        val names = own.take(2).map { it.pair }
        val left = answer.rows.toMutableList()
        for ((issue, table, line, word, pairs) in wanted) {
            val hit = left.firstOrNull { it[0] == "$issue" && it[1] == (if (pairs == MODEL_PAIRS) names.sorted().joinToString(",") else pairs) && it[2] == (table ?: "-") && it[3] == "${line ?: "-"}" && "$word" in it[4] }
            check(hit != null) { "no $issue $table $line $word for $pairs in ${answer.rows}" }
            left -= hit
        }
        check(left.isEmpty()) { "nobody planted $left" }
        check(answer.trees.map { it[0] } == trees.sorted().map(names::get) && answer.passed == wanted.isEmpty()) { "trees of ${answer.trees.map { it[0] }}" }
        named += wanted.size
    }

    /** Exactly these problems, each with its table, its line and a word of its text, for every stock of the one model. */
    fun expect(answer: Answer, vararg wanted: List<Any?>) {
        val found = answer.report.rows().map { it.split('\t') }
        val left = found.toMutableList()
        for ((issue, table, line, word) in wanted) {
            val hit = left.firstOrNull { it[0] == "$issue" && it[2] == (table ?: "-") && it[3] == "${line ?: "-"}" && "$word" in it[4] }
            check(hit != null) { "no $issue $table $line $word in $found" }
            left -= hit
        }
        check(left.isEmpty()) { "nobody planted $left" }
        named += wanted.size
    }
}

/** Both pairs in one row of the answer. */
private const val MODEL_PAIRS = "both"

/** Two neutral pairs with one base, one set of packages and one module, and what matrixStage leaves about them. */
private class MatrixRunner(private val matrix: MatrixLab) {
    val lab = InputsLab(matrix.module, matrix.fresh(), packages = matrix.table)
    val pairs = matrix.own.take(2)
    val names = pairs.map { it.pair }

    class Answer(val passed: Boolean, val rows: List<List<String>>, val trees: List<List<String>>, val skipped: List<String>)

    /** The review of this desk is the one of the first pair. Nobody has looked at the second one. */
    fun desk(recipe: LayerDesk.() -> Unit = {}, base: (MutableMap<String, Pair<Node, String?>>) -> Unit = {}) = lab.desk(names[0], recipe = recipe, change = base)

    fun run(desk: Desk = desk(), asked: List<String> = names, tools: LayerTools = LayerDesk.Tools, change: (Desk) -> Unit = {}): Answer {
        change(desk)
        val out = matrix.fresh().resolve("out")
        val skipped = mutableListOf<String>()
        val passed = matrixStage(matrix.run { desk.tables() }, desk.order, out, 2, asked.joinToString(","), tools, skipped::add) {}
        fun rows(name: String) = Files.readAllLines(out.resolve(name)).drop(1).map { it.split('\t') }
        return Answer(passed, rows("problems.tsv"), rows("trees.tsv"), skipped)
    }
}

private fun at(place: Pair<Path, Int>) = "layer/${if (place.first.fileName.toString() == "more.tsv") "parts" else "recipes"}/${place.first.fileName}" to place.second

private val cases = linkedMapOf<String, MatrixLab.() -> String>(
    "sound" to {
        // A held model asks for nothing, and every stock of the model is asked.
        val answer = ask(desk(), own + held())
        expect(answer)
        check(answer.pairs.map { it.pair } == own && answer.unasked.isEmpty() && own.size > 1)
        "pairs=${answer.pairs.size}"
    },
    // The registry says which models there are. Nobody has to add one here.
    "models" to {
        expect(ask(desk(), own + pairs("g0100")), listOf(MatrixIssue.NO_TABLES, "layer/models.tsv", null, "without a recipe"))
        // Tables of a model that nobody declares, and of one that the owner holds.
        for ((id, declared, what) in listOf(Triple("other", own, "no pair of the registry has this model"), Triple("g0153", own + held(), "the registry holds this model"))) {
            val more = desk()
            Files.writeString(more.models, Files.readString(more.models) + "$id\tlike\t$MODEL\n$id\tword.MPROPF\told/conf.txt\n$id\ttag\t$id-{v}\n")
            Files.writeString(more.plans.resolveSibling("$id.tsv"), LayerTables.load(more.layer).resolve(id).text)
            val rows = ask(more, declared).report.rows().map { it.split('\t') }
            check(rows.any { it[0] == "NOT_DECLARED" && it[1] == id && what in it[4] }) { "$rows" }
        }
        "named"
    },
    // A model with the name of an earlier one, by a row of its own or because it is like that one. It is named with its own line and nobody asks for it any more. What is wrong with a third model is found in the same run.
    "one-name" to {
        val others = listOf("third", "twin")
        val declared = own + others.flatMap { id -> own.map { it.copy(profile = it.profile.copy(id = id)) } }
        for (stated in listOf(true, false)) {
            val desk = desk()
            Files.writeString(desk.models, Files.readString(desk.models) + "third\tlike\t$MODEL\nthird\tword.MPROPF\told/conf.txt\nthird\ttag\tthird-{v}\nthird\tword.PRODUCT\ta-{NOBODY}\n" +
                "twin\tlike\t$MODEL\ntwin\ttag\ttwin-{v}\n" + if (stated) "twin\tword.MPROPF\told/x50_model_prop.txt\n" else "")
            val answer = ask(desk, declared) { layout(own.first()) }
            val rows = answer.report.rows().map { it.split('\t') }
            val at = line(desk.models, if (stated) "twin\tword.MPROPF" else "twin\tlike")
            check(rows.single { "twin" in it[1] } == listOf("DUPLICATE", "twin", "layer/models.tsv", "$at", "models.tsv twin word.MPROPF is that of $MODEL too")) { "$rows" }
            check(rows.single { it[0] == "WORD" }.let { it[1] == "third" && it[3] == "${line(desk.models, "third\tword.PRODUCT")}" && "{NOBODY}" in it[4] }) { "$rows" }
            // The first model is as sound as before, and nobody says that an input is unused which only the twin may have taken.
            check(rows.none { MODEL in it[1] || it[0] == "UNUSED" } && answer.pairs.map { it.pair.profile.id }.let { MODEL in it && "twin" !in it }) { "$rows" }
            check(answer.unasked.any { it.startsWith("twin: ") } && "what no model uses" in answer.unasked) { "${answer.unasked}" }
            named += 2
        }
        "named"
    },
    "rows" to {
        val desk = desk()
        fun swap(row: Int, from: String, to: String) = desk.at(row).let { edit(it.first, it.second, from, to); at(it) }
        val operation = swap(5, "\tfile\t", "\tfiel\t")
        val editor = swap(18, "power-keys", "power-key")
        val word = swap(8, "old/conf.txt", "old/{NOBODY}")
        val mode = swap(17, "\t0755\t", "\t-\t")
        val label = swap(10, "u:object_r:system_lib_file:s0", "-")
        val pin = swap(21, "old/more.cil", "old/missing.cil")
        val again = swap(4, "old/scale.rc", "old/missing.cil")
        val owner = swap(6, "\t0\t0\t", "\t-\t0\t")
        val answer = ask(desk)
        expect(answer, listOf(LayerIssue.VALUE, operation.first, operation.second, "operation"), listOf(LayerIssue.VALUE, editor.first, editor.second, " by"), listOf(LayerIssue.WORD, word.first, word.second, "{NOBODY}"),
            listOf(LayerIssue.VALUE, mode.first, mode.second, "mode"), listOf(LayerIssue.VALUE, label.first, label.second, "label"), listOf(LayerIssue.INPUT_UNKNOWN, pin.first, pin.second, "old/missing.cil"),
            listOf(LayerIssue.INPUT_UNKNOWN, again.first, again.second, "old/missing.cil"), listOf(LayerIssue.VALUE, owner.first, owner.second, "uid"))
        check(answer.pairs.isEmpty() && answer.unasked.any { MODEL in it }) { "${answer.unasked}" }
        "named"
    },
    "places" to {
        val home = packages.first { it.startsWith("priv-app/LumenHome/") }
        val desk = desk {
            add("below", "file|-|etc/scale.rc/below.conf|conf.txt|0644|0|0|u:object_r:system_file:s0")
            add("package", "label|-|$home|-|-|-|-|u:object_r:system_file:s0")
            add("above", "empty|-|priv-app|-|0644|0|0|u:object_r:system_file:s0")
            add("twice", "file|-|etc/again.rc|conf.txt|0644|0|0|u:object_r:system_file:s0")
            add("over", "file|-|etc/policy.cil|conf.txt|0644|0|0|u:object_r:system_file:s0")
            add("late", "remove|-|product/usr/keylayout/Extra.kl|-|-|-|-|-")
            add("gone", "file|-|etc/stale/new.conf|conf.txt|0644|0|0|u:object_r:system_file:s0")
            // A file goes, and three later rows still want it. The one that is written anew is there for the same three.
            for (name in listOf("off", "anew")) {
                add("$name-rm", "remove|-|etc/$name.cil|-|-|-|-|-")
                if (name == "anew") add("$name-file", "file|-|etc/$name.cil|conf.txt|0644|0|0|u:object_r:system_file:s0")
                add("$name-more", "append|-|etc/$name.cil|more.cil|-|-|-|-")
                add("$name-label", "label|-|etc/$name.cil|-|-|-|-|u:object_r:system_file:s0")
                add("$name-ask", "present|-|etc/$name.cil|-|-|-|-|-")
            }
        }
        fun place(tag: String) = at(desk.at(desk.row(tag))).let { listOf(it.first, it.second) }
        val answer = ask(desk)
        val below = packages.filter { it.startsWith("priv-app/") }
        expect(answer, listOf(MatrixIssue.PATH) + place("below") + "below etc/scale.rc", listOf(MatrixIssue.PATH) + place("package") + "is a package", listOf(MatrixIssue.PATH) + place("above") + "is a package or a directory above one",
            *below.map { listOf(MatrixIssue.PATH) + place("above") + "$it is a package below" }.toTypedArray(), listOf(MatrixIssue.PATH) + place("package") + "lies below priv-app",
            listOf(LayerIssue.DUPLICATE) + place("twice") + "", listOf(MatrixIssue.ORDER) + place("over") + "placed over the work of neutral.tsv line ${desk.at(desk.row("append")).second}",
            listOf(MatrixIssue.ORDER) + place("late") + "goes after more.tsv", listOf(MatrixIssue.ORDER) + place("gone") + "below etc/stale",
            *listOf("more", "label", "ask").map { listOf(MatrixIssue.ORDER) + place("off-$it") + "etc/off.cil was removed by neutral.tsv line ${desk.at(desk.row("off-rm")).second}" }.toTypedArray())
        // The list of the privileged apps rests on everything before it.
        val behind = desk { add("late", "remove|-|etc/old.conf|-|-|-|-|-"); rows.add(rows.removeAt(rows.size - 2)) }
        expect(ask(behind), listOf(LayerIssue.EDITS) + at(behind.at(behind.row("list"))).toList() + "")
        "named"
    },
    "conditions" to {
        val desk = desk()
        val never = desk.at(desk.row("keys")).also { edit(it.first, it.second, "!image", "!image,image") }
        val nobody = desk.at(desk.row("start")).also { edit(it.first, it.second, "!image", "other") }
        desk.review()
        val answer = ask(desk)
        val seen = answer.report.rows().map { it.split('\t') }
        // Both rows are there for nobody, and one of them can never be.
        for (place in listOf(never, nobody)) check(seen.any { it[0] == "UNUSED" && it[3] == "${place.second}" }) { "$seen" }
        check(seen.single { it[0] == "CONDITION" }[3] == "${never.second}")
        val local = desk { facts += "flag" to "stage" }
        ask(local).report.problems.first().let { check(it.issue == LayerIssue.VALUE && it.model == MODEL && "flag" in it.what) { "$it" } }
        "named"
    },
    "facts" to {
        val desk = desk { facts.removeAll { it.first in setOf("epoch", "budget", "tag") }; facts += listOf("word.NAME" to "-{NAME}", "word.PRODUCT" to "a-{NOBODY}") }
        val last = Files.readAllLines(desk.models).size
        expect(ask(desk), listOf(MatrixIssue.FACT, "layer/models.tsv", last, "no epoch"), listOf(MatrixIssue.FACT, "layer/models.tsv", last, "no budget"),
            listOf(MatrixIssue.WORD, "layer/models.tsv", line(desk.models, "word.NAME"), "stands for itself"), listOf(MatrixIssue.WORD, "layer/models.tsv", line(desk.models, "word.PRODUCT"), "{NOBODY}"),
            listOf(LayerIssue.CONTRACT, "layer/models.tsv", line(desk.models, "\tuuid\t"), "{tag}"),
            // Nothing in the neutral tables takes these two words.
            listOf(LayerIssue.UNUSED, "layer/models.tsv", line(desk.models, "word.NAME"), "word.NAME"), listOf(LayerIssue.UNUSED, "layer/models.tsv", line(desk.models, "word.PRODUCT"), "word.PRODUCT"))
        val other = desk { facts += "word.MODEL" to "G0100"; facts.replaceAll { (key, value) -> key to if (key == "uuid") "00000000-0000-0000-0000-000000000001" else value } }
        expect(ask(other, own.map { it.copy(profile = it.profile.copy(recipe = "x50")) }), listOf(MatrixIssue.FACT, "layer/models.tsv", line(other.models, "\trecipe\t"), "the registry has x50"), listOf(MatrixIssue.FACT, "layer/models.tsv", line(other.models, "word.MODEL"), "G0100"),
            listOf(MatrixIssue.FACT, "layer/models.tsv", line(other.models, "\tuuid\t"), "with erofs"),
            // What the tables themselves say about such a model, each fact for itself.
            *listOf("hash_seed", "reserve").map { listOf(LayerIssue.CONTRACT, "layer/models.tsv", Files.readAllLines(other.models).size, "word.$it: an ext4 image needs it") }.toTypedArray(), listOf(LayerIssue.UNUSED, "layer/models.tsv", line(other.models, "word.MODEL"), "word.MODEL"))
        // A model without a base cannot be read at all, and neither can one with a base that nobody recorded.
        for (change in listOf<(LayerDesk) -> Unit>({ it.facts.removeAll { (key, _) -> key == "base" } }, { it.facts[0] = "base" to "other" })) {
            val answer = ask(desk { change(this) })
            check(answer.report.problems.first().run { issue == LayerIssue.VALUE && model == MODEL && "base" in what } && answer.unasked.any { MODEL in it }) { "${answer.report.rows()}" }
        }
        // A budget that is no number is one problem and not two.
        val number = desk().also { edit(it.models, line(it.models, "\tbudget\t"), "4096", "0x10") }
        expect(ask(number), listOf(LayerIssue.VALUE, "layer/models.tsv", line(number.models, "\tbudget\t"), "budget"))
        // The registry says which container it is.
        fun Declaration.like(id: String, fs: String = profile.capabilities.fs, abi: Target = profile.capabilities.abi) = copy(profile = profile.copy(id = id, capabilities = profile.capabilities.copy(fs = fs, abi = abi)))
        val ext4 = desk()
        expect(ask(ext4, own.map { it.like(MODEL, fs = "ext4") }) { layout(own.first()) }, listOf(MatrixIssue.FACT, "layer/models.tsv", line(ext4.models, "\tuuid\t"), "with ext4 is a text with words"))
        val two = desk().also { sick -> Files.writeString(sick.models, Files.readString(sick.models) + "other\tlike\t$MODEL\nother\tword.MPROPF\told/conf.txt\nother\ttag\tother-{v}\n") }
        val mixed = ask(two, own + own.map { it.like("other", abi = Target.ARM32) }) { layout(own.first()) }.report.rows().map { it.split('\t') }
        // The vendor of the second one has other programs than the base that came along with the first row.
        check(mixed.single { it[0] == "ABI" }.let { it[1] == "other" && it[2] == "layer/models.tsv" && it[3] == "${line(two.models, "\tbase\t")}" && "arm32 programs" in it[4] }) { "$mixed" }
        // A stock kernel without userfaultfd below a base for one that has it. What nobody has read is no fault, and what nobody says is one.
        fun kernel(said: String?) = desk { facts.removeAll { it.first == "uffd" }; if (said != null) facts += "uffd" to said }
        kernel("no").let { sick -> expect(ask(sick), listOf(MatrixIssue.KERNEL, "layer/models.tsv", line(sick.models, "\tbase\t"), "the other garbage collector")) }
        expect(ask(kernel("unread")))
        kernel(null).let { sick -> expect(ask(sick), listOf(MatrixIssue.FACT, "layer/models.tsv", Files.readAllLines(sick.models).size, "no uffd")) }
        // Nobody has reviewed the plan of the new model, and that is said with the file that it lacks.
        check(mixed.any { it[0] == "REVIEWED" && it[1] == "other" && it[2] == "layer/plans/other.tsv" }) { "$mixed" }
        "named"
    },
    // What one text of a row asks for and nobody gives. The first one does not hide the second, and both have the line of the row.
    "needs" to {
        val desk = desk {
            files += listOf("verify.tsv" to "*\tneed\tflags\n*\tline-in\tsystem/build.prop\tmissing: \tro.x={nobody}\n*\tline-out\tx\n", "a.tsv" to "a\n", "b.txt" to "b\n", "c.tsv" to "c\n")
            rows += "verify|check|image-asked|.|old/verify.tsv,old/a.tsv,old/b.txt,old/c.tsv|-|-|-|-|codename={codename}"
        }
        val row = at(desk.at(desk.row("verify"))).toList()
        expect(ask(desk), listOf(LayerIssue.CONTRACT) + row + "uses the word nobody", listOf(LayerIssue.CONTRACT) + row + "the operation line-out, which no function knows")
        "named"
    },
    // Another plan than the reviewed one, with the line that differs, and a recipe that does not ask what questions.tsv wants of it.
    "reviewed" to {
        val changed = desk().also { sick -> sick.at(sick.row("empty")).let { edit(it.first, it.second, "\t0755\t", "\t0700\t") } }
        val row = "bin/neutral-empty - - 07"
        expect(ask(changed), listOf(LayerIssue.REVIEWED, "layer/plans/$MODEL.tsv", line(changed.plans, "\tbin/neutral-empty\t"), "the tables give \"empty - ${row}00 0 2000 u:object_r:neutral_exec:s0\", and the file has \"empty - ${row}55 "))
        expect(ask(desk { asked = listOf("about-asked|*|1") }), listOf(LayerIssue.CONTRACT, "layer/questions.tsv", 3, "has to ask about-asked 1 times, and it does so 0 times"))
        val surplus = desk { add("one", "check|about-asked|.|-|-|-|-|-"); asked = emptyList() }
        expect(ask(surplus), listOf(LayerIssue.CONTRACT) + at(surplus.at(surplus.row("one"))).toList() + "questions.tsv does not know it")
        // A line of the two tables that nobody can read, and rows about nobody. What rests on the questions is not asked then.
        val broken = desk().also { sick ->
            Files.writeString(sick.duties, Files.readString(sick.duties) + "about-asked\tneutral\t*\tonce\n")
            Files.writeString(sick.left, Files.readString(sick.left) + listOf("*\tdone", "!xgimi\topen", "!xgimmi\topen").joinToString("") { "neutral\t$it\tA sentence.\n" })
        }
        val answer = ask(broken)
        expect(answer, listOf(LayerIssue.VALUE, "layer/questions.tsv", 3, "questions.tsv line 3"), listOf(LayerIssue.VALUE, "layer/left.tsv", 7, "left.tsv line 7"),
            listOf(LayerIssue.UNUSED, "layer/left.tsv", 8, "no model takes this row"), listOf(LayerIssue.UNUSED, "layer/left.tsv", 9, "no model has the flag xgimmi"))
        check("$MODEL: whether its recipe asks every question" in answer.unasked) { "${answer.unasked}" }
        "named"
    },
    // What all tables of the module say together, asked here of the neutral ones. They use little of what the code knows, and each thing that nobody uses is named.
    "module" to {
        val restored = Files.readAllLines(module.resolve("restored-bases.tsv"))[0]
        fun base(name: String, image: String = digest("image")) = (listOf(name, image, digest("source"), "10-NEUTRAL", digest("list"), "neutral.json") + List(6) { "1" } + digest("proofs")).joinToString("\t")
        fun ask(desk: LayerDesk, base: String = base("neutral")): List<List<String>> {
            Files.write(desk.module.resolve("restored-bases.tsv"), listOf(restored, base))
            val report = MatrixReport(own)
            matrixModule(desk.module, fresh(), planner.registry, listOf(LayerTables.load(desk.layer).plan(MODEL)), report)
            return report.rows().map { it.split('\t') }
        }
        val sound = ask(desk())
        // These tables name a base, and the module has no records of it.
        check(sound.single { it[0] == "FAILED" }.let { it[2] == "bases/neutral" && "NoSuchFile" in it[4] }) { "$sound" }
        /** The problems that the sound tables do not have. */
        fun more(issue: Any, table: String, what: String, model: String, rows: List<List<String>>) = (rows.filter { it[0] != "FAILED" } - sound.toSet()).let { new -> check(new.any { it[0] == "$issue" && it[1] == model && it[2] == table && what in it[4] }) { "no $issue $table $what in $new" }; named++; new }
        fun unused(table: String, what: String) = check(sound.any { it[0] == "UNUSED" && it[2] == table && what in it[4] }) { "$what: $sound" }.also { named++ }
        unused("layer/recipes", "an editor bluetooth,"); unused("layer/recipes", "an operation same,"); unused("layer/recipes", "a word RELEASE_NUMBER,")
        unused("layer/models.tsv", "a word BC_SHA,"); unused("layer/recipes", "an operation of check prop-is,"); unused("layer/FORMAT.md", "does not name `append`")
        check(sound.none { "an editor power-keys," in it[4] || "an operation append," in it[4] || "a word MPROPF," in it[4] }) { "$sound" }
        check(ask(desk().also { Files.writeString(it.layer.resolve("FORMAT.md"), "`append`\n") }).none { "`append`" in it[4] })
        // The recipe has no text that writes the release name or counts the version. One that does so is no problem, and one that does it in two files is.
        for (what in listOf("an image has ro.lumen.version once", "an image has the number of the version once")) check(sound.any { it[0] == "FACT" && it[1] == MODEL && what in it[4] && it[4].endsWith("[]") }) { "$sound" }
        fun release(vararg sections: String) = desk { files["x50_prop_pub.txt"] = sections.joinToString("") { "[$it]\n+ro.lumen.version=@V@\n+ro.lumen.version_code=@VC@\n" } }
        check(ask(release("system")).none { it[0] == "FACT" }) { "${ask(release("system"))}" }
        more("FACT", "layer/recipes/neutral.tsv", "ro.lumen.version once, and this recipe has it in [", MODEL, ask(release("system", "product")))
        // The model lost a flag that its public image had, and nothing of what it says is its own.
        more("FACT", "layer/models.tsv", "ota pub are not the flags of its public image", MODEL, ask(desk { facts.remove("flag" to "xgimi") }))
        more("FACT", "layer/models.tsv", "nobody refuses it", MODEL, ask(desk { rows.removeAt(13); facts.removeAll { it.first in setOf("word.MPROPF", "tag", "uuid") } }))
        more("FACT", "restored-bases.tsv", "neutral is another base", "-", ask(desk(), base("neutral", digest("other"))))
        more("NOT_DECLARED", "restored-bases.tsv", "no model has the base other", "-", ask(desk(), base("other")))
        "named"
    },
    "pairs" to {
        val answer = ask(desk(), own) { row -> if (row.stock == own.last().stock) throw IllegalArgumentException("neutral refusal") else layout(row) }
        expect(answer, listOf(MatrixIssue.APPS, null, null, "neutral refusal"))
        check(answer.report.problems.single().stock == own.last().stock && answer.pairs.size == own.size - 1)
        "named"
    },
    // The tree that is worked out without a delivery is the one of a real stage, and one that is refused stops no other.
    "trees" to {
        val runner = MatrixRunner(this)
        val real = runner.pairs.map { row -> runner.lab.desk(row.pair).let { desk -> runner.lab.stage(desk); runner.lab.said(desk).filter { it[0] == "document" }.associate { it[1] to it[2] } } }
        val sound = runner.run()
        expect(sound)
        check(sound.passed && sound.trees.map { it[0] } == runner.names && sound.trees.zip(real).all { (tree, documents) -> tree[3] == documents["inventory.tsv"] && tree[4] == documents["declarations.tsv"] })
        // Each tree says whether it is the reviewed one. A checking build is made of it either way.
        check(sound.trees.map { it[5] } == listOf("every path is as reviews.tsv has it", "nobody has reviewed this pair, reviews.tsv has no row for it")) { "${sound.trees}" }
        val other = runner.run { Files.writeString(it.module.parent.resolve("old/scale.rc"), "SCALED\n") }
        check(other.passed && other.trees[0][5].startsWith("reviews.tsv has another delta: 1 paths are new or have another content or attribute")) { "${other.trees}" }
        // A pair that nobody knows is asked for.
        expect(runner.run(asked = runner.names + "g0111-v9.9.9"), setOf(0, 1), listOf(MatrixIssue.NOT_DECLARED, null, null, "g0111-v9.9.9", "-"))
        // Two questions that the tree fails: the first one does not hide the second, and what the rows behind them do is worked out all the same.
        var layer: LayerDesk? = null
        val asked = runner.run(runner.desk({ layer = this; nobody("one"); nobody("two") }))
        fun line(tag: String) = layer!!.run { at(row(tag)).second }
        expect(asked, emptySet(), *listOf("one", "two").map { listOf(LayerIssue.NODE_MISSING, "layer/recipes/neutral.tsv", line(it), "", MODEL_PAIRS) }.toTypedArray())
        // Without the base there is an answer too.
        expect(runner.run { it.inputs -= "base-neutral" }, emptySet(), listOf(PackInputsIssue.MISSING, null, null, "the input base-neutral of inputs.lock", MODEL_PAIRS))
        // Nor is a release worked out that the registry does not allow.
        expect(runner.run { it.version = "1.0.12"; it.commit = "0123456789".repeat(4) }, emptySet(), *runner.names.map { listOf(PackInputsIssue.RELEASE, null, null, "1.0.12 for $it: ", it) }.toTypedArray())
        "pairs=${sound.trees.size}"
    },
    // Every question that the stage asks before it writes something. The base is the same for all of its pairs, and so is what is wrong with it. One refusal does not hide another.
    "questions" to {
        val runner = MatrixRunner(this)
        fun wrong(issue: Any, word: String = "", table: String? = null, line: Int? = null) = listOf(issue, table, line, word, MODEL_PAIRS)
        expect(runner.run { desk -> Files.writeString(desk.buildList, Files.readString(desk.buildList).replace("neutral-link", "neutral-lin")); Files.delete(desk.baseTree.resolve("census.tsv")) }, emptySet(),
            wrong(PackInputsIssue.LIST_DIGEST), wrong(PackInputsIssue.CENSUS))
        expect(runner.run { it.cell("origin.tsv", "BUILD_STAGE", "name", "READ_FROM_IMAGE") }, emptySet(), wrong(MatrixIssue.DOCUMENTS, "NOT_INDEPENDENT"))
        // The directory of a package in the base has another mode, and so have all directories beside a new one.
        fun folder(mode: String) = LayerDesk.folder(mode)
        expect(runner.run(runner.desk(base = { it["system/app/LumenEyeGuard"] = folder("0711") })), emptySet(), wrong(PackInputsIssue.LAYER_RULE))
        expect(runner.run(runner.desk(base = { for (path in listOf("app", "etc", "priv-app", "usr")) it["system/product/$path"] = folder("0711") })), emptySet(), wrong(PackInputsIssue.RULE_DIFFERENT))
        // A file that a row reads as the base has it, and this base lacks it. The layer would stop there without a word about the row.
        var layer: LayerDesk? = null
        fun at(tag: String) = at(layer!!.at(layer!!.row(tag)))
        val lacking = runner.desk({ layer = this }) { it.remove("system/framework/framework-res.apk") }
        expect(runner.run(lacking), emptySet(), at("list").let { (table, line) -> wrong(LayerIssue.CONTRACT, "needs framework/framework-res.apk, which the base does not have", table, line) })
        // Two files that the build makes or fetches are not there. Both are named with their lines, for both pairs, and what rests on the layer stands in the log.
        val lacks = runner.run(runner.desk({ layer = this; replace(row("conf"), "|conf.txt|", "|inputs/neutral-1|"); replace(row("again"), "|again.rc|", "|made/arm32/Neutral.odex|") }))
        expect(lacks, emptySet(), at("conf").let { (table, line) -> wrong(LayerIssue.OBJECT_MISSING, "inputs/neutral-1: not fetched, see inputs.lock", table, line) },
            at("again").let { (table, line) -> wrong(LayerIssue.OBJECT_MISSING, "made/arm32/Neutral.odex: no task has made it", table, line) })
        check(lacks.skipped == runner.names.sorted().map { "$it: its review and the attributes of its new directories" }) { "${lacks.skipped}" }
        // An inventory without a file is wrong for three questions, and each of them says so.
        val three = runner.run(runner.desk({ layer = this })) { it.named("inventory.tsv") { all -> all.removeAll { row -> row.startsWith("system/build.prop\t") } } }
        expect(three, emptySet(), wrong(PackInputsIssue.LIST_NODE_MISSING), wrong(PackInputsIssue.CENSUS_NODE), at("props").let { (table, line) -> wrong(LayerIssue.NODE_MISSING, "", table, line) })
        "named"
    },
    // The task that writes the drafts. The module keeps what it says.
    "draft" to {
        val runner = MatrixRunner(this)
        val desk = runner.desk()
        val sound = desk.reviewed
        for (name in listOf("inventory", "delta", "policy")) desk.review(name, "0".repeat(64))
        val before = Files.readString(desk.document(PackReviews.TABLE))
        val out = fresh().resolve("out")
        check(reviewDraft(desk.module, desk.order, out, runner.names.joinToString(","), LayerDesk.Tools) {} && Files.readString(desk.document(PackReviews.TABLE)) == before)
        check(Files.list(out).use { all -> all.map { "${it.fileName}" }.toList() }.sorted() == (runner.names + PackReviews.TABLE).sorted())
        for (name in runner.names) {
            check(Files.list(out.resolve(name)).use { all -> all.map { "${it.fileName}" }.toList() }.sorted() == listOf("delta.tsv", "differences.tsv"))
            val delta = Files.readAllLines(out.resolve("$name/delta.tsv"))
            check(delta[0] == "path\tin the base\tin the image" && delta.any { it.startsWith("system/etc/stale/a\t") } && delta.all { it.count { c -> c == '\t' } == 2 }) { "$delta" }
        }
        val rows = Files.readAllLines(out.resolve(PackReviews.TABLE)).drop(1).map { it.split('\t') }
        check(rows.size == 2 && rows.single { it.take(2) == sound.take(2) } == sound) { "$rows" }
        // With both rows in the module every tree is the reviewed one.
        Files.copy(out.resolve(PackReviews.TABLE), desk.document(PackReviews.TABLE), StandardCopyOption.REPLACE_EXISTING)
        check(runner.run(desk).trees.all { it[5] == "every path is as reviews.tsv has it" })
        // A pair that cannot be worked out is named, and the other one has its draft.
        val sick = runner.desk()
        val half = fresh().resolve("out")
        check(!reviewDraft(sick.module, sick.order, half, "${runner.names[0]},g0100-v1.3.38", LayerDesk.Tools) {} || Files.notExists(half.resolve("g0100-v1.3.38")))
        named++
        "pairs=${runner.names.size}"
    },
    // The registry has one more stock and one more model, and nothing else knows them. Each table that lacks them is named, and the others are asked.
    "registry" to {
        val runner = MatrixRunner(this)
        val module = runner.desk({ image() }).tables()
        Files.writeString(module.resolve("layer/spare.tsv"), "spare\n")
        Files.writeString(module.resolve("layer/FORMAT.md"), "neutral\n")
        val registry = module.resolve(MatrixRegistry.REGISTRY)
        val text = Files.readString(registry).allowing() // an entry of the owner names a stock that the new model does not have
        /** The fields of a model with these in the place of its own ones. */
        fun String.having(vararg fields: Pair<String, String>) = (fields.map { (name, value) -> "$name = '$value'" } + lines().filter { line -> fields.none { line.startsWith("${it.first} = ") } }).joinToString("\n")
        // Whether the model inherits its stocks or has them itself, this is the same table.
        val block = text.substringAfter("[model_$MODEL]\n").substringBefore("\n[").having("stock" to own.joinToString(" ") { it.stock })
        Files.writeString(registry, text.substringBefore("[model_$MODEL]\n") + "[model_$MODEL]\n${block.having("stock" to "${own.joinToString(" ") { it.stock }} v9.9.9")}\n[model_g0999]\n${block.replace(MODEL, "g0999").having("stock" to "v9.9.8", "line" to "neutral")}\n[" +
            text.substringAfter("[model_$MODEL]\n").substringAfter("\n["))
        var rows = emptyList<List<String>>()
        check(matrixCheck(module, table, fresh()) { report -> rows = report.rows().map { it.split('\t') } } == null)
        val others = planner.registry.planned().filter { it.profile.id != MODEL }.map { it.profile.id }.distinct()
        val more = listOf("g0111-v9.9.9", "g0999")
        val tables = listOf(MatrixIssue.PIN to "registry.toml", MatrixIssue.NO_ROW to "revisions.tsv", MatrixIssue.NO_ROW to "app-labels.tsv")
        for ((issue, table) in tables) check(rows.any { it[0] == "$issue" && it[2] == table }) { "$issue $table in $rows" }
        check(rows.single { it[2] == "app-labels.tsv" }[1] == more.joinToString(",")) { "$rows" }
        // The new model has no verdict at all, and about the new stock there is only the row for any.
        val any = line(module.resolve("revisions.tsv"), "\t$MODEL\tANY\t")
        check(rows.filter { it[2] == "revisions.tsv" }.map { it[1] to it[3] } == listOf("g0999" to "-", "$MODEL-v9.9.9" to "$any")) { "$rows" }
        check(rows.single { it[0] == "NO_TABLES" }[1].split(',').toSet() == (others + "g0999").toSet()) { "$rows" }
        // The rest is asked: the unused input is found, and the neutral recipe is not the one of the registry.
        check(rows.single { it[0] == "UNUSED" }.let { "spare.tsv" in it[4] } && rows.single { it[0] == "FACT" }.let { it[1] == MODEL && "neutral" in it[4] }) { "$rows" }
        check(rows.size == tables.size + 4) { "nobody planted all of $rows" }
        named += rows.size
        // The old pairs have their trees, and the new ones are named.
        val stage = runner.run(change = { desk -> Files.copy(registry, desk.module.resolve(MatrixRegistry.REGISTRY), StandardCopyOption.REPLACE_EXISTING) }, asked = runner.names + "g0111-v9.9.9")
        check(stage.trees.map { it[0] } == runner.names && !stage.passed && stage.rows.map { it[0] to it[2] }.toSet() == tables.map { (issue, table) -> issue.name to table }.toSet()) { "${stage.rows} ${stage.trees}" }
        // A table that nobody can read is a problem with a name, and there is still an answer.
        Files.writeString(registry, "[model_g0111]\nnothing = 'here'\n")
        check(matrixCheck(module, table, fresh()) { report -> rows = report.rows().map { it.split('\t') } } == null && rows.single().let { it[0] == "FAILED" && it[2] == "registry.toml" }) { "$rows" }
        // A row about a pair that nobody has, and one that nobody has renewed the digest for.
        val labels = runner.desk({ image() }).tables().resolve("app-labels.tsv")
        val lines = Files.readAllLines(labels)
        Files.write(labels, lines + "g0111\tv9.9.9\t${lines.last().substringAfterLast('\t')}")
        matrixCheck(labels.parent, table, fresh()) { report -> rows = report.rows().map { it.split('\t') } }
        check(rows.filter { it[2] == "app-labels.tsv" }.map { it[0] to it[3] } == listOf("PIN" to "-", "NOT_DECLARED" to "${lines.size + 1}")) { "$rows" }
        named += 3
        // A variant for a line that no model has, and one that was built by another recipe. The pairs that take the second one are named, and no other pair.
        fun sick(name: String, change: (List<String>) -> List<String>) = runner.desk({ image() }).tables().let { sick -> sick.resolve(name).let { Files.write(it, change(Files.readAllLines(it))) }; found(sick) }
        // A label that Android knows and that no app of a system image has.
        rows = sick("app-labels.tsv") { all -> all.map { if (it.startsWith("g0063\t")) it.replace("system_file", "vendor_file") else it } }
        check(rows.single { it[0] == "APPS" }.let { it[1] == "g0063" && it[2] == "app-labels.tsv" && it[3] == "${lines.indexOfFirst { row -> row.startsWith("g0063\t") } + 1}" && "u:object_r:vendor_file:s0 is no label" in it[4] }) { "$rows" }
        named++
        /** What the matrix finds with another table of the packages. */
        fun packages(change: (List<String>) -> List<String>) = found(runner.desk({ image() }).tables(), fresh().resolve(PACKAGES).also { Files.write(it, change(Files.readAllLines(table))) })
        // A model without a package of one app, one that two packages want, and a package for a model that nobody has.
        rows = packages { all -> all.map { if (it.startsWith("Miracast-every\t")) it.replace("g0063,", "") else it } }
        check(rows.single { it[0] == "APPS" }.let { it[1] == "g0063" && "its packages: there is no package of LumenMiracast for g0063" in it[4] }) { "$rows" }
        rows = packages { all -> all.map { if (it.startsWith("Projector-g0063\t")) it.replaceAfterLast('\t', "g0063,g0067") else it } }
        check(rows.single { it[0] == "APPS" }.let { it[1] == "-" && "g0067 gets Projector-g0063 and Projector-g0067 as LumenProjector" in it[4] }) { "$rows" }
        rows = packages { all -> all.map { if (it.startsWith("Miracast-every\t")) "$it,g9999" else it } }
        check(rows.single { it[0] == "NOT_DECLARED" }.let { "packages for g9999, which is no model" in it[4] }) { "$rows" }
        // Another version of an app. The pairs are asked with it, and it is lower than the published one.
        rows = packages { all -> all.map { it.replaceFirst("\torg.lumen.miracast\t112\t1.0.12\t", "\torg.lumen.miracast\t1\t1.0\t") } }
        check(rows.filter { it[0] == "CODE" }.let { all -> all.isNotEmpty() && all.all { "LumenMiracast has the version code 1," in it[4] } }) { "$rows" }
        // A row that nobody can read has its line, and then no pair has its packages.
        rows = packages { all -> all.take(1) + all[1].substringBeforeLast('\t') + all.drop(2) }
        check(rows.single { it[0] == "APPS" }.let { "packages.tsv line 2: 6 cells are needed" in it[4] }) { "$rows" }
        named += 5
        // A verdict for nobody.
        rows = sick("revisions.tsv") { all -> all + "hb\tg9999\tANY\tREFUSE\t99999\t0" }
        check(rows.filter { it[2] == "revisions.tsv" }.map { it[0] to it[3] } == listOf("PIN" to "-", "NOT_DECLARED" to "${Files.readAllLines(this.module.resolve("revisions.tsv")).size + 1}")) { "$rows" }
        named += 4
        "named"
    },
    // Rows that nobody can read, that are there twice or that do not fit the others, several at once in each table beside the registry. Each one is named with its line and
    // the pairs that take it, and every other pair has its packages.
    "damaged" to {
        val runner = MatrixRunner(this)
        val open = planner.registry.planned()
        fun pair(name: String) = open.filter { it.pair == name }.also { check(it.size == 1) { name } }
        fun recipe(name: String) = open.filter { it.profile.recipe == name }.also { check(it.isNotEmpty()) { name } }
        /** Another text for the first row that begins so, and one more row. Both give the line. */
        fun MutableList<String>.spoil(start: String, change: (String) -> String): Int {
            val index = indexOfFirst { it.startsWith(start) }
            check(index > 0 && change(this[index]) != this[index]) { start }
            this[index] = change(this[index])
            return index + 1
        }
        fun MutableList<String>.more(row: String): Int { add(row); return size }
        /** [change] gives each line that it has spoiled, with what is wrong there and the pairs that take the row. */
        fun sick(table: String, change: (MutableList<String>) -> List<Triple<Int, String, List<Declaration>>>): MatrixRegistry {
            val file = runner.desk().tables().resolve(table)
            val lines = Files.readAllLines(file).toMutableList()
            val wanted = change(lines)
            Files.write(file, lines)
            val registry = MatrixRegistry(file.parent, this.table)
            val (rows, rest) = registry.report.problems.partition { it.issue == MatrixIssue.ROW && it.table == table }
            val found = rows.groupBy({ it.line to it.what }) { one -> one.model?.let { "$it-${one.stock}" } }.mapValues { (_, pairs) -> pairs.filterNotNull().toSet() }
            check(found == wanted.associate { (line, what, pairs) -> (line to what) to pairs.map { it.pair }.toSet() }) { "$found" }
            check(rest.map { it.issue to it.table } == listOf(MatrixIssue.PIN to table)) { "$rest" }
            val out = wanted.flatMap { it.third }.map { it.pair }.toSet()
            check(open.filter { registry.layout(it) == null }.map { it.pair }.toSet() == out && checkNotNull(registry.packages).pairs.keys == open.map { it.pair }.toSet() - out) { "$table: other pairs than $out are left out" }
            named += wanted.size
            return registry
        }
        sick("app-labels.tsv") { all ->
            listOf(Triple(all.spoil("g0130\tv6.17.12\t") { "${it}x" }, "unknown label attributes", pair("g0130-v6.17.12")),
                Triple(all.spoil("g0111\tv1.2.54\t") { it.substringBeforeLast('\t') }, "unknown label attributes", pair("g0111-v1.2.54")),
                Triple(all.more(all.first { it.startsWith("g0082\tv6.15.58\t") }), "repeated label pair", pair("g0082-v6.15.58")),
                Triple(all.more(""), "unknown label attributes", emptyList()))
        }
        // Without its row for any stock nobody can ask the others of that model, and the log says so.
        val verdicts = sick("revisions.tsv") { all ->
            listOf(Triple(all.spoil("hb\tg0130\t6.17.12\t") { it.replace("\tLIVE\t", "\tLIV\t") }, "unknown verdict LIV", pair("g0130-v6.17.12")),
                Triple(all.spoil("z9x\tg0082\t6.15.62\t") { it.substringBeforeLast('\t') }, "6 cells are needed", pair("g0082-v6.15.62")),
                Triple(all.spoil("g0063\tg0063\tANY\t") { it.replace("\tREFUSE\t", "\tLIVE\t") }, "missing refusal", open.filter { it.profile.id == "g0063" }),
                Triple(all.more(all.first { it.startsWith("x50\tg0111\t1.3.38\t") }), "ambiguous rule source", pair("g0111-v1.3.38")))
        }
        check("the other rows of g0063 in revisions.tsv" in verdicts.unasked) { "${verdicts.unasked}" }
        // The rows of an included recipe belong to the models that take it, and a number that is too large is the fault of its own row and not of the ones below.
        sick("app-operations.tsv") { all ->
            listOf(Triple(all.spoil("jmgo\t43\t") { it.replace("\tplace\t", "\tplase\t") }, "unknown operation plase", open.filter { it.profile.hardware.vendor == "jmgo" }),
                Triple(all.spoil("play6\t8\t3\t") { it.replaceFirst("\t8\t3\t", "\t80\t3\t") }, "unordered operations", recipe("play6")),
                Triple(all.spoil("hb\t") { it.substringBeforeLast('\t') }, "8 cells are needed", recipe("hb")),
                Triple(all.more(all.last { it.startsWith("z9x\t") }), "unordered operations", recipe("z9x")))
        }
        // The stage works out the tree of the other pair. With the reviewed digest the row is wrong all the same, and nobody says that the digest is.
        val first = runner.names[0]
        var line = 0
        fun spoiled(module: Path): Path = module.resolve("app-labels.tsv").also { file -> Files.write(file, Files.readAllLines(file).toMutableList().also { all -> line = all.spoil(first.replaceFirst('-', '\t') + "\t") { "${it}x" } }) }
        val stage = runner.run { spoiled(it.module) }
        val row = listOf(MatrixIssue.ROW, "app-labels.tsv", line, "unknown label attributes", first)
        expect(stage, setOf(1), listOf(MatrixIssue.PIN, "app-labels.tsv", null, "unreviewed application labels", "-"), row)
        check("$first: its tree, because its packages are not known" in stage.skipped) { "${stage.skipped}" }
        expect(runner.run(change = { desk -> StandIns.pins[HexFormat.of().formatHex(StandIns.real().digest(Files.readAllBytes(spoiled(desk.module))))] = Reviewed.digests.getValue("app-labels.tsv") }), setOf(1), row)
        "named"
    },
    // A package that is not there, or that is not the one of apps.tsv. What else is wrong is still found.
    "packages" to {
        val runner = MatrixRunner(this)
        /** The packages without some, or with another content of one. */
        fun moved(change: (Path) -> Unit) = { desk: Desk -> desk.apps = runner.lab.copyOfBundle().also(change) }
        expect(runner.run(change = moved { Files.delete(it.resolve("Keyboard-every.apk")) }), emptySet(), listOf(PackInputsIssue.MISSING, null, null, "the package Keyboard-every.apk of LumenKeyboard", MODEL_PAIRS))
        // One that neither pair takes.
        expect(runner.run(change = moved { Files.delete(it.resolve("TvInput-hb.apk")) }))
        expect(runner.run(change = moved { all -> all.resolve("Keyboard-every.apk").let { Files.write(it, Files.readAllBytes(it) + 0) } }), emptySet(), listOf(PackInputsIssue.VALUE, null, null, "Keyboard-every.apk is not the package of apps.tsv", MODEL_PAIRS))
        // Other bytes are another image and no problem. The tree says that nobody has looked at it.
        val other = runner.run(change = moved { runner.lab.repack(it, "Keyboard-every") })
        check(other.passed && other.trees[0][5].startsWith("reviews.tsv has another delta: 1 paths")) { "${other.trees}" }
        val foreign = object : LayerTools by LayerDesk.Tools { override fun identity(apk: Path) = if (apk.fileName.toString() == "Keyboard-every.apk") PackageIdentity("org.lumen.other", 1, "1.0") else null }
        var layer: LayerDesk? = null
        expect(runner.run(runner.desk({ layer = this; nobody("one") }), tools = foreign), emptySet(), listOf(PackInputsIssue.PACKAGE_VERSION, null, null, "LumenKeyboard is org.lumen.other", MODEL_PAIRS),
            listOf(LayerIssue.NODE_MISSING, "layer/recipes/neutral.tsv", layer!!.at(layer!!.row("one")).second, "", MODEL_PAIRS))
        named++
        "named"
    },
    // The version codes that went out against those of today. A fall that its row states waits for the owner, and every other one is a problem with the models that would get it.
    "codes" to {
        val runner = MatrixRunner(this)
        val real = Files.readAllLines(this.module.resolve(PublishedCodes.TABLE))
        fun line(start: String) = "${real.indexOfFirst { it.startsWith(start) } + 1}".also { check(it != "0") { start } }
        fun sick(change: (List<String>) -> List<String>): List<List<String>> {
            val own = runner.desk({ image() }).tables()
            own.resolve(PublishedCodes.TABLE).let { Files.write(it, change(Files.readAllLines(it))) }
            return found(own).filter { it[2] == PublishedCodes.TABLE }
        }
        /** The answer about the table with another cell in the row that begins so. There is one problem, and it has the line of that row. */
        fun cell(start: String, column: String, value: String): List<String> {
            val rows = sick { all -> all.map { row -> if (row.startsWith(start)) row.split('\t').toMutableList().also { it[PublishedCodes.header.indexOf(column)] = value }.joinToString("\t") else row } }
            check(rows.size == 1 && rows[0][3] == line(start)) { "$start $rows" }
            named++
            return rows[0]
        }
        check(sick { it }.isEmpty())
        // A package that has fallen behind the published one.
        cell("Miracast\t*\t", "code", "113").let { check(it[0] == "CODE" && "LumenMiracast has the version code 112, and 113 went out" in it[4] && it[1].split(',').run { MODEL in this && "g0082" !in this && "g0058" !in this }) { "$it" } }
        // A fall of one model: its row may state it for the owner, and one about another code does not count. A row that waits for nothing is a problem too.
        fun fall(waits: String) = sick { all -> all.map { row -> if (row.startsWith("TvInput\tz9x\t")) row.split('\t').toMutableList().also {
            it[PublishedCodes.header.indexOf("code")] = "113"; it[PublishedCodes.header.indexOf("waits")] = waits }.joinToString("\t") else row } }
        check(fall("108").isEmpty()) { "${fall("108")}" }
        for (waits in listOf("-", "2")) fall(waits).single().let { check(it[0] == "CODE" && it[1] == "g0082" && "code 108, and 113 went out" in it[4]) { "$it" }; named++ }
        cell("Home\t*\t", "waits", "109").let { check(it[0] == "CODE" && "nothing waits" in it[4]) { "$it" } }
        cell("Files\t*\t", "package", "org.lumen.other").let { check(it[0] == "CODE" && "is the package org.lumen.files" in it[4]) { "$it" } }
        cell("Home\t*\t", "code", "x").let { check(it[0] == "ROW" && "no version code" in it[4]) { "$it" } }
        cell("Home\t*\t", "seen", "pins").let { check(it[0] == "ROW") { "$it" } }
        // What the Store has delivered goes on running until an image has a higher code.
        cell("Home\t*\t", "seen", "store").let { check(it[0] == "CODE" && "code 110, and 110 went out" in it[4]) { "$it" } }
        // An app without a word, a word about nobody, and a package that never went out.
        val setup = sick { all -> all.filterNot { it.startsWith("Setup\t") } }.single()
        check(setup[0] == "NO_ROW" && "LumenSetup" in setup[4]) { "$setup" }
        val idle = sick { all -> all + "Files\tneutral\torg.lumen.files\t-\t-\t-\t-\t-" }.single()
        check(idle[0] == "NOT_DECLARED" && idle[3] == "${real.size + 1}") { "$idle" }
        check(sick { all -> all.map { if (it.startsWith("Files\t*\t")) "Files\t*\torg.lumen.files\t-\t-\t-\t-\t-" else it } }.isEmpty())
        val none = runner.desk({ image() }).tables().also { Files.delete(it.resolve(PublishedCodes.TABLE)) }
        check(found(none).single { it[2] == PublishedCodes.TABLE }[0] == "FAILED")
        named += 6
        "named"
    },
)

/** Arguments: module directory, private scratch directory, "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 3)
    val names = if (args[2] == "all") cases.keys.toList() else args[2].split(',')
    require(names.distinct().size == names.size && names.all { it in cases }) { "BLOCKED: no matching matrix cases" }
    check(Security.insertProviderAt(StandIns, 1) == 1)
    val lab = MatrixLab(Path.of(args[0]).toRealPath(), Path.of(args[1]).toRealPath())
    // One failed case must not hide what the others found.
    val (failed, passed) = names.partition { name ->
        val result = quietly { cases.getValue(name)(lab) }
        println("MATRIX ${if (result.isSuccess) "PASS" else "FAIL"} $name ${result.getOrElse { e -> "$e at ${e.stackTrace.filter { "Matrix" in it.className }.take(4).map { "${it.fileName}:${it.lineNumber}" }}" }}")
        result.isFailure
    }
    check(failed.isEmpty()) { "MATRIX failed=$failed" }
    println("MATRIX cases=${names.size} named=${lab.named} neutral tables and records, no base, APK or image, NOT_GRANTED")
    GateReceipt.asked()?.write(cases.keys, passed)
}
