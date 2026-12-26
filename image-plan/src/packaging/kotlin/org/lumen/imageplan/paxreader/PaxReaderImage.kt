// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.paxreader

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets.ISO_8859_1
import java.security.MessageDigest
import java.time.Instant
import java.util.TreeMap
import java.util.UUID
import java.util.zip.CRC32C
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.largeio.LargeFileRange
import org.lumen.imageplan.linkread.LinkReadRefusal
import org.lumen.imageplan.linkread.LinkTarget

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

/** [code] is the directory entry type on disk, [context] the file_contexts type field. */
enum class PaxReaderType(internal val bits: Int, internal val code: Int, internal val context: String) {
    FILE(0x8000, 1, "--"), DIRECTORY(0x4000, 2, "-d"), SYMLINK(0xa000, 7, "-l"),
}

/**
 * Facts read from the image bytes. [path] is relative to the image root. [sha256] covers file data only: it is null
 * for a directory and for a link alike, so nodes are told apart by [type]. [link] is the target of a link.
 * No [capability] means that the attributes were read and it is not among them. [modified] is null for a node that
 * has the time of the image.
 */
data class PaxReaderEntry(
    val path: String, val type: PaxReaderType, val nid: Long, val ino: Long, val links: Int, val layout: Int,
    val uid: Int, val gid: Int, val mode: Int, val size: Long, val sha256: String?, val label: String, val xattrSize: Int,
    val link: LinkTarget? = null, val capability: PaxReaderCapability? = null, val modified: Instant? = null,
) {
    /** The data lies in compressed clusters, which [PaxReaderProfile.UNCOMPRESSED] refuses. */
    val compressed get() = layout == 1 || layout == 3
}

/** A byte range `[start, end)` with a known meaning. Everything outside such ranges must be zero. */
data class PaxReaderRegion(val start: Long, val end: Long, val owner: String)

data class PaxReaderImage(
    val uuid: UUID, val epoch: Long, val rootNid: Long,
    val entries: List<PaxReaderEntry>, val regions: List<PaxReaderRegion>,
) {
    /** The time of [entry] is another one than that of the image. A node with a large owner spells out the time of the image. */
    fun ownTime(entry: PaxReaderEntry) = entry.modified != null && entry.modified != Instant.ofEpochSecond(epoch)
}

internal val paxReaderLabel = Regex("u:object_r:[a-z][a-z0-9_]*:s0")

