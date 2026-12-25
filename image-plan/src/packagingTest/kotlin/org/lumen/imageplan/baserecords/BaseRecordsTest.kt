// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.baserecords

import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributeView
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.TimeUnit.NANOSECONDS
import java.util.zip.GZIPInputStream
import kotlin.io.path.name
import org.lumen.imageplan.baserecords.BaseIssue.*
import org.lumen.imageplan.digest
import org.lumen.imageplan.inputreceipt.InventoryOrigin
import org.lumen.imageplan.packinputs.PackBase
import org.lumen.imageplan.selfbuild.SelfBase
import org.lumen.imageplan.selfbuild.SelfIssue
import org.lumen.imageplan.selfbuild.SelfRefused
import org.lumen.imageplan.systemlayer.LayerGround
import org.lumen.imageplan.systemlayer.LayerRefused
import org.lumen.imageplan.systemlayer.LayerTables
import org.lumen.tracks.ext4reader.Ext4Edit
import org.lumen.tracks.ext4reader.Ext4Reader
import org.lumen.tracks.gateproof.GateReceipt
import org.lumen.tracks.paxreader.PaxReaderArray

// SYNTHETIC: the directory of an Android build that never was. Its image is the small one of src/packagingTest/buildout, its lists,
// log and tree are written here by hand in the form of the real tools. No file of a real build or base, and no record here is about one.
private const val PRODUCT = "neutral"
private val toolNames = listOf("build_image", "mkuserimg_mke2fs", "mke2fs", "e2fsdroid")
private const val FINGERPRINT = "SYNTHETIC/neutral/neutral:0/NONE/1:user/none"
private const val PLACE = "target/product/$PRODUCT"
private const val PACKAGING = "$PLACE/obj/PACKAGING/systemimage_intermediates"
private const val RUN = 1_700_000_000_000_000_000L
private const val HOUR = 3_600_000_000_000L
private const val MILLI = 1_000_000L
private const val LABELS = "$PLACE/obj/ETC/labels.bin"
private val hex = "0123456789abcdef".repeat(4)
private val sourceRows = listOf("manifest $hex", "dockerfile ${hex.reversed()}", "patch neutral/0001-one.patch ${digest("one")}", "patch other-set/0001-two.patch ${digest("two")}", "base product=neutral", "base uffd_gc=")

/** What the image holds: a text for a file, "->" and the target for a link. Written by hand from the commands of the image. */
private val files = sortedMapOf("bin" to "->/system/bin", "init.environ.rc" to "SYNTHETIC init\n", "system/bin/alias" to "->tool", "system/bin/tool" to "SYNTHETIC tool\n",
    "system/build.prop" to "ro.system.build.fingerprint=$FINGERPRINT\n", "system/etc/empty" to "", "system/etc/neutral.conf" to "SYNTHETIC conf\n")
private val inventory = """
    path type mode uid gid label capability size sha256 target
    . d 0755 0 0 neutral_root 0x0 - - -
    bin l 0644 0 0 neutral_root 0x0 - - /system/bin
    init.environ.rc f 0640 0 0 neutral_root 0x0 15 @init.environ.rc -
    lost+found d 0700 0 0 neutral_root 0x0 - - -
    odm d 0755 0 0 neutral_other 0x0 - - -
    system d 0755 0 0 neutral_file 0x0 - - -
    system/bin d 0751 0 2000 neutral_file 0x0 - - -
    system/bin/alias l 0755 0 2000 neutral_file 0x0 - - tool
    system/bin/tool f 0750 0 2000 neutral_tool 0xc0 15 @system/bin/tool -
    system/build.prop f 0600 0 0 neutral_file 0x0 73 @system/build.prop -
    system/etc d 0755 0 0 neutral_file 0x0 - - -
    system/etc/empty f 0600 0 0 neutral_file 0x0 0 @system/etc/empty -
    system/etc/neutral.conf f 0644 1000 1001 neutral_file 0x0 15 @system/etc/neutral.conf -
""".trimIndent().replace(Regex("neutral_\\w+")) { "u:object_r:${it.value}:s0" }.replace(Regex("@(\\S+)")) { digest(files.getValue(it.groupValues[1])) }.replace(' ', '\t') + "\n"

private class Row(var name: String, var size: Long, var sha256: String)

/** The numbers of a row of .ninja_log. The time of its output follows from the run and the end. */
private class Log(var start: Long, var end: Long, var run: Long, val output: String) {
    val time get() = run + end * MILLI
}

/** One build before it is written. A case changes a part, and everything that follows from that part follows. */
private class Build(fixture: ByteArray) {
    val numbers = Ext4Reader(PaxReaderArray(fixture)).read().names.associate { it.path to it.inode.number.toInt() }
    /** The second packing is the image of the fixture. The base is the same with other times and something behind it. */
    var second = fixture.clone()
    var system = fixture.clone().also { raw ->
        Ext4Edit(raw, numbers).run {
            for (at in listOf(0x2c, 0x30, 0x40, 0x108)) int(head(at), 1_000_000_000 + at)
            for (path in numbers.keys) for (at in listOf(8, 12, 16, 144)) int(inode(path) + at, 1_000_000_007 + at)
        }
    }
    var tail = ByteBuffer.allocate(4096).also { it.put(4032, "AVBf".toByteArray()).putInt(4036, 1).putInt(4040, 0).putLong(4044, fixture.size.toLong()) }.array()
    fun second(change: Ext4Edit.() -> Unit) = Ext4Edit(second, numbers).change()
    fun both(change: Ext4Edit.() -> Unit) = listOf(system, second).forEach { Ext4Edit(it, numbers).change() }

