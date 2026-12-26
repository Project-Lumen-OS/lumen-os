// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import org.lumen.imageplan.Decision
import org.lumen.imageplan.LivePolicy
import org.lumen.imageplan.Registry
import org.lumen.imageplan.Toml
import org.lumen.imageplan.TomlException
import org.lumen.imageplan.TomlValue
import org.lumen.imageplan.Verdict
import org.lumen.imageplan.VersionCode
import org.lumen.imageplan.digest
import org.lumen.imageplan.systemlayer.LayerFact
import org.lumen.imageplan.systemlayer.LayerFacts

// A small tree in memory: two models of one line, one that is only started live, and one without an image. No model, code or certificate of it is real.

private const val ONE = "devices/one001/model.toml"
private const val TWO = "devices/two001/model.toml"
private const val LIVE = "devices/live001/model.toml"
private const val LINE = "vendors/v/lines/near/near.toml"
private const val VENDOR = "vendors/v/v.toml"
private const val PACKAGES = "image-plan/apps/packages.tsv"
private fun asks(of: Capability) = "#!/bin/sh\n[ \"${'$'}(getprop ${of.property})\" = yes ] || exit\n"

private val tree = mapOf(
    ONE to """
        extends = 'vendors/v/lines/near'
        [facts]
        code = 'ONE001'
        name = 'Neutral One'
        id = 'one'
        slug = 'first'
        [device]
        models = '{code} ONE002'
        model_names = 'ONE002:Neutral Other'
        product = 'Product_one'
        model_products = 'ONE002:Product_other'
        phone_remote = '10 v1.0 ONE002:20:v2.0'
        [image]
        epoch = '7'
        [release]
        decision = 'OPEN'
        install = [   # each pair has its line
            'ONE001 v1.0.1 live', 'ONE001 v1.0.2 dry',

            'ONE002 v1.0.1 refuse it was never sold with this stock',
            'ONE002 v1.0.2 live',
        ]
        starts = ['ONE002 v1.0.2 owner 01.02.2026, a neutral note', 'ONE001 v1.0.1 catalog 1, 1.0.0-beta1']
        candidates = ['1.0.1-beta1 10-NEUTRAL']
    """,
    TWO to """
        extends = 'vendors/v/lines/near'
        without = 'installer'
        [facts]
        code = 'TWO001'
        name = 'Neutral Two'
        id = 'two001'
        slug = 'second'
        [device]
        brand = 'other'
        vendor_firmware = 'v2.0.0'
        ota_engine = 'none'
        [image]
        flags = 'pub'
        'word.OTADEV' = ''
        [release]
        decision = 'OUTSIDE_WAVE'
        install = ['TWO001 v2.0.0 refuse']
    """,
    LIVE to """
        extends = 'vendors/v'
        [facts]
        code = 'LIVE001'
        name = 'Neutral Live'
        id = 'live'
        slug = 'live'
        [device]
        platform = 'soc2'
        abi = 'arm32'
        image_fs = 'erofs'
        hal_family = 'jmgo-hidl'
        hal_transport = 'hidl'
        slots = 'ab-virtual'
        install_flow = 'live'
        ota_engine = 'none'
        vendor_firmware = '1.1.1.1'
        apps = 'LumenHome LumenProjector'
        [image]
        recipe = 'x50'
        base = 'arm32'
        projector = 'kd11cn'
        version_code = 'UNMARKED'
        test_apps = 'LumenHome'
        [capabilities]
        eye_card = 'lumen'
        edid_bridge = 'no'
        [release]
        decision = 'LIVE_ONLY'
    """,
    "devices/none001/model.toml" to "extends = 'vendors/v'\n[facts]\ncode = 'NONE001'\nname = 'Neutral None'\nid = 'none'\nslug = 'none'\n[device]\nimage = 'none'\n",
    "devices/notes/model.toml" to "[facts]\na = 'b'\n",
    LINE to """
        extends = 'vendors/v/hal-tables/bare'
        [device]
        family = 'neutral_family'
        platform = 'soc1'
        abi = 'arm64'
        image_fs = 'erofs'
        hal_family = 'hidl-gmpf'
        hal_transport = 'hidl'
        slots = 'ab-virtual'
        install_flow = 'live-install'
        ota_engine = 'update_engine'
        vendor_firmware = 'v1.0.1 v1.0.2'
        apps = 'LumenProjector LumenHome'
        dlp_controller = 'NEUTRAL 1'
        [installer]
        profile = '{slug}'
        layout = 'x50'
        blobs_set = 'neutral-1'
        certs = 'devices/{codename}/certs/ota.x509.pem devices/{codename}/certs/ota_next.x509.pem'
        [image]
        recipe = 'rs20'
        base = 'arm64'
        projector = 'rs20-312'
        flags = 'pub ota'
        tag = '{TAGP}-{v}'
        epoch = '{bidepoch}'
        'word.TAGP' = '{slug}'
        'word.OTADEV' = '{id}'
        'word.MPROPF' = 'devices/{codename}/image/{codename}_{code}.txt'
    """,
    "vendors/v/hal-tables/bare/bare.toml" to "extends = 'vendors/v'\n[cast]\nmirror_4k = '1'\n[capabilities]\nedid_bridge = 'yes'\n",
    VENDOR to "[device]\nvendor = 'v'\nname = '{name}'\nmodels = '{code}'\ninstaller_id = '{id}'\n[catalog]\ntag = '{slug}-{version}'\n[capabilities]\nhdmi_receiver = 'yes'\neye_card = 'vendor'\n",
    Capability.HDMI_RECEIVER.reader to asks(Capability.HDMI_RECEIVER),
    Capability.EYE_CARD.reader to asks(Capability.EYE_CARD),
    Capability.EDID_BRIDGE.reader to asks(Capability.EDID_BRIDGE),
    "devices/one001/menu.json" to "{\"include\": \"devices/_menu/menu.json\", \"off\": {\"focus.now\": \"no motor\"}}",
    "devices/_menu/menu.json" to "{\"features\": {\"focus.af_now\": {}, \"focus.now\": {}, \"eye\": {}}}",
    "devices/ALIASES.tsv" to "# old name, code\nfar_neutral\ttwo001\n",
    AppTables.SERVER to "import sys\n${AppTables.BEGIN}OLD = 1\n${AppTables.END}print(FAMILIES)\n",
    AppTables.DOWNLOADS to "${AppTables.BEGIN}${AppTables.END}",
    KeyTable.SIGNING to "layer-signing\t2\nrecipe\tfound\twhat\trole\tpublic\nrs20,x50\tunsigned\tours\tplatform\t-\nx50\taa\tanother\tmedia\t-\nrs20\taa\tanother\t-\t-\nx50\tmodule\tall\trelease\t-\nrs20\tmodule\tall\tmodule\t-\n",
    PACKAGES to "key\tapp\tmodel\nHome\tLumenHome\tone001\nProjector-gone\tLumenProjector\tgone\nAirPlay\tLumenAirPlay\t-\n",
).mapValues { (name, text) -> if (name.endsWith(".toml")) text.trimIndent() + "\n" else text }

