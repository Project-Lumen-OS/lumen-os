// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.ext4reader

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.ISO_8859_1
import java.util.BitSet
import java.util.HexFormat
import java.util.UUID
import org.lumen.imageplan.ext4reader.Ext4Reason.*
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.linkread.LinkReadRefusal
import org.lumen.imageplan.linkread.LinkTarget
import org.lumen.imageplan.packread.PackReadCompare.Capability
import org.lumen.imageplan.paxreader.PaxReaderSource

/** [names] are all names below the root, itself the empty path, sorted by path. [bytes] is the length of the file system. */
internal class Ext4Volume(val uuid: UUID, val bytes: Long, val names: List<Ext4Name>)

private const val BLOCK = 4096
private const val SUPER = 1024
private const val ROOT = 2L
private const val JOURNAL = 8L
private const val HEADER = 12 // of an extent node, and the length of one of its entries
private const val TAIL = 12 // the entry without a name that holds the checksum of a directory block
private const val ATTRIBUTES = 0xea020000L

/**
 * Reads a file system without mounting it: 4 KiB blocks, extents, linear and hashed directories, inodes of 128 or 256
 * bytes, security.selinux and security.capability. Whatever else an image uses is refused by name.
 *
 * Nothing in the image is trusted. Every block of a file, of the journal and of a structure that is read here has one owner,
 * only file data may be shared and only if the image says so, and every used inode has as many names as it claims. All
 * checksums that the image promises for what is read are compared. File data and the targets of long links have none in any
 * image, and without metadata_csum only the group descriptors have one, so the caller compares the digest of the whole image
 * as well.
 *
 * Not judged: times, what the journal holds, block and free counts, the hashes of names and attributes, and the copies of
 * the superblock and of the group descriptors with the blocks kept free behind them. Data of a file in the place of such a
 * copy is not refused.
 */
internal class Ext4Reader(private val raw: PaxReaderSource, private val limits: Ext4Limits = Ext4Limits()) {
    private class Group(val table: Long)
    private class Entry(val name: String, val inode: Long, val code: Int)
    private class Pending(val path: String, val inode: Ext4Inode, val parent: Long, val depth: Int)

    private var blocks = 0L
    private var inodes = 0L
    private var inodesPerGroup = 0L
    private var inodeSize = 0
    private var firstInode = 0L
    private var checksums = false
    private var shared = false
    private var wide = false
    private var seed = 0
    private var journal = 0L
    private val groups = mutableListOf<Group>()

    private val owned = BitSet() // blocks of one owner
    private val content = BitSet() // blocks of files
    private val allocated = BitSet()
    private val used = BitSet() // inodes, by number
    private val attributeBlocks = mutableMapOf<Long, Pair<Map<String, ByteArray>, Long>>() // with the number of inodes that share it
    private val attributeUsers = mutableMapOf<Long, Long>()
    private var directoryBytes = 0L
    private var contentBytes = 0L

    fun read(): Ext4Volume {
        demand(raw.size <= limits.image, LIMIT) { "${raw.size} bytes, at most ${limits.image}" }
        demand(raw.size >= 2 * BLOCK, SIZE) { "${raw.size} bytes hold no file system" }
        val uuid = superblock(Ext4Fields(raw.bytes(SUPER.toLong(), SUPER)))
        if (journal != 0L) {
            // Before any other inode, so the blocks known by then are its own. They are never shared, and it is no file of the tree.
            inode(journal, "the journal")
            owned.or(content)
            content.clear()
            contentBytes = 0
        }
        val names = names()
        for ((block, attributes) in attributeBlocks) {
            demand(attributes.second == attributeUsers[block], ATTRIBUTE) { "block $block: ${attributes.second} users claimed, ${attributeUsers[block]} found" }
        }
        attributeBlocks.clear() // the inodes have what they need of them
        return Ext4Volume(uuid, blocks * BLOCK, names.sortedBy { it.path })
    }

