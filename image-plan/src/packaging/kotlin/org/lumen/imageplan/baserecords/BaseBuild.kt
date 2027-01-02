// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.baserecords

import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import org.lumen.imageplan.baserecords.BaseIssue.*
import org.lumen.imageplan.largeio.LargeFile

/** Exact cause of a refusal. Tests compare it, so a case cannot pass because of an unrelated check. */
internal enum class BaseIssue {
    BUILD, MISSING, LINKED, FORM, LOG_ROW, LOG_RUN, LOG_ORDER, LOG_TIME, INFO_TIME, IDENTITY, UUID_DIFFERENT, IMAGE_DIFFERENT, IMAGE_TAIL, SOURCE_KEY, SOURCE_FORM,
    LIST_FILE, LIST_LINK, LIST_KIND, LIST_EXTRA, LIST_LACKS, STAGE_KIND, STAGE_TARGET, STAGE_SIZE, STAGE_EXTRA, STAGE_LACKS, STAGE_NEWER, STAGE_UNREADABLE,
    CONTEXTS_NEWER, TOOL_NEWER, PACKER_FAILED, PACKING_SAME, PACKING_NODE, PACKING_BYTES, PACKING_FORM, LABEL, CAPABILITY, DESTINATION,
}

/** [where] names a record. A path of the system can be sensitive, so it is only in [relativePath] and not in the text. */
internal class BaseRefused(val issue: BaseIssue, val where: String, val relativePath: String? = null) :
    IllegalArgumentException("BLOCKED: base records: $issue $where")

internal fun demand(ok: Boolean, issue: BaseIssue, where: String, path: String? = null) {
    if (!ok) throw BaseRefused(issue, where, path)
}

/** One row of .ninja_log: a command from [start] to [end] in milliseconds of its run, and the time of its output in nanoseconds. */
internal class NinjaRow(val start: Long, val end: Long, val time: Long, val output: String, val text: String) {
    /** When the run began. The log does not say it, but every row of one run leads to the same moment. */
    val run get() = time - TimeUnit.MILLISECONDS.toNanos(end)
}

/**
 * The directory of a finished Android build, OUT_DIR, with the records that the build itself wrote. Only read, no link in a place
 * of a record is followed, and nothing that is missing gets a replacement.
 *
 *     .ninja_log                                        when the lists and the image were made
 *     BASE_INFO.txt                                     the SHA-256 of the image and the source key, written after the build
 *     host/linux-x86/bin/<tools>                        the tools that packed the image
 *     target/product/<product>/installed-files.json     every file and link of the system directory
 *     target/product/<product>/installed-files-root.json     the same for what lies beside it
 *     target/product/<product>/system, root             the staged tree
 *     target/product/<product>/system.img               the image, a copy of obj/PACKAGING/systemimage_intermediates/system.img
 *     .../systemimage_intermediates/system_image_info.txt     what the packer was told
 *     the file that system_selinux_fc in it names       the labels
 */
internal class BaseBuild(val root: Path, product: String) {
    init {
        demand(root.isAbsolute && Files.isDirectory(root, NOFOLLOW_LINKS) && root.toRealPath() == root, BUILD, "a real directory without a link in its path is needed")
        demand(Regex("[a-z0-9_]+").matches(product), BUILD, "product")
    }

    private val place = "target/product/$product"
    private val packaging = "$place/obj/PACKAGING/systemimage_intermediates"
    val systemList = file("$place/installed-files.json")
    val rootList = file("$place/installed-files-root.json")
    val image = file("$place/system.img")
    val packed = file("$packaging/system.img")
    val info = file("$packaging/system_image_info.txt")
    val pin = file("BASE_INFO.txt")
    private val log = file(".ninja_log")
    val stagedSystem = directory("$place/system")
    val stagedRoot = directory("$place/root")
    val tools = listOf("build_image", "mkuserimg_mke2fs", "mke2fs", "e2fsdroid").associateWith { file("host/linux-x86/bin/$it") }

    /** What the packer was told, one key=value in a line. */
    val words: Map<String, String> = small(info).split('\n').filter { it.isNotEmpty() }.associate { line ->
        demand('=' in line, FORM, "system_image_info.txt")
        line.substringBefore('=') to line.substringAfter('=')
    }
    /** OUT_DIR as the build saw it, in a container often /out. */
    private val seen: String = word("root_dir").let {
        demand(it.endsWith("/$place/root"), FORM, "root_dir of system_image_info.txt is not the root directory of this product")
        it.removeSuffix("/$place/root")
    }
    val contexts: Path = word("system_selinux_fc").let {
        demand(it.startsWith("$seen/") && ".." !in it, FORM, "system_selinux_fc of system_image_info.txt leads out of the build")
        file(it.removePrefix("$seen/"))
    }
    /** A value of the orders with the place where the build is now. */
    fun here(value: String): String = if (value.startsWith("$seen/")) "$root${value.removePrefix(seen)}" else value

