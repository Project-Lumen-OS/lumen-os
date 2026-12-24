// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.digest
import org.lumen.imageplan.systemlayer.LayerEditMarks.Patch
import org.lumen.tracks.gateproof.GateReceipt

// The edits that only the Play 6 recipe has, on neutral texts of a few lines. No file of a base and none of the owner's lists.
private class Play6Lab(private val scratch: Path) {
    private var serial = 0
    var refused = 0
    fun refuse(cause: String, action: () -> Any) {
        val e = runCatching(action).exceptionOrNull()
        check(e is LayerEditRefused && cause in e.message!!) { "expected a refusal about $cause, got $e" }
        refused++
    }
    private val packages = LayerPackages(scratch)
    /** The manifest of a package for Android [api], with [parts] behind the application. */
    fun manifest(api: Int? = 34, vararg parts: String): ByteArray {
        val sdk = LayerTag("uses-sdk", listOfNotNull(api?.let { LayerWord("targetSdkVersion", 0x01010270, 0x10, null, it) }))
        return ZipFile(packages.apk(LayerTag("manifest", emptyList(), sdk, LayerTag("application", emptyList(), *parts.map { LayerTag(it, emptyList()) }.toTypedArray()))).toFile()).use { zip -> zip.getInputStream(zip.getEntry("AndroidManifest.xml")).readAllBytes() }
    }
    fun file(bytes: ByteArray): Path = Files.write(scratch.resolve("file${serial++}"), bytes)
    fun jar(vararg entries: Pair<String, String>): Path = scratch.resolve("jar${serial++}").also { file ->
        ZipOutputStream(Files.newOutputStream(file)).use { zip -> for ((name, text) in entries) { zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() } }
    }
}

private const val PRODUCT = "product/etc/build.prop"
private const val SYSTEM_EXT = "system_ext/etc/build.prop"

private fun model(flags: Set<String>) = LayerModel("g0999", "neutral", LayerGround("neutral", "0".repeat(64), "0".repeat(64), "neutral"), flags, emptyMap(), mark = null, uuid = null, tag = null, epoch = null, budget = null, contexts = true)

private fun call(path: String, value: String?, files: Map<String, String> = emptyMap(), sources: Map<String, String> = emptyMap(), nodes: List<String> = emptyList(),
                 kinds: Map<String, Payload> = emptyMap(), file: Path? = null): LayerCall {
    val tree = object : LayerTree {
        override val prefix = "system"
        override val whole = emptyMap<String, Node>()
        override fun nodes() = (nodes.associateWith { Payload.Directory } + kinds).mapValues { Node(it.value, ImageAttributes("0755", 0, 0, "u:object_r:any:s0")) }
        override fun bytes(path: String) = files.getValue(path).encodeToByteArray()
        override fun file(path: String) = checkNotNull(file)
        override fun directory(path: String) = Unit
    }
    return LayerCall(path, sources.values.map { it.encodeToByteArray() }, sources.keys.toList(), value, LayerTools.Real, emptyMap(), tree)
}

private const val HOME = "priv-app/LumenAny/LumenAny.apk"
private const val WEB = "app/web/oat/arm/web.odex"
private val notes = linkedMapOf("apex-versions" to "//", "bootclasspath" to "/apex/a.jar:/system/b.jar", "bootclasspath-checksums" to "i;2/abc", "classpath" to "PCL[]", "compilation-reason" to "prebuilt", "compiler-filter" to "speed", "concurrent-copying" to "true", "debuggable" to "false")

private fun little(vararg values: Int) = java.nio.ByteBuffer.allocate(4 * values.size).order(java.nio.ByteOrder.LITTLE_ENDIAN).also { all -> values.forEach(all::putInt) }.array()

