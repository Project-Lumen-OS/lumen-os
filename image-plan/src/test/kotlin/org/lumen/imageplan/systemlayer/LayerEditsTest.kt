// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// Neutral texts and packages made here, no file of a base and no APK of a build. Every expected text is written by hand.
private const val SYSTEM = "# neutral\n\nro.a=1\n ro.b = 2 \nro.c=3\nro.lineage.display.version=old\n# end\n"
private const val PRODUCT = "ro.p=1\n#ro.q=no\nro.q=2"
private const val EDITS = """# comment
[system]
ro.a=@V@ of @BID@

-ro.c
+ro.date=@DATE@=@UTC@
[product]
ro.q=@WHO@
+ro.lumen.version=@V@
+ro.lumen.build_id=x-@V@-@BID@
+ro.code=@VC@
"""

private fun String.bytes() = encodeToByteArray()

private fun inputs(edits: String = EDITS, model: String = "# stock\nro.m=a=b\n", vendor: String = "# vendor\nlog.tag.X=I\n",
    more: List<String> = listOf("[system]\n+ro.more=@WHO@\n[product]\n+ro.empty=\n"), words: Map<String, String> = mapOf("WHO" to "me,you"),
    mark: String = "# ---- model", version: String = "1.2.3-beta4", buildId: String = "202603050607-x") =
    LayerPropInputs(edits.bytes(), model.bytes(), vendor.bytes(), more.map { it.bytes() }, words, mark, version, buildId)

private fun props(inputs: LayerPropInputs, system: String = SYSTEM, product: String = PRODUCT): Pair<String, String> =
    LayerEditProps.build(system.bytes(), product.bytes(), inputs).let { (a, b) -> a.decodeToString() to b.decodeToString() }

/** One value of a small file that is filled with the version and the build id. */
private fun filled(text: String, version: String, buildId: String): String =
    props(inputs("[system]\nro.a=$text\n[product]\n+ro.lumen.version=1\n", version = version, buildId = buildId, more = emptyList())).first
        .lines().single { it.startsWith("ro.a=") }.removePrefix("ro.a=")

private const val NOTE = "devices/g0111/image/x50_power_keys.py"
private const val APP = "-> org.lumen.x50.projector ($NOTE)"
private const val REMOTE = "# XGIMI: KPPOWER (BT remote); the remote power key $APP"
private const val SECOND = "key 185 STB_POWER WAKE  # XGIMI: SECONDARY_POWER (BT remote); the remote power key, as KPPOWER (stock kPPowerPress) $APP"
private const val GEAR = "# XGIMI: MENU (gear held); game menu on HDMI game mode, four-corner reset, else Android settings $APP"
private const val SHORT = "# XGIMI: SHORTCUT; stock custom shortcut key, Remote buttons (the app or action the user gave it, else the app list) $APP"
private const val POWER = "# X50: system power key ($NOTE)"

/** Every layout with rules: what the base has and what comes out. */
private val layouts = mapOf(
    "Generic.kl" to ("# keyboard\nkey 1 ESCAPE\nkey 142 STB_POWER WAKE\n" to "# keyboard\nkey 1 ESCAPE\nkey 142 POWER WAKE  $POWER\n"),
    // Blanks between the words stay, the old note goes.
    "Vendor_0001_Product_0001.kl" to ("key 116\t STB_POWER \tWAKE # old\nkey 183   STB_POWER   WAKE\n" to
        "key 116\t POWER \tWAKE  $POWER\nkey 183   POWER   WAKE  $POWER\n"),
    "Vendor_000d_Product_3838.kl" to ("key 113 STB_POWER WAKE\nkey  127  ALL_APPS\nkey 184 ALL_APPS # old\n" to
        "key 113 STB_POWER WAKE  $REMOTE\nkey  127  TV_MEDIA_CONTEXT_MENU  $GEAR\nkey 184 TV_RADIO_SERVICE  $SHORT\n$SECOND\n"),
    // The note about 185 goes with its indented lines. New codes stand before the blank end.
    "Vendor_000d_Product_3840.kl" to ("key 113 STB_POWER WAKE\n# key 185 SECONDARY_POWER (not mapped)\n#   more of it\n# other\n#   kept\nkey 127 ALL_APPS\nkey 184 ALL_APPS\n\n" to
        "key 113 STB_POWER WAKE  $REMOTE\n# other\n#   kept\nkey 127 TV_MEDIA_CONTEXT_MENU  $GEAR\nkey 184 TV_RADIO_SERVICE  $SHORT\n" +
        "key 64 TV_AUDIO_DESCRIPTION  # XGIMI: MUSIC_SOUNDERMODE; stock Bluetooth speaker mode, not ported: a notice only $APP\n" +
        "key 88 TV_DATA_SERVICE  # XGIMI: RC_LOW_BATTERY; remote battery notice $APP\n" +
        "key 135 MACRO_1  # XGIMI: SHORTCUT_1 (RS30 remote); custom key 1, Remote buttons $APP\n" +
        "key 136 MACRO_2  # XGIMI: SHORTCUT_2 (RS30 remote); custom key 2, Remote buttons $APP\n$SECOND\n\n"),
    "Vendor_000d_Product_3841.kl" to ("key 113 STB_POWER WAKE\nkey 184 ALL_APPS" to
        "key 113 STB_POWER WAKE  $REMOTE\nkey 184 TV_RADIO_SERVICE  $SHORT\n$SECOND"),
    "Vendor_000d_Product_3842.kl" to ("key 113 STB_POWER WAKE\nkey 184 ALL_APPS\n" to
        "key 113 STB_POWER WAKE  $REMOTE\nkey 184 TV_RADIO_SERVICE  $SHORT\n$SECOND\n"),
    "Vendor_000d_Product_3843.kl" to ("key 113 STB_POWER WAKE\nkey 127 ALL_APPS\n" to
        "key 113 STB_POWER WAKE  $REMOTE\nkey 127 TV_MEDIA_CONTEXT_MENU  $GEAR\n" +
        "key 87 FOCUS  # XGIMI: FOCUS_AUTO_NEW; auto focus $APP\nkey 62 TV_CONTENTS_MENU  # XGIMI: FOCUS_MAN_NEW; manual focus $APP\n" +
        "key 172 TV_ZOOM_MODE  # XGIMI: PICTURE_MODE; the picture mode popup $APP\n" +
        "key 135 MACRO_1  # XGIMI: SHORTCUT_1; custom key 1, Remote buttons $APP\nkey 136 MACRO_2  # XGIMI: SHORTCUT_2; custom key 2, Remote buttons $APP\n" +
        "key 217 MACRO_3  # XGIMI: SHORTCUT_3; custom key 3, Remote buttons $APP\nkey 354 MACRO_4  # XGIMI: SHORTCUT_4; custom key 4, Remote buttons $APP\n"),
    // Without a rule for 185 its note stays.
    "Vendor_1d5a_Product_c081.kl" to ("# key 185 SECONDARY_POWER (not mapped)\n#   more\nkey 116 STB_POWER WAKE\n" to
        "# key 185 SECONDARY_POWER (not mapped)\n#   more\nkey 116 POWER WAKE  $POWER\n"),
    "Vendor_26e3_Product_af02.kl" to ("key 116 STB_POWER WAKE\n" to "key 116 POWER WAKE  $POWER\n"),
    "Vendor_3697_Product_0001.kl" to ("key 190 STB_POWER WAKE\nkey 75 STB_POWER WAKE\nkey 116 STB_POWER WAKE\nkey 139 ALL_APPS\n" to
        "key 190 POWER WAKE  $POWER\nkey 75 POWER WAKE  $POWER\n" +
        "key 116 WAKEUP  # X50: the vendor power HAL's STR resume key, wake only ($NOTE RESUME)\nkey 139 TV_MEDIA_CONTEXT_MENU  $GEAR\n" +
        "key 81 TV_DATA_SERVICE  # XGIMI: IR_LOW_BATTERY; remote battery notice $APP\n"),
    "Vendor_3697_Product_0002.kl" to ("key 30 STB_POWER WAKE\nkey 116 STB_POWER WAKE\nkey 260 STB_POWER WAKE\nkey 139 ALL_APPS\n" to
        "key 30 POWER WAKE  $POWER\nkey 116 POWER WAKE  $POWER\nkey 260 POWER WAKE  $POWER\nkey 139 TV_MEDIA_CONTEXT_MENU  $GEAR\n"),
)