internal fun sha256(data: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

/** CRC32C of the block from the superblock on, own field zeroed, without the final inversion Java applies. */
internal fun paxReaderChecksum(raw: ByteArray): Long {
    val body = raw.copyOfRange(SUPER, BLOCK).also { it.fill(0, 4, 8) }
    return CRC32C().apply { update(body) }.value xor 0xffffffffL
}

/** XXH32 for inputs shorter than 16 bytes. The only supported attribute name has seven. */
internal fun xxh32Short(data: ByteArray, seed: Int): Int {
    require(data.size < 16)
    val input = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    var h = seed + 374761393 + data.size
    while (input.remaining() >= 4) h = (h + input.getInt() * -1028477379).rotateLeft(17) * 668265263
    while (input.hasRemaining()) h = (h + (input.get().toInt() and 0xff) * 374761393).rotateLeft(11) * -1640531535
    h = (h xor (h ushr 15)) * -2048144777
    h = (h xor (h ushr 13)) * -1028477379
    return h xor (h ushr 16)
}

/**
 * Reads images made of 4 KiB blocks that [profile] describes. Without one these are uncompressed images: compact
 * inodes, plain or inline data, one inline or shared `security.selinux` per inode. Anything else is refused,
 * including bytes no structure explains. The target of a symbolic link is returned as data and never followed.
 *
 * The superblock checksum covers the first block only. Damage in later data is therefore visible in
 * [PaxReaderEntry.sha256] or [PaxReaderEntry.link] but not refused here, so the caller has to compare both
 * with a trusted list.
 */
fun readPaxReaderImage(raw: ByteArray, profile: PaxReaderProfile = PaxReaderProfile.UNCOMPRESSED): PaxReaderImage {
    demand(raw.size <= profile.limits.bytes, PaxReaderReason.LIMIT) { "${raw.size} bytes, at most ${profile.limits.bytes}" }
    return PaxReaderParser(PaxReaderArray(raw.clone()), profile).read()
}

/** The same parser over a file that may be longer than any array. [file] stays open and refuses by itself if it changes meanwhile. */
fun readPaxReaderImage(file: LargeFile, profile: PaxReaderProfile = PaxReaderProfile.UNCOMPRESSED): PaxReaderImage =
    PaxReaderParser(PaxReaderFile(file), profile).read().also { file.requireUnchanged() }

/**
 * The same for an image that ends at byte [end] of its [file]. [keep] is asked for every file, by its path in the image, and gets its content into what it gives back, or nothing for null.
 * The content is the one of [PaxReaderEntry.sha256], and it is written before the whole image is accepted.
 */
internal fun readPaxReaderImage(file: LargeFile, profile: PaxReaderProfile, end: Long, keep: (String) -> OutputStream?): PaxReaderImage =
    PaxReaderParser(PaxReaderFile(file, end), profile, keep).read().also { file.requireUnchanged() }

internal const val BLOCK = 4096
internal const val SUPER = 1024
private const val HEAD = SUPER.toLong()
private const val SUPER_SIZE = 128L
private const val SLOT = 32L
private const val DIRENT = 12
private const val XATTR_HEADER = 12
private const val NO_BLOCK = 0xffffffffL
private const val SECURITY = 6
private const val SELINUX = "selinux"
private const val CAPABILITY = "capability"

private class PaxReaderParser(private val raw: PaxReaderSource, private val profile: PaxReaderProfile, private val keep: (String) -> OutputStream? = { null }) {
    private class Fixed(val name: String, val offset: Int, val width: Int, val value: Long)
    private class Dirent(val name: String, val nid: Long, val code: Int)
    private class Attributes(val label: String, val capability: PaxReaderCapability?)
    /** An attribute in the image: its [value] ends at [stop]. */
    private class Stored(val entry: Long, val value: Long, val stop: Long, val shared: Boolean)
    /** Where the two forms of an inode keep the same fields. The long one has 64 bytes. */
    private class Inode(val links: Int, val size: Long, val uid: Int, val gid: Int, val modified: Instant?, val end: Long)

    private val limits = profile.limits
    private val packed = profile.packed
    private val blocks = raw.size / BLOCK
    private val regions = TreeMap<Long, PaxReaderRegion>()
    private val entries = mutableListOf<PaxReaderEntry>()
    private val visited = mutableSetOf<Long>()
    private val inos = mutableSetOf<Long>() // at most limits.inodes, because every ino is one of the declared inodes
    private var inodes = 0L
    private var directoryBytes = 0L
    private var pathCharacters = 0L
    private var targetBytes = 0L
    private var largest = 1
    private val lz4 by lazy { PaxReaderLz4() }
    private val sharedBlock get() = u32(HEAD + 0x2c)
    /** Name and value of every shared attribute with its position, and the positions that are claimed already. */
    private val sharedValues = mutableMapOf<String, Long>()
    private val sharedEntries = mutableSetOf<Long>()
    /** One String for all nodes with the same label. */
    private val labels = mutableMapOf<String, String>()

    private fun field(at: Long, size: Int) = ByteBuffer.wrap(raw.bytes(at, size)).order(ByteOrder.LITTLE_ENDIAN)
    private fun u8(at: Long) = field(at, 1).get().toInt() and 0xff
    private fun u16(at: Long) = field(at, 2).getShort().toInt() and 0xffff
    private fun u32(at: Long) = field(at, 4).getInt().toLong() and 0xffffffffL
    private fun i64(at: Long) = field(at, 8).getLong()
    private fun text(at: Long, size: Int) = String(raw.bytes(at, size), ISO_8859_1)
    private fun zero(from: Long, to: Long) = raw.isZero(from, to)

    private fun claim(start: Long, size: Long, owner: String) {
        val end = start + size
        demand(start >= SUPER && size > 0 && end <= raw.size, PaxReaderReason.OUT_OF_BOUNDS) { "$owner at $start+$size" }
        val other = regions.lowerEntry(end)?.value
        demand(other == null || other.end <= start, PaxReaderReason.OVERLAP) { "$owner and ${other?.owner}" }
        regions[start] = PaxReaderRegion(start, end, owner)
    }

    fun read(): PaxReaderImage {
        demand(raw.size > 0 && raw.size % BLOCK == 0L, PaxReaderReason.SIZE) { "${raw.size} bytes, not whole $BLOCK byte blocks" }
        demand(zero(0, HEAD), PaxReaderReason.BOOT_AREA) { "data before the superblock" }
        demand(u32(HEAD) == 0xE0F5E1E2L, PaxReaderReason.MAGIC) { "not EROFS" }
        demand(u32(HEAD + 4) == paxReaderChecksum(raw.bytes(0, BLOCK)), PaxReaderReason.CHECKSUM) { "superblock block CRC32C" }
        claim(HEAD, SUPER_SIZE, "superblock")
        if (packed) compression()
        for (field in if (packed) superblock.filter { it.offset !in COMPRESSION } else superblock) {
            val at = HEAD + field.offset
            val same = when (field.width) {
                1 -> u8(at).toLong() == field.value
                4 -> u32(at) == field.value
                else -> field.value == 0L && zero(at, at + field.width)
            }
            demand(same, PaxReaderReason.SUPERBLOCK) { "unsupported ${field.name}" }
        }
        demand(sharedBlock < blocks, PaxReaderReason.SUPERBLOCK) { "unsupported shared attribute block $sharedBlock" }
        val declared = u32(HEAD + 0x24)
        demand(declared in 1..blocks, PaxReaderReason.SUPERBLOCK) { "unsupported block count: $declared declared, $blocks present" }
        demand(declared == blocks, PaxReaderReason.SIZE) { "$blocks blocks present, $declared declared" }
        inodes = i64(HEAD + 0x10)
        demand(inodes in 1..raw.size / SLOT, PaxReaderReason.INODE_COUNT) { "$inodes inodes" }
        demand(inodes <= limits.inodes, PaxReaderReason.LIMIT) { "$inodes inodes, at most ${limits.inodes}" }
        val epoch = i64(HEAD + 0x18)
        demand(epoch >= 0, PaxReaderReason.SUPERBLOCK) { "epoch" }
        val id = ByteBuffer.wrap(raw.bytes(HEAD + 0x30, 16))
        val root = u16(HEAD + 0x0e).toLong()
        demand(visit("/", root, root, 0).type == PaxReaderType.DIRECTORY, PaxReaderReason.ROOT) { "root is not a directory" }
        // Only the block of the first shared entry is accepted, or zero without any. Others would spell the same references anew.
        val first = (sharedValues.values.minOrNull() ?: 0L) / BLOCK
        demand(sharedBlock == first, PaxReaderReason.SUPERBLOCK) { "unsupported shared attribute block $sharedBlock, expected $first" }
        demand(visited.size.toLong() == inodes, PaxReaderReason.INODE_COUNT) { "$inodes declared, ${visited.size} reachable" }
        var next = 0L
        for (region in regions.values + PaxReaderRegion(raw.size, raw.size, "end")) {
            demand(zero(next, region.start), PaxReaderReason.UNACCOUNTED) { "data in $next..${region.start}" }
            demand(region.start / BLOCK <= (next + BLOCK - 1) / BLOCK, PaxReaderReason.UNACCOUNTED) { "unused block in $next..${region.start}" }
            next = region.end
        }
        return PaxReaderImage(UUID(id.getLong(), id.getLong()), epoch, root, entries.sortedBy { it.path }, regions.values.toList())
    }

    /** What the profiles with compression allow, and by name what they do not. */
    private fun compression() {
        fun supported(ok: Boolean, what: String) = demand(ok, PaxReaderReason.SUPERBLOCK) { "unsupported $what" }
        val features = u32(HEAD + 0x50)
        val names = (0 until 32).filter { it !in LZ4_FEATURES && features shr it and 1L != 0L }.map { FEATURES[it] ?: "feature $it" }
        supported(names.isEmpty(), "incompatible features: ${names.joinToString()}")
        supported(features and 1L != 0L, "image without padded LZ4 compression")
        supported(!profile.narrow || features and 2L == 0L, "clusters of more than one block")
        val field = u16(HEAD + 0x54)
        if (features and 2L == 0L) return supported(field == LZ4_DISTANCE, "LZ4 distance $field")
        // One settings record for each algorithm. The one of LZ4 has fourteen bytes and four of them are used.
        val algorithms = (0 until 16).filter { field shr it and 1 != 0 }.map { PaxReaderClusters.ALGORITHMS.getOrNull(it) ?: "$it" }
        supported(algorithms == listOf("lz4"), "algorithms: ${algorithms.joinToString()}")
        val at = HEAD + SUPER_SIZE
        claim(at, 16, "compression settings")
        supported(u16(at) == 14 && u16(at + 2) == LZ4_DISTANCE && zero(at + 6, at + 16), "compression settings")
        largest = u16(at + 4)
        supported(largest in 2..LARGEST, "clusters of $largest blocks")
    }

    private fun visit(path: String, nid: Long, parent: Long, depth: Int): PaxReaderEntry {
        demand(depth <= limits.depth && path.length <= limits.path, PaxReaderReason.LIMIT) { "depth $depth, path of ${path.length} characters" }
        pathCharacters += path.length
        demand(pathCharacters <= limits.paths, PaxReaderReason.LIMIT) { "$pathCharacters characters of paths so far, at most ${limits.paths}" }
        demand(nid in 0 until raw.size / SLOT, PaxReaderReason.OUT_OF_BOUNDS) { "$path nid $nid" }
        demand(visited.add(nid), PaxReaderReason.REVISITED) { "$path nid $nid: hard link or cycle" }
        val at = nid * SLOT
        val format = u16(at)
        val long = packed && format and 1 == 1
        claim(at, if (long) 2 * SLOT else SLOT, "$path inode")
        val layout = format shr 1
        demand(if (packed) layout <= COMPACT else format == 0 || format == 4, PaxReaderReason.INODE_FORMAT) {
            if (packed && layout == CHUNKS) "$path unsupported chunks" else "$path format $format"
        }
        demand(!profile.narrow || layout != FULL, PaxReaderReason.INODE_FORMAT) { "$path unsupported full index" }
        val mode = u16(at + 4)
        val type = PaxReaderType.entries.find { it.bits == mode and 0xf000 }
        demand(type != null, PaxReaderReason.INODE_TYPE) { "$path mode ${mode.toString(8)}" }
        val inode = if (long) long(path, at) else short(path, at)
        val ino = u32(at + 20)
        demand(ino in profile.firstInode..inodes && inos.add(ino), PaxReaderReason.INODE_FIELD) { "$path ino $ino" }

        val slots = u16(at + 2)
        val attributes = attributes(path, inode.end, slots)
        val xattrSize = XATTR_HEADER + (slots - 1) * 4
        val size = inode.size
        val squeezed = layout == FULL || layout == COMPACT
        val pieces = if (squeezed) emptyList() else pieces(path, checkNotNull(type), layout == INLINE, size, u32(at + 16), inode.end + xattrSize)
        val digest = (if (type == PaxReaderType.FILE) keep(path) else null).use { content ->
            when {
                squeezed -> clusters(path, checkNotNull(type), layout == COMPACT, size, u32(at + 16), inode.end + xattrSize, content)
                type == PaxReaderType.FILE -> raw.sha256(pieces).also { if (content != null) copy(pieces, content) }
                else -> null
            }
        }
        if (profile.narrow && type == PaxReaderType.SYMLINK && layout == INLINE) {
            // Linux 5.15 looks for the target only in the block in which the inode ends. fsck.erofs accepts the next one too.
            val end = (inode.end - 1) % BLOCK + 1
            demand(end + xattrSize + size <= BLOCK, PaxReaderReason.OUT_OF_BOUNDS) { "$path target is not in the block of its inode" }
        }
        val link = if (type == PaxReaderType.SYMLINK) link(path, mode, size, pieces) else null
        val entry = PaxReaderEntry(path, checkNotNull(type), nid, ino, inode.links, layout, inode.uid, inode.gid,
            mode and 0xfff, size, digest, attributes.label, xattrSize, link, attributes.capability, inode.modified)
        entries += entry
        val children = if (type == PaxReaderType.DIRECTORY) children(entry, pieces, parent, depth) else emptyList()
        val wanted = if (type == PaxReaderType.DIRECTORY) 2 + children.count { it.type == PaxReaderType.DIRECTORY } else 1
        demand(inode.links == wanted, PaxReaderReason.LINKS) { "$path links ${inode.links}, expected $wanted" }
        return entry
    }

    private fun short(path: String, at: Long): Inode {
        demand(u32(at + 12) == 0L && u32(at + 28) == 0L, PaxReaderReason.INODE_FIELD) { "$path time offset or reserved field" }
        return Inode(u16(at + 6), u32(at + 8), u16(at + 24), u16(at + 26), null, at + SLOT)
    }

    /** mkfs.erofs takes this form for a node with a time of its own or with a number that is too large for the short one. */
    private fun long(path: String, at: Long): Inode {
        fun sound(ok: Boolean, what: String) = demand(ok, PaxReaderReason.INODE_FIELD) { "$path $what" }
        sound(u16(at + 6) == 0 && zero(at + 48, at + 64), "reserved field")
        val size = i64(at + 8)
        val ids = listOf(u32(at + 24), u32(at + 28), u32(at + 44))
        sound(size >= 0 && ids.all { it <= Int.MAX_VALUE }, "size, owner or link count")
        val seconds = i64(at + 32)
        val nanos = u32(at + 40)
        sound(seconds in 0..LAST_SECOND && nanos < 1_000_000_000, "time")
        return Inode(ids[2].toInt(), size, ids[0].toInt(), ids[1].toInt(), Instant.ofEpochSecond(seconds, nanos), at + 2 * SLOT)
    }

    /** SHA-256 of a compressed file. Its map lies behind the attributes, its data in [count] blocks of their own. */
    private fun clusters(path: String, type: PaxReaderType, compact: Boolean, size: Long, count: Long, at: Long, content: OutputStream?): String {
        fun supported(ok: Boolean, what: String) = demand(ok, PaxReaderReason.DATA_LAYOUT) { "$path: $what" }
        supported(type == PaxReaderType.FILE, "compressed ${type.name.lowercase()}")
        supported(size > 0 && count in 1..blocks, "size $size in $count compressed blocks")
        val map = PaxReaderClusters(raw, lz4, path, size, count, compact, largest, at, content)
        claim(map.start, map.end - map.start, "$path cluster map")
        claim(map.open() * BLOCK, count * BLOCK, "$path data")
        return map.sha256()
    }

    /** Everything in [pieces], a window at a time. */
    private fun copy(pieces: List<LargeFileRange>, content: OutputStream) {
        for (piece in pieces) for (at in 0 until piece.size step LargeFile.WINDOW.toLong()) content.write(raw.bytes(piece.start + at, minOf(piece.size - at, LargeFile.WINDOW.toLong()).toInt()))
    }

    /** Locates the data of one inode in file order: all whole blocks as one range, then the inline tail. */
    private fun pieces(path: String, type: PaxReaderType, inline: Boolean, size: Long, address: Long, tail: Long): List<LargeFileRange> {
        fun supported(ok: Boolean, what: String) = demand(ok, PaxReaderReason.DATA_LAYOUT) { "$path: $what" }
        supported(!packed || !inline || type != PaxReaderType.FILE, "inline data of a file")
        supported(if (size == 0L) type == PaxReaderType.FILE && !inline else size <= raw.size, "size $size in this layout")
        val whole = if (inline) (size - 1) / BLOCK else (size + BLOCK - 1) / BLOCK
        // Without whole blocks the address is a filler: zero in a plain inode, all ones in an inline one.
        supported(if (whole == 0L) address == (if (inline) NO_BLOCK else 0L) else address in 1..blocks - whole, "block address $address")
        val owner = if (type == PaxReaderType.DIRECTORY) "$path entries" else "$path data"
        val pieces = mutableListOf<LargeFileRange>()
        if (whole > 0) {
            val piece = LargeFileRange(address * BLOCK, minOf(whole * BLOCK, size))
            claim(piece.start, whole * BLOCK, owner)
            demand(zero(piece.start + piece.size, piece.start + whole * BLOCK), PaxReaderReason.UNACCOUNTED) { "$path data after its end" }
            pieces += piece
        }
        if (inline) {
            val rest = size - whole * BLOCK
            claim(tail, rest, owner)
            demand(tail % BLOCK + rest <= BLOCK, PaxReaderReason.OUT_OF_BOUNDS) { "$path inline data crosses a block" }
            pieces += LargeFileRange(tail, rest)
        }
        return pieces
    }

    private fun link(path: String, mode: Int, size: Long, pieces: List<LargeFileRange>): LinkTarget {
        // No target fills a block. A longer one is refused by its size alone, before any of it is read.
        val fits = size < BLOCK
        if (fits) targetBytes += size
        demand(targetBytes <= limits.targets, PaxReaderReason.LIMIT) { "$path: $targetBytes bytes of link targets so far, at most ${limits.targets}" }
        return try {
            LinkTarget.read(mode, size, if (fits) pieces.map { ByteBuffer.wrap(raw.bytes(it.start, it.size.toInt())) } else emptyList())
        } catch (refusal: LinkReadRefusal) {
            throw PaxReaderRefusal(PaxReaderReason.LINK, "$path target ${refusal.reason}")
        }
    }

    /**
     * One label, and in a compressed image at most one capability. References into the shared area come
     * first, then the attributes kept here. Without that profile there is only one of either kind.
     */
    private fun attributes(path: String, at: Long, slots: Int): Attributes {
        demand(slots > 0, PaxReaderReason.LABEL) { "$path has no attributes" }
        val ids = at + XATTR_HEADER
        val area = ids + (slots - 1) * 4
        claim(at, area - at, "$path xattrs")
        val shared = if (packed) u8(at + 4) else if (u8(at + 4) == 1 && slots == 2) 1 else 0
        demand(shared < slots && zero(if (shared > 0) at + 5 else at + 4, ids), PaxReaderReason.XATTR_SHARED) { "$path shared or reserved attribute header" }
        val found = linkedMapOf<String, Stored>()
        fun add(entry: Long, end: Long, shared: Boolean) {
            val name = if (packed && u8(entry) == CAPABILITY.length) CAPABILITY else SELINUX
            val value = entry + 4 + name.length
            demand(value < end, PaxReaderReason.XATTR_AREA) { "$path attribute area too short" }
            demand(u8(entry) == name.length && u8(entry + 1) == SECURITY && text(entry + 4, name.length) == name, PaxReaderReason.XATTR_NAME) {
                "$path has an attribute other than security.selinux${if (packed) " and security.capability" else ""}"
            }
            val stop = value + u16(entry + 2)
            demand(stop <= end && end - stop < 4 && zero(stop, end), PaxReaderReason.XATTR_AREA) { "$path has unexplained attribute data" }
            demand(found.put(name, Stored(entry, value, stop, shared)) == null, PaxReaderReason.XATTR_NAME) { "$path has security.$name twice" }
        }
        repeat(shared) { sharedEntry(path, u32(ids + it * 4)).let { entry -> add(entry, entry + entrySize(entry), true) } }
        var next = ids + shared * 4
        while (next < area || found.isEmpty()) {
            demand(!packed || next + 4 <= area, PaxReaderReason.XATTR_AREA) { "$path attribute area too short" }
            val end = if (packed) next + entrySize(next) else area
            demand(end <= area, PaxReaderReason.XATTR_AREA) { "$path attribute area too short" }
            add(next, end, false)
            next = end
        }
        // A cleared bit marks a hash that may be present. Every attribute clears exactly one bit.
        val filter = found.keys.fold(0xffffffffL) { all, name -> all and (1L shl (xxh32Short(name.toByteArray(), 0x25BBE08F + SECURITY) and 31)).inv() }
        demand(u32(at) == filter, PaxReaderReason.XATTR_FILTER) { "$path name filter" }
        val label = found[SELINUX]?.let {
            val length = it.stop - it.value
            demand(length <= limits.label, PaxReaderReason.LIMIT) { "$path label of $length bytes, at most ${limits.label}" }
            text(it.value, length.toInt())
        }
        // mkfs.erofs stores a label from its own --file-contexts without the NUL that one from an archive has.
        // The archive of the known command always has it.
        val plain = if (packed && !profile.narrow) label?.removeSuffix("\u0000") else label?.takeIf { it.endsWith('\u0000') }?.dropLast(1)
        demand(plain != null && paxReaderLabel.matches(plain), PaxReaderReason.LABEL) { "$path malformed label" }
        val capability = found[CAPABILITY]?.let { PaxReaderCapability.read(path, raw.bytes(it.value, (it.stop - it.value).toInt())) }
        for ((name, stored) in found) {
            val key = "$name=${if (name == SELINUX) label else capability?.hex}"
            demand(!stored.shared || sharedValues.getOrPut(key) { stored.entry } == stored.entry, PaxReaderReason.XATTR_SHARED) {
                "$path refers to a second copy of a shared ${if (name == SELINUX) "label" else name}"
            }
        }
        return Attributes(labels.getOrPut(checkNotNull(plain)) { plain }, capability)
    }

    /** Position of the entry [id] four-byte units behind the start of the shared block. The first reference claims it for all. */
    private fun sharedEntry(path: String, id: Long): Long {
        val entry = sharedBlock * BLOCK + id * 4
        demand(entry <= raw.size - 4, PaxReaderReason.OUT_OF_BOUNDS) { "$path shared attribute $id" }
        if (sharedEntries.add(entry)) claim(entry, entrySize(entry), "shared attribute $id")
        return entry
    }

    /** Header, name and value, padded to four bytes. */
    private fun entrySize(entry: Long) = 4L + u8(entry) + u16(entry + 2) + 3 and 3L.inv()

    /** Every directory block has its own name table. All but the last are padded with zeros after the last name. */
    private fun listing(path: String, block: LargeFileRange, last: Boolean): List<Dirent> {
        fun broken(ok: Boolean, what: String) = demand(ok, PaxReaderReason.DIRECTORY) { "$path $what" }
        val at = block.start
        val length = block.size.toInt()
        broken(length > DIRENT, "too short")
        val first = u16(at + 8)
        broken(first % DIRENT == 0 && first >= DIRENT && first < length, "name table")
        val size = if (last) length else (length downTo first).first { it == first || u8(at + it - 1) != 0 }
        val starts = List(first / DIRENT) { u16(at + it * DIRENT + 8) } + size
        return List(first / DIRENT) {
            val slot = at + it * DIRENT
            broken(starts[it] < starts[it + 1] && starts[it + 1] <= size, "name offsets")
            broken(u8(slot + 11) == 0, "reserved field")
            val name = text(at + starts[it], starts[it + 1] - starts[it])
            demand(name.length <= 255 && name.all { c -> c in '!'..'~' && c != '/' }, PaxReaderReason.ENTRY_NAME) { "$path unsupported name" }
            Dirent(name, i64(slot), u8(slot + 10))
        }
    }

    private fun children(self: PaxReaderEntry, pieces: List<LargeFileRange>, parent: Long, depth: Int): List<PaxReaderEntry> {
        val path = self.path
        fun broken(ok: Boolean, what: String) = demand(ok, PaxReaderReason.DIRECTORY) { "$path $what" }
        // Never true of an array: claimed areas do not overlap, so all directories together are shorter than the array itself.
        directoryBytes += self.size
        demand(directoryBytes <= limits.directories, PaxReaderReason.LIMIT) { "$path: $directoryBytes bytes of directories so far, at most ${limits.directories}" }
        broken(self.size > 2 * DIRENT, "too short")
        val tables = pieces.flatMap { (start, size) ->
            (0 until size step BLOCK.toLong()).map { LargeFileRange(start + it, minOf(BLOCK.toLong(), size - it)) }
        }
        val listed = tables.flatMap { listing(path, it, it === tables.last()) }
        broken(listed.zipWithNext().all { (a, b) -> a.name < b.name }, "names not strictly ordered")
        for ((name, nid) in listOf("." to self.nid, ".." to parent)) {
            broken(listed.any { it.name == name && it.nid == nid && it.code == PaxReaderType.DIRECTORY.code }, "wrong $name")
        }
        return listed.filter { it.name != "." && it.name != ".." }.map {
            val child = visit(if (path == "/") "/${it.name}" else "$path/${it.name}", it.nid, self.nid, depth + 1)
            demand(child.type.code == it.code, PaxReaderReason.ENTRY_TYPE) { "${child.path} listed as type ${it.code}" }
            child
        }
    }

    private companion object {
        /** Data layouts of an inode. */
        const val FULL = 1
        const val INLINE = 2
        const val COMPACT = 3
        const val CHUNKS = 4
        /** The end of the year 9999. */
        const val LAST_SECOND = 253402300799L
        const val LZ4_DISTANCE = 65535
        /** 1 MiB, the most that mkfs.erofs accepts for -C. */
        const val LARGEST = 256
        /** The fields that [compression] checks. */
        val COMPRESSION = 0x50..0x54
        /** Padded LZ4, and larger clusters with a settings record. */
        val LZ4_FEATURES = 0..1
        val FEATURES = mapOf(2 to "chunked files", 3 to "extra devices or second algorithm", 4 to "tail packing", 5 to "fragments or deduplication",
            6 to "attribute prefixes", 7 to "48-bit addresses", 8 to "metadata box")

        val superblock = listOf(
            Fixed("compatible features", 0x08, 4, 7), // checksum, time, attribute name filter
            Fixed("block size", 0x0c, 1, 12),
            Fixed("superblock extension", 0x0d, 1, 0),
            Fixed("time fraction", 0x20, 4, 0),
            Fixed("metadata block", 0x28, 4, 0),
            Fixed("volume name", 0x40, 16, 0),
            Fixed("incompatible features", 0x50, 4, 0),
            Fixed("compression", 0x54, 2, 0),
            Fixed("extra devices", 0x56, 4, 0),
            Fixed("directory block size", 0x5a, 1, 0),
            Fixed("attribute prefixes", 0x5b, 5, 0),
            Fixed("packed inode", 0x60, 8, 0),
            Fixed("reserved tail", 0x68, 24, 0),
        )
    }
}