    /** The one text that names this build. It is in the image and in the orders of the packer. */
    val fingerprint: String = run {
        demand(word("fs_type") == "ext4", FORM, "fs_type of system_image_info.txt")
        val told = Regex("--prop com\\.android\\.build\\.system\\.fingerprint:(\\S+)").findAll(words["avb_system_add_hashtree_footer_args"].orEmpty()).map { it.groupValues[1] }.toList()
        demand(told.size == 1, FORM, "system_image_info.txt names no fingerprint")
        told.single()
    }

    /** The rows of the list of the system directory, the list of the root, the image and its copy, in this order. */
    val rows: List<NinjaRow> = run {
        val wanted = listOf("installed-files.json", "installed-files-root.json", "obj/PACKAGING/systemimage_intermediates/system.img", "system.img").map { "$seen/$place/$it" }
        val found = mutableMapOf<String, NinjaRow>()
        Files.newBufferedReader(log).use { lines ->
            demand(lines.readLine()?.matches(Regex("# ninja log v[567]")) == true, FORM, ".ninja_log")
            for (line in lines.lineSequence()) {
                val name = wanted.firstOrNull { line.contains("\t$it\t") } ?: continue
                val cells = line.split('\t')
                val numbers = cells.take(3).map { it.toLongOrNull() ?: -1 }
                demand(cells.size == 5 && cells[3] == name && numbers.all { it >= 0 } && numbers[0] <= numbers[1], FORM, "a row of .ninja_log")
                found[name] = NinjaRow(numbers[0], numbers[1], numbers[2], name, line) // the last one is the one that counts, as for ninja
            }
        }
        wanted.map { found[it] ?: throw BaseRefused(LOG_ROW, ".ninja_log has no row of ${it.removePrefix("$seen/$place/")}") }
    }

    /**
     * The list and the image are of one run, the list first, and both files are still the ones of their rows. The list of the root
     * may be of an earlier run of the same directory: ninja makes it again only if something below root changed.
     *
     * A list and a copy are ready when their command ends, so their rows tell the moment of their run. The command that packs works on
     * after its last byte, 11 seconds on a disk that was almost full. So the image has to be written while that command ran in the
     * run of the list, and the orders, which the same command writes first, say that it was this run and not one shortly before.
     */
    fun requireOneRun() {
        val (list, top, first, copy) = rows
        val packing = list.run + TimeUnit.MILLISECONDS.toNanos(first.start) - SAME_RUN..list.run + TimeUnit.MILLISECONDS.toNanos(first.end) + SAME_RUN
        demand(first.time in packing, LOG_RUN, "installed-files.json and the image are of different runs")
        demand(Math.abs(copy.run - list.run) <= SAME_RUN, LOG_RUN, "installed-files.json and the copy of the image are of different runs")
        demand(list.end <= first.start && first.end <= copy.start, LOG_ORDER, "the list, the image and its copy do not follow each other")
        demand(top.time <= first.time, LOG_ORDER, "installed-files-root.json is newer than the image")
        demand(newest(systemList) == list.time, LOG_TIME, "installed-files.json is not the file of its row")
        demand(newest(rootList) == top.time, LOG_TIME, "installed-files-root.json is not the file of its row")
        demand(time(packed) == first.time, LOG_TIME, "the image is not the file of its row")
        demand(time(image) == copy.time, LOG_TIME, "the copy of the image is not the file of its row")
        // The packer's orders have no row: they are written by the command that makes the image, before it packs.
        demand(time(info) in packing.first..first.time, INFO_TIME, "system_image_info.txt was not written while the image was made")
        demand(time(contexts) <= first.time, CONTEXTS_NEWER, "the labels are newer than the image")
        // Builds that share one OUT_DIR replace each other's tools.
        for ((name, tool) in tools) demand(time(tool) <= first.time, TOOL_NEWER, "$name is newer than the image")
    }

    /** The tool writes NAME.json and then NAME.txt in one command, and ninja keeps the time of the later one. */
    private fun newest(list: Path): Long = maxOf(time(list), time(file(root.relativize(list).toString().removeSuffix(".json") + ".txt")))

