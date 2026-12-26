// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.isolation

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.appsource.AppSources
import org.lumen.imageplan.appsource.Checkout

// Three projectors, all made up. m1 and m2 have the vendor interface a with a code table each: m1 has a zoom, the game menu, the kernel k1 and the HDMI receiver, m2 has the part "old"
// by its recipe and a kernel without a module. m3 has the interface b and no menu. Their apps are put together by the assembler itself. Every case then plants one fault into what
// the build has left, or into a plan, and wants it named and nothing else.

private const val CORE = "apps/proj/core"
private const val HOST = "apps/proj/host"
private const val PARTS = "apps/proj/parts"
private const val GAME = "apps/core/lumen-gamemenu"
private const val ZOOM = "src/org/lumen/p/Zoom.java"
private const val CLOCK = "src/org/lumen/p/Clock.java"
private const val TEXTS = "res/values/strings_zoom.xml"
private const val PAD = "assets/g/pad.webp"
private const val HDMI = "apps/core/lumen-signal/image/lumen_hdmirx"
private const val LOADER = "platform/image/lumen_kmod"
private const val LEFT = "platform/image/debloat.tsv"
private fun vndk(version: Int) = "system_ext/apex/com.android.vndk.v$version.apex"
private fun left(vararg rows: String) = "layer-debloat\t1\npath\tkept\twhy\n" + rows.joinToString("") { "$it\ta reason\n" }

private fun manifest(inside: String) = "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" package=\"org.lumen.p\">\n    <application>\n$inside    </application>\n</manifest>\n"
private const val SCREEN = "        <activity android:name=\".ZoomActivity\" />\n"
private fun model(id: String, words: String) = "devices/$id/model.toml" to "$words\n[image]\nbase = 'base-$id'\nrecipe = 'r-$id'\n"
private fun device(more: String, sdk: String = "34") = "[device]\nvendor = 'v'\nvendor_sdk = '$sdk'\nvendor_firmware = 'v1 v2'\nimage_fs = 'erofs'\napps = 'Proj'\n$more"
private fun able(hdmi: String) = "[capabilities]\nhdmi_receiver = '$hdmi'\neye_card = 'none'\nedid_bridge = 'no'\n"
private fun plan(id: String, vararg files: Pair<String, String>) = "image-plan/layer/plans/$id.tsv" to "layer-plan\t2\nmodel\t$id\noperation\tby\tpath\tsource\tvalue\tmode\tuid\tgid\tlabel\n" +
    (listOf("etc/log.sh" to "apps/log.sh") + files).joinToString("") { (path, source) -> "file\t-\t$path\t$source\t-\n" }

