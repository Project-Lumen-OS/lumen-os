// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.VersionCode
import org.lumen.imageplan.digest
import org.lumen.imageplan.imageanswers.AnswerRow
import org.lumen.imageplan.publishedFlags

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

private val calls: Map<String, NeutralCall> = LayerPlaces.PRODUCT_PROPS.let { product ->
    mapOf(
        "props-play6" to NeutralCall(product, "vname=1 build_id=b", listOf("*\tline\ta={vname}\n", ""), mapOf(product to "p=1\n")),
        "props-block" to NeutralCall(product, "tag=t vname=1 build_id=b ota_channel=c", listOf("*\tline\ta={vname}\n", ""), mapOf(product to "p=1\n")),
        "image-asked" to NeutralCall(".", "prefix=n", listOf("*\tprop-is\t$product\tp={prefix}-{v}\n"), mapOf(product to "p=n-1.2.3\n")),
    )
}

/**
 * The error that stopped ten images in their stage: a text wants something that nobody hands on. It is planted in the code, in a row and in a text, and each time
 * it is known before a tree is read.
 */
internal fun layerContractFaults(desk: (LayerDesk.() -> Unit) -> LayerDesk): String {
    val label = "u:object_r:system_file:s0"
    /** A neutral recipe with one more question, whose first input has these [lines]. */
    fun asking(vararg lines: String, value: String = "name=n") = desk {
        files += listOf("verify.tsv" to (listOf("*\tabsent\tsome/file") + lines).joinToString("\n", postfix = "\n"), "a.txt" to "a=1\n")
        rows += "verify|check|image-asked|.|old/verify.tsv,old/a.txt|-|-|-|-|$value"
    }
    fun plan(desk: LayerDesk) = LayerTables.load(desk.layer).resolve(desk.model)
    fun ask(desk: LayerDesk) = plan(desk).let { plan -> LayerContract.problems(plan).map { it.what } to runCatching { LayerInputs.load(LayerFiles(desk.checkout), plan) }.exceptionOrNull() }
    /** Exactly these problems. */
    fun finds(desk: LayerDesk, vararg wanted: String, code: VersionCode? = null, editor: LayerEditor? = null) =
        LayerContract.problems(plan(desk), code = code) { if (it == editor?.word) editor else LayerEditors[it] }.map { it.what }.let { found -> check(found == wanted.asList()) { "$found" } }
    fun line(condition: String, word: String) = "$condition\tprop-is\tbuild.prop\tro.x={$word}"

    // The code: the editor of the image check no longer hands the version on, or it hands on a word that nobody has a value for.
    val editor = LayerEditors["image-asked"]!!
    val pairs = LayerHands.pairs(LayerText.CHECK, '|')
    fun other(hands: LayerHands) = LayerEditor(editor.word, editor.sources, editor.value, asks = true, many = true, hands = hands, run = LayerEditorsArm::image)
    val version = asking(line("*", "v"))
    finds(version)
    finds(version, "old/verify.tsv uses the word v, and image-asked does not hand it on", editor = other(LayerHands(LayerText.CHECK, editor.hands!!.terms - LayerTerm.VERSION, own = pairs)))
    finds(version, "nobody says what BASE_SHA256 is, which image-asked hands on", editor = other(LayerHands(LayerText.CHECK, editor.hands.terms + LayerTerm.BASE_SHA256, own = pairs)))

    // The image counts its version by another rule than the registry says. The block of the Play 6 has the other rule.
    val (marked, plain) = desk { files["x50_prop_pub.txt"] = "[system]\n+ro.x=@VC@\n" } to desk { files["play6.tsv"] = "*\tline\tro.x={vcode}\n"; rows.add(20, "logger|edit|props-play6|product/etc/build.prop|old/play6.tsv,old/conf.txt,old/more.cil|-|-|-|-|vname=1") }
    for ((sick, own) in listOf(marked to VersionCode.ORDERED, plain to VersionCode.UNMARKED)) for (rule in VersionCode.entries)
        finds(sick, *if ((rule == VersionCode.UNMARKED) == (own == VersionCode.UNMARKED)) emptyArray() else arrayOf("the texts of neutral count the version by the rule $own, and the registry has $rule"), code = rule)

    // One file cannot be a check in one row and a list of property edits in another one.
    desk { files["x50_prop_pub.txt"] = "+ro.x=1\n"; rows += "verify|check|image-asked|.|old/x50_prop_pub.txt|-|-|-|-|name=n" }.let { sick -> check(LayerContract.problems(plan(sick)).any { "old/x50_prop_pub.txt" in it.what }) }

    // A row that names a word for its text, one that does not, and one that names what is no word there or what nobody may choose.
    finds(asking(line("*", "name")))
    finds(asking(line("*", "name"), value = "model=n"), "old/verify.tsv uses the word name, and image-asked does not hand it on")
    finds(asking(value = "name=n|codename=x"), "check: a row names CODENAME, which nobody may choose")
    fun props(value: String) = desk { files["x50_prop_pub.txt"] = "+ro.x=@NAME@\n"; rows.add(16, "props|edit|props-word|product/etc/build.prop|-|-|-|-|-|$value") }
    finds(props("NAME=n"))
    for ((value, wrong) in listOf("MANIFEST=n" to "old/x50_prop_pub.txt uses the word NAME, and props-edits does not hand it on") + listOf("NAMES", "V", "STATSAPPS").map { "$it=n" to "edits: a row names $it, which is no word there" })
        LayerContract.problems(plan(props(value))).map { it.what }.let { found -> check(wrong in found) { "$wrong: $found" } }
    // A file behind a word is an input of the row like any other, and a fact that an editor hands on has to be there.
    finds(asking("*\tprop-list\tbuild.prop\ta.txt"))
    finds(asking("*\tprop-list\tbuild.prop\tb.txt"), "old/verify.tsv reads the file b.txt, which is no input of the row")
    fun block(text: String) = desk { files["block.tsv"] = text; rows.add(20, "logger|edit|props-block|product/etc/build.prop|old/block.tsv,old/conf.txt|-|-|-|-|tag=t") }
    finds(block("*\tline\ta=1\n"), "models.tsv has no word.LPROPF, which props-block hands on")
    finds(block("*\trows\t{PROPF}\n"), "models.tsv has no word.LPROPF, which props-block hands on", "old/block.tsv reads the file x50_prop_pub.txt, which is no input of the row")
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
    finds(desk { rows.add(20, "logger|remove|-|apex|-|-|-|-|-"); rows.add(21, "logger|check|module-file|apex/neutral.apex|-|-|-|-|-|lib/x.so ${"0".repeat(64)}") }, "needs apex/neutral.apex as the base has it, and an earlier row changes it")
    finds(desk { rows += "verify|check|contexts|.|-|-|-|-|-|etc/stale/a" }, "needs etc/stale/a, which an earlier row takes away")

    // Every word and operation is read out of the file itself, under the condition of its row.
    fun sound(what: List<String>, desk: LayerDesk) = ask(desk).let { check(it.first == what && it.second == null) { "$it" } }
    sound(emptyList(), asking(line("xgimi", "name")))
    sound(listOf("old/verify.tsv uses the word nobody, and image-asked does not hand it on"), asking(line("*", "nobody")))
    sound(emptyList(), asking(line("!xgimi", "nobody")))
    sound(listOf("old/verify.tsv has the operation line-out, which no function knows"), asking("*\tline-out\tx"))
    sound(emptyList(), asking("!xgimi\tline-out\tx"))
    // The release name: where a check looks for it and where the recipe writes it.
    val (system, product) = LayerPlaces.SYSTEM_PROPS to LayerPlaces.PRODUCT_PROPS
    fun named(section: String) = asking("*\tprop-is\t$system\t${LayerPlaces.VERSION}={v}").also { it.files["x50_prop_pub.txt"] = "$section\n+${LayerPlaces.VERSION}=@V@\n"; it.write() }
    sound(emptyList(), named("[system]"))
    sound(listOf("old/verify.tsv looks for ${LayerPlaces.VERSION} in $system, and the recipe writes it into $product"), named("[product]"))
    // Every way in which a text can look for it or write it, and what is neither.
    fun places(text: LayerText, vararg lines: String) = LayerTexts.read(text, "text", lines.joinToString("\n", postfix = "\n") { it.replace(';', '\t') }.toByteArray()).release
    val key = LayerPlaces.VERSION
    for (line in listOf("prop-is;a;$key=x", "prop-is;a;ro.x=1;$key=x", "prop-like;a;$key=.*")) check(places(LayerText.CHECK, "*;$line") == mapOf("a" to "*")) { line }
    for (line in listOf("prop-none;a;$key", "prop-only;a;ro.;$key=x", "prop-is;a;${key}_code=x", "prop-is;$key=x;ro.x=1")) check(places(LayerText.CHECK, "*;$line").isEmpty()) { line }
    check(places(LayerText.CHECK, "pub;prop-is;a;$key=x", "!pub;prop-is;b/c.prop;$key=x") == mapOf("a" to "pub", "b/c.prop" to "!pub"))
    check(places(LayerText.EDITS, "[system]", "+$key=@V@", "[product]", "-$key", "+${key}_code=1") == mapOf(system to "*") && places(LayerText.EDITS, "[product]", "$key=1") == mapOf(product to "*"))
    check(places(LayerText.BLOCK, "pub;line;$key=x", "*;line;ro.x=1", "*;about;$key=1") == mapOf(LayerUses.OWN to "pub") && places(LayerText.BLOCK, "pub;line;$key=x", "!pub;line;$key=y") == mapOf(LayerUses.OWN to "*"))
    // A row that no function could answer is refused with its line as soon as the file is there, whether the model asks it or not.
    var refused = 0
    for ((row, what) in listOf("*\tprop-is\tbuild.prop" to "another number of arguments for prop-is", "!xgimi\tgrants\tx" to "another number of arguments for grants", "xgimi" to "not a condition and an operation", "a,\tabsent\tx" to "not a condition and an operation")) asking(row).let { sick ->
        val problem = "old/verify.tsv: verify.tsv line 2: $what"
        check(problem in ask(sick).first) { "$problem: ${ask(sick).first}" }
        runCatching { LayerContract.require(plan(sick)) }.exceptionOrNull().let { check(it is LayerRefused && it.issue == LayerIssue.CONTRACT) { "$problem: $it" } }
        refused++
    }
    return "refused=$refused"
}