private fun keys(vararg changed: Pair<String, String?>): Map<String, String> {
    val all = layouts.mapValues { it.value.first } + changed.mapNotNull { (name, text) -> text?.let { name to it } } - changed.filter { it.second == null }.map { it.first }.toSet()
    return LayerEditKeys.apply(all.mapValues { it.value.bytes() }).mapValues { it.value.decodeToString() }
}

private const val NAME = 0x01010003
private const val LEVEL = 0x01010009

/** An attribute of a start tag. [id] 0 is one without a number of the framework. */
private class Attribute(val name: String, val id: Int, val type: Int, val text: String?, val data: Int = 0)
private class Element(val name: String, vararg val attributes: Attribute)

private fun named(tag: String, name: String) = Element(tag, Attribute("name", NAME, 3, name))
private fun permission(name: String, level: Int?, type: Int = 0x11) =
    Element("permission", *listOfNotNull(level?.let { Attribute("protectionLevel", LEVEL, type, null, it) }, Attribute("name", NAME, 3, name)).toTypedArray())
private fun owner(name: String) = Element("manifest", Attribute("package", 0, 3, name))

/** A binary manifest. [plain] false leaves the names of numbered attributes out, as a shrinking tool does. */
private fun manifest(elements: List<Element>, short: Boolean = true, plain: Boolean = true): ByteArray {
    val ids = elements.flatMap { it.attributes.toList() }.filter { it.id != 0 }.map { it.id to it.name }.distinct()
    val strings = ids.map { if (plain) it.second else "" }.toMutableList()
    fun place(text: String): Int = (ids.size until strings.size).firstOrNull { strings[it] == text } ?: strings.size.also { strings += text }
    fun buffer(size: Int, fill: ByteBuffer.() -> Unit): ByteArray = ByteBuffer.allocate(size).order(LITTLE_ENDIAN).apply(fill).array()
    fun chunk(type: Int, header: Int, body: ByteArray) =
        buffer(8 + body.size) { putShort(type.toShort()); putShort(header.toShort()); putInt(8 + body.size); put(body) }
    val tags = elements.map { element ->
        chunk(0x0102, 16, buffer(28 + 20 * element.attributes.size) {
            putInt(1); putInt(-1); putInt(-1); putInt(place(element.name))
            putShort(20); putShort(20); putShort(element.attributes.size.toShort()); repeat(3) { putShort(0) }
            for (attribute in element.attributes) {
                putInt(-1); putInt(if (attribute.id != 0) ids.indexOf(attribute.id to attribute.name) else place(attribute.name))
                putInt(-1); putShort(8); put(0); put(attribute.type.toByte()); putInt(attribute.text?.let(::place) ?: attribute.data)
            }
        })
    }
    val texts = strings.map { text ->
        val raw = text.toByteArray(if (short) Charsets.UTF_8 else Charsets.UTF_16LE)
        fun length(n: Int) = if (n < 0x80) byteArrayOf(n.toByte()) else byteArrayOf((n shr 8 or 0x80).toByte(), n.toByte())
        if (short) length(text.length) + length(raw.size) + raw + 0 else buffer(4 + raw.size) { putShort(text.length.toShort()); put(raw) }
    }
    val data = texts.fold(ByteArray(0), ByteArray::plus).let { it.copyOf((it.size + 3) / 4 * 4) }
    val pool = chunk(0x0001, 28, buffer(20 + 4 * strings.size + data.size) {
        putInt(strings.size); putInt(0); putInt(if (short) 0x100 else 0); putInt(28 + 4 * strings.size); putInt(0)
        texts.fold(0) { at, text -> putInt(at); at + text.size }
        put(data)
    })
    val map = chunk(0x0180, 8, buffer(4 * ids.size) { for (id in ids) putInt(id.first) })
    return chunk(0x0003, 8, (listOf(pool, map) + tags + chunk(0x0103, 16, ByteArray(16))).reduce(ByteArray::plus))
}

private class Lab(private val scratch: Path, /** The key layouts that the images get. */ val placed: Path, /** The same as the edits leave them. */ val finished: Path) {
    var refused = 0
    private var serial = 0

