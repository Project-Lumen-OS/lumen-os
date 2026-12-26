// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.paxreader

import java.lang.management.ManagementFactory
import java.lang.management.MemoryType
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.GZIPOutputStream
import kotlin.system.measureTimeMillis
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.paxreader.PaxReaderProfile.LZ4_NOINLINE

// The reader against the pinned erofs-utils, on synthetic trees in a private directory. Not one of the standing gates:
// it needs the tools of this host. No mount, loop device or privilege, and nothing is kept but new golden images.
private const val MKFS = "d770f4cf4d3579da63584972ee1ad6b8da0c008947874dc469ebb1ef6648867d"
private const val FSCK = "8bc2596495e8d832cd94008aed4b301b1ec3fe512e430b39e608d5122a609d20"
private const val UUID = "-U00000000-0000-4000-8000-000000000001"
/** The arguments of the image that this profile is for, then a fixed time and identity. */
private val SYSTEM = listOf("-b4096", "-zlz4hc", "-E", "noinline_data", "-T$PACKED_EPOCH", UUID)

private class ToolLab(val fixtures: Path, val scratch: Path) {
    private fun tool(name: String, sha256: String): Path = Path.of("/usr/bin", name).toRealPath().also {
        check(sha256(it) == sha256) { "$it is not the pinned $name" }
    }
    val mkfs = tool("mkfs.erofs", MKFS)
    val fsck = tool("fsck.erofs", FSCK)

    fun sha256(path: Path): String {
        val sha = MessageDigest.getInstance("SHA-256")
        DigestInputStream(Files.newInputStream(path), sha).use { it.transferTo(java.io.OutputStream.nullOutputStream()) }
        return HexFormat.of().formatHex(sha.digest())
    }

    fun run(vararg command: Any): Long {
        val log = scratch.resolve("tool.log")
        val time = measureTimeMillis {
            val code = ProcessBuilder(command.map { "$it" }).redirectErrorStream(true).redirectOutput(log.toFile())
                .redirectInput(ProcessBuilder.Redirect.from(java.io.File("/dev/null"))).start().waitFor()
            check(code == 0) { "${command.first()} ended with $code: ${Files.readString(log).takeLast(500)}" }
        }
        Files.delete(log)
        return time
    }

    fun archive(tree: PackedTree, ownTimes: Boolean = false): Pair<Path, Pair<String, List<PackedFact>>> {
        val path = scratch.resolve("tree.tar")
        return path to Files.newOutputStream(path).buffered(1 shl 20).use { tree.tar(it, ownTimes) }
    }

    fun pack(image: Path, arguments: List<String>, source: Path) = run(mkfs, "--quiet", *arguments.toTypedArray(), "--tar=f", image, source)

    fun delete(root: Path) {
        if (Files.notExists(root, NOFOLLOW_LINKS)) return
        Files.walk(root).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
    }
}

private fun mode(bits: Int) = PosixFilePermission.entries.filter { bits shr (8 - it.ordinal) and 1 == 1 }.toSet()

/** The nodes as real files, for the image that is packed from a directory. */
private fun ToolLab.directory(tree: PackedTree): Path {
    val root = Files.createDirectory(scratch.resolve("tree"))
    for (node in tree.nodes) {
        val path = root.resolve(node.path.drop(1))
        when (node.type) {
            PaxReaderType.DIRECTORY -> if (node.path != "/") Files.createDirectory(path)
            PaxReaderType.FILE -> Files.write(path, checkNotNull(node.data)())
            PaxReaderType.SYMLINK -> Files.createSymbolicLink(path, Path.of(String(checkNotNull(node.data)())))
        }
        if (node.type != PaxReaderType.SYMLINK) Files.setPosixFilePermissions(path, mode(node.mode))
    }
    return root
}

