// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.imagepolicy

import java.util.concurrent.ConcurrentHashMap
import java.util.regex.PatternSyntaxException
import kotlin.text.RegexOption.IGNORE_CASE
import org.lumen.imageplan.digest
import org.lumen.models.ReleaseVersion
import org.lumen.models.VersionCode

/** A table of the policy that nobody can read, or that says something without a meaning. */
internal class PolicyRefused(where: String) : IllegalArgumentException("BLOCKED: image policy: $where")

/** About which images an exception can speak: those of a recipe or of models with a flag. There is no word for a single model. */
internal data class PolicyScope(val recipe: String, val flags: Set<String>)

/** What the rules see at a path that is no directory and no link. Null for a file whose digest or length nobody has worked out: a package of this build, which is known by its name. */
internal class PolicyFile(val sha256: String?, val size: Long?)

/** A finished tree. A path begins at the root of the partition, as system/build.prop. */
internal interface PolicyTree {
    /** Null for a directory and for a link. */
    val nodes: Map<String, PolicyFile?>
    fun bytes(path: String): ByteArray
    /** The name that a package says about itself, null if it has no manifest. */
    fun owner(path: String): String?
}

/** One thing that a tree may not be. [what] names the place, the rule and its line, about the tree of a build as about a finished image. */
internal data class PolicyProblem(val rule: String, val what: String)

/** Everything that is wrong with a tree. [excused] are the lines of exceptions.tsv without which there would be more, and [version] is the one that the tree says. */
internal class PolicyAnswer(val problems: List<PolicyProblem>, val excused: Set<Int>, private val version: String?) {
    /** A line for each problem. */
    fun lines(model: String): List<String> = problems.map { "${it.rule} $model ${version ?: "-"} ${it.what}" }
}

/** What a rule looks at. The words of rules.tsv, see policy/README.md. */
private enum class Kind(val wants: Boolean = false, val excused: Boolean = false) {
    STATE(wants = true, excused = true), VALUE(wants = true, excused = true), VERSION(wants = true, excused = true), NO_KEY, NO_LINE, NO_IMPORT, NO_SET(excused = true), NO_NAME, NO_TEXT, NO_PACKAGE, NO_FILE;

    val word = name.lowercase().replace('_', '-')
}

private class Rule(val line: Int, val name: String, val kind: Kind, val subject: String, val want: String, val write: Boolean, val why: String)
private class Excuse(val line: Int, val rule: String, val scope: String, val path: String, val match: String, val want: String) {
    fun holds(at: PolicyScope) = scope == ALL || scope == "$RECIPE${at.recipe}" || scope.startsWith(FLAG) && scope.removePrefix(FLAG) in at.flags

    companion object {
        const val ALL = "*"
        const val RECIPE = "recipe:"
        const val FLAG = "flag:"
        val shape = Regex("\\*|(recipe|flag):[a-z][a-z0-9_-]*")
    }
}

/** The files of the manufacturers: by digest, by place, and the places that have to be empty. The text says what one is. */
private class DeviceFiles(val digests: Map<String, String>, val places: Map<String, String>, val empty: Set<String>)

/**
 * What no image may be, for every recipe alike: the tables in policy/ of the module. Which file an image has, with its owner, mode and label, is said by the plan of a model and its review, and not
 * here. The class knows no recipe and no model. The release asks a finished image the same, by its own bytes (FinishedImage.kt).
 */
internal class ImagePolicy private constructor(private val rules: List<Rule>, private val excuses: List<Excuse>, /** What no package may be called, by the table that says so. */ private val foreign: Map<String, List<Regex>>, private val device: Map<String, DeviceFiles>, /** Every file that the policy was read from, with its SHA-256. */ val sources: Map<String, String>) {
    private val shapes = rules.filter { it.kind in patterns }.associate { it.name to Regex(it.subject) }
    private val names = rules.filter { it.kind == Kind.NO_NAME }.associate { rule -> rule.name to rule.subject.split(' ').map { glob(it, IGNORE_CASE) } }
    /** A command that sets one of the properties of other rules. */
    private val setters = rules.filter { it.kind == Kind.NO_SET }.associate { rule ->
        val keys = rule.subject.split(' ').joinToString("|") { name -> rules.single { it.name == name }.run { if (kind == Kind.NO_KEY) subject else Regex.escape(subject) } }
        rule.name to Regex("\\b(?:setprop|resetprop)\\s+(?:-\\S+\\s+)*[\"']?(?<key>$keys)[\"']?(?![\\w.-])\\s*[\"']?(?<value>[^\\s;\"'&|)]*)")
    }

