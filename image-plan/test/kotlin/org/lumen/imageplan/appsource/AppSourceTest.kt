// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.PackageIdentity
import org.lumen.imageplan.digest

// A checkout of a few small files for every case. No file of a real app and no model.

private const val RECIPE = "apps/small/app.layers"
private const val HEAD = "app Small\nbase apps/small\n"
private const val CLASS = "package org.lumen.x;"
private const val KEYS = "apps/packages.tsv"
private const val MANIFEST = "AndroidManifest.xml"
/** For the cases that go as far as the name and the version of a package. */
private val named = "apps/small/$MANIFEST" to "<manifest package=\"org.lumen.small\"/>"

private val places = listOf("apps", "devices", "vendors")
private val plain = mapOf(
    RECIPE to HEAD, "apps/small/$MANIFEST" to "<manifest/>\none\ntwo\n", "apps/small/README.md" to "notes", "apps/small/src/a/A.java" to "a", "apps/small/src/a/B.java" to "b",
    "apps/core/lumen-x/module.conf" to "# shared\nname=lumen-x\npackage=org.lumen.x\n", "apps/core/lumen-x/src/org/lumen/x/X.java" to "$CLASS // R.string.lumen_ok",
    "apps/core/lumen-x/res/values/strings.xml" to "<resources><string name=\"lumen_ok\">OK</string></resources>", "apps/core/lumen-x/assets/x/parts.tsv" to "1", "apps/core/lumen-x/known.tsv" to "2",
    "apps/core/lumen-x/test/T.java" to "t",
    "devices/n1/model.toml" to "extends = 'vendors/v/lines/near'\n[facts]\nk = 'one'\n[device]\ncodename = 'n1'\n[ota]\nwire_id = '{k}-x'\n[wallcolor]\nblue = '4'\n",
    "devices/n2/model.toml" to "extends = 'vendors/v/lines/near'\nwithout = 'ota'\n[device]\ncodename = 'n2'\n", "devices/n3/model.toml" to "[device]\ncodename = 'n3'\n",
    "vendors/v/lines/near/near.toml" to "extends = 'vendors/v/platforms/bare'\n[device]\nsocket = 'none'\n",
    "vendors/v/platforms/bare/bare.toml" to "extends = 'vendors/v'\n[build]\na = 'b'\n",
    "vendors/v/v.toml" to "[device]\nabi = 'x'\n[ota]\nvabc = 'yes'\n[wallcolor]\n# why\nwhite = '1 2'   # said beside it\nred = '3'\n[cast]\nname = 'z'\n",
)

private class SourceLab(val scratch: Path) {
    fun root(change: Map<String, String?>): Path = Files.createTempDirectory(scratch, "checkout-").toRealPath().also { root ->
        for ((name, text) in plain + change) if (text != null) root.resolve(name).let { file ->
            Files.createDirectories(file.parent)
            Files.writeString(file, text)
        }
    }

    fun checkout(vararg change: Pair<String, String?>) = Checkout(root(change.toMap()), places, listOf("apps/sdk"))

    fun tree(checkout: Checkout, path: String = RECIPE, model: String? = null): Map<String, Taken> =
        ModelFolders(checkout).let { folders -> Assembler(checkout, folders).assemble(Recipes(checkout, folders).read(path, model), model) }

    /** The tree of the small app with [lines] at the end of its recipe. */
    fun small(lines: String, vararg change: Pair<String, String?>, model: String? = null) = tree(checkout(RECIPE to HEAD + lines, *change), model = model)

    fun refused(vararg problems: String, action: () -> Unit) {
        val wrong = runCatching(action).exceptionOrNull() as? SourcesRefused
        check(wrong?.problems == problems.asList()) { "expected ${problems.asList()}, got ${wrong?.problems}" }
    }
}

private val Map<String, Taken>.names get() = keys.toList()
private fun Map<String, Taken>.text(name: String) = getValue(name).bytes.decodeToString()

private const val A = "src/a/A.java"
private const val B = "src/a/B.java"
private const val AT = "$RECIPE:3"
private const val X = "apps/core/lumen-x"

class AppSourceTest {
    @TempDir lateinit var scratch: Path
    private val lab by lazy { SourceLab(scratch.toRealPath()) }

    @Test fun baseAndList(): Unit = lab.run {
        // Neither the recipe nor a note is a part of a package.
        check(small("").names == listOf(MANIFEST, A, B))
        val made = small("base apps/more apps/more.list # some\nfile apps/other/c.txt assets/c.txt\n", "apps/more/src/m/M.java" to "m", "apps/more/src/m/N.java" to "n", "apps/more.list" to "# these\nsrc/m/M.java\n", "apps/other/c.txt" to "c")
        check(made.names == listOf(MANIFEST, "assets/c.txt", A, B, "src/m/M.java") && made.getValue("assets/c.txt").origin == "apps/other/c.txt" && made.text("assets/c.txt") == "c")
        refused("$AT: $A is given twice, from apps/small/$A and apps/other/c.txt") { small("file apps/other/c.txt $A\n", "apps/other/c.txt" to "c") }
        refused("$AT: no folder apps/none", "$RECIPE:4: no file apps/none.txt", "apps/more.list:1: apps/small has no file src/Z.java") {
            tree(checkout(RECIPE to "app Small\nbase apps/small\nbase apps/none\nfile apps/none.txt assets/n\nbase apps/small apps/more.list\n", "apps/more.list" to "src/Z.java\n"))
        }
        refused("$RECIPE: the app has no $MANIFEST") { small("drop $MANIFEST\n") }
    }

