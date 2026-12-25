// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.published

import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.Security
import java.util.zip.ZipFile
import org.lumen.imageplan.PackageIdentity
import org.lumen.imageplan.StandIns
import org.lumen.imageplan.digest
import org.lumen.imageplan.systemlayer.LayerPackages
import org.lumen.imageplan.systemlayer.LayerTag
import org.lumen.imageplan.systemlayer.LayerWord
import org.lumen.imageplan.teachingModule
import org.lumen.tracks.gateproof.GateReceipt
import org.lumen.tracks.imageanswers.ImageAnswer
import org.lumen.tracks.largeio.LargeFile
import org.lumen.tracks.paxreader.PackedLab
import org.lumen.tracks.paxreader.PaxReaderProfile
import org.lumen.tracks.paxreader.PaxReaderType
import org.lumen.tracks.paxreader.readPaxReaderImage

// Lost files and every other kind of difference, planted into neutral lists. The images are the golden ones of the EROFS reader, and the packages and the
// delivery are made here. No published image, no APK and no file of a base.
private const val PAIR = "eye000-v1.0.1"
/** A package of this project and one of the base. */
private const val PROJECTOR = "system/priv-app/LumenProjector/LumenProjector.apk"
private const val BASE = "system/priv-app/Neutral/Neutral.apk"
private const val PROPERTIES = "system/product/etc/build.prop"
private const val SYSTEM = "u:object_r:system_file:s0"

/** A sound neutral image, and what a case changes in it. */
private class Neutral {
    val files = linkedMapOf("system/bin/tool" to "tool", "system/etc/neutral.conf" to "kept")
    val links = linkedMapOf("bin" to "/system/bin")
    /** Those without anything in them. All others follow from the files. */
    val directories = mutableListOf("mnt")
    val packages = linkedMapOf(PROJECTOR to linkedMapOf("classes.dex" to "program", "res/a.xml" to "a"), BASE to linkedMapOf("classes.dex" to "repaired", "AndroidManifest.xml" to "manifest"))
    val versions = linkedMapOf(PROJECTOR to PackageIdentity("org.lumen.neutral", 112, "1.0.12"), BASE to PackageIdentity("com.neutral", 34, "14"))
    val properties = linkedMapOf(PROPERTIES to mutableListOf("ro.lumen.build_id=1", "ro.lumen.source_commit=abc", "ro.neutral=1"), "system/build.prop" to mutableListOf("ro.build.date=today"))
    /** Another mode than the usual one. */
    val modes = mutableMapOf<String, String>()

    fun list(): PublishedList {
        fun attributes(path: String, mode: String) = listOf(modes[path] ?: mode, "0", "0", SYSTEM, "0x0")
        val nodes = linkedMapOf<String, PublishedNode>()
        fun file(path: String, text: String) { nodes[path] = PublishedNode(PublishedNode.FILE, attributes(path, "0644"), text.length.toLong(), digest(text), null) }
        for ((path, text) in files) file(path, text)
        for ((path, target) in links) nodes[path] = PublishedNode(PublishedNode.LINK, attributes(path, "0777"), null, null, target)
        for ((path, entries) in packages) file(path, "$entries ${versions[path]}")
        for ((path, lines) in properties) file(path, "# neutral\n$lines")
        val above = nodes.keys.flatMap { path -> generateSequence(path.substringBeforeLast('/', "")) { it.substringBeforeLast('/', "") }.takeWhile { it.isNotEmpty() } }
        for (path in above + directories + ".") nodes[path] = PublishedNode(PublishedNode.DIRECTORY, attributes(path, "0755"), null, null, null)
        return PublishedList(nodes, packages.mapValues { (path, entries) -> PublishedPackage(entries.mapValues { it.value.length.toLong() to digest(it.value) }, versions[path]) }, properties)
    }
}

private class PublishedLab(val module: Path, private val fixtures: Path, private val scratch: Path) {
    private var serial = 0
    val packed by lazy { PackedLab(fixtures, fresh()) }
    val archives by lazy { LayerPackages(fresh()) }
    var named = 0