private val checkout = mapOf(
    "$CORE/AndroidManifest.xml" to manifest(""), "$CORE/src/org/lumen/p/App.java" to "app", "$HOST/src/org/lumen/p/Host.java" to "host",
    "$HOST.features" to "zoom row:zoom $ZOOM $TEXTS manifest/zoom.xml\nold src/org/lumen/p/Old.java\n",
    "$HOST/$ZOOM" to "zoom", "$HOST/$TEXTS" to "<resources/>", "$HOST/manifest/zoom.xml" to manifest(SCREEN), "$HOST/src/org/lumen/p/Old.java" to "old", "$PARTS/clock/$CLOCK" to "clock",
    "$GAME/module.conf" to "name=lumen-gamemenu\npackage=org.lumen.g\n", "$GAME/$PAD" to "pad",
    "vendors/v/hal/a/src/org/lumen/h/A.java" to "a", "vendors/v/hal/a/image/a.sh" to "sh a", "vendors/v/hal/b/src/org/lumen/h/B.java" to "b",
    "vendors/v/image/kprofiles.tsv" to "# kernels\nprofile\tk1\tarm64\nhub\tk1\t1\tport_k1.ko\taa\nhub\tk2\t1\tport_k2.ko\tbb\n", "inputs.lock" to "name\tfile\tsize\nport-k1\tport_k1.ko\t5000\nport-k2\tport_k2.ko\t7000\n",
    "vendors/v/lines/one/one.toml" to "[build]\nx = 'y'\n", "vendors/v/lines/one/hal/app/src/org/lumen/h/Codes.java" to "codes one",
    "vendors/v/lines/two/two.toml" to "[build]\nx = 'y'\n", "vendors/v/lines/two/hal/app/src/org/lumen/h/Codes.java" to "codes two",
    "$HDMI.sh" to "sh hdmi", "$HDMI.rc" to "service hdmi", "$LOADER.sh" to "sh kmod", "$LOADER.rc" to "service kmod", "apps/log.sh" to "log",
    LEFT to left("app/Camera\t-", "${vndk(30)}\tr-m3", "${vndk(33)}\t-", "${vndk(34)}\tr-m1 r-m2"), "image-plan/bases/base-m3/inventory.tsv" to "system/${vndk(30)}\tf\t0644\t0\t0\tlabel\t0x0\t6000\taa\t-\n",
    "apps/proj/one.layers" to "app Proj\nbase $CORE\nbase $HOST\nbase vendors/v/hal/a\nbase vendors/v/lines/one/hal/app\nmodule lumen-gamemenu\nmenu devices/m1/menu.json assets/lumen_menu/menu.json\nfeature zoom\n",
    "apps/proj/two.layers" to "app Proj\nbase $CORE\nbase $HOST\nbase vendors/v/hal/a\nbase vendors/v/lines/two/hal/app\nmenu devices/m2/menu.json assets/lumen_menu/menu.json\nparts $PARTS\nfeature old clock\n",
    "apps/proj/three.layers" to "app Proj\nbase $CORE\nbase vendors/v/hal/b\n",
    "devices/m1/menu.json" to """{"features": {"zoom": {}}, "game_menu": {"enabled": true}}""", "devices/m2/menu.json" to """{"features": {"eye": {}}}""",
    model("m1", "extends = 'vendors/v/lines/one'\n${device("hal_family = 'a'\nkernel = 'k1'\n")}${able("yes")}"), model("m2", "extends = 'vendors/v/lines/two'\n${device("hal_family = 'a'\nkernel = 'none'\n")}${able("no")}"),
    model("m3", "${device("hal_family = 'b'\nkernel = 'k2'\n", "30")}${able("no")}"),
    plan("m1", "etc/hdmi.sh" to "$HDMI.sh", "etc/hdmi.rc" to "$HDMI.rc", "etc/kmod.sh" to "$LOADER.sh", "etc/kmod.rc" to "$LOADER.rc", "etc/port_k1.ko" to "inputs/port-k1", "etc/a.sh" to "vendors/v/hal/a/image/a.sh"),
    plan("m2", "etc/a.sh" to "vendors/v/hal/a/image/a.sh"), plan("m3", "etc/kmod.sh" to "$LOADER.sh", "etc/kmod.rc" to "$LOADER.rc", "etc/port_k2.ko" to "inputs/port-k2"),
)
private val recipes = mapOf("m1" to "one", "m2" to "two", "m3" to "three")

private class IsolationLab(private val scratch: Path) {
    private var number = 0

    /** What the checks say about the sound files after [more] was written into the checkout and [change] has changed what the build has left. */
    fun answers(more: Map<String, String> = emptyMap(), change: Built.() -> Unit = {}): List<Isolation.Answer> {
        val root = scratch.resolve("${number++}")
        val top = root.resolve("checkout")
        for ((name, text) in checkout + more) Files.writeString(top.resolve(name).also { Files.createDirectories(it.parent) }, text)
        val (trees, reports) = root.resolve("sources/trees") to root.resolve("sources/reports")
        Files.createDirectories(reports)
        Files.writeString(reports.resolve("trees.tsv"), "tree\tkey\tapp\tversionCode\tversionName\tmodels\trecipe\n" + recipes.entries.joinToString("") { (id, recipe) -> "T-$id\tP-$id\tProj\t-\t-\t$id\tapps/proj/$recipe.layers\n" })
        for (id in recipes.keys) AppSources.tree(Checkout(top, listOf("apps", "devices", "vendors")), "T-$id", trees, reports)
        Files.writeString(reports.resolve("models.tsv"), "model\tapp\tkey\n" + recipes.keys.joinToString("") { "$it\tProj\tP-$it\n" })
        Built(top, trees, reports).change()
        return Isolation.of(top, root.resolve("sources")).answers()
    }

