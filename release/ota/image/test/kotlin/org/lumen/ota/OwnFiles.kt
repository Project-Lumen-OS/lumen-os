// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createDirectories
import kotlin.io.path.createParentDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import org.lumen.shell.Projector
import org.lumen.shell.Tar
import org.lumen.shell.Tree
import org.lumen.shell.done
import org.lumen.shell.refuse
import org.lumen.shell.say

/** What a family gives the one reader of the files that belong to the owner of a projector: its settings and its list, a model of it and the slot that it starts from. */
enum class Family(val settings: String, val list: String, val model: String, val slot: String) {
    Z9X("release/ota/image/blobs.conf", "release/ota/image/blobs_allow.txt", "G0082", "_b"),
    HB("vendors/xgimi/lines/hb/image/blobs.conf", "vendors/xgimi/lines/hb/image/blobs_allow.txt", "G0148", "_a"),
    X50("vendors/xgimi/platforms/mt9681/image/blobs.conf", "vendors/xgimi/lines/x50/image/x50_blobs_allow.txt", "G0111", "_b"),
}

/** One line of a list: the sum of a file, its [path] in the partition, where the stock has it, and its options. */
internal class Line(val sum: String, val path: String, val source: String, val options: List<String>) {
    val target: String get() = options.firstOrNull { it.startsWith("bind=") }?.removePrefix("bind=") ?: "/system/$path"
    val ofEyes: Boolean get() = "need=eye" in options
    /** `from=SUM:SCRIPT`: which file of the stock it is made of, by deleting these lines. */
    val made: List<Pair<String, String>> get() = options.filter { it.startsWith("from=") }.map { it.removePrefix("from=").let { rule -> rule.substringBefore(':') to rule.substringAfter(':') } }
    /** `alt=FIRMWARE:SUM`: the copy of another firmware. */
    val others: Map<String, String> get() = options.filter { it.startsWith("alt=") }.associate { it.removePrefix("alt=").let { rule -> rule.substringBefore(':') to rule.substringAfter(':') } }

    override fun toString() = (listOf(sum, path, source) + options).joinToString(" ")

    companion object {
        fun read(list: String): List<Line> = list.lines().filter { it.matches(Regex("[0-9a-f]{64} .*")) }.map { it.split(' ') }.map { Line(it[0], it[1], it[2], it.drop(3)) }
    }
}

