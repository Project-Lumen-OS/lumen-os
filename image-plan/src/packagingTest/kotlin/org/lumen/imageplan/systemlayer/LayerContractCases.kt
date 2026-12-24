// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.VersionCode
import org.lumen.imageplan.digest
import org.lumen.imageplan.publishedFlags
import org.lumen.tracks.imageanswers.AnswerRow

// Whether the words, the texts and the functions of a layer agree. What the real tables make of them is asked by matrixCheck. Here the code is asked alone, and then with a neutral recipe.

/** Every editor that takes words gets them from a neutral row, and every term has a value and a name of its own. */
internal fun layerContract(scratch: Path): String {
    for (editor in LayerEditors.every) editor.hands?.let { hands -> check((hands.terms + hands.all(null)).all { it.spelled(hands.text) != null }) { "${editor.word} hands on a word that its text cannot name" } }
    for (editor in LayerEditors.every.filter { it.hands != null && it.word !in LayerEditors.props }) (calls[editor.word] ?: error("${editor.word} takes words and has no neutral call here")).let { call -> runCatching { call.of(editor, scratch) }.onFailure { error("${editor.word}: $it") } }
    // A fact belongs to its model. Everything else has a value as soon as there are records, and only the UUID of an image names the base.
    val words = LayerWords(neutralModel(), records)
    for (term in LayerTerm.entries.filter { it.origin != LayerOrigin.FACT } - LayerTerm.BASE_SHA256) check(words.value(term) != null) { "nobody says what $term is" }
    for (text in LayerText.entries) LayerTerm.entries.filter { it.origin == LayerOrigin.FACT || it.origin == LayerOrigin.MODEL }.mapNotNull { it.spelled(text) }.let { all -> check(all.distinct().size == all.size) { "$text: two words with one name" } }
    check(AnswerRow.layer.takeLast(LayerState.entries.size).map { it.word } == LayerState.entries.map { "layer-${it.word}-rows" })
    return "editors=${LayerEditors.every.size} words=${LayerTerm.entries.size}"
}

private val records = LayerValues("neutral", "1.2.3", "202612170949", "a.b")

/**
 * One row for an editor that takes words, and the [files] that it finds. It is answered to its end with the flags of every public image, with none and with all of them, so that
 * the words, the text and the function are met together once without a base. An editor without words needs no such row: its function cannot get one.
 */
private class NeutralCall(val path: String, val value: String?, val sources: List<String>, val files: Map<String, String> = emptyMap()) {
    fun of(editor: LayerEditor, scratch: Path) {
        check(sources.size in editor.sources) { editor.word }
        val desk = LayerRowDesk(scratch).also { for ((path, text) in files) it.put("system/$path", text) }
        val facts = LayerTerm.entries.filter { it.origin == LayerOrigin.FACT }.associate { it.table!! to "neutral" }
        for (flags in publishedFlags.values.let { it + listOf(emptySet(), it.flatten().toSet()) }.distinct())
            editor.run(desk.call(path, value, sources.mapIndexed { index, text -> "input$index" to text.bytes() }), LayerWords(neutralModel(flags, facts), records))
    }
}

private val calls: Map<String, NeutralCall> = run {
    val (system, product, extension) = listOf(LayerPlaces.SYSTEM_PROPS, LayerPlaces.PRODUCT_PROPS, LayerPlaces.EXTENSION_PROPS)
    fun asked(value: String, rows: String, system: String = "", product: String = "") = NeutralCall(".", value, listOf(rows, "", "", ""), mapOf(LayerPlaces.SYSTEM_PROPS to system, LayerPlaces.PRODUCT_PROPS to product))
    val gate = "*\tprop-is\tsystem/$product\tfirst\tro.lumen.ota.gate\t0\tthe gate is @got@\n*\tprop-prefix-none\tsystem/$product\tfirst\tro.lumen.ota.\there is @0@\n*\tprop-lines\tsystem/$system\t${LayerPlaces.VERSION}\t{prefix}-{v}\t@got@ is another one\n"
    mapOf(
        "props-play6" to NeutralCall(".", "vname=1 build_id=b", listOf("*\tline\ta={vname}\n*\temit\tappend\t{sys}/$product\n", "", ""), mapOf(product to "p=1\n", extension to "e=1\n")),
        "props-block" to NeutralCall(product, "tag=t vname=1 build_id=b ota_channel=c", listOf("*\tline\ta={vname}\n*\temit\twrite\t{out}\n", "", "", "", ""), mapOf(product to "p=1\n")),
        "prop-lines" to NeutralCall(extension, null, listOf("*\tsetline\t{sys}/$extension\t^a=0$\ta=1\t1\n"), mapOf(extension to "a=0\n")),
        "public-asked" to NeutralCall(".", "neutral", listOf("*\tno-dir\tno @0@\t1\tnone\n", ""), mapOf(system to "")),
        "image-asked" to asked("codename=neutral", "*\tabsent\tno @0@\tsystem/none\n"),
        "image-asked-tag" to NeutralCall(".", "tag=neutral", listOf("*\tabsent\tno @0@\tsystem/none\n", "", ""), mapOf(system to "", product to "")),
        "image-asked-closed" to asked("prefix=n", gate, "${LayerPlaces.VERSION}=n-1.2.3\n", "ro.lumen.ota.gate=0\n"),
    )
}

