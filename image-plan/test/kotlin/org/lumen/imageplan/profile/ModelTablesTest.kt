// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import org.lumen.imageplan.LivePolicy
import org.lumen.imageplan.Registry
import org.lumen.imageplan.digest
import org.lumen.imageplan.systemlayer.LayerFact
import org.lumen.imageplan.systemlayer.LayerFacts
import org.lumen.models.Decision
import org.lumen.models.Models
import org.lumen.models.Release
import org.lumen.models.Toml
import org.lumen.models.TomlException
import org.lumen.models.TomlValue
import org.lumen.models.Verdict
import org.lumen.models.VersionCode

// The tables that are made of a small tree in memory: two models of one line, one that is only started live, and one without an image. No model, code or certificate of it is real.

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
    VENDOR to "[device]\nvendor = 'v'\nname = '{name}'\nmodels = '{code}'\ninstaller_id = '{id}'\nkeys_dir = '{keys}/{codename}'\n[catalog]\ntag = '{slug}-{version}'\n[capabilities]\nhdmi_receiver = 'yes'\neye_card = 'vendor'\n",
    Capability.HDMI_RECEIVER.reader to asks(Capability.HDMI_RECEIVER),
    Capability.EYE_CARD.reader to asks(Capability.EYE_CARD),
    Capability.EDID_BRIDGE.reader to asks(Capability.EDID_BRIDGE),
    "devices/one001/menu.json" to "{\"include\": \"devices/_menu/menu.json\", \"off\": {\"focus.now\": \"no motor\"}}",
    "devices/_menu/menu.json" to "{\"features\": {\"focus.af_now\": {}, \"focus.now\": {}, \"eye\": {}}}",
    "devices/ALIASES.tsv" to "# old name, code\nfar_neutral\ttwo001\n",
    KeyTable.SIGNING to "layer-signing\t2\nrecipe\tfound\twhat\trole\tpublic\nrs20,x50\tunsigned\tours\tplatform\t-\nx50\taa\tanother\tmedia\t-\nrs20\taa\tanother\t-\t-\nx50\tmodule\tall\trelease\t-\nrs20\tmodule\tall\tmodule\t-\n",
    ModelTables.PERMISSIONS to "# family KEY MODEL\nfamily\tnear\tone001\tgone\nperm\tnear\ta.b.ONE\nfamily\tfar\tlive001\nperm\tfar\ta.b.TWO\n",
    ModelTables.DEVICE_FILES to "neutral\t1\nkind\twhat\twhy\nlist\tlists/of/a/recipe.txt\tby hand\nlist\tdevices/gone/image/gone.txt\tof a model that is gone\nsha256\t${"0".repeat(64)}\tone file\n",
    PACKAGES to "key\tapp\tmodel\nHome\tLumenHome\tone001\nProjector-gone\tLumenProjector\tgone\nAirPlay\tLumenAirPlay\t-\n",
).mapValues { (name, text) -> if (name.endsWith(".toml")) text.trimIndent() + "\n" else text }

private fun read(vararg change: Pair<String, String?>): (String) -> String? = (tree + change).let { all -> { name: String -> all[name] } }
private fun models(read: (String) -> String?) = Models(tree.keys.filter { it.startsWith("devices/") }.map { it.split('/')[1] }.distinct() + "_none", read)
private fun model(id: String, vararg change: Pair<String, String?>) = models(read(*change)).model(id)
private fun tables(vararg change: Pair<String, String?>) = read(*change).let { read -> ModelTables(models(read), read) }
/** The file [name] with other texts in the place of some. */
private fun edits(name: String, vararg change: Pair<String, String>): Pair<String, String> = name to change.fold(tree.getValue(name)) { text, (from, to) -> check(text.split(from).size == 2) { "$from in $name" }; text.replace(from, to) }
private fun edit(name: String, from: String, to: String): Pair<String, String> = edits(name, from to to)
private fun refused(reason: String, action: () -> Unit) = runCatching(action).exceptionOrNull().let { check(it is IllegalArgumentException && it.message == reason) { "expected: $reason\ngot: $it" } }
private fun same(found: Any?, wanted: Any?) = check(found == wanted) { "expected: $wanted\nfound: $found" }