    // The bases of all models have the same files, so each content is looked into once in a process.
    private val owners = ConcurrentHashMap<String, String>()
    private val found = ConcurrentHashMap<String, Int>()

    /**
     * Gives the property files of [files] that have to be other ones, so that each state that the policy writes is as it should be: no line says anything else, and the product file, which init
     * reads last, says it. A path is the one below the system directory. No file changes where all of that is so already.
     */
    fun write(files: Map<String, ByteArray>, scope: PolicyScope): Map<String, ByteArray> {
        val made = files.filterKeys(PropertyFile::isOne).toMutableMap()
        for (rule in rules.filter { it.write }) for ((path, bytes) in made.toMap()) {
            val line = "${rule.subject}=${want(rule, scope).first}"
            // One character for each byte, so nothing else in the file can change.
            val lines = String(bytes, Charsets.ISO_8859_1).split('\n').toMutableList()
            val said = PropertyFile.read(bytes).lines.filter { it.key == rule.subject }
            for (one in said) if (one.value != line.substringAfter('=')) lines[one.number - 1] = line
            if (path == PropertyFile.PRODUCT && said.isEmpty()) {
                if (lines.last().isEmpty()) lines.removeLast()
                lines += listOf(line, "")
            }
            made[path] = lines.joinToString("\n").toByteArray(Charsets.ISO_8859_1)
        }
        return made.filter { (path, bytes) -> !bytes.contentEquals(files.getValue(path)) }
    }

    /** Everything about the finished [tree] of a model of this [scope] that no image may have, in the order of the rules. */
    fun ask(tree: PolicyTree, scope: PolicyScope): PolicyAnswer {
        val problems = mutableListOf<PolicyProblem>()
        val excused = sortedSetOf<Int>()
        val files = tree.nodes.filter { (_, file) -> file != null }.mapValues { it.value!! }.toSortedMap()
        val properties = files.keys.filter(PropertyFile::isOne).associateWith { PropertyFile.read(tree.bytes(it)) }
        /** The line of each key that is in force, with its place. The files of the device are not here, so it is about what only an image says. */
        val force = PropertyFile.order.map { "$ROOT$it" }.flatMap { path -> properties[path]?.lines.orEmpty().filter { it.value != null }.map { path to it } }.associateBy { (_, line) -> line.key }
        fun value(key: String) = force[key]?.second?.value
        for (rule in rules) {
            fun say(what: String) { problems += PolicyProblem(rule.name, "$what: ${rule.why} ($DIRECTORY/$RULES line ${rule.line})") }
            fun lines(wrong: (PropertyLine) -> Boolean, more: String = "") { for ((path, file) in properties) for (line in file.lines) if (wrong(line)) say("/$path:${line.number} ${quoted(line.text)}$more") }
            when (rule.kind) {
                Kind.STATE, Kind.VALUE -> {
                    val (want, excuse) = want(rule, scope)
                    if (excuse != null && properties.values.any { file -> file.lines.any { it.key == rule.subject && it.value == want } }) excused += excuse
                    lines({ it.key == rule.subject && it.value != want }, ", wanted $want")
                    val product = "$ROOT${PropertyFile.PRODUCT}"
                    if (rule.kind == Kind.STATE && properties[product]?.lines.orEmpty().none { it.key == rule.subject }) say("/$product has no ${rule.subject}, wanted $want")
                }
                Kind.VERSION -> {
                    val (form, excuse) = want(rule, scope)
                    val version = value(VERSION)
                    val want = version?.let { filled(form, it) }
                    val line = force[rule.subject]
                    if (excuse != null && line != null && line.second.value == want && want != filled(rule.want, version!!)) excused += excuse
                    if (want == null) say("$VERSION is ${version?.let(::quoted) ?: "missing"}, which gives no $form")
                    else if (line == null) say("no property file has ${rule.subject}, wanted $want")
                    else if (line.second.value != want) say("/${line.first}:${line.second.number} ${quoted(line.second.text)}, wanted $want")
                }
                Kind.NO_KEY -> lines({ shapes.getValue(rule.name).matches(it.key) })
                // As init takes it, without the blanks around the key and the value.
                Kind.NO_LINE -> lines({ it.value != null && shapes.getValue(rule.name).matches("${it.key}=${it.value}") })
                Kind.NO_IMPORT -> lines({ it.import != null })
                Kind.NO_SET -> for (path in files.keys) for (command in commands(path, tree)) {
                    val set = setters.getValue(rule.name).find(command.text) ?: continue
                    val what = "${set.groups["key"]!!.value} ${set.groups["value"]!!.value}"
                    val excuse = excuses.firstOrNull { it.rule == rule.name && it.holds(scope) && it.path == path && it.match == command.under && it.want == what }
                    if (excuse != null) excused += excuse.line
                    else say("/$path:${command.number} ${quoted(command.text)}${if (command.under.isEmpty()) "" else " under ${quoted(command.under)}"}")
                }
                Kind.NO_NAME -> for (path in tree.nodes.keys.sorted()) if (names.getValue(rule.name).any { it.matches(path.substringAfterLast('/')) }) say("/$path")
                Kind.NO_TEXT -> for ((path, file) in files) if (etc.containsMatchIn(path) && (file.size ?: 0) <= TEXT) {
                    val line = kept(found, file, rule.name) { String(tree.bytes(path), Charsets.ISO_8859_1).let { text -> shapes.getValue(rule.name).find(text)?.let { hit -> text.substring(0, hit.range.first).count { it == '\n' } + 1 } ?: 0 } }
                    // The text itself is what nobody may see.
                    if (line > 0) say("/$path:$line")
                }
                Kind.NO_PACKAGE -> for ((path, file) in files) if (path.endsWith(".apk") && "/apex/" !in path) {
                    val owner = kept(owners, file, "") { tree.owner(path).orEmpty() }
                    if (foreign.getValue(rule.subject).any { it.matches(owner) }) say("/$path is $owner")
                }
                Kind.NO_FILE -> device.getValue(rule.subject).let { known ->
                    for ((path, file) in files) {
                        val what = known.digests[file.sha256] ?: known.places[path]
                        if (what != null) say("/$path is $what") else if (path in known.empty && file.size != 0L) say("/$path has a content, and an image has an empty file there")
                    }
                }
            }
        }
        return PolicyAnswer(problems, excused, value(VERSION))
    }

