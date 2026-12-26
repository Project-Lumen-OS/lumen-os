// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.paxreader

internal const val BLOCK = 4096
/** Where the superblock begins. */
internal const val SUPER = 1024

/**
 * Exact cause of a refusal. Tests compare it, so a case cannot pass because of an unrelated check. Those behind LIMIT
 * belong to every image, the four before it only to a compressed one. NODE_TIME is no refusal of this
 * reader, which returns the times. It belongs to a caller that has no place for them.
 */
enum class PaxReaderReason {
    INPUT, PIN, FS_CONFIG, FILE_CONTEXTS, TOOL,
    CLUSTER_MAP, CLUSTER_DATA, CAPABILITY, NODE_TIME, LIMIT,
    SIZE, BOOT_AREA, MAGIC, CHECKSUM, SUPERBLOCK, ROOT, OUT_OF_BOUNDS, OVERLAP, REVISITED,
    INODE_FORMAT, INODE_TYPE, INODE_FIELD, INODE_COUNT, LINKS, DATA_LAYOUT,
    XATTR_AREA, XATTR_SHARED, XATTR_NAME, XATTR_FILTER, LABEL,
    DIRECTORY, ENTRY_NAME, ENTRY_TYPE, LINK, UNACCOUNTED,
}

class PaxReaderRefusal(val reason: PaxReaderReason, detail: String) : IllegalArgumentException("$reason: $detail")

internal inline fun demand(ok: Boolean, reason: PaxReaderReason, detail: () -> String) {
    if (!ok) throw PaxReaderRefusal(reason, detail())
}
