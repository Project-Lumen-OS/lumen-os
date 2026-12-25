// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import java.time.Instant
import java.util.HexFormat

/** Read-only audit of a quiescent, trusted Linux staging output; it does not verify APK bytes
 * or observe any Android inode. The caller supplies an independently pinned inventory digest
 * and a host ownership/layout expectation, never values inferred from the staging output.
 */
internal object ProjectionMetadataAudit {
    enum class Issue { ENVELOPE, KIND, MODE, OWNER, MTIME, LINK_COUNT, INVENTORY, INVENTORY_SCHEMA, TREE_SET }
    class Mismatch(val issue: Issue) : IllegalStateException("projection metadata: $issue")
    data class Staging(val uid: Int, val gid: Int, val rootMode: Int, val treesMode: Int, val inventoryMode: Int)
    enum class ImageInodes { NOT_TESTED }
    data class Result(
        val inventorySha256: String, val inventoryRows: Int, val models: Int, val files: Int,
        val directories: Int, val uidDeclarations: Int, val gidDeclarations: Int, val labelDeclarations: Int,
        val imageInodes: ImageInodes = ImageInodes.NOT_TESTED,
    )

    private val digest = Regex("[0-9a-f]{64}")
    private val segment = Regex("[A-Za-z0-9._-]+")
    private val octal = Regex("[0-7]{4}")
    private const val maxInventory = 2 * 1024 * 1024
    private val epoch = FileTime.from(Instant.ofEpochSecond(946684800))
    private enum class Kind(val bits: Int, val mode: Int) { DIR(0x4000, 0x1ed), FILE(0x8000, 0x1a4) }
    private data class Inventory(
        val nodes: Map<String, Kind>, val rows: Int, val models: Int, val uid: Int, val gid: Int, val label: Int,
    )

    private fun demand(ok: Boolean, issue: Issue) { if (!ok) throw Mismatch(issue) }
    private fun safe(s: String) = segment.matches(s) && s != "." && s != ".."
    private fun declaredId(s: String) = s == "-" || (s.matches(Regex("[0-9]{1,10}")) && s.toUIntOrNull() != null)

    private fun inode(p: Path, kind: Kind, mode: Int, staging: Staging, time: FileTime? = null) {
        val a = Files.readAttributes(p, "unix:mode,uid,gid,nlink,lastModifiedTime", NOFOLLOW_LINKS)
        val actual = a.getValue("mode") as Int
        demand(actual and 0xf000 == kind.bits, Issue.KIND)
        demand(actual and 0xfff == mode, Issue.MODE)
        demand(a["uid"] == staging.uid && a["gid"] == staging.gid, Issue.OWNER)
        if (kind == Kind.FILE) demand(a["nlink"] == 1, Issue.LINK_COUNT)
        if (time != null) demand(a["lastModifiedTime"] == time, Issue.MTIME)
    }

    private fun parse(bytes: ByteArray): Inventory {
        val text = Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        demand(text.endsWith('\n') && '\r' !in text, Issue.INVENTORY_SCHEMA)
        val nodes = mutableMapOf<String, Kind>()
        val models = mutableSetOf<String>()
        val destinations = mutableSetOf<String>()
        var rows = 0
        var uid = 0
        var gid = 0
        var label = 0
        for (line in text.dropLast(1).lineSequence()) {
            val row = line.split('\t')
            demand(row.size == 15, Issue.INVENTORY_SCHEMA)
            demand(safe(row[0]) && row[5].split('/').all(::safe), Issue.INVENTORY_SCHEMA)
            demand(octal.matches(row[6]) && declaredId(row[7]) && declaredId(row[8]) && row[9].isNotBlank(), Issue.INVENTORY_SCHEMA)
            val model = row[0]
            models += model
            nodes.putIfAbsent(model, Kind.DIR)
            val path = "$model/${row[5]}"
            demand(destinations.add(path), Issue.INVENTORY_SCHEMA)
            demand((row[13] == "-") == (row[14] == "-"), Issue.INVENTORY_SCHEMA)
            rows++
            if (row[7] != "-") uid++
            if (row[8] != "-") gid++
            if (row[9] != "-") label++
            if (row[14] == "-") continue
            demand(digest.matches(row[14]), Issue.INVENTORY_SCHEMA)
            demand(nodes.putIfAbsent(path, Kind.FILE) == null, Issue.INVENTORY_SCHEMA)
            var parent = path.substringBeforeLast('/')
            while (parent != model) {
                demand(nodes.putIfAbsent(parent, Kind.DIR) != Kind.FILE, Issue.INVENTORY_SCHEMA)
                parent = parent.substringBeforeLast('/')
            }
        }
        demand(rows > 0, Issue.INVENTORY_SCHEMA)
        return Inventory(nodes, rows, models.size, uid, gid, label)
    }

    fun verify(root: Path, expectedInventorySha256: String, staging: Staging): Result {
        demand(digest.matches(expectedInventorySha256), Issue.INVENTORY)
        inode(root, Kind.DIR, staging.rootMode, staging)
        val names = Files.newDirectoryStream(root).use { entries -> entries.map { it.fileName.toString() }.toSet() }
        demand(names == setOf("trees", "inventory.tsv"), Issue.ENVELOPE)
        val trees = root.resolve("trees")
        val index = root.resolve("inventory.tsv")
        inode(trees, Kind.DIR, staging.treesMode, staging)
        inode(index, Kind.FILE, staging.inventoryMode, staging)
        val bytes = Files.newInputStream(index, NOFOLLOW_LINKS).use { it.readNBytes(maxInventory + 1) }
        demand(bytes.size <= maxInventory, Issue.INVENTORY)
        val actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
        demand(actual == expectedInventorySha256, Issue.INVENTORY)
        val expected = try {
            parse(bytes)
        } catch (_: java.nio.charset.CharacterCodingException) {
            throw Mismatch(Issue.INVENTORY_SCHEMA)
        }
        val remaining = expected.nodes.toMutableMap()
        val dirs = ArrayDeque<Path>()
        dirs.addLast(trees)
        while (dirs.isNotEmpty()) {
            Files.newDirectoryStream(dirs.removeLast()).use { entries ->
                for (path in entries) {
                    val relative = trees.relativize(path).toString()
                    val kind = remaining.remove(relative) ?: throw Mismatch(Issue.TREE_SET)
                    inode(path, kind, kind.mode, staging, epoch)
                    // Do not open unknown children or descend into a link as a directory.
                    if (kind == Kind.DIR) dirs.addLast(path)
                }
            }
        }
        demand(remaining.isEmpty(), Issue.TREE_SET)
        return Result(actual, expected.rows, expected.models, expected.nodes.count { it.value == Kind.FILE },
            expected.nodes.count { it.value == Kind.DIR }, expected.uid, expected.gid, expected.label)
    }
}
