// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.lumen.imageplan.ImageMetadataWriter.Declarations
import org.lumen.imageplan.ImageMetadataWriter.Kind
import org.lumen.imageplan.ImageMetadataWriter.VerifiedInventory
import org.lumen.imageplan.linkpax.LinkPax
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import java.util.HexFormat

/**
 * Encode a private, immutable staging tree. The caller owns a disposable output until readback succeeds.
 * [write] packs a symbolic link as the text named in `targets`, after comparing it with the link on disk. It never follows one.
 * A file gets a capability only from a mask that the metadata writer accepted, never from an attribute on disk.
 */
internal object ErofsPax {
    // Base64 of the stored bytes. The library writes a record as UTF-8 text, which would change every byte above 0x7f.
    private const val CAPABILITY = "LIBARCHIVE.xattr.security.capability"

    fun write(
        tree: Path, inventory: VerifiedInventory, declarations: Declarations,
        expected: ImageMetadataWriter.Output, fileDigests: Map<String, String>,
        epoch: Long, destination: OutputStream, targets: Map<String, String> = emptyMap(),
    ) {
        require(epoch in 1..4_294_967_295L)
        require(tree.isAbsolute && tree.toRealPath() == tree && Files.isDirectory(tree, NOFOLLOW_LINKS))
        val checked = if (targets.isEmpty()) ImageMetadataWriter.render(inventory, declarations)
        else ImageMetadataWriter.renderLinks(inventory, declarations, targets)
        require(checked.fsConfig.contentEquals(expected.fsConfig) &&
            checked.fileContexts.contentEquals(expected.fileContexts)) { "Metadata mismatch" }
        val nodes = inventory.nodes.associate { it.relativePath to it.kind }
        val attrs = declarations.entries.associate { it.relativePath to it.attributes }
        val masks = inventory.nodes.associate { it.relativePath to it.verifiedCapabilityMask }
        require(fileDigests.keys == nodes.filterValues { it == Kind.REGULAR }.keys)
        val actual = Files.walk(tree).use { paths -> paths.map { tree.relativize(it).toString() }.toList().toSet() }
        require(actual == nodes.keys) { "Tree differs from inventory" }
        val keys = nodes.keys.sorted()
        for (key in keys) {
            val p = tree.resolve(key)
            // The real path of a link would be the one of its target, so a link is checked through its directory.
            val linked = nodes.getValue(key) == Kind.SYMLINK
            require(if (linked) p.parent.toRealPath() == p.parent else p.toRealPath() == p)
            when (nodes.getValue(key)) {
                Kind.DIRECTORY -> require(Files.isDirectory(p, NOFOLLOW_LINKS))
                Kind.REGULAR -> require(Files.isRegularFile(p, NOFOLLOW_LINKS) &&
                    Files.getAttribute(p, "unix:nlink", NOFOLLOW_LINKS) == 1)
                Kind.SYMLINK -> require(Files.isSymbolicLink(p) && Files.getAttribute(p, "unix:nlink", NOFOLLOW_LINKS) == 1 &&
                    Files.readSymbolicLink(p).toString() == targets.getValue(key)) { "Link mismatch" }
                Kind.OTHER -> error("Unsupported inode")
            }
        }
        TarArchiveOutputStream(destination).use { tar ->
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            for (key in keys) {
                val path = tree.resolve(key)
                val dir = nodes.getValue(key) == Kind.DIRECTORY
                val a = attrs.getValue(key)
                if (nodes.getValue(key) == Kind.SYMLINK) {
                    val link = PrepackTreeAudit.Node(PrepackTreeAudit.Payload.Symlink(targets.getValue(key)), a)
                    tar.putArchiveEntry(LinkPax.entry(PrepackTreeAudit.Entry(key, link), epoch))
                    tar.closeArchiveEntry()
                    continue
                }
                val name = if (dir) (key.ifEmpty { "." } + "/") else key
                val entry = TarArchiveEntry(name).apply {
                    setIds(requireNotNull(a.uid), requireNotNull(a.gid))
                    userName = ""
                    groupName = ""
                    mode = a.mode.toInt(8)
                    setLastModifiedTime(FileTime.from(Instant.ofEpochSecond(epoch)))
                    size = if (dir) 0L else Files.size(path)
                    addPaxHeader("SCHILY.xattr.security.selinux", requireNotNull(a.label) + '\u0000')
                    val mask = requireNotNull(masks[key])
                    if (mask != 0uL) addPaxHeader(CAPABILITY, Base64.getEncoder().encodeToString(FileCapability.encode(mask)))
                }
                tar.putArchiveEntry(entry)
                if (!dir) {
                    val hash = MessageDigest.getInstance("SHA-256")
                    DigestInputStream(Files.newInputStream(path, NOFOLLOW_LINKS), hash).use {
                        check(it.copyTo(tar) == entry.size)
                    }
                    check(HexFormat.of().formatHex(hash.digest()) == fileDigests.getValue(key)) { "Content mismatch" }
                }
                tar.closeArchiveEntry()
            }
        }
    }
}
