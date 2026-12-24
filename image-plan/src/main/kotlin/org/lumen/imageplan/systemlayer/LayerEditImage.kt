// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.util.regex.PatternSyntaxException
import org.lumen.imageplan.PrepackTreeAudit.Payload

/**
 * The rows of an image check (verify.tsv of a recipe) that the finished tree can answer: its properties, the names that may not be in it,
 * its scripts and settings, and that every package of our own is one of this build. The table stays data, and what nothing here knows is refused.
 *
 * Its other rows ask nothing here. Most of them say what may differ from the base. The plan says that for every path, and two readers compare
 * every node with it. The ones about the platform key wait for the key.
 */
internal object LayerEditImage {
    private const val NAME = "image check"
    /** In front of every path of a check. */
    const val ROOT = "system/"
    private val version = Regex("([0-9]{1,3})\\.([0-9]{1,2})\\.([0-9]{1,2})(?:-(beta|rc)([1-9][0-9]?))?")
    private const val COLLECTOR = "ro.dalvik.vm.enable_uffd_gc"

    /**
     * One line for every question that the [tree] fails. [lists] are the files that the [check] names, [given] the words of the row that starts it.
     * [packages] are the places of the packages of this build, and [named] reads the package name out of any other one. It gets the place of
     * one beside the system directory with / in front. A table that asks about
     * more than names, texts and properties needs the [files].
     */
    fun problems(check: ByteArray, lists: Map<String, ByteArray>, given: Map<String, String>, tree: LayerFinished, packages: Set<String>, files: LayerImageFiles? = null, named: (String) -> String?): List<String> {
        val flags = mutableMapOf<String, Boolean>()
        val words = given.toMutableMap()
        val problems = mutableListOf<String>()
        val blobs = mutableSetOf<String>()
        val users = mutableSetOf<String>()
        var one = ""
        var asked = 0
        fun walk(name: String, table: ByteArray, included: Boolean) {
            for ((number, line) in layerRows(name, table)) {
                fun refuse(what: String): Nothing = layerRefuse("$name line $number: $what")
                val cells = line.split('\t')
                val operation = cells.getOrNull(1) ?: refuse("no operation")
                val silence = LayerSilence.of(operation)
                // Such an operation is only known with the arguments that it takes.
                silence?.arguments?.let { if (cells.size - 2 !in it) refuse("unknown operation $operation with ${cells.size - 2} arguments") }
                if (silence != null && silence.kind != LayerSilence.Kind.TEST) continue
                val question = LayerQuestion.of(operation)
                if (silence == null) layerDemand(cells.size - 2 in (question ?: refuse("unknown operation $operation")).arguments) { "$name line $number: another number of arguments" }
                fun holds(terms: List<String>) = terms.map { term -> (flags[term.removePrefix("!")] ?: refuse("no flag $term")) != term.startsWith("!") }.all { it }
                if (cells[0] != "*" && !holds(cells[0].split(','))) {
                    // A later row can ask for the flag that this one would have made.
                    if (question?.makes == LayerMakes.FLAG) flags.putIfAbsent(cells[2], false)
                    continue
                }
                if (question == null) refuse("$operation is for a test image")
                val a = cells.drop(2).map { cell -> layerPut(cell) { words[it] ?: refuse("no word {$it}") } }
                question.wrong(a)?.let { refuse(it) }
                /** Only one that the operation names, because texts.tsv has no other one and nobody would ask a row for it. */
                fun word(name: String) = if (name in question.names(a)) words[name] ?: refuse("no word $name") else refuse("$operation does not say that it takes $name")
                fun shape(text: String, vararg options: RegexOption) = try { Regex(text, options.toSet() + RegexOption.UNIX_LINES) } catch (_: PatternSyntaxException) { refuse("no pattern $text") }
                fun place(path: String) = if (path.startsWith(ROOT)) path.removePrefix(ROOT) else refuse("$path is outside of $ROOT")
                fun list(path: String) = path.substringAfterLast('/').let { lists[it] ?: refuse("no list $it") }
                fun rows(path: String) = layerRows(path, list(path)).map { it.second.trim() }
                fun whole() = files ?: refuse("$operation needs the files of the tree")
                /** The files beside the system directory. A check can ask about the whole image. */
                fun beside(): Map<String, Payload.Regular> = whole().beside.mapNotNull { (path, payload) -> (payload as? Payload.Regular)?.let { path to it } }.toMap()
                fun ask(ok: Boolean, what: String) { asked++; if (!ok) problems += what }
                fun has(path: String) = place(path) in tree.paths
                fun text(path: String) = place(path).let { if (tree.paths[it] == LayerSight.FILE) tree.bytes(it).decodeToString().replace("\r\n", "\n").replace('\r', '\n') else "" }
                fun lines(path: String) = text(path).split('\n')
                /** init takes the last line of a key that can change and the first one of the others, so the table says which one it means. */
                fun properties(path: String, how: String): Map<String, String> = lines(path).filter { '=' in it && !it.startsWith("#") }.map { it.substringBefore('=') to it.substringAfter('=') }
                    .let { if (how == "last") it.toMap() else it.asReversed().toMap() }
                /** The same as init trims them. The later line wins. */
                fun trimmed(content: String): Map<String, String> = content.split('\n').map { it.trim() }.filter { '=' in it && !it.startsWith("#") }.associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
                fun every(found: List<String>, what: (String) -> String) { ask(true, ""); found.mapTo(problems, what) }
                when (question) {
                    LayerQuestion.NEED -> (a - words.keys).firstOrNull()?.let { refuse("no word $it") }
                    LayerQuestion.FLAG -> flags[a[0]] = flags[a[0]] == true || shape(a[2]).matches(word(a[1]))
                    LayerQuestion.FLAG_LINE -> flags[a[0]] = flags[a[0]] == true || a[2] in rows(a[1])
                    LayerQuestion.FLAG_FILE -> flags[a[0]] = flags[a[0]] == true || has(a[1])
                    LayerQuestion.FLAG_PROP -> flags[a[0]] = flags[a[0]] == true || shape(a[3]).matches(lines(a[1]).lastOrNull { it.startsWith("${a[2]}=") }.orEmpty().substringAfter('=').trim())
                    LayerQuestion.FLAG_ALL -> flags[a[0]] = holds(question.flags(a)) || flags[a[0]] == true
                    LayerQuestion.LET -> words[a[0]] = a[1]
                    LayerQuestion.LET_RE -> words[a[0]] = shape(a[2]).matchEntire(word(a[1]))?.let { it.groupValues.getOrNull(1) ?: refuse("no group in ${a[2]}") }.orEmpty()
                    LayerQuestion.CUT -> words[a[0]] = word(a[0]).removeSuffix(a[1])
                    LayerQuestion.O1 -> words[a[0]] = code(word(a[1])).orEmpty()
                    LayerQuestion.INCLUDE -> if (included) refuse("an included list includes another one") else walk(a[0], list(a[0]), true)
                    LayerQuestion.RUN -> {}
                    LayerQuestion.CHECK -> if (a[0] == LAYER_GRANTS) every(LayerImageQuestions.grants(tree, whole(), named)) { it }
                    LayerQuestion.DIE, LayerQuestion.FAIL -> ask(false, a[0])
                    LayerQuestion.DIE_UNLESS -> ask(shape(a[1]).matches(word(a[0])), a[2])
                    LayerQuestion.DIE_LACKS -> ask(a[1] in rows(a[0]), a[2])
                    LayerQuestion.DIE_PREFIX, LayerQuestion.DIE_NOPREFIX -> ask(rows(a[0]).any { row -> a[1].split('|').any(row::startsWith) } == (question == LayerQuestion.DIE_NOPREFIX), a[2])
                    LayerQuestion.BANNED -> for (text in a) ask(tree.paths.keys.none { text in "$ROOT$it" }, "$text is in a name")
                    LayerQuestion.NAMES -> {
                        val ends = a[1].split('|')
                        val found = if (a[0] == "end") tree.paths.keys.filter { path -> ends.any("$ROOT$path"::endsWith) }
                            else tree.paths.filter { (path, sight) -> sight == LayerSight.FILE && ends.any(path.substringAfterLast('/')::startsWith) }.keys.toList()
                        every(if ("@0@" in a[2]) found.sorted() else found.take(1)) { a[2].replace("@0@", "$ROOT$it") }
                    }
                    LayerQuestion.ABSENT -> for (path in a.drop(1)) ask(!has(path), a[0].replace("@0@", path))
                    LayerQuestion.ABSENT_ANY -> ask(a.drop(1).none(::has), a[0])
                    LayerQuestion.LINE_IN -> lines(a[0]).let { all -> for (text in a.drop(2)) ask(text in all, a[1] + text) }
                    LayerQuestion.LINES_ALL -> ask(has(a[0]) && lines(a[0]).containsAll(a.drop(2)), a[1])
                    LayerQuestion.APPEND -> ask(has(a[0]) && whole().before(place(a[0])).let { old -> tree.bytes(place(a[0])).let { it.size >= old.size && it.copyOf(old.size).contentEquals(old) } }, "${a[0]} does not begin with what the base has there")
                    LayerQuestion.TEXT_HAS -> text(a[0]).let { all -> for (text in a.drop(2)) ask(text in all, a[1].replace("@0@", text)) }
                    LayerQuestion.TEXT_ALL -> text(a[0]).let { all -> ask(a.drop(2).all { shape(it, RegexOption.MULTILINE).containsMatchIn(all) }, a[1]) }
                    LayerQuestion.BYTES_RE_ABSENT -> ask(!shape(a[1], RegexOption.MULTILINE).containsMatchIn(text(a[0])), a[2])
                    // As re.findall does it: the group if the pattern has one. A file that is not there is no question of this row.
                    LayerQuestion.FINDALL -> if (has(a[0])) shape(a[1]).findAll(text(a[0])).map { it.groupValues.getOrElse(1) { _ -> it.value } }.toList().let { found ->
                        ask((if (a[2] == "sorted") found.sorted() else found) == a[3].split(','), a[4])
                    }
                    LayerQuestion.TEXT_SCAN -> {
                        val limit = a[2].toLongOrNull() ?: refuse("no limit ${a[2]}")
                        every(whole().files.filter { (path, file) -> "$ROOT$path".startsWith(a[0]) && "$ROOT$path" !in a.drop(4) && file.length < limit }.keys.filter { a[1] in String(tree.bytes(it), Charsets.ISO_8859_1) }) { a[3].replace("@0@", "$ROOT$it") }
                    }
                    LayerQuestion.RC_ON -> lines(a[0]).filter { it.startsWith("on ") }.let { found ->
                        if (a[1] == "each") every(found.filterNot(shape(a[2])::matches)) { a[3] + it }
                        else ask(found.isNotEmpty() && found.all { a[2] in it }, a[3] + found)
                    }
                    // A rule is the end of the service line at its place, or "count:LINE=K" for a line that is there K times.
                    LayerQuestion.RC_SERVICES -> lines(a[0]).let { all ->
                        val found = all.filter { it.startsWith("service ") }
                        val (counts, ends) = a.drop(3).partition { it.startsWith("count:") }
                        ask("${found.size}" == a[1] && found.zip(ends).all { (line, end) -> line.endsWith(end) } && counts.all { rule -> "${all.count { it == rule.removePrefix("count:").substringBeforeLast('=') }}" == rule.substringAfterLast('=') }, a[2] + found)
                    }
                    LayerQuestion.RC_COUNT -> ask("${lines(a[0]).count { (if (a[1] == "strip") it.trim() else it) == a[2] }}" == a[3], a[4])
                    LayerQuestion.PROP_IS -> properties(a[0], a[1])[a[2]].let { ask(it == a[3], a[4].replace("@got@", "$it")) }
                    LayerQuestion.PROP_IN -> properties(a[0], a[1])[a[2]].orEmpty().let { ask(it in a[3].split('|'), a[4].replace("@got@", it)) }
                    LayerQuestion.PROP_STARTS -> properties(a[0], a[1])[a[2]].orEmpty().let { ask(it.startsWith(a[3]), a[4].replace("@got@", it)) }
                    LayerQuestion.PROP_RE -> properties(a[0], a[1])[a[2]].orEmpty().let { ask(shape(a[3]).matches(it), a[4].replace("@got@", it)) }
                    LayerQuestion.PROP_LINES -> lines(a[0]).filter { it.startsWith("${a[1]}=") }.let { ask(it == listOf("${a[1]}=${a[2]}"), a[3].replace("@got@", "$it")) }
                    LayerQuestion.PROP_NONE -> properties(a[0], a[1]).let { all -> for (key in a.drop(3)) ask(key !in all, a[2].replace("@0@", key)) }
                    LayerQuestion.PROP_PREFIX_NONE -> properties(a[0], a[1]).keys.filter { it.startsWith(a[2]) }.let { ask(it.isEmpty(), a[3].replace("@0@", it.joinToString(" "))) }
                    LayerQuestion.VENDOR_PROPS -> {
                        val wanted = rows(a[2])
                        val all = properties(a[1], "last")
                        val missing = wanted.filter { '=' !in it || all[it.substringBefore('=')] != it.substringAfter('=') }
                        ask(wanted.isNotEmpty() && missing.isEmpty(), a[0].replace("@0@", missing.joinToString(" ")))
                    }
                    LayerQuestion.VERSION_CODE -> ask(properties(a[0], "last")["ro.lumen.version_code"].let { it != null && it == code(a[1]) }, "ro.lumen.version_code is not the one of ${a[1]}")
                    LayerQuestion.ADB_PUBLIC -> {
                        val (product, system) = a.map { properties(it, "first") }
                        for (key in listOf("service.adb.tcp.port", "persist.adb.tcp.port")) ask(key !in product && key !in system, "a public image sets $key")
                        ask((product["ro.adb.secure"] ?: system["ro.adb.secure"]) != "0", "a public image sets ro.adb.secure=0")
                        ask("test" !in system["ro.build.display.id"].orEmpty().substringAfterLast(", "), "a public image is called a test build")
                    }
                    LayerQuestion.ADB_KEYS -> holds(question.flags(a)).let { test ->
                        every((tree.paths.keys.map { "$ROOT$it" } + whole().beside.keys).filter { if (it in a.drop(1)) !test else it.substringAfterLast('/') == "adb_keys" }.sorted()) { "$it is in the image, and only a test image has a key for adb" }
                    }
                    LayerQuestion.KEY_LINE -> if (has(a[0])) ask(shape(a[1]).matches(String(tree.bytes(place(a[0])), Charsets.US_ASCII)), a[2])
                    // What the runtime and the compiler take from the property files stays as the base has it.
                    LayerQuestion.ART -> for (path in a.drop(1)) {
                        val (old, new) = listOf(whole().before(place(path)).decodeToString(), text(path)).map { all -> trimmed(all).filterKeys(shape(a[0])::containsMatchIn) }
                        ask(old == new, "$path has other properties of the runtime than the base: ${(old.keys + new.keys).filter { old[it] != new[it] }.sorted().joinToString(" ")}")
                    }
                    LayerQuestion.OAT_GC -> {
                        val fast = trimmed(text(a[0]))[COLLECTOR] ?: trimmed(text(a[1]))[COLLECTOR]
                        for (path in a.drop(2)) ask(has(path) && LayerEditOat.note(whole().file(place(path)), "concurrent-copying") == if (fast == "true") "false" else "true", "$path is compiled for another collector than $COLLECTOR=$fast")
                    }
                    LayerQuestion.FILE_IS -> place(a[0]).let { path -> ask(path !in tree.paths || if (a[1].startsWith("stage/")) path in packages && a[1] == "stage/${path.substringAfterLast('/')}" else path !in packages && tree.bytes(path).contentEquals(list(a[1])), a[2]) }
                    LayerQuestion.ZIP_NOCODE -> ask(place(a[0]).let { it in packages && LayerImageQuestions.entries(whole().file(it)).none { name -> name.endsWith(".dex") || name.endsWith(".so") } }, a[1])
                    LayerQuestion.ZIP_NAMES -> (if (has(a[0])) layerZip(a[0], tree.bytes(place(a[0]))).map { it.name } else null).let { ask(it == if (a[1] == "-") emptyList() else a[1].split(','), a[2].replace("@got@", "$it")) }
                    // The second argument is the certificate of the platform, which the row that starts the check knows by its digest.
                    LayerQuestion.ZIP_PEMS -> for (entry in layerZip(a[0], tree.bytes(place(a[0])))) ask(LayerImageQuestions.certificate(entry.bytes()).let { it != null && it != word("pcert") }, "${a[0]}: ${entry.name} is no certificate for updates")
                    LayerQuestion.BLOB_LIST -> a.drop(1).flatMap { LayerImageQuestions.blobs(list(it)) }.toSet().let { found -> blobs += found; ask(found.size >= (a[0].toIntOrNull() ?: refuse("no number ${a[0]}")), "only ${found.size} files of the device in ${a.drop(1)}") }
                    LayerQuestion.BLOB_RULE -> layerRows(a[0], list(a[0])).map { it.second }.let { all ->
                        ask(all.none { it.startsWith("set=") && !it.startsWith(a[1]) }, "${a[0]} has another set")
                        ask("${all.count { LayerImageQuestions.blob(it) != null && a[2] in it }}" == a[3], "${a[0]} has not ${a[3]} rows with ${a[2].trim()}")
                    }
                    LayerQuestion.BLOB -> blobs += a[0]
                    LayerQuestion.BLOB_SCAN -> { if (blobs.isEmpty()) refuse("no list before"); every((whole().files.mapKeys { "$ROOT${it.key}" } + beside()).filter { (it.value.length > 0 || a.isNotEmpty()) && it.value.sha256 in blobs }.keys.sorted()) { "$it is a file of the device" } }
                    // A path that begins with / lies beside the system directory, as in a row of a recipe. No package of the plan lies there.
                    LayerQuestion.OWN_APKS -> {
                        val kept = layerRows(a[1], list(a[1])).map { it.second.split('\t') }.onEach { if (it.size != 3 || it[2].isBlank()) refuse("${a[1]} has a row without its reason") }
                            .filter { shape(it[1]).matches(word("codename")) }.map { if (it[0].startsWith(ROOT)) it[0].removePrefix(ROOT) else "/${it[0]}" }
                        val own = shape(a[0])
                        val others = (tree.paths.filter { (path, sight) -> sight == LayerSight.FILE && path !in packages }.keys + beside().keys.map { "/$it" })
                            .filter { path -> path.endsWith(".apk") && "/apex/" !in "/$path" && own.matches(named(path).orEmpty()) }
                        ask(kept.toSet() == others.toSet(), "packages of our own that are not of this build or not in it: ${((others - kept.toSet()) + (kept - others.toSet())).sorted().joinToString(" ")}")
                    }
                    // The rows after it are about this package. The application plan says which one of the build lies there.
                    LayerQuestion.APK -> { one = place(a[0]); ask(one in packages && a[1].startsWith("stage/"), "${a[0]} is no package of this build") }
                    LayerQuestion.APK_PACKAGE -> if (one in packages) named(one).let { ask(it == a[0], a[1].replace("@0@", "$ROOT$one").replace("@got@", "$it")) }
                    LayerQuestion.APK_DEX -> if (one in packages) LayerImageQuestions.code(whole().file(one), if (a[0] == "all") Regex("classes[0-9]*\\.dex") else Regex("classes\\.dex")).let { code ->
                        ask(a.drop(2).all { text -> code.any { text.removePrefix("!") in it } != text.startsWith("!") }, a[1].replace("@0@", "$ROOT$one"))
                    }
                    LayerQuestion.HAL_APP -> (LayerImageQuestions.place(list(a[1]), a[0]) ?: refuse("${a[1]} has no ${a[0]}")).let { path -> users += place(path); ask(place(path) in packages, "$path is not in the image: ${a[2]}") }
                    LayerQuestion.HAL_SCAN -> every(LayerImageQuestions.naming(tree, whole(), users, a.drop(1).map { shape(it) })) { "$ROOT$it names the interface ${a[0]} of the vendor" }
                }
            }
        }
        walk(NAME, check, false)
        layerDemand(asked > 0) { "$NAME: nothing is asked" }
        return problems
    }

    /**
     * x.y.z as one number, with 99 behind it for a release, less for what comes before it: 1 to 49 for a beta, 51 to 98 for a candidate. Null
     * for any other text and for a mark with a higher number. The edit has this rule too, and a check does not take the word of an edit.
     */
    private fun code(text: String): String? = version.matchEntire(text)?.destructured?.let { (major, minor, patch, kind, count) ->
        val last = when (kind) { "" -> 99; "rc" -> 50 + count.toInt(); else -> count.toInt() }
        if (kind == "beta" && last > 49 || kind == "rc" && last > 98) return null
        "${major.toLong() * 1_000_000 + minor.toLong() * 10_000 + patch.toLong() * 100 + last}"
    }
}