    /** The refusal and its cause, so that no case passes because of an unrelated check. */
    fun refuse(cause: String, action: () -> Any) {
        val e = runCatching(action).exceptionOrNull()
        check(e is LayerEditRefused && cause in e.message!!) { "expected a refusal about $cause, got $e" }
        refused++
    }

    fun apk(entries: List<Pair<String, ByteArray>>): Path {
        val file = scratch.resolve("${serial++}.apk")
        ZipOutputStream(Files.newOutputStream(file)).use { out ->
            for ((name, bytes) in entries) {
                val entry = ZipEntry(name)
                if (bytes.size < 4096) { entry.method = ZipEntry.STORED; entry.size = bytes.size.toLong(); entry.crc = CRC32().apply { update(bytes) }.value }
                out.putNextEntry(entry); out.write(bytes); out.closeEntry()
            }
        }
        return file
    }

    fun apk(vararg elements: Element, short: Boolean = true, plain: Boolean = true) =
        apk(listOf("classes.dex" to "NOT A PROGRAM".bytes(), "AndroidManifest.xml" to manifest(elements.toList(), short, plain)))

    fun changed(file: Path, change: (ByteArray) -> Unit): Path = scratch.resolve("${serial++}.apk").also { Files.write(it, Files.readAllBytes(file).also(change)) }
}

/** A package that nothing may open. */
private val closed = Path.of("/nonexistent/closed.apk")
private val framework = listOf(owner("android"), permission("p.FLAG", 0x12), permission("p.BOTH", 0x10, 0x10), permission("p.OLD", 3), permission("p.OLDER", 0x103),
    permission("p.SIGNATURE", 2), permission("p.NORMAL", 0), permission("p.NOTHING", null), permission("p.HIGH", 0x20))
private val known = setOf("p.BOTH", "p.FLAG", "p.OLD", "p.OLDER")

private fun list(vararg rows: Pair<String, String>) = rows.joinToString("", "<?xml version=\"1.0\"?>\n<permissions>", "</permissions>") { (app, body) ->
    "<privapp-permissions package=\"$app\">$body</privapp-permissions>" }.bytes()

