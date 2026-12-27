// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.AppPlaces
import org.lumen.imageplan.Here
import org.lumen.imageplan.PACKAGES
import org.lumen.imageplan.PackageIdentity
import org.lumen.imageplan.Planner
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.Profile
import org.lumen.imageplan.PublishedCodes
import org.lumen.imageplan.Registry
import org.lumen.imageplan.imagepolicy.ImagePolicy
import org.lumen.imageplan.packinputs.Desk
import org.lumen.imageplan.packinputs.InputsLab
import org.lumen.imageplan.packinputs.PackInputsIssue
import org.lumen.imageplan.packinputs.PackReviews
import org.lumen.imageplan.planted
import org.lumen.imageplan.publishedPackages
import org.lumen.imageplan.released
import org.lumen.imageplan.systemlayer.LayerDesk
import org.lumen.imageplan.systemlayer.LayerFiles
import org.lumen.imageplan.systemlayer.LayerIssue
import org.lumen.imageplan.systemlayer.LayerTables
import org.lumen.imageplan.systemlayer.LayerTools
import org.lumen.imageplan.systemlayer.modelFile

// Faults of every kind in the neutral tables of LayerDesk, more than one at a time, and all of them have to be named with their lines
// in one run. Then the neutral base of PackInputsTest for the trees. No real table, base, package or record is read here.
private const val MODEL = "g0111"
/** Another real model with the same recipe and the same apps. */
private const val SECOND = "h0061"

private class MatrixLab(val module: Path, private val scratch: Path) {
    /** The packages of the real models, see [publishedPackages]. */
    val table: Path = publishedPackages(module, scratch)
    private val planner = Planner.load(module)
    val own = planner.registry.model(MODEL)
    private val layout = AppLayout.resolve(planner, MODEL)
    val packages = layout.entries.map { it.path }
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
    fun desk(change: LayerDesk.() -> Unit = {}) = LayerDesk(fresh(), layout, module.parent).apply { image() }.apply(change).write().also { Files.writeString(it.layer.resolve("FORMAT.md"), "neutral\n") }

    fun LayerDesk.image() { facts += listOf("uuid" to "neutral:{tag}:{bid}:{base_sha256}", "tag" to "neutral-{v}", "epoch" to "1", "budget" to "4096") }

    /** Another word [key] about the projector [id] itself, not about its image. */
    fun LayerDesk.says(key: String, value: String, id: String = MODEL) = modelFile(checkout, id).let { file -> Files.writeString(file, Files.readString(file).planted("[device]\n", "[device]\n$key = '$value'\n")) }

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

    class Answer(val report: MatrixReport, val models: List<MatrixModel>, val unasked: List<String>)
    /** The models beside the tables of [desk] against them. [layouts] says where their apps lie. */
    fun ask(desk: LayerDesk, layouts: ((Profile) -> AppLayout)? = null): Answer {
        val planner = Planner(Registry.load(desk.module), AppPlaces.load(module))
        val report = MatrixReport(planner.registry.planned())
        val check = MatrixCheck(desk.layer, fresh(), planner.registry, layouts ?: { AppLayout.resolve(planner, it.id) }, report)
        return Answer(report, check.run(), check.unasked)
    }

    /** A question that no base answers with yes. */
    fun LayerDesk.nobody(name: String) {
        rows.add(rows.size - 1, "$name|present|-|etc/none.$name|-|-|-|-|-")
    }

    /** Exactly these problems in problems.tsv, with their models, and trees for exactly the models of these numbers. */
    fun expect(answer: MatrixRunner.Answer, trees: Set<Int> = setOf(0, 1), vararg wanted: List<Any?>) {
        val names = listOf(MODEL, SECOND)
        val left = answer.rows.toMutableList()
        for ((issue, table, line, word, models) in wanted) {
            val hit = left.firstOrNull { it[0] == "$issue" && it[1] == (if (models == BOTH) names.joinToString(",") else models) && it[2] == (table ?: "-") && it[3] == "${line ?: "-"}" && "$word" in it[4] }
            check(hit != null) { "no $issue $table $line $word for $models in ${answer.rows}" }
            left -= hit
        }
        check(left.isEmpty()) { "nobody planted $left" }
        check(answer.trees.map { it[0] } == trees.sorted().map(names::get) && answer.passed == wanted.isEmpty()) { "trees of ${answer.trees.map { it[0] }}" }
        named += wanted.size
    }