/** Names, sizes and depth as in a system image, all of them invented. Sizes are fixed by the number of the file. */
private fun systemTree(count: Int, large: Int): PackedTree {
    val nodes = mutableListOf(PackedNode("/", PaxReaderType.DIRECTORY))
    fun label(i: Int) = "u:object_r:neutral_${"abcdefghijklmnopqrstuvwxyz"[i % 26]}${i % 7}_file:s0"
    fun dir(path: String, i: Int) = path.also { nodes += PackedNode(it, PaxReaderType.DIRECTORY, label = label(i)) }
    for (top in listOf("app", "bin", "etc", "framework", "lib64")) dir("/$top", 0)
    var app = 0
    while (nodes.size < count) {
        val i = app++
        val seed = i.toLong()
        val home = dir("/app/NeutralPackage$i", i)
        fun file(path: String, k: Int = 0, capability: ByteArray? = null, data: () -> ByteArray) {
            if (nodes.size < count) nodes += PackedNode(path, PaxReaderType.FILE, data, uid = i % 3 * 1000, gid = 2000, label = label(i + k), capability = capability)
        }
        file("$home/NeutralPackage$i.apk") { PackedContent.noise(20_000 + i % 97 * 1_000, seed) + PackedContent.text(i % 53 * 2_000, seed) }
        if (nodes.size < count) dir("$home/oat", i)
        file("$home/oat/NeutralPackage$i.odex") { PackedContent.text(30_000 + i % 89 * 1_000, seed + 1, 3_000) }
        file("$home/oat/NeutralPackage$i.vdex") { PackedContent.lines(5_000 + i % 71 * 900, 40 + i % 300) + PackedContent.noise(i % 4_096, seed) }
        for (k in 0 until 6) file("/etc/neutral-service-with-a-long-name-$i-$k.xml", k) { PackedContent.text(200 + (i * 7 + k * 911) % 9_000, seed + k) }
        file("/lib64/vendor.neutral.interface$i@1.0-implementation.so", 9) { PackedContent.text(i % 40 * 1_000, seed) + ByteArray(i % 9 * 4_000) + PackedContent.noise(i % 6_000, seed) }
        file("/bin/neutral_tool_$i", 1, if (i % 500 == 0) capability(0x02000001, 1 shl i % 31, 0, 0, 0) else null) { PackedContent.text(i % 12_000, seed) }
        if (nodes.size < count) nodes += PackedNode("/bin/neutral_link_$i", PaxReaderType.SYMLINK, { "neutral_tool_$i".toByteArray() }, 0x1ff, label = label(i))
    }
    // A few files longer than anything else, and none of them is ever an array twice.
    for (i in 0 until large) nodes += PackedNode("/framework/neutral-$i.jar", PaxReaderType.FILE, {
        if (i % 2 == 0) PackedContent.text(32 shl 20, i.toLong(), 5_000) else PackedContent.noise(9 shl 20, i.toLong()) + ByteArray(12 shl 20) + PackedContent.lines(11 shl 20, 1_000 + i)
    }, label = label(i))
    return PackedTree(nodes)
}

/** Every regular file, link and directory below [root] as fsck.erofs unpacked it. */
private fun ToolLab.unpacked(root: Path): Map<String, String> = Files.walk(root).use { paths ->
    paths.toList().associate { path ->
        "/" + root.relativize(path) to when {
            Files.isSymbolicLink(path) -> "link ${Files.readSymbolicLink(path)}"
            Files.isDirectory(path, NOFOLLOW_LINKS) -> "directory"
            else -> "${Files.size(path)} ${sha256(path)}"
        }
    }
}