    /** Hands the data of [file] to [sink] in order, a piece at a time with its length. Holes and unwritten blocks are zeros. */
    fun stream(file: Ext4Inode, sink: (ByteArray, Int) -> Unit) {
        var at = 0L
        fun zeros(end: Long) {
            while (at < end) {
                val count = minOf(end - at, LargeFile.WINDOW.toLong()).toInt()
                sink(ZEROS, count)
                at += count
            }
        }
        for (run in file.runs) {
            zeros(run.logical * BLOCK)
            val end = minOf((run.logical + run.count) * BLOCK, file.size)
            while (at < end) {
                val count = minOf(end - at, LargeFile.WINDOW.toLong()).toInt()
                sink(raw.bytes(run.physical * BLOCK + at - run.logical * BLOCK, count), count)
                at += count
            }
        }
        zeros(file.size)
    }

    // Superblock and groups

    private fun superblock(sb: Ext4Fields): UUID {
        demand(sb.u16(0x38) == 0xef53, MAGIC) { "not ext4" }
        fun fixed(name: String, value: Long, vararg accepted: Long) = demand(value in accepted, SUPERBLOCK) { "$name $value" }
        fixed("revision", sb.u32(0x4c), 1)
        fixed("creator system", sb.u32(0x48), 0)
        val (compatible, incompatible, readOnly) = listOf(0x5c, 0x60, 0x64).map(sb::word)
        Ext4Bits.incompatible.demand(incompatible, FEATURE)
        Ext4Bits.readOnly.demand(readOnly, FEATURE)
        Ext4Bits.compatible.demand(compatible, FEATURE)
        demand(incompatible and 0x42 == 0x42, FEATURE) { "without extent or filetype" }
        val grouped = readOnly and 0x10 != 0
        checksums = readOnly and 0x400 != 0
        shared = readOnly and 0x4000 != 0
        wide = incompatible and 0x80 != 0
        val seeded = incompatible and 0x2000 != 0
        demand(!(grouped && checksums) && (checksums || !seeded), FEATURE) { "contradicting checksum features" }
        if (checksums) {
            fixed("checksum type", sb.u8(0x175).toLong(), 1)
            demand(Ext4Crc.C32.of(-1, sb.raw, 0, 0x3fc) == sb.word(0x3fc), CHECKSUM) { "superblock" }
        }
        // 1 is "clean". 2 stands for errors and 4 for a recovery of orphans that did not end.
        demand(sb.u16(0x3a) == 1, STATE) { "state ${sb.u16(0x3a)}" }
        demand(sb.u32(0x194) == 0L, STATE) { "${sb.u32(0x194)} errors recorded" }
        demand(sb.u32(0xe8) == 0L, STATE) { "orphan inodes left" }

        fixed("block size exponent", sb.u32(0x18), 2)
        fixed("cluster size exponent", sb.u32(0x1c), 2)
        fixed("first data block", sb.u32(0x14), 0)
        inodeSize = sb.u16(0x58)
        fixed("inode size", inodeSize.toLong(), 128, 256)
        blocks = sb.u32(0x04) or (if (wide) sb.u32(0x150) shl 32 else 0)
        demand(blocks in 2..limits.image / BLOCK, SUPERBLOCK) { "block count $blocks" }
        demand(blocks * BLOCK <= raw.size, SIZE) { "truncated: ${raw.size} bytes for $blocks blocks" }
        val perGroup = sb.u32(0x20)
        demand(perGroup in 8..8L * BLOCK && perGroup % 8 == 0L && perGroup == sb.u32(0x24), SUPERBLOCK) { "blocks per group $perGroup" }
        inodesPerGroup = sb.u32(0x28)
        demand(inodesPerGroup in 1..8L * BLOCK && inodesPerGroup % (BLOCK / inodeSize) == 0L, SUPERBLOCK) { "inodes per group $inodesPerGroup" }
        val count = (blocks + perGroup - 1) / perGroup
        inodes = sb.u32(0)
        demand(inodes == count * inodesPerGroup, SUPERBLOCK) { "inode count $inodes" }
        journal = if (compatible and 4 != 0) sb.u32(0xe0) else 0
        fixed("journal inode", journal, 0, JOURNAL)
        firstInode = sb.u32(0x54)
        demand(firstInode in 11..inodes, SUPERBLOCK) { "first inode $firstInode" }
        val length = if (wide) 64 else 32
        fixed("descriptor size", sb.u16(0xfe).toLong(), length.toLong(), if (wide) 64 else 0)

        seed = if (seeded) sb.word(0x270) else Ext4Crc.C32.of(-1, sb.raw, 0x68, 0x78)
        owned.set(0)
        own(1, (count * length + BLOCK - 1) / BLOCK, "group descriptors")
        for (number in 0 until count.toInt()) {
            val first = number * perGroup
            group(number, Ext4Fields(raw.bytes(BLOCK + number.toLong() * length, length)), first, minOf(perGroup, blocks - first).toInt(),
                perGroup.toInt(), sb.raw.copyOfRange(0x68, 0x78).takeIf { grouped })
        }
        return ByteBuffer.wrap(sb.raw).let { UUID(it.getLong(0x68), it.getLong(0x70)) }
    }