    /** Exactly these problems, each with its table, its line and a word of its text. */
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

/** Both models in one row of the answer. */
private const val BOTH = "both"

/** Two models with one neutral base, one recipe and one module, and what matrixStage leaves about them. The other models are there too, and nobody asks for them. */
private class MatrixRunner(private val matrix: MatrixLab) {
    val lab = InputsLab(matrix.module, matrix.fresh(), packages = matrix.table)
    val names = listOf(MODEL, SECOND)

    class Answer(val passed: Boolean, val rows: List<List<String>>, val trees: List<List<String>>, val skipped: List<String>)

    /** The review of this desk is the one of the first model. Nobody has looked at the second one, whose words are those of the first but for a file of its own with the same text. */
    fun desk(recipe: LayerDesk.() -> Unit = {}, base: (MutableMap<String, Pair<Node, String?>>) -> Unit = {}): Desk {
        lateinit var layer: LayerDesk
        val desk = lab.desk(MODEL, recipe = { layer = this; recipe() }, change = base)
        val checkout = desk.module.parent
        Files.copy(checkout.resolve("old/x50_model_prop.txt"), checkout.resolve("old/second_model_prop.txt"))
        layer.sister(SECOND, "word.MPROPF" to "old/second_model_prop.txt")
        Files.writeString(layer.layer.resolve(LayerTables.planFile(SECOND)), runCatching { LayerTables.load(layer.layer).resolve(SECOND).text }.getOrDefault("layer-plan\t2\n"))
        return desk
    }
    /** The tables of the first model alone, with everything that matrixCheck asks for. */
    fun tables(): Path = matrix.run { lab.desk(MODEL, recipe = { image() }).tables() }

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

class MatrixTest {
    @TempDir lateinit var scratch: Path
    private val lab by lazy { MatrixLab(Here.module, scratch.toRealPath()) }

    @Test fun sound(): Unit = lab.run {
        val answer = ask(desk())
        expect(answer)
        check(answer.models.single().profile.id == MODEL && answer.unasked.isEmpty())
    }

    // A model with the name of an earlier one. It is named, and nobody asks for it any more. What is wrong with a third model is found in the same run.
    @Test fun oneName(): Unit = lab.run {
        val desk = desk()
        desk.sister("third000", "word.MPROPF" to "old/conf.txt", "tag" to "third-{v}", "word.PRODUCT" to "a-{NOBODY}")
        desk.sister("twin000", "tag" to "twin-{v}")
        val answer = ask(desk)
        val rows = answer.report.rows().map { it.split('\t') }
        check(rows.single { "twin000" in it[1] } == listOf("DUPLICATE", "twin000", "-", "-", "devices/twin000/model.toml: word.MPROPF is that of $MODEL too")) { "$rows" }
        check(rows.single { it[0] == "WORD" }.let { it[1] == "third000" && it[2] == "devices/third000/model.toml" && "{NOBODY}" in it[4] }) { "$rows" }
        // The first model is as sound as before, and nobody says that an input is unused which only the twin may have taken.
        check(rows.none { MODEL in it[1] || it[0] == "UNUSED" } && answer.models.map { it.profile.id }.let { MODEL in it && "twin000" !in it }) { "$rows" }
        check(answer.unasked.any { it.startsWith("twin000: ") } && "what no model uses" in answer.unasked) { "${answer.unasked}" }
        named += 2
    }

    @Test fun rows(): Unit = lab.run {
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
        check(answer.models.isEmpty() && answer.unasked.any { MODEL in it }) { "${answer.unasked}" }
    }

