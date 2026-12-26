// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxpack

import org.lumen.gradle.erofs.ErofsProfile
import org.lumen.gradle.erofs.identityread.ErofsIdentitySeen
import org.lumen.gradle.erofs.paxhandover.PaxHandover
import org.lumen.gradle.erofs.paxprofile.PaxErofsNode
import org.lumen.gradle.erofs.paxprofile.PaxErofsProfile
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/** What one profile allows for its images. [packed] is what the separate reader is told to expect. */
internal class PaxErofsBounds(
    val archive: Long, val image: Long, val program: Duration, val reader: Duration, val readerHeap: String, val packed: String,
) {
    val note = "local unsigned image"

    /** The same with the [budget] of one model for its image, larger or smaller. Null changes nothing. */
    fun forModel(budget: Long?): PaxErofsBounds {
        if (budget == null) return this
        require(budget > 0) { "No budget of $budget bytes for a $note" }
        return PaxErofsBounds(archive, budget, program, reader, readerHeap, packed)
    }

    companion object {
        /** Room for the largest base that is known, 1.7 GB, and for one twice as large. An archive holds every byte uncompressed. */
        private const val LOCAL_ARCHIVE = 4L * 1024 * 1024 * 1024
        /** The budget of the outside recipe for a system image, for a model that has none of its own. */
        const val LOCAL_IMAGE = 2_500_000_000L
        /** With four workers mkfs.erofs took between 7 and 100 seconds for 1.7 GB. The rest is for a slow and busy host, not for a larger tree. */
        private val LOCAL_PROGRAM = Duration.ofMinutes(10)
        /** The reader takes seconds for the same image. */
        private val LOCAL_READER = Duration.ofMinutes(5)
        /** The reader itself needs up to 180 MB for 45 000 nodes. Its table and the paths of a deeper tree come on top. */
        private const val LOCAL_HEAP = "768m"

        fun of(profile: ErofsProfile): PaxErofsBounds? = when (profile) {
            ErofsProfile.PAX_EXT4_V1 -> null
            ErofsProfile.PAX_LZ4HC_NOINLINE_V1 -> PaxErofsBounds(LOCAL_ARCHIVE, LOCAL_IMAGE, LOCAL_PROGRAM, LOCAL_READER, LOCAL_HEAP, "LZ4_NOINLINE_4K")
            ErofsProfile.PAX_LZ4HC_NOINLINE_64K_V1 -> PaxErofsBounds(LOCAL_ARCHIVE, LOCAL_IMAGE, LOCAL_PROGRAM, LOCAL_READER, LOCAL_HEAP, "LZ4_NOINLINE_64K")
        }
    }
}

/**
 * The command of the profile. Every value comes from [this] one, and there is no way
 * to add an argument from outside. A profile that stands for another command has to be added here first.
 */
internal fun PaxErofsProfile.mkfsArguments(image: String, archive: String): List<String> {
    require(compression == "lz4hc") { "No command is known for compression $compression" }
    require(clusterSize == blockSize || clusterSize > blockSize && clusterSize % blockSize == 0) { "No command is known for clusters of $clusterSize bytes" }
    return listOfNotNull(
        "--workers=$workers", // else one for every processor of the host
        "-b$blockSize", "-z$compression",
        "-C$clusterSize".takeIf { clusterSize > blockSize },
        "-E", "noinline_data", // file data never lies beside an inode; directories and links still do
        "-T$epochSeconds", "--all-time", // the time of every node and of the image; the default, said aloud
        "-U$uuid", "--tar=f", image, archive,
    )
}

/** How a file lies in a compressed image, as the reader says it. */
internal class PaxErofsStored(val size: Long, val compressed: Boolean)

/**
 * What the separate reader returned. [contents] has a row for every node, null for one without file data, [stored] one for every
 * file. [foreignTimes] is the number of nodes with a time of their own.
 */