    /** Places of one group and what its two bitmaps say is in use. [uuid] is given if only the descriptors have checksums. */
    private fun group(number: Int, d: Ext4Fields, first: Long, blocksHere: Int, perGroup: Int, uuid: ByteArray?) {
        val size = d.raw.size
        val expected = when {
            checksums -> Ext4Crc.C32.run { of(of(of(of(seed, number), d.raw, 0, 0x1e), ByteArray(2)), d.raw, 0x20, size) }
            uuid != null -> Ext4Crc.C16.run { of(of(of(of(0xffff, uuid), number), d.raw, 0, 0x1e), d.raw, 0x20, size) }
            else -> null
        }
        demand(expected == null || expected and 0xffff == d.u16(0x1e), CHECKSUM) { "group $number" }
        fun place(at: Int) = d.u32(at) or (if (wide) d.u32(at + 0x20) shl 32 else 0)
        val flags = d.u16(0x12)
        // 4 only says that the unused part of the inode table is zero. The others need a checksum to be believed.
        demand(flags and 7.inv() == 0 && (expected != null || flags and 3 == 0), GROUP) { "group $number flags $flags" }
        val unused = if (expected == null) 0L else d.u16(0x1c).toLong() or (if (wide) d.u16(0x32).toLong() shl 16 else 0)
        demand(unused <= inodesPerGroup, GROUP) { "group $number: $unused unused inodes" }

        val (blockMap, inodeMap, table) = listOf(0x00, 0x04, 0x08).map(::place)
        own(blockMap, 1, "group $number block bitmap")
        own(inodeMap, 1, "group $number inode bitmap")
        own(table, inodesPerGroup * inodeSize / BLOCK, "group $number inode table")
        groups += Group(table)

        fun bitmap(block: Long, bits: Int, sum: Int, name: String): BitSet {
            val map = raw.bytes(block * BLOCK, BLOCK)
            if (checksums) {
                val stored = d.u16(sum) or (if (wide) d.u16(sum + 0x20) shl 16 else 0)
                val actual = Ext4Crc.C32.of(seed, map, 0, bits / 8) and (if (wide) -1 else 0xffff)
                demand(stored == actual, CHECKSUM) { "group $number $name bitmap" }
            }
            return BitSet.valueOf(map)
        }
        if (flags and 2 == 0) {
            val map = bitmap(blockMap, perGroup, 0x18, "block")
            for (bit in 0 until blocksHere) if (map[bit]) allocated.set((first + bit).toInt())
        }
        if (flags and 1 == 0) {
            val map = bitmap(inodeMap, inodesPerGroup.toInt(), 0x1a, "inode")
            for (bit in 0 until inodesPerGroup.toInt()) if (map[bit]) {
                demand(bit < inodesPerGroup - unused, GROUP) { "group $number: inode $bit used and unused" }
                used.set((number * inodesPerGroup + bit + 1).toInt())
            }
        }
    }

    // Ownership of blocks

    private fun inside(start: Long, count: Long, what: String) =
        demand(count >= 1 && start >= 1 && start <= blocks - count, OUT_OF_BOUNDS) { "$what at block $start+$count of $blocks" }

    private fun BitSet.touches(start: Long, count: Long) = nextSetBit(start.toInt()).let { it >= 0 && it < start + count }

