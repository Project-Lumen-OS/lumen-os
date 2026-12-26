// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.packwire

import org.lumen.gradle.erofs.ErofsProfile
import org.lumen.gradle.erofs.PreparedErofsIdentity
import org.lumen.gradle.erofs.inputValues
import org.lumen.gradle.erofs.paxprofile.PaxErofsAttribute
import org.lumen.gradle.erofs.paxprofile.PaxErofsProfile
import org.lumen.gradle.erofs.paxprofile.PaxErofsSource
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat

/** Attributes declared by fs_config and file_contexts that an image has to keep. */
enum class PackWireAttribute { OWNER, MODE, LABEL, CAPABILITY }

/** [type] is D, F or L, the letters of the tree digest. [capability] is the permitted mask, 0 for none. */
internal data class PackWireEntry(val key: String, val type: Char, val owner: String, val mode: String, val capability: ULong = 0uL)

/**
 * What an image loses with one exact profile. Exhaustive on purpose: a new profile does not
 * compile here until its handling of both metadata files is proven on the pinned executable.
 */
internal fun ErofsProfile.losses(entry: PackWireEntry): Set<PackWireAttribute> = when (this) {
    // Read from the declaration of the profile, for any entry. That is what this gate can know before there is an image:
    // PaxErofsPack publishes one only if PaxErofsProfile.conclude finds every attribute of the archive in it again.
    ErofsProfile.PAX_LZ4HC_NOINLINE_V1 -> PaxErofsProfile.PAX_LZ4HC_NOINLINE_V1.losses(entry)
    ErofsProfile.PAX_LZ4HC_NOINLINE_64K_V1 -> PaxErofsProfile.PAX_LZ4HC_NOINLINE_64K_V1.losses(entry)
    // debugfs sets each of them for every node, and Ext4Read refuses an image in which one of them is another one.
    ErofsProfile.PAX_EXT4_V1 -> emptySet()
}

internal fun PaxErofsProfile.losses(entry: PackWireEntry): Set<PackWireAttribute> {
    fun loses(attribute: PaxErofsAttribute) = sources[attribute] != PaxErofsSource.ARCHIVE
    return setOfNotNull(
        PackWireAttribute.OWNER.takeIf { loses(PaxErofsAttribute.UID) || loses(PaxErofsAttribute.GID) },
        PackWireAttribute.MODE.takeIf { loses(PaxErofsAttribute.MODE) },
        PackWireAttribute.LABEL.takeIf { loses(PaxErofsAttribute.LABEL) },
        // A capability comes out of the archive in the way a label does.
        PackWireAttribute.CAPABILITY.takeIf { entry.capability != 0uL && loses(PaxErofsAttribute.LABEL) },
    )
}

/** Values that were checked against each other. A statement about inputs, never an approval. [planSha256] is that of the approved plan among them. */
internal class PackWireBinding(
    private val values: Map<String, Any>,
    private val profile: ErofsProfile,
    private val losses: Map<PackWireAttribute, Int>,
    val planSha256: String,
) {
    fun render(): String = buildString {
        appendLine("schema=packwire-v1")
        appendLine("purpose=input-binding-not-an-approval")
        for ((name, value) in values) appendLine("$name=$value")
        appendLine("profile=$profile")
        // Most trees have no capability at all, and the record of such a tree does not mention any.
        for (attribute in PackWireAttribute.entries) if (attribute != PackWireAttribute.CAPABILITY || attribute in losses) {
            appendLine("lost.$attribute=${losses[attribute] ?: 0}")
        }
    }

    fun requireNoLoss() = check(losses.isEmpty()) {
        "Refused before packaging: $profile would lose Android metadata $losses"
    }
}

