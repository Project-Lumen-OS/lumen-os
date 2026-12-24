// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxext4

import org.lumen.gradle.erofs.PRIVATE_DIR
import org.lumen.gradle.erofs.paxreceipt.hex
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest

/**
 * Writes the nodes of a verified archive into the new directory [root], for mke2fs -d. Kinds, names, contents and link targets only:
 * the owner is the one of this process, modes are private, and Ext4Commands says the true ones. Returns the items with their sizes.
 *
 * The handover compared every byte of the archive with the documents, so only lengths are taken from it here. Content that is not the
 * one of the inventory is refused all the same.
 */
internal fun ext4Tree(archive: Path, items: List<Ext4Item>, root: Path, epochSeconds: Long): List<Ext4Item> {
    val time = FileTime.fromMillis(epochSeconds * 1000)
    val sized = Files.newInputStream(archive, NOFOLLOW_LINKS).buffered(1 shl 16).use { input ->
        items.map { item ->
            val records = size(block(input), 'x', item)
            skip(input, padded(records), item)
            val size = size(block(input), when (item.type) { 'D' -> '5'; 'F' -> '0'; else -> '2' }, item)
            val target = root.resolve(item.path)
            when (item.type) {
                'D' -> Files.createDirectory(target, PRIVATE_DIR)
                'L' -> {
                    Files.createSymbolicLink(target, Path.of(item.target!!))
                    require("${Files.readSymbolicLink(target)}" == item.target) { "Link target cannot be staged unchanged: ${item.path}" }
                }
                else -> {
                    content(input, item, size, target)
                    skip(input, padded(size) - size, item)
                    Files.setLastModifiedTime(target, time)
                }
            }
            item.copy(size = size)
        }.also { require(block(input).all { it.toInt() == 0 }) { "The archive goes on after its documents" } }
    }
    // Afterwards, because every node changes the time of its directory.
    for (item in sized) if (item.type == 'D') Files.setLastModifiedTime(root.resolve(item.path), time)
    return sized
}

private const val TAR = 512
private val PRIVATE_FILE = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))

private fun padded(size: Long) = (size + TAR - 1) / TAR * TAR
private fun block(input: InputStream): ByteArray = input.readNBytes(TAR).also { require(it.size == TAR) { "The archive ends early" } }
private fun skip(input: InputStream, count: Long, item: Ext4Item) = try { input.skipNBytes(count) } catch (e: java.io.EOFException) {
    throw IllegalArgumentException("The archive ends in ${item.place}", e)
}

private fun size(header: ByteArray, type: Char, item: Ext4Item): Long {
    require(header[156].toInt().toChar() == type) { "The archive has another kind of node than its documents: ${item.place}" }
    return requireNotNull(String(header, 124, 11, Charsets.ISO_8859_1).toLongOrNull(8)) { "The archive has no length for ${item.place}" }
}

private fun content(input: InputStream, item: Ext4Item, size: Long, target: Path) {
    val sha = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(1 shl 16)
    Files.newOutputStream(Files.createFile(target, PRIVATE_FILE), WRITE, NOFOLLOW_LINKS).use { out ->
        var left = size
        while (left > 0) {
            val count = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            require(count > 0) { "The archive ends in ${item.place}" }
            sha.update(buffer, 0, count)
            out.write(buffer, 0, count)
            left -= count
        }
    }
    require(hex(sha.digest()) == item.sha256) { "The archive has another content than its documents: ${item.place}" }
}

/** The files that debugfs reads the values of labels and capabilities from, by value. They lie in [directory], the working directory of the program. */
internal class Ext4Values(items: List<Ext4Item>, directory: Path) {
    val labels = items.map { it.label }.distinct().withIndex().associate { (index, label) -> label to file(directory, "label-$index", ext4Label(label)) }
    val capabilities = items.map { it.capability }.filter { it != 0uL }.distinct().withIndex()
        .associate { (index, mask) -> mask to file(directory, "capability-$index", ext4Capability(mask)) }

    private fun file(directory: Path, name: String, bytes: ByteArray): String {
        Files.write(directory.resolve(name), bytes, CREATE_NEW, WRITE)
        return name
    }
}