    /** What is wrong with exceptions.tsv for the images of all [scopes]: a row that speaks about none of them, and one that no image needs. [used] are the lines that were needed. */
    fun idle(scopes: Collection<PolicyScope>, used: Set<Int>): List<String> = excuses.mapNotNull { row ->
        if (scopes.none(row::holds)) "$EXCEPTIONS line ${row.line}: no model has ${row.scope}" else if (row.line !in used) "$EXCEPTIONS line ${row.line}: no image needs it" else null
    }

    /** What the file with this digest is, if it is one of a manufacturer. Not only an image may have none of them, the repository has none either. */
    fun device(sha256: String): String? = device.values.firstNotNullOfOrNull { it.digests[sha256] }

    /** The lists of digests that the policy knows, by their place in the checkout. */
    fun knows(list: String) = list in sources

    /** What a rule wants of the images of [scope], and the line of the exception that says so. */
    private fun want(rule: Rule, scope: PolicyScope): Pair<String, Int?> {
        val own = excuses.filter { it.rule == rule.name && it.holds(scope) }
        if (own.size > 1) throw PolicyRefused("$EXCEPTIONS line ${own[1].line}: line ${own[0].line} says something else about the same images")
        return own.singleOrNull()?.let { it.want to it.line } ?: (rule.want to null)
    }

    /** A content without a digest is looked into every time. */
    private fun <T : Any> kept(all: ConcurrentHashMap<String, T>, file: PolicyFile, about: String, look: () -> T): T = file.sha256?.let { sha256 -> all.computeIfAbsent("$about $sha256") { look() } } ?: look()