    /** Blocks that belong to one structure only. */
    private fun own(start: Long, count: Long, what: String) {
        inside(start, count, what)
        demand(!owned.touches(start, count) && !content.touches(start, count), OVERLAP) { "$what at block $start+$count" }
        owned.set(start.toInt(), (start + count).toInt())
    }

    /** Blocks that a file refers to. The bitmap has to know them. */
    private fun take(start: Long, count: Long, what: String, data: Boolean) {
        if (data) {
            inside(start, count, what)
            demand(!owned.touches(start, count) && (shared || !content.touches(start, count)), OVERLAP) { "$what at block $start+$count" }
            content.set(start.toInt(), (start + count).toInt())
        } else own(start, count, what)
        demand(allocated.nextClearBit(start.toInt()) >= start + count, ALLOCATION) { "$what at block $start+$count is free in the bitmap" }
    }

    // Names

    /** Walks the tree without recursion. Every directory is entered once, so the walk ends. */
    private fun names(): List<Ext4Name> {
        val root = inode(ROOT, "/")
        demand(root.type == Ext4Type.DIRECTORY, INODE_TYPE) { "the root is no directory" }
        val names = mutableListOf(Ext4Name("", root))
        var text = (root.label?.length ?: 0).toLong()
        val files = mutableMapOf<Long, Ext4Inode>()
        val count = mutableMapOf<Long, Int>()
        val seen = BitSet().apply { set(ROOT.toInt()) }
        val pending = ArrayDeque(listOf(Pending("", root, ROOT, 0)))
        while (pending.isNotEmpty()) {
            val here = pending.removeFirst()
            var below = 0
            for (entry in entries(here, limits.nodes - names.size)) {
                val path = if (here.path.isEmpty()) entry.name else "${here.path}/${entry.name}"
                demand(here.depth < limits.depth && path.length <= limits.path, LIMIT) { "$path is too deep or too long" }
                demand(entry.inode in firstInode..inodes, OUT_OF_BOUNDS) { "$path inode ${entry.inode}" }
                val known = files[entry.inode]
                demand(known != null || !seen[entry.inode.toInt()], REVISITED) { "$path inode ${entry.inode}: second name of a directory" }
                val inode = known ?: inode(entry.inode, path)
                demand(inode.type.code == entry.code, ENTRY_TYPE) { "$path listed as type ${entry.code}" }
                seen.set(entry.inode.toInt())
                if (inode.type == Ext4Type.DIRECTORY) {
                    below++
                    pending.addLast(Pending(path, inode, here.inode.number, here.depth + 1))
                } else {
                    // Further names are reported in the census, not refused.
                    files[entry.inode] = inode
                    count.merge(entry.inode, 1, Int::plus)
                }
                text += path.length + (inode.label?.length ?: 0) + (if (inode.type == Ext4Type.SYMLINK) inode.size else 0)
                demand(text <= limits.text, LIMIT) { "$path: more than ${limits.text} bytes in paths, labels and link targets" }
                names += Ext4Name(path, inode)
            }
            demand(here.inode.links == below + 2, LINKS) { "/${here.path} links ${here.inode.links}, expected ${below + 2}" }
        }
        for ((number, names) in count) {
            demand(files.getValue(number).links == names, LINKS) { "inode $number links ${files.getValue(number).links}, found $names" }
        }
        val lost = generateSequence(used.nextSetBit(firstInode.toInt())) { used.nextSetBit(it + 1) }.takeWhile { it >= 0 }.firstOrNull { !seen[it] }
        demand(lost == null, ALLOCATION) { "inode $lost is in use without a name" }
        return names
    }