    @Test fun places(): Unit = lab.run {
        val home = packages.first { it.startsWith("priv-app/LumenHome/") }
        val desk = desk {
            add("below", "file|-|etc/scale.rc/below.conf|conf.txt|0644|0|0|u:object_r:system_file:s0")
            add("package", "append|-|$home|more.cil|-|-|-|-")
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
                add("$name-line", "line|-|etc/$name.cil|-|-|-|-|-|x")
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
            *listOf("more", "line", "ask").map { listOf(MatrixIssue.ORDER) + place("off-$it") + "etc/off.cil was removed by neutral.tsv line ${desk.at(desk.row("off-rm")).second}" }.toTypedArray())
        // The list of the privileged apps rests on everything before it.
        val behind = desk { add("late", "remove|-|etc/old.conf|-|-|-|-|-"); rows.add(rows.removeAt(rows.size - 2)) }
        expect(ask(behind), listOf(LayerIssue.EDITS) + at(behind.at(behind.row("list"))).toList() + "")
    }

    @Test fun conditions(): Unit = lab.run {
        val desk = desk()
        val never = desk.at(desk.row("keys")).also { edit(it.first, it.second, "install", "install,!install") }
        val nobody = desk.at(desk.row("start")).also { edit(it.first, it.second, "install", "other") }
        desk.review()
        val answer = ask(desk)
        val seen = answer.report.rows().map { it.split('\t') }
        // Both rows are there for nobody, and one of them can never be.
        for (place in listOf(never, nobody)) check(seen.any { it[0] == "UNUSED" && it[3] == "${place.second}" }) { "$seen" }
        check(seen.single { it[0] == "CONDITION" }[3] == "${never.second}")
    }

    @Test fun facts(): Unit = lab.run {
        val file = "devices/$MODEL/model.toml"
        expect(ask(desk { facts.removeAll { it.first in setOf("epoch", "budget", "tag") }; facts += listOf("word.NAME" to "-{NAME}", "word.PRODUCT" to "a-{NOBODY}") }), listOf(MatrixIssue.FACT, file, null, "no epoch"), listOf(MatrixIssue.FACT, file, null, "no budget"),
            listOf(MatrixIssue.WORD, file, null, "stands for itself"), listOf(MatrixIssue.WORD, file, null, "{NOBODY}"), listOf(LayerIssue.CONTRACT, file, null, "{tag}"),
            // Nothing in the neutral tables takes these two words.
            listOf(LayerIssue.UNUSED, null, null, "word.NAME of $MODEL, word.PRODUCT of $MODEL"))
        fun LayerDesk.fact(key: String, value: String) = facts.replaceAll { (name, said) -> name to if (name == key) value else said }
        expect(ask(desk { facts += listOf("word.MODEL" to "G0100", "cluster" to "65536"); fact("uuid", "00000000-0000-0000-0000-000000000001") }), listOf(MatrixIssue.FACT, file, null, "G0100"),
            listOf(MatrixIssue.FACT, file, null, "with erofs"), listOf(MatrixIssue.FACT, file, null, "ext4 has no clusters"),
            // What the tables themselves say about such a model, each fact for itself.
            *listOf("hash_seed", "reserve").map { listOf(LayerIssue.CONTRACT, file, null, "word.$it: an ext4 image needs it") }.toTypedArray(), listOf(LayerIssue.UNUSED, null, null, "word.MODEL"))
        // A model without a base cannot be read at all, and neither can one with a base that nobody recorded.
        for (change in listOf<LayerDesk.() -> Unit>({ facts.removeAll { (key, _) -> key == "base" } }, { fact("base", "other") })) {
            val answer = ask(desk(change))
            check(answer.report.problems.first().run { issue == LayerIssue.VALUE && model == MODEL && "base" in what } && answer.unasked.any { MODEL in it }) { "${answer.report.rows()}" }
        }
        // A budget that is no number is one problem and not two.
        expect(ask(desk { fact("budget", "0x10") }), listOf(LayerIssue.VALUE, null, null, "$file: [image] budget is 0x10"))
        // The projector says which container it is.
        expect(ask(desk().also { it.says("image_fs", "ext4") }), listOf(MatrixIssue.FACT, file, null, "with ext4 is a text with words"))
        // The vendor of a second one has other programs than its base.
        val two = desk().also { it.sister("other000", "word.MPROPF" to "old/conf.txt", "tag" to "other-{v}"); it.says("abi", "arm32", "other000") }
        val mixed = ask(two).report.rows().map { it.split('\t') }
        check(mixed.single { it[0] == "ABI" }.let { it[1] == "other000" && it[2] == "devices/other000/model.toml" && "arm32 programs" in it[4] }) { "$mixed" }
        // A stock kernel without userfaultfd below a base for one that has it. What nobody has read is no fault, and what nobody says is one.
        fun kernel(said: String?) = desk { facts.removeAll { it.first == "uffd" }; if (said != null) facts += "uffd" to said }
        expect(ask(kernel("no")), listOf(MatrixIssue.KERNEL, file, null, "the other garbage collector"))
        expect(ask(kernel("unread")))
        expect(ask(kernel(null)), listOf(MatrixIssue.FACT, file, null, "no uffd"))
        // The size of the clusters has one other value, and a model that does not say it has those of one block.
        expect(ask(desk { facts += "cluster" to "65536" }))
        expect(ask(desk { facts += "cluster" to "4096" }), listOf(LayerIssue.VALUE, null, null, "$file: [image] cluster is 4096"))
        // Nobody has reviewed the plan of the new model, and that is said with the file that it lacks.
        check(mixed.any { it[0] == "REVIEWED" && it[1] == "other000" && it[2] == "layer/plans/other000.tsv" }) { "$mixed" }
    }

