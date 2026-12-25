// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One reviewed answer: this regular file of the final tree has exactly this permitted mask. */
internal data class FileCapabilityRow(val relativePath: String, val permitted: ULong)

/**
 * All files of one final tree that may have security.capability. The rows come from a review, never from the tree or
 * from a reading of it, and the reviewed row of the model holds their digest. They travel with the census they speak
 * about. A census without them is the ordinary case: no node of it may have a capability.
 */
internal data class FileCapabilities(val rows: List<FileCapabilityRow>)

/**
 * The one stored form that is accepted: vfs_cap_data of revision 2 with the effective flag and nothing inheritable.
 * Whatever else Linux can store has no reviewed meaning here. It is refused by name and never converted.
 */
internal object FileCapability {
    enum class Issue { LENGTH, REVISION, EFFECTIVE, INHERITABLE, PERMITTED }

    class Rejected(val issue: Issue) : IllegalArgumentException("file capability: $issue")

    private const val SIZE = 20
    private const val REVISION = 0x02
    private const val EFFECTIVE = 0x000001
    // CAP_CHECKPOINT_RESTORE, the last one of Linux, is number 40.
    private const val COUNT = 41

    /** An empty set is not the absence of the attribute, so it is not accepted as a mask either. */
    fun known(permitted: ULong): Boolean = permitted != 0uL && permitted shr COUNT == 0uL

    fun encode(permitted: ULong): ByteArray {
        demand(known(permitted), Issue.PERMITTED)
        return words(SIZE).putInt(REVISION shl 24 or EFFECTIVE).putInt(permitted.toInt()).putInt(0)
            .putInt((permitted shr 32).toInt()).putInt(0).array()
    }

    fun decode(raw: ByteArray): ULong {
        // The revision decides about the length, so a sound value of another one is named for what it is.
        demand(raw.size >= Int.SIZE_BYTES, Issue.LENGTH)
        demand(raw[3].toInt() == REVISION, Issue.REVISION)
        demand(raw.size == SIZE, Issue.LENGTH)
        val (magic, low, lowInheritable, high, highInheritable) = words(SIZE).put(raw).flip().let { all -> List(SIZE / Int.SIZE_BYTES) { all.getInt() } }
        demand(magic and 0xffffff == EFFECTIVE, Issue.EFFECTIVE)
        demand(lowInheritable == 0 && highInheritable == 0, Issue.INHERITABLE)
        val permitted = high.toUInt().toULong() shl 32 or low.toUInt().toULong()
        demand(known(permitted), Issue.PERMITTED)
        return permitted
    }

    private fun words(size: Int): ByteBuffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    private fun demand(ok: Boolean, issue: Issue) {
        if (!ok) throw Rejected(issue)
    }
}
