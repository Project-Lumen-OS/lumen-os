// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.ext4reader

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.lumen.imageplan.packread.PackReadCompare.Capability

/** Exact cause of a refusal. Tests compare it, so a case cannot pass because of an unrelated check. */
internal enum class Ext4Reason {
    LIMIT, SIZE, MAGIC, FEATURE, STATE, SUPERBLOCK, CHECKSUM, GROUP, OUT_OF_BOUNDS, OVERLAP, ALLOCATION,
    INODE, INODE_FLAG, INODE_TYPE, EXTENT, DIRECTORY, ENTRY_NAME, ENTRY_TYPE, REVISITED, LINKS, LINK,
    ATTRIBUTE, LABEL, CAPABILITY, CENSUS, DESTINATION, TREE,
}

internal class Ext4Refusal(val reason: Ext4Reason, detail: String) : IllegalArgumentException("$reason: $detail")

internal inline fun demand(ok: Boolean, reason: Ext4Reason, detail: () -> String) {
    if (!ok) throw Ext4Refusal(reason, detail())
}

/**
 * Upper bounds for one image, set for a system partition of about 45 000 nodes and 2 GB. An image that is at all of them
 * at once can still be read in a heap of 256 MB.
 * [content] bounds the lengths of all files together: a few bytes can declare a file of any length, and with
 * shared blocks the files together may be longer than the image. [text] bounds the bytes of the paths, labels and link
 * targets of all names together, because a census repeats them for every name and one block can hold the label of all.
 */
internal class Ext4Limits(
    val image: Long = IMAGE_BYTES, val content: Long = CONTENT_BYTES, val nodes: Int = NODES,
    val directories: Long = DIRECTORY_BYTES, val depth: Int = DEPTH, val path: Int = PATH, val text: Long = TEXT_BYTES,
) {
    companion object {
        const val IMAGE_BYTES = 4L shl 30
        const val CONTENT_BYTES = 4L shl 30
        const val NODES = 1 shl 16
        const val DIRECTORY_BYTES = 32L shl 20
        const val DEPTH = 32
        const val PATH = 1024
        const val TEXT_BYTES = 16L shl 20
    }
}

/** [count] blocks of a file from its block [logical] on, stored from the block [physical] on. */
internal data class Ext4Run(val logical: Long, val physical: Long, val count: Long)

internal enum class Ext4Type(val bits: Int, val code: Int) { REGULAR(0x8000, 1), DIRECTORY(0x4000, 2), SYMLINK(0xa000, 7) }

/** One used inode. Blocks of a file without a run in [runs] are zeros. */
internal class Ext4Inode(
    val number: Long, val type: Ext4Type, val mode: Int, val uid: Int, val gid: Int, val links: Int, val size: Long,
    val label: String?, val capability: Capability, val runs: List<Ext4Run>, val target: String?,
    /** Start value of the checksums of its extent and directory blocks. */
    val seed: Int, val hashed: Boolean,
    /** Access, change, modification and creation as they lie in it, with their parts of a second. Nobody judges them here, a caller may compare two of them. */
    val times: String,
)

internal data class Ext4Name(val path: String, val inode: Ext4Inode)

/** As in PrepackTreeAudit. */
internal val labelShape = Regex("[A-Za-z0-9_]+:[A-Za-z0-9_]+:[A-Za-z0-9_]+:[A-Za-z0-9_.,:-]+")

/** Little-endian fields of one structure. */
internal class Ext4Fields(val raw: ByteArray) {
    private val view = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)

    fun u8(at: Int) = raw[at].toInt() and 0xff
    fun u16(at: Int) = view.getShort(at).toInt() and 0xffff
    fun u32(at: Int) = view.getInt(at).toLong() and 0xffffffffL
    fun word(at: Int) = view.getInt(at)
    fun isZero(from: Int, to: Int) = (from until to).all { raw[it].toInt() == 0 }
}