    // What one text of a row asks for and nobody gives. The first one does not hide the second, and both have the line of the row.
    @Test fun needs(): Unit = lab.run {
        val desk = desk {
            files["verify.tsv"] = "*\tprop-is\tbuild.prop\tro.x={nobody}\n*\tline-out\tx\n"
            rows += "verify|check|image-asked|.|old/verify.tsv|-|-|-|-"
        }
        val row = at(desk.at(desk.row("verify"))).toList()
        expect(ask(desk), listOf(LayerIssue.CONTRACT) + row + "uses the word nobody", listOf(LayerIssue.CONTRACT) + row + "the operation line-out, which no function knows")
    }

    // Another plan than the reviewed one, with the line that differs, and a recipe that does not ask what questions.tsv wants of it.
    @Test fun reviewed(): Unit = lab.run {
        val changed = desk().also { sick -> sick.at(sick.row("empty")).let { edit(it.first, it.second, "\t0755\t", "\t0700\t") } }
        val row = "bin/neutral-empty - - 07"
        expect(ask(changed), listOf(LayerIssue.REVIEWED, "layer/plans/$MODEL.tsv", line(changed.plans, "\tbin/neutral-empty\t"), "the tables give \"empty - ${row}00 0 2000 u:object_r:neutral_exec:s0\", and the file has \"empty - ${row}55 "))
        expect(ask(desk { asked = listOf("roles|*|1") }), listOf(LayerIssue.CONTRACT, "layer/questions.tsv", 3, "has to ask roles 1 times, and it does so 0 times"))
        val surplus = desk { add("one", "check|roles|.|-|-|-|-|-|app/Old/Old.apk:a.b:plain"); asked = emptyList() }
        expect(ask(surplus), listOf(LayerIssue.CONTRACT) + at(surplus.at(surplus.row("one"))).toList() + "questions.tsv does not know it")
        // A line of the two tables that nobody can read, and rows about nobody. What rests on the questions is not asked then.
        val broken = desk().also { sick ->
            Files.writeString(sick.duties, Files.readString(sick.duties) + "roles\tneutral\t*\tonce\n")
            Files.writeString(sick.left, Files.readString(sick.left) + listOf("*\tdone", "!xgimi\topen", "!xgimmi\topen").joinToString("") { "neutral\t$it\tA sentence.\n" })
        }
        val answer = ask(broken)
        expect(answer, listOf(LayerIssue.VALUE, "layer/questions.tsv", 3, "questions.tsv line 3"), listOf(LayerIssue.VALUE, "layer/left.tsv", 7, "left.tsv line 7"),
            listOf(LayerIssue.UNUSED, "layer/left.tsv", 8, "no model takes this row"), listOf(LayerIssue.UNUSED, "layer/left.tsv", 9, "no model has the flag xgimmi"))
        check("$MODEL: whether its recipe asks every question" in answer.unasked) { "${answer.unasked}" }
    }