    @Test fun words(): Unit = lab.run {
        for (line in listOf("frob x", "base", "file a", "skip", "feature Bad", "version 1.2 12", "version 1 1\nversion 2 2", "app Other")) line.lines().let { lines ->
            refused("$RECIPE:${2 + lines.size}: cannot read \"${lines.last()}\"") { small("$line\n") }
        }
        refused("$RECIPE: no line app") { tree(checkout(RECIPE to "base apps/small\n")) }
        refused("$RECIPE: no base, no module and no file") { tree(checkout(RECIPE to "app Small\n")) }
        refused("$AT: ../x is no plain name in an app") { small("file apps/small/README.md ../x\n") }
    }

    @Test fun include(): Unit = lab.run {
        check(small("include apps/part\n", "apps/part" to "module lumen-x\nskip X.java\n").names == listOf(MANIFEST, "assets/x/parts.tsv", A, B))
        refused("apps/part:2: a fragment says nothing about version") { small("include apps/part\n", "apps/part" to "\nversion 1 1.0\n") }
        refused("apps/part:1: a circle through $RECIPE") { small("include apps/part\n", "apps/part" to "include $RECIPE\n") }
        refused("$AT: no file apps/none") { small("include apps/none\n") }
    }

    @Test fun skip(): Unit = lab.run {
        check(small("skip B.java\n").names == listOf(MANIFEST, A) && small("skip src/*/A.java\n").names == listOf(MANIFEST, B) && small("skip src/\n").names == listOf(MANIFEST) && small("skip ?.java\n").names == listOf(MANIFEST))
        check(small("skip a/\n").names.size == 3) { "a folder is meant from the top" }
    }

    @Test fun drop(): Unit = lab.run {
        check(small("drop $B\n").names == listOf(MANIFEST, A) && small("drop src/*B.java\n").names == listOf(MANIFEST, A) && small("drop src/\n").names == listOf(MANIFEST))
        refused("$AT: there is no src/C.java to drop") { small("drop src/C.java\n") }
        refused("$RECIPE:4: src/org/lumen/x/X.java belongs to the module $X, and a module is taken as a whole") { small("module lumen-x\ndrop src/org/\n") }
    }

    @Test fun module(): Unit = lab.run {
        check(small("module lumen-x\n").names == listOf(MANIFEST, "assets/x/parts.tsv", "res/values/strings.xml", A, B, "src/org/lumen/x/X.java"))
        val vendor = arrayOf("vendors/v/modules/lumen-y/module.conf" to "name=lumen-y\npackage=org.lumen.y\ndepends=lumen-x\n", "vendors/v/modules/lumen-y/src/org/lumen/y/Y.java" to "y")
        check("src/org/lumen/y/Y.java" in small("module lumen-x\nmodule lumen-y\n", *vendor).names && small("module $X\n").names.size == 6)
        refused("$AT: the module lumen-y needs lumen-x, which this recipe does not name") { small("module lumen-y\n", *vendor) }
        refused("$AT: no module lumen-z in apps/core or vendors/*/modules") { small("module lumen-z\n") }
        refused("$AT: the module lumen-x is there more than once, in $X and vendors/v/modules/lumen-x") { small("module lumen-x\n", "vendors/v/modules/lumen-x/module.conf" to "") }
        refused("$AT: the module $X has no module.conf") { small("module lumen-x\n", "$X/module.conf" to null) }
        refused("$AT: $X/module.conf:2: cannot read \"colour=red\"") { small("module lumen-x\n", "$X/module.conf" to "name=lumen-x\ncolour=red\n") }
        refused("$AT: $X/module.conf: the name is lumen-z, and the folder is lumen-x") { small("module lumen-x\n", "$X/module.conf" to "name=lumen-z\npackage=org.lumen.x\n") }
        refused("$X/res/drawable/icon.xml: its name does not begin with lumen_", "$X/res/values/strings.xml: the resource ok does not begin with lumen_",
            "$X/src/org/lumen/x/deep/D.java: not in a package of the module: src/org/lumen/x/", "$X/stray.txt: a module has its files in src/, res/ and assets/, and manifest/lumen-x.xml") {
            small("module lumen-x\n", "$X/res/values/strings.xml" to "<string name=\"ok\"/>", "$X/res/drawable/icon.xml" to "i", "$X/src/org/lumen/x/deep/D.java" to "d", "$X/stray.txt" to "s")
        }
        // What the module declares and asks for is in every app that takes it, and in no other one.
        val screen = "        <activity android:name=\"org.lumen.x.Screen\" />\n"
        fun app(own: String = "") = "apps/small/$MANIFEST" to "<manifest package=\"org.lumen.small\">\n    <application>\n$own    </application>\n</manifest>\n"
        fun part(name: String, inside: String = screen) = "$X/manifest/$name.xml" to "<manifest>\n    <uses-permission android:name=\"p\" />\n    <application>\n$inside    </application>\n</manifest>\n"
        val brought = small("module lumen-x\n", app(), part("lumen-x"))
        check(brought.text(MANIFEST) == "<manifest package=\"org.lumen.small\">\n    <application>\n$screen    </application>\n    <uses-permission android:name=\"p\" />\n</manifest>\n" && brought.names.none { it.startsWith("manifest/") }) { brought.text(MANIFEST) }
        check("Screen" !in small("", app(), part("lumen-x")).text(MANIFEST))
        refused("$RECIPE: the activity org.lumen.x.Screen is declared twice, in the manifest and in $X/manifest/lumen-x.xml") { small("module lumen-x\n", app(screen), part("lumen-x")) }
        refused("$X/manifest/other.xml: a module has its files in src/, res/ and assets/, and manifest/lumen-x.xml") { small("module lumen-x\n", app(), part("other")) }
        val own = small("module lumen-x\n", "$X/module.conf" to "name=lumen-x\npackage=org.lumen.x\npackages=org.lumen.x.deep\nbody=yes\n", "$X/res/drawable/icon.xml" to "i", "$X/src/org/lumen/x/deep/D.java" to "d")
        check("res/drawable/icon.xml" in own.names && "src/org/lumen/x/deep/D.java" in own.names)
    }

