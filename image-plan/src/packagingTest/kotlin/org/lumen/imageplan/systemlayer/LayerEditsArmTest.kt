// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.digest

// The edits and conditions that the 32-bit recipes need beyond the ones of the first layer, through the rows that a build runs. Neutral texts and packages made here,
// no file of a base and no package of a build. Every expected text is written by hand.
private const val REMOTE = "Vendor_000d_Product_3840.kl"
private const val NOTE = "-> org.lumen.x50.projector (devices/g0155/image/rs30_menu_keys.py)"
private const val PICTURE = "key 172 TV_ZOOM_MODE  # XGIMI PICTURE_MODE, the picture mode popup $NOTE"
private const val KEYS = "$PICTURE\nkey 217 TV_TIMER_PROGRAMMING  # XGIMI PRO_SETTING, the whole picture page $NOTE\n" +
    "key 234 TV_NUMBER_ENTRY  # XGIMI BRIGHTNESS, the light level bar $NOTE"

private const val HOME = "android.intent.category.HOME"
private const val WIZARD = "android.intent.category.SETUP_WIZARD"

private val cases = linkedMapOf<String, LayerRowDesk.() -> Unit>(
    "menu-keys" to {
        fun keys(vararg layouts: Pair<String, String>): Map<String, String> {
            clear(); for ((name, text) in layouts) put("system/usr/$name", text)
            return run("menu-keys", "usr").let { made -> made.keys.associate { it.removePrefix("usr/") to made.text(it) } }
        }
        check(keys(REMOTE to "# remote\nkey 113 STB_POWER WAKE\n# key 172 not mapped\n\n\n", "Generic.kl" to "key 1 ESCAPE\n") ==
            mapOf(REMOTE to "# remote\nkey 113 STB_POWER WAKE\n# key 172 not mapped\n$KEYS\n\n\n"))
        check(keys(REMOTE to "key 113 STB_POWER WAKE") == mapOf(REMOTE to "key 113 STB_POWER WAKE\n$KEYS"))
        // The same key of another remote of the vendor, a comment, another kind of file and a longer name are no conflict.
        check(keys(REMOTE to "key 1 A\n", "Vendor_000d_Product_3843.kl" to "key 0172\tTV_ZOOM_MODE # own\n", "Generic.kl" to "# key 5 TV_ZOOM_MODE\nkey 5 TV_ZOOM_MODE_2\n",
            "Generic.kcm" to "key 5 TV_ZOOM_MODE\n").keys == setOf(REMOTE))
        refuse("missing $REMOTE") { keys("Generic.kl" to "", "note.txt" to "key 172 A\n") }
        for (code in listOf(172, 217, 234)) refuse("scancode $code is already mapped") { keys(REMOTE to "key $code HOME\n") }
        refuse("scancode 172 is already mapped") { keys(REMOTE to "$PICTURE\n") }
        refuse("TV_ZOOM_MODE is already sent by Generic.kl") { keys(REMOTE to "", "Generic.kl" to "key 172 TV_ZOOM_MODE\n") }
        refuse("TV_NUMBER_ENTRY is already sent by $REMOTE") { keys(REMOTE to "key 5 TV_NUMBER_ENTRY\n") }
        refuse("TV_TIMER_PROGRAMMING is already sent by A.kl, Vendor_000d_Product_3843.kl") {
            keys(REMOTE to "", "Vendor_000d_Product_3843.kl" to "key 218 TV_TIMER_PROGRAMMING", "A.kl" to "key 217  TV_TIMER_PROGRAMMING WAKE") }
        refuse("Generic.kl: a carriage return") { keys(REMOTE to "", "Generic.kl" to "key 1 A\r\n") }
    },
    "modules" to {
        val plain = ByteArray(300_000) { (it * it shr 7).toByte() }
        fun packed(vararg entries: Pair<String, ByteArray>, stored: Boolean = true) = Files.readAllBytes(zip("m", *entries, stored = stored))
        val (own, other) = ImageAttributes("0600", 0, 7, "u:object_r:one:s0") to ImageAttributes("0600", 0, 7, "u:object_r:two:s0")
        for (name in listOf("b.capex", "a.c.capex")) put("system/apex/$name", packed("original_apex" to "module $name".bytes(), "other" to "x".bytes()))
        attributes += mapOf("system/apex/b.capex" to own, "system/apex/a.c.capex" to other)
        // Neither a plain module nor one in another directory.
        for (path in listOf("apex/c.apex", "apex/d/e.capex", "f.capex")) put("system/$path", "x")
        val made = run("unpack", "apex")
        check(made.keys == setOf("apex/a.c.capex", "apex/a.c.apex", "apex/b.capex", "apex/b.apex") && made["apex/a.c.capex"] == LayerMade.Gone && made["apex/b.capex"] == LayerMade.Gone && made.text("apex/a.c.apex") == "module a.c.capex")
        // Mode 0644 whatever the packed file has, the rest is taken from it.
        (made["apex/b.apex"] as LayerMade.File).run { check(attributes == own.copy(mode = "0644") && content.decodeToString() == "module b.capex" && content.size == 14L && content.sha256 == digest("module b.capex")) { "$attributes" } }
        refuse("none is packed") { run("unpack", "app") }
        // The text of a row names the modules that have to be plain afterwards. One that the base has not packed is, and nobody else is touched.
        check(run("unpack", "apex", "a.c c").keys == setOf("apex/a.c.capex", "apex/a.c.apex"))
        for (name in listOf("a", "e", "a.c.capex")) refuse("modules: no $name") { run("unpack", "apex", "b $name") }
        refuse("none is packed") { run("unpack", "apex", "c") }
        put("system/apex/b.apex", "x"); refuse("b.apex is there twice") { run("unpack", "apex") }
        refuse("b.apex is there twice") { run("unpack", "apex", "b") }

        fun unpack(module: ByteArray): LayerContent { clear(); put("system/apex/m.capex", module); return (run("unpack", "apex").getValue("apex/m.apex") as LayerMade.File).content }
        for (stored in listOf(true, false)) unpack(packed("apex_manifest.pb" to "x".bytes(), "original_apex" to plain, stored = stored)).let { check(it.size == plain.size.toLong() && it.bytes().contentEquals(plain)) }
        refuse("m.capex: not one original_apex") { unpack(packed("original_apex2" to plain)) }
        refuse("m.capex: damaged original_apex") { unpack(packed("original_apex" to ByteArray(0))) }
        val whole = packed("original_apex" to plain)
        refuse("m.capex: damaged original_apex") { unpack(whole.copyOf().also { it[200]++ }) }
        for (cut in listOf(whole.size / 2, 0)) refuse("m.capex: not a readable module") { unpack(whole.copyOf(cut)) }
    },
    // Other classes in a package of the base. Everything else in it is the same byte for byte, and its signature is gone.
    "base-fixes" to {
        val place = "priv-app/A/A.apk"
        val (old, middle, new) = listOf("old " to 500, "mid " to 100, "new " to 900).map { (word, count) -> word.repeat(count).bytes() }
        val (xml, other) = "<a/>".repeat(300).bytes() to ByteArray(70_000) { (it * it shr 5).toByte() }
        val parts = linkedMapOf("res/a.txt" to "note".bytes(), "classes.dex" to old, "resources.arsc" to "table".repeat(8).bytes(), "META-INF/a.version" to "1.00".bytes(), "AndroidManifest.xml" to xml, "res/b.xml" to "<b/>".repeat(99).bytes())
        /** As the Android build does it: a text is packed and has its sum behind it, everything else is as it is. */
        fun pack(parts: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { bytes ->
            ZipOutputStream(bytes).use { zip ->
                for ((name, content) in parts) {
                    zip.putNextEntry(ZipEntry(name).apply { time = 946684800000; if (!name.endsWith(".xml")) { method = ZipEntry.STORED; size = content.size.toLong(); crc = CRC32().apply { update(content) }.value } })
                    zip.write(content); zip.closeEntry()
                }
            }
        }.toByteArray()
        /** With [gap] before the directory. */
        fun wide(bytes: ByteArray, gap: (Int) -> ByteArray): ByteArray = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN).getInt(bytes.size - 6).let { at ->
            gap(at).let { more -> bytes.copyOf(at) + more + bytes.copyOfRange(at, bytes.size).also { ByteBuffer.wrap(it).order(LITTLE_ENDIAN).putInt(it.size - 6, at + more.size) } }
        }
        fun block(length: Long = 4088, magic: String = "APK Sig Block 42") = ByteBuffer.allocate(4096).order(LITTLE_ENDIAN).putLong(length).put(ByteArray(4064) { 7 }).putLong(4088).put(magic.bytes()).array()
        fun signed(bytes: ByteArray, block: ByteArray = block(), fill: Byte = 0) = wide(bytes) { at -> ByteArray(4096 - at % 4096) { fill } + block }

        fun row(path: String, id: String, base: ByteArray, out: ByteArray) = "system/$path\t$id\tLa/B;\t${digest(base)}\t${digest(out)}\n"
        val table = "# neutral\n" + row("priv-app/B/B.apk", "b", old, middle) + row(place, "first", old, middle) + row(place, "strange", new, old) + row(place, "second", middle, new)
        fun fixed(base: ByteArray = signed(pack(parts)), classes: ByteArray = new, manifest: ByteArray = xml, pins: String? = null, fixes: String = table): ByteArray {
            clear(); put("system/$place", base)
            val sources = listOfNotNull("patches.tsv" to fixes.bytes(), "A.dex" to classes, "A.xml" to manifest, pins?.let { "manifest.json" to it.bytes() })
            return (run("base-fixes", place, null, *sources.toTypedArray()).getValue(place) as LayerMade.File).also { check(it.attributes == null) }.content.bytes()
        }
        // The same bytes as a package that was made with the new classes from the start and never signed, in either way.
        check(LayerEditFixes.chain(table.bytes(), place, digest(old)) == (listOf("first", "second") to digest(new)))
        val first = listOf("CERT.SF", "CERT.RSA", "MANIFEST.MF").associate { "META-INF/$it" to "old $it".repeat(4).bytes() }
        for (base in listOf(signed(pack(parts)), pack(parts), signed(pack(parts + first)), pack(parts + first))) check(fixed(base).contentEquals(pack(parts + ("classes.dex" to new))))
        // A manifest that a fix changes stands there without a packer, in two blocks here. Whoever reads the package from its end or from its beginning finds the same in it.
        fun pins(base: ByteArray = xml, out: ByteArray = other) = "{\"base\": \"${digest(base)}\", \"ops\": [{\"op\": \"clone\", \"set\": {\"exported\": false}}],\n\"out\": \"${digest(out)}\"}\n"
        val made = fixed(manifest = other, pins = pins())
        val wanted = parts + mapOf("classes.dex" to new, "AndroidManifest.xml" to other)
        ZipFile(file("made.apk", made).toFile()).use { zip -> check(zip.entries().toList().map { it.name } == wanted.keys.toList() && wanted.all { (name, bytes) -> zip.getInputStream(zip.getEntry(name)).use { it.readAllBytes() }.contentEquals(bytes) } && zip.getEntry("AndroidManifest.xml").run { method == ZipEntry.DEFLATED && compressedSize == 70_010L }) }
        ZipInputStream(made.inputStream()).use { zip -> for ((name, bytes) in wanted) check(zip.nextEntry!!.name == name && zip.readAllBytes().contentEquals(bytes)) { name }; check(zip.nextEntry == null) }
        check(made.size == fixed().size + 70_010 - ZipFile(file("base.apk", pack(parts)).toFile()).use { it.getEntry("AndroidManifest.xml").compressedSize.toInt() })

        refuse("patches.tsv has no fix for the classes that A.apk has") { fixed(signed(pack(parts + ("classes.dex" to "x".bytes())))) }
        refuse("patches.tsv has no fix for the classes that A.apk has") { fixed(fixes = row("priv-app/B/B.apk", "b", old, new)) }
        refuse("patches.tsv line 1: no row of a fix") { fixed(fixes = "system/$place\tfirst\tLa/B;\t${digest(old)}\n") }
        for (classes in listOf(old, middle, new + 0)) refuse("A.apk: the classes are not those that second leaves") { fixed(classes = classes) }
        refuse("A.apk: the classes are not those that first leaves") { fixed(fixes = row(place, "first", old, middle)) }
        refuse("a fix changes the manifest, and the row does not name its digests") { fixed(manifest = other) }
        for ((what, wrong) in listOf("base" to pins(base = other), "out" to pins(out = xml), "base" to "[]", "base" to "{")) refuse("the manifest is not the one of $what") { fixed(manifest = other, pins = wrong) }
        // A package that is made in another way: nobody could say what becomes of the rest of it.
        for (base in listOf(signed(pack(parts), fill = 1), signed(pack(parts), block(length = 4087)), signed(pack(parts), block(magic = "APK Sig Block 43")), wide(pack(parts)) { ByteArray(31) })) refuse("something lies before the directory") { fixed(base) }
        refuse("A.apk: no plain end") { fixed(pack(parts) + 0) }
        pack(parts).let { whole -> refuse("A.apk") { fixed(whole.copyOf().also { it[30 + 2] = 'x'.code.toByte() }) } }
        for (name in listOf("AndroidManifest.xml", "classes.dex")) refuse("A.apk: not one $name") { fixed(signed(pack(parts - name))) }
        // Android maps what is not packed out of the file, so it stays where it was in a word, and a library in a page.
        val odd = "newer".bytes()
        refuse("resources.arsc would lie at another place of a word") { fixed(classes = odd, fixes = row(place, "first", old, odd)) }
        check(fixed(signed(pack(linkedMapOf("resources.arsc" to old, "classes.dex" to old, "AndroidManifest.xml" to xml))), odd, fixes = row(place, "first", old, odd)).isNotEmpty())
        refuse("lib/a.so would lie at another place of a page") { fixed(signed(pack(parts + ("lib/a.so" to old)))) }
    },
    "keep" to {
        val services = byteArrayOf(0, -1) + "/apex/com.a/javalib/a.jar:/apex/com.b.c/javalib/b.jar".bytes() + byteArrayOf(-2, 0)
        put("system/priv-app/Keep/Keep.apk", "x")
        fun ask(vararg lines: String, odex: ByteArray = services, there: String? = null) { put("system/framework/services.odex", odex); run("keep", "framework/services.odex", there, "list.txt" to lines.joinToString("") { "$it\n" }.bytes()) }
        ask("# system/apex/com.a.apex", "  # Provision", "", "system/apex/com.apex", "apex/com.b.capex\tnote", "app/com.a", "product/priv-app/ManagedProvisioning")
        refuse("line 2: com.a has jars on the class path") { ask("app/X", "apex/com.a.apex") }
        refuse("line 1: com.a has jars on the class path") { ask("com.a.capex\tnote") }
        refuse("com.b.c has jars on the class path") { ask("system_ext/apex/com.b.c.capex") }
        for (name in listOf("priv-app/TvProvision", "etc/permissions/provision.xml", "app/Provisioning")) refuse("line 1: $name provisions the device") { ask(name) }
        refuse("no compiled services in the base") { ask("app/X", odex = ByteArray(0)) }
        refuse("no compiled services in the base") { LayerEditKeep.check("app/X\n".bytes(), Path.of("/nonexistent/services.odex")) }
        // What the text of the row names has to be there too.
        ask("app/X", there = "priv-app/Keep framework")
        refuse("priv-app/Other is missing in the base") { ask("app/X", there = "priv-app/Keep priv-app/Other") }
    },
    "compiled" to {
        fun oat(notes: String, pages: Int = 1, version: String = "241", size: Int = notes.length) = ByteArray(4096 * pages) { 1 } +
            ByteBuffer.allocate(68).order(LITTLE_ENDIAN).put("oat\n$version\u0000".bytes()).putInt(64, size).array() + notes.bytes() + ByteArray(9) { 2 }
        fun ask(file: ByteArray, key: String, value: String = "true") { put("system/framework/boot.oat", file); run("oat-key", "framework/boot.oat", "$key=$value") }
        val notes = "a\u0000concurrent-copying\u0000concurrent-copying\u0000false\u0000empty\u0000\u0000\u0000last\u0000true\u0000"
        for (pages in 0..2) for ((key, value) in listOf("concurrent-copying" to "false", "empty" to "", "last" to "true")) ask(oat(notes.replaceFirst("concurrent-copying", "x"), pages), key, value)
        refuse("boot.oat: last is true, not false") { ask(oat(notes), "last", "false") }
        refuse("boot.oat: not one note b") { ask(oat(notes), "b") }
        refuse("boot.oat: not one note last") { ask(oat(notes + "last\u0000x\u0000"), "last") }
        refuse("boot.oat: not one note last") { ask(oat(notes, size = notes.length - 1), "last") }
        for (size in listOf(0, -1, notes.length + 10)) refuse("boot.oat: damaged header") { ask(oat(notes, size = size), "last") }
        for (version in listOf("24", "24x")) refuse("boot.oat: not one header") { ask(oat(notes, version = version), "last") }
        refuse("boot.oat: not one header") { ask(ByteArray(0), "last") }
        refuse("boot.oat: no compiled classes") { LayerEditOat.note(Path.of("/nonexistent/boot.oat"), "last") }
    },
    "start" to {
        val block = "# first\nro.product.locale=en-US\npersist.sys.language=\npersist.sys.country=\npersist.sys.locale=\npersist.sys.timezone=\n\nro.density=240\n"
        val files = mapOf("build.prop" to "ro.product.locale=xx\n", "system_ext/etc/build.prop" to "persist.sys.timezone=X\n", "product/etc/build.prop" to "ro.a=1\nimport /b.prop\n$block",
            "etc/init/a.rc" to "on fs\n    setprop ro.density 320\n    setprop persist.sys.language \"\"\n# setprop persist.sys.language zh\n    setprop persist.sys.languages zh\n",
            "etc/a.sh" to "setprop persist.sys.timezone ''\nsettings put global auto_times 1\n", "etc/a.txt" to "setprop persist.sys.language zh\n", "etc/link.sh" to "->a.txt")
        fun overlay(vararg entries: Pair<String, ByteArray>) = mapOf("product/overlay/A.apk" to zip("A.apk", *entries))
        fun ask(changed: Map<String, String> = emptyMap(), overlays: Map<String, Path> = overlay("resources.arsc" to "def_auto_tim".bytes()), settings: String = block + "\n\n") =
            problems { clear(); for ((path, text) in files + changed) put("system/$path", text); apps += overlays; run("first-start-asked", ".", null, "first.txt" to settings.bytes()) }
        fun product(text: String) = ask(mapOf("product/etc/build.prop" to text))
        check(ask().isEmpty()) { ask() }
        check(product(block.removeSuffix("\n")).isEmpty() && product("$block# later\nro.b=1\n").isEmpty())
        fun one(cause: String, found: List<String>) = check(found.any { cause in it }) { "$cause in $found" }
        one("there 0 times", product(block.replace("\n\n", "\n")))
        one("there 2 times", product(block + block))
        for (key in listOf("ro.product.locale", "persist.sys.timezone", "ro.product.locale.region")) one("build.prop:1 sets $key outside of the block", product("  $key = x\n$block"))
        one("build.prop:9 imports another file after the block", product("${block}import /b.prop\n"))
        one("persist.sys.country becomes CN, not ", ask(mapOf("product/etc/build.prop" to block.replace("persist.sys.country=\n", ""))))
        one("starts with the locale zh-CN, not en-US", ask(mapOf("product/etc/build.prop" to block.replace("persist.sys.language=\npersist.sys.country=\n", ""))))
        // A setting that is not in the block at all is still found in what the system makes of it.
        val short = "ro.product.locale=en-US\n"
        one("starts with the locale zh-CN, not en-US", ask(mapOf("product/etc/build.prop" to short), settings = short))
        for ((name, line) in listOf("etc/a.rc" to "  setprop persist.sys.language zh", "bin/a.sh" to "x && setprop  persist.sys.timezone\tUTC", "etc/b.rc" to "setprop ro.product.locale.region CN", "etc/c.rc" to "setprop persist.sys.country"))
            one("$name:2 sets ", ask(mapOf(name to "\n$line\n")))
        for (key in listOf("auto_time", "auto_time_zone", "time_zone")) one("etc/a.sh:1 writes the automatic time settings", ask(mapOf("etc/a.sh" to "settings put global $key 0")))
        for (form in listOf(Charsets.UTF_8, Charsets.UTF_16LE)) one("product/overlay/A.apk: changes the default", ask(overlays = overlay("resources.arsc" to "x def_auto_time_zone".toByteArray(form))))
        check(ask(overlays = overlay("classes.dex" to "def_auto_time".bytes())).isEmpty())
        // One that the base has counts like one of the plan.
        put("system/product/overlay/B.apk", Files.readAllBytes(zip("B.apk", "resources.arsc" to "def_auto_time".bytes())))
        one("product/overlay/B.apk: changes the default", problems { run("first-start-asked", ".", null, "first.txt" to (block + "\n\n").bytes()) })
        one("product/overlay/A.apk: not a readable package", ask(overlays = mapOf("product/overlay/A.apk" to file("A.apk", ByteArray(9)))))
        // What decides the locale and is not in the settings can come from the other files of the image.
        val chosen = "ro.product.locale=en-US\npersist.sys.language=en\npersist.sys.country=US\n"
        fun beside(file: String, line: String, settings: String) = ask(mapOf("product/etc/build.prop" to settings, file to "$line\n"), settings = settings)
        for (file in listOf("build.prop", "system_ext/etc/build.prop")) {
            check(beside(file, "ro.other=1", chosen).isEmpty())
            one("starts with the locale en-US-POSIX, not en-US", beside(file, "persist.sys.localevar=POSIX", chosen))
            one("starts with the locale de-DE, not en-US", beside(file, "persist.sys.locale=de-DE", chosen))
        }
        // The product file is read after both.
        check(ask(mapOf("build.prop" to "persist.sys.localevar=POSIX\n", "product/etc/build.prop" to "persist.sys.localevar=\n$chosen"), settings = chosen).isEmpty())
        refuse("no setting") { ask(settings = "# nothing\n") }
        clear(); refuse("no product/etc/build.prop") { run("first-start-asked", ".", null, "first.txt" to block.bytes()) }
    },
    "animation" to {
        fun wav(length: Int, kind: Int = 1, channels: Int = 2, rate: Int = 48000, frame: Int = 4, bits: Int = 16, before: ByteArray = ByteArray(0), said: Int = length): ByteArray =
            ByteBuffer.allocate(44 + before.size + length).order(LITTLE_ENDIAN).put("RIFF".bytes()).putInt(36 + before.size + length).put("WAVE".bytes()).put(before).put("fmt ".bytes()).putInt(16)
                .putShort(kind.toShort()).putShort(channels.toShort()).putInt(rate).putInt(rate * frame).putShort(frame.toShort()).putShort(bits.toShort()).put("data".bytes()).putInt(said).array()
        val head = "desc.txt" to "1 1 1\n".bytes()
        val sound = "part0/audio.wav" to wav(480000)
        fun animation(bytes: ByteArray) = run("boot-animation", ".", null, "a.zip" to bytes)
        fun ask(vararg entries: Pair<String, ByteArray>, stored: Boolean = true) = problems { animation(Files.readAllBytes(zip("a.zip", *entries, stored = stored))) }
        fun one(cause: String, found: List<String>) = check(found.size == 1 && cause in found.single()) { "$cause in $found" }
        fun heard(wav: ByteArray) = ask(head, "part0/0.png" to ByteArray(3), "part0/audio.wav" to wav)
        // Two seconds and three and a half are the ends, one frame has four bytes.
        for (length in listOf(384000, 672000)) check(heard(wav(length)).isEmpty()) { heard(wav(length)) }
        for (length in listOf(383996, 672004)) one("s, not 2.0 to 3.5 s", heard(wav(length)))
        // A chunk of an odd length has one more byte behind it, and the player walks over it.
        check(heard(wav(480000, before = "LIST\u0003\u0000\u0000\u0000abc\u0000".bytes())).isEmpty())
        for (other in listOf(wav(480000, kind = 3), wav(480000, channels = 1), wav(480000, bits = 8), wav(441000, rate = 44100))) one("is not 16 bit PCM with 48 kHz in stereo", heard(other))
        one("is no WAVE file", heard(ByteArray(11))); one("is no WAVE file", heard(wav(480000).also { it[8] = 0 })); one("is no WAVE file", heard(wav(480000).also { it[0] = 0 }))
        one("is damaged", heard(wav(480000, said = 480001))); one("is damaged", heard(wav(480000, said = -1))); one("is damaged", heard(wav(480000, frame = 0))); one("is damaged", heard(wav(480000, rate = 0)))
        one("has data before its format", heard("RIFF    WAVEdata\u0000\u0000\u0000\u0000".bytes())); one("has a short format", heard("RIFF    WAVEfmt \u0010\u0000\u0000\u0000".bytes()))
        one("has a short format", heard(wav(480000).also { it[16] = 15 })); one("has no data", heard(wav(0).copyOf(36)))
        one("desc.txt is not the first entry", ask(sound, head))
        one("3 entries are not stored, first desc.txt", ask(head, "part0/0.png" to ByteArray(3), sound, stored = false))
        for (sounds in listOf(emptyList(), listOf("part1/audio.wav" to sound.second), listOf(sound, "part1/B.WAV" to ByteArray(1)))) one("not part0/audio.wav alone", ask(head, *sounds.toTypedArray()))
        check(ask().size == 2)

        val whole = Files.readAllBytes(zip("a.zip", head, sound, stored = true))
        fun changed(at: Int, value: Int) = whole.clone().also { it[at] = value.toByte() }
        val end = whole.size - 22
        refuse("boot animation: no zip") { animation(ByteArray(40)) }
        refuse("boot animation: no zip") { animation(whole + 1) }
        for (broken in listOf(changed(end + 10, 1), changed(end + 10, 3), changed(end + 16, whole[end + 16] + 1), changed(end - 1, 0).copyOfRange(1, whole.size))) refuse("boot animation: damaged directory") { animation(broken) }
        refuse("boot animation: part0/audio.wav is damaged") { animation(changed(1000, 7)) }
        refuse("boot animation: part0/audio.wav is not stored") { animation(changed(whole.indices.first { whole.copyOfRange(it, it + 4).contentEquals("PK\u0003\u0004".bytes()) && it > 0 }, 0)) }
    },
    // What an image check asks of the properties, the names and the packages. Every question has a tree that it accepts and one that it does not.
    "image" to {
        val rows = """
            # the check of one image
            *;prop-is;product/etc/build.prop;ro.device={codename};ro.v={v}
            ota;prop-is;product/etc/build.prop;ro.ota=1
            !ota;prop-only;product/etc/build.prop;ro.ota
            !ota;prop-none;product/etc/build.prop;ro.live;ro.other
            !ota;absent;app/New
            *;prop-is;product/etc/build.prop;sys.usb=none
            *;prop-like;product/etc/build.prop;ro.id=lumen-\\Q{v}\\E-.+;ro.url=https://a\\.b/(one|{name})\\.json
            *;prop-list;product/etc/build.prop;log.txt
            *;prop-only;product/etc/build.prop;gate.;gate.a=0;gate.b=
            *;own-apks;^(a|b\\.own)(\\..*)?$;kept.tsv
        """.trimIndent().replace("\\\\", "\\").replace(';', '\t') + "\n"
        val product = "ro.device=neutral\nro.v=1.2.3\nro.ota=1\nsys.usb=adb\nsys.usb=none\nlog.a=V\n log.a = I\nlog.b=I\nro.id=lumen-1.2.3-7\nro.url=https://a.b/two.json\ngate.a=0\ngate.b=\n"
        val tree = mapOf("build.prop" to "ro.build.display.id=test one, 1.2.3\n", "product/etc/build.prop" to product, "app/New/New.apk" to "a.new", "app/Base/Base.apk" to "other.app", "apex/x.apk" to "a.new", "etc/a.txt" to "", "etc/link.apk" to "->/a.apk")
        val packed = mutableMapOf<String, Path>()
        /** A text that stands for a package is its name. */
        fun content(path: String, text: String) = if (path.endsWith(".apk") && !text.startsWith("->")) Files.readAllBytes(packed.getOrPut(text) { apk(layerApp(text)) }) else text.bytes()
        fun ask(changed: Map<String, String?> = emptyMap(), text: String = rows, flags: String = "ota,pub", kept: String = "# none\n", packages: Set<String> = setOf("app/New/New.apk"), /** What lies beside the system directory. */ beside: Map<String, String> = mapOf("init.rc" to "on boot\n")): List<String> {
            clear()
            for ((path, own) in tree + changed) if (own != null) content(path, own).let { if (path in packages) apps[path] = packed.getValue(own) else put("system/$path", it) }
            for ((path, own) in beside) put(path, content(path, own))
            return problems { run("image-asked", ".", "name=two", "verify.tsv" to text.bytes(), "log.txt" to "# rows\nlog.a=I\nlog.b=I\n".bytes(), "kept.tsv" to kept.bytes(), model = neutralModel(flags.split(',').toSet())) }
        }
        check(ask().isEmpty()) { ask() }
        fun one(name: String, vararg changed: Pair<String, String?>) = check(ask(changed.toMap()) == listOf(name)) { "$name in ${ask(changed.toMap())}" }
        val file = "product/etc/build.prop"
        fun prop(name: String, old: String, new: String) = one("$file: $name", file to product.replace(old, new).also { check(it != product) })
        // As init reads the file: the last line of a key counts, and its blanks do not.
        prop("ro.device is two, not neutral", "device=neutral", "device=two"); prop("ro.v is missing, not 1.2.3", "ro.v=1.2.3\n", ""); prop("ro.ota is missing, not 1", "ro.ota=1", "#ro.ota=1")
        check(ask(mapOf(file to product.replace("ro.v=1.2.3", "\tro.v = 1.2.3 "))).isEmpty())
        prop("sys.usb is adb, not none", "sys.usb=none", "sys.usb=adb"); prop("log.a is V, not I", "log.a=V\n log.a = I", "log.a=I\nlog.a=V")
        prop("ro.id is lumen-1.2.4-7, not lumen-\\Q1.2.3\\E-.+", "1.2.3-7", "1.2.4-7"); prop("ro.id is lumen-1x2.3-7, not lumen-\\Q1.2.3\\E-.+", "lumen-1.2", "lumen-1x2"); prop("ro.url is https://a.b/two.json?, not https://a\\.b/(one|two)\\.json", "two.json", "two.json?")
        for ((old, new) in listOf("gate.b=\n" to "", "gate.b=\n" to "gate.b=\ngate.c=\n", "gate.a=0" to "gate.a=1")) check(ask(mapOf(file to product.replace(old, new))).single().startsWith("$file has {gate."))
        // A file that is not there answers no question about it.
        check(ask(mapOf(file to null)).let { all -> all.size == 6 && all.all { it == "$file is not there" } }) { ask(mapOf(file to null)) }
        val strange = "packages of our own that are not of this build or not in it: "
        one("${strange}app/Two/Two.apk", "app/Two/Two.apk" to "b.own.two"); check(ask(mapOf("app/Two/Two.apk" to "b.owner")).isEmpty())
        check(ask(packages = emptySet()) == listOf("${strange}app/New/New.apk"))
        check(ask(mapOf("app/Two/Two.apk" to "a.two"), kept = "system/app/Two/Two.apk\tneutral|two\ta reason\n").isEmpty() && ask(kept = "system/app/Two/Two.apk\tneutral\treason\n") == listOf("${strange}app/Two/Two.apk"))
        check(ask(kept = "system/app/Two/Two.apk\ttwo\treason\n").isEmpty())
        // Beside the system directory nothing is of this build, and the same table can keep it. The content of a module is no package of the image there either.
        val outside = mapOf("app/Old/Old.apk" to "a.old", "app/New/New.apk" to "other.app", "apex/x.apk" to "a.new")
        check(ask(beside = outside) == listOf("${strange}/app/Old/Old.apk") && ask(kept = "system/app/Old/Old.apk\tneutral\treason\n", beside = outside) == listOf("${strange}/app/Old/Old.apk app/Old/Old.apk"))
        check(ask(kept = "app/Old/Old.apk\tneutral\treason\n", beside = outside).isEmpty() && ask(kept = "app/Old/Old.apk\tneutral\treason\n") == listOf("${strange}/app/Old/Old.apk"))
        // Without updates there is no updater, and the directory above a package of the plan is a place too.
        check(ask(flags = "pub") == listOf("$file has {ro.ota=1} of ro.ota, and not {}", "app/New is there"))
        check(ask(mapOf(file to product.replace("ro.ota=1", "ro.live=1"), "app/New/New.apk" to null), flags = "pub") == listOf("$file has ro.live"))

        for ((row, reason) in listOf("*\tno-such-question\tx" to "unknown operation no-such-question", "*\tabsent\t{other}" to "no word {other}", "*\tprop-is\t$file\tro.a" to "ro.a gives no key a value", "*\tprop-like\t$file\tro.v=(" to "no pattern (",
            "*\tprop-list\t$file\tother.txt" to "no list other.txt", "*\tprop-is\t$file" to "another number of arguments for prop-is", "*\tabsent" to "another number of arguments for absent", "*" to "not a condition and an operation", "Ota\tabsent\tx" to "not a condition and an operation"))
            refuse("image check line 1: $reason") { ask(text = "$row\n") }
        for (row in listOf("system/a.apk\tone", "system/a.apk\tone\t ")) refuse("kept.tsv has a row without its reason") { ask(kept = "$row\n") }
        refuse("nothing is asked") { ask(text = "nobody\tabsent\tx\n") }
    },
    // The questions of the same check that look into packages, compiled classes and other archives.
    "image-files" to {
        fun packed(name: String, vararg entries: Pair<String, String>): Path = zip("app.apk", "AndroidManifest.xml" to ZipFile(apk(layerApp(name)).toFile()).use { it.getInputStream(it.getEntry("AndroidManifest.xml")).readAllBytes() },
            *entries.map { it.first to it.second.bytes() }.toTypedArray())
        fun compiled(note: String): ByteArray = "concurrent-copying\u0000$note\u0000".bytes().let { ByteBuffer.allocate(68 + it.size).order(LITTLE_ENDIAN).put("oat\n230\u0000".bytes()).position(64).putInt(it.size).put(it).array() }
        val (first, second, platform) = listOf(1, 2, 3).map(::layerCertificate)
        fun der(pem: String) = digest(Base64.getMimeDecoder().decode(pem.lines().filterNot { it.startsWith("-") }.joinToString("")))
        val rows = """
            *;append;etc/kept.prop
            *;absent;bin/bootctl;etc/old.rc
            *;art;^(ro\\.)?dalvik\\.vm\\.(?!threads$);build.prop;product/etc/build.prop
            *;oat-gc;framework/boot.oat
            *;zip-names;etc/otacerts.zip;a.pem,b.pem
            *;zip-names;etc/none.zip;-
            *;zip-pems;etc/otacerts.zip
            *;grants
            *;hal-app;MENU_APP;apps.json
            *;hal-scan;gmpf;vendor\\.gmpf\\.I[A-Z]
            *;no-text;etc;fifo;etc/allowed.sh
        """.trimIndent().replace("\\\\", "\\").replace(';', '\t') + "\n"
        val permissions = "<permissions><exception package=\"a.home\"><permission name=\"p.b\"/><permission name=\"p.a\"/></exception></permissions>"
        val lists = mapOf("apps.json" to "{\n \"HAL_APP\": {\"path\": \"system/app/Eye/Eye.apk\"},\n \"MENU_APP\": {\n \"staged\": \"stage/Menu.apk\", \"path\": \"system/priv-app/Menu/Menu.apk\"}\n}\n")
        val base = mapOf("build.prop" to "dalvik.vm.heap=1\n".bytes(), "product/etc/build.prop" to "ro.x=1\nro.dalvik.vm.enable_uffd_gc=true\n".bytes(), "etc/kept.prop" to "a=1\n".bytes(), "etc/permissions/base.xml" to "<a><privapp-permissions package=\"a.gone\"/></a>".bytes(), "lib/base.so" to "\u007fELF vendor.gmpf.IPower".bytes(), "framework/boot.oat" to compiled("false"))
        val tree = base + mapOf("build.prop" to "dalvik.vm.heap=1\n# dalvik.vm.size=2\n".bytes(), "product/etc/build.prop" to "ro.x=2\ndalvik.vm.threads=4\nro.dalvik.vm.enable_uffd_gc=true\n".bytes(), "etc/kept.prop" to "a=1\nb=2\n".bytes(),
            "etc/permissions/own.xml" to permissions.bytes(), "etc/otacerts.zip" to layerArchive("a.pem" to first, "b.pem" to second), "etc/none.zip" to layerArchive(),
            "etc/allowed.sh" to "fifo".bytes(), "etc/long.txt" to "fifo".padEnd(1 shl 20).bytes(), "etc/empty" to ByteArray(0), "etcetera/a.txt" to "fifo".bytes(), "lib/text.txt" to "vendor.gmpf.IPower".bytes())
        val own = mapOf("app/Home/Home.apk" to packed("a.home", "classes.dex" to "a step"), "priv-app/Menu/Menu.apk" to packed("a.menu", "classes.dex" to "vendor.gmpf.IPower"))
        fun ask(changed: Map<String, ByteArray?> = emptyMap(), packages: Map<String, Path?> = emptyMap(), text: String = rows, beside: Map<String, String> = mapOf("init.rc" to "on boot\n", "none.rc" to "")): List<String> {
            clear(); this.base += base
            for ((path, bytes) in tree + changed) if (bytes != null) put("system/$path", bytes)
            for ((path, file) in own + packages) if (file != null) apps[path] = file
            for ((path, content) in beside) put(path, content)
            return problems { run("image-asked", ".", "pcert=${der(platform)}", "verify.tsv" to text.bytes(), *lists.map { it.key to it.value.bytes() }.toTypedArray()) }
        }
        check(ask().isEmpty()) { ask() }
        fun one(name: String, vararg changed: Pair<String, String?>) = ask(changed.associate { (path, text) -> path to text?.bytes() }).let { check(it == listOf(name)) { "$name in $it" } }
        for (text in listOf("b=2\na=1\n", "a=1", "a=2\nb=2\n", null)) one("etc/kept.prop does not begin with what the base has there", "etc/kept.prop" to text)
        one("bin/bootctl is there", "bin/bootctl" to ""); one("etc/old.rc is there", "etc/old.rc" to "->x")
        check(ask(mapOf("bin/bootctl" to ByteArray(0), "etc/old.rc" to ByteArray(0))).size == 2)
        one("etc/permissions/own.xml is about a.gone, which is not in the image", "etc/permissions/own.xml" to permissions.replace("a.home", "a.gone"))
        one("etc/sysconfig/x.xml is about a.gone, which is not in the image", "etc/sysconfig/x.xml" to "<a><privapp-permissions package=\"a.gone\"/><signature-permissions package=\"android\"/></a>")
        // The same file as in the base is the business of the base, and with another content it is a changed one.
        one("etc/permissions/base.xml is about a.gone, which is not in the image", "etc/permissions/base.xml" to "<a><privapp-permissions package=\"a.gone\"/> </a>")
        refuse("no readable XML in x.xml") { ask(mapOf("etc/sysconfig/x.xml" to "<a>".bytes())) }
        one("build.prop has other properties of the runtime than the base: dalvik.vm.heap dalvik.vm.size", "build.prop" to " dalvik.vm.heap = 2\ndalvik.vm.size=2\n")
        // The compiled classes and the property have to be about the same collector, and init reads the product file last.
        val wrong = "framework/boot.oat is compiled for another collector than ro.dalvik.vm.enable_uffd_gc="
        check(ask(mapOf("framework/boot.oat" to compiled("true"))) == listOf("${wrong}true") && ask(mapOf("framework/boot.oat" to null)) == listOf("${wrong}true"))
        check(ask(mapOf("product/etc/build.prop" to tree.getValue("product/etc/build.prop").decodeToString().replace("gc=true", "gc=false").bytes())).let { it.size == 2 && it[1] == "${wrong}false" })
        check(ask(mapOf("etc/otacerts.zip" to layerArchive("a.pem" to first))) == listOf("etc/otacerts.zip holds [a.pem], not a.pem,b.pem"))
        check(ask(mapOf("etc/none.zip" to layerArchive("a.pem" to first))) == listOf("etc/none.zip holds [a.pem], not -") && ask(mapOf("etc/none.zip" to null)) == listOf("etc/none.zip holds null, not -"))
        for (bad in listOf(platform, "x", "-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----\n")) check(ask(mapOf("etc/otacerts.zip" to layerArchive("a.pem" to first, "b.pem" to bad))) == listOf("etc/otacerts.zip: b.pem is no certificate for updates"))
        check(ask(packages = mapOf("priv-app/Menu/Menu.apk" to null)) == listOf("priv-app/Menu/Menu.apk, the MENU_APP of apps.json, is not in the image"))
        // The base may name the interface, and so may the app that is there for it. A text file is no code.
        for (code in listOf("classes2.dex", "lib/arm/a.so")) check(ask(packages = mapOf("app/Home/Home.apk" to packed("a.home", code to "colors vendor.gmpf.IPower"))) == listOf("app/Home/Home.apk names the interface gmpf of the vendor"))
        one("lib/new.so names the interface gmpf of the vendor", "lib/new.so" to "vendor.gmpf.IPower"); one("lib/tool names the interface gmpf of the vendor", "lib/tool" to "\u007fELF vendor.gmpf.IPower")
        one("etc/deep/short.txt names fifo", "etc/deep/short.txt" to "a fifo")
        refuse("line 1: apps.json has no NEW_APP") { ask(text = "*\thal-app\tNEW_APP\tapps.json\n") }
    },
    "add-on" to {
        val directories = listOf("system", "system/bin", "system/product", "system/product/app", "system/system_ext", "system/system_ext/priv-app", "system/system_ext/etc",
            "system/system_ext/etc/permissions", "system/app", "system/etc", "system/etc/permissions", "system/etc/sysconfig")
        val file = Payload.Regular(1, "0".repeat(64))
        val nodes = directories.associateWith { Payload.Directory } + mapOf("product" to Payload.Symlink("/system/product"), "system_ext" to Payload.Symlink("/system/system_ext"),
            "system/bin/unzip" to Payload.Symlink("toybox"), "system/product/app/One" to file)
        val list = "# hash size path\n\nzip=1 name.zip size=1 part=2\nzip=1 name.zip size=1\naa 1 product/app/Two/Two.apk\nbb  2\tsystem/etc/two.xml\n"
        fun ask(text: String = list, changed: Map<String, Payload?> = emptyMap(), packages: Set<String> = setOf("app/Two/Two.apk")) = LayerEditAddOn.check(text.bytes(),
            (nodes + changed).mapNotNull { (path, payload) -> payload?.let { path to it } }.toMap(), "system", packages)
        check(ask() == 2)
        for (path in listOf("product", "system_ext/priv-app", "system_ext/etc/permissions", "app", "etc/permissions", "etc/sysconfig"))
            for (other in listOf(null, Payload.Symlink("/x"), file)) refuse("$path is not a directory") { ask(changed = mapOf("system/$path" to other)) }
        for (path in listOf("product", "system_ext")) for (other in listOf(null, Payload.Symlink("/system/x"), Payload.Directory))
            refuse("/$path does not lead to /system/$path") { ask(changed = mapOf(path to other)) }
        refuse("no unzip") { ask(changed = mapOf("system/bin/unzip" to null)) }
        refuse("names no file") { ask("# nothing\nzip=1 name.zip size=1\n") }
        refuse("line 7: product/app/One is already in the image") { ask("${list}cc 3 product/app/One\n") }
        refuse("line 6: system/etc/two.xml is already in the image") { ask(changed = mapOf("system/etc/two.xml" to file)) }
        refuse("line 5: product/app/Two/Two.apk is already in the image") { ask(packages = setOf("product/app/Two/Two.apk")) }
        refuse("line 7: not below directories") { ask("${list}cc 3 product/app/One/One.apk\n") }
        refuse("line 5: not below directories") { ask(changed = mapOf("system/product/app" to Payload.Symlink("/x"))) }

        // The row asks it of the whole partition and knows the places of the plan.
        for (path in directories) put(path, null)
        for (path in listOf("product", "system_ext")) put(path, "->/system/$path")
        put("system/bin/unzip", "->toybox")
        run("add-on", ".", null, "allow.txt" to list.bytes())
        apps["product/app/Two/Two.apk"] = Path.of("/nonexistent/Two.apk")
        refuse("line 5: product/app/Two/Two.apk is already in the image") { run("add-on", ".", null, "allow.txt" to list.bytes()) }
    },
    "roles" to {
        val setup = "priv-app/Setup/Setup.apk"
        val launcher = "priv-app/Home/Home.apk"
        val rows = listOf("$setup:a.setup:setup", "$launcher:a.home:home")
        val first = apk(layerApp("a.setup", layerActivity(layerFilter(10, HOME, "x"))))
        val home = apk(layerApp("a.home", layerActivity(layerFilter(3, "x", HOME), layerFilter(20, "x"))))
        fun ask(vararg others: Pair<String, Path>, wanted: List<String> = rows, one: Path = first, two: Path = home) = problems { clear(); apps += mapOf(setup to one, launcher to two) + others; run("roles", ".", wanted.joinToString(" ")) }
        check(ask().isEmpty()) { ask() }
        fun role(role: LayerRole, root: LayerTag) = ask("app/A/A.apk" to apk(root), wanted = rows + "app/A/A.apk:a:${role.word}").isEmpty()
        fun persistent(value: Boolean?) = listOf(layerFlag("persistent", 0x0101000d, value))
        check(role(LayerRole.NOHOME, layerApp("a", layerActivity(layerFilter(3, "x")))) && !role(LayerRole.NOHOME, layerApp("a", layerActivity(layerFilter(null, HOME)))) && !role(LayerRole.NOHOME, layerApp("b")))
        for ((value, runs) in listOf(true to true, false to false, null to true)) check(role(LayerRole.PERSISTENT, layerApp("a", attributes = persistent(value))) == runs &&
            role(LayerRole.PLAIN, layerApp("a", attributes = persistent(value))) == !runs)
        check(role(LayerRole.PLAIN, layerApp("a")) && !role(LayerRole.PERSISTENT, layerApp("a")) && !role(LayerRole.PLAIN, layerApp("a", layerActivity(layerFilter(1, HOME)))))
        // What the row of an app says also counts a filter that is switched off, as before.
        check(!role(LayerRole.NOHOME, layerApp("a", layerPart("activity", listOf(false), layerFilter(1, HOME)))) && !role(LayerRole.NOHOME, layerApp("a", layerPart("receiver", emptyList(), layerFilter(1, HOME)))))
        for (other in listOf(layerApp("a.setup", layerActivity(layerFilter(9, HOME))), layerApp("a.setup", layerActivity(layerFilter(10, HOME), layerFilter(10, HOME))), layerApp("a.setup", layerActivity(layerFilter(10, HOME, WIZARD))),
            layerApp("a.setup", layerActivity(layerFilter(10, HOME)), layerActivity(layerFilter(null, WIZARD))), layerApp("a.setup"), layerApp("a.other", layerActivity(layerFilter(10, HOME)))))
            check(ask(one = apk(other)).single().let { it.startsWith("$setup: ") && it.endsWith("and not a.setup as setup") })
        for (other in listOf(layerApp("a.home"), layerApp("a.home", layerActivity(layerFilter(10, HOME))), layerApp("a.home", layerActivity(layerFilter(1, HOME), layerFilter(11, HOME)))))
            check(ask(two = apk(other)).any { it.startsWith("$launcher: ") && it.endsWith("and not a.home as home") })

        // Every other privileged app of any partition, but only what Android would ask.
        fun other(root: LayerTag, place: String = "product/priv-app/O/O.apk") = ask(place to apk(root))
        check(other(layerApp("o", layerActivity(layerFilter(2, HOME)))).isEmpty() && other(layerApp("o", layerActivity(layerFilter(30, "x")))).isEmpty())
        check(other(layerApp("o", layerActivity(layerFilter(3, HOME)))) == listOf("product/priv-app/O/O.apk: asks for the home key with 3, the launcher with 3"))
        check(other(layerApp("o", layerActivity(layerFilter(1, HOME)), layerPart("activity-alias", emptyList(), layerFilter(12, HOME))), "priv-app/O/P.apk") ==
            listOf("priv-app/O/P.apk: asks for the home key with 12, as the setup app with 10"))
        check(other(layerApp("o", layerActivity(layerFilter(5, HOME))), "system_ext/priv-app/O/O.apk").size == 1)
        for (place in listOf("app/O/O.apk", "product/app/O/O.apk", "priv-app/O/lib/O.apk", "vendor/priv-app/O/O.apk")) check(other(layerApp("o", layerActivity(layerFilter(5, HOME))), place).isEmpty())
        check(other(layerApp("o", layerPart("activity", listOf(false), layerFilter(5, HOME)))).isEmpty() && other(layerApp("o", layerActivity(layerFilter(5, HOME)), attributes = listOf(layerFlag("enabled", 0x0101000e, false)))).isEmpty())
        for (value in listOf(true, null)) check(other(layerApp("o", layerPart("activity", listOf(value), layerFilter(5, HOME)))).size == 1)
        check(other(layerApp("o", layerPart("receiver", emptyList(), layerFilter(5, HOME)))).isEmpty())
        // The filter after a disabled activity belongs to its own one, and a filter outside of an activity to none.
        check(other(layerApp("o", layerPart("activity", listOf(false), layerFilter(5, "x")), layerActivity(layerFilter(5, HOME)))).size == 1)
        check(other(layerApp("o", layerActivity(layerFilter(1, "x")), layerPart("service", emptyList(), layerFilter(5, HOME)))).isEmpty())
        // Without a setup app and a launcher nobody else is asked.
        clear(); apps += mapOf("app/A/A.apk" to apk(layerApp("a")), "priv-app/O/O.apk" to Path.of("/nonexistent/closed.apk"))
        run("roles", ".", "app/A/A.apk:a:plain")
        val noSetup = rows.drop(1)
        check(ask("priv-app/O/O.apk" to apk(layerApp("o", layerActivity(layerFilter(12, HOME)))), wanted = noSetup).size == 2) // the setup app itself is another one there

        refuse("roles: none, or a place twice") { LayerEditRoles.problems(emptyList(), emptyMap()) }
        refuse("roles: none, or a place twice") { ask(wanted = rows + rows[0]) }
        refuse("more than one home") { ask(wanted = rows + "app/A/A.apk:a:home") }
        refuse("no package at app/A/A.apk") { ask(wanted = rows + "app/A/A.apk:a:plain") }
        refuse("priority is no number") { other(layerApp("o", layerActivity(LayerTag("intent-filter", listOf(LayerWord("priority", 0x0101001c, 1, null, 5)), LayerTag("category", listOf(layerName(HOME))))))) }
        refuse("not one manifest") { ask("priv-app/O/O.apk" to zip("O.apk", "x" to ByteArray(1))) }
        // What the base has there is asked like the packages of the plan, and a row says three words of which the last one is a role.
        ask(); put("system/product/priv-app/O/O.apk", Files.readAllBytes(apk(layerApp("o", layerActivity(layerFilter(3, HOME)))))); put("system/app/P/P.apk", "no package")
        check(problems { run("roles", ".", rows.joinToString(" ")) } == listOf("product/priv-app/O/O.apk: asks for the home key with 3, the launcher with 3"))
        for (row in listOf("app/A/A.apk:a", "app/A/A.apk:a:other", "app/A/A.apk:a:b:home")) refuse("roles: $row") { run("roles", ".", row) }
    },
)

/** Arguments: private scratch directory, "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 2)
    layerRows("LAYEREDITS ARM", cases, Path.of(args[0]), args[1], ::LayerRowDesk)
}