    // What all tables of the module say together, asked here of the neutral ones. They use little of what the code knows, and each thing that nobody uses is named.
    @Test fun module(): Unit = lab.run {
        fun ask(desk: LayerDesk): List<List<String>> {
            val report = MatrixReport(listOf(own))
            matrixModule(desk.module, listOf(own), listOf(LayerTables.load(desk.layer).plan(MODEL)), report)
            return report.rows().map { it.split('\t') }
        }
        val sound = ask(desk())
        // These tables name a base, and the module has no records of it.
        check(sound.single { it[0] == "FAILED" }.let { it[2] == "bases/neutral" && "NoSuchFile" in it[4] }) { "$sound" }
        /** The problems that the sound tables do not have. */
        fun more(issue: Any, table: String, what: String, model: String, rows: List<List<String>>) = (rows.filter { it[0] != "FAILED" } - sound.toSet()).let { new -> check(new.any { it[0] == "$issue" && it[1] == model && it[2] == table && what in it[4] }) { "no $issue $table $what in $new" }; named++; new }
        fun unused(table: String, what: String) = check(sound.any { it[0] == "UNUSED" && it[2] == table && what in it[4] }) { "$what: $sound" }.also { named++ }
        unused("layer/recipes", "an editor module-file,"); unused("layer/recipes", "an operation no-name,"); unused("layer/recipes", "a word RELEASE_NUMBER,")
        unused("layer/recipes", "an operation folder,"); unused("LayerTerm.kt", "a word BC_SHA,"); unused("layer/recipes", "an operation of check prop-is,"); unused("layer/FORMAT.md", "does not name `append`")
        check(sound.none { "an editor power-keys," in it[4] || "an operation append," in it[4] || "a word MPROPF," in it[4] }) { "$sound" }
        check(ask(desk().also { Files.writeString(it.layer.resolve("FORMAT.md"), "`append`\n") }).none { "`append`" in it[4] })
        // The recipe has no text that writes the release name or counts the version. One that does so is no problem, and one that does it in two files is.
        for (what in listOf("an image has ro.lumen.version once", "an image has the number of the version once")) check(sound.any { it[0] == "FACT" && it[1] == MODEL && what in it[4] && it[4].endsWith("[]") }) { "$sound" }
        fun release(vararg sections: String) = desk { files["x50_prop_pub.txt"] = sections.joinToString("") { "[$it]\n+ro.lumen.version=@V@\n+ro.lumen.version_code=@VC@\n" } }
        check(ask(release("system")).none { it[0] == "FACT" }) { "${ask(release("system"))}" }
        more("FACT", "layer/recipes/neutral.tsv", "ro.lumen.version once, and this recipe has it in [", MODEL, ask(release("system", "product")))
    }

    @Test fun layout(): Unit = lab.run {
        val answer = ask(desk()) { throw IllegalArgumentException("neutral refusal") }
        expect(answer, listOf(MatrixIssue.APPS, null, null, "neutral refusal"))
        check(answer.report.problems.single().run { model == MODEL && stock == null } && answer.models.isEmpty())
    }

