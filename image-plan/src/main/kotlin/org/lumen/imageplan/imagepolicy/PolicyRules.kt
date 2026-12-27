// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.imagepolicy

import java.util.concurrent.ConcurrentHashMap
import org.lumen.imageplan.systemlayer.LayerWords
import org.lumen.models.VersionCode

private const val ROOT = "system/"
private const val PRODUCT = "$ROOT${PropertyFile.PRODUCT}"
private const val VERSION = "ro.lumen.version"

private fun quoted(text: String) = "\"${text.take(120)}\""

/** "*" stands for any part of a name. */
internal fun glob(text: String, vararg options: RegexOption) = Regex(text.split('*').joinToString(".*") { Regex.escape(it) }, options.toSet())

/** A row of exceptions.tsv: what is right for some images all the same. */
internal class PolicyExcuse(val line: Int, val rule: String, val scope: String, val path: String, val match: String, val want: String) {
    fun holds(at: PolicyScope) = scope == ALL || scope == "$RECIPE${at.recipe}" || scope.startsWith(FLAG) && scope.removePrefix(FLAG) in at.flags

    companion object {
        private const val ALL = "*"
        private const val RECIPE = "recipe:"
        private const val FLAG = "flag:"
        val shape = Regex("\\*|(recipe|flag):[a-z][a-z0-9_-]*")
    }
}

/** What a rule wants of some images. [excuse] is the line of the exception that says so, null for what the rule itself says. */
internal class PolicyWanted(val text: String, val excuse: Int?)

internal fun List<PolicyExcuse>.wanted(rule: WantingRule, scope: PolicyScope): PolicyWanted {
    val own = filter { it.rule == rule.name && it.holds(scope) }
    if (own.size > 1) throw PolicyRefused("${ImagePolicy.EXCEPTIONS} line ${own[1].line}: line ${own[0].line} says something else about the same images")
    return own.singleOrNull()?.let { PolicyWanted(it.want, it.line) } ?: PolicyWanted(rule.want, null)
}

/** One finished [tree] while the rules are asked about it. [excused] gets the line of every exception that was needed. */
internal class PolicySeen(val tree: PolicyTree, val scope: PolicyScope, private val excuses: List<PolicyExcuse>) {
    val excused = sortedSetOf<Int>()
    val files = tree.nodes.filterValues { it != null }.mapValues { it.value!! }.toSortedMap()
    val properties = files.keys.filter(PropertyFile::isOne).associateWith { PropertyFile.read(tree.bytes(it)) }
    /** The line of each key that is in force, with its place. The files of the device are not here, so it is about what only an image says. */
    val force = PropertyFile.order.map { "$ROOT$it" }.flatMap { path -> properties[path]?.lines.orEmpty().filter { it.value != null }.map { path to it } }.associateBy { (_, line) -> line.key }
    val version get() = force[VERSION]?.second?.value

    fun wanted(rule: WantingRule) = excuses.wanted(rule, scope)
    /** The exception for a command that sets [what]. */
    fun excuse(rule: SetRule, path: String, under: String, what: String) = excuses.firstOrNull { it.rule == rule.name && it.holds(scope) && it.path == path && it.match == under && it.want == what }

    /** Every line of a property file that is [wrong]. */
    fun lines(more: String = "", wrong: (PropertyLine) -> Boolean) = properties.flatMap { (path, file) -> file.lines.filter(wrong).map { "/$path:${it.number} ${quoted(it.text)}$more" } }
}

/** A row of rules.tsv. Its kind is a class below, see policy/README.md. */
internal sealed class PolicyRule(row: Row) {
    class Row(val line: Int, val name: String, val kind: String, val subject: String, val want: String, val write: Boolean, val why: String)

    val line = row.line
    val name = row.name
    val kind = row.kind
    val why = row.why

    /** Every place that is wrong. */
    abstract fun ask(seen: PolicySeen): List<String>
}

/** A rule that names a value, which an exception can replace for some images. */
internal sealed class WantingRule(row: Row) : PolicyRule(row) {
    val key = row.subject
    val want = row.want
}

/** `state` and `value`: no line about the key says anything else, and with [needed] the product file says it. */
internal class ValueRule(row: Row, private val needed: Boolean) : WantingRule(row) {
    /** The build puts the state there itself. */
    val writes = row.write

    override fun ask(seen: PolicySeen): List<String> {
        val want = seen.wanted(this)
        if (want.excuse != null && seen.properties.values.any { file -> file.lines.any { it.key == key && it.value == want.text } }) seen.excused += want.excuse
        val lacks = needed && seen.properties[PRODUCT]?.lines.orEmpty().none { it.key == key }
        return seen.lines(", wanted ${want.text}") { it.key == key && it.value != want.text } + if (lacks) listOf("/$PRODUCT has no $key, wanted ${want.text}") else emptyList()
    }
}

/** `version`: the line that is in force is made of the version of the image. */
internal class VersionRule(row: Row) : WantingRule(row) {
    override fun ask(seen: PolicySeen): List<String> {
        val form = seen.wanted(this)
        val version = seen.version
        val want = version?.let { filled(form.text, it) } ?: return listOf("$VERSION is ${version?.let(::quoted) ?: "missing"}, which gives no ${form.text}")
        val (path, line) = seen.force[key] ?: return listOf("no property file has $key, wanted $want")
        if (line.value != want) return listOf("/$path:${line.number} ${quoted(line.text)}, wanted $want")
        if (form.excuse != null && want != filled(this.want, version)) seen.excused += form.excuse
        return emptyList()
    }