    val systemRows = rows("system/", "/")
    val rootRows = rows("", "/root/").filter { !it.name.startsWith("/root/system") }.toMutableList()
    val list = Log(1000, 2000, RUN, "installed-files.json")
    val top = Log(10, 20, RUN - HOUR, "installed-files-root.json")
    val packed = Log(2000, 9000, RUN + 3 * MILLI, "obj/PACKAGING/systemimage_intermediates/system.img")
    val copy = Log(9000, 9100, RUN - 5 * MILLI, "system.img")
    val logs = mutableListOf(Log(1000, 2000, RUN - HOUR, "installed-files.json"), top, list, packed, copy)
    var head = "# ninja log v5"
    var infoTime = RUN + 2100 * MILLI
    var labelTime = RUN - HOUR
    /** A line more in the synthetic packer. */
    var packer = ""
    var info = "avb_system_add_hashtree_footer_args=--hash_algorithm sha256 --prop com.android.build.system.os_version:0 --prop com.android.build.system.fingerprint:$FINGERPRINT --rollback_index 1\n" +
        "fs_type=ext4\nroot_dir=/out/$PLACE/root\nsystem_selinux_fc=/out/$LABELS\n"
    var sources = sourceRows.joinToString("\n", postfix = "\n")
    /** What BASE_INFO.txt says, if it is not the truth. */
    var pinnedImage: String? = null
    var pinnedSource: String? = null

    /** The files of the staged tree. */
    val contents = files.toMutableMap()

    private fun rows(below: String, above: String) = files.filterKeys { it.startsWith(below) }.map { (path, text) ->
        val content = text.removePrefix("->")
        Row(above + path, content.length.toLong(), digest(content))
    }.toMutableList()
}

private val said = "ro.build.product=$PRODUCT\nro.product.cpu.abi=arm64-v8a\nro.build.version.incremental=neutral.1\n"
/** The same build, whose build.prop goes on with [more]. */
private fun Build.saying(more: String) {
    val (path, text) = "system/build.prop" to files.getValue("system/build.prop") + more
    both { int(inode(path) + 4, text.length); text(block(path) * 4096, text) }
    systemRows.replaceAll { if (it.name == "/$path") Row(it.name, text.length.toLong(), digest(text)) else it }
    contents[path] = text
}

/** [second] is what the synthetic packer copies, and [seen] is where it says how it was called. */
private class Places(val build: Path, val sources: Path, val second: Path, val seen: Path, val pin: LayerGround) {
    fun at(name: String): Path = build.resolve(name)
    val stage: Path get() = at("$PLACE/system")
}

private class BaseLab(module: Path, private val scratch: Path) {
    val registry: Path = module.resolve("registry.toml")
    private val fixture = GZIPInputStream(Files.newInputStream(module.resolve("src/packagingTest/buildout/base.img.gz"))).use { it.readAllBytes() }.also {
        val named = Regex("(?m)^([0-9a-f]{64}) {2}base\\.img$").find(Files.readString(module.resolve("src/packagingTest/buildout/MANIFEST.txt")))
        check(digest(it) == named!!.groupValues[1]) { "the synthetic image differs from its manifest" }
    }
    private var serial = 0
    var refused = 0
    fun fresh(): Path = Files.createDirectory(scratch.resolve("case${serial++}"))