    // The tree that is worked out without a delivery is the one of a real stage, and one that is refused stops no other.
    @Test fun trees(): Unit = lab.run {
        val runner = MatrixRunner(this)
        val real = runner.names.map { model -> runner.lab.desk(model).let { desk -> runner.lab.stage(desk); runner.lab.said(desk).filter { it[0] == "document" }.associate { it[1] to it[2] } } }
        val sound = runner.run()
        expect(sound)
        check(sound.passed && sound.trees.map { it[0] } == runner.names && sound.trees.zip(real).all { (tree, documents) -> tree[3] == documents["inventory.tsv"] && tree[4] == documents["declarations.tsv"] })
        // Each tree says whether it is the reviewed one. A checking build is made of it either way.
        check(sound.trees.map { it[5] } == listOf("every path is as reviews.tsv has it", "nobody has reviewed this model, reviews.tsv has no row for it")) { "${sound.trees}" }
        val other = runner.run { Files.writeString(it.module.parent.resolve("old/scale.rc"), "SCALED\n") }
        check(other.passed && other.trees[0][5].startsWith("reviews.tsv has another delta: 1 paths are new or have another content or attribute")) { "${other.trees}" }
        // A model that nobody knows is asked for.
        expect(runner.run(asked = runner.names + "g9999"), setOf(0, 1), listOf(MatrixIssue.NOT_DECLARED, null, null, "g9999", "-"))
        // Two questions that the tree fails: the first one does not hide the second, and what the rows behind them do is worked out all the same.
        var layer: LayerDesk? = null
        val asked = runner.run(runner.desk({ layer = this; nobody("one"); nobody("two") }))
        fun line(tag: String) = layer!!.run { at(row(tag)).second }
        expect(asked, emptySet(), *listOf("one", "two").map { listOf(LayerIssue.NODE_MISSING, "layer/recipes/neutral.tsv", line(it), "", BOTH) }.toTypedArray())
        // Without the base there is an answer too.
        expect(runner.run { it.inputs -= "base-neutral" }, emptySet(), listOf(PackInputsIssue.MISSING, null, null, "the input base-neutral of inputs.lock", BOTH))
        // Nor is a release worked out that the registry does not allow.
        expect(runner.run { it.version = "1.0.12"; it.commit = "0123456789".repeat(4) }, emptySet(), *runner.names.map { listOf(PackInputsIssue.RELEASE, null, null, "1.0.12 for $it: ", it) }.toTypedArray())
    }

    // Every question that the stage asks before it writes something. The base is the same for all of its models, and so is what is wrong with it. One refusal does not hide another.
    @Test fun questions(): Unit = lab.run {
        val runner = MatrixRunner(this)
        fun wrong(issue: Any, word: String = "", table: String? = null, line: Int? = null) = listOf(issue, table, line, word, BOTH)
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
        // Two files that the build makes or fetches are not there. Both are named with their lines, for both models, and what rests on the layer stands in the log.
        val lacks = runner.run(runner.desk({ layer = this; replace(row("conf"), "|conf.txt|", "|inputs/neutral-1|"); replace(row("again"), "|again.rc|", "|made/arm32-legacy/Neutral.odex|") }))
        expect(lacks, emptySet(), at("conf").let { (table, line) -> wrong(LayerIssue.OBJECT_MISSING, "inputs/neutral-1: not fetched, see inputs.lock", table, line) },
            at("again").let { (table, line) -> wrong(LayerIssue.OBJECT_MISSING, "made/arm32-legacy/Neutral.odex: no task has made it", table, line) })
        check(lacks.skipped == runner.names.sorted().map { "$it: its review and the attributes of its new directories" }) { "${lacks.skipped}" }
        // What the policy refuses in a tree: each thing in a row of its own, for the reader of problems.tsv.
        val strict = object : LayerTools by LayerDesk.Tools { override fun policy(files: LayerFiles) = LayerTools.Real.policy(files) }
        val ruled = runner.run(tools = strict) { desk ->
            val directory = Files.createDirectories(desk.module.parent.resolve(ImagePolicy.DIRECTORY))
            Files.writeString(directory.resolve(ImagePolicy.RULES), "image-policy\t1\nrule\tkind\tsubject\twant\twrite\twhy\nneutral\tno-name\tagain.* scale.*\t-\t-\tnobody may have it\n")
            Files.writeString(directory.resolve(ImagePolicy.EXCEPTIONS), "image-policy-exceptions\t1\nrule\tscope\tpath\tmatch\twant\treason\n")
        }
        // The policy says for which model it speaks, so each one has rows of its own.
        expect(ruled, emptySet(), *runner.names.flatMap { model -> listOf("again", "scale").map { listOf(LayerIssue.POLICY, null, null, "neutral $model - /system/etc/$it.rc: nobody may have it (image-plan/policy/rules.tsv line 3)", model) } }.toTypedArray())
        // An inventory without a file is wrong for three questions, and each of them says so.
        val three = runner.run(runner.desk({ layer = this })) { it.named("inventory.tsv") { all -> all.removeAll { row -> row.startsWith("system/build.prop\t") } } }
        expect(three, emptySet(), wrong(PackInputsIssue.LIST_NODE_MISSING), wrong(PackInputsIssue.CENSUS_NODE), at("props").let { (table, line) -> wrong(LayerIssue.NODE_MISSING, "", table, line) })
    }

