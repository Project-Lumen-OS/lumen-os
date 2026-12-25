// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.util.regex.PatternSyntaxException
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.imagepolicy.PropertyFile

/**
 * An image check: the questions about the finished tree of a recipe that neither the plan nor the policy answers. The plan says which file is where, and two readers hold every node to it. The policy
 * says what no image of any recipe may be, see ImagePolicy. What is left is what several files say together, and what the properties leave in force. The table stays data.
 */
internal object LayerEditImage {
    private const val NAME = "image check"
    private const val COLLECTOR = "ro.dalvik.vm.enable_uffd_gc"
    /** In front of a path in the lists that speak about a whole image. */
    private const val ROOT = "system/"
    /** The length of a file in which a text is looked for. */
    private const val TEXT = 1L shl 20

    /** One line for everything that is wrong with the [tree]. [lists] are the inputs that the [check] names, [given] has the words and the flags of the row that starts it. */
    fun problems(check: ByteArray, lists: Map<String, ByteArray>, given: LayerGiven, tree: LayerFinished): List<String> {
        val problems = mutableListOf<String>()
        val users = mutableSetOf<String>()
        val rows = LayerTexts.rows(LayerText.CHECK, NAME, check).filter { layerHolds(it.condition, given.flags) }
        layerDemand(rows.isNotEmpty()) { "$NAME: nothing is asked" }
        for (row in rows) {
            fun refuse(what: String): Nothing = layerRefuse("${row.at}: $what")
            val a = row.arguments.map { cell -> layerPut(cell) { given.names[it] ?: refuse("no word {$it}") } }
            val question = LayerQuestion.of(row.operation) ?: refuse("unknown operation ${row.operation}")
            fun word() = question.takes!!.let { given.names[it.spelled(LayerText.CHECK)] ?: refuse("no word $it") }
            fun shape(text: String) = try { Regex(text, RegexOption.UNIX_LINES) } catch (_: PatternSyntaxException) { refuse("no pattern $text") }
            fun list() = question.file(a)!!.let { lists[it] ?: refuse("no list $it") }
            fun ask(ok: Boolean, what: String) { if (!ok) problems += what }
            /** What a property file leaves in force. One that is not there is a problem of its own, whatever the row wants of it. */
            fun properties(path: String): Map<String, String>? = (if (path in tree.files) PropertyFile.read(tree.bytes(path)).values else null).also { ask(it != null, "$path is not there") }
            fun wanted(texts: List<String>) = texts.map { if ('=' in it) it.substringBefore('=') to it.substringAfter('=') else refuse("$it gives no key a value") }
            fun forced(texts: List<String>, fits: (String, String) -> Boolean) = properties(a[0])?.let { all ->
                for ((key, value) in wanted(texts)) all[key].let { ask(it != null && fits(value, it), "${a[0]}: $key is ${it ?: "missing"}, not $value") }
            }
            when (question) {
                LayerQuestion.PROP_IS -> forced(a.drop(1)) { value, got -> value == got }
                LayerQuestion.PROP_LIKE -> forced(a.drop(1)) { pattern, value -> shape(pattern).matches(value) }
                LayerQuestion.PROP_LIST -> forced(layerRows(a[1], list()).map { it.second }) { value, got -> value == got }
                LayerQuestion.PROP_NONE -> properties(a[0])?.let { all -> for (key in a.drop(1)) ask(key !in all, "${a[0]} has $key") }
                LayerQuestion.PROP_ONLY -> properties(a[0])?.filterKeys { it.startsWith(a[1]) }?.let { all -> wanted(a.drop(2)).toMap().let { ask(all == it, "${a[0]} has $all of ${a[1]}, and not $it") } }
                LayerQuestion.APPEND -> ask(a[0] in tree.files && tree.before(a[0]).let { old -> tree.bytes(a[0]).let { it.size >= old.size && it.copyOf(old.size).contentEquals(old) } }, "${a[0]} does not begin with what the base has there")
                LayerQuestion.ABSENT -> for (path in a) ask(path !in tree.paths, "$path is there")
                LayerQuestion.NO_TEXT -> for ((path, length) in tree.files) if (path.startsWith("${a[0]}/") && path !in a.drop(2) && length < TEXT) ask(a[1] !in String(tree.bytes(path), Charsets.ISO_8859_1), "$path names ${a[1]}")
                LayerQuestion.ART -> for (path in a.drop(1)) {
                    val (old, new) = listOf(tree.before(path), if (path in tree.files) tree.bytes(path) else ByteArray(0)).map { all -> PropertyFile.read(all).values.filterKeys(shape(a[0])::containsMatchIn) }
                    ask(old == new, "$path has other properties of the runtime than the base: ${(old.keys + new.keys).filter { old[it] != new[it] }.sorted().joinToString(" ")}")
                }
                LayerQuestion.OAT_GC -> {
                    val fast = PropertyFile.order.filter(tree.files::containsKey).mapNotNull { PropertyFile.read(tree.bytes(it)).values[COLLECTOR] }.lastOrNull()
                    for (path in a) ask(path in tree.files && LayerEditOat.note(tree.file(path), "concurrent-copying") == if (fast == "true") "false" else "true", "$path is compiled for another collector than $COLLECTOR=$fast")
                }
                LayerQuestion.ZIP_NAMES -> (if (a[0] in tree.files) layerZip(a[0], tree.bytes(a[0])).map { it.name } else null).let { ask(it == if (a[1] == "-") emptyList() else a[1].split(','), "${a[0]} holds $it, not ${a[1]}") }
                LayerQuestion.ZIP_PEMS -> for (entry in layerZip(a[0], tree.bytes(a[0]))) ask(LayerImageQuestions.certificate(entry.bytes()).let { it != null && it != word() }, "${a[0]}: ${entry.name} is no certificate for updates")
                // A path of the list that is not below the system directory lies beside it, as in a row of a recipe. No package of the plan lies there.
                LayerQuestion.OWN_APKS -> {
                    val kept = layerRows(a[1], list()).map { it.second.split('\t') }.onEach { if (it.size != 3 || it[2].isBlank()) refuse("${a[1]} has a row without its reason") }
                        .filter { shape(it[1]).matches(word()) }.map { if (it[0].startsWith(ROOT)) it[0].removePrefix(ROOT) else "/${it[0]}" }.toSet()
                    val own = shape(a[0])
                    val others = (tree.files.keys - tree.packages + tree.beside.filterValues { it is Payload.Regular }.keys.map { "/$it" })
                        .filter { path -> path.endsWith(".apk") && "/apex/" !in "/$path" && own.matches(tree.owner(path).orEmpty()) }.toSet()
                    ask(kept == others, "packages of our own that are not of this build or not in it: ${((others - kept) + (kept - others)).sorted().joinToString(" ")}")
                }
                LayerQuestion.GRANTS -> problems += LayerImageQuestions.grants(tree)
                LayerQuestion.HAL_APP -> (LayerImageQuestions.place(list(), a[0]) ?: refuse("${a[1]} has no ${a[0]}")).removePrefix(ROOT).let { path -> users += path; ask(path in tree.packages, "$path, the ${a[0]} of ${a[1]}, is not in the image") }
                LayerQuestion.HAL_SCAN -> LayerImageQuestions.naming(tree, users, a.drop(1).map(::shape)).mapTo(problems) { "$it names the interface ${a[0]} of the vendor" }
            }
        }
        return problems
    }
}
