// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.published

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import kotlin.system.exitProcess
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.PackageIdentity
import org.lumen.imageplan.Planner
import org.lumen.imageplan.createPrivateDirectory
import org.lumen.imageplan.packinputs.PackStage
import org.lumen.imageplan.published.PublishedList.Companion.NONE
import org.lumen.tracks.imageanswers.AnswerRow
import org.lumen.tracks.imageanswers.ImageAnswer

/** What can be different from the published image. [decides]: whoever has that image loses something by it, so a release needs a decision of a person about it. */
internal enum class PublishedKind(val decides: Boolean) {
    /** A file, a link or an empty directory. A directory goes and comes with what is in it. */ GONE_PATH(true),
    /** An entry of a package: a data file, a resource, a library. */ GONE_ENTRY(true),
    /** All lines of a property in its file. */ GONE_LINE(true),
    /** A package with a lower version code, with another name or without its version. */ LOWER_VERSION(true),
    /** An entry with other bytes in a package that comes from the base. A repair of the base looks like this if it is lost. */ BASE_ENTRY(true),
    NEW_PATH(false), NEW_ENTRY(false), NEW_LINE(false), OTHER_VERSION(false),
    /** The same as BASE_ENTRY in a package of this project, where every release has another program. */ OTHER_ENTRY(false),
    OTHER_LINE(false),
    /** A file that is no package and no property file, or a package whose entries are all the same ones. */ OTHER_CONTENT(false),
    OTHER_ATTRIBUTES(false), OTHER_LINK(false);

    val word = name.lowercase().replace('_', '-')
}

/** One difference. [entry] is the entry of a package, the key of a property, or `-`. [decision] is null while nobody has given a reason. */
internal data class PublishedFinding(val kind: PublishedKind, val path: String, val entry: String, val published: String, val now: String, val decision: String?) {
    val open get() = kind.decides && decision == null
}

/**
 * One row of [TABLE], `kind models path entry instead decision`: why a difference of this kind is right. The first row that fits says it. `*` stands for any characters without a slash and
 * `**` for any at all. Models are ids and lines with commas, or `*`. [instead] is what has to be there in the place of the path, `{1}` is what its first star stands for.
 * Who has reasons that do not belong into the repository keeps them in a second table of this form, see [main].
 */
internal class PublishedRule(val kind: PublishedKind, private val models: Set<String>, val path: String, entry: String, private val instead: String?, val decision: String) {
    private val paths = shape(path)
    private val entries = shape(entry)

    fun covers(takers: Set<String>, path: String, entry: String) = models.any { it in takers } && paths.matches(path) && entries.matches(entry)
    /** What stands in the place of [path], which this row covers. Null if it says nothing about that. */
    fun instead(path: String): String? = instead?.let { text ->
        checkNotNull(paths.matchEntire(path)).groupValues.withIndex().drop(1).fold(text) { all, (index, part) -> all.replace("{$index}", part) }
    }

    companion object {
        const val TABLE = "published/changes.tsv"
        const val EVERY = "*"
        val header = "kind models path entry instead decision".split(' ')
        private val piece = Regex("\\*\\*|\\*|[^*]+")

        private fun shape(text: String) = Regex(piece.findAll(text).joinToString("") { when (it.value) { "**" -> "(.*)"; "*" -> "([^/]*)"; else -> Regex.escape(it.value) } })

        fun parse(text: String): List<PublishedRule> {
            val lines = text.removeSuffix("\n").split('\n')
            require(lines.first() == header.joinToString("\t")) { "BLOCKED: $TABLE needs the header ${header.joinToString(" ")}" }
            return lines.drop(1).mapIndexed { index, line ->
                val cells = line.split('\t')
                val kind = PublishedKind.entries.firstOrNull { it.word == cells[0] }
                require(kind != null && cells.size == header.size && cells.none { it.isBlank() || it.trim() != it } && cells[5] != NONE) { "BLOCKED: $TABLE line ${index + 2} is no row about a kind of difference with its reason" }
                PublishedRule(kind, cells[1].split(',').toSet(), cells[2], cells[3], cells[4].takeIf { it != NONE }, cells[5])
            }
        }
    }
}

/** [now] against [published]. [takers] are the names of the model in the table, [own] says whether a package comes from this project and not from the base. */
internal class PublishedCompare(private val published: PublishedList, private val now: PublishedList, private val rules: List<PublishedRule>, private val takers: Set<String>, private val own: (String) -> Boolean) {
    private val found = mutableListOf<PublishedFinding>()
    private val keysNow by lazy { now.properties.mapValues { keys(it.value) } }

