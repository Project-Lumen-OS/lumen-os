// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.SortedMap
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.lumen.gradle.erofs.localimage.ImageHost
import org.lumen.gradle.erofs.localimage.LocalImage
import org.lumen.gradle.erofs.paxext4.Ext4Programs
import org.lumen.gradle.erofs.paxpack.ErofsPrograms
import org.lumen.gradle.modelText
import org.lumen.gradle.modelsOf
import org.lumen.imageplan.FileCapability
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.Node
import org.lumen.imageplan.Payload
import org.lumen.imageplan.digest
import org.lumen.imageplan.packinputs.ImageNode

/** The rest of a test starts the pinned packers of [container]. A computer that has others leaves it out and says why. Where every test has to run (-PtestsComplete=true) that is an error. */
internal fun requirePrograms(container: String) = ImageHost.of(if (container == "ext4") Ext4Programs().all else ErofsPrograms().all).run { lacks + others }.let {
    check(it.isEmpty() || !java.lang.Boolean.getBoolean("lumen.complete")) { it.joinToString(". ") }
    assumeTrue(it.isEmpty(), it.joinToString(". "))
}

internal const val EPOCH = 946684800L
internal const val UUID = "0b7c1d2e-3f40-4a5b-8c6d-7e8f9a0b1c2d"
internal const val SEED = "5d0c9a7b-1e2f-4a3b-9c8d-7e6f5a4b3c2d"
internal const val ROOTFS = "u:object_r:neutral_root:s0"
private const val FILE = "u:object_r:neutral_file:s0"

/** One node of a neutral tree. [bytes] is there for a file, [target] for a link. */
internal class Neutral(val path: String, mode: String, uid: Int = 0, gid: Int = 0, label: String = FILE, val capability: ULong? = null, val bytes: ByteArray? = null, target: String? = null) {
    val node = Node(if (bytes != null) Payload.Regular(bytes.size.toLong(), digest(bytes)) else if (target != null) Payload.Symlink(target) else Payload.Directory, ImageAttributes(mode, uid, gid, label))
}

/** The same in the words of a stage, and of a reader of images. */
internal fun List<Neutral>.nodes(): SortedMap<String, Node> = associate { it.path to it.node }.toSortedMap()
internal fun List<Neutral>.capabilities(): Map<String, ULong> = mapNotNull { node -> node.capability?.let { node.path to it } }.toMap()
internal fun List<Neutral>.wanted(): Map<String, ImageNode> = associate { it.path to ImageNode(it.node, it.capability?.let(FileCapability::hex)) }

/** Owners, modes and labels that differ from node to node, so that a lost attribute cannot look right. */
internal fun neutralTree(): List<Neutral> = listOf(
    Neutral("", "0751", 0, 2000, ROOTFS), Neutral("lost+found", "0700", label = ROOTFS),
    Neutral("bin", "0751", 0, 2000), Neutral("bin/neutral-run", "0750", 0, 2000, "u:object_r:neutral_run_exec:s0", 0xc0uL, bytes = ByteArray(9112) { (it * 7).toByte() }),
    Neutral("bin/neutral-ping", "0755", 1000, 3003, "u:object_r:neutral_ping_exec:s0", 0x1000000400uL, bytes = "ping\n".toByteArray()),
    Neutral("bin/neutral-set", "4755", 0, 0, bytes = "set\n".toByteArray()), Neutral("bin/sh", "0755", 0, 2000, target = "neutral-run"),
    Neutral("d", "0644", label = ROOTFS, target = "/sys/kernel/debug"), Neutral("data", "0771", 1000, 1000, "u:object_r:neutral_data:s0"),
    // 59 bytes still lie in an inode of ext4, 60 need a block.
    Neutral("etc", "0755"), Neutral("etc/short-link", "0777", target = "/" + "s".repeat(58)), Neutral("etc/long-link", "0777", 70000, 2097151, target = "/" + "l".repeat(59)),
    Neutral("etc/longer-link", "0777", target = ("part/".repeat(200)).dropLast(1)),
    Neutral("etc/empty", "0600", 1000, 1001, bytes = ByteArray(0)), Neutral("etc/block", "0644", bytes = ByteArray(4096) { 1 }), Neutral("etc/more", "0444", bytes = ByteArray(4097) { 2 }),
    // Blocks of zeros, at the beginning, in the middle and at the end. mke2fs leaves them out.
    Neutral("etc/holes", "0644", bytes = ByteArray(200_000).also { it[70_000] = 3; it[70_001] = 4 }), Neutral("etc/zeros", "0644", bytes = ByteArray(50_000)),
    Neutral("etc/+,=@[x]{y}(z)!&*?|;:%~^\$HOME", "0640", bytes = "signs\n".toByteArray()), Neutral("etc/-f", "0644", bytes = "option\n".toByteArray()),
    Neutral("etc/" + "n".repeat(255), "0644", bytes = "long name\n".toByteArray()), Neutral("etc/label", "0644", label = "u:object_r:" + "neutral_".repeat(20) + "file:s0", bytes = byteArrayOf(10)),
    Neutral("many", "0755"),
) + (1..400).map { Neutral("many/a-neutral-name-of-a-file-that-is-long-enough-for-several-blocks-$it", "0644", it, 0, bytes = "$it\n".toByteArray()) } +
    (1..70).map { Neutral("many/dir-$it", "0755", 0, it) }

/** What the tests of both packers share: private places, orders for a neutral model and programs that do something else than the pinned ones. */
internal open class PackerLab(protected val scratch: Path) {
    private var serial = 0

    fun fresh(): Path = Files.createDirectory(scratch.resolve("run${serial++}"), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))

    /** The order for an image of a neutral model, whose model.toml says [image] about it. */
    protected fun ordered(container: String, vararg image: Pair<String, String>): LocalImage =
        LocalImage.of(modelsOf(mapOf("g0001" to modelText("g0001", mapOf("image_fs" to container), mapOf("epoch" to "$EPOCH") + image)))["g0001"], "0.0.0", "202612170949", "a".repeat(64))

    /** The beginning of the message: a refusal for anything else is not the one under test. What a program has said stands behind it. */
    fun refused(reason: String, block: () -> Any?) {
        val error = runCatching(block).exceptionOrNull() ?: error("accepted, expected '$reason'")
        check((error is IllegalArgumentException || error is IllegalStateException) && error.message.orEmpty().startsWith(reason)) { "expected '$reason', got $error" }
        println("  REFUSED ${error.message!!.take(180)}")
    }

    /** A program of the name of [pin] that does [body] in the directory of the run. The real one is in REAL. */
    fun standIn(pin: ToolPin, body: String): ToolPin {
        val directory = fresh().toRealPath()
        val file = Files.writeString(directory.resolve(pin.name), "#!/bin/sh\nREAL=${pin.path}\n$body\n")
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwx------"))
        return ToolPin(pin.name, digest(file), directory, pin.library)
    }
}
