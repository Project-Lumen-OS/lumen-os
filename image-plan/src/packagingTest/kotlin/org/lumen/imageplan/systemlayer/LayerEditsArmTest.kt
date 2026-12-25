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
import org.lumen.imageplan.ReleaseVersion
import org.lumen.imageplan.VersionCode
import org.lumen.imageplan.digest
import org.lumen.tracks.gateproof.GateReceipt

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
    // Whole lines of the one file of the row. What the function behind it refuses in any list is asked in the case block of layerEditsHbTest.
    "prop-lines" to {
        val list = "# comment\n*\tsetline\t{sys}/etc/a.prop\t^# old note\$\t# new (note) \$1\t1\n*\tsetline\t{sys}/etc/a.prop\t^ro\\.a=0\$\tro.a=1\t2\n" +
            "*\tforbid-in\t^ro\\.a=0\$\ta row is left\t{sys}/etc/a.prop\n*\tprint\tdone {anything}\n"
        fun lines(list: String, file: String = "# old note\nro.a=0\nxro.a=0\nro.a=00\nro.a=0\n", path: String = "etc/a.prop"): String { put("system/$path", file); return text("prop-lines", path, null, "list.tsv" to list.bytes()) }
        // The new text is taken as it is, and a line is only the whole line.
        check(lines(list) == "# new (note) \$1\nro.a=1\nxro.a=0\nro.a=00\nro.a=1\n") { lines(list) }
        check(lines(list, "# old note\nro.a=0\nro.a=0").endsWith("\nro.a=1"))
        fun row(vararg cells: String) = "$list*\t${cells.joinToString("\t")}\n"
        for (count in listOf("0", "01", "*", "two")) refuse("line 6: 0 lines, not $count") { lines(row("setline", "{sys}/etc/a.prop", "^ro.c$", "x", count)) }
        refuse("line 6: nobody fills {v}") { lines(row("setline", "{sys}/etc/a.prop", "^ro.a=1$", "ro.a={v}", "2")) }
        refuse("line 6: another number of arguments for setline") { lines(row("setline", "{sys}/etc/a.prop", "x", "1")) }
        refuse("line 6: another number of arguments for forbid-in") { lines(row("forbid-in", "x", "y")) }
        refuse("not one of the files: etc/a.prop") { lines(list, path = "b.prop") }
        refuse("not one of the files: b.prop") { lines(row("forbid-in", "x", "y", "{sys}/etc/a.prop", "{sys}/b.prop")) }
        refuse("changes nothing") { lines("*\tprint\tx\n") }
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
    "about" to {
        fun ask(system: String, product: String) = problems { put("system/build.prop", system); put("system/product/etc/build.prop", product); run("about-asked", ".") }
        val row = "ro.lineage.display.version=1.0-rc1 (kmuradoff)\n"
        check(ask("ro.lineage.display.version=1 (kmuradoff)\n $row", "#ro.lumen.version=2\nro.lumen.version=1.0-rc1").isEmpty() && ask("ro.lumen.version=2\n", "ro.lumen.version=1.0-rc1\n$row").isEmpty())
        for ((system, product) in listOf(row to "", row to "ro.lumen.version=1.0\n", "" to "ro.lumen.version=1.0-rc1\n", row to "ro.lumen.version=\n", "ro.lineage.display.version= (kmuradoff)" to "ro.lumen.version=",
            "ro.lineage.display.version=a b (kmuradoff)" to "ro.lumen.version=a b", "ro.lumen.version=1.0-rc1\n$row" to "ro.lineage.display.version=1.0-rc1")) check(ask(system, product).size == 1) { "$system $product" }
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
    "public" to {
        val rows = """
            # one question in a row
            *	need	codename	v	flags
            *	flag	test	v	t[0-9]|t[0-9][0-9]
            *	flag	ota	flags	(.*,)?ota(,.*)?
            *	grep-none	no key text	BEGIN (A |B )?KEY	etc	product/etc
            *	none-named	no key file	.	.*\.pk8|.*\.key	adb_keys.*
            *	none-named	no note	etc	note
            *	no-dir	no @0@	3	Old	Older
            *	no-app-dir	no @0@ of the list	2	names.tsv	New	New	Newer
            ota	nonempty	with @0@	app/New/New.apk
            !ota	no-dir	without @0@	4	New
            *	identity	only {codename}	ro.name	{codename}
            !ota	zip-word-none	no own certificate	etc/c.zip	own
            !test	last-prop	asks	product/etc/build.prop	ro.s:1	+ro.t
            !test,ota	no-line-re	no mark	^ro\.id=.*, test$	build.prop	none.prop
            !test	prop-files-none	no port	.*\.prop|prop\.default	(a|b)\.port
        """.trimIndent() + "\n"
        val names = "# old\tnew\nRetired\tNew\nGone\tNewer\tx\nNew\tNew\nOther\tElse\nalone\n"
        val tree = mapOf("build.prop" to "ro.id=x, test 1\nro.name=one\n", "product/etc/build.prop" to "ro.s=0\nro.t=\nro.s=1\n#ro.name=two\n ro.name=two\n", "app/New/New.apk" to "x", "etc/a.txt" to "KEY",
            "bin/a" to "BEGIN KEY", "etc/link.txt" to "->/bin/a", "a/b/c/Old/x" to "", "etc/Older" to "", "app/x/Retired/y" to "", "app/Other/y" to "", "a.txt" to "a.port=1\n", "etc/b.prop" to "# a.port=1\na.ports=1\na.port\n", "note" to "")
        fun ask(changed: Map<String, String?> = emptyMap(), text: String = rows, v: String = "1.0", flags: String = "ota,pub", list: String = names, plan: Map<String, Path> = emptyMap()): List<String> {
            clear(); apps += plan
            for ((path, content) in tree + changed) if (content != null) put("system/$path", content.toByteArray(Charsets.ISO_8859_1))
            return problems { run("public-asked", ".", "one", "public.tsv" to text.bytes(), "names.tsv" to list.bytes(), model = neutralModel(flags.split(',').toSet()), version = v) }
        }
        check(ask().isEmpty()) { ask() }
        fun one(name: String, vararg changed: Pair<String, String?>) = check(ask(changed.toMap()) == listOf(name)) { "$name in ${ask(changed.toMap())}" }
        for (path in listOf("etc/a.txt", "product/etc/x/b")) one("no key text", path to "\u00ff\nBEGIN B KEY")
        for (path in listOf("x/a.pk8", ".key", "adb_keys", "x/adb_keys_2/y")) one("no key file", path to "")
        one("no key file", "etc/adb_keys" to "->/data/x"); one("no note", "etc/x/note/y" to "")
        one("no Old", "a/b/Old/x" to ""); one("no Older", "Older/x" to ""); one("no Old", "Old" to "->x")
        one("no Retired of the list", "app/Retired/x" to ""); one("no Gone of the list", "Gone" to "->x")
        one("with app/New/New.apk", "app/New/New.apk" to ""); one("with app/New/New.apk", "app/New/New.apk" to null); one("with app/New/New.apk", "app/New/New.apk" to "->x")
        for (line in listOf("ro.name=two", "ro.name=", "x\rro.name=two")) one("only one", "deep/below/build.prop" to line)
        one("only one", "build.prop" to "ro.names=one\n"); one("only one", "deep/build.prop" to "->/build.prop")
        one("asks", "product/etc/build.prop" to "ro.s=1\nro.t=\nro.s=0"); one("asks", "product/etc/build.prop" to "ro.s=1\nro.tt="); one("asks", "product/etc/build.prop" to "ro.t=1\n")
        one("no mark", "build.prop" to "ro.name=one\nro.id=1, test\nx"); one("no mark", "none.prop" to "ro.id=, test")
        one("no port", "etc/b.prop" to "  b.port = 1"); one("no port", "x/prop.default" to "a.port=")
        check(ask(mapOf("etc/b.prop" to "->x", "etc/c.zip" to "own")).isEmpty())
        check(ask(mapOf("adb_keys" to "", "Old/x" to "")) == listOf("no key file", "no Old"))
        // The plan can bring a package that has to be there, and one that may not.
        val brought = file("New.apk", "x".bytes())
        check(ask(mapOf("app/New/New.apk" to null), plan = mapOf("app/New/New.apk" to brought)).isEmpty() && ask(plan = mapOf("app/Retired/x.apk" to brought)) == listOf("no Retired of the list"))

        // Without updates there is no updater, and a test image can say that it is one.
        check(ask(flags = "pub") == listOf("without New") && ask(flags = "pub,otas") == listOf("without New") && ask(mapOf("app/New/New.apk" to null), flags = "pub").isEmpty())
        fun certificates(vararg names: String) = Files.readAllBytes(zip("c.zip", *names.map { it to ByteArray(1) }.toTypedArray())).toString(Charsets.ISO_8859_1)
        check(ask(mapOf("app/New/New.apk" to null, "etc/c.zip" to certificates("a", "b")), flags = "pub").isEmpty())
        check(ask(mapOf("app/New/New.apk" to null, "etc/c.zip" to certificates("a", "x.own.pem")), flags = "pub") == listOf("no own certificate"))
        refuse("etc/c.zip: no zip") { ask(mapOf("etc/c.zip" to "own"), flags = "pub") }
        val open = mapOf("product/etc/build.prop" to "ro.s=0\na.port=1\n", "build.prop" to "ro.name=one\nro.id=1, test\n")
        for (v in listOf("t1", "t12")) check(ask(open, v = v).isEmpty())
        for (v in listOf("t123", "1.0", "xt1")) check(ask(open, v = v) == listOf("asks", "no mark", "no port"))

        refuse("line 1: unknown operation what") { ask(text = "*\twhat\tx\n") }
        refuse("line 2: no operation") { ask(text = "\n*\n") }
        for (row in listOf("need", "flag\ta\tv", "identity\ta\tb", "identity\ta\tb\tc\td", "grep-none\ta\tb", "no-app-dir\ta\t2\tnames.tsv\tNew")) refuse("line 1: another number of arguments") { ask(text = "*\t$row\n") }
        refuse("line 1: no flag !ota") { ask(text = "!ota\tneed\tv\n") }
        refuse("line 1: no word {other}") { ask(text = "*\tidentity\ta\tb\t{other}\n") }
        refuse("line 1: no word other") { ask(text = "*\tneed\tv\tother\n") }
        refuse("line 1: no word other") { ask(text = "*\tflag\ta\tother\tx\n") }
        refuse("line 1: no pattern (") { ask(text = "*\tnone-named\ta\t.\t(\n") }
        refuse("line 1: no depth x") { ask(text = "*\tno-dir\ta\tx\tb\n") }
        refuse("line 1: no list a.tsv") { ask(text = "*\tno-app-dir\ta\t2\ta.tsv\tx\ty\n") }
        refuse("names.tsv names no app of [New, Newer]") { ask(list = "New\tNew\nOther\tElse\n") }
        refuse("nothing is asked") { ask(text = "*\tneed\tv\n") }
    },
    "image" to {
        val rows = """
            # the check of one image
            *	need	base	codename	v	flags	new	in	bid	statsapps
            *	labels	text
            *	flag	ota	flags	(.*,)?ota(,.*)?
            *	include	more.tsv
            *	signed	stage/signed.tsv	reps
            *	banned	adb_keys	old_
            *	add	system/app/New/New.apk	0:0	644	x	stage/New.apk
            ota	file-is	system/app/New/New.apk	stage/New.apk	another New
            *	diff	addressed	summary={codename}: %(base)d
            *	line-in	system/product/etc/build.prop	missing: 	ro.device={codename}	ro.v={v}
            ota	line-in	system/product/etc/build.prop	missing: 	ro.ota=1
            !ota	prop-prefix-none	system/product/etc/build.prop	last	ro.ota	there is @0@
            !ota	prop-none	system/product/etc/build.prop	last	there is @0@	ro.live	ro.other
            !ota	absent	there is @0@	system/app/New
            *	version-code	system/product/etc/build.prop	{v}
            *	adb-public	system/product/etc/build.prop	system/build.prop
            *	prop-is	system/product/etc/build.prop	last	sys.usb	none	usb is @got@
            ota	run	quiet	made: 	props.py	check	{base}/system/build.prop
            *	vendor-props	not in force: @0@	system/product/etc/build.prop	{in}/log.txt
            *	own-apks	^(a|b\\.own)(\\..*)?$	kept.tsv	stage
        """.trimIndent().replace("\\\\", "\\") + "\n"
        val product = "ro.device=one\nro.v=1.2.3\nro.ota=1\nro.lumen.version_code=7\nro.lumen.version_code=1020399\nsys.usb=adb\nsys.usb=none\nlog.a=V\nlog.a=I\nlog.b=I\n"
        val tree = mapOf("build.prop" to "ro.build.display.id=test one, 1.2.3\n", "product/etc/build.prop" to product, "app/New/New.apk" to "a.new", "app/Base/Base.apk" to "other.app", "apex/x.apk" to "a.new", "etc/a.txt" to "", "etc/link.apk" to "->/a.apk")
        val lists = arrayOf("log.txt" to "# rows\nlog.a=I\nlog.b=I\n".bytes())
        val packed = mutableMapOf<String, Path>()
        /** A text that stands for a package is its name. */
        fun content(path: String, text: String) = if (path.endsWith(".apk") && !text.startsWith("->")) Files.readAllBytes(packed.getOrPut(text) { apk(layerApp(text)) }) else text.bytes()
        fun ask(changed: Map<String, String?> = emptyMap(), text: String = rows, v: String = "1.2.3", flags: String = "ota,pub", kept: String = "# none\n", packages: Set<String> = setOf("app/New/New.apk"), more: String = "*\tadd\tx\n*\tabsent\tremoved @0@ is there\tsystem/etc/wake.sh\n", /** What lies beside the system directory. */ beside: Map<String, String> = mapOf("init.rc" to "on boot\n")): List<String> {
            clear()
            for ((path, own) in tree + changed) if (own != null) content(path, own).let { if (path in packages) apps[path] = packed.getValue(own) else put("system/$path", it) }
            for ((path, own) in beside) put(path, content(path, own))
            return problems { run("image-asked", ".", "codename=one", "verify.tsv" to text.bytes(), "more.tsv" to more.bytes(), *lists, "kept.tsv" to kept.bytes(), model = neutralModel(flags.split(',').toSet()), version = v) }
        }
        check(ask().isEmpty()) { ask() }
        fun one(name: String, vararg changed: Pair<String, String?>) = check(ask(changed.toMap()) == listOf(name)) { "$name in ${ask(changed.toMap())}" }
        fun prop(name: String, old: String, new: String) = one(name, "product/etc/build.prop" to product.replace(old, new).also { check(it != product) })
        one("removed system/etc/wake.sh is there", "etc/wake.sh" to ""); one("adb_keys is in a name", "etc/adb_keys" to "->/data/x"); one("old_ is in a name", "etc/old_x/a" to "")
        // The place of a package of the plan has a name too.
        check(ask(mapOf("app/old_y/C.apk" to "c.other"), packages = setOf("app/New/New.apk", "app/old_y/C.apk")) == listOf("old_ is in a name"))
        prop("missing: ro.device=one", "device=one", "device=two"); prop("missing: ro.v=1.2.3", "ro.v=1.2.3", "ro.v=1.2.3 "); prop("missing: ro.ota=1", "ro.ota=1", "#ro.ota=1")
        for (other in listOf("1020398", "0", "")) prop("ro.lumen.version_code is not the one of 1.2.3", "1020399", other)
        prop("a public image sets service.adb.tcp.port", "ro.device", "service.adb.tcp.port=5555\nro.device"); one("a public image sets persist.adb.tcp.port", "build.prop" to "persist.adb.tcp.port=\n")
        prop("a public image sets ro.adb.secure=0", "ro.device", "ro.adb.secure=0\nro.adb.secure=1\nro.device"); one("a public image sets ro.adb.secure=0", "build.prop" to "ro.adb.secure=0\n")
        one("a public image is called a test build", "build.prop" to "ro.build.display.id=one, 1.2.3 test\n")
        prop("usb is adb", "sys.usb=none", "sys.usb=adb"); prop("usb is null", "sys.usb=adb\nsys.usb=none\n", ""); prop("not in force: log.a=I", "log.a=V\nlog.a=I", "log.a=I\nlog.a=V")
        val strange = "packages of our own that are not of this build or not in it: "
        one("${strange}app/Two/Two.apk", "app/Two/Two.apk" to "b.own.two"); check(ask(mapOf("app/Two/Two.apk" to "b.owner")).isEmpty())
        check(ask(packages = emptySet()) == listOf("another New", "${strange}app/New/New.apk"))
        check(ask(mapOf("app/Two/Two.apk" to "a.two"), kept = "system/app/Two/Two.apk\tone|two\tneutral reason\n").isEmpty() && ask(kept = "system/app/Two/Two.apk\tone\treason\n") == listOf("${strange}app/Two/Two.apk"))
        check(ask(kept = "system/app/Two/Two.apk\ttwo\treason\n").isEmpty())
        // Beside the system directory nothing is of this build, and the same table can keep it. The content of a module is no package of the image there either.
        val outside = mapOf("app/Old/Old.apk" to "a.old", "app/New/New.apk" to "other.app", "apex/x.apk" to "a.new")
        check(ask(beside = outside) == listOf("${strange}/app/Old/Old.apk") && ask(kept = "system/app/Old/Old.apk\tone\treason\n", beside = outside) == listOf("${strange}/app/Old/Old.apk app/Old/Old.apk"))
        check(ask(kept = "app/Old/Old.apk\tone\treason\n", beside = outside).isEmpty() && ask(kept = "app/Old/Old.apk\tone\treason\n") == listOf("${strange}/app/Old/Old.apk"))
        // The version before a release has a lower number, and a text that is no version has none.
        for ((v, number) in listOf("1.2.3-beta4" to "1020304", "1.2.3-rc4" to "1020354")) check(ask(mapOf("product/etc/build.prop" to product.replace("1020399", number).replace("ro.v=1.2.3", "ro.v=$v")), v = v).isEmpty())
        check(ask(mapOf("product/etc/build.prop" to product.replace("ro.v=1.2.3", "ro.v=t1")), v = "t1") == listOf("ro.lumen.version_code is not the one of t1"))
        // The check works the number out by itself. It has the limits of the rule: the number behind the last beta is no candidate, and the one behind the last candidate no release.
        for ((mark, start) in listOf("beta" to 1020300, "rc" to 1020350)) for (count in 0..60) "1.2.3-$mark$count".let { v ->
            val seen = ask(mapOf("product/etc/build.prop" to product.replace("1020399", "${start + count}").replace("ro.v=1.2.3", "ro.v=$v")), v = v)
            val known = ReleaseVersion.read(v)?.let(VersionCode.ORDERED::inside) == start + count
            check(known == (count in 1..if (mark == "beta") 49 else 48) && seen == if (known) emptyList() else listOf("ro.lumen.version_code is not the one of $v")) { "$v: $seen" }
        }
        // Without updates there is no updater.
        check(ask(flags = "pub") == listOf("there is ro.ota", "there is system/app/New"))
        check(ask(mapOf("product/etc/build.prop" to product.replace("ro.ota=1", "ro.live=1"), "app/New/New.apk" to null), flags = "pub") == listOf("there is ro.live"))

        refuse("image check line 1: unknown operation no-such-question") { ask(text = "*\tno-such-question\tx\n") }
        refuse("more.tsv line 1: unknown operation no-such-question") { ask(more = "*\tno-such-question\tx\n") }
        refuse("more.tsv line 1: an included list includes another one") { ask(more = "*\tinclude\tmore.tsv\n") }
        refuse("line 2: no operation") { ask(text = "\n*\n") }
        for (row in listOf("need", "flag\ta\tv", "version-code\tsystem/a", "own-apks\ta\tkept.tsv", "prop-is\ta\tb\tc\td")) refuse("line 1: another number of arguments") { ask(text = "*\t$row\n") }
        for ((row, reason) in listOf("line-in\tproduct/a\tx\ty" to "product/a is outside of system/", "line-in\tsystem/a\tx\t{other}" to "no word {other}", "need\tother" to "no word other", "flag\ta\tother\tx" to "no word other", "flag\ta\tv\t(" to "no pattern (",
            "include\tother.tsv" to "no list other.tsv", "run\tquiet\tx\tother.py" to "unknown program other.py", "prop-is\tsystem/a\tany\tb\tc\td" to "no way any to read a property", "own-apks\ta\tkept.tsv\tother" to "unknown packages other"))
            refuse("line 1: $reason") { ask(text = "*\t$row\n") }
        refuse("line 1: no flag !ota") { ask(text = "!ota\tneed\tv\n") }
        for (row in listOf("system/a.apk\tone", "system/a.apk\tone\t ")) refuse("kept.tsv has a row without its reason") { ask(kept = "$row\n") }
        refuse("nothing is asked") { ask(text = "*\tneed\tv\n*\tdiff\taddressed\n") }
    },
    // The questions of the same check that look into packages, scripts and lists of digests. Every one has a tree that it accepts and one that it does not.
    "image-files" to {
        fun packed(name: String, vararg entries: Pair<String, String>): Path = zip("app.apk", "AndroidManifest.xml" to ZipFile(apk(layerApp(name)).toFile()).use { it.getInputStream(it.getEntry("AndroidManifest.xml")).readAllBytes() },
            *entries.map { it.first to it.second.bytes() }.toTypedArray())
        fun compiled(note: String): ByteArray = "concurrent-copying\u0000$note\u0000".bytes().let { ByteBuffer.allocate(68 + it.size).order(LITTLE_ENDIAN).put("oat\n230\u0000".bytes()).position(64).putInt(it.size).put(it).array() }
        val (first, second, platform) = listOf(1, 2, 3).map(::layerCertificate)
        fun der(pem: String) = digest(Base64.getMimeDecoder().decode(pem.lines().filterNot { it.startsWith("-") }.joinToString("")))
        val rows = """
            *;need;codename;v;model;pcert;flags
            *;flag-line;ota;prop.txt;+ro.gate=1
            ota;o1;vc;v
            ota;let;kind;public
            !ota;die;an image without updates
            *;die-unless;model;[A-Z][0-9];no model {model}
            *;die-lacks;prop.txt;+ro.device={codename};lacks its device
            *;die-lacks;prop.txt;+ro.code={vc};lacks {vc} of a {kind} image
            *;die-prefix;prop.txt;+adb.|-adb.;opens a door
            *;die-noprefix;prop.txt;ro.name=|ro.other=;no name
            *;change;system/build.prop
            *;add-prebuilt
            *;must-sign;system/a
            *;text-has;system/etc/policy.cil;@0@ is missing;(allow a b);(allow c d)
            *;flag-file;dsu;system/etc/init/dsu.rc
            dsu;rc-on;system/etc/init/dsu.rc;each;on property:a=(x|y) && property:b=1;another trigger 
            dsu;rc-on;system/etc/init/dsu.rc;all;property:b=1;not under b
            dsu;rc-services;system/etc/init/dsu.rc;2;other services ; /system/bin/a one; /system/bin/a two;count:    oneshot=1
            dsu;rc-count;system/etc/init/dsu.rc;strip;disabled;2;not disabled
            *;flag-file;debug;system/etc/init/debug.rc
            debug;section
            debug;no-line;system/etc/init/debug.rc;x;y
            *;findall;system/etc/permissions/own.xml;package="([^"]+)";ordered;a.home;another package
            *;findall;system/etc/permissions/own.xml;<permission name="([^"]+)";sorted;p.a,p.b;other permissions
            *;bytes-re-absent;system/build.prop;^ro\\.owner=;sets what only the owner sets
            *;run;print;made: ;props.py;check
            *;run;last;made: ;x50_power_keys.py;check
            *;file-is;system/etc/init/first.rc;first.rc;another first.rc
            *;prop-in;system/product/etc/build.prop;first;ro.url;u1|u2;the url is @got@
            *;prop-starts;system/product/etc/build.prop;first;ro.id;lumen-{v}-;the id is @got@
            *;text-all;system/etc/gate.conf;another gate;^hal=aidl$;^health=(\\S+ )*middle( |$)
            *;absent-any;the old gate is there;system/bin/bootctl;system/etc/old.rc
            *;names;end;adb_keys|/debug.rc;keys or a log are there
            *;names;file;Old;@0@ is old
            *;art;^(ro\\.)?dalvik\\.vm\\.(?!threads$);system/build.prop;system/product/etc/build.prop
            *;oat-gc;system/product/etc/build.prop;system/build.prop;system/framework/boot.oat
            *;zip-nocode;system/product/overlay/Power.apk;the overlay has code
            *;zip-names;system/etc/otacerts.zip;a.pem,b.pem;it holds @got@
            *;zip-pems;system/etc/otacerts.zip;platform.pem
            *;blob-list;4;list.txt;own.txt
            *;blob-rule;own.txt;set=x50-; need=eye;1
            *;blob-scan
            *;apk;system/app/Home/Home.apk;stage/Home.apk;a script
            *;apk-signer;pcert
            *;apk-package;a.home;@0@ is @got@
            *;apk-dex;classes.dex;@0@ is another Home;step;!picker
            *;apk-dex;all;@0@ has no colors;colors
            *;apk-note;Home
            *;check;x50_power_keys.py;check;i:a;n:b
            *;check;x50_perm_pkgs;problems;new;base
            *;hal-app;MENU_APP;apps.json;the menu
            *;hal-scan;gmpf;vendor\\.gmpf\\.I[A-Z]
            *;text-scan;system/etc/;fifo;64;@0@ names it;system/etc/allowed.sh
            *;note;done
        """.trimIndent().replace("\\\\", "\\").replace(';', '\t') + "\n"
        val permissions = "<permissions><exception package=\"a.home\"><permission name=\"p.b\"/><permission name=\"p.a\"/></exception></permissions>"
        val service = "on property:a=x && property:b=1\n    start one\nservice one /system/bin/a one\n    disabled\n    oneshot\nservice two /system/bin/a two\n    disabled\n"
        val (blob, more) = listOf("vendor file", "another one").map { digest(it.bytes()) }
        val lists = mapOf("prop.txt" to "# rows\n+ro.gate=1\n+ro.device=one\n+ro.code=1020399\nro.name=x\n", "first.rc" to "first\n", "list.txt" to "$blob lib/a.so from=${"1".repeat(64)} alt=v1.2:${"2".repeat(64)}\n", "own.txt" to "set=x50-a\n$more bin/ui need=eye\n",
            "apps.json" to "{\n \"HAL_APP\": {\"path\": \"system/app/Eye/Eye.apk\"},\n \"MENU_APP\": {\n \"staged\": \"stage/Menu.apk\", \"path\": \"system/priv-app/Menu/Menu.apk\"}\n}\n")
        val base = mapOf("build.prop" to "dalvik.vm.heap=1\n".bytes(), "product/etc/build.prop" to "ro.x=1\n".bytes(), "etc/permissions/base.xml" to "<a><privapp-permissions package=\"a.gone\"/></a>".bytes(), "lib/base.so" to "\u007fELF vendor.gmpf.IPower".bytes(), "framework/boot.oat" to compiled("false"))
        val tree = base + mapOf("build.prop" to "dalvik.vm.heap=1\n# dalvik.vm.size=2\n".bytes(), "product/etc/build.prop" to "ro.x=2\ndalvik.vm.threads=4\nro.url=u2\nro.id=lumen-1.2.3-7\nro.dalvik.vm.enable_uffd_gc=true\n".bytes(), "etc/policy.cil" to "(allow c d)\n(allow a b)\n".bytes(),
            "etc/init/dsu.rc" to service.bytes(), "etc/permissions/own.xml" to permissions.bytes(), "etc/init/first.rc" to "first\n".bytes(), "etc/gate.conf" to "# hal\nhal=aidl\nhealth=power middle\n".bytes(), "etc/otacerts.zip" to layerArchive("a.pem" to first, "b.pem" to second),
            "etc/allowed.sh" to "fifo".bytes(), "etc/long.txt" to "fifo".padEnd(64).bytes(), "etc/empty" to ByteArray(0), "lib/text.txt" to "vendor.gmpf.IPower".bytes())
        // What the runtime needs is a property of the base too, or the comparison with the base would name it.
        val ground = base + ("product/etc/build.prop" to "ro.x=1\nro.dalvik.vm.enable_uffd_gc=true\n".bytes())
        val home = "classes.dex" to "a step"
        val own = mapOf("app/Home/Home.apk" to packed("a.home", home, "classes2.dex" to "colors"), "product/overlay/Power.apk" to packed("a.power"), "priv-app/Menu/Menu.apk" to packed("a.menu", "classes.dex" to "vendor.gmpf.IPower"))
        fun ask(changed: Map<String, ByteArray?> = emptyMap(), packages: Map<String, Path?> = emptyMap(), text: String = rows, with: Map<String, String> = lists, model: String = "A1", beside: Map<String, String> = mapOf("init.rc" to "on boot\n", "none.rc" to "")): List<String> {
            clear(); this.base += ground
            for ((path, bytes) in tree + changed) if (bytes != null) put("system/$path", bytes)
            for ((path, file) in own + packages) if (file != null) apps[path] = file
            for ((path, content) in beside) put(path, content)
            return problems { run("image-asked", ".", "codename=one|model=$model|pcert=${der(platform)}", "verify.tsv" to text.bytes(), *with.map { it.key to it.value.bytes() }.toTypedArray()) }
        }
        check(ask().isEmpty()) { ask() }
        fun one(name: String, vararg changed: Pair<String, String?>) = ask(changed.associate { (path, text) -> path to text?.bytes() }).let { check(it == listOf(name)) { "$name in $it" } }
        fun swap(name: String, path: String, old: String, new: String) = tree.getValue(path).decodeToString().let { one(name, path to it.replace(old, new).also { after -> check(after != it) }) }
        fun list(name: String, file: String, old: String, new: String) = ask(with = lists + (file to lists.getValue(file).let { it.replace(old, new).also { after -> check(after != it) } })).let { check(it == listOf(name)) { "$name in $it" } }
        list("lacks its device", "prop.txt", "device=one", "device=two"); list("opens a door", "prop.txt", "ro.name", "+adb.port=1\nro.name"); list("no name", "prop.txt", "ro.name", "ro.named"); list("lacks 1020399 of a public image", "prop.txt", "1020399", "0")
        check(ask(with = lists + ("prop.txt" to lists.getValue("prop.txt").replace("+ro.gate", "ro.gate")), text = rows.replace("{vc} of a {kind}", "a code of an").replace("+ro.code={vc}", "ro.name=x")) == listOf("an image without updates"))
        check(ask(model = "a1") == listOf("no model a1"))
        swap("(allow c d) is missing", "etc/policy.cil", "(allow c", "(allow  c"); one("(allow a b) is missing", "etc/policy.cil" to "(allow c d)")
        swap("another trigger on property:a=z && property:b=1", "etc/init/dsu.rc", "a=x", "a=z")
        val twice = ask(mapOf("etc/init/dsu.rc" to service.replace("b=1", "b=2").bytes())); check(twice.size == 2 && twice[0].startsWith("another trigger on") && twice[1].startsWith("not under b")) { "$twice" }
        for ((old, new) in listOf("a two" to "a three", "    oneshot" to "    oneshot\n    oneshot", "service two /system/bin/a two" to "service two /system/bin/a two\nservice three /system/bin/a two")) ask(mapOf("etc/init/dsu.rc" to service.replace(old, new).bytes())).let { check(it.size == 1 && it[0].startsWith("other services ")) { "$it" } }
        one("not disabled", "etc/init/dsu.rc" to service.removeSuffix("    disabled\n"))
        check(ask(mapOf("etc/init/dsu.rc" to null)).isEmpty())
        refuse("no-line is for a test image") { ask(mapOf("etc/init/debug.rc" to "x".bytes())) }
        swap("other permissions", "etc/permissions/own.xml", "p.b", "p.c"); check(ask(mapOf("etc/permissions/own.xml" to null)).isEmpty())
        val stranger = "etc/permissions/own.xml is about a.gone, which is not in the image"
        check(ask(mapOf("etc/permissions/own.xml" to permissions.replace("a.home", "a.gone").bytes())) == listOf("another package", stranger))
        one("etc/sysconfig/x.xml is about a.gone, which is not in the image", "etc/sysconfig/x.xml" to "<a><privapp-permissions package=\"a.gone\"/><signature-permissions package=\"android\"/></a>")
        // The same file as in the base is the business of the base, and with another content it is a changed one.
        one("etc/permissions/base.xml is about a.gone, which is not in the image", "etc/permissions/base.xml" to "<a><privapp-permissions package=\"a.gone\"/> </a>")
        refuse("no readable XML in x.xml") { ask(mapOf("etc/sysconfig/x.xml" to "<a>".bytes())) }
        one("sets what only the owner sets", "build.prop" to "dalvik.vm.heap=1\nro.owner=1\n"); one("another first.rc", "etc/init/first.rc" to "first")
        swap("the url is u3", "product/etc/build.prop", "=u2", "=u3"); swap("the id is lumen-1.2.4-7", "product/etc/build.prop", "1.2.3", "1.2.4")
        for ((old, new) in listOf("hal=aidl" to "hal=other", "power middle" to "middleware")) swap("another gate", "etc/gate.conf", old, new)
        one("the old gate is there", "bin/bootctl" to ""); one("the old gate is there", "etc/old.rc" to ""); one("keys or a log are there", "etc/adb_keys" to "", "etc/more/adb_keys" to "")
        check(ask(mapOf("etc/OldA" to ByteArray(0), "bin/Old.x" to ByteArray(0), "etc/AOld" to ByteArray(0))) == listOf("system/bin/Old.x is old", "system/etc/OldA is old"))
        one("system/build.prop has other properties of the runtime than the base: dalvik.vm.heap dalvik.vm.size", "build.prop" to " dalvik.vm.heap = 2\ndalvik.vm.size=2\n")
        // The compiled classes and the property have to be about the same collector.
        val wrong = "system/framework/boot.oat is compiled for another collector than ro.dalvik.vm.enable_uffd_gc="
        check(ask(mapOf("framework/boot.oat" to compiled("true"))) == listOf("${wrong}true") && ask(mapOf("framework/boot.oat" to null)) == listOf("${wrong}true"))
        check(ask(mapOf("product/etc/build.prop" to tree.getValue("product/etc/build.prop").decodeToString().replace("gc=true", "gc=false").bytes())).let { it.size == 2 && it[1] == "${wrong}false" })
        for (code in listOf("classes.dex", "lib/arm/a.so")) check(ask(packages = mapOf("product/overlay/Power.apk" to packed("a.power", code to "x"))) == listOf("the overlay has code"))
        check(ask(mapOf("etc/otacerts.zip" to layerArchive("a.pem" to first))) == listOf("it holds [a.pem]"))
        for (bad in listOf(platform, "x", "-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----\n")) check(ask(mapOf("etc/otacerts.zip" to layerArchive("a.pem" to first, "b.pem" to bad))) == listOf("system/etc/otacerts.zip: b.pem is no certificate for updates"))
        one("system/lib/x is a file of the device", "lib/x" to "vendor file"); one("system/lib/x is a file of the device", "lib/x" to "another one")
        check(ask(beside = mapOf("vendor/lib/x.so" to "vendor file")) == listOf("vendor/lib/x.so is a file of the device"))
        list("own.txt has another set", "own.txt", "set=x50-a", "set=y"); list("own.txt has not 1 rows with need=eye", "own.txt", " need=eye", ""); list("only 3 files of the device in [list.txt, own.txt]", "list.txt", "alt=v", "alt=")
        fun home(name: String, place: Path?) = ask(packages = mapOf("app/Home/Home.apk" to place)).let { check(it.firstOrNull() == name) { "$name in $it" } }
        home("system/app/Home/Home.apk is a.other", packed("a.other", home, "classes2.dex" to "colors")); home("system/app/Home/Home.apk is no package of this build", null)
        for (dex in listOf("no st ep", "step and picker")) home("system/app/Home/Home.apk is another Home", packed("a.home", "classes.dex" to dex, "classes2.dex" to "colors"))
        home("system/app/Home/Home.apk has no colors", packed("a.home", home))
        check(ask(packages = mapOf("priv-app/Menu/Menu.apk" to null)) == listOf("system/priv-app/Menu/Menu.apk is not in the image: the menu"))
        // The base may name the interface, and so may the app that is there for it. A text file is no code.
        home("system/app/Home/Home.apk names the interface gmpf of the vendor", packed("a.home", home, "classes2.dex" to "colors vendor.gmpf.IPower"))
        one("system/lib/new.so names the interface gmpf of the vendor", "lib/new.so" to "vendor.gmpf.IPower"); one("system/lib/tool names the interface gmpf of the vendor", "lib/tool" to "\u007fELF vendor.gmpf.IPower")
        one("system/etc/short.txt names it", "etc/short.txt" to "a fifo")

        fun line(row: String) = "${row.replace(';', '\t')}\n"
        for ((row, reason) in listOf("*;text-scan;system/etc/;fifo;64;x" to "text-scan needs the files of the tree", "*;art;x;system/build.prop" to "art needs the files of the tree")) refuse("line 1: $reason") { LayerEditImage.problems(line(row).bytes(), emptyMap(), emptyMap(), LayerFinished(emptyMap()) { error("no file") }, emptySet()) { null } }
        for ((row, reason) in listOf("*;blob-scan" to "no list before", "*;names;any;x;y" to "no way any to look for a name", "*;rc-on;system/a;some;x;y" to "no way some to ask the triggers", "*;findall;system/build.prop;x;any;y;z" to "no order any", "*;check;other;x" to "unknown program other",
            "*;hal-app;NEW_APP;apps.json;x" to "apps.json has no NEW_APP", "*;text-scan;system/etc/;x;many;y" to "no limit many", "*;blob-list;x;own.txt" to "no number x", "*;o1;a;b" to "no word b", "*;rc-only;a" to "rc-only is for a test image")) refuse("line 1: $reason") { ask(text = line(row)) }
        refuse("line 2: no code some.dex") { ask(text = line("*;apk;system/app/Home/Home.apk;stage/Home.apk;x") + line("*;apk-dex;some.dex;x;y")) }
        refuse("nothing is asked") { ask(text = line("*;note;x") + line("*;cert;a;pcert;b")) }
    },
    // The release name stands in the system file alone, once and right. In a file that init reads later another one would win.
    "image-release" to {
        val rows = "*\tline-in\tsystem/product/etc/build.prop\tmissing: \tro.name={name}\n*\tprop-lines\tsystem/build.prop\tro.lumen.version\t{v}\tthe name is @got@\n" +
            listOf("system_ext", "product").joinToString("") { "*\tprop-none\tsystem/$it/etc/build.prop\tlast\t$it has @0@\tro.lumen.version\n" } + "*\tbanned\told\n"
        fun ask() = run("image-asked", ".", "codename=neutral|name=N", "verify.tsv" to rows.bytes(), "more.tsv" to ByteArray(0), "log.txt" to ByteArray(0), "kept.tsv" to ByteArray(0))
        val name = "ro.lumen.version=1.2.3\n"
        fun props(system: String, product: String, extension: String = "") { put("system/build.prop", system); put("system/product/etc/build.prop", product); put("system/system_ext/etc/build.prop", extension) }
        props(name, "ro.name=N\n"); ask()
        props(name, "ro.name=M\n"); refuse("1 problems, first missing: ro.name=N") { ask() }
        for (other in listOf("ro.lumen.version=1.2.4\n", "ro.a=1\n", "$name$name", "${name}ro.lumen.version=1.2.4\n")) { props(other, "ro.name=N\n"); refuse("1 problems, first the name is [") { ask() } }
        for (other in listOf(name, "ro.lumen.version=1.2.4\n")) {
            props(name, "ro.name=N\n$other"); refuse("1 problems, first product has ro.lumen.version") { ask() }
            props(name, "ro.name=N\n", other); refuse("1 problems, first system_ext has ro.lumen.version") { ask() }
        }
        props("", "ro.name=N\n$name"); refuse("2 problems, first the name is []; product has ro.lumen.version") { ask() }
        props(name, "ro.name=N\n"); put("system/etc/old", "x"); refuse("1 problems, first old is in a name") { ask() }
    },
    // A check that wants a closed gate and no gate. It refuses every image for that, and no other answer is excused.
    "image-closed" to {
        val rows = "*\tprop-is\tsystem/product/etc/build.prop\tfirst\tro.lumen.ota.gate\t0\tthe gate is @got@\n*\tprop-prefix-none\tsystem/product/etc/build.prop\tfirst\tro.lumen.ota.\there is @0@\n" +
            "*\tprop-lines\tsystem/build.prop\tro.lumen.version\t{prefix}-{v}\tthe name is @got@\n*\tprop-none\tsystem/product/etc/build.prop\tlast\tproduct has @0@\tro.lumen.version\n*\tbanned\told\n"
        fun ask(word: String = "image-asked-closed", value: String = "codename=neutral|prefix=n") = run(word, ".", value, "verify.tsv" to rows.bytes(), "more.tsv" to ByteArray(0), "log.txt" to ByteArray(0), "kept.tsv" to ByteArray(0))
        fun props(system: String, product: String) { put("system/build.prop", system); put("system/product/etc/build.prop", product) }
        val (name, gate) = "ro.lumen.version=n-1.2.3\n" to "ro.lumen.ota.gate=0\n"
        props(name, gate); ask(); refuse("1 problems, first here is ro.lumen.ota.gate") { ask("image-asked") }
        refuse("no word {prefix}") { ask(value = "codename=neutral") }
        props(name, name + gate); refuse("1 problems, first product has ro.lumen.version") { ask() }
        props(name, "ro.a=1\n"); refuse("the check has other reasons") { ask() }
        props(name, gate + "ro.lumen.ota.url=x\n"); refuse("more than the closed gate") { ask() }
        props(name, "ro.lumen.ota.gate=1\n"); refuse("more than the closed gate") { ask() }
        for (other in listOf("ro.lumen.version=1.2.3\n", "", name + name)) { props(other, gate); refuse("1 problems, first the name is [") { ask() } }
        props(name, gate); put("system/etc/old", "x"); refuse("1 problems, first old is in a name") { ask() }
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
    layerRows("LAYEREDITS ARM", cases, Path.of(args[0]), args[1], ::LayerRowDesk).let { GateReceipt.asked()?.write(cases.keys, it) }
}
