// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.linkread

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.HexFormat
import org.lumen.imageplan.PrepackTreeAudit.Entry
import org.lumen.imageplan.PrepackTreeAudit.Payload

/** Exact cause of a refusal. The first six concern one inode, the others a reading compared with an inventory. */
internal enum class LinkReadReason { TYPE, EMPTY, LIMIT, SIZE, NUL, TEXT, INVENTORY, READING, MISSING, EXTRA, KIND, TARGET }

/** As in the audit, the path stays out of the default text. The target is in neither. */
internal class LinkReadRefusal(val reason: LinkReadReason, val path: String? = null) : IllegalArgumentException("link: $reason")

private fun demand(ok: Boolean, reason: LinkReadReason, path: String? = null) {
    if (!ok) throw LinkReadRefusal(reason, path)
}

/**
 * The target of one symbolic link as stored in the image, issued only by [read]. Only well-formed UTF-8 is accepted,
 * so equal texts mean equal bytes and [bytes] returns exactly what was stored. [sha256] covers the same bytes.
 * The target is data: nothing here resolves, normalises or approves it, and no host path is touched.
 */
@ConsistentCopyVisibility
data class LinkTarget private constructor(val text: String, val sha256: String) {
    fun bytes(): ByteArray = text.toByteArray()

    companion object {
        /** PATH_MAX without its NUL. Linux cannot create a longer target. */
        private const val LIMIT = 4095L

        /**
         * [mode] is the whole inode mode and [size] the inode size. [pieces] are the located data in file order;
         * their positions are left alone and nothing is copied before the size has been accepted.
         */
        fun read(mode: Int, size: Long, pieces: List<ByteBuffer>): LinkTarget {
            demand(mode ushr 12 == 0xa, LinkReadReason.TYPE)
            demand(size != 0L, LinkReadReason.EMPTY)
            demand(size in 1..LIMIT, LinkReadReason.LIMIT)
            demand(pieces.sumOf { it.remaining().toLong() } == size, LinkReadReason.SIZE)
            val data = ByteArray(size.toInt())
            val all = ByteBuffer.wrap(data)
            for (piece in pieces) all.put(piece.duplicate())
            // Linux would stop at the first NUL and follow a shorter target than the one stored.
            demand(data.none { it.toInt() == 0 }, LinkReadReason.NUL)
            // The rule of PrepackTreeAudit and PackReadCompare: no inventory can hold such a target. Malformed UTF-8
            // decodes to U+FFFD, so it is refused together with a stored U+FFFD and never read as something else.
            val text = String(data, Charsets.UTF_8)
            demand(text.none { Character.isISOControl(it) || it == '\uFFFD' }, LinkReadReason.TEXT)
            return LinkTarget(text, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)))
        }
    }
}

/**
 * Requires the links of a reading to be exactly the links of [inventory], the entries of an audited tree, and
 * returns them by path. [reading] names every node that was read, keyed like the inventory (the root is the empty
 * key), with null for a node of another type. Those nodes and all attributes are left to PackReadCompare.
 */
internal fun verifyLinks(inventory: List<Entry>, reading: List<Pair<String, LinkTarget?>>): Map<String, LinkTarget> {
    val want = inventory.associate { it.path to it.node.payload }
    demand(want.size == inventory.size && want[""] == Payload.Directory, LinkReadReason.INVENTORY)
    val got = reading.toMap()
    demand(got.size == reading.size && "" in got && got[""] == null, LinkReadReason.READING)
    val links = linkedMapOf<String, LinkTarget>()
    for (path in (want.keys + got.keys).sorted()) {
        val expected = want[path] as? Payload.Symlink
        val actual = got[path]
        if (expected == null && actual == null) continue
        demand(path in got, LinkReadReason.MISSING, path)
        demand(path in want, LinkReadReason.EXTRA, path)
        if (expected == null || actual == null) throw LinkReadRefusal(LinkReadReason.KIND, path)
        demand(actual.text == expected.target, LinkReadReason.TARGET, path)
        links[path] = actual
    }
    return links
}
