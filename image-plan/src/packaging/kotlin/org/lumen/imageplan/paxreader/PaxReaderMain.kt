// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.paxreader

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import kotlin.system.exitProcess
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.largeio.LargeFileRefusal

/**
 * What this reader found in one image, as rows for a caller in another process. Beside the [profile] nothing expected comes
 * in, so nothing here can agree with it by mistake. A dash means that a node of this type has no such value.
 *
 * A compressed image has more to say: its table names the profile, and a row goes on with the capability, the size and form
 * of a file, and "own" for a node whose time is not the one of the image.
 */
internal fun paxReaderTable(image: LargeFile, profile: PaxReaderProfile = PaxReaderProfile.UNCOMPRESSED): String {
    val parsed = readPaxReaderImage(image, profile)
    val packed = profile != PaxReaderProfile.UNCOMPRESSED
    val rows = parsed.entries.map {
        val type = when (it.type) { PaxReaderType.DIRECTORY -> 'D'; PaxReaderType.FILE -> 'F'; PaxReaderType.SYMLINK -> 'L' }
        listOf("node", it.path.removePrefix("/").ifEmpty { "." }, type, it.uid, it.gid, it.mode.toString(8).padStart(4, '0'),
            it.sha256 ?: "-", it.link?.let { link -> "->${link.text}" } ?: "-", "security.selinux=${it.label}") + if (!packed) emptyList() else listOf(
            it.capability?.let { value -> "security.capability=${value.hex}" } ?: "-",
            if (type == 'F') it.size else "-", if (type != 'F') "-" else if (it.compressed) "lz4" else "plain",
            if (parsed.ownTime(it)) "own" else "-")
    }
    // Both passes refuse a file that is no longer the one that was opened, so the digest covers the bytes of these nodes.
    val head = (if (packed) listOf(listOf("paxreader-table", 2), listOf("profile", profile)) else listOf(listOf("paxreader-table", 1))) +
        listOf(listOf("image", image.sha256()), listOf("uuid", parsed.uuid), listOf("epoch", parsed.epoch))
    return (head + rows + listOf(listOf("end", rows.size))).joinToString("") { it.joinToString("\t", postfix = "\n") }
}

/** Arguments: an image, the table, a new file, and a profile other than the neutral one. Exit 1 with one line about it when the image is refused. */
fun main(args: Array<String>) {
    require(args.size in 2..3) { "image and table required" }
    val profile = args.getOrNull(2)?.let(PaxReaderProfile::valueOf) ?: PaxReaderProfile.UNCOMPRESSED
    val table = try {
        LargeFile.open(Path.of(args[0])).use { paxReaderTable(it, profile) }
    } catch (refusal: IllegalArgumentException) {
        if (refusal !is PaxReaderRefusal && refusal !is LargeFileRefusal) throw refusal
        println("REFUSED ${refusal.message}")
        exitProcess(1)
    }
    Files.writeString(Path.of(args[1]), table, CREATE_NEW, WRITE)
}