/** The CRCs as ext4 uses them: continued from any value and without the final inversion that Java applies. */
internal class Ext4Crc private constructor(polynomial: Int) {
    private val table = IntArray(256) { (0 until 8).fold(it) { crc, _ -> (crc ushr 1) xor (if (crc and 1 == 1) polynomial else 0) } }

    fun of(start: Int, data: ByteArray, from: Int = 0, to: Int = data.size): Int {
        var crc = start
        for (at in from until to) crc = table[(crc xor data[at].toInt()) and 0xff] xor (crc ushr 8)
        return crc
    }

    /** Continues with [value] as four little-endian bytes. */
    fun of(start: Int, value: Int): Int = of(start, ByteArray(4) { (value ushr 8 * it).toByte() })

    companion object {
        val C32 = Ext4Crc(0x82f63b78.toInt())
        val C16 = Ext4Crc(0xa001)
    }
}

/** The bits of one word by name, [read] being those that the reader understands. All others are refused by name. */
internal class Ext4Bits(private val title: String, private val read: Set<String>, private val names: Map<Int, String>) {
    fun demand(word: Int, reason: Ext4Reason, owner: String = "") {
        val refused = (0..31).filter { word ushr it and 1 == 1 }.map { names[it] ?: "unknown bit $it" } - read
        demand(refused.isEmpty(), reason) { "$owner$title ${refused.joinToString(" ")}" }
    }

    companion object {
        /** None of them changes where the data of a file is. A clean journal is not read. */
        val compatible = Ext4Bits("compatible feature", setOf("has_journal", "ext_attr", "resize_inode", "dir_index"), mapOf(
            0 to "dir_prealloc", 1 to "imagic_inodes", 2 to "has_journal", 3 to "ext_attr", 4 to "resize_inode", 5 to "dir_index",
            6 to "lazy_bg", 8 to "exclude_bitmap", 9 to "sparse_super2", 10 to "fast_commit", 11 to "stable_inodes", 12 to "orphan_file"))
        val incompatible = Ext4Bits("incompatible feature", setOf("filetype", "extent", "64bit", "flex_bg", "metadata_csum_seed"), mapOf(
            0 to "compression", 1 to "filetype", 2 to "needs_recovery", 3 to "journal_dev", 4 to "meta_bg", 6 to "extent", 7 to "64bit",
            8 to "mmp", 9 to "flex_bg", 10 to "ea_inode", 12 to "dirdata", 13 to "metadata_csum_seed", 14 to "large_dir",
            15 to "inline_data", 16 to "encrypt", 17 to "casefold"))
        val readOnly = Ext4Bits("read-only feature", setOf("sparse_super", "large_file", "huge_file", "uninit_bg", "dir_nlink",
            "extra_isize", "metadata_csum", "read-only", "shared_blocks"), mapOf(
            0 to "sparse_super", 1 to "large_file", 2 to "btree_dir", 3 to "huge_file", 4 to "uninit_bg", 5 to "dir_nlink", 6 to "extra_isize",
            7 to "has_snapshot", 8 to "quota", 9 to "bigalloc", 10 to "metadata_csum", 11 to "replica", 12 to "read-only", 13 to "project",
            14 to "shared_blocks", 15 to "verity", 16 to "orphan_present"))
        /** The census has no column for the others, immutable and append-only among them, so none may get lost here. */
        val inode = Ext4Bits("flag", setOf("index", "huge_file", "extents"), mapOf(
            0 to "secure_deletion", 1 to "undelete", 2 to "compressed", 3 to "sync", 4 to "immutable", 5 to "append_only", 6 to "no_dump",
            7 to "no_atime", 11 to "encrypted", 12 to "index", 14 to "journal_data", 15 to "no_tail_merging", 16 to "dirsync", 17 to "top_directory",
            18 to "huge_file", 19 to "extents", 20 to "verity", 21 to "ea_inode", 22 to "blocks_past_eof", 25 to "dax", 28 to "inline_data",
            29 to "project_inherit", 30 to "casefold"))
    }
}
