// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxpack

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.gradle.erofs.EPOCH
import org.lumen.gradle.erofs.Neutral
import org.lumen.gradle.erofs.Packed
import org.lumen.gradle.erofs.PackerLab
import org.lumen.gradle.erofs.ToolPin
import org.lumen.gradle.erofs.capabilities
import org.lumen.gradle.erofs.localimage.ImageHost
import org.lumen.gradle.erofs.neutralTree
import org.lumen.gradle.erofs.nodes
import org.lumen.gradle.erofs.requirePrograms
import org.lumen.gradle.erofs.wanted
import org.lumen.imageplan.digest
import org.lumen.imageplan.imageanswers.AnswerRow
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.packimage.ImageTar
import org.lumen.imageplan.packimage.SeenErofs
import org.lumen.imageplan.packimage.differences
import org.lumen.imageplan.paxreader.PaxReaderEntry
import org.lumen.imageplan.paxreader.PaxReaderImage
import org.lumen.imageplan.paxreader.PaxReaderProfile
import org.lumen.imageplan.paxreader.PaxReaderRefusal
import org.lumen.imageplan.paxreader.PaxReaderType
import org.lumen.imageplan.paxreader.paxReaderChecksum
import org.lumen.imageplan.paxreader.readPaxReaderImage

// The packer of EROFS images with the pinned programs, on neutral trees: no firmware and no approval. A stand-in replaces one of the programs only for a fault that it never has by itself.
private const val REAL = "exec \$REAL \"\$@\""

private class ErofsLab(scratch: Path) : PackerLab(scratch) {
    val order = order()
    fun order(vararg image: Pair<String, String>) = ordered("erofs", "uuid" to "neutral:{bid}:{base_sha256}", *image)

    /** With links whose targets do not all fit into the block of their inode, and some whose inode is a long one. */
    fun links(): List<Neutral> = neutralTree() + (0 until 1200).map { Neutral("etc/neutral-link-$it", "0777", if (it % 3 == 0) 70000 else 0, target = "../bin/neutral-target-".padEnd(24 + it % 90, 'x')) }

    fun tar(tree: List<Neutral> = neutralTree()): Path = fresh().resolve("image.tar").also { file ->
        val contents = tree.associate { it.path to it.bytes }
        Files.newOutputStream(file).use { out -> ImageTar.write(tree.nodes(), tree.capabilities(), EPOCH, out) { path, to -> to.write(contents.getValue(path)!!) } }
    }

    fun pack(tar: Path = tar(), mkfs: ToolPin = MKFS, fsck: ToolPin = FSCK, order: org.lumen.gradle.erofs.localimage.LocalImage = this.order, limit: Duration = Duration.ofMinutes(1)): Packed =
        ErofsPacker(order, ErofsPrograms(mkfs, fsck, limit)).pack(tar, fresh().resolve("pack"))

    fun pack(body: String): Packed = pack(mkfs = standIn(MKFS, body))

    /** What the pinned program itself writes for [tar], with the command in the words of this test. */
    fun raw(tar: Path): Path = fresh().resolve("raw.erofs").also { raw ->
        val command = listOf("${MKFS.path}", "-b4096", "-zlz4hc", "-E", "noinline_data", "-T$EPOCH", "--all-time", "-U${order.stamp.uuid}", "--tar=f", "$raw", "$tar")
        check(ProcessBuilder(command).redirectErrorStream(true).redirectOutput(fresh().resolve("log").toFile()).start().waitFor() == 0)
    }
    fun image(bytes: ByteArray): Path = Files.write(fresh().resolve("image.erofs"), bytes)
}

private fun Packed.count(row: AnswerRow) = rows.single { it[0] == row.word }.drop(1).map(String::toInt)
private fun read(image: Path, profile: PaxReaderProfile = PaxReaderProfile.LZ4_NOINLINE) = LargeFile.open(image).use { readPaxReaderImage(it, profile) }
private fun long(entry: PaxReaderEntry) = entry.uid > 65535
/** This image with another first block, whose checksum is right again. */
private fun ByteArray.sealed(change: (ByteBuffer) -> Unit): ByteArray = clone().also { bytes ->
    val view = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    change(view)
    view.putInt(1028, paxReaderChecksum(bytes).toInt())
}

/**
 * The places behind the inodes that belong to nothing, each with its border, by the format and not by the code under test: up to the
 * next slot of 32 bytes behind a plain or an inline inode, and for a compressed file up to the next multiple of 8, where its index
 * begins, and from the end of the index, which the separate reader knows, to the next slot.
 */
