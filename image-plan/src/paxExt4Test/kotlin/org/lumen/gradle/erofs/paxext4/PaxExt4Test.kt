// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxext4

import org.lumen.gradle.erofs.ToolPin
import org.lumen.gradle.erofs.localimage.imageHost
import org.lumen.imageplan.packchain.PackChainTables
import org.lumen.tracks.gateproof.GateReceipt
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

// The writer of ext4 images. Neutral trees only, no firmware and no approval. The pinned programs run wherever they can show a
// fault. A stand-in replaces one of them only for a fault that it never has by itself.

private val cases: Map<String, Ext4Lab.() -> Unit> = linkedMapOf(
    // Every kind of node and every attribute comes back, and the same archive gives the same bytes at any time.
    "sound" to {
        val tree = neutralTree()
        val one = write(tree)
        check(one.nodes == tree.size && one.files == tree.count { it.bytes != null } && one.capabilities == 2)
        Thread.sleep(1100) // another second of the host clock
        val two = write(tree)
        check(one.sha256 == two.sha256 && one.report == two.report) { "another run, another image" }
        val fields = one.report.lines().filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
        check(fields["equalRuns"] == "2" && fields["equalNodes"] == "${tree.size}" && "standIn" !in one.report)
        // The room that was asked for, and hardly more.
        check(fields.getValue("freeBlocks").toLong() in 256L..290L) { "${fields["freeBlocks"]} free blocks" }
        println("  image ${one.sha256} blocks=${fields["blocks"]} free=${fields["freeBlocks"]} inodes=${fields["inodes"]}")
        // Each value of the order reaches the image.
        val others = listOf(order.copy(epochSeconds = EPOCH + 1), order.copy(uuid = SEED, hashSeed = UUID), order.copy(reserve = 2L shl 20)).map { write(tree, it).sha256 }
        check((others + one.sha256).toSet().size == 4) { "a value of the order is lost" }
    },
    "small" to {
        val root = listOf(Neutral("", "0755", label = ROOTFS), Neutral(LOST, "0700", label = ROOTFS))
        check(write(root).run { nodes == 2 && files == 0 && capabilities == 0 })
        check(write(root, order.copy(reserve = 0)).nodes == 2)
        // Without a reserve there is still room for the tables of the second pass.
        check(write(neutralTree(), order.copy(reserve = 0)).nodes == neutralTree().size)
    },
    // Larger than one group of blocks, with the copies of the superblock between the files.
    "groups" to {
        val big = (1..3).map { n -> Neutral("big-$n", "0644", bytes = ByteArray(60_000_000) { ((it ushr 12) * n + it).toByte() }) }
        val written = write((neutralTree() + big).sortedBy { it.path }, order.copy(reserve = Ext4Order.SYSTEM_RESERVE))
        check("blocks=" + Files.size(written.image) / 4096 in written.report && Files.size(written.image) / 4096 > 32768)
    },
    // Sizes around the end of a group: the last one is left out while it is too small, and every node is there all the same.
    "last-group" to {
        val tree = neutralTree()
        fun filled(blocks: Int) = write((tree + Neutral("filler", "0644", bytes = ByteArray(blocks * 4096) { ((it ushr 12) + it).toByte() })).sortedBy { it.path }, order.copy(reserve = Ext4Order.SYSTEM_RESERVE)).report.lines()
            .associate { it.substringBefore('=') to it.substringAfter('=') }.let { it.getValue("arguments").substringAfterLast(' ').toLong() to it.getValue("blocks").toLong() }
        val (some, _) = filled(1000)
        val left = (listOf(1L, 40L, 300L).map { over -> filled((1000 + 32768 - some + over).toInt()) }).onEach { println("  ordered ${it.first}, made ${it.second}") }
        check(left.first().run { first > 32768 && second == 32768L } && left.last().run { first > 32768 && second == first }) { "$left" }
    },
    // 64 MiB are the free room of the Android build. The reserve of a model can be another one.
    "reserve" to {
        check(Ext4Order.SYSTEM_RESERVE == 67108864L && Ext4Order.SYSTEM_RESERVE == 67108864L)
        check(listOf(0L, 4096L, 67108864L, 1L shl 30).map(Ext4Order::leastFree) == listOf(0L, 0L, 15620L, 258922L))
    },
    // The numbers of a run of the Android build by hand: 2900 of 19556 blocks and 19 of 32 inodes used, then 19284 and 20 ordered.
    "size" to {
        check(Ext4Size.fitted(Ext4Used(19556, 19556 - 2900, 32, 13), Ext4Order.SYSTEM_RESERVE) == Ext4Size(19284, 20))
        check(Ext4Size.fitted(Ext4Used(300_000, 100_000, 7000, 1000), 0) == Ext4Size(200_601, 6012))
        val estimate = Ext4Size.estimate(neutralTree().map { it.item.copy(size = it.bytes?.size?.toLong() ?: 0) }, 0)
        check(estimate.inodes > neutralTree().size + 11 && estimate.blocks > neutralTree().size)
    },
    // The reference values are from uuid5 of Python, and the Android build wrote its base with the same rule.
    "names" to {
        check(Ext4Order.ofFingerprint("neutral/neutral/neutral:1/A/1:user/none") == ("45d66fc1-6527-5d60-9943-e35781df6110" to "1a2cc392-a2a2-5f63-afdf-06a2c967f81a")) { "${Ext4Order.ofFingerprint("neutral/neutral/neutral:1/A/1:user/none")}" }
        // The property file of the old Play 6 recipe has no fingerprint. An empty one is still a mistake.
        check(Ext4Order.ofFingerprint(null) == ("d392d8bb-6c67-58f7-b0b2-091ad46c5bc2" to "baea5dae-7c08-5576-9e9b-a8d3c3d94800"))
        refused("Invalid fingerprint") { Ext4Order.ofFingerprint("") }
        refused("Invalid fingerprint") { Ext4Order.ofFingerprint("a b") }
        refused("Invalid fixed ext4 time in seconds") { order.copy(epochSeconds = 0) }
        refused("Invalid fixed ext4 time in seconds") { order.copy(epochSeconds = 1L shl 31) }
        refused("Expected canonical lowercase UUID") { order.copy(uuid = UUID.uppercase()) }
        refused("Expected canonical lowercase UUID") { order.copy(hashSeed = "") }
        refused("One UUID for the image and for its hashes") { order.copy(hashSeed = UUID) }
        refused("Invalid reserve of 1 bytes") { order.copy(reserve = 1) }
        refused("Invalid reserve of -4096 bytes") { order.copy(reserve = -4096) }
    },
    // The reader has to notice every single attribute, whoever lost it.
    "attributes" to {
        val tree = neutralTree()
        val image = write(tree).image
        val items = tree.map { node -> node.item.copy(size = node.bytes?.size?.toLong() ?: 0) }
        val bytes = Files.size(image)
        seen(image, emptyList()).run { requireOrder(order, bytes); check(requireNodes(items) == tree.count { it.bytes != null }) }
        fun differs(place: String, what: String, vararg commands: String, files: Map<String, ByteArray> = emptyMap()) =
            refused("The separate reader found 1 different nodes, the first is ${place.removePrefix("/").ifEmpty { "." }} in [$what]") { seen(image, commands.toList(), files).requireNodes(items) }
        differs("/bin/neutral-run", "mode", "set_inode_field /bin/neutral-run mode 0100755")
        differs("/bin/neutral-set", "mode", "set_inode_field /bin/neutral-set mode 0100755")
        differs("/d", "mode", "set_inode_field /d mode 0120777")
        differs("/", "mode", "set_inode_field / mode 040755")
        differs("/lost+found", "owner", "set_inode_field /lost+found uid 1")
        differs("/etc/long-link", "owner", "set_inode_field /etc/long-link uid 4464") // only the upper half is another one
        differs("/etc/long-link", "group", "set_inode_field /etc/long-link gid 65535")
        differs("/", "group", "set_inode_field / gid 0")
        differs("/etc", "label", "ea_set -f other /etc security.selinux", files = mapOf("other" to ext4Label("u:object_r:neutral_fild:s0")))
        differs("/etc", "label", "ea_rm /etc security.selinux")
        differs("/bin/neutral-run", "capability", "ea_rm /bin/neutral-run security.capability")
        differs("/bin/neutral-run", "capability", "ea_set -f other /bin/neutral-run security.capability", files = mapOf("other" to ext4Capability(0x80uL)))
        differs("/etc/more", "capability", "ea_set -f other /etc/more security.capability", files = mapOf("other" to ext4Capability(0xc0uL)))
        differs("/etc/block", "size, content", "set_inode_field /etc/block size 4095")
        fun other(reason: String, vararg commands: String, files: Map<String, ByteArray> = emptyMap(), epoch: Long = EPOCH) =
            refused(reason) { seen(image, commands.toList(), files, epoch).run { requireOrder(order, bytes); requireNodes(items) } }
        other("The separate reader misses 1 nodes and found 0 others, the first is etc/empty", "rm /etc/empty")
        other("The separate reader misses 0 nodes and found 1 others, the first is data/more", "write other /data/more", files = mapOf("other" to byteArrayOf(1)))
        for (field in listOf("mtime", "ctime", "atime", "crtime", "mtime_extra", "crtime_extra")) other("The separate reader found foreign-times [1], not [0]", "set_inode_field /etc $field 7")
        other("The separate reader found hash-seed [$UUID], not [$SEED]", "set_super_value hash_seed $UUID")
        other("The separate reader found volume [system], not [/]", "set_super_value volume_name system")
        other("The separate reader found mounted [-], not [/]", "set_super_value last_mounted \"\"")
        // The checksums of the groups go by the UUID, so another one does not get as far as the comparison.
        refusedAs({ "CHECKSUM: group 0" in it }, "group 0") { seen(image, listOf("set_super_value uuid $SEED")) }
        refused("The separate reader found filesystem [ext4, $UUID, $bytes], not [ext4, ${UUID.replace('0', '1')}, $bytes]") { seen(image, emptyList()).requireOrder(order.copy(uuid = UUID.replace('0', '1')), bytes) }
        refused("The separate reader found filesystem [ext4, $UUID, $bytes], not [ext4, $UUID, ${bytes + 4096}]") { seen(image, emptyList()).requireOrder(order, bytes + 4096) }
        refusedAs({ it.startsWith("The separate reader found") && it.endsWith("are the reserve") }, "reserve") { seen(image, emptyList()).requireOrder(order.copy(reserve = 8L shl 20), bytes) }
    },
    // The table of the reader is accepted whole or not at all.
    "table" to {
        val good = "ext4-seen\t1\nhash-seed\ta\nvolume\t/\nmounted\t/\nepoch\t1\nforeign-times\t0\nfeatures\ta\tb\tc\ninodes\t1\t1\t256\nblocks\t1\t1\t0\next4-census\t1\norigin\tREAD\n" +
            "image\t${"0".repeat(64)}\t4096\nfilesystem\text4\tu\t4096\nnode\t.\tdirectory\t0755\t0\t0\tl\tnone\t2\t-\t-\t-\nend\t1\n"
        Ext4Read.of(good)
        for ((what, bad) in listOf("beginning and end" to good.dropLast(1), "beginning and end" to good.replace("end\t1", "end\t2"), "beginning and end" to good.replace("seen\t1", "seen\t2"),
            "volume" to good.replace("volume\t/", "volume"), "image digest" to good.replace("image\t0", "image\tx"), "counts" to good.replace("blocks\t1\t1", "blocks\t1\tx"),
            "node" to good.replace("node\t.", "node\t.\t."), "list of paths" to good.replace("end\t1", "node\t.\tdirectory\t0755\t0\t0\tl\tnone\t2\t-\t-\t-\nend\t2"))) {
            check(bad != good)
            refused("The table of the separate reader has no valid $what") { Ext4Read.of(bad) }
        }
    },
    "archive" to {
        val tree = neutralTree()
        val sound = neutralArchive(tree)
        refused("Not the archive that was handed over") {
            val stage = org.lumen.gradle.erofs.Scratch(fresh())
            Ext4Writer(order, Ext4Programs(), classes).write(stage, Files.write(stage.dir.resolve("in.tar"), sound), digest(ByteArray(0)), tree.map { it.item })
        }
        fun damaged(reason: String, archive: ByteArray, items: List<Ext4Item> = tree.map { it.item }) = refused(reason) { write(tree, archive = archive, items = items) }
        damaged("The archive has another content than its documents: /etc/block", neutralArchive(tree) { node, bytes -> if (node.path == "etc/block") bytes.also { it[1600] = 9 } else bytes })
        damaged("The archive has another kind of node than its documents: /etc/empty", neutralArchive(tree) { node, bytes -> if (node.path == "etc/empty") bytes.also { it[1024 + 156] = '2'.code.toByte() } else bytes })
        damaged("The archive has no length for /etc/empty", neutralArchive(tree) { node, bytes -> if (node.path == "etc/empty") bytes.also { it[1024 + 130] = 'x'.code.toByte() } else bytes })
        damaged("The archive ends early", sound.copyOf(512 * 3))
        damaged("The archive goes on after its documents", sound, tree.map { it.item }.dropLast(1))
        // Java and the host keep such a target in another form.
        val slash = (tree + Neutral("etc/slash", "0777", target = "/a//b")).sortedBy { it.path }
        refused("Link target cannot be staged unchanged: etc/slash") { write(slash) }
    },
    "documents" to {
        fun items(change: (String) -> String = { it }, declare: (String) -> String = { it }): List<Ext4Item> {
            val directory = fresh()
            val inventory = Files.writeString(directory.resolve("inventory.tsv"), change("paxstream-inventory\t3\ncapability\tbin/run\t0xc0\nnode\t.\tdirectory\t0x0\t-\nnode\tbin\tdirectory\t0x0\t-\n" +
                "node\tbin/run\tregular\t0xc0\t${"a".repeat(64)}\nnode\tbin/sh\tsymlink\t0x0\t->run\nnode\tlost+found\tdirectory\t0x0\t-\nend\t6\n"))
            val declarations = Files.writeString(directory.resolve("declarations.tsv"), declare("entry\t.\t0755\t0\t0\t$ROOTFS\nentry\tbin\t0751\t0\t2000\t$FILE\nentry\tbin/run\t0750\t0\t2000\t$FILE\n" +
                "entry\tbin/sh\t0777\t0\t2000\t$FILE\nentry\tlost+found\t0700\t0\t0\t$ROOTFS\nend\t5\n"))
            return ext4Items(inventory, declarations)
        }
        check(items().map { "${it.place} ${it.type} ${it.mode} ${it.gid} ${it.capability} ${it.target}" } ==
            listOf("/ D 0755 0 0 null", "/bin D 0751 2000 0 null", "/bin/run F 0750 2000 192 null", "/bin/sh L 0777 2000 0 run", "/lost+found D 0700 0 0 null"))
        refused("mke2fs always makes lost+found, and the documents do not name it") { items({ it.replace("lost+found", "found") }, { it.replace("lost+found", "found") }) }
        refused("mke2fs puts nothing into lost+found") { items({ it.replace("bin/sh", "lost+found/sh") }, { it.replace("bin/sh", "lost+found/sh") }) }
        refused("Documents list different nodes") { items({ it.replace("node\tbin/sh", "node\tbin/ash") }) }
        refused("Documents list different nodes") { items({ it.replace("node\tbin/sh\tsymlink\t0x0\t->run\n", "") }) }
        refused("The root is not the first node") { items({ it.replace("node\t.\tdirectory\t0x0\t-\n", "") }, { it.replace("entry\t.\t0755\t0\t0\t$ROOTFS\n", "") }) }
        refused("Kind outside the proven case") { items({ it.replace("symlink", "socket") }) }
        for (name in listOf("bin/s\"h", "bin/s'h", "bin/<8>", "bin/s h")) refused("Name outside the proven case: $name") { items({ it.replace("bin/sh", name) }, { it.replace("bin/sh", name) }) }
    },
    // Programs that do not do what they were told.
    "programs" to {
        val tree = neutralTree()
        fun with(mke2fs: ToolPin = MKE2FS, debugfs: ToolPin = DEBUGFS, e2fsck: ToolPin = E2FSCK, limit: Duration = Duration.ofSeconds(60)) = Ext4Programs(mke2fs, debugfs, e2fsck, limit)
        fun fails(reason: String, programs: Ext4Programs) = refused(reason) { write(tree, programs = programs) }
        // One command is left out and said all the same, so only the separate reader can know.
        fails("The separate reader found 1 different nodes, the first is bin/neutral-set in [mode]",
            with(debugfs = standIn(DEBUGFS, "grep -v 'neutral-set mode' commands > less; \$REAL -w -f less out.ext4 > /dev/null 2>&1; echo '$DEBUGFS_HEAD'; sed 's/^/debugfs: /' commands")))
        fails("debugfs did not do what it was told: debugfs: more", with(debugfs = standIn(DEBUGFS, "\$REAL \"\$@\"; echo 'debugfs: more'")))
        fails("debugfs did not do what it was told: it ended early", with(debugfs = standIn(DEBUGFS, "sed -i '\$d' commands; exec \$REAL \"\$@\"")))
        refusedAs({ it.startsWith("debugfs did not do what it was told: /etc/none: File not found") }, "/etc/none") { write(tree, programs = with(debugfs = standIn(DEBUGFS, "sed 's:/etc/empty uid:/etc/none uid:' commands > c; \$REAL -w -f c out.ext4 | sed 's:/etc/none uid:/etc/empty uid:'"))) }
        // What the clock or the host puts into an image makes two runs differ.
        refusedAs({ it.startsWith("Two runs wrote different images: ") }, "two images") { write(tree, programs = with(mke2fs = standIn(MKE2FS, "SOURCE_DATE_EPOCH=\$(date +%s); sleep 1.1; exec \$REAL \"\$@\""))) }
        // The same clock in both runs is still another time than the ordered one.
        fails("The separate reader found epoch [${EPOCH - 7}], not [$EPOCH]", with(mke2fs = standIn(MKE2FS, "SOURCE_DATE_EPOCH=${EPOCH - 7} exec \$REAL \"\$@\"")))
        fails("e2fsck must not change image bytes", with(e2fsck = standIn(E2FSCK, "for i in \"\$@\"; do image=\$i; done; \$REAL \"\$@\" && printf x | dd of=\$image bs=1 seek=100 conv=notrunc 2>/dev/null")))
        fails("e2fsck found something: Inode 12 is wrong", with(e2fsck = standIn(E2FSCK, "\$REAL \"\$@\"; echo 'Inode 12 is wrong'")))
        // Damages that the reader has no eye for. e2fsck ends with 0 after the first one, so its words count too.
        refusedAs({ it.startsWith("e2fsck found something: Free blocks count wrong (5, counted=") }, "Free blocks count wrong") {
            write(tree, programs = with(debugfs = standIn(DEBUGFS, "\$REAL \"\$@\"; \$REAL -w -R 'set_super_value free_blocks_count 5' out.ext4 > /dev/null 2>&1")))
        }
        fails("e2fsck exited 4", with(debugfs = standIn(DEBUGFS, "\$REAL \"\$@\"; \$REAL -w -R 'set_inode_field /etc links_count 9' out.ext4 > /dev/null 2>&1")))
        fails("mke2fs exited 3", with(mke2fs = standIn(MKE2FS, "exit 3")))
        fails("Timed out: mke2fs", with(mke2fs = standIn(MKE2FS, "exec /usr/bin/sleep 30"), limit = Duration.ofSeconds(3)))
        fails("Version mismatch for e2fsck", with(e2fsck = standIn(E2FSCK, "exit 0", "echo 'e2fsck 1.47.3 (1-Jan-2025)'; exit 0")))
        fails("Library version mismatch for e2fsck", with(e2fsck = standIn(E2FSCK, "exit 0", "printf 'e2fsck 1.47.2 (1-Jan-2025)\\n\\tUsing EXT2FS Library version 1.47.1, 1-Jan-2025\\n'; exit 0")))
        fails("Library version mismatch for mke2fs", with(mke2fs = standIn(MKE2FS, "exit 0", "echo 'mke2fs 1.47.2 (1-Jan-2025)'; exit 0")))
        fails("Library SHA-256 mismatch for libext2fs.so.2", Ext4Programs(limit = Duration.ofSeconds(60), library = ToolPin(LIBEXT2FS.name, LIBEXT2FS.sha, LIBEXT2FS.path.parent, "0".repeat(64))))
        fails("Executable SHA-256 mismatch for debugfs", with(debugfs = ToolPin("debugfs", DEBUGFS.sha, DEBUGFS.path.parent, "0".repeat(64))))
        fails("Executable SHA-256 mismatch for mke2fs", with(mke2fs = ToolPin("mke2fs", MKE2FS.sha, standIn(MKE2FS, "exit 0").path.parent)))
        // A stand-in that does its work says in the report that it was there.
        val honest = write(tree, programs = with(e2fsck = standIn(E2FSCK, "exec \$REAL \"\$@\"")))
        check(honest.report.lines().count { it.startsWith("standIn.e2fsckSha256=") } == 1 && honest.sha256 == write(tree).sha256)
    },
    "task" to { Ext4TaskChecks(this, PackChainTables(registry)).all() },
    // The two pairs of the only model with ext4, on neutral files.
    "chain" to { Ext4ChainChecks(this, PackChainTables(registry)).containers() },
    // Another program of the Android build that a model with ext4 needs. It has nothing to do with the image itself.
    "compiler" to { CompilerChecks(this).all() },
    "answers" to { Ext4ChainChecks(this, PackChainTables(registry)).answers() },
)

internal lateinit var registry: Path

/** Arguments: registry.toml, an empty scratch directory, all or a list of cases. */
fun main(args: Array<String>) {
    require(args.size == 3) { "registry, scratch directory and selection required" }
    imageHost("ext4").run { lacks + others }.let { require(it.isEmpty()) { "BLOCKED: this suite starts programs of the host. ${it.joinToString(". ")}" } }
    registry = Path.of(args[0])
    val names = if (args[2] == "all") cases.keys else args[2].split(',').toSet()
    require(names.isNotEmpty() && names.all(cases::containsKey)) { "unknown selection" }
    val lab = Ext4Lab(Path.of(args[1]).toRealPath())
    val passed = mutableListOf<String>()
    for (name in names) {
        println("RUN $name")
        cases.getValue(name)(lab)
        passed += name
    }
    println("PAXEXT4 ${names.size}/${cases.size} refusals=${lab.refusals} neutral trees, no firmware")
    GateReceipt.asked()?.write(cases.keys, passed)
}