private val cases = linkedMapOf<String, () -> Unit>(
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
    },
    // Two tables that are partly written by hand: which models have the Core of a row, and which lists of files of the manufacturers there are.
    "parts of tables" to {
        fun permissions(vararg change: Pair<String, String?>) = tables(*change).all().getValue(ModelTables.PERMISSIONS)
        same(permissions(), "# family KEY MODEL\nfamily\tnear\tone001\ttwo001\nperm\tnear\ta.b.ONE\nfamily\tfar\tlive001\nperm\tfar\ta.b.TWO\n")
        refused("${ModelTables.PERMISSIONS}: no row family has a model with the vendor interface jmgo-hidl: add one with live001 and the permissions of its Projector") { permissions(edit(ModelTables.PERMISSIONS, "family\tfar\tlive001\nperm\tfar\ta.b.TWO\n", "")) }
        refused("${ModelTables.PERMISSIONS}: the row family far has the models of 2 vendor interfaces, or of one that another row has too") { permissions(edit(ModelTables.PERMISSIONS, "far\tlive001", "far\tlive001\tone001")) }
        fun lists(vararg change: Pair<String, String?>) = tables(*change).all().getValue(ModelTables.DEVICE_FILES).lines().drop(2).dropLast(1)
        val (first, last) = "list\tlists/of/a/recipe.txt\tby hand" to "sha256\t${"0".repeat(64)}\tone file"
        same(lists(), listOf(first, last))
        same(lists(edit(LINE, "'word.TAGP' = '{slug}'", "'word.TAGP' = '{slug}'\n'word.ALLOWF' = 'devices/{codename}/image/{codename}_allow.txt'")),
            listOf(first) + listOf("one001" to "Neutral One", "two001" to "Neutral Two").map { (id, name) -> "list\tdevices/$id/image/${id}_allow.txt\twhat the image of $name takes from the stock system of the projector" } + last)
    },
    // A model that is only described: what nobody has read on it, and what its sister has and it has not. A word that its stock contradicts is a fault of the tables.
    "gaps" to {
        val none = "devices/none001/model.toml"
        val near = tree.getValue(none).replace("extends = 'vendors/v'", "extends = 'vendors/v/lines/near'")
        fun gaps(vararg change: Pair<String, String?>) = read(*change).let { read ->
            val names = (tree + change).filterValues { it != null }.keys
            ModelGaps(models(read), read) { folder -> names.filter { it.startsWith("$folder/") }.map { it.removePrefix("$folder/").substringBefore('/') }.distinct() }.of(models(read).model("none001"))
        }
        fun facts(platform: String) = "devices/none001/stock.tsv" to "# notes\nfact\tplatform\t$platform\tgetprop\nfact\tabi\tarm64\tgetprop\n"
        val certificates = listOf("ota", "ota_next", "platform").map { "devices/none001/certs/$it.x509.pem" }
        val base = "the Android base arm64, which the project does not give out (docs/BASE.md)"
        gaps(none to near, facts("soc1")).run {
            same(sister?.id to seen, "one001" to listOf("platform", "abi"))
            check(unread.size == 8 && unread.any { it.startsWith("[device] slots = 'ab-virtual' ($LINE): ") } && unread.any { it.startsWith("[device] kernel, which no file says: ") }) { "$unread" }
            same(missing.map { it.substringBefore(": ") }, listOf("model_names", "product", "model_products", "phone_remote").map { "[device] $it" } + "[release]" + certificates + "devices/none001/menu.json" + base)
        }
        // A word of its own is an answer, but for the one that says that there is none.
        same(gaps(none to near + "slots = 'single'\n[image]\nuffd = 'yes'\n").seen, listOf("slots", "uffd"))
        same(gaps(none to near + "[image]\nuffd = 'unread'\n").seen, emptyList<String>())
        val menu = "devices/none001/menu.json" to """{"include": "devices/_menu/menu.json", "off": {"eye": {"state": "unread", "why": "no dump"}}}"""
        same(gaps(none to near, menu, *certificates.map { it to "x" }.toTypedArray()).missing.drop(5), listOf("the answer of its stock to these rows of the menu: eye", base))
        same(gaps().run { sister to missing }, null to emptyList<String>())
        same(gaps(none to tree.getValue(none).replace("Neutral None", "Neutral NONE001")).missing, listOf("[facts] name: the name under which it is sold, not its code"))
        same(tables(none to near, facts("soc1")).problems(), emptyList<String>())
        same(tables(none to near, facts("soc9")).problems(), listOf("devices/none001/stock.tsv: platform is soc9, and [device] platform is soc1 ($LINE)"))
    },
    // What the apps and the statistics know about a model that tells them its code alone.
    "apps" to {
        val made = tables().all()
        fun table(name: String) = made.entries.single { it.key.endsWith("/$name") }.value
        same(table("Models.java").lines().filter { "case" in it }.map { it.trim() }, listOf("LIVE001" to "live001", "NONE001" to "none001", "ONE001" to "one001", "ONE002" to "one001", "TWO001" to "far_neutral").map { (code, name) -> "case \"$code\": return \"$name\";" })
        // Only a model whose stock had a phone remote answers, each code with its own version, and under the name of the stock.
        same(table("VcontrolModels.java").lines().filter { "case" in it }.map { it.trim() }, listOf("ONE001" to "10, \"v1.0\"", "ONE002" to "20, \"v2.0\"").map { (code, of) -> "case \"$code\": return new VcontrolModels(\"neutral_family\", $of, true);" })
        same("false" in tables("devices/one001/menu.json" to tree.getValue("devices/one001/menu.json").replace("focus.now", "focus.af_now")).all().values.single { "class VcontrolModels" in it }.lines().first { "ONE001" in it }, true)
        for (wrong in listOf("10", "ten v1.0", "10 1.0", "10 v1.0 TWO001:20:v2.0", "10 v1.0 ONE002:20")) check(runCatching { tables(edit(ONE, "10 v1.0 ONE002:20:v2.0", wrong)).all() }.exceptionOrNull()?.message.orEmpty().startsWith("$ONE: [device] phone_remote has \"")) { wrong }
        same(table("cast/models.tsv").lines().drop(1), listOf("ONE001\tone001\tarm64\t1", "ONE002\tone001\tarm64\t1", "TWO001\tfar_neutral\tarm64\t1", ""))
        same(table("dlp_parts.tsv").lines().filter { !it.startsWith("#") }, listOf("ONE001", "ONE002", "TWO001").map { "$it\tNEUTRAL 1" } + "")
        // The one for programs outside: each code with the name of its own edition, the main one first, and every tag that the releases have or had.
        fun published(vararg change: Pair<String, String?>) = tables(*change).all().getValue(AppTables.PUBLISHED).lines().filter { !it.startsWith("#") }
        val rows = listOf("LIVE001\tlive001\tlive001\tNeutral Live\tlive", "NONE001\tnone001\tnone001\tNeutral None\tnone", "ONE001\tone001\tneutral_family\tNeutral One\tfirst",
            "ONE002\tone001\tneutral_family\tNeutral Other\tfirst", "TWO001\tfar_neutral\tneutral_family\tNeutral Two\tsecond")
        same(published(), listOf("code\tknown\tdevice\tname\ttags") + rows + "")
        same(published(LIVE to tree.getValue(LIVE) + "[catalog]\ntags_before = 'old-{version} older-{version}'\n")[1], rows[0] + " old older")
        same(published("devices/none001/model.toml" to "without = 'catalog'\n" + tree.getValue("devices/none001/model.toml"))[2], rows[1].removeSuffix("none") + "-")
        same(tables(*made.toList().toTypedArray()).all(), made)
        refused("$TWO: the code ONE002 belongs to one001 too") { tables(edits(TWO, "[device]" to "[device]\nmodels = '{code} ONE002'", "'TWO001 v2.0.0 refuse'" to "'TWO001 v2.0.0 refuse', 'ONE002 v2.0.0 refuse'")).all() }
    },
    // An image that serves several codes or stock versions sets the properties of each one with an init file, which is made of the files that its plan names before it.
    "properties" to {
        val (plan, place) = "image-plan/layer/plans/one001.tsv" to "devices/one001/image"
        val files = arrayOf(plan to "layer-plan\t2\nmodel\tone001\noperation\tby\tpath\tsource\tvalue\tmode\tuid\tgid\tlabel\ncheck\tmodel-props\t.\t$place/a_model_props.tsv,$place/a_model_prop_one.txt,$place/a_model_props.rc\t-\t-\t-\t-\t-\n",
            "$place/a_model_props.tsv" to "ONE01\tv1.0.1\ta_model_prop_one.txt\t${"0".repeat(64)}\tD1\trule\n", "$place/a_model_prop_one.txt" to "a.b=1\n")
        same("    setprop a.b 1" in tables(*files).all().getValue("$place/a_model_props.rc").lines(), true)
        refused("$plan: $place/a_model_prop_one.txt is not there") { tables(files[0], files[1]).all() }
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
    // The computer that signs has no checkout. It takes the keys of a model from this table, and refuses a model that has no row.
    "keys" to {
        fun rows(vararg change: Pair<String, String?>) = tables(*change).all().getValue(KeyTable.FILE).lines().filter { !it.startsWith("#") }.also { same(it.first(), "model\tkeys\tpackages\tmodules") }.drop(1).dropLast(1)
        val line = listOf("one001", "two001").map { "$it\t$it\tplatform\tmodule" }
        same(rows(), listOf("live001\tlive001\tmedia,platform\trelease") + line)
        val whole = edit(LIVE, "[image]", "keys_dir = '{keys}'\n[image]")
        same(rows(whole), listOf("live001\t.\tmedia,platform\trelease") + line)
        same(rows(whole, KeyTable.SIGNING to tree.getValue(KeyTable.SIGNING).replace("rs20,x50", "rs20").replace("\nx50", "\nz9x")), line) // nothing of this recipe is signed
        refused("$LIVE: [device] keys_dir is {keys} or a folder in it, not neutral") { rows(edit(LIVE, "[image]", "keys_dir = 'neutral'\n[image]")) }
        refused("${KeyTable.SIGNING}: says 0 times what the modules of x50 get") { rows(whole, edit(KeyTable.SIGNING, "x50\tmodule\tall\trelease\t-\n", "")) }
        refused("${KeyTable.SIGNING}: is not there") { rows(whole, KeyTable.SIGNING to null) }
    },
    // What each model has, with the reason where one lacks something. A row that a model does not mention at all is a question, never a silent no.
    "matrix" to {
        val menu = "devices/two001/menu.json" to """{"include": "devices/_menu/menu.json", "features": {"zoom": {}}, "off": {"focus.now": {"state": "unread", "why": "no dump"}, "focus.af_now": {"state": "adapter", "why": "no code"}}}"""
        val read = read(menu, edit(ONE, "'ONE001 v1.0.1 catalog 1, 1.0.0-beta1'", "'ONE001 v1.0.2 catalog 1, 1.0.0-beta1'"))
        val models = listOf("live001", "one001", "two001").map(models(read)::model)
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
        same(digest(OtaCerts.zip(files)), "365c0d8f398a9cb0863aed2f9fc99ad35df70cc71604f56bfa51b088c850fad7")
        refused("key.pem has a private key, only a certificate belongs here") { OtaCerts.zip(listOf("key.pem" to "-----BEGIN " + "PRIVATE KEY-----")) }
        // What the image of a model takes of its description. A model without keys of its own has no certificates.
        fun files(vararg change: Pair<String, String?>) = read(*files.toTypedArray(), *change).let { read -> ModelFiles.all(listOf("one001", "two001").map(models(read)::model), read) }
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
    println("MODEL TABLES cases=${passed.size}, a neutral tree and no real model")
}