internal class PackWireSource(
    private val tree: Path,
    private val fsConfig: Path,
    private val fileContexts: Path,
    private val layoutRecord: Path,
    private val planRecord: Path,
    private val identity: PreparedErofsIdentity,
    private val profile: ErofsProfile,
    private val mkfsSha256: String,
    private val fsckSha256: String,
) {
    fun bind(): PackWireBinding {
        require(SHA256.matches(mkfsSha256) && SHA256.matches(fsckSha256)) { "Invalid declared executable SHA-256" }
        val plan = PackWirePlan.read(planRecord, identity.target.modelId)
        val fsBytes = readPlain(fsConfig)
        val contextBytes = readPlain(fileContexts)
        val layout = requireNotNull(PACKWIRE_LAYOUT.matchEntire(readPlain(layoutRecord).decodeToString())) { "Invalid layout record" }
        val (modelId, layoutId, base, partition, fsHash, contextHash) = layout.destructured
        plan.requireLayout(modelId, layoutId, base, partition)
        require(sha256(fsBytes) == fsHash) { "fs_config does not belong to this layout record" }
        require(sha256(contextBytes) == contextHash) { "file_contexts does not belong to this layout record" }

        val entries = parseMetadata(fsBytes.decodeToString(), contextBytes.decodeToString(), partition, plan.capabilitiesSha256 != null)
        plan.requireCapabilities("fs_config", entries.filter { it.capability != 0uL }.associate { it.key to it.capability })
        require(tree.toRealPath() == tree) { "Linked or non-canonical prepared tree" }
        val nodes = scanTree(tree)
        for (node in nodes) {
            require(node.type != 'X') { "Special entries not permitted in the prepared tree" }
            require(node.links == 1) { "Hard links not permitted in the prepared tree" }
            require(node.type == 'L' || node.mode == if (node.type == 'D') 0x1ed else 0x1a4) { "Prepared tree must be staged as 0755/0644" }
        }
        val declared = entries.associate { it.key to it.type }
        require(declared.size == entries.size && declared == nodes.associate { it.key to it.type }) {
            "Prepared tree and Android metadata list different entries"
        }

        val values = linkedMapOf<String, Any>(
            "layoutId" to layoutId, "baseArtifactSha256" to base, "partition" to partition,
            "treeSha256" to treeDigest(nodes), "entries" to nodes.size,
        )
        values += identity.inputValues()
        values += linkedMapOf(
            "mkfsSha256" to mkfsSha256, "fsckSha256" to fsckSha256,
            "fsConfigSha256" to fsHash, "fileContextsSha256" to contextHash,
        )
        plan.capabilitiesSha256?.let { values["capabilitiesSha256"] = it }
        return PackWireBinding(values, profile, entries.flatMap { profile.losses(it) }.groupingBy { it }.eachCount(), plan.recordSha256)
    }
}

/** Names, kinds, modes, hard links and link targets, which Gradle does not fingerprint for an input directory. */
internal fun packWireCensus(tree: Path): String =
    sha256(scanTree(tree).joinToString("\u0000") { "${it.key}\u0000${it.type}${it.mode}:${it.links}${it.target}" }.toByteArray())

private val SHA256 = Regex("[0-9a-f]{64}")
/** layout.txt as PackWireLayout of the planner writes it. The reader of the receipt takes it from here too. */
internal val PACKWIRE_LAYOUT = Regex(
    "schema=packwire-layout-v1\nmodelId=(.+)\nlayoutId=([0-9a-f]{64})\nbaseArtifactSha256=([0-9a-f]{64})\n" +
        "partition=([a-z][a-z0-9_]*)\nfsConfigSha256=([0-9a-f]{64})\nfileContextsSha256=([0-9a-f]{64})\n"
)

// Exactly the lines written by ImageMetadataWriter (/36); anything else is refused, not repaired.
private val FS_LINE = Regex("(\\S+) ([0-9]+ [0-9]+) ([0-7]{4}) capabilities=0x(0|[1-9a-f][0-9a-f]{0,10})")
private val CONTEXT_LINE = Regex("/(\\S+)\\\\z (-d|--|-l) \\S+")
private val CONTEXT_META = Regex("[\\\\.^$|?*+()\\[\\]{}]")