    private fun word(key: String) = words[key] ?: throw BaseRefused(FORM, "system_image_info.txt has no $key")

    private fun directory(name: String): Path = root.resolve(name).also {
        demand(Files.exists(it, NOFOLLOW_LINKS), MISSING, name)
        demand(Files.isDirectory(it, NOFOLLOW_LINKS) && it.toRealPath() == it, LINKED, name)
    }

    private fun file(name: String): Path = root.resolve(name).also {
        demand(Files.exists(it, NOFOLLOW_LINKS), MISSING, name)
        demand(Files.isRegularFile(it, NOFOLLOW_LINKS) && it.toRealPath() == it, LINKED, name)
    }

    companion object {
        /** Two runs of an Android build are minutes apart. The same moment from two rows of one run differs by the resolution of its clocks. */
        val SAME_RUN: Long = TimeUnit.SECONDS.toNanos(2)
        private const val SMALL = 1L shl 20

        fun small(path: Path): String {
            demand(Files.size(path) <= SMALL, FORM, "${path.fileName} is too long")
            return Files.readString(path)
        }

        fun nanos(time: FileTime): Long = time.toInstant().run { Math.addExact(Math.multiplyExact(epochSecond, 1_000_000_000L), nano.toLong()) }
        fun time(path: Path): Long = nanos(Files.getLastModifiedTime(path, NOFOLLOW_LINKS))
        fun sha256(path: Path): String = LargeFile.open(path).use { it.sha256() }

        /** The Android packer gives the root file system this UUID: version 5 in the URL name space, of the mount point and the fingerprint. */
        fun uuid(fingerprint: String): UUID {
            val space = UUID.fromString("6ba7b811-9dad-11d1-80b4-00c04fd430c8")
            val bytes = java.nio.ByteBuffer.allocate(16).putLong(space.mostSignificantBits).putLong(space.leastSignificantBits).array() + "/-$fingerprint".toByteArray()
            val sum = java.nio.ByteBuffer.wrap(MessageDigest.getInstance("SHA-1").digest(bytes))
            return UUID(sum.getLong() and 0xffffffffffff0fffuL.toLong() or 0x5000L, sum.getLong() and 0x3fffffffffffffffL or Long.MIN_VALUE)
        }
    }
}

/** One node of the staged tree: its kind as in the inventory, the length of a file and the target of a link. */
internal class Staged(val type: Char, val size: Long, val target: String?)

/**
 * The staged tree as the packer took it: root with the system directory in it. Only names, kinds, lengths, targets and times are
 * read, the contents are what the lists are about. But all of them have to be readable, or the tree cannot be packed again.
 */
internal fun BaseBuild.staged(): Map<String, Staged> = buildMap {
    val last = rows[2].time
    for ((top, prefix) in listOf(stagedRoot to "", stagedSystem to "system")) try {
        Files.walk(top).use { paths ->
            for (path in paths) {
                val name = listOf(prefix, top.relativize(path).toString()).filter { it.isNotEmpty() }.joinToString("/")
                val seen = Files.readAttributes(path, "unix:isDirectory,isRegularFile,isSymbolicLink,size,lastModifiedTime", NOFOLLOW_LINKS)
                val node = when {
                    seen["isDirectory"] == true -> Staged('d', 0, null)
                    seen["isRegularFile"] == true -> Staged('f', seen["size"] as Long, null)
                    seen["isSymbolicLink"] == true -> Staged('l', 0, Files.readSymbolicLink(path).toString())
                    else -> throw BaseRefused(STAGE_KIND, "the staged tree has a node of another kind", name)
                }
                demand(BaseBuild.nanos(seen["lastModifiedTime"] as FileTime) <= last, STAGE_NEWER, "the staged tree changed after the image was made", name)
                demand(node.type == 'l' || Files.isReadable(path), STAGE_UNREADABLE, "a node of the staged tree is not readable, so this has to run as the user of the build", name)
                val before = put(name, node)
                // The empty directory root/system is the place of the system directory.
                demand(before == null || name == "system" && before.type == 'd' && node.type == 'd', STAGE_KIND, "the staged tree has a node twice", name)
            }
        }
    } catch (_: java.io.UncheckedIOException) {
        throw BaseRefused(STAGE_KIND, "a directory of the staged tree cannot be read")
    } catch (_: IOException) {
        throw BaseRefused(STAGE_KIND, "a node of the staged tree cannot be read")
    }
}
