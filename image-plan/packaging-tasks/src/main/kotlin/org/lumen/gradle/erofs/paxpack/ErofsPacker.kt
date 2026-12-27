// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxpack

import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import org.lumen.gradle.erofs.Packed
import org.lumen.gradle.erofs.ToolFailure
import org.lumen.gradle.erofs.ToolPin
import org.lumen.gradle.erofs.localimage.LocalImage
import org.lumen.imageplan.createPrivateDirectory
import org.lumen.imageplan.digest
import org.lumen.imageplan.imageanswers.AnswerRow as Row

private const val EROFS_VERSION = "1.9"
/** In the words of the tool itself and of the packages of Ubuntu 26.04, which have the pinned bytes. */
private const val EROFS_RELEASE = "erofs-utils $EROFS_VERSION (Ubuntu 26.04: erofs-utils 1.9.1-1)"
internal val HOST_LIBRARIES: Path = Path.of("/usr/lib/x86_64-linux-gnu")
/** LZ4 1.10.0. mkfs.erofs leaves the compression of every file to it. No other library of the host is pinned, among them libc, libuuid, libselinux, libxxhash and the compressors that nothing here asks for. */
internal val LIBLZ4 = ToolPin("liblz4.so.1", "45729d07db6c43e524c2e69d0c4aef81148a66e272c4f4e0e64b787e17fe1731", HOST_LIBRARIES, release = "LZ4 1.10.0 (Ubuntu 26.04: liblz4-1 1.10.0-8)")
internal val MKFS = ToolPin("mkfs.erofs", "d770f4cf4d3579da63584972ee1ad6b8da0c008947874dc469ebb1ef6648867d", library = LIBLZ4, release = EROFS_RELEASE)
internal val FSCK = ToolPin("fsck.erofs", "8bc2596495e8d832cd94008aed4b301b1ec3fe512e430b39e608d5122a609d20", release = EROFS_RELEASE)

/** The programs of an image with EROFS. [limit] is for a slow and busy host: with four workers mkfs.erofs took between 7 and 100 seconds for 1.7 GB. */
internal class ErofsPrograms(val mkfs: ToolPin = MKFS, val fsck: ToolPin = FSCK, val limit: Duration = Duration.ofMinutes(10)) {
    val all get() = listOfNotNull(mkfs, fsck, mkfs.library)
    /** Those of this computer in the place of the pinned ones, for a checking build. */
    fun installed() = ErofsPrograms(mkfs.installed() ?: mkfs, fsck.installed() ?: fsck, limit)
}

/**
 * Packs the tar file of a stage into an EROFS image. Two runs of mkfs.erofs have to write the same bytes, and fsck.erofs has to accept them. Whether every node of the tree is in the image as it
 * has to be is asked behind this by a process that shares nothing with it, PackCheck of the planner.
 */
internal class ErofsPacker(private val order: LocalImage, private val programs: ErofsPrograms) {
    /** [moved] and [cleared] count what was changed after mkfs.erofs, see ErofsLinks.kt. */
    private class Run(val image: Path, val moved: Int, val cleared: Int)

    /** Everything lies in the new directory [work], the image too. */
    fun pack(tar: Path, work: Path): Packed {
        createPrivateDirectory(work)
        val (first, second) = listOf("a", "b").map { run(tar, createPrivateDirectory(work.resolve("run-$it"))) }
        check(Files.mismatch(first.image, second.image) == -1L) { "BLOCKED: two runs of ${programs.mkfs.name} wrote different images, ${digest(first.image)} and ${digest(second.image)}" }
        Files.delete(second.image)
        return Packed(first.image, listOf(Row.ARCHIVE.row(digest(tar)), Row.CONTAINER.row("erofs"), Row.IMAGE.row(digest(first.image), Files.size(first.image)), Row.BUDGET.row(order.budget),
            Row.LINKS_IN_OWN_BLOCK.row(first.moved), Row.CLEARED_PADDINGS.row(first.cleared, second.cleared),
            Row.MKFS_EROFS.row(EROFS_VERSION, programs.mkfs.sha), Row.FSCK_EROFS.row(EROFS_VERSION, programs.fsck.sha)) + programs.all.mapNotNull { it.other() }.map { Row.OTHER_PROGRAM.row(it) })
    }

    private fun run(tar: Path, work: Path): Run {
        programs.mkfs.run(work, programs.limit, arguments("$tar"))
        val image = work.resolve(IMAGE)
        check(Files.isRegularFile(image) && Files.size(image) in 1..order.budget) { "BLOCKED: the image has ${Files.size(image)} bytes, and at most ${order.budget} are allowed" }
        // Before the checks, so that fsck.erofs and the reader are about the image that goes out.
        val cleared = clearPadding(image)
        val moved = moveLinks(image)
        accept(work, IMAGE)
        accept(work, "--extract", IMAGE) // Reads and decodes every file without writing one.
        return Run(image, moved, cleared)
    }

    private fun arguments(tar: String) = listOfNotNull(
        "--workers=4", // else one for every processor of the host. One, four and twenty wrote the same bytes
        "-b4096", "-zlz4hc", // the format of the first kernels with EROFS
        "-C65536".takeIf { order.clusters }, // The image is about an eighth smaller. Linux reads it from 5.13 on
        "-E", "noinline_data", // file data never lies beside an inode; directories and links still do
        "-T${order.stamp.epoch}", "--all-time", // the time of every node and of the image; the default, said aloud
        "-U${order.stamp.uuid}", "--tar=f", IMAGE, tar,
    )

    /** fsck.erofs 1.9 ends with 0 after an error in the checksum of the superblock and looks at nothing else then. So an error that it prints counts like its exit code. */
    private fun accept(work: Path, vararg arguments: String) {
        val log = programs.fsck.run(work, programs.limit, arguments.toList())
        if (Files.newBufferedReader(log, Charsets.ISO_8859_1).useLines { lines -> lines.any { "<E> erofs" in it } }) throw ToolFailure("${programs.fsck.name} reported an error and exited 0", log)
    }

    private companion object { const val IMAGE = "out.erofs" }
}