private fun gaps(image: PaxReaderImage): List<Pair<Int, IntRange>> = (image.entries.distinctBy { it.nid }.map { node ->
    val end = node.nid * 32 + (if (long(node)) 64 else 32) + node.xattrSize + if (node.layout == 2) (node.size - 1) % 4096 + 1 else 0
    (if (node.compressed) 8 else 32) to end
} + image.regions.filter { it.owner.endsWith(" cluster map") }.map { 32 to it.end })
    .map { (border, end) -> border to (end.toInt() until ((end + border - 1) / border * border).toInt()) }.filter { !it.second.isEmpty() }

class ErofsPackerTest {
    @BeforeEach fun thePinnedPrograms() = requirePrograms("erofs")
    @TempDir lateinit var scratch: Path
    private val lab by lazy { ErofsLab(scratch.toRealPath()) }

    // Every node comes back with its content and attributes, and the same tree gives the same bytes.
    @Test fun packed(): Unit = lab.run {
        val (tree, large) = neutralTree() to order("cluster" to "65536")
        val made = pack()
        fun requireImage(packed: Packed, order: org.lumen.gradle.erofs.localimage.LocalImage) {
            val seen = SeenErofs.read(packed.image.toRealPath(), order.clusters)
            check(differences(tree.wanted(), seen.nodes).isEmpty()) { differences(tree.wanted(), seen.nodes) }
            check(seen.run { uuid == order.stamp.uuid && epoch == EPOCH && foreignTimes == 0 && compressed > 0 && capabilities == 2 && sha256 == digest(packed.image) })
            check(packed.rows.containsAll(listOf(AnswerRow.CONTAINER.row("erofs"), AnswerRow.IMAGE.row(seen.sha256, Files.size(packed.image)), AnswerRow.BUDGET.row(2_500_000_000L), AnswerRow.MKFS_EROFS.row("1.9", MKFS.sha), AnswerRow.FSCK_EROFS.row("1.9", FSCK.sha))) &&
                packed.rows.none { it[0] == AnswerRow.OTHER_PROGRAM.word }) { "${packed.rows}" }
        }
        requireImage(made, order)
        // A stand-in that only calls the real program is accepted, so no refusal below comes from the stand-in itself.
        for (again in listOf(pack(), pack(REAL))) check(Files.mismatch(made.image, again.image) == -1L)
        // The same tree in clusters of 64 KiB, which is another image and no larger.
        val clusters = pack(order = large).also { requireImage(it, large) }
        check(Files.size(clusters.image) <= Files.size(made.image) && Files.mismatch(made.image, clusters.image) != -1L)
        refused("SUPERBLOCK: unsupported clusters") { try { SeenErofs.read(clusters.image.toRealPath(), false) } catch (refusal: PaxReaderRefusal) { throw IllegalStateException(refusal.message) } }
    }

