// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxext4

import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.gradle.erofs.EPOCH
import org.lumen.gradle.erofs.Neutral
import org.lumen.gradle.erofs.Packed
import org.lumen.gradle.erofs.PackerLab
import org.lumen.gradle.erofs.ROOTFS
import org.lumen.gradle.erofs.SEED
import org.lumen.gradle.erofs.ToolPin
import org.lumen.gradle.erofs.UUID
import org.lumen.gradle.erofs.capabilities
import org.lumen.gradle.erofs.localimage.LocalImage
import org.lumen.gradle.erofs.neutralTree
import org.lumen.gradle.erofs.nodes
import org.lumen.gradle.erofs.requirePrograms
import org.lumen.gradle.erofs.wanted
import org.lumen.imageplan.FileCapability
import org.lumen.imageplan.Here
import org.lumen.imageplan.digest
import org.lumen.imageplan.ext4reader.Ext4Refusal
import org.lumen.imageplan.imageanswers.AnswerRow
import org.lumen.imageplan.imageanswers.ImageAnswer
import org.lumen.imageplan.packimage.Ext4Stage
import org.lumen.imageplan.packimage.SeenExt4
import org.lumen.imageplan.packimage.differences
import org.lumen.imageplan.packinputs.InputsLab
import org.lumen.imageplan.packinputs.PackCheck
import org.lumen.imageplan.systemlayer.layerLeastFree

// The packer of ext4 images with the pinned programs, on neutral trees: no firmware and no approval. A stand-in replaces one of the programs only for a fault that it never has by itself.
private const val REAL = "exec \$REAL \"\$@\""
/** The reserve of a system image of the Android build. */
private const val SYSTEM = 67108864L

private class Ext4PackLab(scratch: Path) : PackerLab(scratch) {
    fun order(reserve: Long = 1L shl 20, epoch: Long = EPOCH, uuid: String = UUID, seed: String = SEED, vararg image: Pair<String, String>) =
        ordered("ext4", "epoch" to "$epoch", "uuid" to uuid, "word.hash_seed" to seed, "word.reserve" to "$reserve", *image)

    fun stage(tree: List<Neutral> = neutralTree(), order: LocalImage = order()): Path = fresh().also { stage ->
        val contents = tree.associate { it.path to it.bytes }
        Ext4Stage.write(tree.nodes(), tree.capabilities(), order.stamp.epoch, stage) { path, out -> out.write(contents.getValue(path)!!) }
    }
    fun pack(tree: List<Neutral> = neutralTree(), order: LocalImage = order(), programs: Ext4Programs = Ext4Programs(limit = Duration.ofMinutes(1))): Packed = Ext4Packer(order, programs).pack(stage(tree, order), fresh().resolve("pack"))
    fun seen(image: Path) = SeenExt4.read(image.toRealPath())

    /** A copy of [image] after the real debugfs did [commands] to it. */
    fun edited(image: Path, commands: List<String>, files: Map<String, ByteArray> = emptyMap()): Path {
        val own = fresh()
        for ((name, bytes) in files) Files.write(own.resolve(name), bytes)
        Files.write(own.resolve("commands"), commands)
        val copy = Files.copy(image, own.resolve("image"))
        val process = ProcessBuilder("${DEBUGFS.path}", "-w", "-f", "commands", "image").directory(own.toFile()).redirectErrorStream(true).redirectOutput(own.resolve("log").toFile())
            .apply { environment().apply { clear(); put("SOURCE_DATE_EPOCH", "$EPOCH"); put("LC_ALL", "C") } }.start()
        check(process.waitFor() == 0) { Files.readString(own.resolve("log")) }
        return copy
    }
}

class Ext4PackerTest {
    @BeforeEach fun thePinnedPrograms() = requirePrograms("ext4")
    @TempDir lateinit var scratch: Path
    private val lab by lazy { Ext4PackLab(scratch.toRealPath()) }