    /** At most [left] of them. */
    private fun entries(directory: Pending, left: Int): List<Entry> {
        val path = "/${directory.path}"
        val self = directory.inode
        val count = (self.size / BLOCK).toInt()
        val places = self.runs.flatMap { run -> (0 until run.count).map { run.physical + it } }
        demand(self.size > 0 && self.size % BLOCK == 0L && places.size == count, DIRECTORY) { "$path size ${self.size} in ${places.size} blocks" }
        fun block(logical: Int) = Ext4Fields(raw.bytes(places[logical] * BLOCK, BLOCK))
        val tables = if (self.hashed) hashTree(path, self, count, ::block) else emptySet()
        val listed = mutableListOf<Entry>()
        for (logical in 0 until count) if (logical == 0 || logical !in tables) {
            listed += listing(path, self, block(logical), logical in tables)
            // After every block, "." and ".." aside: a directory of a permitted length has room for millions of records.
            demand(listed.size - 2 <= left, LIMIT) { "more than ${limits.nodes} nodes" }
        }
        for ((at, own) in listOf("." to self.number, ".." to directory.parent).withIndex()) {
            demand(listed.getOrNull(at)?.run { name == own.first && inode == own.second && code == Ext4Type.DIRECTORY.code } == true, DIRECTORY) { "$path wrong ${own.first}" }
        }
        val children = listed.drop(2)
        val names = mutableSetOf<String>()
        for (child in children) {
            demand(child.name.all { it in ' '..'~' && it != '/' } && child.name != "." && child.name != "..", ENTRY_NAME) { "$path unsupported name" }
            demand(names.add(child.name), ENTRY_NAME) { "$path has ${child.name} twice" }
        }
        return children
    }

    /** The records of one block. In the [root] of a hash tree they are followed by the table instead of a checksum. */
    private fun listing(path: String, self: Ext4Inode, block: Ext4Fields, root: Boolean): List<Entry> {
        val end = if (checksums && !root) BLOCK - TAIL else BLOCK
        if (end < BLOCK) {
            demand(block.u32(end) == 0L && block.u32(end + 4) == 0xde00000cL &&
                Ext4Crc.C32.of(self.seed, block.raw, 0, end) == block.word(end + 8), CHECKSUM) { "$path directory block" }
        }
        val entries = mutableListOf<Entry>()
        var at = 0
        while (at < end) {
            val length = if (end - at < HEADER) 0 else block.u16(at + 4)
            demand(length >= HEADER && length % 4 == 0 && length <= end - at, DIRECTORY) { "$path record of $length bytes at $at" }
            val inode = block.u32(at)
            if (inode != 0L) {
                val name = block.u8(at + 6)
                demand(name in 1..length - 8, DIRECTORY) { "$path name of $name bytes in a record of $length" }
                entries += Entry(String(block.raw, at + 8, name, ISO_8859_1), inode, block.u8(at + 7))
            }
            at += length
        }
        return entries
    }

    /** The blocks of a hashed directory that hold tables. Its other blocks are listed like those of any directory. */
    private fun hashTree(path: String, self: Ext4Inode, count: Int, block: (Int) -> Ext4Fields): Set<Int> {
        fun broken(ok: Boolean, what: String) = demand(ok, DIRECTORY) { "$path hash tree: $what" }
        val reached = BitSet().apply { set(0) }
        val tables = mutableSetOf(0)
        fun table(node: Ext4Fields, at: Int): List<Int> {
            val room = (BLOCK - at - (if (checksums) 8 else 0)) / 8
            val entries = node.u16(at + 2)
            broken(node.u16(at) == room && entries in 1..room, "$entries entries of ${node.u16(at)}")
            if (checksums) {
                val sum = Ext4Crc.C32.run { of(of(of(self.seed, node.raw, 0, at + 8 * entries), node.raw, at + 8 * room, at + 8 * room + 4), 0) }
                demand(sum == node.word(at + 8 * room + 4), CHECKSUM) { "$path hash tree" }
            }
            broken((2 until entries).all { node.u32(at + 8 * it - 8) <= node.u32(at + 8 * it) }, "hashes out of order")
            return (0 until entries).map {
                val child = node.u32(at + 8 * it + 4)
                broken(child in 1 until count.toLong() && !reached[child.toInt()], "block $child")
                reached.set(child.toInt())
                child.toInt()
            }
        }
        val root = block(0)
        broken(root.u16(4) == HEADER && root.u16(HEADER + 4) == BLOCK - HEADER && root.u32(0x18) == 0L && root.u8(0x1c) <= 5 && root.u8(0x1d) == 8, "root")
        val levels = root.u8(0x1e)
        broken(levels <= 1, "$levels levels")
        val children = table(root, 0x20)
        if (levels == 1) for (child in children) {
            val node = block(child)
            broken(node.u32(0) == 0L && node.u32(4) == BLOCK.toLong(), "inner block")
            tables += child
            table(node, 8)
        }
        broken(reached.cardinality() == count, "${count - reached.cardinality()} blocks without a place")
        return tables
    }