    // mkfs.erofs puts the targets of some links behind the block of their inode, where Linux 5.15 does not look for them.
    @Test fun links(): Unit = lab.run {
        val tar = tar(links())
        val raw = raw(tar)
        val before = read(raw)
        val packed = pack(tar)
        val after = read(packed.image, PaxReaderProfile.LZ4_NOINLINE_4K)
        val moved = after.entries.filter { it.type == PaxReaderType.SYMLINK && it.layout == 0 }
        check(moved.size >= 5 && packed.count(AnswerRow.LINKS_IN_OWN_BLOCK) == listOf(moved.size))
        // The rule once more, by hand. Exactly the links that break it were moved, and nothing else is different.
        val broken = before.entries.filter { it.type == PaxReaderType.SYMLINK && (it.nid * 32 + (if (long(it)) 64 else 32) - 1) % 4096 + 1 + it.xattrSize + it.size > 4096 }.map { it.path }
        println("  LINKS moved=${moved.size}, ${moved.count(::long)} of them with a long inode, long inodes over a block=${before.entries.count { long(it) && it.nid * 32 % 4096 == 4064L }}")
        check(moved.any(::long) && before.entries.any { long(it) && it.nid * 32 % 4096 == 4064L })
        check(broken == moved.map { it.path }) { "$broken" }
        check(after.entries.map { if (it in moved) it.copy(layout = 2) else it } == before.entries)
        check(Files.size(packed.image) == Files.size(raw) + 4096L * moved.size)
        // The reader of an image refuses one with such a link.
        val refusal = runCatching { read(raw, PaxReaderProfile.LZ4_NOINLINE_4K) }.exceptionOrNull()
        check(refusal is PaxReaderRefusal && refusal.message == "OUT_OF_BOUNDS: ${broken.first()} target is not in the block of its inode") { "$refusal" }
        // Nothing is left to do, and then nothing is written.
        val again = Files.copy(packed.image, fresh().resolve("again.erofs"))
        val time = Files.getLastModifiedTime(again)
        check(moveLinks(again) == 0 && Files.mismatch(again, packed.image) == -1L && Files.getLastModifiedTime(again) == time)

        // Another kind of image and a damaged one stay as they are. The checks behind this refuse them by their own names.
        val wild = Files.readAllBytes(raw)
        fun kept(bytes: ByteArray) = image(bytes).let { check(moveLinks(it) == 0 && Files.readAllBytes(it).contentEquals(bytes)) { "written into another kind of image" } }
        kept(wild.clone().also { it[1024] = 0 })
        kept(wild.clone().also { it[1024 + 48] = (it[1024 + 48] + 1).toByte() })
        kept(wild.copyOf(wild.size - 4096))
        kept(wild.sealed { it.putInt(1024 + 80, 5) })
        // A sound superblock with a root that lies outside of the image.
        refused("The links of this image cannot be moved: inode number 65535") { moveLinks(image(wild.sealed { it.putShort(1024 + 14, -1) })) }
        // Damage in an inode that would be written over is not repaired: a format bit without a meaning, and an address.
        val at = before.entries.single { it.path == broken.first() }.nid * 32
        for (offset in listOf(1, 16)) image(wild.sealed { it.put((at + offset).toInt(), 1) }).let { damaged ->
            val bytes = Files.readAllBytes(damaged)
            refused("The links of this image cannot be moved: the inode of a link at $at") { moveLinks(damaged) }
            check(Files.readAllBytes(damaged).contentEquals(bytes)) { "written into a damaged image" }
        }
        // Two names of one directory block, so that a small image would have directories without an end.
        val etc = before.entries.single { it.path == "/etc" }.nid * 32
        refused("The links of this image cannot be moved: directories of more than 4194304 bytes") { moveLinks(image(wild.sealed { it.putInt((etc + 8).toInt(), 4194305) })) }
    }

    // mkfs.erofs now and then leaves bytes of its own memory behind an inode. Here they are put there, up to both ends of a gap.
    @Test fun padding(): Unit = lab.run {
        val tar = tar(links())
        val wild = Files.readAllBytes(raw(tar))
        val clean = image(wild).let { clearPadding(it); Files.readAllBytes(it) }
        val gaps = gaps(read(image(clean)))
        /** The number that the packer has to come to, found in the bytes of the program. */
        fun left(bytes: ByteArray) = gaps.count { (_, gap) -> gap.any { bytes[it] != 0.toByte() } }
        check(clearPadding(image(wild)) == left(wild) && left(clean) == 0)
        fun filled(vararg places: Int) = clean.sealed { for (at in places) { check(it.get(at) == 0.toByte()) { "$at is no gap" }; it.put(at, 0x6d) } }
        // What was put there is gone, and every other byte and the checksum are as before.
        fun cleared(count: Int, vararg places: Int) {
            val file = image(filled(*places))
            check(clearPadding(file) == count && Files.readAllBytes(file).contentEquals(clean)) { "$count places at ${places.take(4)}" }
        }
        val all = gaps.flatMap { it.second }.toIntArray()
        cleared(gaps.size, *all)
        val (index, slot) = gaps.partition { it.first == 8 }
        println("  GAPS ${gaps.size} before an index=${index.size} left by the program=${left(wild)}")
        // With a border of 8 the last place would stay, and one byte too much would be a part of the next inode.
        val wide = slot.first { (_, gap) -> gap.count() > 8 && clean[gap.last + 1] != 0.toByte() }.second
        cleared(1, wide.last)
        cleared(1, wide.first)
        cleared(1, wide.first, wide.last)
        // Before an index the border is 8. What lies there is not cleared, with a border of 32 it would be.
        val narrow = index.first().second
        check((narrow.last + 1) % 8 == 0)
        cleared(1, narrow.last)
        cleared(1, narrow.first)
        // The checksum covers the first block, so it is worked out again when a gap lies there.
        cleared(1, slot.first { it.second.last < 4096 }.second.last)

        fun kept(what: String, bytes: ByteArray) {
            val file = image(bytes)
            check(clearPadding(file) == 0 && Files.readAllBytes(file).contentEquals(bytes)) { "written into $what" }
        }
        kept("the index of a file", filled(narrow.last + 1))
        // Another kind of image stays as it is, also with bytes in its gaps. The checksum is right in all but one.
        val full = filled(*all)
        kept("an image with another magic number", full.sealed { it.put(1024, 0) })
        kept("an image with larger blocks", full.sealed { it.put(1024 + 12, 13) })
        kept("an image without a checksum", full.sealed { it.putInt(1024 + 8, it.getInt(1024 + 8) and 1.inv()) })
        kept("an image with another feature", full.sealed { it.putInt(1024 + 80, 5) })
        kept("an image with another length", full.sealed { it.putInt(1024 + 36, it.getInt(1024 + 36) + 1) })
        kept("an image that was cut", full.copyOf(full.size - 4096))
        kept("an image with a wrong checksum", full.clone().also { it[1028] = (it[1028].toInt() xor 1).toByte() })
        refused("The links of this image cannot be moved: inode number 65535") { clearPadding(image(full.sealed { it.putShort(1024 + 14, -1) })) }

        // Two runs that leave other bytes in other places come to the same image, and the number of each of them is said.
        val given = fresh()
        val runs = listOf(full, filled(narrow.last, wide.first, wide.last, slot.last().second.last))
        for ((name, bytes) in listOf("run-a", "run-b").zip(runs)) Files.write(given.resolve(name), bytes)
        val both = pack(tar, standIn(MKFS, "exec /usr/bin/cp '$given/'\"\${PWD##*/}\" out.erofs"))
        check(both.count(AnswerRow.CLEARED_PADDINGS) == listOf(gaps.size, 3) && Files.mismatch(both.image, pack(tar).image) == -1L) { "${both.rows}" }
    }