    companion object {
        private val templates = Regex("\\{(version|code|number)}")
        fun isForm(want: String) = templates.containsMatchIn(want) && '{' !in templates.replace(want, "")

        /** What a [form] is for this [version], null if the version has no such number. */
        private fun filled(form: String, version: String): String? {
            val values = templates.findAll(form).map { it.value }.associateWith { name ->
                when (name) {
                    "{version}" -> version
                    "{code}" -> VersionCode.ORDERED.inside(version)?.toString()
                    else -> VersionCode.UNMARKED.inside(LayerWords.unmarked(version))?.toString()
                } ?: return null
            }
            return templates.replace(form) { values.getValue(it.value) }
        }
    }
}

/** `no-key`, `no-line` and `no-import`: no property file has a line that is [wrong]. */
internal class LineRule(row: Row, private val wrong: (PropertyLine) -> Boolean) : PolicyRule(row) {
    override fun ask(seen: PolicySeen) = seen.lines(wrong = wrong)
}

/** `no-set`: no init file and no script sets one of the properties of other rules. [keys] are patterns. */
internal class SetRule(row: Row, keys: List<String>) : PolicyRule(row) {
    private val setter = Regex("\\b(?:setprop|resetprop)\\s+(?:-\\S+\\s+)*[\"']?(?<key>${keys.joinToString("|")})[\"']?(?![\\w.-])\\s*[\"']?(?<value>[^\\s;\"'&|)]*)")

    override fun ask(seen: PolicySeen): List<String> = seen.files.keys.flatMap { path ->
        commands(path, seen.tree).mapNotNull { command ->
            val set = setter.find(command.text) ?: return@mapNotNull null
            val excuse = seen.excuse(this, path, command.under, "${set.groups["key"]!!.value} ${set.groups["value"]!!.value}")
            if (excuse != null) null.also { seen.excused += excuse.line }
            else "/$path:${command.number} ${quoted(command.text)}${if (command.under.isEmpty()) "" else " under ${quoted(command.under)}"}"
        }
    }

    /** A line of an init file or a script that is no comment. [under] is the trigger or the service that it stands under, empty in a script and for a line that opens one itself. One that ends with a backslash goes on in the next. */
    private class Command(val number: Int, val text: String, val under: String)

    private companion object {
        val init = Regex("^system/(?:(?:product|system_ext)/)?etc/init/")
        val section = Regex("(?:on|service|import)\\s.*")

        /** init reads every file below an init directory, whatever its name. */
        fun commands(path: String, tree: PolicyTree): List<Command> {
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

/** `no-name`: nothing in the image has such a name, no file, link or directory. */
internal class NameRule(row: Row) : PolicyRule(row) {
    private val names = row.subject.split(' ').map { glob(it, RegexOption.IGNORE_CASE) }
    override fun ask(seen: PolicySeen) = seen.tree.nodes.keys.sorted().filter { path -> names.any { it.matches(path.substringAfterLast('/')) } }.map { "/$it" }
}

/** What was worked out about a content, by its digest: the bases of all models have the same files, so each content is looked into once in a process. One without a digest is looked into every time. */
internal class PolicyCache<T : Any> {
    private val all = ConcurrentHashMap<String, T>()
    fun of(file: PolicyFile, look: () -> T): T = if (file.sha256 == null) look() else all.computeIfAbsent(file.sha256) { look() }
}

/** `no-text`: no file below an `etc` directory has such a text. */
internal class TextRule(row: Row, private val text: Regex) : PolicyRule(row) {
    /** The line of the text in each content, 0 for one that has none. */
    private val found = PolicyCache<Int>()

    // The text itself is what nobody may see, so only its place is said.
    override fun ask(seen: PolicySeen) = seen.files.filter { (path, file) -> etc.containsMatchIn(path) && (file.size ?: 0) <= LONGEST }.mapNotNull { (path, file) ->
        found.of(file) { line(seen.tree.bytes(path)) }.takeIf { it > 0 }?.let { "/$path:$it" }
    }

    private fun line(bytes: ByteArray): Int = String(bytes, Charsets.ISO_8859_1).let { all -> text.find(all)?.let { hit -> all.substring(0, hit.range.first).count { it == '\n' } + 1 } ?: 0 }

    private companion object {
        val etc = Regex("^system/(?:(?:product|system_ext)/)?etc/")
        /** A key is short, and the big files there are rules and tables. */
        const val LONGEST = 1L shl 20
    }
}

/** `no-package`: no app has one of the [foreign] package names. The rules of this kind share what is known about the [owners]. */
internal class PackageRule(row: Row, private val foreign: List<Regex>, private val owners: PolicyCache<String>) : PolicyRule(row) {
    override fun ask(seen: PolicySeen) = seen.files.filterKeys { it.endsWith(".apk") && "/apex/" !in it }.mapNotNull { (path, file) ->
        val owner = owners.of(file) { seen.tree.owner(path).orEmpty() }
        "/$path is $owner".takeIf { foreign.any { it.matches(owner) } }
    }
}

/** `no-file`: no file of a manufacturer. */
internal class FileRule(row: Row, val known: DeviceFiles) : PolicyRule(row) {
    /** By digest, by place, and the places that have to be empty. The text says what one is. */
    class DeviceFiles(val digests: Map<String, String>, val places: Map<String, String>, val empty: Set<String>)

    override fun ask(seen: PolicySeen) = seen.files.mapNotNull { (path, file) ->
        val what = known.digests[file.sha256] ?: known.places[path]
        if (what != null) "/$path is $what" else "/$path has a content, and an image has an empty file there".takeIf { path in known.empty && file.size != 0L }
    }
}