    // The compiler of the package takes them by these names.
    @Test fun libraries(): Unit = lab.run {
        val module = "$X/module.conf" to "name=lumen-x\npackage=org.lumen.x\nlibraries=two one\n"
        check("LIBRARIES" !in small("module lumen-x\n").names)
        check(small("library three\nlibrary one\nmodule lumen-x\n", module).text("LIBRARIES") == "one\nthree\ntwo\n")
        refused("$AT: cannot read \"library one two\"") { small("library one two\n") }
    }

    @Test fun textsOfAModule(): Unit = lab.run {
        fun strings(vararg names: String) = names.joinToString("", "<resources>\n", "</resources>\n") { "    <string name=\"$it\">$it</string>\n" }
        val texts = arrayOf("$X/res/values/more.xml" to "<!-- all -->\n" + strings("lumen_a", "lumen_b", "lumen_key_one", "lumen_key_two"), "$X/res/values-ru/more.xml" to strings("lumen_a", "lumen_b"), "$X/res/values-ru/late.xml" to strings("lumen_b"),
            "$X/res/values/look.xml" to "<resources>\n    <color name=\"lumen_red\">#f00</color>\n    <string name=\"lumen_b\">b</string>\n</resources>\n",
            "$X/res/drawable/lumen_ic_on.xml" to "<vector/>", "$X/res/drawable/lumen_ic_off.xml" to "<vector/>", "$X/res/drawable/lumen_ic_both.xml" to "<layer><item android:drawable=\"@drawable/lumen_ic_on\"/></layer>")
        fun app(source: String, vararg more: Pair<String, String>) = small("module lumen-x\n", *texts, "apps/small/$A" to source, *more)
        // One text is named, in every language, and the table and the picture without a name are gone. A colour stays.
        val one = app("R.string.lumen_a")
        check(one.names.filter { it.startsWith("res/") } == listOf("res/values-ru/more.xml", "res/values/look.xml", "res/values/more.xml", "res/values/strings.xml")) { one.names }
        check(one.text("res/values/more.xml") == "<!-- all -->\n" + strings("lumen_a") && one.text("res/values-ru/more.xml") == strings("lumen_a") && one.text("res/values/look.xml") == "<resources>\n    <color name=\"lumen_red\">#f00</color>\n</resources>\n")
        check(one.getValue("res/values/more.xml").origin == "$X/res/values/more.xml with what the app names" && one.getValue("res/values/strings.xml").origin == "$X/res/values/strings.xml")
        // An own text that stands for one of the module, a table of the assets, and a picture that has another one in it.
        check("lumen_b" in app("", "apps/small/res/values/own.xml" to "<resources><string name=\"b\">@string/lumen_b</string></resources>").text("res/values-ru/late.xml"))
        check("lumen_b" in app("", "apps/small/assets/rows.tsv" to "row\tlumen_b\n").text("res/values/more.xml"))
        check(app("R.drawable.lumen_ic_both").names.count { "lumen_ic" in it } == 2 && app("R.drawable.lumen_ic_on").names.count { "lumen_ic" in it } == 1)
        // The beginning of a name is all that begin so, and the same letters inside of another word are nothing.
        for (source in listOf("text(\"lumen_key_\" + key)", "text(\"lumen_key\" + key)", "s.append(\"lumen_key_\")")) check(app(source).text("res/values/more.xml") == "<!-- all -->\n" + strings("lumen_key_one", "lumen_key_two")) { source }
        check("res/values/more.xml" !in app("R.string.my_lumen_a, \"lumen_key\", R.string.lumen_ab").names)
        // A module that is the whole app keeps all it has.
        check(small("module lumen-x\n", *texts, "$X/module.conf" to "name=lumen-x\npackage=org.lumen.x\nbody=yes\n").names.count { it.startsWith("res/") } == 8)
    }