    // Every kind of node and every attribute comes back, and the same tree gives the same bytes at any time.
    @Test fun sound(): Unit = lab.run {
        // A label with categories, which no EROFS image of ours has.
        val tree = neutralTree() + Neutral("bin/neutral-levels", "0755", label = "u:object_r:neutral_levels_exec:s0:c512,c768", bytes = "levels\n".toByteArray())
        val one = pack(tree)
        val seen = seen(one.image)
        check(differences(tree.wanted(), seen.nodes).isEmpty()) { differences(tree.wanted(), seen.nodes) }
        check(seen.run { uuid == UUID && hashSeed == SEED && epoch == EPOCH && foreignTimes == 0 && volume == "/" && mounted == "/" && features == listOf("0x28", "0x42", "0x7b") && keptBlocks == 0L && blocks * 4096 == size && capabilities == 2 })
        // The room that was asked for, and hardly more.
        check(seen.freeBlocks in 256L..290L) { "${seen.freeBlocks} free blocks" }
        check(one.rows == listOf(AnswerRow.CONTAINER.row("ext4"), AnswerRow.IMAGE.row(seen.sha256, seen.size), AnswerRow.BUDGET.row(2_500_000_000L), AnswerRow.MKE2FS.row("1.47.2", MKE2FS.sha), AnswerRow.DEBUGFS.row("1.47.2", DEBUGFS.sha),
            AnswerRow.E2FSCK.row("1.47.2", E2FSCK.sha), AnswerRow.LIBEXT2FS.row("1.47.2", LIBEXT2FS.sha))) { "${one.rows}" }
        Thread.sleep(1100) // another second of the host clock
        check(Files.mismatch(one.image, pack(tree).image) == -1L) { "another run, another image" }
        // Each value of the order reaches the image.
        val others = listOf(order(epoch = EPOCH + 1), order(uuid = SEED, seed = UUID), order(reserve = 2L shl 20)).map { digest(pack(tree, it).image) }
        check((others + seen.sha256).toSet().size == 4) { "a value of the order is lost" }
    }

    @Test fun small(): Unit = lab.run {
        val root = listOf(Neutral("", "0755", label = ROOTFS), Neutral("lost+found", "0700", label = ROOTFS))
        // Without a reserve there is still room for the tables of the second pass.
        for ((tree, order) in listOf(root to order(), root to order(reserve = 0), neutralTree() to order(reserve = 0))) check(differences(tree.wanted(), seen(pack(tree, order).image).nodes).isEmpty())
    }

    // Larger than one group of blocks, with the copies of the superblock between the files.
    @Test fun groups(): Unit = lab.run {
        val tree = neutralTree() + (1..3).map { n -> Neutral("big-$n", "0644", bytes = ByteArray(60_000_000) { ((it ushr 12) * n + it).toByte() }) }
        val seen = seen(pack(tree, order(reserve = SYSTEM)).image)
        check(differences(tree.wanted(), seen.nodes).isEmpty() && seen.blocks > 32768)
    }

    // Sizes around the end of a group: the last one is left out while it is too small, and every node is there all the same.
    @Test fun lastGroup(): Unit = lab.run {
        val tree = neutralTree()
        /** The blocks that mke2fs was asked for in the second pass, and those that it made. */
        fun filled(blocks: Int): Pair<Long, Long> {
            val note = fresh().resolve("asked")
            val whole = tree + Neutral("filler", "0644", bytes = ByteArray(blocks * 4096) { ((it ushr 12) + it).toByte() })
            val made = seen(pack(whole, order(reserve = SYSTEM), Ext4Programs(mke2fs = standIn(MKE2FS, "for i; do last=\$i; done; echo \$last > '$note'; $REAL"))).image)
            check(differences(whole.wanted(), made.nodes).isEmpty() && made.freeBlocks >= layerLeastFree(SYSTEM))
            return Files.readString(note).trim().toLong() to made.blocks
        }
        val (some, _) = filled(1000)
        val left = (listOf(1L, 40L, 300L).map { over -> filled((1000 + 32768 - some + over).toInt()) }).onEach { println("  ordered ${it.first}, made ${it.second}") }
        check(left.first().run { first > 32768 && second == 32768L } && left.last().run { first > 32768 && second == first }) { "$left" }
    }

    // The numbers of a run of the Android build by hand: 2900 of 19556 blocks and 19 of 32 inodes used, then 19284 and 20 ordered.
    @Test fun size() {
        check(Ext4Size.fitted(Ext4Used(19556, 19556 - 2900, 32, 13), SYSTEM) == Ext4Size(19284, 20))
        check(Ext4Size.fitted(Ext4Used(300_000, 100_000, 7000, 1000), 0) == Ext4Size(200_601, 6012))
        val estimate = Ext4Size.estimate(neutralTree().map { it.bytes?.size?.toLong() ?: 0 }, 0)
        check(estimate.inodes > neutralTree().size + 11 && estimate.blocks > neutralTree().size)
        check(listOf(0L, 4096L, SYSTEM, 1L shl 30).map(::layerLeastFree) == listOf(0L, 0L, 15620L, 258922L))
    }