/**
 * The error that stopped ten images in their stage: a text wants something that nobody hands on. It is planted in the code, in a row and in a text, and each time
 * it is known before a tree is read.
 */
internal fun layerContractFaults(scratch: Path, desk: (LayerDesk.() -> Unit) -> LayerDesk): String {
    val label = "u:object_r:system_file:s0"
    /** A neutral recipe with one more question, whose first input has these [lines]. */
    fun asking(vararg lines: String, included: String = "a", value: String = "codename={codename}", change: LayerDesk.() -> Unit = {}) = desk {
        files += listOf("verify.tsv" to (listOf("*\tneed\tbase\tnew\tin\tv\tbid\tcodename\tflags", "*\tflag\txgimi\tflags\t(.*,)?xgimi(,.*)?") + lines).joinToString("\n", postfix = "\n"), "a.tsv" to "$included\n", "b.txt" to "b\n", "c.tsv" to "c\n")
        rows += "verify|check|image-asked|.|old/verify.tsv,old/a.tsv,old/b.txt,old/c.tsv|-|-|-|-|$value"
        change()
    }
    fun plan(desk: LayerDesk) = LayerTables.load(desk.layer).resolve(desk.model)
    fun ask(desk: LayerDesk) = plan(desk).let { plan -> LayerContract.problems(plan).map { it.what } to runCatching { LayerInputs.load(LayerFiles(desk.checkout), plan) }.exceptionOrNull() }
    /** Exactly these problems. */
    fun finds(desk: LayerDesk, vararg wanted: String, code: VersionCode? = null, editor: LayerEditor? = null) =
        LayerContract.problems(plan(desk), code = code) { if (it == editor?.word) editor else LayerEditors[it] }.map { it.what }.let { found -> check(found == wanted.asList()) { "$found" } }
    fun line(condition: String, word: String) = "$condition\tline-in\tsystem/build.prop\tmissing: \tro.x={$word}"

    // The code: the editor of the image check no longer hands the statistics on, or it hands on a word that nobody has a value for.
    val editor = LayerEditors["image-asked"]!!
    val pairs = LayerHands.pairs(LayerText.CHECK, '|')
    fun other(hands: LayerHands) = LayerEditor(editor.word, editor.sources, editor.value, asks = true, many = true, hands = hands, run = LayerEditorsArm::image)
    val stats = asking(line("*", "statsapps"))
    finds(stats)
    finds(stats, "old/verify.tsv uses the word statsapps, and image-asked does not hand it on", editor = other(LayerHands(LayerText.CHECK, editor.hands!!.terms - LayerTerm.STATS_APPS, own = pairs)))
    finds(stats, "nobody says what BASE_SHA256 is, which image-asked hands on", editor = other(LayerHands(LayerText.CHECK, editor.hands.terms + LayerTerm.BASE_SHA256, own = pairs)))
    // A function cannot ask for a word. What it wants for itself stands in the hands, so every row without it is named, and a call of it is refused whatever the model is.
    val wanting = other(LayerHands(LayerText.CHECK, editor.hands.terms, wanted = "{prefix}-{v}", own = pairs))
    finds(stats, "image-asked reads the word prefix, and the row does not name it", editor = wanting)
    runCatching { calls.getValue(editor.word).of(wanting, scratch) }.exceptionOrNull().let { check(it is LayerEditRefused && it.message == "no word prefix") { "$it" } }

    // The image counts its version by another rule than the registry says. The block of the Play 6 has the other rule.
    val (marked, plain) = desk { files["x50_prop_pub.txt"] = "[system]\n+ro.x=@VC@\n" } to desk { files["play6.tsv"] = "*\tline\tro.x={vcode}\n*\temit\tappend\t{sys}/product/etc/build.prop\n"; rows.add(20, "logger|edit|props-play6|.|old/play6.tsv,old/conf.txt,old/more.cil|-|-|-|-|vname=1") }
    for ((sick, own) in listOf(marked to VersionCode.ORDERED, plain to VersionCode.UNMARKED)) for (rule in VersionCode.entries)
        finds(sick, *if ((rule == VersionCode.UNMARKED) == (own == VersionCode.UNMARKED)) emptyArray() else arrayOf("the texts of neutral count the version by the rule $own, and the registry has $rule"), code = rule)

    // One file cannot be a check in one row and a list of property edits in another one.
    desk { files["x50_prop_pub.txt"] = "+ro.x=1\n"; rows += "verify|check|image-asked|.|old/x50_prop_pub.txt,old/conf.txt,old/more.cil,old/again.rc|-|-|-|-|codename={codename}" }.let { sick -> check(LayerContract.problems(plan(sick)).any { "old/x50_prop_pub.txt" in it.what }) }

    // A row that names a word for its text, one that does not, and one that names what is no word there or what the records say.
    finds(asking(line("*", "name"), value = "codename={codename}|name=n"))
    finds(asking(line("*", "name")), "old/verify.tsv uses the word name, and image-asked does not hand it on")
    finds(asking(value = "codename={codename}|flags=x"), "check: a row names FLAGS, which nobody may choose")
    fun props(value: String) = desk { files["x50_prop_pub.txt"] = "+ro.x=@NAME@\n"; rows.add(16, "props|edit|props-word|product/etc/build.prop|-|-|-|-|-|$value") }
    finds(props("NAME=n"))
    for ((value, wrong) in listOf("MANIFEST=n" to "old/x50_prop_pub.txt uses the word NAME, and props-edits does not hand it on") + listOf("NAMES", "V", "STATSAPPS").map { "$it=n" to "edits: a row names $it, which is no word there" })
        LayerContract.problems(plan(props(value))).map { it.what }.let { found -> check(wrong in found) { "$wrong: $found" } }
    // A file behind a word is an input of the row like any other, and a fact that an editor hands on has to be there.
    finds(asking("*\tdie-lacks\t{propf}\tx\tno x", value = "codename={codename}|propf={PROPF}"), "old/verify.tsv reads the file x50_prop_pub.txt, which is no input of the row")
    finds(desk { files["block.tsv"] = "*\tline\ta=1\n*\temit\twrite\t{out}\n"; rows.add(20, "logger|edit|props-block|product/etc/build.prop|old/block.tsv,old/conf.txt,old/more.cil,old/again.rc,old/scale.rc|-|-|-|-|tag=t") }, "models.tsv has no word.LPROPF, which props-block hands on")
    // A channel is a device and a variant, and another device needs code.
    fun channel(name: String) = desk { files["update.txt"] = "a=1\n"; facts += "word.ota_channel" to name; rows += "verify|check|update-props|.|update.txt|-|-|-|-|{ota_channel}" }
    finds(channel("hb-test"))
    finds(channel("hb2-nogms"), "update properties: unknown channel hb2-nogms")

    // The facts about an ext4 image belong together, with the same bounds as in the order of the packer.
    fun ext4(vararg more: Pair<String, String>) = desk { facts += more }
    val (uuid, seed) = ("uuid" to "00000000-0000-0000-0000-000000000001") to ("word.hash_seed" to "s")
    finds(ext4(uuid, seed, "word.reserve" to "4096"))
    finds(ext4(uuid, "word.reserve" to "4096"), "an ext4 image needs it")
    finds(ext4(seed), "only an ext4 image has it")
    for (reserve in listOf("sixty", "-4096", "67108865", "1073745920")) finds(ext4(uuid, seed, "word.reserve" to reserve), "$reserve is no number of bytes that the packer can keep free")

    // A file that a later row reads as the base has it, and one that it needs in the tree.
    finds(desk { rows.add(20, "logger|remove|-|apex|-|-|-|-|-"); rows.add(21, "logger|edit|bluetooth|lib/hb_bt/x.so|-|0644|0|0|$label") }, "needs apex/com.android.btservices.apex as the base has it, and an earlier row changes it")
    finds(desk { rows += "verify|check|contexts|.|-|-|-|-|-|etc/stale/a" }, "needs etc/stale/a, which an earlier row takes away")

    // Every word and operation is read out of the file itself, under the condition of its row.
    val apps = "xgimi\tline-in\tsystem/build.prop\tmissing: \tro.lumen.stats.apps={statsapps}"
    ask(asking(apps)).let { check(it.first.isEmpty() && it.second == null) { "$it" } }
    ask(asking(apps, "*\tline-in\tsystem/build.prop\tmissing: \tro.x={nobody}")).let { check(it.first == listOf("old/verify.tsv uses the word nobody, and image-asked does not hand it on") && it.second == null) { "$it" } }
    ask(asking(apps, "!xgimi\tline-in\tsystem/build.prop\tmissing: \tro.x={nobody}")).let { check(it.first.isEmpty() && it.second == null) { "$it" } }
    ask(asking(apps, "*\tline-out\tx")).let { check(it.first == listOf("old/verify.tsv has the operation line-out, which no function knows")) { "$it" } }
    // The release name: where a check looks for it and where the recipe writes it.
    val (system, product) = LayerPlaces.SYSTEM_PROPS to LayerPlaces.PRODUCT_PROPS
    fun named(section: String) = asking("*\tprop-lines\tsystem/$system\t${LayerPlaces.VERSION}\t{v}\tthe name is @got@").also { it.files["x50_prop_pub.txt"] = "$section\n+${LayerPlaces.VERSION}=@V@\n"; it.write() }
    ask(named("[system]")).let { check(it.first.isEmpty() && it.second == null) { "$it" } }
    ask(named("[product]")).let { check(it.first == listOf("old/verify.tsv looks for ${LayerPlaces.VERSION} in $system, and the recipe writes it into $product") && it.second == null) { "$it" } }
    // Every way in which a text can look for it or write it, and what is neither.
    fun places(text: LayerText, vararg lines: String) = LayerTexts.read(text, "text", lines.joinToString("\n", postfix = "\n") { it.replace(';', '\t') }.toByteArray()).uses.release
    val key = LayerPlaces.VERSION
    for (line in listOf("prop-is;system/a;last;$key;x;m", "prop-in;system/a;last;$key;x;m", "prop-starts;system/a;last;$key;x;m", "prop-re;system/a;last;$key;x;m", "prop-lines;system/a;$key;x;m", "line-in;system/a;m;ro.x=1;$key=x", "lines-all;system/a;m;$key=x"))
        check(places(LayerText.CHECK, "*;$line") == mapOf("a" to "*")) { line }
    for (line in listOf("prop-none;system/a;last;m;$key", "prop-is;system/a;last;${key}_code;x;m", "version-code;system/a;x", "line-in;system/a;m;#$key=x")) check(places(LayerText.CHECK, "*;$line").isEmpty()) { line }
    check(places(LayerText.CHECK, "*;flag;pub;flags;(.*,)?pub(,.*)?", "pub;prop-lines;system/a;$key;x;m", "!pub;prop-lines;system/b/c.prop;$key;x;m") == mapOf("a" to "pub", "b/c.prop" to "!pub"))
    check(places(LayerText.PUBLIC, "*;last-prop;m;a;$key:x", "*;last-prop;m;b;ro.x:1") == mapOf("a" to "*"))
    check(places(LayerText.EDITS, "[system]", "+$key=@V@", "[product]", "-$key", "+${key}_code=1") == mapOf(system to "*") && places(LayerText.EDITS, "[product]", "$key=1") == mapOf(product to "*"))
    check(places(LayerText.BLOCK, "pub;line;$key=x", "*;emit;append;{sys}/a", "*;line;ro.x=1", "*;line;$key=x", "*;emit;write;{out}", "*;setline;{sys}/b;^x$;$key=x;1") == mapOf("a" to "pub", LayerEditBlock.OUT to "*", "b" to "*"))

    // The same behind an include. The check around it lends its flags and its words, and only the ones that it has made by then.
    fun wrong(what: String?, included: String, vararg lines: String = arrayOf("*\tinclude\ta.tsv")) = ask(asking(*lines, included = included)).let { check(it.first == listOfNotNull(what) && it.second == null) { "$included: $it" } }
    wrong(null, line("*", "statsapps"))
    wrong("old/a.tsv uses the word nobody, and image-asked does not hand it on", line("*", "nobody"))
    wrong("old/a.tsv uses the word stats_apps, and image-asked does not hand it on", line("*", "stats_apps"))
    wrong("old/a.tsv has the operation line-out, which no function knows", "*\tline-out\tx")
    wrong("old/a.tsv includes c.tsv, and another check includes it", "*\tinclude\tc.tsv")
    wrong("old/verify.tsv reads the file d.tsv, which is no input of the row", "a", "*\tinclude\td.tsv", apps)
    wrong(null, "*\tline-out\tx", "!xgimi\tinclude\ta.tsv", apps)
    val lent = "xgimi\tlet\town\tx"
    wrong(null, line("xgimi", "own"), lent, "*\tinclude\ta.tsv")
    wrong(null, line("*", "own"), lent, "xgimi\tinclude\ta.tsv")
    wrong("old/a.tsv uses the word own, and image-asked does not hand it on", line("*", "own"), lent, "*\tinclude\ta.tsv")
    wrong("old/a.tsv uses the word own, and image-asked does not hand it on", line("xgimi", "own"), "*\tinclude\ta.tsv", lent)
    // In one check too: a word that is made under both answers of a flag is always there, and none is there before its row.
    val open = "*\tflag\tpublic\tv\t[0-9.]+"
    wrong(null, "a", open, "public\tlet\town\tx", "!public\tlet\town\ty", line("*", "own"))
    wrong("old/verify.tsv uses the word own, and image-asked does not hand it on", "a", open, "public\tlet\town\tx", line("*", "own"))
    wrong("old/verify.tsv uses the word own, and image-asked does not hand it on", "a", line("*", "own"), "*\tlet\town\tx")
    // A later row can turn the flag on under which a word was made, and then nobody has made it.
    wrong("old/verify.tsv uses the word mine, and image-asked does not hand it on", "a", "*\tflag\tlate\tv\tnever", "late\tlet\tmine\tx", "*\tflag\tlate\tv\t.*", line("late", "mine"))
    wrong(null, "a", "*\tflag\tlate\tv\tnever", "*\tflag\tlate\tv\t.*", "late\tlet\tmine\tx", line("late", "mine"))
    // A row that no function could answer is refused with its line as soon as the file is there, whether the model asks it or not.
    var refused = 0
    fun never(what: String, desk: LayerDesk) {
        check(what in ask(desk).first) { "$what: ${ask(desk).first}" }
        runCatching { LayerContract.require(plan(desk)) }.exceptionOrNull().let { check(it is LayerRefused && it.issue == LayerIssue.CONTRACT) { "$what: $it" } }
        refused++
    }
    for ((row, what) in listOf("nosuch\tline-in\tsystem/build.prop\tm\tx" to "no flag nosuch", "xgimi,!nosuch\tline-in\tsystem/build.prop\tm\tx" to "no flag !nosuch", "*\tprop-is\tsystem/build.prop\tfirst" to "another number of arguments",
        "*\tprop-is\tsystem/build.prop\tmiddle\tk\tv\tm" to "no way middle to read a property", "!xgimi\trun\ta\tb\tnope.py" to "unknown program nope.py", "*\tcheck\tnope.py\tx" to "unknown program nope.py", "*\tflag\ta\tflags" to "another number of arguments",
        "*\tnames\tstart\t.apk\tm" to "no way start to look for a name", "*\trc-on\tx.rc\tnone\tx\tm" to "no way none to ask the triggers", "*\tfindall\tx\ty\tmixed\tz\tm" to "no order mixed", "*\tapk-dex\tsome\tm\tx" to "no code some", "*\town-apks\tx\tc.tsv\tother" to "unknown packages other")) {
        never("old/verify.tsv: verify.tsv line 3: $what", asking(row, apps))
        never("old/a.tsv: a.tsv line 1: $what", asking("*\tinclude\ta.tsv", included = row))
    }
    never("old/a.tsv: a.tsv line 1: no flag late", asking("*\tinclude\ta.tsv", "*\tflag\tlate\tv\t.*", "*\tinclude\ta.tsv", included = line("late", "v")))
    never("old/verify.tsv: verify.tsv line 4: no flag own", asking("*\tinclude\ta.tsv", line("own", "v"), included = "*\tflag\town\tv\t.*"))
    never("old/a.tsv: a.tsv line 1: no flag late", asking("*\tinclude\ta.tsv", "*\tflag\tlate\tv\t.*", included = line("late", "v")))
    return "refused=$refused"
}