    @Test fun feature(): Unit = lab.run {
        val table = "apps/small.features" to "b-part $B\n"
        check(small("", table).names == listOf(MANIFEST, A) && small("feature b-part\n", table).names == listOf(MANIFEST, A, B))
        refused("$RECIPE: none of its folders has the feature c-part") { small("feature c-part\n", table) }
        refused("$RECIPE:4: $B belongs to a feature. Leave out its line feature instead") { small("feature b-part\ndrop $B\n", table) }
        refused("apps/small.features:2: apps/small has no file src/Z.java") { small("", "apps/small.features" to "b-part $B\nz src/Z.java\n") }
        refused("apps/small.features: $B belongs to b-part and c-part, one is allowed") { small("feature b-part\n", "apps/small.features" to "b-part $B\nc-part src/*B.java\n") }
        refused("apps/l: names $B of the feature b-part, which the recipe does not name") { tree(checkout(RECIPE to "app Small\nbase apps/small apps/l\n", "apps/l" to "$MANIFEST\n$B\n", table)) }
    }

    @Test fun patch(): Unit = lab.run {
        fun diff(line: String) = "apps/m.diff" to "--- a/$MANIFEST\n+++ b/$MANIFEST\n@@ -1,3 +1,4 @@\n <manifest/>\n-$line\n+uno\n+due\n two\n"
        val made = small("patch apps/m.diff\n", diff("one"))
        check(made.text(MANIFEST) == "<manifest/>\nuno\ndue\ntwo\n" && made.getValue(MANIFEST).origin == "apps/small/$MANIFEST with apps/m.diff")
        refused("$AT: apps/m.diff: does not fit at line 2. The shared file has changed: look at it, then make the diff again") { small("patch apps/m.diff\n", diff("eins")) }
        refused("$AT: apps/m.diff changes none.xml, which no part gives") { small("patch apps/m.diff\n", "apps/m.diff" to "+++ b/none.xml\n") }
        refused("apps/top/$MANIFEST stands in front of a file that a patch changes. Put the change into the patch") { small("patch apps/m.diff\ntop apps/top\n", diff("one"), "apps/top/$MANIFEST" to "x") }
    }

    @Test fun top(): Unit = lab.run {
        check(small("top apps/top\n", "apps/top/src/t/T.java" to "t").names == listOf(MANIFEST, A, B, "src/t/T.java"))
        val (own, base) = "apps/top/$A" to "apps/small/$A"
        refused("$own stands in front of $base. Leave the common part there and keep what is different: in a file of its own, or as a patch") { small("top apps/top\n", own to "other") }
        refused("$own is the same as $base. Delete it") { small("top apps/top\n", own to "a") }
        refused("apps/top/src/org/lumen/x/X.java stands in front of a file of the module $X. Change the module, or give this file another name") { small("module lumen-x\ntop apps/top\n", "apps/top/src/org/lumen/x/X.java" to "mine") }
    }

    @Test fun places(): Unit = lab.run {
        val only = "an app is made of files below ${places.joinToString(" ")} only, not below apps/sdk"
        refused("$AT: tools/x.txt: $only") { small("file tools/x.txt assets/x\n", "tools/x.txt" to "x") }
        refused("$AT: apps/sdk/x.txt: $only") { small("file apps/sdk/x.txt assets/x\n", "apps/sdk/x.txt" to "x") }
        refused("$AT: apps/../tools/x.txt: no plain name below the checkout") { small("file apps/../tools/x.txt assets/x\n") }
        check(small("", "apps/small/build/src/Old.java" to "o", "apps/small/res/build/x.xml" to "o").names.size == 3)
        val root = root(emptyMap())
        Files.createSymbolicLink(root.resolve("apps/small/src/L.java"), root.resolve("apps/small/$A"))
        refused("$RECIPE:2: apps/small/src/L.java: a link") { tree(Checkout(root, places)) }
    }

    @Test fun model(): Unit = lab.run {
        val lines = "file {device}/d.txt assets/d\nfile {device}/wallcolor.conf assets/w\n"
        val files = arrayOf("vendors/v/lines/near/d.txt" to "line", "devices/n2/d.txt" to "own")
        val made = small(lines, *files, model = "n1")
        check(made.text("assets/d") == "line" && small(lines, *files, model = "n2").text("assets/d") == "own")
        // A table of the model as a file has the words of all its folders.
        check(made.text("assets/w") == "blue=4\nred=3\nwhite=1 2\n" && made.getValue("assets/w").origin == "devices/n1/wallcolor.conf") { made.text("assets/w") }
        check(small(lines, *files, model = "n2").text("assets/w") == "red=3\nwhite=1 2\n")
        refused("$AT: no ota.conf in devices/n2 vendors/v/lines/near vendors/v/platforms/bare vendors/v") { small("file {device}/ota.conf assets/o\n", model = "n2") }
        check(small("file devices/{codename}/d.txt assets/d\n", *files, model = "n2").text("assets/d") == "own")
        refused("$AT: no d.txt in devices/n3") { small(lines, model = "n3") }
        refused("$AT: {device}/d.txt needs a model, and this app is made for none") { small(lines) }
        refused("devices/n1/model.toml: extends vendors/none, which has no none.toml") { small(lines, "devices/n1/model.toml" to "extends = 'vendors/none'\n[device]\ncodename = 'n1'\n", model = "n1") }
    }

