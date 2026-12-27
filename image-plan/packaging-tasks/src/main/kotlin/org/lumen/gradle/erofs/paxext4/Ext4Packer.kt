// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxext4

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.time.Duration
import org.lumen.gradle.erofs.Packed
import org.lumen.gradle.erofs.ToolFailure
import org.lumen.gradle.erofs.ToolPin
import org.lumen.gradle.erofs.localimage.LocalImage
import org.lumen.gradle.erofs.paxpack.HOST_LIBRARIES
import org.lumen.imageplan.createPrivateDirectory
import org.lumen.imageplan.digest
import org.lumen.imageplan.imageanswers.AnswerRow as Row
import org.lumen.imageplan.systemlayer.LAYER_LEAST_GROUP

private val SBIN: Path = Path.of("/usr/sbin")
/** The one version of all three programs. It is what exactly these bytes print for -V. */
internal const val E2FS_VERSION = "1.47.2"
private const val E2FS_RELEASE = "e2fsprogs $E2FS_VERSION (Ubuntu 26.04: e2fsprogs 1.47.2-3ubuntu4)"
/** All three programs are thin: this library lays out the image and changes it. The other libraries of the host are not pinned: libc, libblkid, libuuid, libe2p, libcom_err and libss. */
internal val LIBEXT2FS = ToolPin("libext2fs.so.2", "2207429cf209fa895c8cd604a2737862b61442e290f0b2a451f25c42e8c6a070", HOST_LIBRARIES, release = "e2fsprogs $E2FS_VERSION (Ubuntu 26.04: libext2fs2t64 1.47.2-3ubuntu4)")
internal val MKE2FS = ToolPin("mke2fs", "e42e49656dfc308efeed86f9bfad7746fc22ad1d4a3b0d508b5dba7a4b9a904f", SBIN, LIBEXT2FS, E2FS_RELEASE)
internal val DEBUGFS = ToolPin("debugfs", "864e1d7b445e7b5bfc831da78330dbcafc590fa82b89ea9de60b7527f989954f", SBIN, LIBEXT2FS, E2FS_RELEASE)
internal val E2FSCK = ToolPin("e2fsck", "2e51f521c676729920eaba694933d9d4048645f1a5789556fd0027e62d11ecc8", SBIN, LIBEXT2FS, E2FS_RELEASE)

/** The programs of an image with ext4. */
internal class Ext4Programs(val mke2fs: ToolPin = MKE2FS, val debugfs: ToolPin = DEBUGFS, val e2fsck: ToolPin = E2FSCK, val limit: Duration = Duration.ofMinutes(10)) {
    val all get() = listOfNotNull(mke2fs, debugfs, e2fsck, mke2fs.library)
    /** Those of this computer in the place of the pinned ones, for a checking build. */
    fun installed() = Ext4Programs(mke2fs.installed() ?: mke2fs, debugfs.installed() ?: debugfs, e2fsck.installed() ?: e2fsck, limit)
}

/**
 * Packs the directory of a stage into an ext4 image, for a kernel that reads no EROFS, without root and without a mount:
 *
 * 1. mke2fs -d makes an image that is large enough
 * 2. debugfs sets owner, mode, label and capability of every node, and the superblock says how much is used by now
 * 3. both of them again, for an image of exactly that size and the reserve
 * 4. e2fsck reads the image and changes nothing
 *
 * All of it happens twice and has to write the same bytes. Whether every node of the tree is in the image as it has to be is asked behind this by a process that shares nothing with it, PackCheck of
 * the planner. The result is a file system alone. The Android build put a hash tree and a signed footer behind it.
 */
internal class Ext4Packer(private val order: LocalImage, private val programs: Ext4Programs) {
    private val hashSeed = checkNotNull(order.stamp.hashSeed)

    /** Everything lies in the new directory [work], the image too. [stage] has the tree and what debugfs is told about it, see Ext4Stage of the planner. */
    fun pack(stage: Path, work: Path): Packed {
        createPrivateDirectory(work)
        val configuration = Files.writeString(work.resolve("mke2fs.conf"), CONFIGURATION)
        // The configuration of this package in the place of the one of the host, and the fixed time of the build for everything that would otherwise take the clock.
        val variables = mapOf("MKE2FS_CONFIG" to "$configuration", "SOURCE_DATE_EPOCH" to "${order.stamp.epoch}", "MKE2FS_SKIP_PROGRESS" to "1")
        val (first, second) = listOf("a", "b").map { run(stage, createPrivateDirectory(work.resolve("run-$it")), variables) }
        check(Files.mismatch(first, second) == -1L) { "BLOCKED: two runs wrote different images, ${digest(first)} and ${digest(second)}" }
        Files.delete(second)
        return Packed(first, listOf(Row.CONTAINER.row("ext4"), Row.IMAGE.row(digest(first), Files.size(first)), Row.BUDGET.row(order.budget)) +
            programs.all.map { checkNotNull(Row.of(it.name)).row(E2FS_VERSION, it.sha) } + programs.all.mapNotNull { it.other() }.map { Row.OTHER_PROGRAM.row(it) })
    }