    fun run(): List<PublishedFinding> {
        val (parents, parentsNow) = listOf(published, now).map { above(it) }
        for ((path, node) in published.nodes) {
            val after = now.nodes[path]
            if (after != null && after.kind == node.kind) both(path, node, after)
            else if (after != null || node.kind != PublishedNode.DIRECTORY || path !in parents) {
                add(PublishedKind.GONE_PATH, path, published = said(node), now = after?.let { said(it) })
                // A package that has another place by now is still asked for all that it had.
                rule(PublishedKind.GONE_PATH, path, NONE)?.instead(path)?.let { if (it.substringAfterLast('.') == path.substringAfterLast('.')) packages(path, it) }
            }
        }
        for ((path, node) in now.nodes) if (published.nodes[path]?.kind != node.kind && (node.kind != PublishedNode.DIRECTORY || path !in parentsNow)) add(PublishedKind.NEW_PATH, path, now = said(node))
        return found.sortedWith(compareBy({ it.kind }, { it.path }, { it.entry }))
    }

    /** The directories with a file or a link somewhere below them. */
    private fun above(list: PublishedList): Set<String> = list.nodes.filterValues { it.kind != PublishedNode.DIRECTORY }.keys
        .flatMapTo(mutableSetOf<String>()) { path -> generateSequence(path.substringBeforeLast('/', "")) { it.substringBeforeLast('/', "") }.takeWhile { it.isNotEmpty() } } + PublishedList.ROOT

    private fun said(node: PublishedNode) = when (node.kind) {
        PublishedNode.FILE -> "${node.size} ${node.sha256}"
        PublishedNode.LINK -> "link to ${node.target}"
        else -> "directory"
    }

    private fun both(path: String, before: PublishedNode, after: PublishedNode) {
        val link = before.kind == PublishedNode.LINK
        if (before.attributes != after.attributes) add(if (link) PublishedKind.OTHER_LINK else PublishedKind.OTHER_ATTRIBUTES, path, "attributes", before.attributes.joinToString(" "), after.attributes.joinToString(" "))
        if (before.target != after.target) add(PublishedKind.OTHER_LINK, path, "target", before.target, after.target)
        if (before.sha256 == after.sha256) return
        val known = found.size
        if (path in published.packages) packages(path, path)
        if (path in published.properties) properties(path)
        if (found.size == known) add(PublishedKind.OTHER_CONTENT, path, published = said(before), now = said(after))
    }

    /** What the package at [path] had against the one at [place] now. One that cannot be read any more has nothing. */
    private fun packages(path: String, place: String) {
        val was = published.packages[path] ?: return
        val has = now.packages[place] ?: PublishedPackage(emptyMap(), null)
        fun said(entry: Pair<Long, String>?) = entry?.let { (size, sha256) -> "$size $sha256" }
        for ((name, entry) in was.entries) {
            val after = has.entries[name]
            if (name !in has.entries) add(PublishedKind.GONE_ENTRY, path, name, said(entry))
            // An entry whose bytes nobody reads has none to compare.
            else if (entry != null && after != null && entry != after) add(if (own(place)) PublishedKind.OTHER_ENTRY else PublishedKind.BASE_ENTRY, path, name, said(entry), said(after))
        }
        for ((name, entry) in has.entries) if (name !in was.entries) add(PublishedKind.NEW_ENTRY, path, name, now = said(entry))
        if (was.identity != has.identity) add(if (lower(was.identity, has.identity)) PublishedKind.LOWER_VERSION else PublishedKind.OTHER_VERSION, path, "version", was.identity?.toString(), has.identity?.toString())
    }

    private fun lower(before: PackageIdentity?, after: PackageIdentity?) = before != null && (after == null || after.owner != before.owner || (after.code ?: 0) < (before.code ?: 0))

    /** The values of every key. A line without a value is its own key. */
    private fun keys(lines: List<String>): Map<String, List<String>> = lines.groupBy({ it.substringBefore('=').trim() }) { it.substringAfter('=', "").trim() }

    private fun properties(path: String) {
        val before = keys(published.properties.getValue(path))
        val after = keysNow[path].orEmpty()
        fun said(values: List<String>) = values.joinToString(" and ") { it.ifEmpty { "nothing" } }
        for ((key, values) in before) if (after[key] != values) {
            val moved = if (key in after) null else keysNow.entries.firstOrNull { key in it.value }
            val value = after[key]?.let { said(it) } ?: moved?.let { (place, all) -> "${said(all.getValue(key))} in $place" }
            add(if (value == null) PublishedKind.GONE_LINE else PublishedKind.OTHER_LINE, path, key, said(values), value)
        }
        for ((key, values) in after) if (key !in before) add(PublishedKind.NEW_LINE, path, key, now = said(values))
    }