    // Inodes

    private fun inode(number: Long, path: String): Ext4Inode {
        demand(used[number.toInt()], ALLOCATION) { "$path inode $number is free in the bitmap" }
        val index = number - 1
        val f = Ext4Fields(raw.bytes(groups[(index / inodesPerGroup).toInt()].table * BLOCK + index % inodesPerGroup * inodeSize, inodeSize))
        val extra = if (inodeSize > 128) f.u16(0x80) else 0
        demand(extra % 4 == 0 && extra <= inodeSize - 128, INODE) { "$path $extra extra bytes" }
        val own = Ext4Crc.C32.run { of(of(seed, number.toInt()), f.word(0x64)) }
        if (checksums) {
            val high = extra >= 4
            val body = f.raw.clone().also { it.fill(0, 0x7c, 0x7e); if (high) it.fill(0, 0x82, 0x84) }
            val stored = f.u16(0x7c) or (if (high) f.u16(0x82) shl 16 else 0)
            demand(stored == Ext4Crc.C32.of(own, body) and (if (high) -1 else 0xffff), CHECKSUM) { "$path inode $number" }
        }
        val mode = f.u16(0)
        val type = Ext4Type.entries.find { it.bits == mode and 0xf000 }
        demand(type != null, INODE_TYPE) { "$path mode ${mode.toString(8)}" }
        checkNotNull(type)
        val flags = f.word(0x20)
        Ext4Bits.inode.demand(flags, INODE_FLAG, "$path ")
        val extents = flags and 0x80000 != 0
        val hashed = flags and 0x1000 != 0
        demand(!hashed || type == Ext4Type.DIRECTORY, INODE_FLAG) { "$path is no directory and has a hash tree" }
        val links = f.u16(0x1a)
        demand(links > 0 && f.u32(0x14) == 0L, INODE) { "$path is deleted" }
        val (uid, gid) = listOf(0x02 to 0x78, 0x18 to 0x7a).map { (low, high) -> f.u16(low) or (f.u16(high) shl 16) }
        demand(uid >= 0 && gid >= 0, INODE) { "$path owner ${uid.toUInt()}:${gid.toUInt()}" }
        val size = f.u32(0x04) or (f.u32(0x6c) shl 32)
        demand(size >= 0, INODE) { "$path size" }
        when (type) {
            Ext4Type.REGULAR -> contentBytes = minOf(contentBytes + minOf(size, limits.content + 1), limits.content + 1)
            Ext4Type.DIRECTORY -> directoryBytes = minOf(directoryBytes + minOf(size, limits.directories + 1), limits.directories + 1)
            Ext4Type.SYMLINK -> {}
        }
        demand(contentBytes <= limits.content, LIMIT) { "$path of $size bytes: more than ${limits.content} bytes in files" }
        demand(directoryBytes <= limits.directories, LIMIT) { "$path of $size bytes: more than ${limits.directories} bytes in directories" }

        val attributeBlock = f.u32(0x68) or (f.u16(0x76).toLong() shl 32)
        val near = attributes(path, f, 128 + extra)
        val far = if (attributeBlock == 0L) emptyMap() else attributeBlock(path, attributeBlock)
        demand(near.keys.none { it in far }, ATTRIBUTE) { "$path has an attribute in the inode and in its block" }
        val attributes = near + far
        val runs = when {
            extents -> runs(path, f, type, size, own)
            type == Ext4Type.SYMLINK -> emptyList()
            else -> emptyList<Ext4Run>().also { demand(type == Ext4Type.REGULAR && size == 0L && f.isZero(0x28, 0x64), EXTENT) { "$path has a block map" } }
        }
        return Ext4Inode(number, type, mode and 0xfff, uid, gid, links, size, attributes["selinux"]?.let { label(path, it) },
            attributes["capability"]?.let { capability(path, type, it) } ?: Capability.Absent, runs,
            if (type == Ext4Type.SYMLINK) target(path, f, mode, size, runs, extents, attributeBlock != 0L) else null, own, hashed,
            HexFormat.of().run { formatHex(f.raw, 0x08, 0x14) + if (extra >= 0x18) formatHex(f.raw, 0x84, 0x98) else "" })
    }