    // The comparison has to notice every single attribute, whoever lost it.
    @Test fun attributes(): Unit = lab.run {
        val image = pack().image
        val wanted = neutralTree().wanted()
        fun differs(place: String, vararg commands: String, files: Map<String, ByteArray> = emptyMap()) = differences(wanted, seen(edited(image, commands.toList(), files)).nodes)
            .let { check(it.size == 1 && it.single().startsWith("$place: wanted ")) { "$place $it" } }
        check(differences(wanted, seen(edited(image, emptyList())).nodes).isEmpty())
        differs("/bin/neutral-run", "set_inode_field /bin/neutral-run mode 0100755")
        differs("/bin/neutral-set", "set_inode_field /bin/neutral-set mode 0100755")
        differs("/d", "set_inode_field /d mode 0120777")
        differs("/", "set_inode_field / mode 040755")
        differs("/lost+found", "set_inode_field /lost+found uid 1")
        differs("/etc/long-link", "set_inode_field /etc/long-link uid 4464") // only the upper half is another one
        differs("/etc/long-link", "set_inode_field /etc/long-link gid 65535")
        differs("/", "set_inode_field / gid 0")
        differs("/etc", "ea_set -f other /etc security.selinux", files = mapOf("other" to "u:object_r:neutral_fild:s0\u0000".toByteArray()))
        differs("/etc", "ea_rm /etc security.selinux")
        differs("/bin/neutral-run", "ea_rm /bin/neutral-run security.capability")
        differs("/bin/neutral-run", "ea_set -f other /bin/neutral-run security.capability", files = mapOf("other" to FileCapability.encode(0x80uL)))
        differs("/etc/more", "ea_set -f other /etc/more security.capability", files = mapOf("other" to FileCapability.encode(0xc0uL)))
        differs("/etc/block", "set_inode_field /etc/block size 4095")
        differs("/etc/empty", "rm /etc/empty")
        differs("/data/more", "write other /data/more", "ea_set -f label /data/more security.selinux", files = mapOf("other" to byteArrayOf(1), "label" to "u:object_r:neutral:s0\u0000".toByteArray()))
        for (field in listOf("mtime", "ctime", "atime", "crtime", "mtime_extra", "crtime_extra")) check(seen(edited(image, listOf("set_inode_field /etc $field 7"))).foreignTimes == 1) { field }
        // The checksums of the groups go by the UUID, so another one does not get as far as the comparison.
        check(runCatching { seen(edited(image, listOf("set_super_value uuid $SEED"))) }.exceptionOrNull().let { it is Ext4Refusal && "CHECKSUM: group 0" in it.message!! })
    }

    // The one model with ext4 from the tables to the answer about its image, which is held to the facts of the model whatever the packer was told.
    @Test fun checked(): Unit = lab.run {
        val inputs = fresh().toRealPath().let { InputsLab(Here.teachingModule(it), it) }
        val facts = mapOf("uuid" to UUID, "epoch" to "$EPOCH", "word.hash_seed" to SEED, "word.reserve" to "8388608")
        val desk = inputs.desk("ext4000", recipe = { facts.forEach { (key, value) -> this.facts.removeAll { it.first == key }; this.facts += key to value } })
        inputs.stage(desk)
        val made = Ext4Packer(order(reserve = 8L shl 20), Ext4Programs()).pack(desk.destination, fresh().resolve("pack"))
        fun answer(image: Path) = PackCheck.check(inputs.sources(desk), image.toRealPath(), ImageAnswer(listOf(AnswerRow.CONTAINER.row("ext4"), AnswerRow.IMAGE.row(digest(image), Files.size(image)))), desk.destination.resolve("stage.tsv"))
        val rows = answer(made.image).rows
        check(listOf(listOf("uuid", UUID), listOf("epoch", "$EPOCH"), listOf("hash-seed", SEED), listOf("reserve", "8388608")).all { it in rows } && rows.any { it[0] == "free-blocks" && it[1].toInt() >= 2048 }) { "$rows" }
        fun other(reason: String, image: Path) = refused("BLOCKED: pack inputs: IMAGE_MODEL the image has $reason") { answer(image) }
        fun edited(command: String) = edited(made.image, listOf(command))
        other("the hash seed $UUID, and it has to be $SEED", edited("set_super_value hash_seed $UUID"))
        other("the volume system, and it has to be /", edited("set_super_value volume_name system"))
        other("the place of its mount , and it has to be /", edited("set_super_value last_mounted \"\""))
        other("the features ", edited("feature ^dir_index"))
        other("the number of blocks for the super user 1, and it has to be 0", edited("set_super_value r_blocks_count 1"))
        fun packed(order: LocalImage) = Ext4Packer(order, Ext4Programs()).pack(desk.destination, fresh().resolve("pack")).image
        other("the uuid ${UUID.replace('0', '1')}, and it has to be $UUID", packed(order(reserve = 8L shl 20, uuid = UUID.replace('0', '1'))))
        refused("BLOCKED: pack inputs: IMAGE_MODEL the image has ") { answer(packed(order(reserve = 0))) } // too few free blocks
        refused("BLOCKED: pack inputs: IMAGE_DIFFERENT 1 paths are otherwise than they have to be\n/system/etc/neutral.conf: wanted ") { answer(edited("set_inode_field /system/etc/neutral.conf uid 7")) }
        refused("BLOCKED: pack inputs: IMAGE_TIMES 1 nodes have a time of their own") { answer(edited("set_inode_field /system/etc mtime 7")) }
    }

