// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.util.regex.PatternSyntaxException
import org.lumen.imageplan.Payload
import org.lumen.imageplan.imagepolicy.PropertyFile

/**
 * An image check: the questions about the finished tree of a recipe that neither the plan nor the policy answers. The plan says which file is where, and every node of the image is held to it. The policy
 * says what no image of any recipe may be, see ImagePolicy. What is left is what several files say together, and what the properties leave in force. The table stays data.
 */
internal object LayerEditImage {
    private const val NAME = "image check"

    /** One line for everything that is wrong with the [tree]. [lists] are the inputs that the [check] names, [given] has the words and the flags of the row that starts it. */
    fun problems(check: ByteArray, lists: Map<String, ByteArray>, given: LayerGiven, tree: LayerFinished): List<String> {
        val rows = LayerTexts.rows(LayerText.CHECK, NAME, check).filter { layerHolds(it.condition, given.flags) }
        layerDemand(rows.isNotEmpty()) { "$NAME: nothing is asked" }
        val users = mutableSetOf<String>()
        return rows.flatMap { ImageQuestion(it, lists, given, tree, users).problems() }
    }
}

/** One row of an image check, with the words of the model in its [arguments]. [users] are the packages that the rows before have named as the users of the vendor interface, and it adds its own. */
private class ImageQuestion(private val row: LayerLine, private val lists: Map<String, ByteArray>, private val given: LayerGiven, private val tree: LayerFinished, private val users: MutableSet<String>) {
    private val arguments = row.arguments.map { cell -> layerPut(cell) { given.names[it] ?: refuse("no word {$it}") } }
    private val first get() = arguments[0]
    private val more get() = arguments.drop(1)
    private val question = LayerQuestion.of(row.operation) ?: refuse("unknown operation ${row.operation}")

    fun problems(): List<String> = when (question) {
        LayerQuestion.PROP_IS -> inForce(more) { value, got -> value == got }
        LayerQuestion.PROP_LIKE -> inForce(more) { pattern, got -> shape(pattern).matches(got) }
        LayerQuestion.PROP_LIST -> inForce(layerRows(arguments[1], list()).map { it.second }) { value, got -> value == got }
        LayerQuestion.PROP_NONE -> properties { all -> more.filter { it in all }.map { "$first has $it" } }
        LayerQuestion.PROP_ONLY -> properties { all -> onlyThese(all.filterKeys { it.startsWith(arguments[1]) }, wanted(arguments.drop(2)).toMap()) }
        LayerQuestion.APPEND -> unless(beginsAsBefore()) { "$first does not begin with what the base has there" }
        LayerQuestion.ABSENT -> arguments.filter { it in tree.paths }.map { "$it is there" }
        LayerQuestion.NO_TEXT -> naming(arguments[1], but = arguments.drop(2)).map { "$it names ${arguments[1]}" }
        LayerQuestion.ART -> more.flatMap(::runtime)
        LayerQuestion.OAT_GC -> collector()
        LayerQuestion.ZIP_NAMES -> zipNames()
        LayerQuestion.ZIP_PEMS -> layerZip(first, tree.bytes(first)).filter { entry -> LayerImageQuestions.certificate(entry.bytes()).let { it == null || it == word() } }.map { "$first: ${it.name} is no certificate for updates" }
        LayerQuestion.OWN_APKS -> ownPackages()
        LayerQuestion.GRANTS -> LayerImageQuestions.grants(tree)
        LayerQuestion.HAL_APP -> vendorApp()
        LayerQuestion.HAL_SCAN -> LayerImageQuestions.naming(tree, users, more.map(::shape)).map { "$it names the interface $first of the vendor" }
    }

    private fun refuse(what: String): Nothing = layerRefuse("${row.at}: $what")
    private fun word() = question.takes!!.let { given.names[it.spelled(LayerText.CHECK)] ?: refuse("no word $it") }
    private fun shape(text: String) = try { Regex(text, RegexOption.UNIX_LINES) } catch (_: PatternSyntaxException) { refuse("no pattern $text") }
    private fun list() = question.file(arguments)!!.let { lists[it] ?: refuse("no list $it") }
    private fun wanted(texts: List<String>) = texts.map { if ('=' in it) it.substringBefore('=') to it.substringAfter('=') else refuse("$it gives no key a value") }
    private fun unless(ok: Boolean, what: () -> String) = if (ok) emptyList() else listOf(what())