internal fun sum(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

/**
 * A projector of a [family] at its start, when lumen_blobs.sh lays the files of the owner over the empty places in the system. The list is the real one with made-up files, no file of a
 * maker is ever used. An installed system has them in the partition lumen_blobs; a trial of Lumen OS Live takes them out of the stock slot. A partition of the stock is here a file with
 * the name of a folder in it, and a mount copies that folder.
 */
internal class OwnFiles(private val family: Family) : AutoCloseable {
    val unit = Projector()
    private val real = Tree.text(family.list)
    private val texts = mutableMapOf<String, ByteArray>()
    private val stocks = mutableMapOf<Pair<String, Int>, ByteArray>()

    /** The list with the sums of the made-up files. */
    val lines: List<Line> = Line.read(real).map { line ->
        val bytes = if (line.made.isEmpty()) "made-up ${line.path}\n".toByteArray() else (1..500).joinToString("") { "<line $it of ${line.path}/>\n" }.toByteArray()
        texts[line.path] = bytes
        var rule = 0
        Line(sum(bytes), line.path, line.source, line.options.map { option ->
            when {
                option.startsWith("alt=") -> option.substringBefore(':').let { "$it:${sum(other(line.path, it.removePrefix("alt=")))}" }
                option.startsWith("from=") -> option.substringAfter(':').let { script -> stocks[line.path to rule] = before(bytes, script); "from=${sum(stocks.getValue(line.path to rule++))}:$script" }
                else -> option
            }
        })
    }

    /** The copy of the file in [firmware]. */
    fun other(path: String, firmware: String): ByteArray = "made-up $path of $firmware\n".toByteArray()

    /** The file of the stock that becomes [bytes] when the lines of [script] are deleted. */
    private fun before(bytes: ByteArray, script: String): ByteArray {
        val gone = script.split(';').map { it.removeSuffix("d").split(',') }.flatMap { (it.first().toInt()..it.last().toInt()) }.toSet()
        val kept = ArrayDeque(bytes.decodeToString().trimEnd().lines())
        return generateSequence(1) { it + 1 }.takeWhile { kept.isNotEmpty() || it <= gone.max() }.joinToString("") { if (it in gone) "<only the stock has line $it/>\n" else kept.removeFirst() + "\n" }.toByteArray()
    }

    fun line(path: String): Line = lines.single { it.path == path }
    val set: String = real.lines().first { it.startsWith("set=") }.removePrefix("set=")

    /** What a test may change before the start. */
    var settings = Tree.text(family.settings)
    var list = "set=$set\n" + lines.joinToString("") { "$it\n" }
    val listName = Regex("(?m)^allow=(.*)$").find(settings)!!.groupValues[1]

    /** What lies in the partition, and what the stock slot has, by the path in the list. */
    val partition: MutableMap<String, ByteArray> = texts.toMutableMap()
    val stock: MutableMap<String, ByteArray> = lines.associate { it.path to (stocks[it.path to it.made.lastIndex] ?: texts.getValue(it.path)) }.toMutableMap()
    /** The same for the file of the stock that the rule [number] of its line knows. */
    fun stock(path: String, number: Int): ByteArray = stocks.getValue(path to number)

    val refusedBinds = mutableSetOf<String>()
    val refusedKinds = mutableSetOf<String>()
    /** The files that lie over another one now, by their place, with the sum of what they had then. */
    val bound = linkedMapOf<String, String>()
    /** The mounts of the stock, `KIND OPTIONS FOLDER`, also those that are gone. */
    val stockMounts = mutableListOf<String>()
    private val mounted = mutableListOf<String>()
    private val untouched = mutableMapOf<Path, String>()

    init {
        unit.properties["ro.boot.slot_suffix"] = family.slot
        for (line in lines) unit.write(line.target, if (line.target.startsWith("/system/")) "" else "the file of the system ${line.target}\n")
        for (folder in listOf(MAPPER, "/mnt", FIFOS, "/vendor/etc")) unit.folder(folder)
        unit.program("mount") { args ->
            val on = args.last()
            when {
                args[0] == "--bind" -> {
                    if (!Path.of(on).exists()) return@program refuse(said = "mount: $on: No such file or directory")
                    if (place(on) in refusedBinds) return@program refuse()
                    bound[place(on)] = sum(Path.of(args[1]).readBytes())
                }
                args[0] == "-t" -> {
                    if (args[1] in refusedKinds || !Path.of(args[4]).exists()) return@program refuse()
                    Path.of(Path.of(args[4]).readText()).toFile().walk().forEach { from -> copy(from.toPath(), Path.of(Path.of(args[4]).readText()), Path.of(on)) }
                    stockMounts += "${args[1]} ${args[3]} ${place(on)}"
                    mounted += on
                }
            }
            done
        }
        unit.program("umount") { (on) ->
            if (on in mounted) { mounted -= on; Path.of(on).toFile().run { deleteRecursively(); mkdirs() }; done } else if (bound.remove(place(on)) != null) done else refuse()
        }
        unit.program("blockdev") { done }
    }

    private fun place(path: String) = path.removePrefix("${unit.root}")
    private fun copy(from: Path, top: Path, to: Path) {
        val place = to.resolve(top.relativize(from))
        if (Files.isSymbolicLink(from)) place.createSymbolicLinkPointingTo(Files.readSymbolicLink(from)) else if (Files.isDirectory(from)) place.createDirectories() else place.writeBytes(from.readBytes())
    }

    /** The partition as the installer writes it. */
    fun installed(name: String = "lumen_blobs${family.slot}", set: String = this.set, size: Int = 16 shl 20, more: List<Tar.Entry> = emptyList()) = apply {
        val table = "set=$set\n" + partition.entries.joinToString("") { (path, bytes) -> "$path ${sum(bytes)} ${bytes.size}\n" }
        val names = more.map { it.name }
        val entries = listOf(Tar.Entry("MANIFEST", table.toByteArray())) + partition.filter { it.key !in names }.map { (path, bytes) -> Tar.Entry(path, bytes) } + more
        unit.write("$MAPPER/$name", Tar.of(entries).let { it.copyOf(maxOf(it.size, size)) })
    }

    /**
     * A trial of Lumen OS Live: there is no partition, and the stock slot has its files in their places. The library of the VNDK is in an APEX, a packed one or a folder ([apex]); null leaves it out.
     * [linked] are files that the stock has only as links.
     */
    fun trial(apex: String? = if ("stock_apex=flat" in Tree.text(family.settings)) "com.android.vndk.current" else "com.android.vndk.current.apex", names: String? = null, linked: Set<String> = emptySet()) = apply {
        unit.properties += mapOf("ro.gsid.image_running" to "1", "ro.boot.xgimi.modelname" to family.model, "ro.lumen.models" to family.model)
        val slot = unit.beside.resolve("stock").createDirectories()
        val inside = unit.beside.resolve("payload").createDirectories()
        fun lay(place: Path, path: String) {
            place.createParentDirectories()
            if (path in linked) { place.resolveSibling("real").writeBytes(stock.getValue(path)); place.createSymbolicLinkPointingTo(Path.of("real")) } else place.writeBytes(stock.getValue(path))
        }
        for (line in lines) if (line.path in stock) when {
            line.source.startsWith("/system_ext/") -> lay(slot.resolve("system_ext/" + line.source.removePrefix("/system_ext/")), line.path)
            line.source.startsWith("/system/") -> lay(slot.resolve("system" + line.source), line.path)
            line.source.startsWith("/vendor/") -> unit.write(line.source, stock.getValue(line.path))
            else -> lay((if (apex?.endsWith(".apex") == false) slot.resolve("system/system/apex/$apex") else inside).resolve(line.source.removePrefix("/apex/").substringAfter('/')), line.path)
        }
        val name = names ?: lines.first { it.source.startsWith("/apex/") }.source.split('/')[2]
        if (apex?.endsWith(".apex") == true) slot.resolve("system/system/apex/$apex").createParentDirectories().writeBytes(packed("$inside", name))
        else if (apex != null) slot.resolve("system/system/apex/$apex/apex_manifest.pb").createParentDirectories().writeBytes("\n\u0014$name".toByteArray())
        for (part in listOf("system", "system_ext")) if (slot.resolve(part).exists()) unit.write("$MAPPER/$part${family.slot}", "${slot.resolve(part)}")
        for (file in listOf(slot, unit.file("/vendor")).flatMap { it.toFile().walk().filter { file -> file.isFile } }) untouched[file.toPath()] = sum(file.readBytes())
    }

    private fun packed(payload: String, name: String) = java.io.ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> for ((entry, text) in listOf("apex_payload.img" to payload, "apex_manifest.pb" to name)) {
            zip.putNextEntry(ZipEntry(entry).apply { method = ZipEntry.STORED; size = text.length.toLong(); crc = CRC32().apply { update(text.toByteArray()) }.value })
            zip.write(text.toByteArray())
        } }
    }.toByteArray()

    /** The projector starts. The reader is silent, and what it had to say is in the log. */
    fun start() = apply {
        unit.write("/system/etc/lumen/blobs.conf", settings)
        unit.write("/system/etc/lumen/$listName", list)
        unit.write("/system/etc/lumen/lumen_blobs_stock.sh", Tree.text("release/ota/image/lumen_blobs_stock.sh"))
        val end = unit.run(Tree.file("release/ota/image/lumen_blobs.sh"), with = mapOf("Z9X_ROOT" to "${unit.root}"))
        check(end.exit == 0 && end.said.isEmpty()) { "it ended with ${end.exit}: ${end.said}" }
    }

    private fun word(name: String) = unit.properties["sys.lumen.$name"].orEmpty()
    val state: String get() = word("blobs")
    val drawer: String get() = word("nui")
    val from: String get() = word("blobs.src")
    val setThere: String get() = word("blobs.set")
    /** The lines of the log with their tag. */
    val log: List<String> get() = unit.calls("log").map { it.removePrefix("-t ") }

    /** Every file of the list, each in its place, but for those of [paths]. */
    fun allBut(vararg paths: String): Map<String, String> = lines.filter { it.path !in paths }.associate { it.target to it.sum }

    /** Nothing of the stock has changed, everything of it was read-only, and nothing of it is left. */
    fun stockIsUntouched() {
        check(mounted.isEmpty()) { "still mounted: $mounted" }
        check(!unit.has("/mnt/lumen_stock")) { "the folder for the stock is left" }
        for ((file, sum) in untouched) check(sum(file.readBytes()) == sum) { "$file has changed" }
        for (mount in stockMounts) check("ro" in mount.split(' ')[1].split(',')) { "$mount can be written" }
        check(unit.calls("blockdev").contains("--setro ${unit.file("$MAPPER/system${family.slot}")}")) { "system is not set to read-only" }
    }

    override fun close() = unit.close()

    companion object {
        const val MAPPER = "/dev/block/mapper"
        const val FIFOS = "/data/vendor/tmp"
        const val DRAWER = "bin/nativeui"
        const val LIBRARY = "lib64/xgimi.hardware.gmpf-V1-ndk.so"
    }
}
