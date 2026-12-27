// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packimage

import java.io.OutputStream
import java.nio.file.attribute.FileTime
import java.time.Instant
import java.util.Base64
import java.util.SortedMap
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.lumen.imageplan.FileCapability
import org.lumen.imageplan.Node
import org.lumen.imageplan.Payload

/**
 * The tar file that `mkfs.erofs --tar=f` makes an image of: every node in the order of the paths, with its owner, mode, label and capability, and one time for all of them. Nothing of it comes from
 * a file of this computer but the contents, which [content] writes. The same nodes give the same bytes.
 */
internal object ImageTar {
    private const val LABEL = "SCHILY.xattr.security.selinux"
    /** In Base64: the library writes a record as UTF-8 text, which would change every byte above 0x7f. */
    private const val CAPABILITY = "LIBARCHIVE.xattr.security.capability"

    fun write(nodes: SortedMap<String, Node>, capabilities: Map<String, ULong>, epoch: Long, out: OutputStream, content: (String, OutputStream) -> Unit) {
        val time = FileTime.from(Instant.ofEpochSecond(epoch))
        TarArchiveOutputStream(out).use { tar ->
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            for ((path, node) in nodes) {
                val payload = node.payload
                tar.putArchiveEntry(entry(path, payload).apply {
                    node.attributes.let { setIds(it.uid, it.gid); mode = it.mode.toInt(8); addPaxHeader(LABEL, checkNotNull(it.label) + '\u0000') }
                    userName = ""
                    groupName = ""
                    setLastModifiedTime(time)
                    capabilities[path]?.let { addPaxHeader(CAPABILITY, Base64.getEncoder().encodeToString(FileCapability.encode(it))) }
                })
                // The library refuses more or fewer bytes than the header has.
                if (payload is Payload.Regular) content(path, tar)
                tar.closeArchiveEntry()
            }
        }
    }

    private fun entry(path: String, payload: Payload) = when (payload) {
        Payload.Directory -> TarArchiveEntry(path.ifEmpty { "." } + "/")
        is Payload.Regular -> TarArchiveEntry(path).apply { size = payload.length }
        is Payload.Symlink -> TarArchiveEntry(path, TarConstants.LF_SYMLINK).apply { linkName = payload.target }
    }
}