internal class PaxErofsSeen(
    val readSha256: String, val header: ErofsIdentitySeen, val nodes: List<PaxErofsNode>, private val contents: Map<String, String?>,
    private val stored: Map<String, PaxErofsStored>, private val foreignTimes: Int,
) {
    /**
     * The nodes of an image are the same with and without compression, so nothing else would notice that the command did not
     * do what the profile says. Without a compressed file every file has to fit into one block of [blockSize]: only then it
     * is certain that none could become shorter. Returns the number of compressed files.
     */
    fun requireCompressed(blockSize: Int): Int {
        val compressed = stored.values.count { it.compressed }
        val long = stored.values.count { !it.compressed && it.size > blockSize }
        check(compressed > 0 || long == 0) { "The separate reader found no compressed file among ${stored.size}, and $long are longer than a block" }
        check(foreignTimes == 0) { "The separate reader found $foreignTimes nodes with a time of their own" }
        return compressed
    }

    /**
     * PaxErofsProfile.conclude knows nothing about file data. The digests of the inventory were compared with the archive
     * when it was opened. Returns the number of files.
     */
    fun requireContents(input: PaxHandover): Int {
        val wanted = Files.readAllLines(input.inventory, Charsets.ISO_8859_1).map { it.split('\t') }
            .filter { it[0] == "node" && it[2] == "regular" }.associate { it[1] to it[4] }
        val found = contents.filterValues { it != null }
        val different = (wanted.keys + found.keys).filter { wanted[it] != found[it] }.sorted()
        check(different.isEmpty()) {
            "The separate reader found other contents in ${different.size} files, wanted ${wanted.size}, the first is ${different.first()}"
        }
        return wanted.size
    }

    companion object {
        private const val NONE = "-"
        private val DIGEST = Regex("[0-9a-f]{64}")
        private val NUMBER = Regex("0|[1-9][0-9]{0,18}")

        /**
         * Reads the table of PaxReaderMain. Anything else is refused as a whole, never read in part. [packed] is the profile that
         * the reader was asked for. A table for another one is no answer.
         */
        fun of(table: String, packed: String): PaxErofsSeen {
            fun demand(ok: Boolean, what: String) = require(ok) { "The table of the separate reader has no valid $what" }
            val rows = table.split('\n').map { it.split('\t') }
            val head = listOf(listOf("paxreader-table", "2"), listOf("profile", packed))
            val first = head.size + 3
            demand(rows.size >= first + 2 && rows.last() == listOf("") && rows.take(head.size) == head &&
                rows[rows.size - 2] == listOf("end", "${rows.size - first - 2}"), "beginning and end")
            fun value(index: Int, name: String): String {
                demand(rows[index].size == 2 && rows[index][0] == name, name)
                return rows[index][1]
            }
            val image = value(head.size, "image").also { demand(DIGEST.matches(it), "image digest") }
            val uuid = value(head.size + 1, "uuid")
            val epoch = value(head.size + 2, "epoch").also { demand(NUMBER.matches(it), "epoch") }.toLong()
            val contents = mutableMapOf<String, String?>()
            val stored = mutableMapOf<String, PaxErofsStored>()
            var foreign = 0
            val nodes = rows.subList(first, rows.size - 2).map { row ->
                demand(row.size == 13 && row[0] == "node", "node")
                val (path, type, uid, gid, mode) = row.drop(1)
                val (content, target, label) = row.drop(6)
                demand(type in listOf("D", "F", "L") && NUMBER.matches(uid) && NUMBER.matches(gid), "node")
                demand(if (type == "F") DIGEST.matches(content) else content == NONE, "content")
                demand(if (type == "L") target.startsWith("->") else target == NONE, "target")
                demand('=' in label, "attribute")
                demand(path !in contents, "list of paths")
                contents[path] = content.takeIf { type == "F" }
                var xattrs = mapOf(label.substringBefore('=') to label.substringAfter('='))
                val (capability, size, form, time) = row.drop(9)
                demand(capability == NONE || '=' in capability, "attribute")
                if (capability != NONE) xattrs = xattrs + (capability.substringBefore('=') to capability.substringAfter('='))
                demand(if (type == "F") NUMBER.matches(size) && form in listOf("plain", "lz4") else size == NONE && form == NONE, "form of a file")
                if (type == "F") stored[path] = PaxErofsStored(size.toLong(), form == "lz4")
                demand(time == NONE || time == "own", "time")
                if (time != NONE) foreign++
                PaxErofsNode(path, type.single(), uid.toLong(), gid.toLong(), mode, xattrs, if (type == "L") target.removePrefix("->") else null)
            }
            return PaxErofsSeen(image, ErofsIdentitySeen(uuid, epoch), nodes, contents, stored, foreign)
        }
    }
}

/** Names of the published directory. Nothing else may be in it. */
internal const val PUBLISHED_IMAGE = "image.erofs"
internal const val PUBLISHED_REPORT = "report.txt"