    // The task that writes the drafts. The module keeps what it says.
    @Test fun draft(): Unit = lab.run {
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
        check(rows.size == 2 && rows.single { it[0] == sound[0] } == sound) { "$rows" }
        // With both rows in the module every tree is the reviewed one.
        Files.copy(out.resolve(PackReviews.TABLE), desk.document(PackReviews.TABLE), StandardCopyOption.REPLACE_EXISTING)
        check(runner.run(desk).trees.all { it[5] == "every path is as reviews.tsv has it" })
        // A model that cannot be worked out is named, and the other one has its draft.
        val sick = runner.desk()
        val half = fresh().resolve("out")
        check(!reviewDraft(sick.module, sick.order, half, "$MODEL,g0063", LayerDesk.Tools) {} || Files.notExists(half.resolve("g0063")))
        named++
    }

    // A model that nobody can read is left out with what is wrong in its file, and the others are asked. So it is with a package that a model lacks.
    @Test fun registry(): Unit = lab.run {
        val runner = MatrixRunner(this)
        /** The lists of the owner about this model without the one that says where it may be installed. */
        fun undecided(module: Path) = modelFile(module.parent, "g0063").let { Files.writeString(it, Files.readString(it).released("install")) }
        val module = runner.tables()
        Files.writeString(module.resolve("layer/spare.tsv"), "spare\n")
        undecided(module)
        var rows = found(module)
        check(rows.single { it[0] == "MODEL" }.let { it[1] == "g0063" && "devices/g0063/model.toml: [release] install: no line for" in it[4] }) { "$rows" }
        // Its packages are not those of a stranger.
        check(rows.none { it[0] == "NOT_DECLARED" }) { "$rows" }
        named++
        // The images of the others are worked out all the same.
        expect(runner.run { undecided(it.module) }, setOf(0, 1), listOf(MatrixIssue.MODEL, null, null, "install: no line for", "g0063"))
        /** What the matrix finds with another table of the packages. */
        fun packages(change: (List<String>) -> List<String>) = found(runner.tables(), fresh().resolve(PACKAGES).also { Files.write(it, change(Files.readAllLines(table))) })
        // A model without a package of one app, one that two packages want, and a package for a model that nobody has.
        rows = packages { all -> all.map { if (it.startsWith("Miracast-every\t")) it.replace("g0063,", "") else it } }
        check(rows.single { it[0] == "APPS" }.let { it[1] == "g0063" && "its packages: there is no package of LumenMiracast for g0063" in it[4] }) { "$rows" }
        rows = packages { all -> all.map { if (it.startsWith("Projector-g0063\t")) it.replaceAfterLast('\t', "g0063,g0067") else it } }
        check(rows.single { it[0] == "APPS" }.let { it[1] == "-" && "g0067 gets Projector-g0063 and Projector-g0067 as LumenProjector" in it[4] }) { "$rows" }
        rows = packages { all -> all.map { if (it.startsWith("Miracast-every\t")) "$it,g9999" else it } }
        check(rows.single { it[0] == "NOT_DECLARED" }.let { "packages for g9999, which is no model" in it[4] }) { "$rows" }
        // Another version of an app. The models are asked with it, and it is lower than the published one.
        rows = packages { all -> all.map { it.replaceFirst("\torg.lumen.miracast\t112\t1.0.12\t", "\torg.lumen.miracast\t1\t1.0\t") } }
        check(rows.filter { it[0] == "CODE" }.let { all -> all.isNotEmpty() && all.all { "LumenMiracast has the version code 1," in it[4] } }) { "$rows" }
        // A row that nobody can read has its line, and then no model has its packages.
        rows = packages { all -> all.take(1) + all[1].substringBeforeLast('\t') + all.drop(2) }
        check(rows.single { it[0] == "APPS" }.let { "packages.tsv line 2: 6 cells are needed" in it[4] }) { "$rows" }
        named += 5
    }