    // The same memory of the program behind the index of a compressed file. The separate reader says where each index ends.
    @Test fun indexEnd(): Unit = lab.run {
        // From two records on, and labels of every length, so that an index begins at every place of its slot.
        val tree = listOf(Neutral("", "0755"), Neutral("neutral.conf", "0644", bytes = "short\n".toByteArray())) + (2..52).map { count ->
            Neutral("neutral-$count.conf", "0644", label = "u:object_r:neutral_${"n".repeat(count % 33)}:s0", bytes = "$count blocks\n".run { repeat(count * 4096 / length) }.toByteArray())
        }
        val wild = Files.readAllBytes(raw(tar(tree)))
        val clean = image(wild).let { clearPadding(it); Files.readAllBytes(it) }
        val regions = read(image(clean)).regions
        // Every hole between two things that the reader knows was cleared if the program had left something in it.
        val holes = regions.zipWithNext { a, b -> (a.end until b.start).map { it.toInt() } }.filter { it.isNotEmpty() }
        check(holes.flatten().all { clean[it] == 0.toByte() } && clearPadding(image(wild)) == holes.count { hole -> hole.any { wild[it] != 0.toByte() } })
        val indexes = regions.filter { it.owner.endsWith(" cluster map") }
        val gaps = indexes.map { (it.end until (it.end + 31) / 32 * 32).toList().map(Long::toInt) }
        println("  INDEXES ${indexes.size} lengths=${indexes.map { it.end - it.start }.distinct().size} places=${indexes.map { it.start % 32 }.distinct().sorted()} gaps=${gaps.map { it.size }.distinct().sorted()}")
        check(indexes.size == 51 && indexes.map { it.start % 32 }.toSet() == setOf(0L, 8L, 16L, 24L) && gaps.map { it.size }.toSet() == setOf(0, 8, 16, 24))
        fun changed(places: Collection<Int>) = clean.sealed { bytes -> for (at in places) bytes.put(at, (bytes.get(at) + 0x6d).toByte()) }
        fun cleared(count: Int, places: Collection<Int>) {
            val bytes = changed(places)
            check(runCatching { read(image(bytes)) }.exceptionOrNull()?.message.orEmpty().startsWith("UNACCOUNTED: data in "))
            val file = image(bytes)
            check(clearPadding(file) == count && Files.readAllBytes(file).contentEquals(clean)) { "$count places at ${places.take(4)}" }
        }
        cleared(gaps.count { it.isNotEmpty() }, gaps.flatten())
        for (gap in gaps.filter { it.isNotEmpty() }) { cleared(1, listOf(gap.first())); cleared(1, listOf(gap.last())) }
        // The last byte of an index is not in a gap.
        for (index in indexes) {
            val bytes = changed(listOf(index.end.toInt() - 1))
            val file = image(bytes)
            check(clearPadding(file) == 0 && Files.readAllBytes(file).contentEquals(bytes)) { "written into the ${index.owner}" }
        }
    }