/** Without [capable], which only the approved plan can state, a line with a capability is as foreign as any other. */
private fun parseMetadata(fsConfig: String, fileContexts: String, partition: String, capable: Boolean): List<PackWireEntry> {
    require(fsConfig.endsWith('\n') && fileContexts.endsWith('\n')) { "Truncated Android metadata" }
    val fsLines = fsConfig.removeSuffix("\n").split('\n')
    val contextLines = fileContexts.removeSuffix("\n").split('\n')
    require(fsLines.size == contextLines.size) { "fs_config and file_contexts list different entries" }
    return fsLines.zip(contextLines) { fsLine, contextLine ->
        val (path, owner, mode, mask) = requireNotNull(FS_LINE.matchEntire(fsLine)?.takeIf { capable || it.groupValues[4] == "0" }) {
            "Unsupported fs_config line"
        }.destructured
        val (pattern, kind) = requireNotNull(CONTEXT_LINE.matchEntire(contextLine)) { "Unsupported file_contexts line" }.destructured
        require(pattern == CONTEXT_META.replace(path) { "\\" + it.value }) { "fs_config and file_contexts list different entries" }
        require(path == partition || path.startsWith("$partition/")) { "Entry outside the partition" }
        require(mask == "0" || kind == "--") { "Capability of an entry that is not a file" }
        PackWireEntry(path.removePrefix(partition).removePrefix("/"), when (kind) { "-d" -> 'D'; "-l" -> 'L'; else -> 'F' }, owner, mode, mask.toULong(16))
    }
}

private class Node(val key: String, val path: Path, val type: Char, val mode: Int, val links: Int) {
    /** As text, empty for anything else. */
    val target: String = if (type == 'L') Files.readSymbolicLink(path).toString() else ""
}

/** Preorder with siblings sorted by name, the order of the digest below. Never follows a link. */
private fun scanTree(root: Path): List<Node> = buildList {
    fun visit(path: Path, key: String) {
        val unix = Files.readAttributes(path, "unix:mode,nlink", NOFOLLOW_LINKS)
        val mode = unix.getValue("mode") as Int
        val type = when (mode and 0xf000) { 0x4000 -> 'D'; 0x8000 -> 'F'; 0xa000 -> 'L'; else -> 'X' }
        add(Node(key, path, type, mode and 0xfff, if (type == 'D') 1 else unix.getValue("nlink") as Int))
        if (type != 'D') return
        val children = Files.newDirectoryStream(path).use { stream -> stream.sortedBy { it.fileName.toString() } }
        for (child in children) visit(child, if (key.isEmpty()) "${child.fileName}" else "$key/${child.fileName}")
    }
    visit(root, "")
}

/** The value treeSha256 of the record. PaxReceiptDocuments works it out again from the inventory. */
private fun treeDigest(nodes: List<Node>): String {
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update("erofs-neutral-v1\n".toByteArray())
    for (node in nodes) {
        val line = when (node.type) {
            'D' -> "D\t${node.key.ifEmpty { "." }}\n"
            'L' -> "L\t${node.key}\t${node.target}\n"
            else -> "F\t${node.key}\t${sha256(node.path)}\n"
        }
        digest.update(line.toByteArray())
    }
    return HexFormat.of().formatHex(digest.digest())
}

private fun readPlain(path: Path): ByteArray {
    require(Files.isRegularFile(path, NOFOLLOW_LINKS)) { "Expected a plain file: ${path.fileName}" }
    return Files.newInputStream(path, NOFOLLOW_LINKS).use { it.readAllBytes() }
}

internal fun sha256(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

private fun sha256(path: Path): String {
    val digest = MessageDigest.getInstance("SHA-256")
    DigestInputStream(Files.newInputStream(path, NOFOLLOW_LINKS), digest).use { it.transferTo(java.io.OutputStream.nullOutputStream()) }
    return HexFormat.of().formatHex(digest.digest())
}