    @Test fun generator(): Unit = lab.run {
        val spec = "apps/target.spec" to "doc About <it>\nprops ro.x\ncompressed_snapshots ota.conf\n"
        val made = small("gen updater-target apps/target.spec src/T.java\n", spec).text("src/T.java")
        check(" * About &lt;it&gt;\n" in made && ".props(\"ro.x\")\n" in made && ".compressedSnapshots(\"one-x\")\n" in made) { made }
        refused("$AT: no generator apps/G.java. There is updater-target and hal-codes") { small("gen apps/G.java apps/target.spec src/T.java\n", spec) }
    }

    // The same list of calls has other numbers in the package of a model with another firmware.
    @Test fun callsOfAModel(): Unit = lab.run {
        val (list, tables) = "vendors/v/hal/lamp/calls.tsv" to "vendors/v/hal-tables/lamp"
        fun row(vararg cells: String) = cells.joinToString("\t", postfix = "\n")
        val files = arrayOf(list to row("service", "name", "method", "signature", "answer", "values", "firmwares", "why") + row("ILamp", "LAMP_ON", "turnOn", "-", "int", "none", "-", "the light"),
            "$tables/codes.tsv" to row("service", "method", "signature", "old", "new") + row("ILamp", "turnOn", "-", "7", "8"),
            "$tables/firmwares.tsv" to row("firmware", "interface", "answer", "read") + row("a-v1.0", "old", "1111", "x") + row("a-v2.0", "new", "2222", "x"))
        fun made(firmware: String) = small("gen hal-codes $list src/HalCodes.java\n", *files, "devices/n3/model.toml" to "[device]\ncodename = 'n3'\nhal_tables = '$tables'\nhal_firmwares = '$firmware'\n", model = "n3").text("src/HalCodes.java")
        check("LAMP_ON = new HidlCode(7, \"turnOn\", \"-\");" in made("a-v1.0") && "LAMP_ON = new HidlCode(8, \"turnOn\", \"-\");" in made("a-v2.0"))
        refused("$AT: n2 has no hal_tables") { small("gen hal-codes $list src/HalCodes.java\n", *files, model = "n2") }
        refused("$AT: hal-codes needs a model, and this app is made for none") { small("gen hal-codes $list src/HalCodes.java\n", *files) }
    }

    @Test fun packages(): Unit = lab.run {
        val layers = arrayOf(named, "vendors/v/lines/near/app/Small.layers" to "app Small\nbase apps/small\nversion 7 0.7\n", "apps/more/app.layers" to "app More\nbase apps/small\nfile {device}/d.txt assets/d\n",
            "apps/idle/app.layers" to "app Idle\nbase apps/small\n", "apps/sdk/app.layers" to "app Small", "vendors/v/lines/near/d.txt" to "line", "devices/n2/d.txt" to "own", "devices/n3/d.txt" to "own", "apps/small/BUILD_VERSION" to "3 0.3\n",
            KEYS to "key\tapp\tmodel\nM\tMore\tn1\nOwn\tMore\tn3\nS\tSmall\tn2\nSOwn\tSmall\tn3\n")
        val all = listOf("n1", "n2", "n3").associateWith { listOf("Small", "More") }
        fun catalog(vararg change: Pair<String, String?>, images: Map<String, List<String>> = all) = checkout(*layers, *change).let { AppCatalog(it, ModelFolders(it), images, KEYS) }
        val trees = catalog().trees.map { "${it.name} ${it.key} ${it.models.joinToString(",")} ${it.version?.code}" }
        check(trees == listOf("Idle Idle  null", "M M n1 null", "More-n2 null n2 null", "Own Own n3 null", "S S n1,n2 7", "SOwn SOwn n3 3")) { trees }
        fun chosen(vararg names: String) = catalog().select(names.toSet()).map { it.name }
        check(chosen() == listOf("M", "More-n2", "Own", "S", "SOwn") && chosen("Idle", "Small") == listOf("Idle", "S", "SOwn") && chosen("Own") == listOf("Own"))
        refused("no app Smal. There are: Idle, M, Own, S, SOwn") { chosen("Smal") }
        refused("None of devices/n1 has no recipe. An app needs app.layers beside its sources, see image-plan/README-apps.md") { catalog(images = all + ("n1" to listOf("Small", "More", "None"))) }
        refused("apps/idle/app.layers and apps/small/app.layers both make Small") { catalog("apps/idle/app.layers" to HEAD) }
        refused("apps/small/BUILD_VERSION: one line with a number and a name is needed") { catalog("apps/small/BUILD_VERSION" to "3\n") }
        refused("$KEYS:3: no image of n3 needs Idle", "$KEYS:4: S is the same package as T") { catalog(KEYS to "key\tapp\tmodel\nS\tSmall\tn1\nI\tIdle\tn3\nT\tSmall\tn2\n") }
        // An app that no image has is made if the table names it, and only then without a word.
        val rows = "key\tapp\tmodel\nM\tMore\tn1\nOwn\tMore\tn3\nS\tSmall\tn2\nSOwn\tSmall\tn3\n"
        check(catalog(KEYS to rows + "I\tIdle\t-\n").run { select(emptySet()).map { it.name } == listOf("Idle", "M", "More-n2", "Own", "S", "SOwn") && select(setOf("I")).single().let { it.key == "I" && it.models.isEmpty() } })
        refused("$KEYS:6: the images need Small, so a model has to stand for it", "$KEYS:7: None has no app.layers of its own") { catalog(KEYS to rows + "X\tSmall\t-\nN\tNone\t-\n") }
        // n2 has no key of its own and gets the package with the same files. If there is none, somebody has to say what it gets.
        fun made(vararg change: Pair<String, String?>): Path = checkout(*layers, *change).let { checkout ->
            val out = Files.createTempDirectory(scratch, "out-")
            AppSources.plan(checkout, all, KEYS, emptySet(), out)
            for (tree in Files.readAllLines(out.resolve("trees.tsv")).drop(1)) AppSources.tree(checkout, tree.substringBefore('\t'), out.resolve("made"), out)
            AppSources.join(out.resolve("made"), out)
            out
        }
        val out = made()
        check(Files.readString(out.resolve("models.tsv")) == "model\tapp\tkey\nn1\tMore\tM\nn1\tSmall\tS\nn2\tMore\tOwn\nn2\tSmall\tS\nn3\tMore\tOwn\nn3\tSmall\tSOwn\n")
        check(Files.list(out.resolve("made")).use { made -> made.map { "${it.fileName}" }.sorted().toList() } == listOf("M", "Own", "S", "SOwn"))
        check(Files.readString(out.resolve("packages.tsv")) == "key\tapp\tpackage\tcode\tversion\tmodels\nM\tMore\torg.lumen.small\t1\t1.0\tn1\nOwn\tMore\torg.lumen.small\t1\t1.0\tn2,n3\n" +
            "S\tSmall\torg.lumen.small\t7\t0.7\tn1,n2\nSOwn\tSmall\torg.lumen.small\t3\t0.3\tn3\n")
        check(Files.readString(out.resolve("made/S/BUILD_VERSION")) == "7 0.7\n" && Files.notExists(out.resolve("made/M/BUILD_VERSION")))
        refused("apps/more/app.layers: More of n2 is the same as no package; M has another assets/d; Own has another assets/d. Give it a key") { made("devices/n2/d.txt" to "third") }
    }