    fun fresh(): Path = Files.createDirectory(scratch.resolve("published${serial++}"))
    val real: List<PublishedRule> get() = PublishedRule.parse(Files.readString(module.resolve(PublishedRule.TABLE)))
    fun rules(vararg rows: String) = PublishedRule.parse((listOf(PublishedRule.header.joinToString("|")) + rows).joinToString("\n") { it.replace('|', '\t') })

    /** What is different after [after] against the image with [before]. Both lists go through their text. */
    fun compare(before: Neutral.() -> Unit = {}, rules: List<PublishedRule> = emptyList(), after: Neutral.() -> Unit): List<PublishedFinding> {
        val (old, new) = listOf(before, after).map { change -> PublishedList.parse(Neutral().apply(change).list().text()) }
        return PublishedCompare(old, new, rules, setOf(PublishedRule.EVERY, "eye000", "eye")) { it == PROJECTOR }.run()
    }

    /** Exactly these findings, each as its kind, path and entry. */
    fun expect(found: List<PublishedFinding>, vararg wanted: String) {
        val seen = found.map { "${it.kind.word} ${it.path} ${it.entry}" }
        check(seen.sorted() == wanted.sorted()) { "$seen" }
        named += wanted.size
    }

    fun refused(word: String, block: () -> Any?) = runCatching(block).exceptionOrNull().let { failure ->
        check(failure is IllegalArgumentException && word in "${failure.message}") { "$word: $failure" }
        named++
    }

    /** A package with this version in its manifest, and other entries beside it. */
    fun apk(code: Int, version: String, vararg entries: Pair<String, String>): Path {
        val manifest = LayerTag("manifest", listOf(LayerWord("versionCode", 0x0101021b, 0x10, null, code), LayerWord("versionName", 0x0101021c, 3, version), LayerWord("package", 0, 3, "org.lumen.neutral")), LayerTag("application", emptyList()))
        val bytes = ZipFile(archives.apk(manifest).toFile()).use { zip -> zip.getInputStream(zip.getEntry("AndroidManifest.xml")).use { it.readAllBytes() } }
        return archives.zip("neutral.apk", "AndroidManifest.xml" to bytes, *entries.map { (name, text) -> name to text.toByteArray() }.toTypedArray())
    }

    /** One package for all images: its archive has the time at which it was written. */
    private val base by lazy { apk(34, "14", "classes.dex" to "repaired") }

    /** What an image with one property file and one package has. */
    fun image(vararg properties: String): PublishedList {
        val text = properties.joinToString("") { "$it\n" }.toByteArray()
        val files = mapOf("system/build.prop" to text, BASE to Files.readAllBytes(base))
        val folders = files.keys.flatMap { path -> generateSequence(path.substringBeforeLast('/', "")) { it.substringBeforeLast('/', "") }.takeWhile { it.isNotEmpty() } }.toSet() + PublishedList.ROOT
        fun attributes(mode: String) = listOf(mode, "0", "0", SYSTEM, "0x0")
        return PublishedList(folders.associateWith { PublishedNode(PublishedNode.DIRECTORY, attributes("0755"), null, null, null) } +
            files.mapValues { (_, bytes) -> PublishedNode(PublishedNode.FILE, attributes("0644"), bytes.size.toLong(), digest(bytes), null) },
            mapOf(BASE to checkNotNull(PublishedRead.archive(base))), mapOf("system/build.prop" to properties.toList()))
    }

    /** The two rows of the summary of an image that the report reads. */
    fun summary(version: String, pair: String = PAIR) = ImageAnswer.read("pair\t$pair\nlayer-version\t$version\t202612220000\n")
}