    companion object {
        /** Where the tables lie in the checkout. */
        const val DIRECTORY = "image-plan/policy"
        const val RULES = "rules.tsv"
        const val EXCEPTIONS = "exceptions.tsv"
        private const val ROOT = "system/"
        private const val VERSION = "ro.lumen.version"
        private const val FORMAT = "1"
        /** The length of a file in which a text is looked for. A key is short, and the big files there are rules and tables. */
        private const val TEXT = 1L shl 20
        private const val NONE_SAID = "-"
        private val etc = Regex("^system/(?:(?:product|system_ext)/)?etc/")
        private val init = Regex("^system/(?:(?:product|system_ext)/)?etc/init/")
        private val section = Regex("(?:on|service|import)\\s.*")
        /** The subject of these is a regular expression. */
        private val patterns = setOf(Kind.NO_KEY, Kind.NO_LINE, Kind.NO_TEXT)
        private val templates = Regex("\\{(version|code|number)}")
        private val sha256 = Regex("[0-9a-f]{64}")

        /** No rule at all, for a neutral tree. No image is made with it. */
        val NONE = ImagePolicy(emptyList(), emptyList(), emptyMap(), emptyMap(), emptyMap())

        /** [read] gives a file by its place in the checkout. */
        fun load(read: (String) -> ByteArray): ImagePolicy {
            val sources = sortedMapOf<String, String>()
            fun file(path: String): String = read(path).also { sources[path] = digest(it) }.decodeToString()
            /** The rows of a table of the policy with their lines. */
            fun table(path: String, kind: String, vararg header: String): List<Pair<Int, List<String>>> {
                val at = path.substringAfterLast('/')
                val text = file(path)
                if (!text.endsWith("\n")) throw PolicyRefused("$at has no last line end")
                val rows = text.dropLast(1).split('\n').map { it.split('\t') }
                if (rows.first() != listOf(kind, FORMAT)) throw PolicyRefused("$at line 1: not $kind $FORMAT")
                if (rows.getOrNull(1) != header.toList()) throw PolicyRefused("$at line 2: not ${header.joinToString(" ")}")
                rows.forEachIndexed { index, row -> if (index > 1 && (row.size != header.size || row.any { it.isBlank() || it.trim() != it })) throw PolicyRefused("$at line ${index + 1}: not ${header.size} cells") }
                return rows.drop(2).mapIndexed { index, row -> index + 3 to row }
            }

            val rules = table("$DIRECTORY/$RULES", "image-policy", "rule", "kind", "subject", "want", "write", "why").map { (line, row) ->
                fun refuse(what: String): Nothing = throw PolicyRefused("$RULES line $line: $what")
                val (name, word, subject, want, write) = row
                val kind = Kind.entries.singleOrNull { it.word == word } ?: refuse("no kind $word")
                if ((want != NONE_SAID) != kind.wants) refuse(if (kind.wants) "says not what it wants" else "a rule of the kind $word wants nothing")
                if (write != NONE_SAID && (write != "yes" || kind != Kind.STATE)) refuse("write is $write")
                if ((subject == NONE_SAID) != (kind == Kind.NO_IMPORT)) refuse("the subject is $subject")
                if (row[5] == NONE_SAID) refuse("no reason")
                if (kind == Kind.VERSION && (templates.findAll(want).count() == 0 || '{' in templates.replace(want, ""))) refuse("no such value $want")
                if (kind in patterns) try { Regex(subject) } catch (_: PatternSyntaxException) { refuse("no pattern $subject") }
                Rule(line, name, kind, subject, want, write == "yes", row[5])
            }
            rules.groupBy { it.name }.values.firstOrNull { it.size > 1 }?.let { throw PolicyRefused("$RULES line ${it[1].line}: ${it[1].name} is there twice") }
            for (rule in rules.filter { it.kind == Kind.NO_SET }) for (name in rule.subject.split(' ')) if (rules.none { it.name == name && (it.kind == Kind.STATE || it.kind == Kind.NO_KEY) }) throw PolicyRefused("$RULES line ${rule.line}: $name is no rule about a property")

            val excuses = table("$DIRECTORY/$EXCEPTIONS", "image-policy-exceptions", "rule", "scope", "path", "match", "want", "reason").map { (line, row) ->
                fun refuse(what: String): Nothing = throw PolicyRefused("$EXCEPTIONS line $line: $what")
                val (name, scope, path, match, want) = row
                val rule = rules.singleOrNull { it.name == name } ?: refuse("no rule $name")
                if (!rule.kind.excused) refuse("$name has no exceptions")
                if (!Excuse.shape.matches(scope)) refuse("no scope $scope")
                // A command is named by its file, by what it stands under and by what it sets. Any other rule wants something else, for a whole image.
                if (listOf(path, match).any { (it == NONE_SAID) == (rule.kind == Kind.NO_SET) } || want == NONE_SAID) refuse("not the cells of a rule of the kind ${rule.kind.word}")
                if (want == rule.want) refuse("wants the same as the rule")
                if (row[5] == NONE_SAID) refuse("no reason")
                Excuse(line, name, scope, path, match, want)
            }
            excuses.groupBy { listOf(it.rule, it.scope, it.path, it.match, it.want) }.values.firstOrNull { it.size > 1 }?.let { throw PolicyRefused("$EXCEPTIONS line ${it[1].line}: is there twice") }

            // The table of the Store has a head of its own and comments. In both the second cell is the package.
            val foreign = rules.filter { it.kind == Kind.NO_PACKAGE }.map { it.subject }.distinct().associateWith { path ->
                val rows = if (path.startsWith("$DIRECTORY/")) table(path, "image-policy-packages", "kind", "package", "why").map { it.second } else file(path).lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
                rows.map { glob(it.getOrNull(1) ?: throw PolicyRefused("$path: a row without a package")) }.ifEmpty { throw PolicyRefused("$path names no package") }
            }
            val device = rules.filter { it.kind == Kind.NO_FILE }.map { it.subject }.distinct().associateWith { path ->
                val rows = table(path, "image-policy-device-files", "kind", "what", "why")
                val (digests, places) = linkedMapOf<String, String>() to linkedMapOf<String, String>()
                val empty = mutableSetOf<String>()
                for ((line, row) in rows) {
                    fun refuse(what: String): Nothing = throw PolicyRefused("${path.substringAfterLast('/')} line $line: $what")
                    val (kind, what, why) = row
                    when (kind) {
                        // Each digest in a row of a list, that of the file and those that it is made of.
                        "list" -> file(what).lines().filter { !it.startsWith("#") }.flatMap { sha256.findAll(it).map { hit -> hit.value } }.ifEmpty { refuse("$what has no digest") }.forEach { digests.putIfAbsent(it, "a file of $what") }
                        "sha256" -> if (sha256.matches(what)) digests.putIfAbsent(what, why) else refuse("no digest $what")
                        "path" -> places[what] = why
                        "empty" -> empty += what
                        else -> refuse("no kind $kind")
                    }
                }
                DeviceFiles(digests, places, empty)
            }
            return ImagePolicy(rules, excuses, foreign, device, sources)
        }

        /** "*" stands for any part of a name. */
        private fun glob(text: String, vararg options: RegexOption) = Regex(text.split('*').joinToString(".*") { Regex.escape(it) }, options.toSet())

        private fun quoted(text: String) = "\"${text.take(120)}\""

        /** What a [form] of a rule is for this [version], null if the version has no such number. */
        private fun filled(form: String, version: String): String? {
            var known = true
            val text = templates.replace(form) { hit ->
                when (hit.groupValues[1]) {
                    "version" -> version
                    "code" -> ReleaseVersion.read(version)?.let(VersionCode.ORDERED::inside)
                    // The mark does not count, and a local image can have any word there.
                    else -> ReleaseVersion.read(version.substringBefore('-'))?.let(VersionCode.UNMARKED::inside)
                }?.toString().also { if (it == null) known = false }.orEmpty()
            }
            return text.takeIf { known }
        }

        /** A line of an init file or a script that is no comment. [under] is the trigger or the service that it stands under, empty in a script and for a line that opens one itself. One that ends with a backslash goes on in the next. */
        private class Command(val number: Int, val text: String, val under: String)

        /** init reads every file below an init directory, whatever its name. */
        private fun commands(path: String, tree: PolicyTree): List<Command> {
            val rc = path.endsWith(".rc") || init.containsMatchIn(path)
            if (!rc && !path.endsWith(".sh")) return emptyList()
            val all = mutableListOf<Command>()
            var under = ""
            var before = ""
            var first = 0
            val lines = String(tree.bytes(path), Charsets.UTF_8).split('\n')
            for ((index, raw) in lines.withIndex()) {
                val line = raw.trim()
                if (before.isEmpty()) first = index + 1
                if (before.isEmpty() && line.startsWith("#")) continue
                val text = (before + line.removeSuffix("\\")).trim()
                before = if (line.endsWith("\\") && index < lines.lastIndex) "$text " else ""
                if (before.isNotEmpty() || text.isEmpty()) continue
                val opens = rc && section.matches(text)
                if (opens) under = text.replace(Regex("\\s+"), " ")
                all += Command(first, text, if (opens) "" else under)
            }
            return all
        }
    }
}