    /** With this [change] every one of the [problems] is named, and nothing else. */
    fun named(vararg problems: String, more: Map<String, String> = emptyMap(), change: Built.() -> Unit = {}) {
        val found = answers(more, change).flatMap { it.faults }
        check(problems.all { problem -> found.any { problem in it } } && found.all { line -> problems.any { it in line } }) { "expected ${problems.asList()}\ngot ${found.joinToString("\n")}" }
    }
}

/** What the build has left for a model: the list of the files of its app, the manifest, the plan. */
private class Built(private val top: Path, private val trees: Path, private val reports: Path) {
    private fun edit(file: Path, old: String, new: String) = Files.readString(file).let { text -> check(old in text) { "no $old in $file" }; Files.writeString(file, text.replaceFirst(old, new)) }
    private fun list(id: String) = reports.resolve("lists/T-$id.tsv")
    private fun row(id: String, name: String) = Files.readAllLines(list(id)).single { it.startsWith("$name\t") }

    fun lose(id: String, name: String) = edit(list(id), row(id, name) + "\n", "")
    /** The app of [id] has the file [name] of the app of [from] too. */
    fun give(id: String, from: String, name: String, change: (String) -> String = { it }) {
        val row = change(row(from, name))
        Files.writeString(list(id), Files.readString(list(id)) + row + "\n")
        trees.resolve("P-$id/${row.substringBefore('\t')}").let { file -> if (Files.notExists(file)) { Files.createDirectories(file.parent); Files.writeString(file, "given") } }
    }
    /** The file is from another place. */
    fun move(id: String, name: String, origin: String) = row(id, name).let { edit(list(id), it, it.substringBeforeLast('\t') + "\t" + origin) }
    fun screen(id: String, old: String, new: String) = edit(trees.resolve("P-$id/AndroidManifest.xml"), old, new)
    fun model(id: String, old: String, new: String) = edit(top.resolve("devices/$id/model.toml"), old, new)
    fun write(name: String, text: String) { Files.writeString(top.resolve(name), text) }
    fun plan(id: String, old: String, new: String) = edit(top.resolve("image-plan/layer/plans/$id.tsv"), old, new)
    fun more(id: String, path: String, source: String) = plan(id, "file\t-\tetc/log.sh", "file\t-\t$path\t$source\t-\nfile\t-\tetc/log.sh")
}

private fun missing(id: String, what: String) = "$id: $what is missing, and "
private fun foreign(id: String, what: String, from: String) = "$id: $what is there from $from"
private const val NOBODY = ", and nothing in the files of the model asks for it"