    /** Asks what the property file leaves in force. One that is not there is a problem of its own, whatever the row wants of it. */
    private fun properties(ask: (Map<String, String>) -> List<String>) = if (first in tree.files) ask(PropertyFile.read(tree.bytes(first)).values) else listOf("$first is not there")

    private fun inForce(texts: List<String>, fits: (String, String) -> Boolean) = properties { all ->
        wanted(texts).filterNot { (key, value) -> all[key]?.let { fits(value, it) } == true }.map { (key, value) -> "$first: $key is ${all[key] ?: "missing"}, not $value" }
    }

    private fun onlyThese(found: Map<String, String>, wanted: Map<String, String>) = unless(found == wanted) { "$first has $found of ${arguments[1]}, and not $wanted" }

    /** One setting for every image is written into one file, and its keys go out of the lines of the base (edit first-start). So a row that names that file asks for all the other lines. */
    private fun beginsAsBefore(): Boolean {
        val gone = if (more.isEmpty()) emptySet() else layerRows(more[0], list()).map { it.second.substringBefore('=') }.toSet()
        val old = tree.before(first).let { if (gone.isEmpty()) it else String(it, Charsets.ISO_8859_1).split('\n').filterNot { line -> line.substringBefore('=') in gone }.joinToString("\n").toByteArray(Charsets.ISO_8859_1) }
        return first in tree.files && tree.bytes(first).let { it.size >= old.size && it.copyOf(old.size).contentEquals(old) }
    }

    private fun naming(text: String, but: List<String>) = tree.files.filter { (path, length) -> path.startsWith("$first/") && path !in but && length < TEXT && text in String(tree.bytes(path), Charsets.ISO_8859_1) }.keys

    /** The properties of the runtime in one file are those of the base. */
    private fun runtime(path: String): List<String> {
        val (old, new) = listOf(tree.before(path), if (path in tree.files) tree.bytes(path) else ByteArray(0)).map { all -> PropertyFile.read(all).values.filterKeys(shape(first)::containsMatchIn) }
        return unless(old == new) { "$path has other properties of the runtime than the base: ${(old.keys + new.keys).filter { old[it] != new[it] }.sorted().joinToString(" ")}" }
    }

    private fun collector(): List<String> {
        val fast = PropertyFile.order.filter(tree.files::containsKey).mapNotNull { PropertyFile.read(tree.bytes(it)).values[COLLECTOR] }.lastOrNull()
        val copying = if (fast == "true") "false" else "true"
        return arguments.filterNot { it in tree.files && LayerEditOat.note(tree.file(it), "concurrent-copying") == copying }.map { "$it is compiled for another collector than $COLLECTOR=$fast" }
    }

    private fun zipNames(): List<String> {
        val found = if (first in tree.files) layerZip(first, tree.bytes(first)).map { it.name } else null
        return unless(found == if (arguments[1] == "-") emptyList() else arguments[1].split(',')) { "$first holds $found, not ${arguments[1]}" }
    }

    /** A path of the list that is not below the system directory lies beside it, as in a row of a recipe. No package of the plan lies there. */
    private fun ownPackages(): List<String> {
        val kept = layerRows(arguments[1], list()).map { it.second.split('\t') }.onEach { if (it.size != 3 || it[2].isBlank()) refuse("${arguments[1]} has a row without its reason") }
            .filter { shape(it[1]).matches(word()) }.map { if (it[0].startsWith(ROOT)) it[0].removePrefix(ROOT) else "/${it[0]}" }.toSet()
        val own = shape(first)
        val others = (tree.files.keys - tree.packages + tree.beside.filterValues { it is Payload.Regular }.keys.map { "/$it" })
            .filter { path -> path.endsWith(".apk") && "/apex/" !in "/$path" && own.matches(tree.owner(path).orEmpty()) }.toSet()
        return unless(kept == others) { "packages of our own that are not of this build or not in it: ${((others - kept) + (kept - others)).sorted().joinToString(" ")}" }
    }

    private fun vendorApp(): List<String> {
        val path = (LayerImageQuestions.place(list(), first) ?: refuse("${arguments[1]} has no $first")).removePrefix(ROOT)
        users += path
        return unless(path in tree.packages) { "$path, the $first of ${arguments[1]}, is not in the image" }
    }

    private companion object {
        const val COLLECTOR = "ro.dalvik.vm.enable_uffd_gc"
        /** In front of a path in the lists that speak about a whole image. */
        const val ROOT = "system/"
        /** The length of a file in which a text is looked for. */
        const val TEXT = 1L shl 20
    }
}
