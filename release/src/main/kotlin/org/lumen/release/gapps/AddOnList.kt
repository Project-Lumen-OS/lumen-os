// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.gapps

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.function.BiFunction
import java.util.zip.ZipFile
import org.lumen.release.Refused
import org.lumen.release.hex
import org.lumen.release.need
import org.lumen.release.ota.GoogleFiles
import org.lumen.release.sha256

/** A file of the add-on: its digest, its size and its place in the partition of the add-on. */
internal class AddOnFile(val sha256: String, val size: Long, val path: String) { val line get() = "$sha256 $size $path" }

/** What a list says about one download: its first line, and the files that are taken out of it. */
internal class AddOn(val line: String, val files: List<AddOnFile>)

/**
 * A list of the downloads with the services of Google that a user can add himself to an image with a second half. No file of Google is in this repository or in an image: a list has digests, sizes, places and
 * the official address. The projector takes a download only if its SHA-256 has a block here, copies the files of this block and no others, and compares them at every start. A block is never taken out of a
 * list that went out, for a projector keeps its add-on through every update.
 *
 *     zip=<sha256> <name> size=<bytes> part=<bytes of the partition> gmsversion=<value> url=<official address>
 *     <sha256> <size> <path>          a line for each file, sorted by the path
 *
 * The files are what an image without Google leaves out ([google]), laid over the system by lumen_gapps_addon.sh, which knows only the folders of [trees]. A list has downloads for one kind of [processors],
 * because a system with 32 bit cannot run the files for 64. A list for projectors with little memory leaves the folders [without] of a download away.
 */
internal class AddOnList(val file: String, processors: String, private val google: GoogleFiles, private val without: List<String> = emptyList()) {
    private val head = Regex("zip=([0-9a-f]{64}) (MindTheGapps-[0-9.]+-$processors-ATV-[A-Za-z0-9_.-]+\\.zip) size=(\\d+) part=(\\d+) gmsversion=([0-9A-Za-z_.-]{1,32}) url=(https://github\\.com/MindTheGapps/[A-Za-z0-9_./-]+\\.zip)")

    /** Whether the add-on has the file at [path] of its partition. */
    private fun takes(path: String) = path != RC && without.none(path::startsWith) && google.of(if (path.startsWith(SYSTEM)) path else SYSTEM + path) != null
    private fun wrong(paths: List<String>) = paths.filter { path -> trees.none(path::startsWith) || !takes(path) }.map { "$it is no file of Google that lumen_gapps_addon.sh lays over the system" }

    /** The block of the [download], which has the official address [url]. */
    fun block(download: Path, url: String): AddOn = ZipFile(download.toFile()).use { zip ->
        fun bytes(name: String) = zip.getInputStream(zip.getEntry(name)).use { it.readAllBytes() }
        val names = zip.entries().asSequence().filter { !it.isDirectory }.map { it.name }.toList()
        // The property of the download is set by an init file, which comes too late out of an add-on. So the list has its value, and a script of the image sets it.
        val version = names.firstOrNull { it.endsWith(RC) }?.let { Regex("^\\s*setprop\\s+ro\\.com\\.google\\.gmsversion\\s+(\\S+)\\s*$", RegexOption.MULTILINE).find(bytes(it).decodeToString())?.groupValues?.get(1) } ?: throw Refused("$download: no $RC that sets ro.com.google.gmsversion")
        val files = names.filter { it.startsWith(SYSTEM) && takes(it.removePrefix(SYSTEM)) }.map { name -> bytes(name).let { AddOnFile(sha256(it).hex(), it.size.toLong(), name.removePrefix(SYSTEM)) } }.sortedBy { it.path }
        wrong(files.map { it.path }).firstOrNull()?.let { throw Refused("$download: $it") }
        val line = "zip=${sha256(download).hex()} ${download.fileName} size=${Files.size(download)} part=${room(files)} gmsversion=$version url=$url"
        need(head.matches(line)) { "$download gives no line of the list: $line" }
        AddOn(line, files)
    }

    /** Everything that is wrong with the list in [root]. */
    fun problems(root: Path): List<String> = try { read(Files.readAllLines(root.resolve(file))).flatMap(::problems).map { "$file: $it" } } catch (refused: Refused) { listOf("$file: ${refused.message}") }