    fun write(change: Build.() -> Unit = {}): Places {
        val build = Build(fixture).apply(change)
        val top = fresh()
        val out = top.resolve("out")
        val old = RUN - HOUR
        fun put(name: String, bytes: ByteArray, time: Long = old) {
            val path = out.resolve(name)
            Files.createDirectories(path.parent)
            Files.write(path, bytes)
            touch(path, time)
        }
        fun list(name: String, rows: List<Row>, log: Log) {
            val text = rows.joinToString(",\n", "[\n", "\n]\n") { "  {\n    \"SHA256\": \"${it.sha256}\",\n    \"Name\": \"${it.name}\",\n    \"Size\": ${it.size}\n  }" }
            put("$PLACE/$name.json", text.toByteArray(), log.time - 200 * MILLI)
            put("$PLACE/$name.txt", "SYNTHETIC\n".toByteArray(), log.time)
        }
        val image = build.system + build.tail
        put("$PACKAGING/system.img", image, build.packed.time)
        put("$PLACE/system.img", image, build.copy.time)
        list("installed-files", build.systemRows, build.list)
        list("installed-files-root", build.rootRows, build.top)
        put("$PACKAGING/system_image_info.txt", build.info.toByteArray(), build.infoTime)
        put(LABELS, "SYNTHETIC labels\n".toByteArray(), build.labelTime)
        val seen = Files.createDirectory(top.resolve("seen"))
        val second = Files.write(top.resolve("second.img"), build.second)
        val tools = toolNames.associateWith { "SYNTHETIC $it\n" } + ("build_image" to "#!/bin/sh\n# SYNTHETIC build_image\nset -eu\nprintf '%s\\n' \"$@\" > $seen/arguments\nenv | sort > $seen/environment\n" +
            "pwd > $seen/place\ncat \"$2\" > $seen/orders\n${build.packer}\ncat $second > \"$3\"\n")
        for ((tool, text) in tools) put("host/linux-x86/bin/$tool", text.toByteArray())
        Files.setPosixFilePermissions(out.resolve("host/linux-x86/bin/build_image"), PosixFilePermissions.fromString("rwxr-xr-x"))
        put(".ninja_log", (listOf(build.head, "1\t2\t3\t/out/another.img\tabc") + build.logs.map { "${it.start}\t${it.end}\t${it.time}\t/out/$PLACE/${it.output}\tabcdef0123456789" }).joinToString("\n", postfix = "\n").toByteArray())
        put("BASE_INFO.txt", "${build.pinnedImage ?: digest(image)}  system.img\nsource neutral/base ${build.pinnedSource ?: digest(build.sources)}\n".toByteArray(), build.copy.time + HOUR)
        for (directory in listOf("root/odm", "root/system", "system/bin", "system/etc")) Files.createDirectories(out.resolve("$PLACE/$directory"))
        for ((path, text) in build.contents) {
            val place = out.resolve("$PLACE/" + if (path.startsWith("system/")) path else "root/$path")
            if (text.startsWith("->")) Files.createSymbolicLink(place, Path.of(text.drop(2))) else Files.writeString(place, text)
        }
        for (name in listOf("root", "system")) Files.walk(out.resolve("$PLACE/$name")).use { all -> all.forEach { touch(it, old) } }
        return Places(out, Files.writeString(top.resolve("sources.txt"), build.sources), second, seen,
            LayerGround("neutral", digest(image), digest(build.sources), PRODUCT))
    }

    fun touch(path: Path, time: Long) = FileTime.from(time, NANOSECONDS).let { Files.getFileAttributeView(path, BasicFileAttributeView::class.java, NOFOLLOW_LINKS).setTimes(it, it, null) }

    fun run(places: Places, pin: LayerGround = places.pin, destination: Path = places.build.resolveSibling("records")): Path {
        BaseRecords(BaseBuild(places.build, PRODUCT), pin, places.sources, destination).write()
        return destination
    }

    /** [change] makes another build, and [after] damages the written one. A refusal leaves nothing, and its text never has the path. */
    fun refuse(issue: BaseIssue, where: String, path: String? = null, change: Build.() -> Unit = {}, pin: LayerGround.() -> LayerGround = { this }, after: (Places) -> Unit = {}) {
        val places = write(change)
        after(places)
        val before = Files.list(places.build.parent).use { all -> all.map { it.name }.toList() }.toSet()
        val e = runCatching { run(places, places.pin.pin()) }.exceptionOrNull()
        check(e is BaseRefused && e.issue == issue && where in e.where && e.relativePath == path && (path == null || path.length < 4 || path !in e.message!!)) { "expected $issue $where $path, got ${e ?: "records"} ${(e as? BaseRefused)?.relativePath.orEmpty()}" }
        check(Files.list(places.build.parent).use { all -> all.map { it.name }.toList() }.toSet() == before) { "a refusal left something behind" }
        refused++
    }
}