private val cases = linkedMapOf<String, Lab.() -> Unit>(
    "props" to {
        val (system, product) = props(inputs())
        check(system == "# neutral\n\nro.a=1.2.3-beta4 of 202603050607-x\n ro.b = 2 \nro.lineage.display.version=1.2.3-beta4 (kmuradoff)\n# end\n" +
            "ro.date=Thu Mar  5 06:07:00 UTC 2026=1772690820\nro.more=me,you\n") { system }
        check(product == "ro.p=1\n#ro.q=no\nro.q=me,you\nro.lumen.version=1.2.3-beta4\nro.lumen.build_id=x-1.2.3-beta4-202603050607-x\nro.code=1020304\n" +
            "ro.empty=\nlog.tag.X=I\n# ---- model\nro.m=a=b\n") { product }
        // The key of a line is what init reads, and the whole line is replaced.
        check("\nro.b=5\n" in props(inputs(EDITS.replace("-ro.c", "ro.b=5"))).first)
        check(props(inputs(model = "")).second.endsWith("log.tag.X=I\n# ---- model\n"))
    },
    "props-refused" to {
        fun edits(old: String, new: String) = inputs(EDITS.replace(old, new).also { check(it != EDITS) })
        refuse("ro.a is there 0 times") { props(inputs(), system = SYSTEM.replace("ro.a", "ro.z")) }
        refuse("ro.a is there 2 times") { props(inputs(), system = SYSTEM + "ro.a=1\n") }
        refuse("ro.c is there 0 times") { props(inputs(), system = SYSTEM.replace("ro.c", "ro.z")) }
        refuse("ro.date is already there") { props(inputs(), system = SYSTEM + "ro.date=\n") }
        refuse("product build.prop: ro.m is already there") { props(inputs(), product = "$PRODUCT\nro.m=1\n") }
        refuse("ro.m is already there") { props(inputs(model = "ro.m=1\nro.m=1\n")) }
        refuse("log.tag.X is already there") { props(inputs(), product = "$PRODUCT\nlog.tag.X=D\n") }
        refuse("ro.lineage.display.version is there 0 times") { props(inputs(), system = SYSTEM.replace("ro.lineage", "ro.other")) }
        refuse("ro.lineage.display.version is not set by hand") { props(edits("-ro.c", "ro.lineage.display.version=1")) }
        refuse("ro.lumen.source_commit is not set by hand") { props(edits("-ro.c", "+ro.lumen.source_commit=1")) }
        refuse("not exactly one ro.lumen.version") { props(edits("+ro.lumen.version=@V@", "")) }
        refuse("not exactly one ro.lumen.version") { props(edits("+ro.lumen.version=@V@", "-ro.lumen.version")) }
        refuse("not exactly one ro.lumen.version") { props(edits("-ro.c", "+ro.lumen.version=1")) }
        refuse("no release name") { props(edits("+ro.lumen.version=@V@", "+ro.lumen.version=a b")) }
        refuse("edits line 1: before [system]") { props(inputs("ro.a=1\n$EDITS")) }
        for (bad in listOf("-ro.c=1", "ro.c", "+ro.c", "ro c=1", "=1", "  # late comment")) refuse("edits line 5: bad edit") { props(edits("-ro.c", bad)) }
        refuse("edits line 10: unknown placeholder") { props(edits("+ro.lumen.build_id=x-@V@", "+ro.lumen.build_id=x-@NO@")) }
        refuse("more edits 1 line 2: unknown placeholder") { props(inputs(edits = EDITS.replace("@WHO@", "me"), words = emptyMap())) }
        refuse("a line break in a value") { props(inputs(words = mapOf("WHO" to "me\nro.x=1"))) }
        for (key in listOf("ro.lineage.display.version", "ro.lumen.version", "ro.lumen.source_commit", "ro.lumen.build_id"))
            refuse("more edits 2: $key belongs to the model") { props(inputs(more = listOf("", "[product]\n+$key=1\n"))) }
        // The commit of a release stands directly behind the build id, once, and in no file without one.
        fun commit(text: String) = LayerEditProps.sourceCommit("neutral", text.toByteArray(), "0a1b").decodeToString()
        check(commit("a=1\nro.lumen.build_id=x\nb=2\n") == "a=1\nro.lumen.build_id=x\nro.lumen.source_commit=0a1b\nb=2\n")
        refuse("neutral: ro.lumen.build_id is there 0 times, not once") { commit("a=1\n# ro.lumen.build_id=x\n") }
        refuse("neutral: ro.lumen.build_id is there 2 times, not once") { commit("ro.lumen.build_id=x\nro.lumen.build_id=y\n") }
        refuse("neutral: ro.lumen.source_commit is already there") { commit("ro.lumen.build_id=x\nro.lumen.source_commit=1\n") }
        refuse("vendor rows: none") { props(inputs(vendor = "# nothing\n")) }
        refuse("vendor rows line 2: not KEY=VALUE") { props(inputs(vendor = "a=1\nb\n")) }
        refuse("model line 1: not KEY=VALUE") { props(inputs(model = "a b=1\n")) }
        for (mark in listOf("", "model", "# a\nro.x=1")) refuse("mark: not one comment line") { props(inputs(mark = mark)) }
        refuse("system build.prop: a carriage return") { props(inputs(), system = SYSTEM.replace("\n", "\r\n")) }
        refuse("product build.prop: not UTF-8") { LayerEditProps.build(SYSTEM.bytes(), byteArrayOf(-1), inputs()) }
    },
    "version" to {
        val id = "202612312359"
        for ((version, code) in mapOf("0.0.0" to "99", "1.0.10" to "1001099", "1.0.10-beta1" to "1001001", "1.0.10-beta49" to "1001049",
            "2.11.3-rc1" to "2110351", "12.99.99-rc48" to "12999998")) check(filled("@VC@", version, id) == code) { version }
        for (version in listOf("1.0", "1.0.0-alpha1", "1.0.100", "1.0.0-beta", "v1.0.0", "1.0.0 ", "")) refuse("no release version") { filled("@VC@", version, id) }
        for (version in listOf("1.0.0-beta0", "1.0.0-beta50", "1.0.0-rc0", "1.0.0-rc49")) refuse("beta 1 to 49 or rc 1 to 48") { filled("@VC@", version, id) }
        // Only a file that asks for the number needs a release version.
        check(filled("@V@", "t20", id) == "t20")
    },
    "build-id" to {
        val days = listOf("Thu Jan  1", "Sun Feb  1", "Sun Mar  1", "Wed Apr  1", "Fri May  1", "Mon Jun  1", "Wed Jul  1", "Sat Aug  1", "Tue Sep  1", "Thu Oct  1", "Sun Nov  1", "Tue Dec  1")
        for ((at, day) in days.withIndex()) check(filled("@DATE@", "1", "2026%02d010009".format(at + 1)) == "$day 00:09:00 UTC 2026")
        check(filled("@UTC@ @DATE@", "1", "202802292359-tail") == "1835481540 Tue Feb 29 23:59:00 UTC 2028")
        check(filled("@BID@", "1", "any") == "any")
        for (id in listOf("", "20260101000", "x202601010000")) refuse("no minute in front") { filled("@UTC@", "1", id) }
        for (id in listOf("202602290000", "202613010000", "202601012400", "202601010060")) refuse("no such minute") { filled("@DATE@", "1", id) }
    },
    "first-start" to {
        val settings = "# first\nro.product.locale=en-US\n\npersist.sys.timezone=\n# last\n\n\n"
        val product = "# a\nro.product.locale=xx\n persist.sys.timezone = x\nro.product.locale.region=X\nro.product.locale.language=x\nimport /a.prop\nro.b=1\n\n\n"
        fun first(product: String, settings: String) = LayerEditProps.firstStart(product.bytes(), settings.bytes()).decodeToString()
        check(first(product, settings) == "# a\nimport /a.prop\nro.b=1\n# first\nro.product.locale=en-US\n\npersist.sys.timezone=\n# last\n")
        check(first("ro.b=1", "ro.c=1") == "ro.b=1\nro.c=1\n")
        refuse("already there") { first(first(product, settings), settings) }
        refuse("no setting") { first(product, "# only\n") }
        refuse("a key is there twice") { first(product, "a=1\na=1\n") }
        refuse("first start line 2: not KEY=VALUE") { first(product, "a=1\nb\n") }
    },
    "power-keys" to {
        val other = "Vendor_045e_Product_0719.kl" to "key 1 ESCAPE\n# key 2 STB_POWER WAKE\n"
        // Only changed files come back, and a file without a rule never does.
        check(keys(other, "readme.txt" to "key 1 STB_POWER") == layouts.mapValues { it.value.second })
        // A later base may have the new keys already. Its lines stay as they are.
        val settled = "key 113 STB_POWER WAKE\nkey 127 TV_MEDIA_CONTEXT_MENU # own\nkey 184 TV_RADIO_SERVICE\nkey 185  STB_POWER\tWAKE # own\n"
        check(keys("Vendor_000d_Product_3838.kl" to settled).getValue("Vendor_000d_Product_3838.kl") == settled.replaceFirst("WAKE", "WAKE  $REMOTE"))
        val resume = "key 190 STB_POWER WAKE\nkey 75 STB_POWER WAKE\nkey 116 WAKEUP # own\nkey 139 ALL_APPS\nkey 81 TV_DATA_SERVICE # own"
        check("\nkey 116 WAKEUP # own\n" in keys("Vendor_3697_Product_0001.kl" to resume).getValue("Vendor_3697_Product_0001.kl"))
        check("Vendor_26e3_Product_af02.kl" in keys("Vendor_26e3_Product_af02.kl" to "key 116 STB_POWER WAKE\n"))
    },
    "power-keys-refused" to {
        val infrared = "Vendor_3697_Product_0001.kl"
        val remote = "Vendor_000d_Product_3838.kl"
        fun changed(name: String, old: String, new: String) = keys(name to layouts.getValue(name).first.also { check(old in it) }.replaceFirst(old, new))
        refuse("missing [Generic.kl]") { keys("Generic.kl" to null) }
        for ((name, texts) in layouts) for (line in texts.first.lines().filter { it.startsWith("key") && "ESCAPE" !in it }) {
            val code = line.split(' ', '\t').filter { it.isNotEmpty() }[1]
            refuse("$name: scancode $code has not the line of the base") { changed(name, line, "") }
            refuse("$name: scancode $code") { changed(name, line, "key $code HOME") }
            refuse("$name: scancode $code twice") { changed(name, line, "$line\n$line") }
        }
        refuse("Generic.kl: scancode 142 has not") { changed("Generic.kl", " WAKE", "") }
        refuse("scancode 127 is HOME, not ALL_APPS or TV_MEDIA_CONTEXT_MENU") { changed(remote, "127  ALL_APPS", "127  HOME") }
        refuse("scancode 185 is already mapped to POWER WAKE") { keys(remote to layouts.getValue(remote).first + "key 185 POWER WAKE\n") }
        refuse("scancode 81 is already mapped to HOME") { keys(infrared to layouts.getValue(infrared).first + "key 81 HOME # x\n") }
        refuse("scancode 185 twice") { keys(remote to layouts.getValue(remote).first + "key 185 STB_POWER WAKE\n".repeat(2)) }
        // The key of the other family anywhere else: with a rule, without one, without WAKE, in a file without rules.
        refuse("Generic.kl: STB_POWER on a key") { keys("Generic.kl" to layouts.getValue("Generic.kl").first + "key 5 STB_POWER WAKE\n") }
        refuse("Generic.kl: STB_POWER on a key") { keys("Generic.kl" to layouts.getValue("Generic.kl").first + "key 142 STB_POWER\n") }
        refuse("$infrared: STB_POWER on a key") { keys(infrared to layouts.getValue(infrared).first + "key 7 STB_POWER\n") }
        refuse("Other.kl: STB_POWER on a key") { keys("Other.kl" to "key 113 STB_POWER WAKE # x\n") }
        refuse("Other.kl: a carriage return") { keys("Other.kl" to "key 1 ESCAPE\r\n") }
    },
    // The tests of the remotes replay keys on the finished layouts, so these have to be what the edits make of the placed ones.
    "finished-layouts" to {
        fun read(directory: Path) = Files.list(directory).use { all -> all.filter { "$it".endsWith(".kl") }.toList() }.associate { "${it.fileName}" to Files.readString(it) }
        val all = read(placed)
        val made = mapOf("mt9681" to LayerEditKeys.apply(all.mapValues { it.value.bytes() }).mapValues { it.value.decodeToString() },
            "play6" to LayerEditResume.LAYOUT.let { mapOf(it to LayerEditResume.user(all.getValue(it).bytes()).decodeToString()) })
        for ((name, layouts) in made) {
            val kept = read(finished.resolve(name))
            check(kept.keys == layouts.keys) { "$name: ${kept.keys} and not ${layouts.keys}" }
            for ((file, text) in layouts) check(kept[file] == text) { "$finished/$name/$file is not what the edit makes of $placed/$file" }
        }
    },
    "empty-zip" to {
        val full = ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { it.putNextEntry(ZipEntry("a")); it.write(1) } }.toByteArray()
        val empty = LayerEdits.emptyZip(full)
        check(empty.size == 22 && empty.contentEquals(ByteArrayOutputStream().also { ZipOutputStream(it).close() }.toByteArray()))
        refuse("no entry already") { LayerEdits.emptyZip(empty) }
        for (other in listOf(ByteArray(0), "P".bytes(), "neutral".bytes())) refuse("is no zip") { LayerEdits.emptyZip(other) }
    },
    "debloat" to {
        val paths = setOf("system/app", "system/app/One", "system/app/One/One.apk", "system/app/One/oat", "system/app/One/oat/x", "system/app/OneMore",
            "system/app/Two.apk", "system/app/Two2.apk", "system/app/Sub", "system/app/Sub/Two.apk", "system/link")
        val head = "layer-debloat\t1\npath\tkept\twhy\n"
        fun table(vararg lines: String) = LayerDebloat.read((head + lines.joinToString("") { (if ('\t' in it) it else "$it\t-\tneutral") + "\n" }).bytes())
        fun gone(vararg lines: String, recipe: String = "one") = table(*lines).removed(recipe, paths)
        val whole = setOf("system/app/One", "system/app/One/One.apk", "system/app/One/oat", "system/app/One/oat/x")
        check(gone("system/app/One", "system/link") == whole + "system/link")
        // Who keeps a path keeps what lies below it, and the row still has to be about something in his base.
        val kept = arrayOf("system/app/One\ttwo three\tneutral", "system/link")
        check(gone(*kept) == whole + "system/link" && gone(*kept, recipe = "two") == setOf("system/link") && gone(*kept, recipe = "three") == setOf("system/link"))
        refuse("line 3: not in the base: system/app/Three") { gone("system/app/Three\tone\tneutral") }
        // A star ends at the next directory.
        check(gone("system/app/Two*") == setOf("system/app/Two.apk", "system/app/Two2.apk"))
        check(gone("system/*/One/oat") == setOf("system/app/One/oat", "system/app/One/oat/x"))
        check(gone().isEmpty())
        refuse("line 4: not in the base: system/app/Three") { gone("system/link", "system/app/Three") }
        for (entry in listOf("system/app/Three*", "system/*.apk", "system/app/Tw?.apk", "app/One", "system/app/two.apk")) refuse("line 3: not in the base") { gone(entry) }
        for (entry in listOf("/system/link", "system/../system/link", "..", "system/app/One/", "system//link")) refuse("line 3: bad path") { table(entry) }
        for (row in listOf("system/link\t-", "system/link\t-\t-", "system/link\t\tneutral", "\t-\tneutral", "system/link\t-\tneutral\tmore")) refuse("line 3: not a path, who keeps it and a reason") { table(row) }
        for (text in listOf("", "system/link\n", head.replace("1", "2"), head.replace("kept\twhy", "why\tkept"))) refuse("not the head of its format") { LayerDebloat.read(text.bytes()) }
        refuse("twice or inside another entry: [system/link]") { gone("system/link", "system/link") }
        refuse("[system/app/Two.apk]") { gone("system/app/Two*", "system/app/Two.apk") }
        refuse("[system/app/One/oat]") { gone("system/app/One/oat", "system/app/One") }
        // The table says nothing about a recipe that nobody has, and no row is there that every recipe leaves alone.
        val recipes = setOf("one", "two", "three")
        check(table(*kept).wrong(recipes) == null)
        check(table(*kept).wrong(setOf("one", "two")) == "removal list line 3: no model has the recipe three" && table("system/link", "system/app\tone two three\tneutral").wrong(recipes) == "removal list line 4: every recipe keeps it")
        // The class path names the module, and not one whose name only begins so.
        check(LayerDebloat.modules(setOf("a/com.a.apex", "com.b.c.capex", "a/com.a", "apex/x.apex/y")) == listOf("com.a", "com.b.c"))
        check(LayerDebloat.needed("com.a", "\u0000/apex/com.a/javalib/a.jar".bytes()) && !LayerDebloat.needed("com.a", "/apex/com.a.b/javalib/a.jar".bytes()))
    },
    "privileged" to {
        for (short in listOf(true, false)) for (plain in listOf(true, false))
            check(LayerEditApps.privileged(apk(*framework.toTypedArray(), short = short, plain = plain)) == known) { "short=$short plain=$plain" }
        // Lengths with two parts, in both forms.
        val long = "p." + "L".repeat(300)
        for (short in listOf(true, false)) check(LayerEditApps.privileged(apk(permission(long, 0x10), short = short)) == setOf(long))
        // The number of an attribute decides, not its name.
        check(LayerEditApps.privileged(apk(permission("p.A", 0x10), Element("permission", Attribute("protectionLevel", 0x01010001, 0x11, null, 0x10), Attribute("name", NAME, 3, "p.B")))) == setOf("p.A"))
        refuse("defines no privileged permission") { LayerEditApps.privileged(apk(owner("android"), permission("p.SIGNATURE", 2))) }
        refuse("protectionLevel is no number") { LayerEditApps.privileged(apk(permission("p.A", 1, 0x01))) }
        refuse("a permission without a sound name") { LayerEditApps.privileged(apk(Element("permission", Attribute("protectionLevel", LEVEL, 0x11, null, 0x10)))) }
    },
    "allow-list" to {
        fun wants(app: String, vararg names: String) = arrayOf(owner(app), *names.map { named("uses-permission", it) }.toTypedArray())
        val apps = mapOf("system/priv-app/B/B.apk" to apk(*wants("app.b", "p.OLD", "p.FLAG", "p.OLD", "p.SIGNATURE", "p.unknown")),
            "system/priv-app/A/A.apk" to apk(owner("app.a"), named("uses-permission-sdk-23", "p.BOTH"), named("permission", "p.FLAG"), short = false),
            "system/priv-app/C/C.apk" to apk(*wants("app.c", "p.SIGNATURE")), "system/priv-app/D/D.apk" to apk(*wants("app.d", "p.OLD")),
            "system/app/E/E.apk" to apk(*wants("app.e", "p.OLD")), "system/priv-app/A/split/F.apk" to closed)
        val text = LayerEditApps.list(apps, known, mapOf("app.b" to setOf("p.OLD"), "app.d" to setOf("p.OLD"), "app.a" to setOf("p.OLD"))).decodeToString()
        check(text == """<?xml version="1.0" encoding="utf-8"?>
<!-- Lumen OS: /system/etc/permissions/privapp-permissions-lumen.xml (0644, root:root, system_file), made
     by tools/build/check_privapp.py gen: every privileged permission (framework-res) that the manifest of
     this tree's own app in /system/priv-app requests. The image build writes it: do not edit. -->
<permissions>
    <privapp-permissions package="app.a">
        <permission name="p.BOTH"/>
    </privapp-permissions>
    <privapp-permissions package="app.b">
        <permission name="p.FLAG"/>
    </privapp-permissions>
</permissions>
""") { text }
        // A partition that is the system directory itself has no system/ in front.
        val open = LayerEditApps.list(apps, known, emptyMap())
        check(LayerEditApps.list(apps.mapKeys { it.key.removePrefix("system/") }, known, emptyMap()) contentEquals open)
        check("package=\"app.d\"" in open.decodeToString() && open.decodeToString().count { it == '\n' } == 16)
        for (part in listOf("product", "system_ext")) refuse("system/$part/priv-app/B/B.apk is not in the system partition") {
            LayerEditApps.list(apps + ("system/$part/priv-app/B/B.apk" to apps.values.first()), known, emptyMap()) }
        refuse("no privileged app") { LayerEditApps.list(apps.filterKeys { "/app/" in it }, known, emptyMap()) }
        fun one(vararg elements: Element) = LayerEditApps.list(mapOf("priv-app/A/A.apk" to apk(*elements)), known, emptyMap())
        refuse("no package name") { one(named("uses-permission", "p.OLD")) }
        for (name in listOf("", "a\"b", "a<b", "a b", "\u0430")) {
            refuse("a manifest without a sound package") { one(owner(name)) }
            refuse("a uses-permission without a sound name") { one(owner("a"), named("uses-permission", name)) }
        }
        refuse("a uses-permission without a sound name") { one(owner("a"), Element("uses-permission", Attribute("name", NAME, 1, null, 7))) }
    },
    "partitions" to {
        fun app(name: String) = apk(owner(name), named("uses-permission", "p.OLD"), named("uses-permission", "p.FLAG"), named("uses-permission", "p.free"))
        val apps = mapOf("system/priv-app/A/A.apk" to app("a"), "system/product/priv-app/B/B.apk" to app("b"), "system/system_ext/priv-app/C/C.apk" to app("c"))
        val given = "<permission name=\"p.OLD\"/>"
        val both = "$given<deny-permission name=\"p.FLAG\"/>"
        val lists = mapOf("system/etc/permissions/a.xml" to list("a" to given), "system/etc/sysconfig/a.xml" to list("a" to "<deny-permission name=\"p.FLAG\"/>"),
            "system/product/etc/permissions/b.xml" to list("b" to both), "system/system_ext/etc/permissions/c.xml" to list("x" to "", "c" to both))
        fun missing(lists: Map<String, ByteArray>, apps: Map<String, Path> = emptyMap()) = LayerEditApps.missing(mapOf("system/app/X/X.apk" to closed) + apps, lists, known)
        check(missing(lists, apps).isEmpty()) { missing(lists, apps) }
        check(missing(lists.mapKeys { it.key.removePrefix("system/") }, apps.mapKeys { it.key.removePrefix("system/") }).isEmpty())
        // The list of another partition is no answer.
        val moved = lists - "system/product/etc/permissions/b.xml" + ("system/etc/permissions/b.xml" to list("b" to both)) - "system/system_ext/etc/permissions/c.xml" +
            ("system/system_ext/etc/permissions/deep/c.xml" to list("c" to both))
        check(missing(moved, apps) == listOf("system/product/priv-app/B/B.apk: b has no answer in the lists of product for p.FLAG, p.OLD",
            "system/system_ext/priv-app/C/C.apk: c has no answer in the lists of system_ext for p.FLAG, p.OLD")) { missing(moved, apps) }
        check(missing(lists - "system/etc/sysconfig/a.xml", apps) == listOf("system/priv-app/A/A.apk: a has no answer in the lists of system for p.FLAG"))
        // What cannot be read is a finding too, and the rest is still checked.
        val broken = missing(lists + ("system/etc/permissions/z.xml" to "<permissions>".bytes()) - "system/etc/permissions/a.xml",
            apps + ("system/priv-app/Z/Z.apk" to apk(listOf("classes.dex" to ByteArray(1)))))
        check(broken.map { it.substringBefore(':') } == listOf("system/etc/permissions/z.xml", "system/priv-app/A/A.apk", "system/priv-app/Z/Z.apk")) { broken }
        check("no readable XML in z.xml" in broken[0] && "not one manifest" in broken[2]) { broken }
        // Denials of the system partition only, and the first of two answers counts.
        check(LayerEditApps.denied(lists + ("system/etc/permissions/b.xml" to list("a" to "<permission name=\"p.FLAG\"/><deny-permission name=\"p.OLD\"/>", "d" to both))) ==
            mapOf("a" to setOf("p.FLAG"), "d" to setOf("p.FLAG")))
        for (text in listOf("", "<permissions>", "<!DOCTYPE permissions [<!ENTITY a \"text\">]><permissions>&a;</permissions>"))
            refuse("no readable XML in a.xml") { LayerEditApps.denied(mapOf("etc/permissions/a.xml" to text.bytes())) }
    },
    "props-without-model" to {
        // A model whose properties an init file sets has no lines here. The mark stays.
        val (system, product) = props(inputs(EDITS + "+ro.url=@URL@\n+ro.id=@ID@\n", model = "", words = mapOf("WHO" to "me,you", "URL" to "https://a.b/c-d.json", "ID" to "x-1.2.3-beta4-202603050607np")))
        check(system == props(inputs()).first)
        check(product == "ro.p=1\n#ro.q=no\nro.q=me,you\nro.lumen.version=1.2.3-beta4\nro.lumen.build_id=x-1.2.3-beta4-202603050607-x\nro.code=1020304\n" +
            "ro.url=https://a.b/c-d.json\nro.id=x-1.2.3-beta4-202603050607np\nro.empty=\nlog.tag.X=I\n# ---- model\n") { product }
        refuse("unknown placeholder") { props(inputs(EDITS + "+ro.url=@URL@\n", model = "")) }
    },
    "model-props" to {
        val sums = listOf("1".repeat(64), "2".repeat(64))
        val table = "# neutral\n## Two versions of one model,\n## and one of another.\n#model\tstock\n" +
            "M0001\tv1.0.1\tab_model_prop_one.txt\t${sums[0]}\tD1\tread\n\nM0001\tv1.0.12\tab_model_prop_one.txt\t${sums[1]}\tD2\tread\nN000X\tv2.10.0\tcd_model_prop_2.txt\t${sums[1]}\tE\trule\n"
        val one = "# lines of a neutral model\n# read by the first program\n# with more to say\nro.x.a=One\n\n# read by the second\nvendor.b=[1,2]\n"
        val two = "ro.x.c=a:b/c+d@e=f\n# without a reader\nro.x.d=-1\n"
        fun rc(text: String = table, first: String = one, second: String = two, name: String = "lumen_model_props.tsv") =
            LayerModelProps.rc(name, text.bytes(), mapOf("ab_model_prop_one.txt" to first.bytes(), "cd_model_prop_2.txt" to second.bytes())).decodeToString()
        fun block(model: String, stock: String, file: String, sum: String, vararg lines: String) = "\n# $model on $stock: $file (stock sha256 $sum)\n" +
            "on early-init && property:ro.boot.xgimi.modelname=$model && property:ro.vendor.build.version.incremental=$stock\n" + lines.joinToString("") { "    setprop $it\n" }
        val made = rc()
        // The whole head, because it is a part of the image like the blocks.
        val head = """
            # SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
            # GENERATED by tools/devices/model_props.py rc from lumen_model_props.tsv: do not edit by hand.
            # The stock model properties. The stock XGIMI init loads /vendor/etc/xgimimodelname/<model>/build.prop at every boot,
            # LineageOS init does not. Each block below sets the lines of one stock file at early-init, before the vendor HWC and
            # every other service starts, only on the model and vendor firmware whose file it is. Init builtins only; the vendor
            # is not changed.
            # Two versions of one model,
            # and one of another.
        """.trimIndent() + "\n"
        check(made == head + block("M0001", "v1.0.1", "ab_model_prop_one.txt", sums[0], "ro.x.a One", "vendor.b [1,2]") +
            block("M0001", "v1.0.12", "ab_model_prop_one.txt", sums[1], "ro.x.a One", "vendor.b [1,2]") +
            block("N000X", "v2.10.0", "cd_model_prop_2.txt", sums[1], "ro.x.c a:b/c+d@e=f", "ro.x.d -1")) { made }

        refuse("no name of a table") { rc(name = "model_props.tsv") }
        for ((old, new) in listOf("M0001\tv1.0.1\t" to "M001\tv1.0.1\t", "\tv1.0.1\t" to "\t1.0.1\t", "\tE\trule" to "\tE\tall", "\tE\trule" to "\tE", "\tE\t" to "\te\t",
            "\t${sums[0]}\t" to "\t1\t", "cd_model_prop_2.txt" to "cd_prop.txt")) refuse("bad row") { rc(table.replaceFirst(old, new).also { check(it != table) }) }
        refuse("twice") { rc(table.replace("v1.0.12", "v1.0.1")) }
        refuse("no row") { rc("# nothing\n") }
        refuse("other files than its rows name: [cd_model_prop_2.txt]") { rc(table.lines().filterNot { it.startsWith("N") }.joinToString("\n")) }
        refuse("other files than its rows name: [ab_model_prop_one.txt]") { LayerModelProps.rc("a_model_props.tsv", table.bytes(), mapOf("cd_model_prop_2.txt" to two.bytes())) }
        // Each reader answers for one line only, and a blank line ends it.
        refuse("ab_model_prop_one.txt line 5: no reader above ro.y") { rc(first = one.replace("ro.x.a=One\n", "ro.x.a=One\nro.y=1\n")) }
        refuse("line 5: no reader above ro.x.a") { rc(first = one.replace("ro.x.a=One\n", "\nro.x.a=One\n")) }
        refuse("line 3: no reader above ro.x.a") { rc(first = "# read by \n# x\nro.x.a=1\n") }
        for (line in listOf("ro.x", "ro x=1", "ro.x=", "ro.x=a b", "ro.x=\"a\"", "ro.x=\$a", "ro.x=a#b", " ro.x=1")) refuse("nothing that init can set") { rc(second = "$line\n") }
        for (key in listOf("ro.product.model", "ro.build.product", "persist.sys.a", "ro.product.locale", "ro.product.locale.region", "ro.localization.x")) refuse("not taken over") { rc(second = "$key=1\n") }
        check("setprop ro.product.unique 1" in rc(second = "ro.product.unique=1\n"))
        refuse("no property") { rc(second = "# nothing\n") }
        refuse("carriage return") { rc(second = "ro.x=1\r\n") }

        // The init file that lies beside the table is asked against it.
        val texts = listOf("lumen_model_props.tsv" to table, "ab_model_prop_one.txt" to one, "cd_model_prop_2.txt" to two)
        fun ask(init: String = made, name: String = "lumen_model_props.rc", rest: List<Pair<String, String>> = texts) = LayerModelProps.check((rest + (name to init)).associate { (key, text) -> key to text.bytes() })
        ask()
        for (old in listOf("Init builtins", "early-init &&", "ro.x.a One")) refuse("lumen_model_props.rc: not the one that lumen_model_props.tsv makes") { ask(made.replaceFirst(old, "other").also { check(it != made) }) }
        refuse("not the one that") { ask(rest = texts.map { (name, text) -> name to text.replace("-1", "-2") }) }
        refuse("model_props.rc: not the name of the init file of lumen_model_props.tsv") { ask(name = "model_props.rc") }
        refuse("other files than its rows name") { ask(rest = texts.dropLast(1)) }
    },
    "damaged-package" to {
        val whole = manifest(framework)
        fun packed(bytes: ByteArray) = apk(listOf("AndroidManifest.xml" to bytes))
        fun ask(bytes: ByteArray) = LayerEditApps.privileged(packed(bytes))
        check(ask(whole) == known)
        refuse("not one manifest") { LayerEditApps.privileged(apk(listOf("Other.xml" to whole))) }
        // ZipOutputStream makes no second entry of the same name, so its name is changed afterwards.
        val two = changed(apk(listOf("AndroidManifest.xml" to whole, "AndroidManifest.xmk" to whole))) { bytes ->
            val name = "AndroidManifest.xmk".bytes()
            for (at in 0..bytes.size - name.size) if (name.indices.all { bytes[at + it] == name[it] }) bytes[at + name.size - 1] = 'l'.code.toByte()
        }
        refuse("not one manifest") { LayerEditApps.privileged(two) }
        refuse("damaged manifest") { LayerEditApps.privileged(changed(packed(whole)) { it[30 + "AndroidManifest.xml".length + 200]++ }) }
        refuse("manifest over the limit") { ask(ByteArray((8 shl 20) + 1)) }
        refuse("not a readable package") { LayerEditApps.privileged(changed(packed(whole)) { it.fill(0) }) }
        refuse("not a binary manifest") { ask(whole.copyOf().also { it[0] = 2 }) }
        refuse("damaged manifest") { ask(whole.copyOf().also { it[8] = 9 }) } // no pool of strings
        fun field(at: Int, value: Int) = whole.copyOf().also { ByteBuffer.wrap(it).order(LITTLE_ENDIAN).putInt(at, value) }
        val count = ByteBuffer.wrap(whole).order(LITTLE_ENDIAN).getInt(16)
        refuse("damaged manifest") { ask(field(16, 1 shl 30)) } // more strings than the pool has room for
        // Its last name is there, but not counted.
        refuse("damaged manifest") { ask(manifest(listOf(permission("p.A", 0x10))).also { check(it[16].toInt() == 4) }.also { it[16] = 3 }) }
        val tags = whole.indices.filter { at -> at + 4 < whole.size && whole.slice(at until at + 4) == listOf<Byte>(2, 1, 16, 0) }
        check(tags.size == framework.size)
        for (tag in tags) {
            refuse("damaged manifest") { ask(field(tag + 4, 0)) }
            refuse("damaged manifest") { ask(field(tag + 20, count)) } // the name after the last string
            refuse("damaged manifest") { ask(field(tag + 24, 20 or (19 shl 16))) }
        }
        for (size in whole.indices step 3) refuse(".apk: ") { ask(whole.copyOf(size)) }
        // Whatever one field says, the answer is a result or a refusal and never another error.
        for (at in whole.indices step 2) for (value in listOf(0, 1, 0x7fff, 0xffff)) {
            val e = runCatching { ask(whole.copyOf().also { it[at] = value.toByte(); it[at + 1] = (value shr 8).toByte() }) }.exceptionOrNull()
            check(e == null || e is LayerEditRefused) { "field $at=$value: $e" }
        }
    },
)

fun main(args: Array<String>) {
    require(args.size == 4) { "expected scratch parent, selection, placed and finished layouts" }
    val lab = Lab(Files.createTempDirectory(Path.of(args[0]).toRealPath(), "layeredits"), Path.of(args[2]), Path.of(args[3]))
    val names = if (args[1] == "all") cases.keys.toList() else args[1].split(",")
    require(names.distinct().size == names.size && names.all { it in cases }) { "BLOCKED: unknown layer edits case" }
    for (name in names) {
        lab.refused = 0
        cases.getValue(name)(lab)
        println("LAYEREDITS CASE $name OK refused=${lab.refused}")
    }
    println("LAYEREDITS CASES ${names.size}/${cases.size}")
}
