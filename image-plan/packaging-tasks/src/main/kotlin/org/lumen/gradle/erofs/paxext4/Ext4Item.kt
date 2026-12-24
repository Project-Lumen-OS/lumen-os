// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxext4

import org.lumen.gradle.erofs.paxreceipt.storedCapability
import java.nio.file.Files
import java.nio.file.Path

/** One node as both documents of the archive say it. [path] is "" for the root, [type] is D, F or L. [size] is known once the archive was read. */
internal data class Ext4Item(
    val path: String, val type: Char, val mode: String, val uid: Long, val gid: Long, val label: String,
    val capability: ULong, val sha256: String?, val target: String?, val size: Long = 0,
) {
    val place get() = "/$path"
}

/** The nodes in the order of the archive. Syntax, agreement and digests of both documents were checked when it was handed over. */
internal fun ext4Items(inventory: Path, declarations: Path): List<Ext4Item> {
    fun rows(path: Path, name: String) = Files.readAllLines(path, Charsets.ISO_8859_1).map { it.split('\t') }.filter { it[0] == name }
    val declared = rows(declarations, "entry").associateBy { it[1] }
    val items = rows(inventory, "node").map { (_, path, kind, mask, content) ->
        val row = requireNotNull(declared[path]) { "Documents list different nodes" }
        val type = requireNotNull(mapOf("directory" to 'D', "regular" to 'F', "symlink" to 'L')[kind]) { "Kind outside the proven case" }
        // debugfs reads its commands word by word. A place of this form needs no quotes, and nobody has to know how it reads them.
        require(path.none { it in "\"'`<>" || it !in '!'..'~' }) { "Name outside the proven case: $path" }
        Ext4Item(if (path == ".") "" else path, type, row[2], row[3].toLong(), row[4].toLong(), row[5], mask.removePrefix("0x").toULong(16),
            content.takeIf { type == 'F' }, if (type == 'L') content.removePrefix("->") else null)
    }
    require(items.size == declared.size && items.distinctBy { it.path }.size == items.size) { "Documents list different nodes" }
    require(items.firstOrNull()?.run { path.isEmpty() && type == 'D' } == true) { "The root is not the first node" }
    require(items.any { it.path == LOST && it.type == 'D' }) { "mke2fs always makes $LOST, and the documents do not name it" }
    require(items.none { it.path.startsWith("$LOST/") }) { "mke2fs puts nothing into $LOST" }
    return items
}

internal const val LOST = "lost+found"

/**
 * What debugfs has to do after mke2fs: owner, mode, label and capability of every node, in the order of [items]. [labels] and
 * [capabilities] name the file that holds a value. Nothing is left to what the host said about the staged tree.
 */
internal fun ext4Commands(items: List<Ext4Item>, labels: Map<String, String>, capabilities: Map<ULong, String>): List<String> = items.flatMap {
    val type = when (it.type) { 'D' -> "04"; 'F' -> "010"; else -> "012" }
    listOfNotNull(
        "set_inode_field ${it.place} mode $type${it.mode}",
        "set_inode_field ${it.place} uid ${it.uid}",
        "set_inode_field ${it.place} gid ${it.gid}",
        "ea_set -f ${labels.getValue(it.label)} ${it.place} security.selinux",
        if (it.capability == 0uL) null else "ea_set -f ${capabilities.getValue(it.capability)} ${it.place} security.capability",
    )
}

/** A label is stored with its final zero byte, as the Android build stores it. */
internal fun ext4Label(label: String): ByteArray = label.toByteArray(Charsets.US_ASCII) + 0
internal fun ext4Capability(permitted: ULong): ByteArray = storedCapability(permitted)