/** A neutral package with [dexes] in this order. [shift] moves the first content by this many bytes from a multiple of four. */
private fun Play6Lab.apk(vararg dexes: Pair<String, String>, shift: Int = 0, packed: Boolean = false, manifest: ByteArray = manifest()): Path = file(ByteArray(0)).also { file ->
    var at = 0
    ZipOutputStream(Files.newOutputStream(file)).use { zip ->
        for ((name, bytes) in listOf("AndroidManifest.xml" to manifest) + dexes.map { (name, text) -> name to text.toByteArray() }) {
            val start = at + 30 + name.length
            val more = (-start).mod(4) + shift
            zip.putNextEntry(ZipEntry(name).apply { if (!packed) { method = ZipEntry.STORED; size = bytes.size.toLong(); crc = crc(bytes).toLong() and 0xffffffffL; extra = ByteArray(more) } })
            zip.write(bytes)
            zip.closeEntry()
            at = start + more + bytes.size
        }
    }
}
private fun crc(bytes: ByteArray) = java.util.zip.CRC32().apply { update(bytes) }.value.toInt()
private fun crc(text: String) = crc(text.toByteArray())

/** The parts of an .odex that are read: the header at the start of a page with its version, instruction set and CPU features, the notes, and an entry for each code file. */
private fun odex(notes: Map<String, String>, entries: List<Pair<String, Int>>, target: Triple<String, Int, Int> = Triple("241", 3, 0)): ByteArray {
    val (version, set, features) = target
    val said = notes.entries.joinToString("") { (key, value) -> "$key\u0000$value\u0000" }.toByteArray()
    return entries.fold(ByteArray(4096) { 7 } + ("oat\n$version\u0000".toByteArray() + little(1, set, features)).copyOf(64) + little(said.size) + said) { bytes, (place, checksum) -> bytes + little(place.length) + "${place}dex\n039\u0000".toByteArray() + little(checksum) + ByteArray(20) }
}
private fun vdex(checksums: List<Int>, copy: Int = 0, version: String = "027") = "vdex$version\u0000".toByteArray() + little(4, 0, 60, 4 * checksums.size, 1, 0, copy, 2, 60, 0, 3, 60, 0) + little(*checksums.toIntArray())

private fun placed(kind: String, bytes: ByteArray, apk: Path?, reference: ByteArray = odex(notes, emptyList())): Map<String, LayerMade> {
    val tree = object : LayerTree {
        override val prefix = "system"
        override val whole = emptyMap<String, Node>()
        override fun nodes() = emptyMap<String, Node>()
        override fun bytes(path: String) = reference.also { check(path == WEB) }
        override fun file(path: String) = error("no file")
        override fun directory(path: String) = Unit
    }
    val path = "priv-app/LumenAny/oat/arm/LumenAny.$kind"
    return LayerEditorsPlay6.compiled(LayerCall(path, listOf(bytes), listOf("LumenAny.$kind"), WEB, LayerTools.Real, if (apk == null) emptyMap() else mapOf(HOME to apk), tree))
}

private fun text(made: Map<String, LayerMade>, path: String) = (made.getValue(path) as LayerMade.File).content.decodeToString()