    private fun run(stage: Path, work: Path, variables: Map<String, String>): Path {
        val image = work.resolve(IMAGE)
        val tree = stage.resolve("tree")
        // The commands name the files with the values of the labels and capabilities below this directory.
        val commands = Files.readAllLines(Files.createSymbolicLink(work.resolve("values"), stage.resolve("values")).resolve("commands"))
        fun run(program: ToolPin, vararg arguments: String) = program.run(work, programs.limit, arguments.toList(), variables)
        fun make(size: Ext4Size) {
            require(size.blocks <= order.budget / BLOCK) { "BLOCKED: the image would have ${size.blocks} blocks, and at most ${order.budget / BLOCK} are allowed" }
            run(programs.mke2fs, *arguments(tree, size))
            requireEdited(run(programs.debugfs, "-w", "-f", "values/commands", IMAGE), commands)
        }

        val lengths = Files.walk(tree).use { all -> all.map { if (Files.isRegularFile(it, NOFOLLOW_LINKS)) Files.size(it) else 0 }.toList() }
        make(Ext4Size.estimate(lengths, order.reserve))
        val size = Ext4Size.fitted(Ext4Used.of(image), order.reserve) // an attribute that does not fit into its inode has taken a block
        Files.delete(image)
        make(size)
        // mke2fs leaves the last group out if it would have hardly more than its own tables. So did the one of the Android build.
        check(Files.size(image).let { it % BLOCK == 0L && it / BLOCK in size.blocks - LAYER_LEAST_GROUP..size.blocks }) { "BLOCKED: the image has another size than ordered" }
        requireClean(run(programs.e2fsck, "-f", "-n", IMAGE))
        return image
    }

    /** The command of the Android build, with every value that it leaves to a default said aloud. */
    private fun arguments(tree: Path, size: Ext4Size) = arrayOf(
        "-q", "-t", "ext4", "-b", "$BLOCK", "-I", "256", "-m", "0", "-N", "${size.inodes}",
        "-O", "^has_journal,^resize_inode,^metadata_csum,^64bit,^flex_bg", // no newer feature of the host tool, the kernels are old
        "-L", "/", "-M", "/", // volume name and last place of the mount: a system image is the root of the device
        "-U", order.stamp.uuid, "-E", "hash_seed=$hashSeed,root_owner=0:0,lazy_itable_init=0,nodiscard",
        "-d", "$tree", IMAGE, "${size.blocks}",
    )

    /** debugfs ends with 0 whatever its commands came to. It says its version and then every command again, and anything between them is a complaint. */
    private fun requireEdited(log: Path, commands: List<String>) {
        val said = Files.readAllLines(log, Charsets.ISO_8859_1).drop(1)
        val wanted = commands.map { "debugfs: $it" }
        if (said != wanted) throw ToolFailure("debugfs did not do what it was told: ${(said.zip(wanted).firstOrNull { (one, two) -> one != two }?.first ?: said.getOrNull(wanted.size))?.take(200) ?: "it ended early"}", log)
    }

    /** Exit 0 alone also stands for an image that is only marked as clean, but -f reads all of it. Its version, five passes and one line are all that it may say. */
    private fun requireClean(log: Path) {
        val said = Files.readAllLines(log, Charsets.ISO_8859_1).filter { it.isNotBlank() }
        val clean = said.size == PASSES + 2 && (1..PASSES).all { said[it].startsWith("Pass $it: ") } && SUMMARY.matches(said.last())
        if (!clean) throw ToolFailure("e2fsck found something", log)
    }

    private companion object {
        const val IMAGE = "out.ext4"
        const val PASSES = 5
        val SUMMARY = Regex("/: [0-9]+/[0-9]+ files \\([0-9.]+% non-contiguous\\), [0-9]+/[0-9]+ blocks")

        /** In the words of the mke2fs.conf that lies in mkuserimg_mke2fs of the Android build, reduced to what an ext4 image takes from it. */
        val CONFIGURATION = """
            |[defaults]
            |    base_features = sparse_super,large_file,filetype,dir_index,ext_attr
            |    default_mntopts = acl,user_xattr
            |    enable_periodic_fsck = 0
            |    blocksize = 4096
            |    inode_size = 256
            |    inode_ratio = 16384
            |    reserved_ratio = 0
            |
            |[fs_types]
            |    ext4 = {
            |        features = extent,huge_file,dir_nlink,extra_isize,uninit_bg
            |        inode_size = 256
            |    }
            |    small = {
            |    }
            |""".trimMargin()
    }
}
