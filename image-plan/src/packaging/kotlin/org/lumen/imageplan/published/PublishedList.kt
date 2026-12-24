// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.published

import org.lumen.imageplan.PackageIdentity

/** One path of an image. [attributes] are mode, uid, gid, label and capability as they stand in the list. */
internal data class PublishedNode(val kind: String, val attributes: List<String>, val size: Long?, val sha256: String?, val target: String?) {
    companion object {
        const val DIRECTORY = "d"
        const val FILE = "f"
        const val LINK = "l"
    }
}

/** What one archive holds. An entry whose bytes nobody reads has null for its size and SHA-256. [identity] is null for an archive that has no manifest of a package. */
internal class PublishedPackage(val entries: Map<String, Pair<Long, String>?>, val identity: PackageIdentity?)

/**
 * What one image holds: names, sizes, digests and the lines of the property files, and no other content. This is the one description of its form. UTF-8, one row in a line,
 * the cells apart by a tab, `-` for a cell that does not apply. The first cell is a path in the partition, `.` for the root, and the second says what the row is about:
 *
 *     path  d, f or l  mode uid gid label capability size sha256 target     a directory, a file or a link. The capability is the permitted set as 0x...
 *     path  v          package code version                                 what the manifest of the package at this path says about itself
 *     path  e          name size sha256                                     an entry of the package at this path, `- -` for one whose bytes nobody reads
 *     path  p          line                                                 a line of the property file at this path, without comments
 *     .     i          sha256 size                                          the image that the list was made from
 *
 * A package is an archive with the ending apk, apex, capex, jar or zip. The rows of one kind and path keep together, in any order otherwise. A list with nodes alone, as they were
 * made before this format, can be read too. It says nothing about packages and properties, see [whole]. Lists do not belong into the repository: they name the files of a base.
 */
internal class PublishedList(val nodes: Map<String, PublishedNode>, val packages: Map<String, PublishedPackage>, val properties: Map<String, List<String>>, val image: Pair<String, Long>? = null) {
    /** Whether it says anything about the packages and the property files. Every system image has both. */
    val whole get() = packages.isNotEmpty() && properties.isNotEmpty()

    fun text(): String = buildString {
        fun row(path: String, kind: String, cells: List<Any?>) {
            val all = listOf(path, kind) + cells.map { "${it ?: NONE}" }
            require(all.none { cell -> cell.isEmpty() || cell.any { it == '\t' || it == '\n' || it == '\r' } }) { "BLOCKED: a name in $path that no list can have" }
            append(all.joinToString("\t")).append('\n')
        }
        image?.let { (sha256, size) -> row(ROOT, "i", listOf(sha256, size)) }
        for ((path, node) in nodes.toSortedMap()) {
            row(path, node.kind, node.attributes + listOf(node.size, node.sha256, node.target))
            packages[path]?.let { own ->
                own.identity?.let { row(path, "v", listOf(it.owner, it.code, it.version?.filterNot(Char::isISOControl)?.ifBlank { null })) }
                for ((name, entry) in own.entries.toSortedMap()) row(path, "e", listOf(name, entry?.first, entry?.second))
            }
            // The only cell with a text of its own. It is the last one, so it may have a tab.
            for (line in properties[path].orEmpty()) append(path).append("\tp\t").append(line).append('\n')
        }
    }

    companion object {
        const val ROOT = "."
        const val NONE = "-"
        private val sha = Regex("[0-9a-f]{64}")

        fun parse(text: String): PublishedList {
            val nodes = linkedMapOf<String, PublishedNode>()
            val identities = mutableMapOf<String, PackageIdentity>()
            val entries = mutableMapOf<String, MutableMap<String, Pair<Long, String>?>>()
            val properties = mutableMapOf<String, MutableList<String>>()
            var image: Pair<String, Long>? = null
            text.removeSuffix("\n").split('\n').forEachIndexed { index, line ->
                val cells = line.split('\t')
                fun need(ok: Boolean) = require(ok) { "BLOCKED: line ${index + 1} is no row of a list of a published image" }
                fun known(cell: String) = cell.takeIf { it != NONE }
                fun measured(size: String, sha256: String): Pair<Long, String> {
                    val length = size.toLongOrNull() ?: -1
                    need(length >= 0 && sha.matches(sha256))
                    return length to sha256
                }
                need(cells.size >= 3 && cells[0].isNotEmpty())
                val path = cells[0]
                when (cells[1]) {
                    PublishedNode.DIRECTORY, PublishedNode.FILE, PublishedNode.LINK -> {
                        need(cells.size == 10)
                        val content = if (cells[1] == PublishedNode.FILE) measured(cells[7], cells[8]) else null
                        need(nodes.put(path, PublishedNode(cells[1], cells.subList(2, 7), content?.first, content?.second, known(cells[9]))) == null)
                    }
                    "v" -> {
                        need(cells.size == 5)
                        identities[path] = PackageIdentity(cells[2], cells[3].toIntOrNull(), known(cells[4]))
                    }
                    "e" -> {
                        need(cells.size == 5)
                        entries.getOrPut(path) { mutableMapOf() }[cells[2]] = if (cells[4] == NONE) null else measured(cells[3], cells[4])
                    }
                    "p" -> properties.getOrPut(path) { mutableListOf() } += line.split('\t', limit = 3)[2]
                    "i" -> {
                        need(cells.size == 4)
                        image = measured(cells[3], cells[2]).let { (size, sha256) -> sha256 to size }
                    }
                    else -> need(false)
                }
            }
            return PublishedList(nodes, (entries.keys + identities.keys).associateWith { PublishedPackage(entries[it].orEmpty(), identities[it]) }, properties, image)
        }
    }
}