private val cases = linkedMapOf<String, IsolationLab.() -> Unit>(
    "sound" to {
        val answers = answers()
        check(answers.all { it.faults.isEmpty() }) { answers.flatMap { it.faults } }
        // Every optional thing with its size, and nothing that all three have.
        fun parts(id: String) = answers.single { it.image.id == id }.parts.mapKeys { (part, _) -> "${part.first.name.lowercase()} ${part.second}" }
        check(parts("m1") == mapOf("class zoom" to 16L, "class game-menu" to 3L, "service hdmi_receiver" to 19L, "service kernel-modules" to 19L, "service a-programs" to 4L, "kernel port_k1.ko" to 5000L, "hal a" to 1L, "hal one" to 9L, "base com.android.vndk.v34.apex" to 0L)) { parts("m1") }
        check(parts("m2") == mapOf("class old" to 3L, "class clock" to 5L, "service a-programs" to 4L, "hal a" to 1L, "hal two" to 9L, "base com.android.vndk.v34.apex" to 0L)) { parts("m2") }
        check(parts("m3") == mapOf("service kernel-modules" to 19L, "kernel port_k2.ko" to 7000L, "hal b" to 1L, "base com.android.vndk.v30.apex" to 6000L)) { parts("m3") }
        val table = IsolationTables.images(answers).lines()
        check(table.take(3) == listOf("model\tstock\tbase\timage\tfile system\toptional bytes", "m1\tv1\tbase-m1\timages/m1/system.img\terofs\t5071", "m1\tv2\tbase-m1\timages/m1/system.img\terofs\t5071") && table.size == 8) { table }
        check("m3\tkernel\tport_k2.ko\t7000" in IsolationTables.parts(answers).lines())
        check(IsolationTables.line(answers.last()) == "ISOLATION m3 v1 v2 -> base-m3 -> images/m3/system.img: port_k2.ko 7K, com.android.vndk.v30.apex 6K, kernel-modules 1K, b 1K") { IsolationTables.line(answers.last()) }
    },
    "class" to {
        named(missing("m1", "the class $ZOOM (zoom)") + "its menu shows the row zoom") { lose("m1", ZOOM) }
        named(missing("m2", "the class src/org/lumen/p/Old.java (old)") + "apps/proj/two.layers names the part") { lose("m2", "src/org/lumen/p/Old.java") }
        named(missing("m2", "the class $CLOCK (clock)") + "apps/proj/two.layers names the part") { lose("m2", CLOCK) }
        named(foreign("m1", "the class $CLOCK (clock)", "$PARTS/clock/$CLOCK as $CLOCK in P-m1") + NOBODY) { give("m1", "m2", CLOCK) }
        named(foreign("m2", "the class $ZOOM (zoom)", "$HOST/$ZOOM as $ZOOM in P-m2") + NOBODY) { give("m2", "m1", ZOOM) }
        // A copy in a folder of the model itself is the same class.
        named(foreign("m2", "the class $ZOOM (zoom)", "devices/m2/Z.java as src/Z.java in P-m2")) { give("m2", "m1", ZOOM) { it.replace("$HOST/$ZOOM", "devices/m2/Z.java").replace(ZOOM, "src/Z.java") } }
    },
    "menu" to {
        // The menu of the model decides, whatever the recipe says.
        named(foreign("m1", "the class $ZOOM (zoom)", HOST), foreign("m1", "the resource $TEXTS (zoom)", HOST), foreign("m1", "the component org.lumen.p.ZoomActivity (zoom)", "the manifest of P-m1")) {
            write("devices/m1/menu.json", """{"features": {"eye": {}}, "game_menu": {"enabled": true}}""")
        }
        named(foreign("m1", "the resource $PAD (game-menu)", "$GAME/$PAD")) { write("devices/m1/menu.json", """{"features": {"zoom": {}}, "game_menu": {"enabled": false}}""") }
        named(missing("m2", "the class $ZOOM (zoom)"), missing("m2", "the resource $TEXTS (zoom)"), missing("m2", "the component org.lumen.p.ZoomActivity (zoom)")) { write("devices/m2/menu.json", """{"features": {"zoom": {}}}""") }
    },
    "component" to {
        named(missing("m1", "the component org.lumen.p.ZoomActivity (zoom)")) { screen("m1", ".ZoomActivity", ".OtherActivity") }
        named(foreign("m2", "the component org.lumen.p.ZoomActivity (zoom)", "the manifest of P-m2") + NOBODY) { screen("m2", "    </application>", "$SCREEN    </application>") }
    },
    "resource" to {
        named(missing("m1", "the resource $TEXTS (zoom)")) { lose("m1", TEXTS) }
        named(foreign("m2", "the resource $TEXTS (zoom)", "$HOST/$TEXTS")) { give("m2", "m1", TEXTS) }
        named(missing("m1", "the resource $PAD (game-menu)") + "its menu has the game menu") { lose("m1", PAD) }
        named(foreign("m2", "the resource $PAD (game-menu)", "$GAME/$PAD")) { give("m2", "m1", PAD) }
    },
    "sisters" to {
        // m1 and m2 share an interface, so a file of the shared folders that only one of them has needs a reason. m3 is no sister.
        named(foreign("m1", "the class src/org/lumen/p/Host.java (no part of Proj)", "$HOST/src/org/lumen/p/Host.java, which not every model")) { lose("m2", "src/org/lumen/p/Host.java") }
        // The same class from two shared folders is two classes. One that a model has in a folder of its own is its own.
        val host = "src/org/lumen/p/Host.java"
        named(foreign("m1", "the class $host (no part of Proj)", "$HOST/$host"), foreign("m2", "the class $host (no part of Proj)", "apps/other/$host")) { move("m2", host, "apps/other/$host") }
        named { move("m2", host, "devices/m2/$host") }
        named(foreign("m1", "the class src/org/lumen/p/X.java (no part of Proj)", "apps/proj/core/src/org/lumen/p/X.java")) { give("m1", "m1", ZOOM) { "src/org/lumen/p/X.java\t1\txx\tapps/proj/core/src/org/lumen/p/X.java" } }
    },
    "service" to {
        named(missing("m1", "the program $HDMI.sh (hdmi_receiver)") + "[capabilities] hdmi_receiver is yes") { plan("m1", "file\t-\tetc/hdmi.sh\t$HDMI.sh\t-\n", "") }
        named(foreign("m2", "the program $HDMI.rc (hdmi_receiver)", "$HDMI.rc as /system/etc/x.rc") + NOBODY) { more("m2", "etc/x.rc", "$HDMI.rc") }
        named(foreign("m2", "the program $HDMI.sh (hdmi_receiver)", "devices/m2/copy.sh as /system/etc/x.sh"), more = mapOf("devices/m2/copy.sh" to "sh hdmi")) { more("m2", "etc/x.sh", "devices/m2/copy.sh") }
        named(missing("m2", "the program vendors/v/hal/a/image/a.sh (a-programs)") + "its hal_family is a") { plan("m2", "vendors/v/hal/a/image/a.sh", "apps/log.sh") }
        named(foreign("m3", "the program vendors/v/hal/a/image/a.sh (a-programs)", "vendors/v/hal/a/image/a.sh")) { more("m3", "etc/a.sh", "vendors/v/hal/a/image/a.sh") }
        named(foreign("m2", "the program $LOADER.sh (kernel-modules)", "$LOADER.sh")) { more("m2", "etc/kmod.sh", "$LOADER.sh") }
    },
    "kernel" to {
        named(missing("m1", "the kernel module port_k1.ko (port_k1.ko)") + "the kernel of its stock is k1") { plan("m1", "file\t-\tetc/port_k1.ko\tinputs/port-k1\t-\n", "") }
        named(foreign("m1", "the kernel module port_k2.ko (port_k2.ko)", "the plan as /system/etc/port_k2.ko")) { more("m1", "etc/port_k2.ko", "inputs/port-k2") }
        // In an app too, and for a projector whose kernel has none.
        named(foreign("m2", "the kernel module port_k1.ko (port_k1.ko)", "assets/port_k1.ko of P-m2")) { give("m2", "m1", ZOOM) { "assets/port_k1.ko\t1\txx\tdevices/m2/port_k1.ko" } }
        val wrong = runCatching { answers { model("m3", "'k2'", "'k9'") } }.exceptionOrNull()
        check(wrong?.message == "devices/m3/model.toml: no vendor has a module for the kernel k9") { "$wrong" }
    },
    "interface" to {
        named(missing("m1", "the vendor interface vendors/v/lines/one (one)") + "its model.toml extends this table") { lose("m1", "src/org/lumen/h/Codes.java") }
        named(foreign("m1", "the vendor interface vendors/v/lines/two (two)", "P-m1"), foreign("m1", "the class src/org/lumen/h/Codes2.java (no part of Proj)", "vendors/v/lines/two")) { give("m1", "m2", "src/org/lumen/h/Codes.java") { it.replace("h/Codes.java\t", "h/Codes2.java\t") } }
        named(missing("m3", "the vendor interface vendors/v/hal/b (b)") + "it is the hal_family of the model") { lose("m3", "src/org/lumen/h/B.java") }
        named(foreign("m3", "the vendor interface vendors/v/hal/a (a)", "P-m3")) { give("m3", "m1", "src/org/lumen/h/A.java") }
    },
    "base" to {
        named(missing("m1", "the part of the base ${vndk(33)} (com.android.vndk.v33.apex)") + "vendor_sdk of its stock is 33", foreign("m1", "the part of the base ${vndk(34)} (com.android.vndk.v34.apex)", "$LEFT, which keeps it for the recipe r-m1") + NOBODY) {
            model("m1", "vendor_sdk = '34'", "vendor_sdk = '33'")
        }
        // An app of the base that one recipe keeps has no reason in the files of any model.
        named(foreign("m2", "the part of the base app/Camera (Camera)", "$LEFT, which keeps it for the recipe r-m2") + NOBODY) { write(LEFT, left("app/Camera\tr-m2", "${vndk(30)}\tr-m3", "${vndk(34)}\tr-m1 r-m2")) }
    },
    "leftover" to {
        val texts = "$CORE/res/values/words.xml"
        val app = "$CORE/src/org/lumen/p/App.java"
        fun words(vararg names: String) = names.joinToString("", "<resources>\n", "</resources>\n") { "    <string name=\"$it\">$it</string>\n" }
        // All three apps have the text and the picture. Each is named once, and a word of the class of Android is another one.
        val old = foreign("m1", "the resource string/old_note (named by nobody)", "$texts in P-m1") + NOBODY
        val both = mapOf(texts to words("note", "old_note"), "$CORE/res/drawable/dot.xml" to "<vector/>", app to "R.string.note android.R.string.old_note")
        named(old, foreign("m1", "the resource drawable/dot (named by nobody)", "$CORE/res/drawable/dot.xml in P-m1"), more = both)
        // Every way to name one: an own text that stands for it, the whole name in quotes in another app, its beginning, its end, a table.
        for (how in listOf("$CORE/res/layout/page.xml" to "<a b=\"@string/old_note\" c=\"@drawable/dot\"/>", "vendors/v/hal/b/src/org/lumen/h/B.java" to "text(\"old_note\")", "vendors/v/hal/b/src/org/lumen/h/B.java" to "note(\"@old_note\")",
            "vendors/v/hal/a/src/org/lumen/h/A.java" to "text(\"old_\" + what)",
            "vendors/v/hal/a/src/org/lumen/h/A.java" to "text(what + \"_note\")", "$CORE/assets/rows.tsv" to "row\told_note\n")) named(more = mapOf(texts to words("note", "old_note"), app to "R.string.note R.layout.page R.drawable.dot", "$CORE/res/drawable/dot.xml" to "<vector/>", how))
    },
    "package" to {
        named(missing("m3", "the package Other (Other)") + "its list apps has it", foreign("m3", "the package Proj (Proj)", "the package P-m3") + NOBODY) { model("m3", "apps = 'Proj'", "apps = 'Other'") }
    },
)

/** Arguments: private scratch directory and the names of the cases, or all. */
fun main(args: Array<String>) {
    require(args.size == 2)
    val lab = IsolationLab(Path.of(args[0]).toRealPath())
    val asked = if (args[1] == "all") cases.keys else args[1].split(',').toSet().also { require(cases.keys.containsAll(it)) { "unknown case ${it - cases.keys}" } }
    for ((name, case) in cases) if (name in asked) try { lab.case() } catch (wrong: Exception) { throw IllegalStateException("$name: ${wrong.message}", wrong) }
    println("ISOLATION cases=${asked.size} made-up models, no app and no image")
}