    /** Written extents in order. The tree is at most five levels deep, and each of its blocks is owned once, so it ends. */
    private fun runs(path: String, inode: Ext4Fields, type: Ext4Type, size: Long, own: Int): List<Ext4Run> {
        fun broken(ok: Boolean, what: String) = demand(ok, EXTENT) { "$path $what" }
        val runs = mutableListOf<Ext4Run>()
        var next = 0L
        /** [room] entries fit into the node at [at]. All of its blocks lie between [from] and [end]. */
        fun node(f: Ext4Fields, at: Int, room: Int, depth: Int, from: Long, end: Long) {
            val entries = f.u16(at + 2)
            broken(entries in (if (at == 0 || depth > 0) 1 else 0)..f.u16(at + 4) && f.u16(at + 4) <= room, "extent node with $entries entries of ${f.u16(at + 4)}")
            val slots = (1..entries).map { at + it * HEADER }
            for ((position, slot) in slots.withIndex()) {
                val logical = f.u32(slot)
                if (depth == 0) {
                    val coded = f.u16(slot + 4)
                    val count = (if (coded > 0x8000) coded - 0x8000 else coded).toLong()
                    val physical = f.u32(slot + 8) or (f.u16(slot + 6).toLong() shl 32)
                    broken(count > 0 && logical >= maxOf(next, from) && logical + count <= end, "extent $logical+$count between ${maxOf(next, from)} and $end")
                    take(physical, count, "$path data", type == Ext4Type.REGULAR)
                    next = logical + count
                    if (coded <= 0x8000) runs += Ext4Run(logical, physical, count)
                } else {
                    val until = slots.getOrNull(position + 1)?.let(f::u32) ?: end
                    broken(logical >= from && logical < until && until <= end, "extent index $logical between $from and $end")
                    val child = f.u32(slot + 4) or (f.u16(slot + 8).toLong() shl 32)
                    take(child, 1, "$path extent node", false)
                    val block = Ext4Fields(raw.bytes(child * BLOCK, BLOCK))
                    val fits = (BLOCK - HEADER) / HEADER
                    broken(block.u16(0) == 0xf30a && block.u16(6) == depth - 1, "extent node ${block.u16(0)} of depth ${block.u16(6)} below $depth")
                    if (checksums) {
                        val tail = HEADER + HEADER * minOf(block.u16(4), fits)
                        demand(Ext4Crc.C32.of(own, block.raw, 0, tail) == block.word(tail), CHECKSUM) { "$path extent node" }
                    }
                    node(block, 0, fits, depth - 1, logical, until)
                }
            }
        }
        val depth = inode.u16(0x28 + 6)
        broken(inode.u16(0x28) == 0xf30a && depth <= 5, "extent root ${inode.u16(0x28)} of depth $depth")
        node(inode, 0x28, 4, depth, 0, (size + BLOCK - 1) / BLOCK)
        return runs
    }

    private fun target(path: String, f: Ext4Fields, mode: Int, size: Long, runs: List<Ext4Run>, extents: Boolean, attributeBlock: Boolean): String {
        val pieces = if (extents) {
            // A target needs less than one block. A longer one is refused by its size alone.
            demand(runs.singleOrNull()?.run { logical == 0L && count == 1L } == true, LINK) { "$path target in ${runs.size} extents" }
            if (size < BLOCK) listOf(raw.bytes(runs.single().physical * BLOCK, size.toInt())) else emptyList()
        } else {
            // Linux decides by the block count whether the target is in the inode. The two ways must not differ.
            demand(size in 1..59 && f.isZero(0x28 + size.toInt(), 0x64) && f.u32(0x1c) == (if (attributeBlock) 8L else 0L) && f.u16(0x74) == 0,
                LINK) { "$path target of $size bytes in the inode" }
            listOf(f.raw.copyOfRange(0x28, 0x28 + size.toInt()))
        }
        return try {
            LinkTarget.read(mode, size, pieces.map(ByteBuffer::wrap)).text
        } catch (refusal: LinkReadRefusal) {
            throw Ext4Refusal(LINK, "$path target ${refusal.reason}")
        }
    }