    internal fun problems(block: AddOn): List<String> = buildList {
        val (_, name, _, part) = head.matchEntire(block.line)!!.destructured
        val paths = block.files.map { it.path }
        if (block.files.isEmpty()) add("$name has no files")
        if (paths != paths.sorted()) add("$name: its files are not sorted")
        if (paths.distinct().size != paths.size || paths.any { ".." in it.split('/') }) add("$name: a path twice, or one that leaves the partition")
        addAll(wrong(paths).map { "$name: $it" })
        room(block.files).let { if (it != part.toLong()) add("$name: part=$part, and its files need $it") }
    }

    fun read(lines: List<String>): List<AddOn> {
        val blocks = LinkedHashMap<String, Pair<String, MutableList<AddOnFile>>>()
        for ((index, line) in lines.withIndex().filter { it.value.isNotBlank() && !it.value.startsWith("#") }) {
            if (line.startsWith("zip=")) {
                val sha256 = head.matchEntire(line)?.groupValues?.get(1) ?: throw Refused("line ${index + 1} is no download for this list")
                need(blocks.put(sha256, line to mutableListOf()) == null) { "line ${index + 1}: this download is there twice" }
            } else {
                val (sha256, size, path) = row.matchEntire(line)?.destructured ?: throw Refused("line ${index + 1} is no file")
                (blocks.values.lastOrNull() ?: throw Refused("line ${index + 1}: a file without a download")).second += AddOnFile(sha256, size.toLong(), path)
            }
        }
        need(blocks.isNotEmpty()) { "it has no download" }
        return blocks.values.map { AddOn(it.first, it.second) }
    }

    companion object {
        private const val RC = "product/etc/init/gapps.rc"
        private const val SYSTEM = "system/"
        private const val MIB = 1L shl 20
        private val trees = listOf("product/", "system_ext/priv-app/", "system_ext/etc/permissions/", "system/app/", "system/etc/permissions/")
        private val row = Regex("([0-9a-f]{64}) (\\d+) ([A-Za-z0-9_@+.-]+(?:/[A-Za-z0-9_@+.-]+)+)")

        /** Google TTS, TalkBack, the receiver of Google Cast, Backdrop and the launcher of Google: more than half of a download, and the Play Store needs none of them. */
        private val large = listOf("app/GoogleTTS", "app/talkback", "priv-app/AndroidMediaShell", "priv-app/Backdrop", "priv-app/TVLauncher", "priv-app/TVRecommendations").map { "product/$it/" }

        fun all(root: Path): List<AddOnList> = GoogleFiles.read(root).let { google ->
            listOf(AddOnList("release/ota/image/gapps_allow.txt", "arm64", google), AddOnList("release/ota/image/gapps_allow_arm32.txt", "arm", google), AddOnList("release/ota/image/gapps_allow_arm32_lean.txt", "arm", google, large))
        }

        /** The bytes of the partition for these files: whole blocks, a block for each file and folder, 6 % and 48 MiB of room, whole steps of 16 MiB, and 512 MiB at least. */
        private fun room(files: List<AddOnFile>): Long {
            val folders = files.flatMap { file -> generateSequence(file.path.substringBeforeLast('/', "")) { it.substringBeforeLast('/', "") }.takeWhile { it.isNotEmpty() } }.distinct().size
            val data = files.sumOf { (it.size + 4095) / 4096 * 4096 } + 4096L * (files.size + folders + 1)
            val step = 16 * MIB
            return maxOf(((data * 1.06).toLong() + 48 * MIB + step - 1) / step * step, 512 * MIB)
        }
    }
}

/** `check` asks the committed lists. `block <file> <address>` prints what each of them would say about a download that a person has here. */
class AddOnSteps : BiFunction<File, List<String>, List<String>> {
    override fun apply(root: File, words: List<String>): List<String> {
        val lists = AddOnList.all(root.toPath())
        if (words.first() == "check") return lists.flatMap { it.problems(root.toPath()) }
        val (_, download, url) = words
        val said = lists.map { list -> list to try { list.block(root.toPath().resolve(download), url) } catch (_: Refused) { null } }.filter { it.second != null }
        for ((list, block) in said) println("# ${list.file}\n${block!!.line}\n${block.files.joinToString("\n") { it.line }}")
        return if (said.isEmpty()) listOf("$download is no download for any list") else emptyList()
    }
}