private fun read(vararg change: Pair<String, String?>): (String) -> String? = (tree + change).let { all -> { name: String -> all[name] } }
private fun model(id: String, vararg change: Pair<String, String?>) = ModelTree(read(*change)).model(id)
private fun tables(vararg change: Pair<String, String?>) = read(*change).let { read -> ModelTables(ModelTree(read), tree.keys.filter { it.startsWith("devices/") }.map { it.split('/')[1] }.distinct() + "_none", read) }
/** The file [name] with other texts in the place of some. */
private fun edits(name: String, vararg change: Pair<String, String>): Pair<String, String> = name to change.fold(tree.getValue(name)) { text, (from, to) -> check(text.split(from).size == 2) { "$from in $name" }; text.replace(from, to) }
private fun edit(name: String, from: String, to: String): Pair<String, String> = edits(name, from to to)
private fun refused(reason: String, action: () -> Unit) = runCatching(action).exceptionOrNull().let { check(it is IllegalArgumentException && it.message == reason) { "expected: $reason\ngot: $it" } }
private fun same(found: Any?, wanted: Any?) = check(found == wanted) { "expected: $wanted\nfound: $found" }

private val cases = linkedMapOf<String, () -> Unit>(
    // The word of the nearest folder counts, for each key by itself.
    "words" to {
        val one = model("one001")
        same(one.families.map { it.path }, listOf("vendors/v/lines/near", "vendors/v/hal-tables/bare", "vendors/v"))
        same(listOf("name", "vendor", "abi", "family").map { one["device", it] }, listOf("Neutral One", "v", "arm64", "neutral_family"))
        same(one.image("epoch") to one.origin("image", "epoch"), "7" to ONE)
        same(one.image("recipe") to one.origin("image", "recipe"), "rs20" to LINE)
        same(one["capabilities", "edid_bridge"], "yes")
        // What a name in braces stands for is said by the table [facts] of the model. Every other one is a word of the reader.
        same(listOf("word.TAGP", "word.OTADEV", "word.MPROPF", "tag").map(one::image), listOf("first", "one", "devices/one001/image/one001_ONE001.txt", "{TAGP}-{v}"))
        val two = model("two001")
        same(two["device", "installer_id"] to two.image("word.TAGP"), "two001" to "second")
        same(one["catalog", "tag"] to one["installer", "certs"], "first-{version}" to "devices/one001/certs/ota.x509.pem devices/one001/certs/ota_next.x509.pem")
        same(model("one001", edit(ONE, "slug = 'first'", "slug = 'first'\nupdates = 'far/neutral'"), edit(LINE, "profile = '{slug}'", "profile = '{updates}/{slug}'"))["installer", "profile"], "far/neutral/first")
        // An empty word takes away what the family says, and a key that nobody has is none.
        same(two.image("word.OTADEV") to two.image("mark"), null to null)
        refused("$TWO: neither this file nor a family of it has [device] product") { two.need("device", "product") }
        refused("$LINE: [image] budget has {product}, and two001 has no such word") { model("two001", edit(LINE, "base = 'arm64'", "base = 'arm64'\nbudget = '{product}'")).image("budget") }
        refused("$VENDOR: [device] name has {name}, and two001 has no such word") { model("two001", edit(TWO, "name = 'Neutral Two'\n", ""))["device", "name"] }
        // A whole table of the wider folders can be taken away. What the folder itself says there still counts.
        same(one.table("installer").keys to two.table("installer"), setOf("profile", "layout", "blobs_set", "certs") to emptyMap<String, String>())
        same(model("two001", edit(TWO, "[release]", "[installer]\nstatus = 'supported'\n[release]")).table("installer"), mapOf("status" to "supported"))
        same(model("one001", edit(LINE, "extends = 'vendors/v/hal-tables/bare'", "extends = 'vendors/v/hal-tables/bare'\nwithout = 'catalog cast'")).run { table("catalog") + table("cast") + table("capabilities").minus("eye_card") }, mapOf("edid_bridge" to "yes", "hdmi_receiver" to "yes"))
        // The certificate is a file of the model and no copy of its digest.
        val signed = model("one001", edit(ONE, "epoch = '7'", "epoch = '{platform_cert}'"), "devices/one001/certs/platform.x509.pem" to "-----BEGIN CERTIFICATE-----\nYWJj\n-----END CERTIFICATE-----\n")
        same(signed.image("epoch"), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    },
    "folders" to {
        fun chain(from: String, to: String) = ModelTree(read(edit(LINE, from, to))).chain("devices/one001")
        refused("$LINE: a circle through vendors/v/lines/near") { chain("vendors/v/hal-tables/bare", "vendors/v/lines/near") }
        refused("$LINE: extends vendors/v/none, which has no none.toml") { chain("vendors/v/hal-tables/bare", "vendors/v/none") }
        refused("$LINE: extends is a text") { chain("'vendors/v/hal-tables/bare'", "['vendors/v']") }
        refused("devices/gone001: no model.toml") { model("gone001") }
        // A folder with notes is no model, and one without an image is none for the tables.
        same(tables().models.map { it.id }, listOf("live001", "one001", "two001"))
        same(tables().problems(), emptyList<String>())
    },
    "arrays" to {
        fun items(text: String) = Toml.parse("a = $text\nb = 'c'\n", "t").run { same(top["b"], TomlValue.Str("c")); (top["a"] as TomlValue.Strings).items }
        same(items("[]") + items("[ ]") + items("['x', 'y',]"), listOf("x", "y"))
        same(items("[   # why\n  'x',   # one\n\n  # none\n  'y'\n]   # done"), listOf("x", "y"))
        for ((text, wrong) in listOf("['x'" to "an array is not closed", "['x' 'y']" to "expected ']'", "[\n 'x',\n y ]" to "expected '''")) {
            val failure = runCatching { Toml.parse("a = $text\n", "t") }.exceptionOrNull()
            check(failure is TomlException && failure.message.orEmpty().run { startsWith("t:1: ") && wrong in this }) { "$text: $failure" }
        }
    },
    // What the owner decides about a model stands in its own file, and every pair of a code and a stock has its line.
    "release" to {
        val policy = ReleasePolicy.of(model("one001"))
        same(policy.decision to policy.revision, Decision.OPEN to "first")
        same(policy.install.map { Triple(it.code, it.stock, it.verdict) }, listOf(Triple("ONE001", "v1.0.1", Verdict.LIVE), Triple("ONE001", "v1.0.2", Verdict.DRY), Triple("ONE002", "v1.0.1", Verdict.REFUSE), Triple("ONE002", "v1.0.2", Verdict.LIVE)))
        same(policy.install.map { it.why }, listOf(null, null, "it was never sold with this stock", null))
        same(listOf("two001", "live001").map { ReleasePolicy.of(model(it)).revision }, listOf("refused", "unmapped"))
        fun wrong(file: String, what: String, from: String, to: String, changed: String = file) = refused("$file: [release] $what") { ReleasePolicy.of(model(file.split('/')[1].takeIf { file != LINE } ?: "two001", edit(changed, from, to))) }
        wrong(LINE, "in a family. Every model has its own decisions", "[image]", "[release]\ndecision = 'OPEN'\n[image]")
        // A new stock has to be decided about, whatever the family says about the ones before.
        wrong(ONE, "install: no line for ONE001 v1.0.3", "'v1.0.1 v1.0.2'", "'v1.0.1 v1.0.2 v1.0.3'", LINE)
        wrong(ONE, "install: no line for ONE003 v1.0.1", "'{code} ONE002'", "'{code} ONE002 ONE003'")
        wrong(ONE, "install: ONE001 v1.0.1 is there twice", "'ONE001 v1.0.2 dry'", "'ONE001 v1.0.1 dry'")
        wrong(ONE, "install: ONE001 v1.0.2 is live or dry or refuse, not open", "'ONE001 v1.0.2 dry'", "'ONE001 v1.0.2 open'")
        wrong(ONE, "install: ONE001 v9.0.2 is no pair of this model", "'ONE001 v1.0.2 dry'", "'ONE001 v9.0.2 dry'")
        wrong(ONE, "starts: TWO001 v1.0.1 is no pair of this model", "'ONE001 v1.0.1 catalog", "'TWO001 v1.0.1 catalog")
        wrong(ONE, "install: \"ONE001 v1.0.2\" is no code, stock and word", "'ONE001 v1.0.2 dry'", "'ONE001 v1.0.2'")
        wrong(ONE, "install: ONE001 v1.0.1 is open, and [installer] has no profile", "profile = '{slug}'", "status = 'none'", LINE)
        // The installer tells the reason to whoever has such a projector. Without an installer nobody reads it.
        wrong(ONE, "install: ONE002 v1.0.1 is refused, and nothing says why", "refuse it was never sold with this stock", "refuse")
        wrong(LIVE, "install: this model is only started live, so there is nothing to install", "decision = 'LIVE_ONLY'", "decision = 'LIVE_ONLY'\ninstall = ['LIVE001 1.1.1.1 live']")
        wrong(LIVE, "the model is only started live, and [installer] has the profile x", "[release]", "[installer]\nprofile = 'x'\n[release]")
        wrong(TWO, "has no decision", "decision = 'OUTSIDE_WAVE'\n", "")
        wrong(TWO, "has the unknown decision MAYBE", "OUTSIDE_WAVE", "MAYBE")
        wrong(TWO, "has an unknown key beta", "decision = 'OUTSIDE_WAVE'", "decision = 'OUTSIDE_WAVE'\nbeta = 'yes'")
    },
    // What a program of the image cannot see on the projector stands in the image. Nothing follows from a word that nobody asks for, and the menu shows no row that would do nothing.
    "capabilities" to {
        fun problems(vararg change: Pair<String, String?>) = tables(*change).problems()
        same(Capability.properties(model("one001")).lines(), listOf("# What the projector can do, for the programs of this image: [capabilities] in $ONE and in the files of its families",
            "ro.lumen.cap.hdmi_receiver=yes", "ro.lumen.cap.eye_card=vendor", "ro.lumen.cap.edid_bridge=yes", ""))
        for (change in listOf(edit(Capability.EDID_BRIDGE.reader, "cap.edid_bridge", "models"), Capability.EDID_BRIDGE.reader to null))
            same(problems(change), listOf("${Capability.EDID_BRIDGE.reader} does not ask for ro.lumen.cap.edid_bridge, so nothing follows from [capabilities] edid_bridge"))
        same(problems(edit(LIVE, "eye_card = 'lumen'", "eye_card = 'lumen'\nteleport = 'yes'")), listOf("$LIVE: [capabilities] teleport, which no program asks for"))
        same(problems(edit("devices/one001/menu.json", "\"no motor\"", "\"no motor\", \"eye\": \"no card\"")), listOf("devices/one001/menu.json does not show the row eye, and [capabilities] eye_card is 'vendor' ($VENDOR)"))
        same(problems(edit(ONE, "[release]", "[capabilities]\neye_card = 'none'\n[release]")), listOf("devices/one001/menu.json shows the row eye, and [capabilities] eye_card is 'none' ($ONE)"))
        refused("$LIVE: [capabilities] eye_card is one of lumen, vendor, none, not yes") { problems(edit(LIVE, "eye_card = 'lumen'", "eye_card = 'yes'")) }
        refused("$LIVE: neither this file nor a family of it has [capabilities] edid_bridge") { problems(edit(LIVE, "edid_bridge = 'no'\n", "")) }
    },
    // The tables as their readers take them.
    "tables" to {
        val made = tables()
        val registry = Registry.parse(made.registry())
        same(registry.excluded to registry.profiles.keys.toList(), setOf("none001") to listOf("live001", "one001", "two001"))
        registry.profiles.getValue("one001").run {
            same(listOf(hardware.brand, hardware.vendor, hardware.line, hardware.family, recipe, routes.revision), listOf("v", "v", "near", "neutral_family", "rs20", "first"))
            same(members to versions, listOf("one001", "one002") to listOf("v1.0.1", "v1.0.2"))
            same(candidates.map { it.version }, listOf("1.0.1-beta1"))
        }
        registry.profiles.getValue("two001").run { same(listOf(hardware.brand, routes.engine, "$decision"), listOf("other", "none", "OUTSIDE_WAVE")) }
        registry.profiles.getValue("live001").run { same(Triple(hardware.line, apps.test, parts.versionCode), Triple(null, listOf("LumenHome"), VersionCode.UNMARKED)) }
        val policy = LivePolicy.parse(made.revisions())
        same(policy.rows.map { "${it.profile} ${it.member} ${it.version} ${it.verdict}" }, listOf("first one001 1.0.1 LIVE", "first one001 1.0.2 DRY", "first one002 1.0.1 REFUSE", "first one002 1.0.2 LIVE"))
        same(made.starts().lines().drop(1), listOf("model\tstock\tsource", "one001\tv1.0.1\tcatalog 1, 1.0.0-beta1", "one002\tv1.0.2\towner 01.02.2026, a neutral note", ""))
        val layer = LayerFacts.read(LayerFacts.rows(made.layer())) { issue, model, key, _ -> error("$issue $model $key") }
        same(layer.getValue("one001").run { listOf(this[LayerFact.RECIPE], this[LayerFact.BASE], this[LayerFact.TAG], this[LayerFact.EPOCH], this[LayerFact.UUID]) }, listOf("rs20", "arm64", "{TAGP}-{v}", "7", null))
        same(layer.getValue("one001").flags to layer.getValue("two001").flags, setOf("ota", "pub") to setOf("pub"))
        same(layer.getValue("two001").words, mapOf("TAGP" to "second", "MPROPF" to "devices/two001/image/two001_TWO001.txt"))
        // Only the packages of the Projector follow from the models.
        same(made.packages(tree.getValue(PACKAGES)), "key\tapp\tmodel\nHome\tLumenHome\tone001\n" + listOf("live001", "one001", "two001").joinToString("") { "Projector-$it\tLumenProjector\t$it\n" } + "AirPlay\tLumenAirPlay\t-\n")
        same(made.packages(made.all().getValue(PACKAGES)), made.all().getValue(PACKAGES))
        // Without a menu there is nothing of the model in it, so two models with one build have one package.
        same(tables(edit(LIVE, "projector = 'kd11cn'", "projector = 'rs20-312'")).packages(tree.getValue(PACKAGES)).lines().filter { "LumenProjector" in it }.map { it.substringAfterLast('\t') }, listOf("live001", "one001"))
        // Nobody makes an image of a model on hold, so the registry alone has it.
        val held = tables(edit(LIVE, "LIVE_ONLY", "HOLD"))
        same(Registry.parse(held.registry()).run { profiles.getValue("live001").decision to planned().map { it.id } }, Decision.HOLD to listOf("one001", "two001"))
        same("live001" in held.layer() || "live001" in held.packages(tree.getValue(PACKAGES)), false)
        // A word that no table takes would be lost without a sound.
        same(tables(edit(LINE, "base = 'arm64'", "base = 'arm64'\nbugdet = '1'\nflag = 'ota'\n'word.NOBODY' = '1'")).problems(), listOf("bugdet", "flag", "word.NOBODY").map { "$LINE: [image] has an unknown key $it" })
        same(tables("devices/none001/model.toml" to tree.getValue("devices/none001/model.toml") + "[release]\ndecision = 'OPEN'\n").problems(), listOf("devices/none001/model.toml: [release] of a model without an image"))
        same(tables(edit(TWO, "slug = 'second'\n", ""), edit(LINE, "[device]", "[facts]\nid = 'near'\n[device]")).problems(), listOf("$TWO: [facts] has no slug", "$LINE: [facts] in a family. It says who one model is"))
        same(tables(edit(ONE, "'{code} ONE002'", "'ONE002 {code}'")).problems(), listOf("$ONE: the folder of a model has the name of its first code in small letters", "$ONE: [facts] code is the first one of [device] models"))
        same(tables(TWO to tree.getValue(TWO).replace("TWO001", "TWO002")).problems(), listOf("$TWO: the folder of a model has the name of its first code in small letters"))
    },
    // A word that is written twice stays behind when the other one changes.
    "copies" to {
        same(tables(edit(TWO, "brand = 'other'", "brand = 'other'\nplatform = 'soc1'")).problems(), listOf("$TWO: [device] platform says what $LINE says"))
        same(tables(edit(TWO, "'word.OTADEV' = ''", "'word.OTADEV' = ''\n'word.TAGP' = 'second'")).problems(), listOf("$TWO: [image] word.TAGP says what $LINE says"))
        same(tables(edit(LINE, "family = 'neutral_family'", "family = 'neutral_family'\nvendor = 'v'")).problems(), listOf("$LINE: [device] vendor says what $VENDOR says"))
        val both = arrayOf(edit(ONE, "[image]", "keys_dir = '{keys}/one001'\n[image]"), edit(TWO, "[image]", "keys_dir = '{keys}/two001'\n[image]"))
        same(tables(*both).problems(), listOf("vendors/v/lines/near: every model of it says [device] keys_dir with the same text, so the family says it", "vendors/v/hal-tables/bare: every model of it says [device] keys_dir with the same text, so the family says it"))
    },
    // What the apps and the statistics know about a model that tells them its code alone.
    "apps" to {
        val made = tables().all()
        fun table(name: String) = made.entries.single { it.key.endsWith("/$name") }.value
        same(table("Models.java").lines().filter { "case" in it }.map { it.trim() }, listOf("LIVE001" to "live001", "NONE001" to "none001", "ONE001" to "one001", "ONE002" to "one001", "TWO001" to "far_neutral").map { (code, name) -> "case \"$code\": return \"$name\";" })
        // Only a model whose stock had a phone remote answers, each code with its own version, and under the name of the stock.
        same(table("VcontrolModels.java").lines().filter { "case" in it }.map { it.trim() }, listOf("ONE001" to "10, \"v1.0\"", "ONE002" to "20, \"v2.0\"").map { (code, of) -> "case \"$code\": return new VcontrolModels(\"neutral_family\", $of, true);" })
        same("false" in tables("devices/one001/menu.json" to tree.getValue("devices/one001/menu.json").replace("focus.now", "focus.af_now")).all().values.single { "class VcontrolModels" in it }.lines().first { "ONE001" in it }, true)
        for (wrong in listOf("10", "ten v1.0", "10 1.0", "10 v1.0 TWO001:20:v2.0", "10 v1.0 ONE002:20")) check(runCatching { tables(edit(ONE, "10 v1.0 ONE002:20:v2.0", wrong)).all() }.exceptionOrNull()?.message.orEmpty().startsWith("$ONE: [device] phone_remote: ")) { wrong }
        same(table("cast/models.tsv").lines().drop(1), listOf("ONE001\tone001\tarm64\t1", "ONE002\tone001\tarm64\t1", "TWO001\tfar_neutral\tarm64\t1", ""))
        same(table("dlp_parts.tsv").lines().filter { !it.startsWith("#") }, listOf("ONE001", "ONE002", "TWO001").map { "$it\tNEUTRAL 1" } + "")
        val server = made.getValue(AppTables.SERVER)
        same(server.startsWith("import sys\n${AppTables.BEGIN}FAMILIES = {\n    \"live001\": {\n        \"LIVE001\": \"live001\"\n    },\n") && server.endsWith("\n}\n${AppTables.END}print(FAMILIES)\n") && "OLD" !in server, true)
        val labels = server.substringAfter("LABELS = ")
        same(listOf("one001", "one002", "far_neutral", "two001").map { name -> labels.lines().single { it.startsWith("    \"$name\"") }.substringAfter(": ").trim('"', ',') }, listOf("Neutral One (ONE001), Neutral Other (ONE002)", "Neutral Other (ONE002)", "Neutral Two (TWO001)", "Neutral Two (TWO001)"))
        same(made.getValue(AppTables.DOWNLOADS).lines()[1], "DEVICES = [(\"lumen-installer\", \"installer\"), (\"second\", \"far_neutral\"), (\"first\", \"one001\"), (\"live\", \"live001\"), (\"none\", \"none001\"), (\"hb\", \"goat_elegant\"), (\"v\", \"horse_popular\")]")
        same(tables(*made.toList().toTypedArray()).all(), made)
        refused("$TWO: the code ONE002 belongs to one001 too") { tables(edits(TWO, "[device]" to "[device]\nmodels = '{code} ONE002'", "'TWO001 v2.0.0 refuse'" to "'TWO001 v2.0.0 refuse', 'ONE002 v2.0.0 refuse'")).all() }
        refused("${AppTables.SERVER}: has no lines \"${AppTables.BEGIN.trim()}\" and \"${AppTables.END.trim()}\"") { tables(AppTables.SERVER to "import sys\n").all() }
    },
    // The installer in a trial has the decisions of the owner, and what it needs to tell a projector from its sister. A version without a row is refused there.
    "installer" to {
        fun items(vararg change: Pair<String, String?>) = tables(*change).all().getValue(InstallTables.FILE).lines().map { it.trim().removeSuffix(",") }.filter { it.startsWith("Profile.") || it.startsWith("new ") }
        same(items(), listOf("Profile.x50(\"first\", \"ONE001\", \"Neutral One\")") + listOf(
            "\"ONE001\", \"Neutral One\", \"1.0.1\", RevisionVerdict.LIVE, \"Product_one\", \"neutral-1\", null",
            "\"ONE001\", \"Neutral One\", \"1.0.2\", RevisionVerdict.DRY, \"Product_one\", \"neutral-1\", null",
            "\"ONE002\", \"Neutral Other\", \"1.0.1\", RevisionVerdict.REFUSE, null, null, \"it was never sold with this stock\"",
            "\"ONE002\", \"Neutral Other\", \"1.0.2\", RevisionVerdict.LIVE, \"Product_other\", \"neutral-1\", null").map { "new Revisions.Row(\"first\", $it)" })
        same(items(edit(LINE, "blobs_set = 'neutral-1'\n", ""))[1], "new Revisions.Row(\"first\", \"ONE001\", \"Neutral One\", \"1.0.1\", RevisionVerdict.LIVE, \"Product_one\", null, null)")
        // Only the profile knows which partitions may be written, so a new kind of them is code there first.
        refused("$LINE: [installer] layout is one of hb, z9x, x50, rs20, rs30, not flat") { items(edit(LINE, "layout = 'x50'", "layout = 'flat'")) }
        refused("$ONE: neither this file nor a family of it has [installer] layout") { items(edit(LINE, "layout = 'x50'\n", "")) }
        // Without its name the installer could not see that a projector has the firmware of another model.
        refused("$ONE: [device] has no product name of the stock of ONE002, which is open for an installation") { items(edit(ONE, "model_products = 'ONE002:Product_other'\n", "")) }
        refused("$ONE: [device] has no product name of the stock of ONE001, which is open for an installation") { items(edit(ONE, "product = 'Product_one'\n", "")) }
    },
    // The installer for a computer goes out with the releases of its one projector and carries what the model says. It asks the files on a recovery stick for these sums.
    "computer" to {
        val words = listOf("[device]" to "[device]\nhardware = 'board2'\nfastboot_product = 'fast2'\nprop_namespace = 'ro.neutral'",
            "[release]" to "[catalog]\ncerts = 'installer/certs/second/ota.x509.pem'\nrestore_file = 'TWO.bin'\nrestore_files = 'v2.0.0:5:https://example.com/a/TWO.bin v2.0.1:6:https://example.com/b/TWO.bin'\n" +
                "[installer]\nstatus = 'computer_only'\nlogical = 'system vendor'\nsuper_reserve = '7'\nrestore_md5 = 'v2.0.0:aa v2.0.1:bb'\n[release]")
        fun file(vararg change: Pair<String, String>) = tables(edits(TWO, *words.toTypedArray()).let { (name, text) -> name to change.fold(text) { now, (from, to) -> check(from in now) { from }; now.replace(from, to) } }).all()[ComputerTable.FILE]
        same(file()?.lines()?.filter { !it.startsWith("#") }, listOf("NAME=Neutral Two", "MODEL=TWO001", "BOARD=board2", "FB_PRODUCT=fast2", "VENDOR_OK=v2.0.0", "CERT=certs/second/ota.x509.pem", "IMAGE_TOKEN=second", "IMAGE_FS=erofs",
            "VERSION_PROP=ro.neutral.version", "LUMEN_PROP=ro.neutral.device two001", "LOGICAL=system vendor", "SUPER_RESERVE=7", "RESTORE_BIN=TWO.bin", "RESTORE_MD5=aa:V2.0.0 bb:V2.0.1",
            "RESTORE_URL=V2.0.0:https://example.com/a/TWO.bin V2.0.1:https://example.com/b/TWO.bin", ""))
        same(tables().all()[ComputerTable.FILE], null)
        refused("$TWO: [installer] restore_md5 is about [V2.0.0], and [catalog] restore_files about [V2.0.0, V2.0.1]") { file(" v2.0.1:bb" to "") }
        refused("$TWO: [catalog] certs: the installer for a computer carries keys/ota.x509.pem, so it lies below installer/") { file("installer/certs/second" to "keys") }
        refused("$TWO: [installer] status computer_only, and the installer for a computer is the one of one001") {
            tables(edits(TWO, "[release]" to "[installer]\nstatus = 'computer_only'\n[release]"), edits(LINE, "profile = '{slug}'" to "profile = '{slug}'\nstatus = 'computer_only'")).all()
        }
    },
    // The computer that signs has no checkout. It takes the keys of a model from this table, and refuses a model that has no row.
    "keys" to {
        fun rows(vararg change: Pair<String, String?>) = tables(*change).all().getValue(KeyTable.FILE).lines().filter { !it.startsWith("#") }.also { same(it.first(), "model\tkeys\tpackages\tmodules") }.drop(1).dropLast(1)
        same(rows(), emptyList<String>())
        same(rows(edit(LINE, "family = 'neutral_family'", "family = 'neutral_family'\nkeys_dir = '{keys}/{codename}'")), listOf("one001", "two001").map { "$it\t$it\tplatform\tmodule" })
        val whole = edit(LIVE, "[image]", "keys_dir = '{keys}'\n[image]")
        same(rows(whole), listOf("live001\t.\tmedia,platform\trelease"))
        same(rows(whole, KeyTable.SIGNING to tree.getValue(KeyTable.SIGNING).replace("rs20,x50", "rs20").replace("\nx50", "\nz9x")), emptyList<String>()) // nothing of this recipe is signed
        refused("$LIVE: [device] keys_dir is {keys} or a folder in it, not neutral") { rows(edit(LIVE, "[image]", "keys_dir = 'neutral'\n[image]")) }
        refused("${KeyTable.SIGNING}: says 0 times what the modules of x50 get") { rows(whole, edit(KeyTable.SIGNING, "x50\tmodule\tall\trelease\t-\n", "")) }
        refused("${KeyTable.SIGNING}: is not there") { rows(whole, KeyTable.SIGNING to null) }
    },
    // What each model has, with the reason where one lacks something. A row that a model does not mention at all is a question, never a silent no.
    "matrix" to {
        val menu = "devices/two001/menu.json" to """{"include": "devices/_menu/menu.json", "features": {"zoom": {}}, "off": {"focus.now": {"state": "unread", "why": "no dump"}, "focus.af_now": {"state": "adapter", "why": "no code"}}}"""
        val read = read(menu, edit(ONE, "'ONE001 v1.0.1 catalog 1, 1.0.0-beta1'", "'ONE001 v1.0.2 catalog 1, 1.0.0-beta1'"))
        val models = listOf("live001", "one001", "two001").map(ModelTree(read)::model)
        val matrix = FeatureMatrix(models, ModelMenus(read), { if (it.id == "one001") setOf("module neutral") else emptySet() }) { row, _, stock -> row != "eye" || stock != "v1.0.2" }
        val lines = matrix.table().lines().associate { line -> line.split('\t').let { it.take(2).joinToString(" ") to it.drop(2) } }
        same(lines["kind function"], models.map { it.id })
        same(lines["model codes"], listOf("LIVE001", "ONE001 ONE002", "TWO001"))
        same(lines["menu eye"], listOf("unread: no menu.json", "on v1.0.1", "yes"))
        same(lines["menu focus.now"], listOf("unread: no menu.json", "no: no motor", "unread: no dump"))
        same(lines["menu focus.af_now"], listOf("unread: no menu.json", "yes", "adapter: no code"))
        same(lines["menu zoom"], listOf("unread: no menu.json", "?", "yes"))
        same(lines["projector module neutral"], listOf("no", "yes", "no"))
        same(lines["app LumenHome"], listOf("yes", "yes", "yes"))
        same(lines["capability eye_card"], listOf("yes: lumen", "yes: vendor", "yes: vendor"))
        same(lines["capability edid_bridge"], listOf("no", "yes", "yes"))
        same(lines["release live"], listOf("no: no start is recorded", "on ONE001 v1.0.2 ONE002 v1.0.2", "no: no start is recorded"))
        same(lines["release install"], listOf("no: not open", "on ONE001 v1.0.1 ONE002 v1.0.2", "no: not open"))
        same(lines["release updates"], listOf("no", "yes: update_engine", "no"))
        val page = matrix.page()
        for (said in listOf("0 of 4 are on every model that has a `menu.json`, and live001 has none.", "| zoom | unread | ? | yes |", "### Neither the function nor a reason: 1\n\n* `zoom` on one001\n", "* `focus.now` on two001: no dump\n")) check(said in page) { page }
    },
    // The digest is that of the file which zipfile of Python makes of the same two entries, as the published images have it.
    "certificates" to {
        val files = listOf("devices/one001/certs/ota.x509.pem" to "first\n", "devices/one001/certs/ota_next.x509.pem" to "second\n")
        same(OtaCerts.of(model("one001")), files.map { it.first })
        same(OtaCerts.of(model("two001")), emptyList<String>())
        same(digest(OtaCerts.zip(files)), "365c0d8f398a9cb0863aed2f9fc99ad35df70cc71604f56bfa51b088c850fad7")
        refused("key.pem has a private key, only a certificate belongs here") { OtaCerts.zip(listOf("key.pem" to "-----BEGIN " + "PRIVATE KEY-----")) }
        // What the image of a model takes of its description. A model without keys of its own has no certificates.
        fun files(vararg change: Pair<String, String?>) = read(*files.toTypedArray(), *change).let { read -> ModelFiles.all(listOf("one001", "two001").map(ModelTree(read)::model), read) }
        same(files().keys.toList(), listOf("devices/one001/image/capabilities_prop.txt", "devices/one001/image/otacerts.zip", "devices/two001/image/capabilities_prop.txt"))
        same(digest(files().getValue("devices/one001/image/otacerts.zip")), digest(OtaCerts.zip(files)))
        refused("$ONE: no certificate devices/one001/certs/ota.x509.pem") { files(files[0].first to null) }
        refused("$TWO: one001 has the certificate devices/one001/certs/ota.x509.pem too") { files(edit(TWO, "[release]", "[installer]\ncerts = 'devices/one001/certs/ota.x509.pem'\n[release]")) }
    },
)

/** Arguments: the names of the cases, or all. */
fun main(args: Array<String>) {
    require(args.size == 1)
    val asked = if (args[0] == "all") cases.keys else args[0].split(',').toSet().also { require(cases.keys.containsAll(it)) { "unknown case ${it - cases.keys}" } }
    val passed = mutableListOf<String>()
    for ((name, case) in cases) if (name in asked) {
        try { case() } catch (wrong: Exception) { throw IllegalStateException("$name: ${wrong.message}", wrong) }
        passed += name
    }
    println("MODEL TREE cases=${passed.size}, a neutral tree and no real model")
}