private val cases = linkedMapOf<String, (Play6Lab) -> Unit>(
    "resume" to { lab ->
        fun user(layout: String) = LayerEditResume.user(layout.toByteArray()).decodeToString()
        val layout = "# note 116\nkey 115   VOLUME_UP\nkey 116        WAKEUP  # why\nkey 1160 A\n"
        val wanted = "# note 116\nkey 115   VOLUME_UP\nkey 116        STB_POWER WAKE\nkey 1160 A\n"
        check(user(layout) == wanted && user(wanted) == wanted)
        // The blanks of the line stay, those inside of the key do not count.
        check(user("key\t116 STB_POWER \t WAKE") == "key\t116 STB_POWER WAKE")
        lab.refuse("key 116 is 'POWER'") { user("key 116 POWER\n") }
        lab.refuse("0 lines for key 116") { user("key 115 WAKEUP\n") }
        lab.refuse("2 lines for key 116") { user("key 116 WAKEUP\nkey 116 WAKEUP\n") }
        val place = "product/usr/keylayout"
        check(text(LayerEditorsPlay6.resume(call(place, "play6", mapOf("$place/${LayerEditResume.LAYOUT}" to layout))), "$place/${LayerEditResume.LAYOUT}") == wanted)
        lab.refuse("no rule for hb") { LayerEditorsPlay6.resume(call(place, "hb")) }
    },
    // Only texts of the code count in an archive, and each of them has to be there, in whichever part.
    "marks" to { lab ->
        // Written out here too, so that a text that somebody takes away is missed: with fewer of them more bases pass for patched ones.
        check(Patch.entries.associate { it.path to it.texts } == mapOf(
            "framework/services.jar" to listOf("HdmiVendorEarc", "sys.lumen.vendor_earc_glue", "don't disconnect ARC while eARC mode", "ro.lumen.cec.standby_rule", "adjust-only absolute volume"),
            "bin/surfaceflinger" to listOf("Lumen keystone %s: lt %d:%d", "Lumen keystone: no %dx MSAA output surface", "vendor.mstar.trapezoid.trigger.osd.offset"))) { "another set of texts" }
        val texts = Patch.SERVICES.texts
        LayerEditMarks.require(Patch.SERVICES, lab.jar("classes.dex" to texts.take(2).joinToString("|"), "classes2.dex" to texts.drop(2).joinToString("|")))
        for (one in texts) lab.refuse("built without the patch, no '$one'") { LayerEditMarks.require(Patch.SERVICES, lab.jar("classes.dex" to (texts - one).joinToString("|"), "note.txt" to one)) }
        val keystone = Patch.KEYSTONE.texts
        LayerEditMarks.require(Patch.KEYSTONE, lab.file(byteArrayOf(0x7f, 0, -1) + keystone.joinToString("\u0000").toByteArray() + 0))
        for (one in keystone) lab.refuse("bin/surfaceflinger: built without the patch") { LayerEditMarks.require(Patch.KEYSTONE, lab.file((keystone - one).joinToString("\u0000").toByteArray())) }
        check(LayerEditorsPlay6.patched(Patch.KEYSTONE, call("bin/surfaceflinger", null, file = lab.file(keystone.joinToString("|").toByteArray()))).isEmpty())
    },
    "clear" to { _ ->
        val nodes = listOf("app", "app/A", "app/A/A.apk", "app/B", "overlay", "overlay/One__x__auto.apk", "overlay/One__y__auto.apk", "overlay/Two__x__auto.apk")
        fun gone(words: String) = LayerEditorsPlay6.clear(call(".", words, nodes = nodes)).also { made -> check(made.values.all { it == LayerMade.Gone }) }.keys.toList()
        // What lies below a directory goes with it and is not named again.
        check(gone("app/A overlay/One__*_auto.apk") == listOf("app/A", "overlay/One__x__auto.apk", "overlay/One__y__auto.apk"))
        check(gone("app/C over*/One__x__auto.apk") == listOf("overlay/One__x__auto.apk") && gone("*") == listOf("app", "overlay"))
    },
    "boot" to { lab ->
        val files = mapOf("framework/arm/boot.art" to "1", "framework/arm/boot-ext.oat" to "2", "framework/boot-ext.vdex" to "3")
        // Neither a link to the code nor another file beside them counts.
        val others = mapOf("framework/arm/boot-ext.vdex" to "4", "framework/arm/other.oat" to "5", "framework/boot.jar" to "6", "framework/oat/arm/boot.oat" to "7")
        fun check(all: Map<String, String>) = LayerEditorsPlay6.bootFiles(call("framework/arm", digest("boot-ext.oat\t2\nboot-ext.vdex\t3\nboot.art\t1\n"), kinds = all.mapValues { Payload.Regular(1, it.value) }))
        check(check(files + others).isEmpty())
        for (path in files.keys) { lab.refuse("not the ones of the build") { check(files + others - path) }; lab.refuse("3 files that") { check(files + others + (path to "9")) } }
        lab.refuse("4 files that") { check(files + ("framework/arm/boot-more.art" to "8")) }
    },
    // Compiled code that Android would leave aside without a word: for another package, another place or other boot classes.
    "compiled" to { lab ->
        val (one, two) = "neutral code\n" to "more neutral code\n"
        val apk = lab.apk("classes.dex" to one, "classes2.dex" to two)
        val entries = listOf("/system/$HOME" to crc(one), "/system/$HOME!classes2.dex" to crc(two))
        val good = odex(notes, entries)
        val sums = listOf(crc(one), crc(two))
        check((placed("odex", good, apk).values.single() as LayerMade.File).content.bytes().contentEquals(good) && placed("vdex", vdex(sums), apk).keys == setOf("priv-app/LumenAny/oat/arm/LumenAny.vdex"))
        // The order of the archive does not count, the one of the names does.
        placed("vdex", vdex(sums), lab.apk("classes2.dex" to two, "classes.dex" to one))
        lab.refuse("without its package") { placed("odex", good, null) }
        for ((key, value) in notes) {
            lab.refuse("$key is other, not $value") { placed("odex", odex(notes + (key to "other"), entries), apk) }
            lab.refuse("$key is null, not $value") { placed("odex", odex(notes - key, entries), apk) }
        }
        lab.refuse("dex2oat-cmdline is --any, not null") { placed("odex", odex(notes + ("dex2oat-cmdline" to "--any"), entries), apk) }
        val arm = "version 241, instruction set 3, CPU features 0"
        for (target in listOf(Triple("241", 3, 7), Triple("241", 2, 0), Triple("240", 3, 0))) {
            val (made, base) = odex(notes, entries, target) to odex(notes, emptyList(), target)
            val other = "version ${target.first}, instruction set ${target.second}, CPU features ${target.third}"
            lab.refuse("LumenAny.odex: is for $other, not for $arm") { placed("odex", made, apk) }
            lab.refuse("LumenAny.odex: is for $arm, not for $other") { placed("odex", good, apk, base) }
            placed("odex", made, apk, base)
        }
        for (key in listOf("apex-versions", "bootclasspath", "bootclasspath-checksums", "concurrent-copying", "debuggable")) {
            lab.refuse("$key is ${notes[key]}, not elsewhere") { placed("odex", good, apk, odex(notes + (key to "elsewhere"), emptyList())) }
            lab.refuse("the compiled package of the base has no $key") { placed("odex", good, apk, odex(notes - key, emptyList())) }
        }
        lab.refuse("was made from another classes.dex") { placed("odex", odex(notes, listOf(entries[0].copy(second = 1), entries[1])), apk) }
        lab.refuse("was made from another classes2.dex") { placed("odex", good, lab.apk("classes.dex" to one, "classes2.dex" to one)) }
        lab.refuse("not one entry for classes2.dex") { placed("odex", odex(notes, entries.take(1)), apk) }
        lab.refuse("not one entry for classes.dex") { placed("odex", odex(notes, entries.map { it.copy(first = it.first.replace("/system/", "/product/")) }), apk) }
        lab.refuse("not one entry for classes.dex") { placed("odex", odex(notes, entries + entries.take(1)), apk) }
        lab.refuse("code of more files than the package") { placed("odex", odex(notes, entries + ("/system/$HOME!classes3.dex" to 1)), apk) }
        lab.refuse("not one header") { placed("odex", ByteArray(9000), apk) }
        for (other in listOf(sums.reversed(), sums.take(1), sums + 1)) lab.refuse("was made from another package") { placed("vdex", vdex(other), apk) }
        lab.refuse("has a copy of the code files") { placed("vdex", vdex(sums, copy = 4), apk) }
        lab.refuse("not a file of this Android") { placed("vdex", vdex(sums, version = "028"), apk) }
        lab.refuse("not a file of this Android") { placed("vdex", vdex(sums).copyOf(60), apk) }
        lab.refuse("damaged header") { placed("vdex", vdex(sums).copyOf(64), apk) }
        lab.refuse("classes.dex is compressed or not aligned") { placed("vdex", vdex(listOf(crc(one))), lab.apk("classes.dex" to one, packed = true)) }
        for (shift in 1..3) lab.refuse("classes.dex is compressed or not aligned") { placed("vdex", vdex(listOf(crc(one))), lab.apk("classes.dex" to one, shift = shift)) }
        for (names in listOf(listOf("note.txt"), listOf("classes2.dex"), listOf("classes.dex", "classes3.dex"))) lab.refuse("code files [") { placed("vdex", vdex(sums), lab.apk(*names.map { it to one }.toTypedArray())) }
        for (part in listOf("uses-library", "uses-static-library", "uses-sdk-library")) for (kind in listOf("odex", "vdex"))
            lab.refuse("the package needs a shared library") { placed(kind, if (kind == "odex") good else vdex(sums), lab.apk("classes.dex" to one, "classes2.dex" to two, manifest = lab.manifest(34, part))) }
        for ((api, said) in listOf(29 to 29, null to 0)) lab.refuse("the package is for Android API $said") { placed("odex", good, lab.apk("classes.dex" to one, "classes2.dex" to two, manifest = lab.manifest(api))) }
        placed("odex", good, lab.apk("classes.dex" to one, "classes2.dex" to two, manifest = lab.manifest(30, "meta-data")))
        check(LayerEditorsPlay6.packageOf("app/Any/oat/arm/Any.vdex") == "app/Any/Any.apk")
        for (path in listOf("app/Any/oat/arm/Other.odex", "app/Any/oat/arm64/Any.odex", "product/app/Any/oat/arm/Any.odex", "app/Any/oat/arm/Any.art")) lab.refuse("no place of compiled code") { LayerEditorsPlay6.packageOf(path) }
    },
    "block" to { lab ->
        val recipe = listOf("*\texperiments\t1-5", "*\tlet\texpnote", "exps\tlet\texpnote\tx", "rel\trows\tproduct_prop.txt\t^(secure=0|port=.*)$", "!rel\ttext\tproduct_prop.txt", "rel\tline\tsecure=1",
            "rel\tsetline\t{sys}/$SYSTEM_EXT\t^secure=0$\tsecure=1\t1", "rel\tforbid\t^secure=0\tno", "*\trows\tvendor_log_prop.txt", "*\tunique\trows\ttwice %s", "*\tline\tversion={vname}",
            "*\tline\tcode={vcode}", "*\tline\tid={build_id}", "*\tline\tapps={stats_apps}", "*\temit\tappend\t{sys}/$PRODUCT", "exp2|exp3\tinstall\ta\tb\t0644", "*\texplines", "*\tprint\t{vname}{expnote}").joinToString("\n", postfix = "\n")
        fun block(version: String = "1.0.10-beta5", other: String = "a=1\nsecure=0\n", flags: Set<String> = setOf("pub", "rel")) = LayerEditors["props-play6"]!!.run(call(".", "vname=$version build_id=b-1", mapOf(PRODUCT to "p=1\n", SYSTEM_EXT to other),
            linkedMapOf("props.tsv" to recipe, "product_prop.txt" to "# note\nsecure=0\nx=2\nport=5\n", "vendor_log_prop.txt" to "l=I\n")), LayerWords(model(flags), LayerValues("neutral", version, "202612170949", "a.b")))
        val made = block()
        check(made.keys == setOf(PRODUCT, SYSTEM_EXT) && text(made, SYSTEM_EXT) == "a=1\nsecure=1\n")
        // The number of a Play 6 release has no place for a mark: a beta has the one of its release.
        check(text(made, PRODUCT) == "p=1\nx=2\nsecure=1\nl=I\nversion=1.0.10-beta5\ncode=10010\nid=b-1\napps=a.b\n")
        for ((version, code) in listOf("0.0.0" to "0", "1.0.10" to "10010", "2.13.4-rc1" to "21304")) check("\ncode=$code\n" in text(block(version), PRODUCT)) { version }
        lab.refuse("no release version") { block("1.0") }
        lab.refuse("0 lines, not 1") { block(other = "a=1\n") }
        lab.refuse("experiments") { block(flags = setOf("rel", "exp2")) }
    },
)

/** Arguments: private scratch directory, "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 2)
    val names = if (args[1] == "all") cases.keys.toList() else args[1].split(',')
    require(names.distinct().size == names.size && names.all { it in cases }) { "BLOCKED: no matching Play 6 cases" }
    val lab = Play6Lab(Path.of(args[0]).toRealPath())
    for (name in names) {
        cases.getValue(name)(lab)
        println("LAYER PLAY6 PASS $name")
    }
    println("LAYER PLAY6 cases=${names.size} refused=${lab.refused}")
    GateReceipt.asked()?.write(cases.keys, names)
}