private val cases: Map<String, BaseLab.() -> Unit> = linkedMapOf(
    "sound" to {
        val places = write()
        val result = run(places)
        val names = Files.walk(result).use { all -> all.filter { Files.isRegularFile(it) }.map { "${result.relativize(it)}" }.toList() }.toSet()
        check(names == setOf("inventory.tsv", "sources.tsv", "provenance.tsv", "ninja-rows.tsv", "origin.tsv", "capabilities.tsv")) { "$names" }
        fun text(name: String) = Files.readString(result.resolve(name))
        check(text("inventory.tsv") == inventory) { text("inventory.tsv") }
        val sources = "dockerfile\t${hex.reversed()}\nmanifest\t$hex\npatch/neutral/0001-one.patch\t${digest("one")}\npatch/other-set/0001-two.patch\t${digest("two")}\n"
        check(text("sources.tsv") == "name\trevision\n$sources") { text("sources.tsv") }
        val origin = text("origin.tsv").trimEnd().lines().map { it.split('\t') }
        check(origin.take(2) == listOf(listOf("name", "sha256", "proves"), listOf("BUILD_STAGE", "-", "-")) && origin.drop(2).map { it[0] }.let { it == it.sorted() })
        val evidence = origin.drop(2).associate { it[0] to it[1] }
        check(evidence["inventory"] == digest(inventory) && evidence["sources"] == digest(sources))
        // Every record with the digest of its own file, and no record beside these.
        fun of(name: String) = digest(Files.readAllBytes(places.at(name)))
        val records = mapOf("build-list" to of("$PLACE/installed-files.json"), "build/installed-files-root.json" to of("$PLACE/installed-files-root.json"), "build/ninja-rows.tsv" to digest(text("ninja-rows.tsv")),
            "build/second-packing" to digest(Files.readAllBytes(places.second)), "build/system_image_info.txt" to of("$PACKAGING/system_image_info.txt"), 
            "derived/provenance.tsv" to digest(text("provenance.tsv")), "file/init.environ.rc" to digest(files.getValue("init.environ.rc")))
        check(evidence - "inventory" - "sources" == records) { "$evidence" }
        check(text("ninja-rows.tsv").lines().size == 5 && "\t${RUN + 2000 * MILLI}\t/out/$PLACE/installed-files.json\t" in text("ninja-rows.tsv")) { "the last row of the log counts" }
        // Every column of every node has a record: 13 nodes, 5 files and 2 links, one of each beside the system directory.
        val proofs = text("provenance.tsv").trimEnd().lines().drop(1).map { it.split('\t') }
        fun sum(columns: String) = proofs.filter { it[0] == columns }.sumOf { it[1].toInt() }
        val named = mapOf("installed-files.json" to records["build-list"], "installed-files-root.json" to records["build/installed-files-root.json"], "system and root" to "-", "second packing" to records["build/second-packing"],
            LABELS to of(LABELS), ".ninja_log" to records["build/ninja-rows.tsv"], "system_image_info.txt" to records["build/system_image_info.txt"], "BASE_INFO.txt" to of("BASE_INFO.txt"),
            "text of the source key" to digest(Files.readAllBytes(places.sources))) + toolNames.associate { "host/linux-x86/bin/$it" to of("host/linux-x86/bin/$it") }
        check(proofs.associate { it[2] to it[3] } == named && proofs.groupBy { it[2] }.values.all { rows -> rows.map { it[3] }.distinct().size == 1 }) { "$proofs" }
        check(sum("path type") == 13 && sum("size sha256") == 5 && sum("target") == 2 && sum("mode uid gid label capability") == 13) { "$proofs" }
        // 4 times of the superblock and 4 of 13 inodes, and every byte of a time counts once.
        check(proofs.single { it[2] == "second packing" }[4].contains(" in 56 fields, all of them times")) { "$proofs" }
        check(text("capabilities.tsv") == "path\tpermitted\tsource\nsystem/bin/tool\t0xc0\tfound in the image and in the second packing\n") { text("capabilities.tsv") }
        // The module reads them as the records of the base.
        val four = fresh().also { to -> for (name in PackBase.names) Files.copy(result.resolve(name), to.resolve(name)) }
        check(PackBase.load(four, places.pin).run { own == null && this.origin == InventoryOrigin.BUILD_STAGE && nodes.size == 13 })
    },
    // An Android build does not repeat byte for byte. Whoever has another image than the recorded one has a base of his own, and its directory is all that an image needs.
    "own" to {
        val places = write { saying(said) }
        val recorded = LayerGround("neutral", digest("another image"), digest("other sources"), PRODUCT)
        val result = run(places, recorded)
        val names = setOf("inventory.tsv", "sources.tsv", "provenance.tsv", "ninja-rows.tsv", "origin.tsv", "capabilities.tsv", "base.tsv", "system.img", "installed-files.json")
        check(Files.list(result).use { all -> all.map { it.name }.toList() }.toSet() == names) { "$names" }
        check(digest(Files.readAllBytes(result.resolve("system.img"))) == places.pin.image && Files.readString(result.resolve("installed-files.json")) == Files.readString(places.at("$PLACE/installed-files.json")))
        check(Files.readString(result.resolve("base.tsv")) == "base\timage\tsource\tproduct\tabi\tstamp\nneutral\t${places.pin.image}\t${places.pin.source}\t$PRODUCT\tarm64-v8a\tneutral.1\n")
        val own = SelfBase.load(result)
        check(PackBase.load(result, own.ground, own).run { origin == InventoryOrigin.SELF_BUILD && nodes.size == 13 })
        // The recorded base itself needs none of that, and one that does not say what it is cannot stand in for it.
        check(Files.notExists(run(places, destination = places.build.resolveSibling("recorded")).resolve("base.tsv")))
        for (lost in said.trimEnd().lines()) check((runCatching { run(write { saying(said.replace("$lost\n", "")) }, recorded) }.exceptionOrNull() as? SelfRefused)?.run { issue == SelfIssue.PROPERTY && lost.substringBefore('=') in where } == true) { lost }
        refused += 3
    },
    // The one table of the bases in the module, and the one that says which base a model has.
    "bases" to {
        val module = registry.parent
        val tables = LayerTables.load(module.resolve("layer"))
        check(tables.models.values.all { it.base == tables.bases[it.base.name] } && tables.models.getValue("g0111").base.name == "arm64" && tables.bases.getValue("arm64").product == "generic_arm64") { "${tables.bases}" }
        val head = "layer-bases\t2\nbase\timage\tsource\tproduct\tpublished\tabi\tuffd\n"
        val sound = "${head}one\t${hex.reversed()}\t$hex\tneutral\t-\tarm64\tyes\n"
        val layer = fresh()
        Files.writeString(layer.resolve("models.tsv"), "layer-models\t2\nmodel\tkey\tvalue\ng0001\trecipe\tneutral\ng0001\tbase\tone\n")
        Files.writeString(layer.resolve("questions.tsv"), "layer-questions\t2\nquestion\trecipe\twhen\ttimes\n")
        Files.writeString(layer.resolve("left.tsv"), "layer-left\t2\nrecipe\twhen\tstate\twhat\n")
        fun load(text: String) = Files.writeString(layer.resolve("bases.tsv"), text).let { LayerTables.load(layer).bases }
        check(load(sound) == mapOf("one" to LayerGround("one", hex.reversed(), hex, "neutral", abi = "arm64", uffd = true)))
        val second = "two\t${digest("image")}\t${digest("two")}\tneutral\t-\tarm32\tno\n"
        check(load(sound + second).keys == setOf("one", "two"))
        for ((where, text) in listOf("last line end" to sound.trimEnd(), "needs base image source product" to sound.replace("source\tproduct", "product\tsource"), "g0001 base" to head, "line 3" to sound.replace("one", "One"),
            "line 3" to sound.replace("neutral", "../neutral"), "line 3" to sound.replace(hex, hex.drop(1)), "line 3" to sound.replace("\tneutral", ""), "line 4" to sound + "\n", "base twice" to sound + second.replace("two", "one"),
            "source twice" to sound + second.replace(digest("two"), hex), "image twice" to sound + second.replace(digest("image"), hex.reversed()))) {
            val e = runCatching { load(text) }.exceptionOrNull()
            check(e is LayerRefused && where in e.message.orEmpty()) { "$where $e" }
            refused++
        }
    },
    // No record has a replacement, and none is read through a link.
    "missing" to {
        val records = toolNames.map { "host/linux-x86/bin/$it" } + listOf(".ninja_log", "BASE_INFO.txt",
            "$PLACE/installed-files.json", "$PLACE/installed-files-root.json", "$PLACE/installed-files.txt", "$PLACE/system.img", "$PACKAGING/system.img", "$PACKAGING/system_image_info.txt", LABELS)
        for (name in records) {
            refuse(MISSING, name) { Files.delete(it.at(name)) }
            refuse(LINKED, name) { val file = it.at(name); Files.createSymbolicLink(file, Files.move(file, it.build.resolveSibling("moved"))) }
        }
        for (name in listOf("system", "root")) refuse(MISSING, "$PLACE/$name") { Files.move(it.at("$PLACE/$name"), it.at("moved")) }
        refuse(MISSING, "build.prop", after = { Files.move(it.stage.resolve("build.prop"), it.at("moved")) })
        val places = write()
        for (product in listOf("another", "../neutral")) check((runCatching { BaseBuild(places.build, product) }.exceptionOrNull() as BaseRefused).issue in setOf(MISSING, BUILD))
        check((runCatching { BaseBuild(Files.createSymbolicLink(places.build.resolveSibling("link"), places.build), PRODUCT) }.exceptionOrNull() as BaseRefused).issue == BUILD)
    },
    "log" to {
        refuse(FORM, ".ninja_log", change = { head = "# ninja log v4" })
        for (row in listOf("installed-files.json", "installed-files-root.json", "obj/PACKAGING/systemimage_intermediates/system.img", "system.img"))
            refuse(LOG_ROW, "no row of $row", change = { logs.removeAll { it.output == row } })
        // The list of an earlier run beside the image of a later one, and the other way round.
        refuse(LOG_RUN, "and the image are of different runs", change = { list.run -= HOUR })
        refuse(LOG_RUN, "and the image are of different runs", change = { packed.run -= HOUR })
        refuse(LOG_RUN, "the copy of the image are of different runs", change = { copy.run += HOUR })
        // A run that was stopped at once and begun again, and two builds that follow each other in one directory.
        for (apart in listOf(3_000 * MILLI, HOUR / 6)) {
            refuse(LOG_RUN, "and the image are of different runs", change = { list.run -= apart })
            refuse(LOG_RUN, "and the image are of different runs", change = { packed.run += apart })
            refuse(LOG_RUN, "the copy of the image are of different runs", change = { copy.run += apart })
        }
        refuse(LOG_ORDER, "do not follow", change = { list.end = 2001 })
        refuse(LOG_ORDER, "installed-files-root.json is newer", change = { top.run = RUN + HOUR })
        for ((name, where) in listOf("$PLACE/installed-files.txt" to "installed-files.json", "$PLACE/installed-files-root.txt" to "installed-files-root.json", "$PACKAGING/system.img" to "the image is", "$PLACE/system.img" to "the copy of the image is"))
            refuse(LOG_TIME, where) { touch(it.at(name), RUN + 20_000 * MILLI) }
        refuse(LOG_TIME, "installed-files.json") { touch(it.at("$PLACE/installed-files.json"), RUN + 2001 * MILLI) }
        refuse(INFO_TIME, "system_image_info.txt", change = { infoTime = RUN - HOUR })
        refuse(INFO_TIME, "system_image_info.txt", change = { infoTime = RUN + 9100 * MILLI })
        refuse(CONTEXTS_NEWER, "labels", change = { labelTime = RUN + 9100 * MILLI })
        // The image was ready at 9003.
        for (tool in toolNames) refuse(TOOL_NEWER, "$tool is newer") { touch(it.at("host/linux-x86/bin/$tool"), RUN + 9004 * MILLI) }
        run(write().also { for (tool in toolNames) touch(it.at("host/linux-x86/bin/$tool"), RUN + 9003 * MILLI) })
    },
    "identity" to {
        refuse(FORM, "no root_dir", change = { info = info.replace("root_dir=", "top=") })
        refuse(FORM, "root_dir", change = { info = info.replace("$PLACE/root", "target/product/other/root") })
        refuse(FORM, "leads out", change = { info = info.replace("/out/$LABELS", "/out/../labels") })
        refuse(FORM, "fs_type", change = { info = info.replace("fs_type=ext4", "fs_type=erofs") })
        refuse(FORM, "names no fingerprint", change = { info = info.replace("system.fingerprint:", "system.print:") })
        // The orders of another build. The image does not have its UUID.
        refuse(UUID_DIFFERENT, "UUID", change = { info = info.replace("NONE/1:", "NONE/2:") })
        refuse(IDENTITY, "build.prop", after = { val file = it.stage.resolve("build.prop"); Files.writeString(file, Files.readString(file).replace("NONE/1:", "NONE/2:")) })
        check("${BaseBuild.uuid(FINGERPRINT)}" == "23d582f2-260c-515d-a11d-a420a619aea9")
    },
    "image" to {
        refuse(IMAGE_DIFFERENT, "not the image of BASE_INFO.txt", change = { saying(said); pinnedImage = "0".repeat(64) })
        fun flip(file: Path, at: Int) { val time = Files.getLastModifiedTime(file); Files.write(file, Files.readAllBytes(file).also { it[at] = (it[at] + 1).toByte() }); Files.setLastModifiedTime(file, time) }
        refuse(IMAGE_DIFFERENT, "not the image of BASE_INFO.txt") { flip(it.at("$PLACE/system.img"), 200_000) }
        refuse(IMAGE_DIFFERENT, "not a copy") { flip(it.at("$PACKAGING/system.img"), 200_000) }
        refuse(FORM, "BASE_INFO.txt", after = { Files.writeString(it.at("BASE_INFO.txt"), "${it.pin.image}  system.img\n") })
        refuse(IMAGE_TAIL, "no hash tree", change = { tail[4032] = 'X'.code.toByte() })
        refuse(IMAGE_TAIL, "no hash tree", change = { tail[4051]++ })
        refuse(IMAGE_TAIL, "something is behind", change = { tail = ByteArray(8) })
        run(write { tail = ByteArray(0) }) // an image without Android's own hash tree
    },
    "sources" to {
        refuse(SOURCE_KEY, "another source key than bases.tsv has for neutral", change = { pinnedSource = "0".repeat(64) })
        refuse(SOURCE_KEY, "another source key than bases.tsv has for neutral", pin = { copy(source = "0".repeat(64)) })
        refuse(SOURCE_KEY, "the text of the sources has another digest", after = { Files.writeString(it.sources, "${Files.readString(it.sources)}\n") })
        fun form(where: String, change: (String) -> String) = refuse(SOURCE_FORM, where, change = { sources = change(sources) })
        form("last line end") { it.trimEnd() }
        form("line 1 ") { it.replace("manifest ", "manifests ") }
        form("line 3 ") { it.replace("neutral/0001", "neutral/../0001") }
        form("line 2 ") { it.replaceFirst("dockerfile f", "dockerfile F") }
        form("twice or lacks one") { it.replace("dockerfile ${hex.reversed()}\n", "") }
        form("twice or lacks one") { it + "manifest $hex\n" }
    },
    // The image and a list that is not about it, in both directions.
    "lists" to {
        fun Build.row(name: String) = (systemRows + rootRows).single { it.name == name }
        refuse(LIST_FILE, "installed-files.json line", "system/bin/tool", change = { row("/system/bin/tool").sha256 = hex })
        refuse(LIST_FILE, "installed-files.json line", "system/bin/tool", change = { row("/system/bin/tool").size++ })
        refuse(LIST_LINK, "installed-files.json line", "system/bin/alias", change = { row("/system/bin/alias").sha256 = hex })
        refuse(LIST_FILE, "installed-files-root.json line", "init.environ.rc", change = { row("/root/init.environ.rc").sha256 = hex })
        refuse(LIST_LINK, "installed-files-root.json line", "bin", change = { row("/root/bin").sha256 = hex })
        refuse(LIST_LACKS, "no row for a file", "system/etc/empty", change = { systemRows.removeAll { it.name == "/system/etc/empty" } })
        refuse(LIST_LACKS, "no row for a link", "system/bin/alias", change = { systemRows.removeAll { it.name == "/system/bin/alias" } })
        refuse(LIST_LACKS, "installed-files-root.json has no row", "init.environ.rc", change = { rootRows.removeAll { it.name == "/root/init.environ.rc" } })
        refuse(LIST_EXTRA, "is not in the image", "/system/etc/more", change = { systemRows += Row("/system/etc/more", 0, digest("")) })
        refuse(LIST_EXTRA, "is not in the image", "/root/more", change = { rootRows += Row("/root/more", 0, digest("")) })
        refuse(LIST_EXTRA, "is not below its directory", "/vendor/etc/more", change = { systemRows += Row("/vendor/etc/more", 0, digest("")) })
        refuse(LIST_KIND, "is a directory in the image", "system/etc", change = { systemRows += Row("/system/etc", 0, digest("")) })
        // One file with two names, and a list that agrees with it.
        refuse(LIST_KIND, "second name", "system/etc/empty", change = {
            both {
                int(record("system/etc", "empty"), number("system/etc/neutral.conf"))
                short(inode("system/etc/neutral.conf") + 0x1a, 2)
                val bit = number("system/etc/empty") - 1
                val at = u32(group(4)) * 4096 + bit / 8
                byte(at, u8(at) and (1 shl bit % 8).inv())
            }
            val same = row("/system/etc/neutral.conf")
            row("/system/etc/empty").run { size = same.size; sha256 = same.sha256 }
        })
    },
    "stage" to {
        val old = RUN - HOUR
        fun Places.add(name: String, make: (Path) -> Unit) { val path = at("$PLACE/$name"); make(path); touch(path, old); touch(path.parent, old) }
        fun Places.drop(name: String) { Files.delete(at("$PLACE/$name")); touch(at("$PLACE/$name").parent, old) }
        refuse(STAGE_EXTRA, "the image lacks", "system/etc/more") { it.add("system/etc/more", Files::createFile) }
        refuse(STAGE_EXTRA, "the image lacks", "vendor") { it.add("root/vendor", Files::createDirectory) }
        refuse(STAGE_LACKS, "lacks a node", "system/etc/empty") { it.drop("system/etc/empty") }
        refuse(STAGE_LACKS, "lacks a node", "odm") { it.drop("root/odm") }
        refuse(STAGE_KIND, "another kind of node than", "system/etc/empty") { it.drop("system/etc/empty"); it.add("system/etc/empty", Files::createDirectory) }
        refuse(STAGE_SIZE, "another length", "system/etc/empty") { it.drop("system/etc/empty"); it.add("system/etc/empty") { path -> Files.writeString(path, "x") } }
        refuse(STAGE_TARGET, "another target", "system/bin/alias") { it.drop("system/bin/alias"); it.add("system/bin/alias") { path -> Files.createSymbolicLink(path, Path.of("empty")) } }
        refuse(STAGE_KIND, "twice", "system/bin") { it.add("root/system/bin", Files::createDirectory) }
        refuse(STAGE_NEWER, "changed after", "system/etc/neutral.conf") { touch(it.stage.resolve("etc/neutral.conf"), RUN + 9004 * MILLI) }
        refuse(STAGE_NEWER, "changed after", "system/bin/alias") { touch(it.stage.resolve("bin/alias"), RUN + HOUR) }
    },
    // Everything that no record of the build says: modes, owners, labels and capabilities.
    "packing" to {
        fun ByteArray.find(text: ByteArray) = (0..size - text.size).single { at -> text.indices.all { this[at + it] == text[it] } }
        refuse(PACKING_SAME, "same time as the image", change = { second = system.clone() })
        // A copy with another time in its superblock, and one node that was not made again.
        refuse(PACKING_SAME, "a node of the second packing", "", change = { second = system.clone(); second { flip(head(0x108)) } })
        refuse(PACKING_SAME, "a node of the second packing", "system/etc/neutral.conf", change = { second { int(inode("system/etc/neutral.conf") + 144, 1_000_000_007 + 144) } })
        for ((path, at) in listOf("system/bin/tool" to 0, "system/etc" to 0, "system/etc/neutral.conf" to 2, "system/etc/neutral.conf" to 0x18))
            refuse(PACKING_NODE, "another node", path, change = { second { short(inode(path) + at, u16(inode(path) + at) xor 1) } })
        refuse(PACKING_NODE, "another node", "system/bin/tool", change = { second.find("u:object_r:neutral_tool:s0".toByteArray()).let { second[it + 11] = 'N'.code.toByte() } })
        refuse(PACKING_NODE, "another node", "system/bin/tool", change = { second.find(byteArrayOf(1, 0, 0, 2, 0xc0.toByte())).let { second[it + 4] = 0x40 } })
        refuse(PACKING_NODE, "another node", "system/etc/neutral.conf", change = { second { flip(block("system/etc/neutral.conf") * 4096) } })
        // A byte that no node shows: the name of the volume, the last free block, the end of a block behind its file, the flags of an inode's version.
        refuse(PACKING_BYTES, "byte ${1024 + 0x78}", change = { second { flip(head(0x78)) } })
        refuse(PACKING_BYTES, "byte 262143", change = { second[262143] = 1 })
        refuse(PACKING_BYTES, "is no time", change = { second { flip(block("system/bin/tool") * 4096 + 4095) } })
        refuse(PACKING_BYTES, "is no time", change = { second { int(inode("system/bin/tool") + 0x64, 7) } })
        // The same places as in an inode, but behind the table: in the first block after it and in the last one of the image.
        for (block in listOf(6, 63)) for (at in listOf(8, 144)) refuse(PACKING_BYTES, "byte ${block * 4096 + 2048 + at} ", change = { second { check(u32(group(8)) + 2 == 6); byte(block * 4096 + 2048 + at, 1) } })
        // Every word of an inode that is not in use, so the reader of the nodes sees none of them. Neighbours of the times in the superblock too.
        fun Build.free() = numbers.values.max() + 1
        val times = listOf(8, 12, 16, 132, 136, 140, 144, 148)
        for (at in (0 until 256 step 4) - times.toSet()) refuse(PACKING_BYTES, "is no time", change = { second { int(inode(free()) + at, 7) } })
        run(write { second { for (at in times) int(inode(free()) + at, 7) } })
        for (at in listOf(0x34, 0x44, 0x104, 0x10c)) refuse(PACKING_BYTES, "byte ${1024 + at} ", change = { second { flip(head(at)) } })
        refuse(PACKING_FORM, "another length", change = { second += ByteArray(4096) })
    },
    // The program that packs again is the one of the build, and it gets the orders of the build.
    "packer" to {
        val places = write { info += "avb_avbtool=avbtool\nother=a=b /out/x\nskip_fsck=true\n" }
        run(places)
        fun seen(name: String) = Files.readString(places.seen.resolve(name)).trimEnd().lines()
        val work = Path.of(seen("place").single())
        check(work.parent == places.build.parent && work.name.startsWith(".records.baserecords-") && Files.notExists(work)) { "$work" }
        check(seen("arguments") == listOf("${places.stage}", "$work/info.txt", "$work/system.img", "${places.stage}")) { "${seen("arguments")}" }
        check(seen("orders") == listOf("fs_type=ext4", "root_dir=${places.build}/$PLACE/root", "system_selinux_fc=${places.build}/$LABELS", "other=a=b /out/x", "skip_fsck=true", "fingerprint=$FINGERPRINT")) { "${seen("orders")}" }
        check(seen("environment").filter { !it.startsWith("PWD=") && !it.startsWith("_=") && !it.startsWith("OLDPWD=") && !it.startsWith("SHLVL=") } ==
            listOf("HOME=$work/tmp", "LC_ALL=C.UTF-8", "PATH=${places.build}/host/linux-x86/bin:/usr/bin:/bin", "TMPDIR=$work/tmp", "TZ=UTC")) { "${seen("environment")}" }
        refuse(PACKER_FAILED, "build_image ended with 3", change = { packer = "exit 3" })
        refuse(PACKER_FAILED, "build_image wrote no image", change = { packer = "exit 0" })
        refuse(MISSING, "build_image is not executable") { Files.setPosixFilePermissions(it.at("host/linux-x86/bin/build_image"), PosixFilePermissions.fromString("rw-r--r--")) }
        refuse(STAGE_UNREADABLE, "as the user of the build", "system/etc/neutral.conf") { Files.setPosixFilePermissions(it.stage.resolve("etc/neutral.conf"), emptySet()) }
        // What a packer leaves when it stops can be closed for its owner too.
        refuse(PACKER_FAILED, "build_image ended with 4", change = { packer = "mkdir -p \"\$TMPDIR/a/b\"; chmod 0 \"\$TMPDIR/a/b\"; chmod 500 \"\$TMPDIR/a\"; exit 4" })
        // A packer that writes in the build.
        refuse(STAGE_NEWER, "changed after", "system/etc/neutral.conf", change = { packer = "touch \"$1/etc/neutral.conf\"" })
        refuse(STAGE_KIND, "changed while", change = { packer = "ln -s x \"$1/etc/more\"; touch -h -d @1600000000 \"$1/etc/more\" \"$1/etc\"" })
        refuse(LOG_TIME, "installed-files.json", change = { packer = "touch \"$1/../installed-files.json\"" })
    },
    "label" to {
        // Both packings agree in a node without any attribute.
        refuse(LABEL, "without a label", "system/etc/empty", change = { both { val start = inode("system/etc/empty") + 128; for (at in start + u16(start) until start + 128) byte(at, 0) } })
    },
    "capability" to {
        // Both packings agree in a set that a mask alone cannot say: an inheritable bit, then no effective bit.
        for ((at, value) in listOf(8 to 1, 0 to 0)) refuse(CAPABILITY, "a mask alone", "system/bin/tool", change = {
            for (raw in listOf(system, second)) {
                val start = (0..raw.size - 5).single { raw[it] == 1.toByte() && raw[it + 3] == 2.toByte() && raw[it + 4] == 0xc0.toByte() && raw[it + 1] == 0.toByte() && raw[it + 2] == 0.toByte() }
                raw[start + at] = value.toByte()
            }
        })
    },
    "destination" to {
        val places = write()
        fun refusal(destination: Path) = (runCatching { run(places, destination = destination) }.exceptionOrNull() as? BaseRefused)?.issue
        val occupied = Files.createDirectory(places.build.resolveSibling("records"))
        check(refusal(occupied) == DESTINATION && Files.list(occupied).use { it.count() } == 0L)
        check(refusal(Path.of("records")) == DESTINATION && refusal(places.build.resolveSibling("none/records")) == DESTINATION && refusal(places.at("records")) == DESTINATION)
        check(Files.notExists(places.at("records")))
        refused += 4
    },
)

/** Arguments: module directory, private scratch directory, "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 3)
    val names = if (args[2] == "all") cases.keys.toList() else args[2].split(',')
    require(names.distinct().size == names.size && names.all { it in cases }) { "BLOCKED: no matching cases of the base records" }
    val lab = BaseLab(Path.of(args[0]).toRealPath(), Path.of(args[1]).toRealPath())
    // One failed case must not hide what the others found.
    val (failed, passed) = names.partition { name ->
        val result = runCatching { cases.getValue(name)(lab) }
        println("BASE RECORDS ${if (result.isSuccess) "PASS" else "FAIL"} $name ${result.exceptionOrNull()?.let { e -> "$e at ${e.stackTrace.filter { "BaseRecordsTest" in it.className }.take(4).map { it.lineNumber }}" }.orEmpty()}")
        result.isFailure
    }
    check(failed.isEmpty()) { "BASE RECORDS failed=$failed" }
    println("BASE RECORDS cases=${names.size} refused=${lab.refused} SYNTHETIC build, no file of a real one, NOT_GRANTED")
    GateReceipt.asked()?.write(cases.keys, passed)
}