    // Images that the packer accepts, because both runs are equal and fsck.erofs finds nothing. The reader and the comparison behind the packer know that they are other ones.
    @Test fun foreign(): Unit = lab.run {
        val wanted = neutralTree().wanted()
        fun seen(body: String) = SeenErofs.read(pack(body).image.toRealPath(), clusters = false)
        fun without(what: String) = "for a; do shift; case \"\$a\" in $what) ;; *) set -- \"\$@\" \"\$a\";; esac; done; $REAL"
        fun unread(reason: String, body: String) = runCatching { seen(body) }.exceptionOrNull().let { check(it is PaxReaderRefusal && reason in it.message!!) { "$reason: $it" } }
        unread("SUPERBLOCK: unsupported image without padded LZ4 compression", without("-zlz4hc"))
        unread(": inline data of a file", without("-E|noinline_data"))
        unread("SUPERBLOCK: unsupported clusters of more than one block", "$REAL -C65536")
        unread(" unsupported full index", "$REAL -E legacy-compress,noinline_data")
        unread("SUPERBLOCK: unsupported volume name", "$REAL -Lneutral")
        // LZ4 by its superblock, and still nothing in it is compressed.
        check(seen("echo '0 .*' > hints; $REAL --compress-hints=hints").run { compressed == 0 && long > 0 && differences(wanted, nodes).isEmpty() })
        check(seen("$REAL -U00000000-0000-4000-8000-000000000001").uuid != order.stamp.uuid && seen("$REAL -T946684801").epoch == EPOCH + 1)
        // Another time for the image than for its nodes. No comparison of the nodes sees it, so the reader counts them.
        check(seen("$REAL -T946684801 --mkfs-time").run { foreignTimes == nodes.size && differences(wanted, nodes).isEmpty() })
        val owned = wanted.count { (_, it) -> it.node.attributes.run { uid != 0 || gid != 0 } }
        check(differences(wanted, seen("$REAL --all-root").nodes).size == owned && owned > 400)
        // The archive of another tree with the same names and attributes.
        val other = tar(neutralTree().map { if (it.path == "etc/block") Neutral(it.path, "0644", bytes = ByteArray(4096) { 9 }) else it })
        check(differences(wanted, SeenErofs.read(pack(other).image.toRealPath(), false).nodes).single().startsWith("/etc/block: wanted f 0644 "))
    }

    @Test fun programs(): Unit = lab.run {
        refused("BLOCKED: mkfs.erofs exited 3\nneutral refusal") { pack("echo neutral refusal; exit 3") }
        // Output that is no text, and more of it than this JVM can hold. The reason is still the one of the program.
        refused("BLOCKED: mkfs.erofs exited 3") { pack("printf '\\377 neutral'; exit 3") }
        refused("BLOCKED: mkfs.erofs exited 3") { pack("/usr/bin/truncate -s 3000000000 /dev/stdout; exit 3") }
        refused("BLOCKED: mkfs.erofs did not end in PT1S") { pack(mkfs = standIn(MKFS, "exec /usr/bin/sleep 60"), limit = Duration.ofSeconds(1)) }
        check(ProcessHandle.current().children().noneMatch { it.isAlive && it.info().command().orElse("").endsWith("sleep") }) { "the program still runs" }
        refused("BLOCKED: two runs of mkfs.erofs wrote different images, ") { pack("if [ -e \"\$0.ran\" ]; then $REAL -T946684801; fi; : > \"\$0.ran\"; $REAL") }
        // Its first superblock byte, which only fsck.erofs can refuse here.
        refused("BLOCKED: fsck.erofs exited 1") { pack("\$REAL \"\$@\" || exit 9; /usr/bin/printf '\\000' | /usr/bin/dd of=out.erofs bs=1 seek=1024 conv=notrunc 2>&1") }
        // A byte that only the checksum of the superblock covers, in its unused volume name. fsck.erofs 1.9 says so, looks at nothing else and still ends with 0.
        refused("BLOCKED: fsck.erofs reported an error and exited 0") { pack("\$REAL \"\$@\" || exit 9; /usr/bin/printf 'x' | /usr/bin/dd of=out.erofs bs=1 seek=1088 conv=notrunc 2>&1") }
        // The complete decoding is a second run of the program, and its answer counts as well.
        refused("BLOCKED: fsck.erofs exited 4") { pack(fsck = standIn(FSCK, "[ \"\$1\" = --extract ] && exit 4; $REAL")) }
        // The budget of a model counts to the last byte.
        val bytes = Files.size(pack().image)
        check(Files.size(pack(order = order("budget" to "$bytes")).image) == bytes)
        refused("BLOCKED: the image has $bytes bytes, and at most ${bytes - 1} are allowed") { pack(order = order("budget" to "${bytes - 1}")) }

        // A program gets nothing from the environment of the build. As the kernel has it: the shell of the stand-in adds variables of its own.
        val seen = fresh()
        pack("/usr/bin/cat /proc/\$\$/environ > '$seen/variables'; $REAL")
        val variables = Files.readString(seen.resolve("variables")).split('\u0000').filter { it.isNotEmpty() }.associate { it.substringBefore('=') to it.substringAfter('=') }
        check(variables.keys == setOf("HOME", "LC_ALL", "TMPDIR", "TZ") && variables["LC_ALL"] == "C" && variables["TZ"] == "UTC" && variables["HOME"]!!.endsWith("/run-b/home")) { "$variables" }
    }

