// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.HexFormat

/** Mode, owner and label as an image has them, never those of a file of this computer. The label is null only for a node that has none. */
internal data class ImageAttributes(val mode: String, val uid: Int, val gid: Int, val label: String?)

internal sealed interface Payload {
    data object Directory : Payload
    data class Regular(val length: Long, val sha256: String) : Payload
    data class Symlink(val target: String) : Payload
}

/** One directory, file or link of an image. Its path is relative to the root of the partition, which is "" itself. */
internal data class Node(val payload: Payload, val attributes: ImageAttributes)

/** A path that is another node in the image than in its base. Null where nothing is there. */
internal data class Edit(val path: String, val before: Node?, val after: Node?)

/** The system directory. A system image of Android is the root of the device, so everything of ours lies below it. */
internal const val SYSTEM = "system"
internal fun inSystem(path: String) = "$SYSTEM/$path"

/** The directories above [path], from the nearest one up. The root is none of them. */
internal fun above(path: String): Sequence<String> = generateSequence(path.substringBeforeLast('/', "")) { it.substringBeforeLast('/', "") }.takeWhile { it.isNotEmpty() }

/**
 * security.capability as an image stores it: vfs_cap_data of revision 2 with the effective flag, then the permitted and the inheritable word of the low and of the high half.
 * The tables know only the permitted set. So a value with another revision, without the flag or with an inheritable set has no mask, and nobody converts it.
 */
internal object FileCapability {
    private const val MAGIC = 0x02000001
    /** CAP_CHECKPOINT_RESTORE, the last one of Linux, is number 40. */
    private const val COUNT = 41

    /** An empty set is not the absence of the attribute, so it is no mask either. */
    fun known(permitted: ULong): Boolean = permitted != 0uL && permitted shr COUNT == 0uL

    fun encode(permitted: ULong): ByteArray {
        require(known(permitted)) { "0x${permitted.toString(16)} is no set of capabilities" }
        return ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).putInt(MAGIC).putInt(permitted.toInt()).putInt(0).putInt((permitted shr 32).toInt()).putInt(0).array()
    }

    fun hex(permitted: ULong): String = HexFormat.of().formatHex(encode(permitted))

    /** The permitted set of the stored bytes [hex], 0 without any, null if a set alone could not repeat them. */
    fun mask(hex: String?): ULong? {
        if (hex == null) return 0uL
        val raw = HexFormat.of().parseHex(hex)
        if (raw.size != 20) return null
        val words = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        return (words[3].toUInt().toULong() shl 32 or words[1].toUInt().toULong()).takeIf { known(it) && encode(it).contentEquals(raw) }
    }
}
