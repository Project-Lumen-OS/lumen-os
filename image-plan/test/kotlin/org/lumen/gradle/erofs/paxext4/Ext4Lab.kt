// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxext4

import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import org.lumen.gradle.erofs.Scratch
import org.lumen.gradle.erofs.ToolPin

internal const val EPOCH = 946684800L
internal const val UUID = "0b7c1d2e-3f40-4a5b-8c6d-7e8f9a0b1c2d"
internal const val SEED = "5d0c9a7b-1e2f-4a3b-9c8d-7e6f5a4b3c2d"
internal const val ROOTFS = "u:object_r:neutral_root:s0"
internal const val FILE = "u:object_r:neutral_file:s0"

internal fun digest(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

/** One node of a neutral tree. [bytes] is there for a file, [target] for a link. */
internal class Neutral(val path: String, val mode: String, val uid: Long = 0, val gid: Long = 0, val label: String = FILE, val capability: ULong = 0uL,
                       val bytes: ByteArray? = null, val target: String? = null) {
    val item get() = Ext4Item(path, if (bytes != null) 'F' else if (target != null) 'L' else 'D', mode, uid, gid, label, capability, bytes?.let(::digest), target)
}

/** Owners, modes and labels that differ from node to node, so that a lost attribute cannot look right. */
internal fun neutralTree(): List<Neutral> = (listOf(
    Neutral("", "0751", 0, 2000, ROOTFS), Neutral(LOST, "0700", label = ROOTFS),
    Neutral("bin", "0751", 0, 2000), Neutral("bin/neutral-run", "0750", 0, 2000, "u:object_r:neutral_run_exec:s0", 0xc0uL, bytes = ByteArray(9112) { (it * 7).toByte() }),
    Neutral("bin/neutral-ping", "0755", 1000, 3003, "u:object_r:neutral_ping_exec:s0:c512,c768", 0x1000000400uL, bytes = "ping\n".toByteArray()),
    Neutral("bin/neutral-set", "4755", 0, 0, bytes = "set\n".toByteArray()), Neutral("bin/sh", "0755", 0, 2000, target = "neutral-run"),
    Neutral("d", "0644", label = ROOTFS, target = "/sys/kernel/debug"), Neutral("data", "0771", 1000, 1000, "u:object_r:neutral_data:s0"),
    // 59 bytes still lie in the inode, 60 need a block.
    Neutral("etc", "0755"), Neutral("etc/short-link", "0777", target = "/" + "s".repeat(58)), Neutral("etc/long-link", "0777", 70000, 2097151, target = "/" + "l".repeat(59)),
    Neutral("etc/longer-link", "0777", target = ("part/".repeat(200)).dropLast(1)),
    Neutral("etc/empty", "0600", 1000, 1001, bytes = ByteArray(0)), Neutral("etc/block", "0644", bytes = ByteArray(4096) { 1 }), Neutral("etc/more", "0444", bytes = ByteArray(4097) { 2 }),
    // Blocks of zeros, at the beginning, in the middle and at the end. mke2fs leaves them out.
    Neutral("etc/holes", "0644", bytes = ByteArray(200_000).also { it[70_000] = 3; it[70_001] = 4 }), Neutral("etc/zeros", "0644", bytes = ByteArray(50_000)),
    Neutral("etc/+,=@[x]{y}(z)!&*?|;:%~^\$HOME", "0640", bytes = "signs\n".toByteArray()), Neutral("etc/-f", "0644", bytes = "option\n".toByteArray()),
    Neutral("etc/" + "n".repeat(255), "0644", bytes = "long name\n".toByteArray()), Neutral("etc/label", "0644", label = "u:object_r:" + "neutral_".repeat(20) + "file:s0", bytes = byteArrayOf(10)),
    Neutral("many", "0755"),
) + (1..400).map { Neutral("many/a-neutral-name-of-a-file-that-is-long-enough-for-several-blocks-$it", "0644", it.toLong(), 0, bytes = "$it\n".toByteArray()) } +
    (1..70).map { Neutral("many/dir-$it", "0755", 0, it.toLong()) }).sortedBy { it.path }

/** In the form of the archive of the chain as far as the writer reads it: a header for the records, the records, a header and the content. */
internal fun neutralArchive(nodes: List<Neutral>, change: (Neutral, ByteArray) -> ByteArray = { _, bytes -> bytes }): ByteArray = ByteArrayOutputStream().also { out ->
    fun header(type: Char, size: Int) = ByteArray(512).also {
        size.toString(8).padStart(11, '0').toByteArray().copyInto(it, 124)
        it[156] = type.code.toByte()
    }
    fun padded(bytes: ByteArray) = bytes.copyOf((bytes.size + 511) / 512 * 512)
    for (node in nodes) {
        val records = "neutral records of ${node.path}".toByteArray()
        val content = node.bytes ?: ByteArray(0)
        out.writeBytes(change(node, header('x', records.size) + padded(records) + header(if (node.bytes != null) '0' else if (node.target != null) '2' else '5', content.size) + padded(content)))
    }
    out.writeBytes(ByteArray(1024))
}.toByteArray()

internal class Ext4Lab(private val scratch: Path) {
    private var serial = 0
    var refusals = 0
    val classes: String = System.getProperty("java.class.path")
    val order = Ext4Order(EPOCH, UUID, SEED, 1L shl 20)

    fun fresh(): Path = Files.createDirectory(scratch.resolve("run${serial++}"), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))

    fun write(nodes: List<Neutral>, order: Ext4Order = this.order, programs: Ext4Programs = Ext4Programs(limit = Duration.ofSeconds(60)), archive: ByteArray = neutralArchive(nodes),
              reader: String = classes, items: List<Ext4Item> = nodes.map { it.item }): Ext4Written {
        val stage = Scratch(fresh())
        val file = Files.write(stage.dir.resolve("in.tar"), archive)
        return Ext4Writer(order, programs, reader).write(stage, file, digest(archive), items)
    }

    /** The complete reason: a refusal for anything else is not the one under test. */
    fun refused(reason: String, block: () -> Any?) = refusedAs({ it == reason }, reason, block)
    fun refusedAs(accept: (String) -> Boolean, reason: String, block: () -> Any?) {
        val error = runCatching(block).exceptionOrNull() ?: error("accepted, expected '$reason'")
        check((error is IllegalArgumentException || error is IllegalStateException) && accept(error.message.orEmpty())) { "expected '$reason', got $error" }
        refusals++
        println("  REFUSED ${error.message!!.take(180)}")
    }

    /** A program of the same name that asks the real one for its version and then does [body] in the stage of the run. $0 of the real one is in REAL. */
    fun standIn(pin: ToolPin, body: String, version: String = "exec \$REAL -V"): ToolPin {
        val directory = fresh()
        val file = Files.writeString(directory.resolve(pin.name), "#!/bin/sh\nREAL=${pin.path}\nif [ \"\$1\" = -V ]; then $version; fi\n$body\n")
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwx------"))
        return ToolPin(pin.name, pin.sha, directory.toRealPath(), digest(Files.readAllBytes(file)))
    }

    /** What a finished image says after the real debugfs did [commands] to it. */
    fun seen(image: Path, commands: List<String>, files: Map<String, ByteArray> = emptyMap(), epoch: Long = EPOCH): Ext4Read {
        val own = fresh()
        val copy = Files.copy(image, own.resolve("image"))
        for ((name, bytes) in files) Files.write(own.resolve(name), bytes)
        Files.write(own.resolve("commands"), commands)
        run(own, listOf("${DEBUGFS.path}", "-w", "-f", "commands", "image"), epoch)
        val table = own.resolve("table")
        run(own, listOf("${Path.of(System.getProperty("java.home"), "bin", "java")}", "-cp", classes, "org.lumen.imageplan.ext4seen.Ext4SeenKt", "$copy", "$table"), epoch)
        return Ext4Read.of(Files.readString(table))
    }

    private fun run(directory: Path, command: List<String>, epoch: Long) {
        val process = ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true).redirectOutput(directory.resolve("log").toFile())
            .apply { environment().apply { clear(); put("SOURCE_DATE_EPOCH", "$epoch"); put("LC_ALL", "C") } }.start()
        check(process.waitFor() == 0) { "${command.first()}: ${Files.readString(directory.resolve("log")).takeLast(500)}" }
    }
}
