// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.digest
import org.lumen.tracks.ext4reader.Ext4Lab
import org.lumen.tracks.gateproof.GateReceipt

// What the recipe of the HB family changes or asks beyond the others, through the rows that a build runs wherever one leads to it. Neutral texts, certificates without a key,
// packages and modules made here. Every expected text is written by hand.
private fun tabs(text: String) = text.replace(';', '\t').bytes()

private const val PRODUCT = LayerPlaces.PRODUCT_PROPS
private const val MODULE = "apex/com.android.btservices.apex"
private const val LIBRARY = "lib/libbluetooth_jni.so"
private const val HOME = "android.intent.category.HOME"
private const val BLOCK = 4096
private val tree = mapOf(PRODUCT to "ro.p=1\n# end\n".bytes(), "system_ext/etc/build.prop" to "ro.a=0\nro.b=1\nro.a=0x\n".bytes())
private val files = mapOf("rows.txt" to "# note\nro.k=1\n\nro.drop=2\nro.dropped=3\n x\n".bytes(), "more_x.txt" to "log.a=I\n".bytes())
private fun block(recipe: String, flags: Set<String> = setOf("rel", "pub"), words: Map<String, String> = mapOf("v" to "1.2.3", "X" to "more_x"), from: Map<String, ByteArray> = tree) =
    LayerEditBlock.apply(LayerBlockInputs(tabs(recipe), files, words, flags), from, PRODUCT).mapValues { it.value.decodeToString() }

private const val URL = "ro.lumen.ota.manifest_url=https://github.com/Project-Lumen-OS/lumen-os/releases/download/z9x-hb/update-hb-"
private const val UPDATE = "# note\n\nro.product.ab_ota_partitions=armfw,boot,bootdata,dtbo,optee,tvconfig,tvservice,vbmeta_system\nro.lumen.ota.last_copy=xgimiconfig\n" +
    "ro.lumen.ota.gate=1\nro.lumen.ota.device=hb\n${URL}nogms.json\n"