    // A package that is not there, or that is not the one of apps.tsv. What else is wrong is still found.
    @Test fun packages(): Unit = lab.run {
        val runner = MatrixRunner(this)
        /** The packages without some, or with another content of one. */
        fun moved(change: (Path) -> Unit) = { desk: Desk -> desk.apps = runner.lab.copyOfBundle().also(change) }
        expect(runner.run(change = moved { Files.delete(it.resolve("Keyboard-every.apk")) }), emptySet(), listOf(PackInputsIssue.MISSING, null, null, "the package Keyboard-every.apk of LumenKeyboard", BOTH))
        // One that neither model takes.
        expect(runner.run(change = moved { Files.delete(it.resolve("TvInput-hb.apk")) }))
        expect(runner.run(change = moved { all -> all.resolve("Keyboard-every.apk").let { Files.write(it, Files.readAllBytes(it) + 0) } }), emptySet(), listOf(PackInputsIssue.VALUE, null, null, "Keyboard-every.apk is not the package of apps.tsv", BOTH))
        // Other bytes are another image and no problem. The tree says that nobody has looked at it.
        val other = runner.run(change = moved { runner.lab.repack(it, "Keyboard-every") })
        check(other.passed && other.trees[0][5].startsWith("reviews.tsv has another delta: 1 paths")) { "${other.trees}" }
        val foreign = object : LayerTools by LayerDesk.Tools { override fun identity(apk: Path) = if (apk.fileName.toString() == "Keyboard-every.apk") PackageIdentity("org.lumen.other", 1, "1.0") else null }
        var layer: LayerDesk? = null
        expect(runner.run(runner.desk({ layer = this; nobody("one") }), tools = foreign), emptySet(), listOf(PackInputsIssue.PACKAGE_VERSION, null, null, "LumenKeyboard is org.lumen.other", BOTH),
            listOf(LayerIssue.NODE_MISSING, "layer/recipes/neutral.tsv", layer!!.at(layer!!.row("one")).second, "", BOTH))
        named++
    }

    // The version codes that went out against those of today. A fall that its row states waits for the owner, and every other one is a problem with the models that would get it.
    @Test fun codes(): Unit = lab.run {
        val runner = MatrixRunner(this)
        val real = Files.readAllLines(this.module.resolve(PublishedCodes.TABLE))
        fun line(start: String) = "${real.indexOfFirst { it.startsWith(start) } + 1}".also { check(it != "0") { start } }
        fun sick(change: (List<String>) -> List<String>): List<List<String>> {
            val own = runner.tables()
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
        val none = runner.tables().also { Files.delete(it.resolve(PublishedCodes.TABLE)) }
        check(found(none).single { it[2] == PublishedCodes.TABLE }[0] == "FAILED")
        named += 6
    }
}