    // Only the pinned bytes make a release, whatever a program says about itself. A checking build takes the ones of this computer, and its answer names them.
    @Test fun pins(): Unit = lab.run {
        val other = standIn(MKFS, REAL)
        fun pinned(directory: Path) = ToolPin("mkfs.erofs", MKFS.sha, directory, LIBLZ4, "neutral-tools 1")
        refused("BLOCKED: mkfs.erofs has another SHA-256. Wanted: ${other.path} of neutral-tools 1") { pack(mkfs = pinned(other.path.parent)) }
        refused("BLOCKED: mkfs.erofs has another SHA-256") { pack("echo '# more' >> \"\$0\"; $REAL") }
        // The right program, but another compressor behind it.
        refused("BLOCKED: liblz4.so.1 is missing or has another SHA-256") { pack(mkfs = ToolPin("mkfs.erofs", MKFS.sha, library = ToolPin(LIBLZ4.name, "0".repeat(64), HOST_LIBRARIES))) }
        // The program behind a link in its path, one that nobody may start and one that is not there.
        val behind = Files.createSymbolicLink(fresh().toRealPath().resolve("bin"), Path.of("/usr/bin"))
        refused("BLOCKED: mkfs.erofs is missing or no program of its own") { pack(mkfs = pinned(behind)) }
        refused("BLOCKED: fsck.erofs is missing or no program of its own") { pack(fsck = ToolPin("fsck.erofs", FSCK.sha, behind)) }
        val empty = fresh().toRealPath()
        refused("BLOCKED: mkfs.erofs is missing or no program of its own") { pack(mkfs = pinned(empty)) }

        val found = checkNotNull(pinned(other.path.parent).installed())
        check(found.sha == MKFS.sha && found.library === LIBLZ4 && MKFS.installed() === MKFS && pinned(empty).installed() == null)
        val sum = digest(other.path)
        check(pack(mkfs = found).rows.last() == AnswerRow.OTHER_PROGRAM.row("mkfs.erofs is another one than neutral-tools 1, its SHA-256 is $sum"))
        Files.setPosixFilePermissions(other.path, PosixFilePermissions.fromString("rw-------"))
        refused("BLOCKED: mkfs.erofs is missing or no program of its own") { pack(mkfs = found) }

        // What the owner of a computer reads: everything that is missing or another one at once, with the release that he has to look for.
        val library = ToolPin(LIBLZ4.name, LIBLZ4.sha, empty, release = "neutral-library 2")
        val said = ImageHost.of(listOf(ToolPin("mkfs.erofs", MKFS.sha, empty, library, "neutral-tools 1"), pinned(other.path.parent), library))
        check(said.lacks == listOf("mkfs.erofs is missing. Wanted: $empty/mkfs.erofs of neutral-tools 1")) { "${said.lacks}" }
        check(said.others == listOf("mkfs.erofs is another one than neutral-tools 1, its SHA-256 is $sum", "liblz4.so.1 is not in its place. Wanted: $empty/liblz4.so.1 of neutral-library 2")) { "${said.others}" }
    }
}
