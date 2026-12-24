// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxext4

import org.lumen.gradle.erofs.paxreceipt.hex

/**
 * What the separate reader found in one image. It is compared as a whole with the order and the nodes of the archive: a row for every
 * node, nothing beside them, and one time everywhere.
 */
internal class Ext4Read private constructor(val sha256: String, private val head: Map<String, List<String>>, private val nodes: List<List<String>>) {
    val blocks get() = head.getValue("blocks")[0].toLong()
    val freeBlocks get() = head.getValue("blocks")[1].toLong()
    val inodes get() = head.getValue("inodes")[0].toLong()

    fun requireOrder(order: Ext4Order, bytes: Long) {
        fun same(name: String, vararg wanted: Any) = check(head[name] == wanted.map { "$it" }) { "The separate reader found $name ${head[name]}, not ${wanted.toList()}" }
        same("hash-seed", order.hashSeed)
        same("volume", Ext4Order.LABEL)
        same("mounted", Ext4Order.LABEL)
        same("epoch", order.epochSeconds)
        same("foreign-times", 0)
        same("features", *FEATURES)
        same("filesystem", "ext4", order.uuid, bytes)
        check(head.getValue("blocks")[2] == "0") { "The separate reader found blocks kept for the super user" }
        val least = Ext4Order.leastFree(order.reserve)
        check(freeBlocks >= least) { "The separate reader found $freeBlocks free blocks, and $least are the reserve" }
    }

    /** Returns the number of files. The first difference is named with its path and what is different. */
    fun requireNodes(items: List<Ext4Item>): Int {
        val found = nodes.associateBy { it[0] }
        val wanted = items.associate { item -> item.path.ifEmpty { "." } to row(item) }
        val missing = wanted.keys - found.keys
        val foreign = found.keys - wanted.keys
        check(missing.isEmpty() && foreign.isEmpty()) { "The separate reader misses ${missing.size} nodes and found ${foreign.size} others, the first is ${(missing + foreign).min()}" }
        val different = wanted.mapNotNull { (path, row) -> COLUMNS.filterIndexed { index, _ -> row[index] != found.getValue(path)[index + 1] }.takeIf { it.isNotEmpty() }?.let { path to it } }
        check(different.isEmpty()) { "The separate reader found ${different.size} different nodes, the first is ${different.minBy { it.first }.run { "$first in $second" }}" }
        return items.count { it.type == 'F' }
    }

    companion object {
        private val COLUMNS = listOf("kind", "mode", "owner", "group", "label", "capability", "names", "size", "content")
        /** ext_attr and dir_index; filetype and extent; sparse_super, large_file, huge_file, uninit_bg, dir_nlink and extra_isize. */
        private val FEATURES = arrayOf<Any>("0x28", "0x42", "0x7b")
        private val HEAD = mapOf("hash-seed" to 1, "volume" to 1, "mounted" to 1, "epoch" to 1, "foreign-times" to 1, "features" to 3, "inodes" to 3, "blocks" to 3,
            "ext4-census" to 1, "origin" to 1, "image" to 2, "filesystem" to 3)
        private val DIGEST = Regex("[0-9a-f]{64}")

        private fun row(item: Ext4Item): List<String> {
            val kind = when (item.type) { 'D' -> "directory"; 'F' -> "regular"; else -> "symlink" }
            val capability = if (item.capability == 0uL) "none" else "0x${item.capability.toString(16)}:${hex(ext4Capability(item.capability))}"
            return listOf(kind, item.mode, "${item.uid}", "${item.gid}", item.label, capability) + when (item.type) {
                'D' -> listOf("-", "-", "-")
                'F' -> listOf("1", "${item.size}", item.sha256!!)
                else -> listOf("1", "${item.target!!.length}", "->" + item.target)
            }
        }

        /** Reads the table of Ext4Seen. Anything else is refused as a whole, never read in part. */
        fun of(table: String): Ext4Read {
            fun demand(ok: Boolean, what: String) = require(ok) { "The table of the separate reader has no valid $what" }
            val rows = table.split('\n').map { it.split('\t') }
            val first = HEAD.size + 1
            demand(rows.size >= first + 2 && rows.last() == listOf("") && rows[0] == listOf("ext4-seen", "1") &&
                rows[rows.size - 2] == listOf("end", "${rows.size - first - 2}"), "beginning and end")
            val head = HEAD.entries.mapIndexed { index, (name, size) ->
                demand(rows[index + 1].size == size + 1 && rows[index + 1][0] == name, name)
                name to rows[index + 1].drop(1)
            }.toMap()
            demand(DIGEST.matches(head.getValue("image")[0]), "image digest")
            demand(listOf("inodes", "blocks").all { name -> head.getValue(name).all { it.toLongOrNull() != null } }, "counts")
            val nodes = rows.subList(first, rows.size - 2).map { row ->
                demand(row.size == 12 && row[0] == "node", "node")
                // Which number an inode has is no matter of the archive.
                row.subList(1, 8) + row.subList(9, 12)
            }
            demand(nodes.distinctBy { it[0] }.size == nodes.size, "list of paths")
            return Ext4Read(head.getValue("image")[0], head, nodes)
        }
    }
}