    // What debugfs or mke2fs would take in another way than it is meant.
    @Test fun stage(): Unit = lab.run {
        val tree = neutralTree()
        refused("BLOCKED: an ext4 image has an empty lost+found") { stage(tree.filter { it.path != "lost+found" }) }
        refused("BLOCKED: an ext4 image has an empty lost+found") { stage(tree + Neutral("lost+found/sh", "0755")) }
        for (name in listOf("bin/s\"h", "bin/s'h", "bin/<8>", "bin/s h")) refused("BLOCKED: debugfs cannot be told about $name") { stage(tree + Neutral(name, "0755")) }
        // Java and the host keep such a target in another form.
        refused("BLOCKED: the target of the link etc/slash cannot be written unchanged") { stage(tree + Neutral("etc/slash", "0777", target = "/a//b")) }
    }

    // Programs that do not do what they were told.
    @Test fun programs(): Unit = lab.run {
        fun fails(reason: String, mke2fs: ToolPin = MKE2FS, debugfs: ToolPin = DEBUGFS, e2fsck: ToolPin = E2FSCK, limit: Duration = Duration.ofMinutes(1)) = refused("BLOCKED: $reason") { pack(programs = Ext4Programs(mke2fs, debugfs, e2fsck, limit)) }
        fails("debugfs did not do what it was told: debugfs: more", debugfs = standIn(DEBUGFS, "\$REAL \"\$@\"; echo 'debugfs: more'"))
        fails("debugfs did not do what it was told: it ended early", debugfs = standIn(DEBUGFS, "sed '\$d' values/commands > less; exec \$REAL -w -f less out.ext4"))
        fails("debugfs did not do what it was told: /etc/none: File not found", debugfs = standIn(DEBUGFS, "sed 's:/etc/empty uid:/etc/none uid:' values/commands > c; \$REAL -w -f c out.ext4 | sed 's:/etc/none uid:/etc/empty uid:'"))
        // One command is left out and said all the same, so only the comparison behind the packer can know.
        val less = pack(programs = Ext4Programs(debugfs = standIn(DEBUGFS, "grep -v 'neutral-set mode' values/commands > less; \$REAL -w -f less out.ext4 > /dev/null 2>&1; echo head; sed 's/^/debugfs: /' values/commands")))
        check(differences(neutralTree().wanted(), seen(less.image).nodes).single().startsWith("/bin/neutral-set: wanted f 4755 "))
        // What the clock or the host puts into an image makes two runs differ.
        fails("two runs wrote different images, ", mke2fs = standIn(MKE2FS, "SOURCE_DATE_EPOCH=\$(date +%s); sleep 1.1; $REAL"))
        // The same clock in both runs is still another time than the ordered one, which the reader sees.
        check(seen(pack(programs = Ext4Programs(mke2fs = standIn(MKE2FS, "SOURCE_DATE_EPOCH=${EPOCH - 7} $REAL"))).image).run { epoch != EPOCH || foreignTimes > 0 })
        fails("e2fsck found something", e2fsck = standIn(E2FSCK, "\$REAL \"\$@\"; echo 'Inode 12 is wrong'"))
        // Damages that the reader has no eye for. e2fsck ends with 0 after the first one, so its words count too.
        fails("e2fsck found something", debugfs = standIn(DEBUGFS, "\$REAL \"\$@\"; \$REAL -w -R 'set_super_value free_blocks_count 5' out.ext4 > /dev/null 2>&1"))
        fails("e2fsck exited 4", debugfs = standIn(DEBUGFS, "\$REAL \"\$@\"; \$REAL -w -R 'set_inode_field /etc links_count 9' out.ext4 > /dev/null 2>&1"))
        fails("mke2fs exited 3", mke2fs = standIn(MKE2FS, "exit 3"))
        fails("mke2fs did not end in PT2S", mke2fs = standIn(MKE2FS, "exec /usr/bin/sleep 30"), limit = Duration.ofSeconds(2))
        fails("debugfs has another SHA-256", debugfs = ToolPin("debugfs", "0".repeat(64), DEBUGFS.path.parent))
        fails("libext2fs.so.2 is missing or has another SHA-256", e2fsck = ToolPin("e2fsck", E2FSCK.sha, E2FSCK.path.parent, ToolPin(LIBEXT2FS.name, "0".repeat(64), LIBEXT2FS.path.parent)))
        // The budget of a model decides before the image is written.
        val bytes = Files.size(pack().image)
        check(Files.size(pack(order = order(image = arrayOf("budget" to "${bytes * 4}"))).image) == bytes)
        refused("BLOCKED: the image would have ") { pack(order = order(image = arrayOf("budget" to "${bytes - 1}"))) }
    }
}