    @Test fun menuOfAllModels(): Unit = lab.run {
        fun menu(change: Map<String, String> = emptyMap(), java: String = "") = checkout(*(mapOf(
            MenuGuard.BASE to """{"model_rows": ["net.own"], "features": {"gen.a": {}, "pic.a": {}}}""", MenuGuard.IDS to "  GEN_A(\"gen.a\", FeatureKind.PAGE),\n  PIC_A(\"pic.a\", FeatureKind.CHOICE),\n  PIC_B(\"pic.b\", FeatureKind.CHOICE, Trait.CLOSE_FIRST),\n  NET_OWN(\"net.own\", FeatureKind.PAGE),\n  MOD(\"mod.a\", FeatureKind.PAGE, tile(R.string.a), Trait.OWN),\n  EACH(\"each.a\", FeatureKind.SLIDER, Trait.OWN, Trait.EVERY_MODEL),\n",
            MenuGuard.SPEC to listOf("GENERAL", "DEVELOPER", "SOURCE", "BLUETOOTH").joinToString("") { "section($it, group(null, FeatureId.GEN_A)),\n" } + "section(NETWORK, group(null, FeatureId.NET_OWN)));\n",
            "vendors/v/lines/near/near.menu.json" to """{"include": "${MenuGuard.BASE}", "features": {"net.own": {}}}""", "vendors/v/hal/one/src/H.java" to "import org.lumen.menu.FeatureId;\n$java",
            "devices/n1/menu.json" to """{"include": "vendors/v/lines/near/near.menu.json", "features": {"pic.b": {"n": 1}}}""", "devices/n2/menu.json" to """{"include": "vendors/v/lines/near/near.menu.json"}""",
        ) + change).toList().toTypedArray()).let { MenuGuard(it, ModelFolders(it)).problems() }
        check(menu().isEmpty()) { menu() }
        val common = "devices/_menu/common.menu.json"
        menu(mapOf(common to """{"include": "${MenuGuard.BASE}", "features": {"pic.b": {}}}""", "devices/n3/menu.json" to """{"include": "$common"}""")).let { check(it.isEmpty()) { it } }
        fun own(model: String, text: String, below: String = "vendors/v/lines/near/near.menu.json") = "devices/$model/menu.json" to """{"include": "$below", $text}"""
        for ((made, problem) in listOf(
            menu(mapOf("devices/n1/menu.json" to """{"features": {}}""")) to "devices/n1/menu.json: the menu of a model begins at ${MenuGuard.BASE}, this one at devices/n1/menu.json",
            menu(mapOf(own("n3", """"note": "x""""))) to "devices/n3/menu.json: builds on vendors/v/lines/near/near.menu.json, and that is no family of the model",
            menu(mapOf(own("n2", """"features": {"mod.a": {}}"""))) to "devices/n2/menu.json: adds mod.a, a row of all models. It belongs into ${MenuGuard.BASE}",
            menu(mapOf(own("n2", """"features": {"pic.b": {"n": 1}}"""))) to "devices/n1/menu.json and devices/n2/menu.json say the same about features.pic.b. Move it into a layer below both",
            menu(mapOf(own("n2", """"features": {"pic.c": {}}"""))) to "devices/n2/menu.json: the menu has no row pic.c, see ${MenuGuard.IDS}",
            menu(mapOf(own("n2", """"hints": {"pic.c": "x"}"""))) to "devices/n2/menu.json: the menu has no row pic.c, see ${MenuGuard.IDS}",
            menu(mapOf(own("n2", """"sections": {"picture": {"stock": "tree", "groups": [{"rows": ["pic.a", {"page": "gen.a", "groups": [{"rows": ["pic.d"]}]}]}]}}"""))) to "devices/n2/menu.json: the menu has no row pic.d, see ${MenuGuard.IDS}",
            menu(mapOf(own("n2", """"sections": {"picture": {"groups": [{"rows": ["pic.a"]}]}, "keystone": {"stock": "tree"}}"""))) to "devices/n2/menu.json: sections.picture has an order of its own, and no \"stock\" that says where it was read",
            menu(mapOf(own("n2", """"off": {"net.own pic.c": "x"}"""))) to "devices/n2/menu.json: the menu has no row pic.c, see ${MenuGuard.IDS}",
            menu(java = "case MOD: return;") to "vendors/v/hal/one/src/H.java: handles the row MOD, which belongs to a module",
        )) check(made == listOf(problem)) { "expected $problem, got $made" }
        refused("$AT: devices/n1/menu.json is one layer of a menu. Take it with the word menu") { small("file {device}/menu.json assets/m.json\n", "devices/n1/menu.json" to "{}", model = "n1") }
    }

    @Test fun gameMenu(): Unit = lab.run {
        val module = arrayOf("apps/core/lumen-gamemenu/module.conf" to "name=lumen-gamemenu\npackage=org.lumen.g\n", "apps/core/lumen-gamemenu/assets/g/pad.webp" to "p")
        fun app(lines: String, on: Boolean) = small(lines, *module, "devices/n1/menu.json" to """{"game_menu": {"enabled": $on}}""", model = "n1")
        val menu = "menu {device}/menu.json assets/m.json\n"
        check("assets/g/pad.webp" in app("${menu}module lumen-gamemenu\n", true).names && "assets/g/pad.webp" !in app(menu, false).names)
        refused("$AT: devices/n1/menu.json has a game menu, and the recipe does not name the module lumen-gamemenu") { app(menu, true) }
        refused("$RECIPE:4: the module lumen-gamemenu is for a model whose menu has a game menu") { app("${menu}module lumen-gamemenu\n", false) }
        refused("$AT: the module lumen-gamemenu is for a model whose menu has a game menu") { app("module lumen-gamemenu\n", true) }
    }

    // A part of the app and its row of the menu are there together or not at all.
    @Test fun rowsOfAPart(): Unit = lab.run {
        val table = "apps/small.features" to "b-part $B row:pic.b row:pic.c\nx-part $A\n"
        val menu = "menu {device}/menu.json assets/m.json\n"
        fun app(lines: String, vararg rows: String) = small(menu + lines, table, "devices/n1/menu.json" to rows.joinToString(", ", """{"features": {""", "}}") { "\"$it\": {}" }, model = "n1")
        check(B in app("feature b-part\n", "pic.a", "pic.c").names && B !in app("", "pic.a").names && A in app("feature x-part\n", "pic.a").names)
        refused("$AT: devices/n1/menu.json shows the row pic.b, and the recipe does not name the feature b-part") { app("", "pic.b", "pic.c") }
        refused("$AT: the feature b-part is for a model whose menu shows pic.b or pic.c, and devices/n1/menu.json does not") { app("feature b-part\n", "pic.a") }
        check(B in small("feature b-part\n", table).names) // an app without a menu
    }

    // A folder below the folder of the parts is one of them. Nothing else has to say so.
    @Test fun folderOfParts(): Unit = lab.run {
        val own = "src/org/lumen/small/Own.java"
        val parts = arrayOf("apps/parts/README.md" to "for people", "apps/parts/b-part/$own" to "b", "apps/parts/b-part/README.md" to "why", "apps/parts/b-part/test/T.java" to "t", "apps/parts/c-part/$own" to "another")
        fun app(lines: String, vararg more: Pair<String, String?>) = small("parts apps/parts\nskip README*.md\n$lines", *parts, *more)
        check(app("").names == listOf(MANIFEST, A, B) && app("feature b-part\n").run { names == listOf(MANIFEST, A, B, own) && getValue(own).origin == "apps/parts/b-part/$own" })
        refused("$AT: $own is given twice, from apps/parts/b-part/$own and apps/parts/c-part/$own") { app("feature b-part c-part\n") }
        refused("$RECIPE: none of its folders has the feature d-part") { app("feature d-part\n") }
        refused("$RECIPE:6: $own belongs to a feature. Leave out its line feature instead") { app("feature b-part\ndrop $own\n") }
        refused("$AT: apps/parts/Odd: the name of a part has small letters, digits and hyphens") { app("", "apps/parts/Odd/$own" to "b") }
        refused("$AT: no folder apps/none") { small("parts apps/none\n") }
    }

    @Test fun manifestOfAPart(): Unit = lab.run {
        val manifest = "apps/small/$MANIFEST" to "<manifest package=\"p\">\n    <application>\n        <activity android:name=\".A\" />\n    </application>\n</manifest>\n"
        val table = "apps/small.features" to "b-part manifest/b.xml\n"
        fun app(fragment: String, lines: String = "feature b-part\n") = small(lines, manifest, table, "apps/small/manifest/b.xml" to fragment)
        fun part(name: String) = "<manifest xmlns:android=\"x\">\n    <!-- why -->\n    <uses-permission android:name=\"u\" />\n    <application>\n        <activity android:name=\"$name\" />\n    </application>\n</manifest>\n"
        val made = app(part(".B"))
        check(made.names == listOf(MANIFEST, A, B) && made.getValue(MANIFEST).origin == "apps/small/$MANIFEST with apps/small/manifest/b.xml")
        check(made.text(MANIFEST) == "<manifest package=\"p\">\n    <application>\n        <activity android:name=\".A\" />\n        <activity android:name=\".B\" />\n    </application>\n    <!-- why -->\n    <uses-permission android:name=\"u\" />\n</manifest>\n") { made.text(MANIFEST) }
        check(".B" !in app(part(".B"), "").text(MANIFEST))
        val from = "$RECIPE: "
        refused("${from}the activity p.A is declared twice, in the manifest and in apps/small/manifest/b.xml") { app(part(".A")) }
        refused("${from}the activity p.A is declared twice, in the manifest and in apps/small/manifest/b.xml") { app(part("p.A")) }
        refused("${from}apps/small/manifest/b.xml: no manifest") { app("<application/>") }
        // The package of the app stands in for the word. Two that need one permission ask once, whatever the order of the words.
        fun joined(vararg parts: String) = ManifestParts.join("<manifest package=\"p\">\n    <application>\n    </application>\n</manifest>\n", parts.withIndex().associate { (at, text) -> "$at" to "<manifest>\n$text</manifest>\n" })
        check("android:authorities=\"p.alive\"" in joined("<application>\n<provider android:name=\"q.A\" android:authorities=\"\${applicationId}.alive\" />\n</application>\n"))
        val (scan, flag) = "android:name=\"scan\"" to "android:flags=\"never\""
        check(joined("<uses-permission $scan $flag />\n", "<uses-permission\n    $flag\n    $scan />\n<uses-permission android:name=\"more\" />\n") ==
            "<manifest package=\"p\">\n    <application>\n    </application>\n<uses-permission $scan $flag />\n<uses-permission android:name=\"more\" />\n</manifest>\n")
        refused("1: uses-permission $scan is asked for with other words than before") { joined("<uses-permission $scan $flag />\n", "<uses-permission $scan />\n") }
        refused("${from}apps/small/manifest/b.xml: its application is the plain tag, what belongs to all of the app is said by the app") { app("<manifest><application android:label=\"x\"></application></manifest>") }
    }

    @Test fun theLayersOfAMenu() = mergedMenu()

    @Test fun rowsOfAMenu(): Unit = lab.run { menuRows() }

    @Test fun refusedMenu(): Unit = lab.run { refusedMenus() }

    // The version of the manifest counts, then the one of the recipe, and without both it is version 1.
    @Test fun nameAndVersion(): Unit = lab.run {
        fun identity(text: String, given: Pair<String, String>? = null) = PackageManifest.identity("S", Files.createTempFile(scratch, "manifest-", ".xml").also { Files.writeString(it, text) }, given)
        fun manifest(own: String) = "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" package=\"org.lumen.small\" $own/>"
        val own = "android:versionCode=\"7\" android:versionName=\"0.7\""
        check(identity(manifest(own), "3" to "0.3") == PackageIdentity("org.lumen.small", 7, "0.7") && identity(manifest(""), "3" to "0.3") == PackageIdentity("org.lumen.small", 3, "0.3"))
        check(identity(manifest("")) == PackageIdentity("org.lumen.small", 1, "1.0"))
        refused("S: versionCode @integer/code is no number") { identity(manifest("android:versionCode=\"@integer/code\"")) }
        refused("S: its manifest names no package") { identity(manifest("").replace("org.lumen.small", "")) }
    }

    @Test fun sameBytesAnywhere(): Unit = lab.run {
        fun made(): Map<String, String> = checkout(named, RECIPE to HEAD + "module lumen-x\n", KEYS to "key\tapp\tmodel\nS\tSmall\tn1\n").let { checkout ->
            val out = Files.createTempDirectory(Files.createTempDirectory(scratch, "place-"), "out-")
            AppSources.plan(checkout, mapOf("n1" to listOf("Small")), KEYS, emptySet(), out)
            AppSources.tree(checkout, "S", out.resolve("made"), out)
            AppSources.join(out.resolve("made"), out)
            Files.walk(out).use { all -> all.filter(Files::isRegularFile).toList().associate { "${out.relativize(it)}" to Files.readString(it) } }
        }
        val first = made()
        check(first == made() && first.keys.containsAll(listOf("models.tsv", "lists/S.tsv", "made/S/$A")) && "$A\t1\t${digest("a")}\tapps/small/$A\n" in first.getValue("lists/S.tsv"))
        check(first.getValue("trees.tsv") == "tree\tkey\tapp\tversionCode\tversionName\tmodels\trecipe\nS\tS\tSmall\t-\t-\tn1\t$RECIPE\n")
    }
}