private val cases = linkedMapOf<String, PublishedLab.() -> String>(
    // What an image can lose, and what nobody has asked for: the data files of the Projector, the commit of the sources, the repairs of the base and a version.
    "losses" to {
        check(compare { }.isEmpty())
        val data = (1..240).map { "assets/data/$it.bin" }
        val found = compare({ for (name in data) packages.getValue(PROJECTOR)[name] = name }) { }
        check(found.size == 240 && found.all { it.kind == PublishedKind.GONE_ENTRY && it.path == PROJECTOR && it.open } && found.map { it.entry }.toSet() == data.toSet())
        expect(compare { properties.getValue(PROPERTIES).removeIf { "source_commit" in it } }, "gone-line $PROPERTIES ro.lumen.source_commit")
        val repairs = compare { packages.getValue(BASE)["classes.dex"] = "as in the base" }
        expect(repairs, "base-entry $BASE classes.dex")
        expect(compare { versions[PROJECTOR] = PackageIdentity("org.lumen.neutral", 1, "1.0") }, "lower-version $PROJECTOR version")
        // Another program of a package of this project is what a release is for.
        val other = compare { packages.getValue(PROJECTOR)["classes.dex"] = "newer" }
        expect(other, "other-entry $PROJECTOR classes.dex")
        check(repairs.single().open && !other.single().open)
        // The real table has no word for any of them.
        check(compare(rules = real) {
            packages.getValue(PROJECTOR).remove("res/a.xml"); packages.getValue(BASE)["classes.dex"] = "as in the base"
            properties.getValue(PROPERTIES).removeIf { "source_commit" in it }; versions[PROJECTOR] = PackageIdentity("org.lumen.neutral", 1, "1.0")
        }.count { it.open } == 4)
        "named"
    },
    "paths" to {
        expect(compare { files.remove("system/etc/neutral.conf"); links.clear(); directories.clear() }, "gone-path system/etc/neutral.conf -", "gone-path bin -", "gone-path mnt -")
        expect(compare { files["system/etc/more/new.conf"] = "new"; directories += "odm" }, "new-path system/etc/more/new.conf -", "new-path odm -")
        // The same name, and something else behind it.
        expect(compare { files.remove("system/bin/tool"); links["system/bin/tool"] = "other" }, "gone-path system/bin/tool -", "new-path system/bin/tool -")
        expect(compare { modes["bin"] = "0644"; modes["system/bin/tool"] = "0755"; links["bin"] = "/bin"; files["system/etc/neutral.conf"] = "other" },
            "other-link bin attributes", "other-link bin target", "other-attributes system/bin/tool attributes", "other-content system/etc/neutral.conf -")
        "named"
    },
    "packages" to {
        expect(compare { packages.getValue(PROJECTOR)["res/b.xml"] = "b" }, "new-entry $PROJECTOR res/b.xml")
        expect(compare { versions[PROJECTOR] = PackageIdentity("org.lumen.neutral", 113, "1.0.13") }, "other-version $PROJECTOR version")
        for (after in listOf(null, PackageIdentity("org.lumen.other", 200, "2.0"), PackageIdentity("org.lumen.neutral", null, null)))
            expect(compare { if (after == null) { versions.remove(PROJECTOR) } else { versions[PROJECTOR] = after } }, "lower-version $PROJECTOR version")
        // A package that is a file without entries by now has lost all of them.
        val file = Neutral().list()
        val broken = PublishedCompare(file, PublishedList(file.nodes + (BASE to file.nodes.getValue(BASE).copy(sha256 = digest("broken"))), file.packages - BASE, file.properties), emptyList(), emptySet()) { false }.run()
        expect(broken, "gone-entry $BASE classes.dex", "gone-entry $BASE AndroidManifest.xml", "lower-version $BASE version")
        "named"
    },
    "properties" to {
        expect(compare { properties.getValue(PROPERTIES).replaceAll { it.replace("ro.neutral=1", "ro.neutral=2") }; properties.getValue(PROPERTIES) += "ro.new=1" }, "other-line $PROPERTIES ro.neutral", "new-line $PROPERTIES ro.new")
        // A line that is in another file by now is not gone, and the one that stood twice says which value has left.
        val moved = compare { properties.getValue(PROPERTIES).remove("ro.neutral=1"); properties.getValue("system/build.prop") += "ro.neutral=1" }
        expect(moved, "other-line $PROPERTIES ro.neutral", "new-line system/build.prop ro.neutral")
        check(moved.first { it.kind == PublishedKind.OTHER_LINE }.now == "1 in system/build.prop")
        val twice = compare({ properties.getValue(PROPERTIES) += "ro.neutral=2" }) { }
        expect(twice, "other-line $PROPERTIES ro.neutral")
        check(twice.single().run { published == "1 and 2" && now == "1" })
        // Only a comment is another one.
        val list = Neutral().list()
        expect(PublishedCompare(list, PublishedList(list.nodes + (PROPERTIES to list.nodes.getValue(PROPERTIES).copy(sha256 = digest("comment"))), list.packages, list.properties), emptyList(), emptySet()) { false }.run(), "other-content $PROPERTIES -")
        "named"
    },
    "rules" to {
        fun one(path: String, vararg rows: String, change: Neutral.() -> Unit = {}) = compare({ files[path] = "old" }, rules(*rows), change).single { it.kind == PublishedKind.GONE_PATH }
        check(one("system/etc/a.rc", "gone-path|*|system/etc/*.rc|-|-|reason").run { decision == "reason" && !open })
        check(one("system/etc/more/a.rc", "gone-path|*|system/etc/*.rc|-|-|one star has no slash").open && !one("system/etc/more/a.rc", "gone-path|*|system/**|-|-|reason").open)
        // A row is about its kind and its models, and the first one that fits speaks.
        check(one("system/etc/a.rc", "new-path|*|**|-|-|another kind", "gone-path|hb,z9x|**|-|-|other models").open)
        check(one("system/etc/a.rc", "gone-path|hb,eye|**|-|-|first", "gone-path|eye000|**|-|-|second").decision == "first")
        // What wants something else in its place is no reason without it.
        val renamed = "gone-path|*|system/etc/old_*.rc|-|system/etc/new_{1}.rc|renamed"
        check(one("system/etc/old_a.rc", renamed).open && !one("system/etc/old_a.rc", renamed) { files["system/etc/new_a.rc"] = "new" }.open)
        // A renamed package is asked for everything that it had.
        val old = "system/app/Old/Old.apk"
        val asked = compare({ packages[old] = linkedMapOf("classes.dex" to "program", "assets/lost.bin" to "lost"); versions[old] = PackageIdentity("org.lumen.neutral", 112, "1.0.12") }, rules("gone-path|*|$old|-|$PROJECTOR|renamed")) { }
        expect(asked, "gone-path $old -", "gone-entry $old assets/lost.bin", "new-entry $old res/a.xml")
        check(asked.single { it.kind == PublishedKind.GONE_ENTRY }.open && !asked.single { it.kind == PublishedKind.GONE_PATH }.open)
        for (row in listOf("gone-path|*|**|-|-|-", "gone-path|*|**|-|reason", "lost-path|*|**|-|-|reason", "gone-path|*||-|-|reason")) refused("line 2") { rules(row) }
        refused("header") { PublishedRule.parse("kind\n") }
        "named"
    },
    // The table of the repository: the steps behind the build are explained, and nothing that is gone passes by them.
    "table" to {
        val apex = "system/apex/com.neutral"
        val signed = compare({
            packages.getValue(BASE) += listOf("META-INF/MANIFEST.MF" to "m", "META-INF/COM.SF" to "s", "META-INF/COM.RSA" to "r")
            links["system/bin/sh"] = "mksh"; modes["system/bin/sh"] = "0777"
            properties.getValue(PROPERTIES)[0] = "ro.lumen.build_id=0"
        }, real) { links["system/bin/sh"] = "mksh"; modes["system/bin/sh"] = "0644" }
        check(signed.isNotEmpty() && signed.all { it.decision != null }) { "${signed.filter { it.decision == null }}" }
        // The layer unpacks the modules that signing changes, so one that is packed again is a mistake like one that is gone.
        for (packed in listOf(false, true)) check(compare({ files["$apex.apex"] = "signed" }, real) { if (packed) files["$apex.capex"] = "compressed" }.single { it.kind == PublishedKind.GONE_PATH }.open) { "an APEX that is gone" }
        check(compare({ packages.getValue(BASE)["META-INF/services/neutral"] = "x" }, real) { }.single().open)
        check(real.map { it.decision }.none { it.isBlank() })
        named += 5
        "rows=${real.size}"
    },
    "list" to {
        val list = Neutral().list()
        val text = list.text()
        check(PublishedList.parse(text).text() == text && list.whole)
        // The lists that were made before this format have the nodes alone, and are still read.
        val nodes = PublishedList.parse(text.lines().filter { it.split('\t').getOrNull(1) in setOf("d", "f", "l") }.joinToString("\n"))
        check(nodes.nodes == list.nodes && !nodes.whole && nodes.packages.isEmpty())
        // An entry whose bytes nobody reads, a package without a version and a line with a tab.
        val more = PublishedList(list.nodes, mapOf(BASE to PublishedPackage(mapOf("assets/closed" to null), PackageIdentity("com.neutral", null, null))), mapOf(PROPERTIES to listOf("a=b\tc")), digest("image") to 5L)
        PublishedList.parse(more.text()).run { check(packages.getValue(BASE).run { entries == mapOf("assets/closed" to null) && identity == PackageIdentity("com.neutral", null, null) } && properties == more.properties && image == more.image) }
        val row = text.lines().first { it.split('\t')[1] == "f" }
        for (bad in listOf("", "a\tb", "a\tx\tc", row.substringBeforeLast('\t'), row.replace(Regex("[0-9a-f]{64}"), "0"), "$row\n$row", "a\te\tb\t1\tx", "a\ti\tb")) refused("no row of a list") { PublishedList.parse(bad) }
        "named"
    },
    "archives" to {
        val keyEntry = "assets/tmdb_key"
        val archive = checkNotNull(PublishedRead.archive(apk(7, "1.0.7", keyEntry to "neutral value", "res/a.xml" to "a")))
        check(archive.identity == PackageIdentity("org.lumen.neutral", 7, "1.0.7") && archive.entries.keys == setOf("AndroidManifest.xml", keyEntry, "res/a.xml"))
        check(archive.entries.getValue("res/a.xml") == 1L to digest("a") && archive.entries.getValue(keyEntry) == null)
        check(PublishedRead.archive(archives.file("broken.apk", "no archive".toByteArray())) == null)
        check(PublishedRead.archive(archives.zip("other.zip", "a" to ByteArray(0)))?.run { identity == null && entries.getValue("a")?.first == 0L } == true)
        check(listOf("a/b.apk", "a/b.capex", "c.jar").all(PublishedRead::isPackage) && listOf("a.apk/b", "apk", "a.so").none(PublishedRead::isPackage) && PublishedRead.isProperties("etc/prop.default"))
        named += 5
        "named"
    },
    // Images of the pinned packer: whatever the reader hands out is the content that its digest is about, and what lies behind the file system is left alone.
    "images" to {
        for (golden in packed.goldens) {
            val image = fresh().resolve("neutral.img")
            Files.write(image, packed.raw(golden) + ByteArray(4096) { 7 })
            val contents = mutableMapOf<String, ByteArrayOutputStream>()
            val entries = LargeFile.open(image).use { file -> readPaxReaderImage(file, PaxReaderProfile.LZ4_NOINLINE, file.size - 4096) { path -> ByteArrayOutputStream().also { contents[path] = it } }.entries }
            val files = entries.filter { it.type == PaxReaderType.FILE }
            check(files.isNotEmpty() && contents.keys == files.map { it.path }.toSet()) { golden.name }
            for (file in files) check(digest(contents.getValue(file.path).toByteArray()) == file.sha256) { "${golden.name} ${file.path}" }
            val scratch = fresh()
            val list = PublishedRead.image(image, scratch)
            check(list.nodes.size == entries.size && list.nodes.getValue(".").kind == PublishedNode.DIRECTORY && list.image?.second == Files.size(image)) { golden.name }
            check(PublishedList.parse(list.text()).nodes == list.nodes && Files.list(scratch).use { it.count() } == 0L) { golden.name }
        }
        "images=${packed.goldens.size}"
    },
    // From a finished image to the answer: a checking build gets its report, and one with the version of a release is refused as long as something is open.
    "delivery" to {
        val lines = arrayOf("ro.lumen.build_id=1", "ro.lumen.source_commit=abc")
        val sound = image(*lines)
        check(sound.packages.getValue(BASE).identity == PackageIdentity("org.lumen.neutral", 34, "14"))
        fun list(text: String, name: String = "eye000.tsv") = fresh().resolve(name).also { Files.writeString(it, text) }
        fun answer(version: String, list: Path, vararg lines: String): Pair<Boolean, List<String>> {
            val out = fresh().resolve("report")
            return publishedReport(module, PAIR, image(*lines), summary(version), list, out) to Files.readAllLines(out.resolve("report.tsv")).drop(1)
        }
        check(answer("1.0.10-beta36", list(sound.text()), *lines) == true to emptyList<String>())
        for ((version, passes) in listOf("0.0.0" to true, "1.0.10-beta36" to false)) {
            val (passed, rows) = answer(version, list(sound.text()), lines[0])
            check(passed == passes && rows.single().startsWith("gone-line\tsystem/build.prop\tro.lumen.source_commit\tabc\t-\t-")) { "$version $rows" }
        }
        // A reason that does not belong into the repository stands in a second table of the same form.
        val more = fresh().resolve("more.tsv").also { Files.writeString(it, "${PublishedRule.header.joinToString("\t")}\ngone-line\t*\tsystem/build.prop\tro.lumen.source_commit\t-\ta neutral reason\n") }
        fresh().resolve("report").let { out ->
            check(publishedReport(module, PAIR, image(lines[0]), summary("1.0.10-beta36"), list(sound.text()), out, more) && Files.readAllLines(out.resolve("report.tsv")).last().endsWith("\ta neutral reason"))
        }
        // A list with files alone cannot say that nothing is gone.
        val alone = PublishedList(sound.nodes, emptyMap(), emptyMap()).text()
        check(answer("0.0.0", list(alone), *lines).first && !answer("1.0.10-beta36", list(alone), *lines).first)
        refused("has the name eye000.tsv") { answer("0.0.0", list(sound.text(), "g0082.tsv"), *lines) }
        refused("another pair") { publishedReport(module, "eye000-v1.0.2", sound, summary("0.0.0"), list(sound.text()), fresh().resolve("report")) }
        refused("names no version") { publishedReport(module, PAIR, sound, ImageAnswer.read("pair\t$PAIR\n"), list(sound.text()), fresh().resolve("report")) }
        named += 4
        "named"
    },
)