/** A certificate as bytes only. Nobody has a key for it and its signature is one zero byte. */
internal fun layerCertificate(serial: Int, bits: Int = 4096): String {
    fun der(tag: Int, vararg parts: ByteArray): ByteArray {
        val body = parts.fold(ByteArray(0)) { all, part -> all + part }
        val length = if (body.size < 128) byteArrayOf(body.size.toByte()) else byteArrayOf(0x82.toByte(), (body.size shr 8).toByte(), body.size.toByte())
        return byteArrayOf(tag.toByte()) + length + body
    }
    fun number(value: BigInteger) = der(2, value.toByteArray())
    fun oid(hex: String) = der(6, hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
    fun algorithm(hex: String) = der(0x30, oid(hex), der(5))
    val name = der(0x30, der(0x31, der(0x30, oid("550403"), der(12, "neutral".bytes()))))
    val signature = "2a864886f70d01010b"
    val modulus = BigInteger.ONE.shiftLeft(bits - 1) + BigInteger.valueOf(serial * 2L + 1)
    val key = der(0x30, algorithm("2a864886f70d010101"), der(3, byteArrayOf(0) + der(0x30, number(modulus), number(BigInteger.valueOf(65537)))))
    val body = der(0x30, der(0xa0, number(BigInteger.TWO)), number(BigInteger.valueOf(serial.toLong())), algorithm(signature), name,
        der(0x30, der(23, "260101000000Z".bytes()), der(23, "460101000000Z".bytes())), name, key)
    val whole = der(0x30, body, algorithm(signature), der(3, byteArrayOf(0, 0)))
    return "-----BEGIN CERTIFICATE-----\n${Base64.getMimeEncoder(64, "\n".bytes()).encodeToString(whole)}\n-----END CERTIFICATE-----\n"
}

internal fun layerArchive(vararg entries: Pair<String, String>, stored: Boolean = true): ByteArray = ByteArrayOutputStream().also { out ->
    ZipOutputStream(out).use { zip ->
        for ((name, text) in entries) {
            val bytes = text.bytes()
            zip.putNextEntry(ZipEntry(name).also { if (stored) { it.method = ZipEntry.STORED; it.size = bytes.size.toLong(); it.crc = CRC32().apply { update(bytes) }.value } })
            zip.write(bytes)
            zip.closeEntry()
        }
    }
}.toByteArray()

/** With modules, whose content is a small file system of the ext4 reader. */
private class HbDesk(fixtures: Path, scratch: Path) : LayerRowDesk(scratch) {
    private val images = Ext4Lab(fixtures, scratch, scratch)

    /** A module with [content] as its Bluetooth library. The fixture has no such name, so its file of one block gets this one. */
    fun module(content: ByteArray): ByteArray {
        val image = images.image("plain").raw.clone()
        fun entry(name: String): Int = name.bytes().let { text -> (0 until image.size - 8 - text.size step 4).single { at -> image[at + 6].toInt() == text.size && image[at + 7] in 1..2 && image.copyOfRange(at + 8, at + 8 + text.size).contentEquals(text) } }
        val (directory, last, block) = listOf("bin", "tool", "block").map(::entry)
        LIBRARY.substringBefore('/').bytes().copyInto(image, directory + 8)
        // The two names change their files, so every file keeps its number of names.
        image[block] = image[last].also { image[last] = image[block] }
        LIBRARY.substringAfter('/').bytes().let { image[last + 6] = it.size.toByte(); it.copyInto(image, last + 8) }
        val start = (0 until image.size step BLOCK).single { digest(image.copyOfRange(it, it + BLOCK)) == "5389688abf55bc46639385085bfaf1fda3552f63303e4d4a55d664d0f515d6ac" }
        check(content.size == BLOCK)
        content.copyInto(image, start)
        return Files.readAllBytes(zip("neutral.apex", "apex_payload.img" to image))
    }
}

private val cases = linkedMapOf<String, HbDesk.() -> Unit>(
    "block" to {
        val whole = """# recipe
*;let;kind;test
pub;let;kind;release {v}
nobody|pub;line
*;line;# {kind}
rel,!nobody;rows;rows.txt;^(ro\.drop=2|never)$
usb;line;never
*;text;{X}.txt
*;about;row;{v}
*;line;{row}
rel;require;ro.k=1;no key
rel;forbid;^ro\.drop=;a dropped line
*;forbid;k=1
*;unique;text
*;emit;write;{out}
*;print;done {nobody}
"""
        val made = block(whole)
        check(made == mapOf(PRODUCT to "ro.p=1\n# end\n\n# release 1.2.3\nro.k=1\nro.dropped=3\n x\nlog.a=I\nro.lineage.display.version=1.2.3 (kmuradoff)\n")) { "$made" }
        // A row whose condition does not hold is not even read.
        check(block("*;line;a=1\nnobody;unknown\n*;emit;append;{sys}/$PRODUCT\n") == mapOf(PRODUCT to "ro.p=1\n# end\na=1\n"))
        check(block("!rel;line;a=1\n!usb;line;b=1\nrel,!pub;line;c=1\n!rel|pub;line;d=1\n*;emit;write;{out}\n") == mapOf(PRODUCT to "ro.p=1\n# end\nb=1\nd=1\n"))
        // Whole lines, every one of them, in another file than the block.
        val line = "*;setline;{sys}/system_ext/etc/build.prop"
        check(block("$line;^ro\\.a=0$;ro.a=\$1{v};1\n*;forbid-in;^ro\\.a=0$;still there;{sys}/system_ext/etc/build.prop;{sys}/none/build.prop\n") ==
            mapOf("system_ext/etc/build.prop" to "ro.a=\$11.2.3\nro.b=1\nro.a=0x\n"))
        refuse("line 1: 1 lines, not 2") { block("$line;^ro\\.a=0$;x;2\n") }
        refuse("line 1: 0 lines, not 1") { block("$line;^ro\\.a$;x;1\n") }
        refuse("line 1: 2 lines, not 01") { block("$line;^ro\\.a=0;x;01\n") }
        refuse("line 1: too much") { block("*;forbid-in;^ro\\.b=1$;too much;{sys}/system_ext/etc/build.prop\n") }
        refuse("no pattern") { block("$line;(;x;1\n") }
        refuse("outside of the system directory") { block("*;setline;/etc/build.prop;a;b;1\n") }
        refuse("no none/build.prop in the base") { block("*;setline;{sys}/none/build.prop;a;b;1\n") }
        val end = "*;emit;write;{out}\n"
        refuse("line 1: nobody fills {w}") { block("*;line;{w}\n$end") }
        refuse("line 1: no file none.txt") { block("*;rows;none.txt\n$end") }
        refuse("line 2: gone 1.2.3") { block("*;line;a=1\n*;require;a=2;gone {v}\n$end") }
        refuse("line 2: here") { block("*;line;a=1\n*;forbid;^a=;here\n$end") }
        refuse("line 3: twice log.a=I (once)") { block("*;line;log.a=V\n*;text;more_x.txt\n*;unique;text;twice %s (once)\n$end") }
        refuse("unknown operation") { block("*;sub;a;b;1\n$end") }
        refuse("another number of arguments") { block("*;emit;write\n") }
        refuse("emit retail") { block("*;line;a\n*;emit;retail;{out}\n") }
        refuse("emit write") { block("*;line;a\n*;emit;write;{sys}/$PRODUCT\n") }
        refuse("lines that go nowhere") { block("*;line;a\n") }
        refuse("changes nothing") { block("*;print;a\n") }
        refuse("not a condition") { block("*\n") }
        refuse("experiments") { block("*;line;a\n*;explines\n$end", flags = setOf("exp1")) }
        refuse("set by hand") { block("*;line;ro.lumen.source_commit=1\n$end") }
        refuse("no last line end") { block("*;line;a\n$end", from = mapOf(PRODUCT to "a".bytes())) }
        refuse("no $PRODUCT in the base") { block("*;line;a\n$end", from = mapOf("build.prop" to "a\n".bytes())) }
        refuse("no release name") { block("*;about;row;1 2\n") }
        refuse("carriage return") { block("*;line;a\r\n$end") }

        // The row of the recipe hands on what its value names, the words of the model and the records, and two of its inputs by the words that name them.
        put("system/$PRODUCT", "a=1\n")
        val row = "rel\tline\t{tag} {vcode} {stats_apps}\n*\trows\t{PROPF}\nusb\trows\t{LPROPF}\n*\temit\twrite\t{out}\n"
        check(text("props-block", PRODUCT, "tag=t-1 vname=1", "props.tsv" to row.bytes(), "one.txt" to "b=2\n".bytes(), "two.txt" to "c=3\n".bytes(), "vendor.txt" to "d=4\n".bytes(), "update.txt" to "e=5\n".bytes(),
            model = neutralModel(setOf("rel"), mapOf("PROPF" to "devices/x/one.txt", "LPROPF" to "devices/x/two.txt"))) == "a=1\nt-1 1020399 a.b,c.d\nb=2\n")
    },
    "update" to {
        val rows = UPDATE.lines().drop(2).dropLast(1)
        check(LayerEditUpdate.channel(UPDATE.bytes(), "hb-nogms") == rows)
        check(LayerEditUpdate.channel(UPDATE.bytes(), "hb-test") == rows.dropLast(1) + "${URL}test.json")
        val made = LayerEditBlock.apply(LayerBlockInputs("*\tota\tu.txt\t{c}\n*\tunique\tota\n*\temit\twrite\t{out}\n".bytes(), mapOf("u.txt" to UPDATE.bytes()), mapOf("c" to "hb-nogms"), emptySet()), tree, PRODUCT)
        check(made.getValue(PRODUCT).decodeToString() == "ro.p=1\n# end\n" + rows.joinToString("") { "$it\n" })
        fun ask(text: String = UPDATE, channel: String = "hb-nogms") = run("update-props", ".", channel, "update.txt" to text.bytes())
        ask()
        for (channel in listOf("", "hb", "none", "hb-nogms ")) refuse("unknown channel") { ask(channel = channel) }
        for ((from, to) in listOf("armfw," to "armfw,mboot,", "gate=1" to "gate=0", "device=hb" to "device=hb2", "last_copy=xgimiconfig\n" to "", "z9x-hb" to "z9x", "nogms" to "test", "# note" to "a=b"))
            refuse("other keys, order or values") { ask(UPDATE.replaceFirst(from, to)) }
        refuse("other keys, order or values") { ask((rows.drop(1) + rows.first()).joinToString("\n")) }
    },
    "certificates" to {
        val (a, b, old) = listOf(1, 2, 3).map { layerCertificate(it) }
        val first = "ota.x509.pem"
        val next = "ota_next.x509.pem"
        fun ask(own: ByteArray, base: ByteArray = layerArchive("testkey.x509.pem" to old, stored = false)) { put("system/etc/base.zip", base); run("certificates-base", "etc/base.zip", null, "own.zip" to own) }
        ask(layerArchive(first to a, next to b))
        check(LayerEditUpdate.certificates(layerArchive(first to a, next to old)).map { it.serialNumber.toInt() } == listOf(1, 3))
        refuse("other entries") { ask(layerArchive(next to b, first to a)) }
        refuse("other entries") { ask(layerArchive(first to a)) }
        refuse("other entries") { ask(layerArchive(first to a, next to b, "more" to b)) }
        refuse("not one stored certificate") { ask(layerArchive(first to a, next to b, stored = false)) }
        refuse("not one stored certificate") { ask(layerArchive(first to a + b, next to b)) }
        refuse("not one stored certificate") { ask(layerArchive(first to "\n$a", next to b)) }
        // Without a base there is nothing to compare with, and two keys are asked for all the same.
        run("certificates", ".", null, "own.zip" to layerArchive(first to a, next to old))
        refuse("twice the same") { run("certificates", ".", null, "own.zip" to layerArchive(first to a, next to a)) }
        refuse("one of the base") { ask(layerArchive(first to a, next to old)) }
        refuse("one of the base") { ask(layerArchive(first to a, next to b), layerArchive()) }
        refuse("not RSA with 4096 bits") { ask(layerArchive(first to a, next to layerCertificate(4, 2048))) }
        refuse("no certificate") { ask(layerArchive(first to a, next to "-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----\n")) }
        refuse("other entries") { ask("nothing".bytes()) }
        refuse("too long") { ask(layerArchive(first to "n".repeat((1 shl 16) + 1), next to b)) }
    },
    "scripts" to {
        fun model(script: String, code: String = "G0999"): String { put("system/etc/a.sh", script); return text("model-code", "etc/a.sh", code) }
        check(model("case x in\n  G0082|G0130) A=1 ;;\nesac\n") == "case x in\n  G0999|G0082|G0130) A=1 ;;\nesac\n")
        check(model("# G0082|\nMODELS=\" G0082 G0130 \"\nfi") == "# G0082|\nMODELS=\" G0999 G0082 G0130 \"\nfi")
        refuse("0 lists, not one") { model("case x in\n G0082|G0130) ;;\n") }
        refuse("2 lists, not one") { model("  G0082|\nMODELS=\" G0082 \"\n") }
        refuse("already there") { model("  G0082|G0130)\n", "G0130") }
        refuse("already there") { model("MODELS=\" G0082 \"\n", "G0082") }
        for (code in listOf("", "g0999", "G09991", "G099", "G0|99")) refuse("no code of a model") { model("  G0082|\n", code) }

        // movw r1, #44100 and movweq r0, #48000, as an assembler writes them.
        check(LayerEditScripts.move(1, 44100).toList() == listOf(0x4a, 0xf6, 0x44, 0x41).map { it.toByte() })
        check(LayerEditScripts.move(0, 48000).toList() == listOf(0x4b, 0xf6, 0x80, 0x30).map { it.toByte() })
        val code = LayerEditScripts.move(1, 44100) + byteArrayOf(-120, 66, 4, -65) + LayerEditScripts.move(0, 48000)
        val library = ByteArray(5) { 7 } + code + ByteArray(3) { 9 }
        val after = ByteArray(5) { 7 } + code.copyOf(8) + LayerEditScripts.move(0, 44100) + ByteArray(3) { 9 }
        fun build(before: ByteArray = library, at: Int = 13, result: ByteArray = after) = LayerEditScripts.Build(digest(before), at, digest(result))
        check(LayerEditScripts.feeding(library, build()).contentEquals(after) && library[14] == 0xf6.toByte())
        refuse("another build") { LayerEditScripts.feeding(library) }
        refuse("another build") { LayerEditScripts.feeding(library, build(after)) }
        for (at in listOf(0, 12, 14, 16, 17, 40)) refuse("other code in this place") { LayerEditScripts.feeding(library, build(at = at)) }
        refuse("other code in this place") { LayerEditScripts.feeding(after, build(after)) } // done already
        refuse("another result") { LayerEditScripts.feeding(library, build(result = library)) }
    },
    "contexts" to {
        fun label(type: String) = "u:object_r:$type:s0"
        val first = "# rules\n/(.*)? ${label("any")}\n\n/system(/.*)?\t${label("sys")}\n/system/bin/a\\.b  --  ${label("exact")}\n/system/lib(64)?(/.*)? ${label("lib")}\n/x -d ${label("x_dir")}\n/x -l <<none>>\n"
        val second = "/system/lib/deep(/.*)? -l ${label("deep_link")}\n/system/bin/.* ${label("late")}\n"
        val rules = LayerContexts.read(listOf("plat" to first.bytes(), "none" to ByteArray(0), "ext" to second.bytes()))
        check(rules.size == 8)
        for ((path, kind, wanted) in listOf(Triple("/", LayerNodeKind.DIRECTORY, "any"), Triple("/system", LayerNodeKind.DIRECTORY, "sys"), Triple("/systems", LayerNodeKind.FILE, "any"),
            // The rule without a pattern stands before a later one that matches as well, but only for a file.
            Triple("/system/bin/a.b", LayerNodeKind.FILE, "exact"), Triple("/system/bin/a.b", LayerNodeKind.LINK, "late"), Triple("/system/bin/axb", LayerNodeKind.FILE, "late"),
            Triple("/system/lib64/n", LayerNodeKind.FILE, "lib"), Triple("/system/lib/deep/n", LayerNodeKind.LINK, "deep_link"), Triple("/system/lib/deep/n", LayerNodeKind.FILE, "lib"),
            Triple("/x", LayerNodeKind.DIRECTORY, "x_dir"), Triple("/x", LayerNodeKind.FILE, "any"))) check(rules.label(path, kind) == label(wanted)) { "$path $kind ${rules.label(path, kind)}" }
        check(rules.label("/x", LayerNodeKind.LINK) == null && LayerContexts.read(listOf("one" to "/a ${label("a")}\n".bytes())).label("/b", LayerNodeKind.FILE) == null)
        fun read(text: String) = LayerContexts.read(listOf("one" to text.bytes()))
        refuse("no last line end") { read("/a ${label("a")}") }
        refuse("file contexts: no rule") { read("# nothing\n") }
        refuse("one line 2: no rule") { read("\n/a\n") }
        refuse("no rule") { read("/a -x ${label("a")}\n") }
        refuse("no label") { read("/a system_file\n") }
        refuse("no pattern") { read("/a( ${label("a")}\n") }

        // The row asks for the label of every node of the partition, with the rules of this tree.
        put("system/etc/one", "/(.*)? ${label("any")}\n/system/etc(/.*)? ${label("etc")}\n/system/link -l ${label("link")}\n"); put("system/etc/two", ""); put("system/link", "->etc")
        attributes += mapOf("system/etc" to "etc", "system/etc/one" to "etc", "system/etc/two" to "etc", "system/link" to "link").mapValues { ImageAttributes("0644", 0, 0, label(it.value)) }
        run("contexts", ".", "etc/one etc/two")
        put("system/etc/more", "")
        refuse("1 nodes with another label") { run("contexts", ".", "etc/one etc/two") }
    },
    // The questions that only the image check of this family has. Every one has a tree that it accepts and one that it does not.
    "image" to {
        val rows = """
            *;need;tag;flags;base;new
            *;flag;trial;tag;.*-release-trial
            *;cut;tag;-trial
            *;flag;public;tag;[a-z]+-\\d+\\.\\d+-release
            *;flag-prop;plain;system/product/etc/build.prop;ro.url;.*/plain\\.json
            *;flag-all;quiet;public;plain
            *;flag-all;quiet;public;trial
            *;gone-area;system/;-system/bin/
            *;swap-capex
            *;mode-free;lost+found
            *;append;system/product/etc/build.prop
            *;lines-all;system/etc/init/a.rc;a.rc lacks a line;on boot;    start one
            *;adb-keys;trial;system/etc/trial.rc;system/etc/trial_keys
            trial;flag-file;held;system/etc/trial_keys
            trial,held;key-line;system/etc/trial_keys;[A-Za-z0-9+/]{8,}={0,2}( [!-~]+)?\\n?;no key line
            !quiet;fail;a loud image
            public;let-re;ver;tag;[a-z]+-(.*)-release
            public;prop-is;system/product/etc/build.prop;last;ro.version;{ver};the version is @got@, not {ver}
            public;blob;${digest("vendor file".bytes())};a file of the vendor
            public;blob;${digest(ByteArray(0))};nothing
            public;blob-scan;empty
            public;prop-re;system/product/etc/build.prop;last;ro.url;https://a\\.b/(plain|test)\\.json;the address is @got@
            *;prop-lines;system/product/etc/build.prop;ro.install;1;the lines are @got@
        """.trimIndent().replace("\\\\", "\\")
        val good = mapOf(PRODUCT to "ro.a=1\nro.version=1.2\nro.url=https://a.b/other.json\nro.url=https://a.b/plain.json \nro.url=https://a.b/plain.json\nro.install=1\n", "etc/init/a.rc" to "# one\non boot\n    start one\n")
        fun ask(changed: Map<String, String?> = emptyMap(), tag: String = "hb-1.2-release", text: String = rows, /** What lies beside the system directory. */ beside: Map<String, String> = mapOf("init" to "->/system/x", "etc" to "->/system/x", "init.rc" to "on boot\n")): List<String> {
            clear(); base[PRODUCT] = "ro.a=1\n".bytes()
            for ((path, content) in good + changed) if (content != null) put("system/$path", content)
            for ((path, content) in beside) put(path, content)
            return problems { run("image-asked-tag", ".", "tag=$tag", "verify.tsv" to tabs(text), "log.txt" to ByteArray(0), "kept.tsv" to ByteArray(0), model = neutralModel(setOf("lumen"))) }
        }
        fun one(name: String, vararg changed: Pair<String, String?>, tag: String = "hb-1.2-release") = ask(changed.toMap(), tag).let { check(it == listOf(name)) { "$name in $it" } }
        fun prop(name: String, old: String, new: String) = one(name, PRODUCT to good.getValue(PRODUCT).replace(old, new).also { check(it != good[PRODUCT]) })
        check(ask().isEmpty()) { ask() }
        one("system/$PRODUCT does not begin with what the base has there", PRODUCT to "# first\n${good[PRODUCT]}"); prop("system/$PRODUCT does not begin with what the base has there", "ro.a=1", "ro.a=2")
        for (init in listOf("on boot\n", "on boot\n  start one\n", null)) one("a.rc lacks a line", "etc/init/a.rc" to init)
        // Only the last line of a key counts, and its blanks do not. For the properties themselves they do.
        prop("the address is https://a.b/plain.json ", "plain.json\nro.i", "plain.json \nro.i")
        check(ask(mapOf(PRODUCT to good.getValue(PRODUCT).replace("plain.json\nro.i", "test.json\nro.i"))) == listOf("a loud image"))
        check(ask(mapOf(PRODUCT to good.getValue(PRODUCT).replace("ro.url", "ro.uri"))) == listOf("a loud image", "the address is "))
        prop("the version is 1.3, not 1.2", "version=1.2", "version=1.3"); check(ask(tag = "hb-1.3-release") == listOf("the version is 1.2, not 1.3"))
        for ((lines, name) in listOf("" to "[]", "ro.install=1\nro.install=1\n" to "[ro.install=1, ro.install=1]", "ro.install=0\nro.install=1\n" to "[ro.install=0, ro.install=1]", "ro.install=1 \n" to "[ro.install=1 ]", " ro.install=1\n" to "[]")) prop("the lines are $name", "ro.install=1\n", lines)
        one("system/lib/x is a file of the device", "lib/x" to "vendor file"); one("system/lib/x is a file of the device", "lib/x" to "")
        // The same file beside the system directory is in the image as well.
        check(ask(mapOf("lib/x" to "vendor file"), beside = mapOf("x.bin" to "vendor file", "vendor/lib/x.so" to "", "bin" to "->/system/x", "init.rc" to "vendor")) == listOf("system/lib/x", "vendor/lib/x.so", "x.bin").map { "$it is a file of the device" })
        val key = "is in the image, and only a test image has a key for adb"
        for (path in listOf("etc/security/adb_keys", "etc/trial.rc", "etc/trial_keys")) one("system/$path $key", path to "x")
        check(ask(beside = mapOf("adb_keys" to "x", "etc" to "->/system/x")) == listOf("adb_keys $key") && ask(mapOf("etc/my_adb_keys" to "x")).isEmpty())
        // The image for a trial is the public one with two files more, and no other key.
        val trial = arrayOf<Pair<String, String?>>("etc/trial.rc" to "x", "etc/trial_keys" to "QUJDREVGR0g= a@b\n")
        check(ask(trial.toMap(), "hb-1.2-release-trial").isEmpty())
        one("no key line", *trial, "etc/trial_keys" to "QUJDREVGR0g= a b\n", tag = "hb-1.2-release-trial"); one("no key line", *trial, "etc/trial_keys" to "QUJDREVGR0g=\u00e9", tag = "hb-1.2-release-trial")
        one("system/etc/adb_keys $key", *trial, "etc/adb_keys" to "x", tag = "hb-1.2-release-trial")
        check(ask(mapOf("etc/trial.rc" to "x"), "hb-1.2-release-trial").isEmpty())
        // An image that is not public has no version in its name, and nobody looks for the files of the vendor.
        check(ask(mapOf("lib/x" to "vendor file"), "hb-usb") == listOf("a loud image"))

        for ((row, reason) in listOf("flag-all;a;b" to "no flag b", "flag-all;a;!b" to "no flag !b", "adb-keys;b;x" to "no flag b", "cut;b;x" to "no word b", "let-re;a;b;(.*)" to "no word b", "let-re;a;tag;.*" to "no group in .*", "let-re;a;tag;(" to "no pattern (",
            "blob;x;y" to "no digest x", "blob-scan;all" to "no way all to look at the files", "blob-scan;empty" to "no list before", "prop-re;system/a;any;b;c;d" to "no way any to read a property", "own-apks;a;kept.tsv;signed_stage" to "unknown packages signed_stage",
            "gone-area" to "unknown operation gone-area with 0 arguments", "mode-free;a;b" to "unknown operation mode-free with 2 arguments", "swap-apex" to "unknown operation swap-apex", "append;a;b" to "another number of arguments"))
            refuse("image check line 1: $reason") { ask(text = "*;$row\n") }
        refuse("image check line 2: no flag b") { ask(text = "*;flag;a;tag;x\na,b;die;x\n") }

        // A package of the plan is of this build. Another one with such a name needs its row, which knows the model by its name.
        clear(); apps["priv-app/Home/Home.apk"] = apk(layerApp("a.home")); put("system/app/Old/Old.apk", Files.readAllBytes(apk(layerApp("a.old"))))
        fun kept(list: String) = problems { run("image-asked-tag", ".", "tag=t", "verify.tsv" to tabs("*;own-apks;^a\\..*;kept.tsv;signed_stage/apps\n"), "log.txt" to ByteArray(0), "kept.tsv" to list.bytes()) }
        check(kept("system/app/Old/Old.apk\tneutral\treason\n").isEmpty() && kept("system/app/Old/Old.apk\tother\treason\n").single().endsWith("not of this build or not in it: app/Old/Old.apk"))
    },
    // What the same check needs is known from its text alone, without a tree and without a build.
    "image-text" to {
        fun read(text: String) = LayerTexts.read(LayerText.CHECK, "check", tabs(text)).uses
        val head = "*;flag;ota;flags;(.*,)?ota(,.*)?\n*;flag;public;tag;x\n"
        read("$head*;cut;tag;-trial\n*;let-re;ver;tag;(.*)\npublic,ota;prop-re;system/a;last;b;{ver};{own}\n*;gone-area;{no}\n*;own-apks;a;in/kept.tsv;signed_stage/apps\n").let { uses ->
            check(uses.words == mapOf("flags" to "*", "tag" to "*", "own" to "ota", "codename" to "*") && uses.files == mapOf("kept.tsv" to "*") && uses.asks["prop-re"] == "ota") { uses }
        }
        read("$head*;flag-prop;plain;system/a;b;c\n*;flag-all;quiet;public;!plain\nquiet;adb-keys;!quiet;system/etc/x\n")
        for ((row, reason) in listOf("flag-all;quiet;public;!plain" to "no flag !plain", "adb-keys;plain;system/etc/x" to "no flag plain", "flag-all;quiet" to "another number of arguments", "swap-capex;x" to "another number of arguments", "blob;x;y" to "no digest x"))
            refuse("check line 3: $reason") { read("$head*;$row\n") }
    },
    "add-on" to {
        val sha = "0".repeat(64)
        val zip = "zip=$sha MindTheGapps-14.0.0-arm-ATV-neutral.zip size=1 part=2 gmsversion=1.x url=https://github.com/MindTheGapps/a/b.zip\n"
        val sound = "# note\n$zip$sha 3 product/a/b.apk\n$sha 4 system/app/c.apk\n\n$zip$sha 5 system_ext/priv-app/d\n"
        check(LayerEditAddOnList.shape(sound.bytes()) == 2 to 3)
        fun ask(text: String) = run("add-on-list", ".", null, "allow.txt" to text.bytes())
        ask(sound)
        for (text in listOf("$sha 3 product/a\n$zip", "${zip}$sha 3 vendor/a\n", "${zip}$sha 3 product/../a\n", "${zip}$sha 3 product\n", "$zip$sha x product/a\n", "$zip$sha 3 product/a b\n")) refuse("no file of an archive") { ask(text) }
        for ((from, to) in listOf("-arm-" to "-arm64-", "ATV" to "TV", "size=1" to "size=x", "https" to "http", "MindTheGapps/a" to "Other/a"))
            refuse("no archive for this system") { ask(zip.replaceFirst(from, to).also { check(it != zip) } + "$sha 3 product/a\n") }
        for (text in listOf(zip, "# nothing\n")) refuse("no archive with files") { ask(text) }
    },
    "bluetooth" to {
        // The code of the library, with the instruction that changes at its end.
        val library = ByteArray(BLOCK) { 7 }
        (LayerEditScripts.move(1, 44100) + byteArrayOf(-120, 66, 4, -65) + LayerEditScripts.move(0, 48000)).copyInto(library, 100)
        val after = library.clone().also { LayerEditScripts.move(0, 44100).copyInto(it, 108) }
        put("system/$MODULE", module(library))
        val made = LayerEditorsHb.bluetooth(call("lib/hb_bt/x.so", null), LayerEditScripts.Build(digest(library), 108, digest(after)))
        check(made.keys == setOf("lib/hb_bt/x.so") && (made.values.single() as LayerMade.File).content.bytes().contentEquals(after) && !after.contentEquals(library))
        // The line itself knows one build only. Without the change it would place this library as it is.
        refuse("Bluetooth library: another build") { run("bluetooth", "lib/hb_bt/x.so") }
    },
    "module" to {
        val library = ByteArray(BLOCK) { 7 }
        put("system/apex/any.apex", module(library))
        run("module-file", "apex/any.apex", "$LIBRARY ${digest(library)}")
        refuse("$LIBRARY is another build") { run("module-file", "apex/any.apex", "$LIBRARY ${digest(ByteArray(1))}") }
        refuse("no lib/other.so in it") { run("module-file", "apex/any.apex", "lib/other.so ${digest(library)}") }
    },
    "input" to {
        run("input-line", ".", "    mount a b", "a.rc" to "on boot\n    mount a b\n".bytes())
        for (text in listOf("on boot\n    mount a c\n", "on boot\nmount a b\n", "#    mount a b\n", "    mount a b c\n", "")) refuse("a.rc lacks the line     mount a b") { run("input-line", ".", "    mount a b", "a.rc" to text.bytes()) }
        fun word(text: String, fact: String = "12ab") = run("input-word", ".", "$fact ^([0-9a-f]{4})", "a.sha256" to text.bytes())
        word("12ab  a\n")
        for ((text, found) in listOf("12ac  a\n" to "12ac", " 12ab  a\n" to "null", "# note\n12ab  a\n" to "null")) refuse("a.sha256 says $found, and the model 12ab") { word(text) }
        refuse("a.sha256 says 12ab, and the model 12ac") { word("12ab  a\n", "12ac") }
    },
    "roles" to {
        val rows = "priv-app/Home/Home.apk:a.home:home priv-app/Plain/Plain.apk:a.plain:plain app/Maybe/Maybe.apk:a.maybe:plain?"
        fun ask(rows: String) = run("roles", ".", rows)
        apps["priv-app/Home/Home.apk"] = apk(layerApp("a.home", layerActivity(layerFilter(3, HOME))))
        refuse("no package at priv-app/Plain/Plain.apk") { ask(rows) }
        apps["priv-app/Plain/Plain.apk"] = apk(layerApp("a.plain"))
        // Only the app with the question mark may be missing, and if it is there it is asked too.
        ask(rows)
        refuse("no package at app/Maybe/Maybe.apk") { ask(rows.removeSuffix("?")) }
        apps["app/Maybe/Maybe.apk"] = apk(layerApp("a.other"))
        refuse("1 problems, first app/Maybe/Maybe.apk") { ask(rows) }
    },
)

/** Arguments: the directory of the neutral file systems, private scratch directory, "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 3)
    layerRows("LAYEREDITS HB", cases, Path.of(args[1]), args[2]) { HbDesk(Path.of(args[0]).toRealPath(), it) }.let { GateReceipt.asked()?.write(cases.keys, it) }
}