    // Attributes

    /** The attributes inside the inode, from [start] to its end. Without the magic number there is nothing. */
    private fun attributes(path: String, f: Ext4Fields, start: Int): Map<String, ByteArray> {
        if (f.raw.size - start < 4) return emptyMap()
        if (f.u32(start) == ATTRIBUTES) return attributes(path, f, start + 4, start + 4)
        demand(f.isZero(start, f.raw.size), ATTRIBUTE) { "$path unexplained data behind the inode" }
        return emptyMap()
    }

    /** Several inodes may share one block. Its count of users is compared at the end. */
    private fun attributeBlock(path: String, block: Long): Map<String, ByteArray> {
        attributeUsers.merge(block, 1, Long::plus)
        return attributeBlocks.getOrPut(block) {
            take(block, 1, "$path attributes", false)
            val f = Ext4Fields(raw.bytes(block * BLOCK, BLOCK))
            demand(f.u32(0) == ATTRIBUTES && f.u32(8) == 1L, ATTRIBUTE) { "$path attribute block" }
            if (checksums) {
                val body = f.raw.clone().also { it.fill(0, 16, 20) }
                demand(Ext4Crc.C32.run { of(of(of(seed, block.toInt()), (block ushr 32).toInt()), body) } == f.word(16), CHECKSUM) { "$path attribute block" }
            }
            attributes(path, f, 32, 0) to f.u32(4)
        }.first
    }

    /** Entries from [first] on, values counted from [base] on. Only the two names that Android uses are accepted. */
    private fun attributes(path: String, f: Ext4Fields, first: Int, base: Int): Map<String, ByteArray> {
        fun broken(ok: Boolean, what: String) = demand(ok, ATTRIBUTE) { "$path $what" }
        val size = f.raw.size
        val found = mutableMapOf<String, ByteArray>()
        val places = mutableListOf<IntRange>()
        var at = first
        while (true) {
            broken(at <= size - 4, "attribute list without an end")
            if (f.u32(at) == 0L) break
            broken(at <= size - 16 && f.u8(at) <= size - 16 - at, "attribute name")
            val name = String(f.raw, at + 16, f.u8(at), ISO_8859_1)
            broken(f.u8(at + 1) == 6 && (name == "selinux" || name == "capability"), "attribute ${f.u8(at + 1)}:$name")
            val length = f.u32(at + 8)
            val start = base + f.u16(at + 2)
            broken(f.u32(at + 4) == 0L && length > 0 && start + length <= size, "attribute $name of $length bytes at $start")
            broken(found.put(name, f.raw.copyOfRange(start, start + length.toInt())) == null, "attribute $name twice")
            places += start until start + length.toInt()
            at += 16 + f.u8(at) + 3 and 3.inv()
        }
        broken(places.all { it.first >= at + 4 } && places.sortedBy { it.first }.zipWithNext().all { (a, b) -> a.last < b.first }, "attribute values overlap")
        return found
    }

    /** Android stores the text with its NUL. Another form would not be the same bytes in a new image. */
    private fun label(path: String, value: ByteArray): String {
        val text = String(value, ISO_8859_1)
        demand(text.endsWith('\u0000') && labelShape.matches(text.dropLast(1)), LABEL) { "$path malformed label" }
        return text.dropLast(1)
    }

    /** struct vfs_cap_data, revision 2. Kept as raw bytes: the mask alone loses the inheritable set and the effective flag. */
    private fun capability(path: String, type: Ext4Type, value: ByteArray): Capability {
        demand(type == Ext4Type.REGULAR && value.size == 20 && Ext4Fields(value).word(0) and 1.inv() == 0x02000000, CAPABILITY) {
            "$path ${value.size} bytes on a ${type.name.lowercase()}"
        }
        return Capability.Raw(HexFormat.of().formatHex(value))
    }

    private companion object {
        val ZEROS = ByteArray(LargeFile.WINDOW)
    }
}