    /** The first row that fits. One that wants something else in the place of the path fits only if that is there. */
    private fun rule(kind: PublishedKind, path: String, entry: String): PublishedRule? =
        rules.firstOrNull { it.kind == kind && it.covers(takers, path, entry) && (it.instead(path)?.let { place -> place in now.nodes } ?: true) }

    private fun add(kind: PublishedKind, path: String, entry: String = NONE, published: String? = null, now: String? = null) {
        found += PublishedFinding(kind, path, entry, published ?: NONE, now ?: NONE, rule(kind, path, entry)?.decision)
    }
}

/**
 * What a finished image of [pair] has, [now], against the [list] of the last published image of its model, a file `<model>.tsv` in the form of [PublishedList]. Everything that is different goes to report.tsv in
 * the new directory [out], and what is gone without a decision into the log. False for an image with the version of a release if there is any of that, or if the list does not say what
 * is in the packages and the property files. [summary] is the summary.tsv of the image. A checking build gets the same report and no refusal.
 * [more] is a second table of reasons, for those that do not belong into the repository.
 */
internal fun publishedReport(module: Path, pair: String, now: PublishedList, summary: ImageAnswer, list: Path, out: Path, more: Path? = null): Boolean {
    val (model, stock) = pair.split('-', limit = 2).also { require(it.size == 2) { "BLOCKED: $pair is no pair of a model and a stock" } }
    require(list.fileName.toString() == "$model.tsv") { "BLOCKED: the list of the published image of $model has the name $model.tsv" }
    require(summary.one(AnswerRow.PAIR) == listOf(pair)) { "BLOCKED: the image is about another pair than $pair" }
    val version = requireNotNull(summary.one(AnswerRow.LAYER_VERSION)) { "BLOCKED: the summary of the image names no version" }.first()
    val release = !AnswerRow.localVersion(version)
    val layout = AppLayout.resolve(Planner.load(module.resolve("registry.toml")), model, stock)
    val apps = layout.entries.map { it.path }.toSet()
    val takers = setOfNotNull(PublishedRule.EVERY, model, layout.declaration.profile.hardware.line)
    val published = PublishedList.parse(Files.readString(list))
    val found = PublishedCompare(published, now, listOfNotNull(module.resolve(PublishedRule.TABLE), more).flatMap { PublishedRule.parse(Files.readString(it)) }, takers) { it.removePrefix("system/") in apps }.run()
    val rows = found.map { listOf(it.kind.word, it.path, it.entry, it.published, it.now, it.decision ?: NONE).joinToString("\t") { cell -> cell.replace('\t', ' ') } }
    Files.createDirectory(out)
    Files.write(out.resolve("report.tsv"), listOf("kind\tpath\tentry\tpublished\tnow\tdecision") + rows, CREATE_NEW)
    for ((kind, own) in found.groupBy { it.kind }) println("PUBLISHED REPORT ${kind.word}: ${own.size}, with a reason ${own.count { it.decision != null }}")
    val open = found.zip(rows).filter { (one, _) -> one.open }.map { (_, row) -> row }
    for (row in open) println("PUBLISHED REPORT nobody has decided: $row")
    if (!published.whole) println("PUBLISHED REPORT not asked: the packages and the properties, because the list has files alone. publishedList makes a whole one from the published image")
    val whole = open.isEmpty() && published.whole
    println("PUBLISHED REPORT $pair $version: differences=${found.size} open=${open.size} published=${published.image?.first ?: "unknown"}. No permission to release")
    if (release && !whole) System.err.println("BLOCKED: $version is the version of a release, and ${if (open.isEmpty()) "its list says nothing about packages and properties" else "${open.size} things of the published image are gone or other ones without a row in ${PublishedRule.TABLE}"}")
    return whole || !release
}

/** Arguments: the module, the pair, the directory with its system.img and summary.tsv, the list of the published image, a new directory for the packages in the image, one for the report and, if there is one, a second table of reasons. */
fun main(args: Array<String>) {
    require(args.size in 6..7) { "BLOCKED: module, pair, image, list, scratch and a new directory required" }
    val image = Path.of(args[2])
    val scratch = createPrivateDirectory(Path.of(args[4]))
    val now = try { PublishedRead.image(image.resolve("system.img"), scratch) } finally { PackStage.discard(scratch) }
    if (!publishedReport(Path.of(args[0]), args[1], now, ImageAnswer.read(Files.readString(image.resolve("summary.tsv"))), Path.of(args[3]), Path.of(args[5]), args.getOrNull(6)?.let(Path::of))) exitProcess(1)
}