private val cases: Map<String, ToolLab.() -> Unit> = linkedMapOf(
    // The golden images again, bit by bit. New ones stay in the directory "golden" of the task for a look at them.
    "golden" to {
        val made = Files.createDirectory(scratch.resolve("golden"))
        val wrong = packedGoldens(fixtures).filter { golden ->
            check(golden.mkfs == MKFS)
            val tree = golden.nodes()
            val (tar, told) = archive(tree, golden.ownTimes)
            val image = made.resolve("${golden.name}.img")
            val arguments = golden.arguments.split(' ')
            if (golden.archive) run(mkfs, *arguments.toTypedArray(), image, tar) else {
                val contexts = Files.write(scratch.resolve("file_contexts"), listOf("(/.*)? -d u:object_r:neutral_dir:s0", "(/.*)? -- u:object_r:neutral_file:s0", "(/.*)? -l u:object_r:neutral_file:s0"))
                val source = directory(tree)
                run(mkfs, *arguments.map { if (it == "--file-contexts=FILE") "--file-contexts=$contexts" else it }.toTypedArray(), image, source)
                delete(source)
                Files.delete(contexts)
            }
            Files.delete(tar)
            val sum = sha256(image)
            println("  ${golden.name}\t${golden.tree}\t${told.first}\t${Files.size(image)}\t$sum")
            GZIPOutputStream(Files.newOutputStream(made.resolve("${golden.name}.img.gz"))).use { Files.copy(image, it) }
            val equal = listOf(golden.source, golden.size, golden.sha256) == listOf(told.first, "${Files.size(image)}", sum)
            if (equal) Files.delete(image)
            !equal
        }
        check(wrong.isEmpty()) { "other images than in the manifest: ${wrong.map { it.name }}" }
        delete(made)
    },
    // What fsck.erofs unpacks, what this reader reads, and what the generator made.
    "extract" to {
        val (tar, told) = archive(systemTree(3_000, 2))
        val facts = told.second.sortedBy { it.path }
        for (more in listOf(emptyList(), listOf("-C65536"), listOf("-C1048576"), listOf("-Elegacy-compress"), listOf("-Elegacy-compress", "-C262144"))) {
            val image = scratch.resolve("system.img")
            pack(image, SYSTEM + more, tar)
            val read = LargeFile.open(image).use { readPaxReaderImage(it, LZ4_NOINLINE) }
            requireFacts("$more", facts, read)
            val target = scratch.resolve("unpacked")
            run(fsck, "--extract=$target", "--no-preserve", "--no-xattrs", image)
            val seen = read.entries.associate { it.path to when (it.type) {
                PaxReaderType.DIRECTORY -> "directory"
                PaxReaderType.SYMLINK -> "link ${it.link?.text}"
                PaxReaderType.FILE -> "${it.size} ${it.sha256}"
            } }
            val out = unpacked(target)
            check(out == seen) { "$more: ${(out.entries - seen.entries).take(3)} and ${(seen.entries - out.entries).take(3)}" }
            println("  ${more.joinToString(" ").ifEmpty { "as the system image" }}: ${Files.size(image)} bytes, nodes=${out.size} layouts=${read.entries.groupingBy { it.layout }.eachCount().toSortedMap()} equal to fsck.erofs --extract")
            delete(target)
            Files.delete(image)
        }
        Files.delete(tar)
    },
    // Time and memory for an image of the size of a real one. The heap is the one of the gates.
    "scale" to {
        val nodes = 45_000
        val (tar, told) = archive(systemTree(nodes - 17, 17))
        val facts = told.second.sortedBy { it.path }
        val content = facts.sumOf { it.size ?: 0L }
        val image = scratch.resolve("system.img")
        val packing = pack(image, SYSTEM, tar)
        println("  made: nodes=${facts.size} content=$content archive=${Files.size(tar)} image=${Files.size(image)} mkfs=$packing ms")
        Files.delete(tar)
        val heap = ManagementFactory.getMemoryPoolMXBeans().filter { it.type == MemoryType.HEAP }
        System.gc()
        val before = heap.sumOf { it.usage.used }
        heap.forEach { it.resetPeakUsage() }
        var read: PaxReaderImage? = null
        val time = measureTimeMillis { read = LargeFile.open(image).use { readPaxReaderImage(it, LZ4_NOINLINE) } }
        val peak = heap.sumOf { it.peakUsage.used }
        System.gc()
        val after = heap.sumOf { it.usage.used }
        val done = checkNotNull(read)
        requireFacts("scale", facts, done)
        val tables = done.entries.filter { it.type == PaxReaderType.DIRECTORY }.sumOf { it.size }
        println("  read: $time ms, heap limit=${Runtime.getRuntime().maxMemory()} before=$before peak=$peak kept=${after - before}, " +
            "directories=$tables bytes, regions=${done.regions.size}, layouts=${done.entries.groupingBy { it.layout }.eachCount().toSortedMap()}")
        check(facts.size == nodes && content > 1_400_000_000L)
        Files.delete(image)
    },
)

/** Arguments: directory of the fixtures, scratch directory, then all or case names separated by commas. */
fun main(args: Array<String>) {
    val names = if (args[2] == "all") cases.keys else args[2].split(',').toSet()
    require(names.isNotEmpty() && names.all { it in cases }) { "unknown selection" }
    val lab = ToolLab(Path.of(args[0]).toRealPath(), Path.of(args[1]).toRealPath())
    for (name in names) {
        println("RUN $name")
        println("  ${measureTimeMillis { cases.getValue(name)(lab) }} ms")
    }
    println("PAXREADER TOOLS ${names.size}/${cases.size} synthetic trees, pinned erofs-utils")
}