/** Arguments: teaching tables, the real changes.tsv, the golden images, private scratch directory, "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 5)
    val names = if (args[4] == "all") cases.keys.toList() else args[4].split(',')
    require(names.distinct().size == names.size && names.all { it in cases }) { "BLOCKED: no matching published cases" }
    check(Security.insertProviderAt(StandIns, 1) == 1)
    val scratch = Path.of(args[3]).toRealPath()
    val module = teachingModule(Path.of(args[0]), scratch)
    module.resolve(PublishedRule.TABLE).let { Files.createDirectories(it.parent); Files.copy(Path.of(args[1]), it) }
    val lab = PublishedLab(module, Path.of(args[2]).toRealPath(), scratch)
    val (failed, passed) = names.partition { name ->
        val result = runCatching { cases.getValue(name)(lab) }
        println("PUBLISHED ${if (result.isSuccess) "PASS" else "FAIL"} $name ${result.getOrElse { e -> "$e at ${e.stackTrace.filter { "Published" in it.className }.take(4).map { "${it.fileName}:${it.lineNumber}" }}" }}")
        result.isFailure
    }
    check(failed.isEmpty()) { "PUBLISHED failed=$failed" }
    println("PUBLISHED cases=${names.size} named=${lab.named} neutral lists, packages and images, NOT_GRANTED")
    GateReceipt.asked()?.write(cases.keys, passed)
}
