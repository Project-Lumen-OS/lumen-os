// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.linkpax

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarConstants
import org.lumen.imageplan.PrepackTreeAudit
import org.lumen.imageplan.PrepackTreeAudit.Payload
import java.nio.file.attribute.FileTime
import java.time.Instant

/**
 * One symbolic link of an audited tree as a TAR/PAX record in memory, in the form that ErofsPax gives to files.
 * The target is text. It is never resolved, normalized or looked up, and nothing here opens a file.
 * A value that this form cannot carry exactly is refused instead of being cut or repaired.
 */
internal object LinkPax {
    enum class Issue { KIND, PATH, TARGET_MISSING, TARGET_UNSUPPORTED, MODE, UID, GID, LABEL, EPOCH }

    class Rejected(val issue: Issue) : IllegalArgumentException("link record: $issue")

    // The longest target Linux can store: PATH_MAX without the terminating NUL.
    private const val TARGET_LIMIT = 4095
    // Seven octal digits of the header. The library refuses larger ids in ErofsPax as well.
    private const val ID_LIMIT = 2_097_151
    private val mode = Regex("[0-7]{4}")
    private val context = Regex("[A-Za-z0-9_]+:[A-Za-z0-9_]+:[A-Za-z0-9_]+:[A-Za-z0-9_.,:-]+")

    /** The header for a writer that already has its own stream. The stream has to use LONGFILE_POSIX. */
    fun entry(link: PrepackTreeAudit.Entry, epoch: Long): TarArchiveEntry {
        val target = checked(link, epoch).target
        val a = link.node.attributes
        return TarArchiveEntry(link.path, TarConstants.LF_SYMLINK).apply {
            linkName = target
            setIds(requireNotNull(a.uid), requireNotNull(a.gid))
            userName = ""
            groupName = ""
            mode = a.mode.toInt(8)
            setLastModifiedTime(FileTime.from(Instant.ofEpochSecond(epoch)))
            addPaxHeader("SCHILY.xattr.security.selinux", requireNotNull(a.label) + '\u0000')
        }
    }

    /** Paths follow ImageMetadataWriter, attributes PrepackTreeAudit. */
    fun checked(link: PrepackTreeAudit.Entry, epoch: Long): Payload.Symlink {
        val payload = link.node.payload as? Payload.Symlink ?: throw Rejected(Issue.KIND)
        demand(link.path.all { it in '!'..'~' && it != '#' && it != '\\' } &&
            link.path.split('/').none { it.isEmpty() || it == "." || it == ".." }, Issue.PATH)
        demand(payload.target.isNotEmpty(), Issue.TARGET_MISSING)
        demand(payload.target.length <= TARGET_LIMIT && payload.target.all { it in '!'..'~' }, Issue.TARGET_UNSUPPORTED)
        val a = link.node.attributes
        demand(mode.matches(a.mode), Issue.MODE)
        demand(a.uid?.let { it in 0..ID_LIMIT } == true, Issue.UID)
        demand(a.gid?.let { it in 0..ID_LIMIT } == true, Issue.GID)
        demand(a.label?.let(context::matches) == true, Issue.LABEL)
        demand(epoch in 1..4_294_967_295L, Issue.EPOCH)
        return payload
    }

    private fun demand(ok: Boolean, issue: Issue) {
        if (!ok) throw Rejected(issue)
    }
}
