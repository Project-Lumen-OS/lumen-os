// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.modelrules

import org.junit.jupiter.api.Test
import org.lumen.models.Models

// Two projectors of a made-up vendor. The first one can be installed for good and its stock has been read, the second one is only started live. Every case plants one fault into sound
// files and wants it named, and nothing else.

private const val ONE = "devices/o0001"
private const val TWO = "devices/t0002"
private const val KEYS = "vendors/v/keylayout"
private const val TABLE = "image-plan/policy/services.tsv"
private const val PLAN = "image-plan/layer/plans/o0001.tsv"
private const val LIVE = "image-plan/layer/plans/t0002.tsv"
private const val FACTS = "$ONE/stock/v1.0.1.tsv"
private const val HASH = "1111111111111111111111111111111111111111"

private val installed = listOf("etc/init/lumen_gapps_addon.rc", "etc/lumen/lumen_gapps_addon.sh", "etc/lumen/gapps_allow.txt", "etc/lumen/gapps/sysconfig/lumen-gapps-addon.xml", "etc/init/lumen_escape.rc", "etc/lumen/lumen_escape.sh",
    "etc/init/lumen_ota.rc", "etc/lumen/lumen_ota.sh", "etc/lumen/ota_gate.conf", "bin/lumen_gmsprops", "etc/init/lumen_gmsprops.rc", "etc/lumen/gms_props.conf", "etc/lumen/lumen_dsu_install.sh")
private val everywhere = listOf("file\t-\tetc/init/log.rc\tapps/log/log.rc\t-", "file\t-\tetc/lumen/log.sh\tapps/log/log.sh\t-")
private val remotes = listOf("Vendor_000d_Product_3841.kl", "Vendor_3697_Product_0001.kl").map { "file\t-\tproduct/usr/keylayout/$it\t$KEYS/$it\t-" }
private fun plan(model: String, vararg flags: String, rows: List<String>) = ("layer-plan\t2\nmodel\t$model\n" + flags.joinToString("") { "flag\t$it\n" } + "operation\tby\tpath\tsource\tvalue\tmode\tuid\tgid\tlabel\n" + (everywhere + remotes + rows).joinToString("") { "$it\t-\t0\t0\t-\n" })

private val profile = """
    [facts]
    code = 'O0001'
    [device]
    models = 'O0001'
    vendor = 'v'
    vendor_firmware = 'v1.0.1 v1.0.2'
    install_flow = 'live-install'
    slots = 'ab-virtual'
    apps = 'LumenHome LumenMiracast LumenWifiP2pOverlay'
    product = 'Product_one'
    phone_remote = '205 v2.5'
    hal_family = 'mt9681-aidl'
    [cast]
    airplay = '1'
    miracast = '1'
    [catalog]
    restore_files = 'v1.0.1:5:https://example.com/a/ONE.bin v1.0.2:5:https://example.com/b/ONE.bin'
    restore_stock = 'O0001:v1.0.1>v1.0.1,v1.0.2>v1.0.2'
    [image]
    budget = '1000000'
    [installer]
    profile = 'o0001'
    super_room = '30000000'
    [wallcolor]
    type = '3'
    ambient_light = 'false'
    camera = 'CameraType 5, 1280x720'
    [release]
    decision = 'OPEN'
    install = ['O0001 v1.0.1 live', 'O0001 v1.0.2 refuse nobody has it']
""".trimIndent() + "\n"

private val menu = """{"features": {"mirroring": {}, "settings.casting": {}, "picture.mode": {"options": ["ai", "movie", "dv_bright", "dv_dark"]}, "picture.memc": {"options": ["off", "original"]}, "picture.anti_rbe": {}, "picture.keep_contrast": {},
    "picture.dynamic_contrast": {}, "picture.dv_screen.size": {}, "zoom": {}, "eye": {"options": ["off", "on"]}, "hdmi.edid": {"options": ["hdmi_1_4", "hdmi_2_0"]}}, "game_menu": {"enabled": true, "items": ["hfr"], "vrr_top_speed": true}}"""

/** The menu of the second model with these [rows] more. It says of every other row of the first one why it is not there. */
private fun second(vararg rows: String): Pair<String, String> {
    val lacks = listOf("picture.mode", "picture.memc", "picture.anti_rbe", "picture.keep_contrast", "picture.dynamic_contrast", "picture.dv_screen.size", "zoom", "eye", "hdmi.edid") - rows.toSet()
    return "$TWO/menu.json" to """{"features": {"mirroring": {}, "settings.casting": {}${rows.joinToString("") { ", \"$it\": {}" }}}, "off": {"${lacks.joinToString(" ")}": "nobody needs it"}}"""
}

private val facts = """
    # what somebody has read
    fact	fingerprint	V/Product_one/one:14/X/v1.0.1:user/keys	getprop
    fact	gmpf_hash	$HASH	the library
    fact	vcontrol	v2.5 205	the package
    fact	product	Product_one	system.ini
    fact	restore_bin	ONE.bin	system.ini
    fact	vendor_remotes	000d:3841	remote.txt
    fact	vrr_top_speed	true	feature.xml
    tree	picture_modes	node	ai movie	the list
    tree	memc	node	off original	the list
    tree	absent	picture.iris	the tree
    feature	real_cinema_mode	1	feature.xml
    feature	support_dolby_vision	true	feature.xml
    feature	support_optical_zoom	true	feature.xml
    feature	support_hfr	true	feature.xml
    feature	support_imax	true	feature.xml
    feature	support_human_detect_type	1	feature.xml
    feature	support_human_detect_source_type	4	feature.xml
    feature	edid_2_version_val	1	feature.xml
    feature	support_wall_color_adjust_type	3	feature.xml
    hw	hdmi_map	1:2,2:0	tvconfig.db
    hw	camera_type	5	camera.ini
""".trimIndent().replace(Regex("(?m)^ +"), "") + "\n"

private val sound: Map<String, String> = mapOf(
    "$ONE/model.toml" to profile, "$ONE/menu.json" to menu, FACTS to facts,
    "$ONE/stock/v1.0.2.tsv" to "fact\tfingerprint\tV/Product_one/one:14/X/v1.0.2:user/keys\tgetprop\n",
    "$ONE/signal.tsv" to "item\tcall\nhdmi_format\tbridge ports=1:2,2:0\nimax\tx\ndv_mode\tx\nhgig\tx\n", "$ONE/signal.model.tsv" to "-hgig\tx\n",
    "$TWO/model.toml" to "[device]\nmodels = 'T0002'\nvendor = 'v'\nvendor_firmware = 'v2.0.1'\ninstall_flow = 'live'\napps = 'LumenMiracast LumenWifiP2pOverlay'\n[cast]\nairplay = '1'\nmiracast = '1'\n[release]\ndecision = 'LIVE'\n",
    second(),
    "vendors/v/stock-settings/anti_rbe.tsv" to "# model code tree node key state evidence modes\no0001\tO0001\ta\tyes\ttrue\topen\tx\tno\nt0002\tT0002\tb\tyes\t-\topen\tx\tno\n",
    "vendors/v/stock-settings/pq_hold.tsv" to "O0001\tv1.0.1\tyes\tno\tno\tx\n", "vendors/v/stock-settings/nodes.tsv" to "picture.mode:ai\timage_ai\tx\nzoom\tzoom_and_move zoom_and_shift\tx\n",
    "vendors/v/remotes/remotes.tsv" to "id\tkind\tvid_pid\tstock\tlumen_kl\nrc\tble_remote\t000d:3841\tO0001,T0002\t1\nir\tir\t3697:0001\tO0001\t1\nold\tble_remote\t-\tO0001\t0\n",
    "$KEYS/Vendor_000d_Product_3841.kl" to "# notes\nkey 113\tSTB_POWER WAKE  # XGIMI: KPPOWER (BT)\nkey 127 TV_MEDIA_CONTEXT_MENU  # XGIMI: MENU = the gear held\nkey 66 SETTINGS  # XGIMI: MOVE_HOME; the gear\nkey 103 DPAD_UP\n",
    "$KEYS/Vendor_3697_Product_0001.kl" to "key 116\tWAKEUP  # XGIMI: POWER, sent by the vendor\nkey 75 STB_POWER WAKE  # XGIMI: DORMANCY\n",
    "image-plan/layer/parts/every_image.tsv" to "layer-recipe\t2\nwhen\toperation\tby\tpath\n" + everywhere.joinToString("") { "*\t$it\n" }, "image-plan/layer/parts/every_image_end.tsv" to "layer-recipe\t2\n",
    PLAN to plan("o0001", "ota", rows = installed.map { "file\t-\t$it\tmade/x\t-" } + listOf("directory\t-\tetc/empty_dir\t-\t-", "remove\t-\t.\timage/away.txt\t-", "check\tmodel-props\t.\t$ONE/image/a_model_props.tsv,$ONE/image/a_model_prop_one.txt,$ONE/image/a_model_props.rc\t-", "file\t-\tetc/init/props.rc\t$ONE/image/a_model_props.rc\t-")),
    LIVE to plan("t0002", "liveonly", rows = listOf("directory\t-\tetc/empty_dir\t-\t-")),
    "image/away.txt" to "app/Calendar\npriv-app/framework\n", "apps/log/log.sh" to "", "$ONE/image/a_model_prop_one.txt" to "a.b=1\n",
    "$ONE/image/a_model_props.tsv" to "O0001\tv1.0.1\ta_model_prop_one.txt\t${"0".repeat(64)}\tD1\trule\n",
    "apps/log/log.rc" to """
        # exec -- /nothing
        on post-fs-data
            exec u:r:su:s0 root root -- /system/bin/sh \
                /system/etc/lumen/log.sh count
            mount none /system/etc/empty_dir /vendor/x bind
        on property:a.b=1
            start gone /system/etc/of/another/image
        on property:ask=* && property:up=1
            setprop ask.more 1
            start once
        on property:init.svc.once=stopped && property:ask.more=1
            setprop ask.more 0
            start once
        service log /system/bin/sh /system/etc/lumen/log.sh
            oom_score_adjust 800
        service drawer /system/bin/drawer
            oneshot
        service once /system/bin/sh /system/etc/lumen/log.sh once
            oneshot
        service verifier /system/bin/verifier
    """.trimIndent() + "\n",
    TABLE to "kind\tname\tplace\twhy\nlasting\tlog\t800\tthe log\nstock\tdrawer\t-\tof the vendor\nshort\tonce\t-\tends\nawaited\tverifier\t-\tof Android\ncommand\t/system/bin/sh /system/etc/lumen/log.sh count\t-\tends\n",
).let { all ->
    // The init file is made by the program that the rule asks.
    val made = org.lumen.imageplan.systemlayer.LayerModelProps.rc("a_model_props.tsv", all.getValue("$ONE/image/a_model_props.tsv").encodeToByteArray(), mapOf("a_model_prop_one.txt" to all.getValue("$ONE/image/a_model_prop_one.txt").encodeToByteArray()))
    all + ("$ONE/image/a_model_props.rc" to made.decodeToString())
}

private class Fake(private val hash: String? = HASH, private val rainbow: Boolean = true) : AppFirmware {
    override fun hash(code: String, stock: String) = hash
    override fun offered(row: String, code: String, stock: String) = rainbow
}

private fun faults(change: Map<String, String?>, firmware: AppFirmware): List<String> {
    val files = (sound + change).filterValues { it != null }.mapValues { it.value!! }
    val list = { folder: String -> files.keys.filter { it.startsWith("$folder/") }.map { it.removePrefix("$folder/").substringBefore('/') }.distinct() }
    val rules = ModelRules(Models(listOf("o0001", "t0002"), files::get), files::get, list, firmware)
    return try { rules.faults() } catch (refused: IllegalArgumentException) { listOf(refused.message!!) }
}

/** With this [change] every one of the [problems] is named, and nothing else. */
private fun named(vararg problems: String, change: Map<String, String?> = emptyMap(), firmware: AppFirmware = Fake()) = faults(change, firmware).let { found ->
    check(problems.all { problem -> found.any { problem in it } } && found.all { line -> problems.any { it in line } }) { "expected ${problems.asList()}\ngot ${found.joinToString("\n")}" }
}
private fun with(name: String, old: String, new: String) = sound.getValue(name).let { text -> check(old in text) { "no $old in $name" }; mapOf(name to text.replaceFirst(old, new)) }

class ModelRulesTest {
    @Test fun sound() { named() }

    @Test fun filesOfAnImage() {
        named("o0001: apps/log/log.rc names /system/etc/empty_dir, and no row", change = with(PLAN, "directory\t-\tetc/empty_dir\t-\t-", "directory\t-\tetc/other\t-\t-"))
        val part = "apps/log/log.sh" to "  . \"\$R/system/etc/lumen/log_part.sh\"\n"
        named("o0001: apps/log/log.sh reads /system/etc/lumen/log_part.sh, and no row", "t0002: apps/log/log.sh reads /system/etc/lumen/log_part.sh, and no row", change = mapOf(part))
        val placed = "file\t-\tetc/lumen/log_part.sh\tmade/log_part.sh\t-\t-\t0\t0\t-\n${everywhere[1]}"
        named(change = mapOf(part) + with(PLAN, everywhere[1], placed) + with(LIVE, everywhere[1], placed))
        for (name in installed.dropLast(1)) named("o0001: it can be installed for good and has no $name", change = with(PLAN, "\t$name\t", "\tetc/x\t"))
        named("t0002: the plan has no row \"file - etc/lumen/log.sh apps/log/log.sh\"", "log.rc names /system/etc/lumen/log.sh", change = with(LIVE, everywhere[1], "line\t-\tx\t-\t-"))
        named("o0001: the plan has no row \"file - etc/init/log.rc apps/log/log.rc\"", change = with(PLAN, "apps/log/log.rc", "made/log.rc"))
        for (name in listOf("etc/lumen/ota_gate.conf", "etc/security/otacerts.zip", "bin/bootctl", "etc/init/lumen_ota.rc", "app/LumenUpdater/LumenUpdater.apk", "etc/init/lumen_gapps_addon.rc", "bin/lumen_gmsprops"))
            named("t0002: it is only started from Lumen OS Live and has $name", change = with(LIVE, "directory\t-\tetc/empty_dir\t-\t-", "directory\t-\tetc/empty_dir\t-\t-\t-\t0\t0\t-\nfile\t-\t$name\tmade/x\t-"))
        named("o0001: it takes compiled files of the framework away: framework/oat/arm/services.odex", change = mapOf("image/away.txt" to "framework/oat/arm/services.odex\n"))
        named("o0001: it takes compiled files of the framework away: framework/oat", change = with(PLAN, "remove\t-\t.", "remove\t-\tframework/oat"))
        named("$PLAN: no plan", change = mapOf(PLAN to "layer-plan\t2\n"))
    }

    /** On a projector with one half the gate of the image is all that brings the version before back, and a mount of the partition with the system would stop the start. */
    @Test fun imageOfAProjectorWithOneHalf() {
        val half = with("$ONE/model.toml", "slots = 'ab-virtual'", "slots = 'single'\nota_engine = 'two-areas'").mapValues { it.value + "[ota]\nspare = 'other'\n" }
        val skips = "append\t-\tsystem_ext/etc/init/config/skip_mount.cfg\t$ONE/image/skip.txt\t-"
        val early = "file\t-\tetc/init/lumen_areas.rc\tmade/x\t-"
        val conf = "etc/lumen/ota_gate.conf\tmade/x" to "etc/lumen/ota_gate.conf\t$ONE/image/gate.conf"
        fun plan(vararg rows: String) = mapOf(PLAN to (rows.fold(sound.getValue(PLAN).replace(conf.first, conf.second)) { text, row -> text.replaceFirst("directory\t-\tetc/empty_dir\t-\t-", "directory\t-\tetc/empty_dir\t-\t-\t-\t0\t0\t-\n$row") }))
        val files = mapOf("$ONE/image/skip.txt" to "/other\n", "$ONE/image/gate.conf" to "hal=areas\n", "$ONE/image/props.txt" to "ro.lumen.gms=0\nro.lumen.gapps.place=data\n")
        val place = "append\t-\tproduct/etc/build.prop\t$ONE/image/props.txt\t-"
        val services = "file\t-\tetc/init/lumen_gapps_data.rc\tmade/x\t-"
        named(change = half + files + plan(skips, early, place, services))
        named("o0001: it is installed on a partition of the stock, and system_ext/etc/init/config/skip_mount.cfg does not leave out its mount", change = half + files + plan(early, place, services))
        named("o0001: it is installed on a partition of the stock", change = half + files + ("$ONE/image/skip.txt" to "/other/x\n") + plan(skips, early, place, services))
        named("o0001: it updates itself and has no etc/init/lumen_areas.rc", change = half + files + plan(skips, place, services))
        named("o0001: its gate does not count by the tables of super", change = half + files + ("$ONE/image/gate.conf" to "hal=aidl\n") + plan(skips, early, place, services))
        // Google services on the data: the whole reader and what makes the file, or nothing of them
        named("o0001: its Google services lie on the data (ro.lumen.gapps.place=data), and it has no etc/init/lumen_gapps_data.rc", change = half + files + plan(skips, early, place))
        named("o0001: it has etc/init/lumen_gapps_addon.rc, etc/lumen/lumen_gapps_addon.sh, etc/lumen/gapps_allow.txt, etc/lumen/gapps/sysconfig/lumen-gapps-addon.xml and no ro.lumen.gapps.place=data", change = half + files + plan(skips, early))
    }

    @Test fun spaceForTheInstallation() {
        val profile = "$ONE/model.toml"
        named("o0001: an image of its budget needs 21979394 bytes of super for the install from Lumen OS Live, and beside its stock there are 21979393", change = with(profile, "30000000", "21979393"))
        named(change = with(profile, "30000000", "21979394"))
        named("o0001: an image of its budget needs 30", change = with(profile, "'1000000'", "'9000000'"))
        named("o0001: [installer] super_room is the space of super", change = with(profile, "super_room = '30000000'\n", ""))
        named("o0001: [image] budget is a number of bytes", change = with(profile, "budget = '1000000'\n", ""))
        // The Google services of the largest package in the list, in whole blocks.
        val list = with(PLAN, "etc/lumen/gapps_allow.txt\tmade/x", "etc/lumen/gapps_allow.txt\t$ONE/image/list.txt") + ("$ONE/image/list.txt" to "# a list\nzip=1 a.zip\n0 4097 a\n0 1 b\nzip=2 b.zip\n0 4096 c\n")
        named("needs 23040258 bytes", change = list + with(profile, "30000000", "23040257"))
        named(change = list + with(profile, "30000000", "23040258"))
    }

    /** A firmware with another original than the list knows: the image finds no such file on the projector, and nobody can install it for good. */
    @Test fun originalsOfTheStock() {
        val (taken, made, original, other) = listOf("a", "b", "c", "d").map { it.repeat(64) }
        val end = "\t-\t0\t0\t-\n"
        val row = "directory\t-\tetc/empty_dir\t-\t-"
        val (conf, list) = "$ONE/image/blobs.conf" to "$ONE/image/list.txt"
        val image = with(PLAN, row, "$row${end}file\t-\tetc/lumen/blobs.conf\t$conf\t-${end}file\t-\tetc/lumen/own_allow.txt\t$list\t-") + (conf to "# settings\ntag=x\nallow=own_allow.txt\n") +
            (list to "# not $other\nset=own-a\n$taken lib/a.so /system/lib/a.so alt=v1.0.2:$original\n$made etc/p.xml /vendor/etc/p.xml bind=/vendor/etc/p.xml from=$original:1,2d;5d\n")
        fun read(what: String, value: String) = image + with(FACTS, "tree\tabsent", "fact\t$what\t$value\tx\ntree\tabsent")
        fun later(what: String, value: String) = image + ("$ONE/stock/v1.0.2.tsv" to sound.getValue("$ONE/stock/v1.0.2.tsv") + "fact\t$what\t$value\tx\n")
        for (good in listOf(image, read("blobs", "own-a"), read("blob_a", taken), read("blob_policy", original), later("blob_a", original))) named(change = good)
        named("o0001: $list does not know blobs of the stock v1.0.1, own-b", change = read("blobs", "own-b"))
        named("o0001: $list does not know blob_policy of the stock v1.0.1, $other", change = read("blob_policy", other))
        named("o0001: $list does not know blob_policy of the stock v1.0.2, $other", change = later("blob_policy", other))
        // The copy of another firmware counts on that one alone.
        val alone = image + (list to "set=own-a\n$taken lib/a.so /system/lib/a.so alt=v1.0.2:$original\n")
        named(change = later("blob_a", original) + alone)
        named("o0001: $list does not know blob_a of the stock v1.0.1, $original", change = read("blob_a", original) + alone)
    }

    @Test fun propertiesOfTheStockModel() {
        named("a_model_props.rc: not the one that a_model_props.tsv makes", change = with("$ONE/image/a_model_prop_one.txt", "a.b=1", "a.b=2"))
        named("$ONE/image/a_model_props.tsv has no row for O0001 on v1.0.2", change = with("$ONE/model.toml", "refuse nobody has it", "live"))
        named("o0001: the image does not have $ONE/image/a_model_props.rc", change = with(PLAN, "file\t-\tetc/init/props.rc\t$ONE", "file\t-\tetc/init/props.rc\tmade"))
    }

    @Test fun services() {
        val rc = "apps/log/log.rc"
        val adjust = "    oom_score_adjust 800\n"
        named("the service log runs as long as the projector: $TABLE says 800, and the file nothing", change = with(rc, adjust, ""))
        named("the service log runs as long as the projector: $TABLE says 800, and the file -1000", change = with(rc, adjust, "    oom_score_adjust -1000\n"))
        named("init has no option oom_score_adj", "the file nothing", change = with(rc, adjust, "    oom_score_adj 800\n"))
        named("says oom_score_adjust 2 times", change = with(rc, adjust, adjust + adjust))
        for (value in listOf("1001", "high", "800 900")) named("oom_score_adjust is one number between -1000 and 1000", "runs as long", change = with(TABLE, "log\t800", "log\t700") + with(rc, "adjust 800", "adjust $value"))
        named("the service drawer is the one of the stock", change = with(rc, "service drawer /system/bin/drawer\n", "service drawer /system/bin/drawer\n    oom_score_adjust 0\n"))
        named("the service once ends by itself", change = with(rc, "log.sh once\n    oneshot", "log.sh once\n    user root"))
        val behind = with(PLAN, "directory\t-\tetc/empty_dir\t-\t-", "directory\t-\tetc/empty_dir\t-\t-\t-\t0\t0\t-\nappend\t-\tetc/init/log.rc\t$ONE/image/more.rc\t-")
        named("$ONE/image/more.rc: the service more has no row in $TABLE", change = behind + ("$ONE/image/more.rc" to "service more /system/bin/more\n"))
        named("a request in ask is lost when it comes while once ends", change = with(rc, "    setprop ask.more 1\n", ""))
        named("a request in ask is lost when it comes while once ends", change = with(rc, "init.svc.once=stopped", "init.svc.once=running"))
        named("init starts once again and again after a request in ask", change = with(rc, "    setprop ask.more 0\n", ""))
        named("the service more has no row in $TABLE", change = with(rc, "service drawer", "service more /system/bin/more\nservice drawer"))
        named("runs \"/system/bin/sh /system/etc/lumen/log.sh watch\", which has no row", "no image has /system/bin/sh /system/etc/lumen/log.sh count any more", change = with(rc, "log.sh count", "log.sh watch"))
        named("$TABLE: no image has gone any more", change = with(TABLE, "short\tonce", "short\tgone\t-\tends\nshort\tonce"))
        named("$TABLE:5: name once is there already", change = with(TABLE, "short\tonce", "short\tonce\t-\tends\nshort\tonce"))
        named("$TABLE:2: a place in the memory order is for a service that is lasting", change = with(TABLE, "lasting\tlog\t800", "lasting\tlog\t-"))
    }

    @Test fun buttons() {
        val (rc, ir) = "Vendor_000d_Product_3841.kl" to "Vendor_3697_Product_0001.kl"
        fun both(what: String, change: Map<String, String?>) = named("o0001: $what", "t0002: $what", change = change)
        both("$rc: button 127 (MENU) is the gear held and makes ALL_APPS", with("$KEYS/$rc", "TV_MEDIA_CONTEXT_MENU", "ALL_APPS"))
        both("$rc: button 66 (MOVE_HOME) is the gear and makes HOME", with("$KEYS/$rc", "SETTINGS", "HOME"))
        both("$rc: button 113 (KPPOWER) is a power button and makes SLEEP", with("$KEYS/$rc", "STB_POWER WAKE", "SLEEP"))
        both("$rc: button 113 (KPPOWER) does not wake", with("$KEYS/$rc", "STB_POWER WAKE", "STB_POWER"))
        both("$ir: button 75 (DORMANCY) is the power key of the system, and a short press of that does nothing", with("$KEYS/$ir", "STB_POWER WAKE", "POWER WAKE"))
        named("t0002: $ir: button 75 (DORMANCY) is the power key of the system", change = with("$KEYS/$ir", "STB_POWER WAKE", "POWER WAKE") + ("$ONE/overlays/framework/res/values/config.xml" to "<integer name=\"config_shortPressOnPowerBehavior\">1</integer>"))
        both("$ir: key 116 is STB_POWER. The vendor presses it after every sleep", with("$KEYS/$ir", "WAKEUP", "STB_POWER WAKE"))
        named("t0002: no key layout $rc", change = with(LIVE, remotes[0], "line\t-\tx\t-\t-"))
        // One model can have another key in a layout of all, and the rules see it.
        val own = mapOf("$ONE/image/own.diff" to "@@ -4,1 +4,1 @@\n-key 66 SETTINGS  # XGIMI: MOVE_HOME; the gear\n+key 66 HOME  # XGIMI: MOVE_HOME; the gear\n")
        named("o0001: $rc: button 66 (MOVE_HOME) is the gear and makes HOME", change = own + with(PLAN, "directory\t-\tetc/empty_dir\t-\t-", "directory\t-\tetc/empty_dir\t-\t-\t-\t0\t0\t-\nedit\tpatch\tproduct/usr/keylayout/$rc\t$ONE/image/own.diff\t-"))
        // The edit of the Play 6 gives the key back to the user.
        named(change = with(PLAN, "directory\t-\tetc/empty_dir\t-\t-", "directory\t-\tetc/empty_dir\t-\t-\t-\t0\t0\t-\nedit\tresume-key\tproduct/usr/keylayout\t-\tplay6"))
    }

    @Test fun screenOfAPhone() {
        named("t0002: [device] apps has no LumenWifiP2pOverlay", change = with("$TWO/model.toml", " LumenWifiP2pOverlay", ""))
        named("t0002: [cast] miracast is not '1'", change = with("$TWO/model.toml", "miracast = '1'", "miracast = '0'"))
        named("t0002: the menu has no row settings.casting", "the row settings.casting on t0002", change = with("$TWO/menu.json", ", \"settings.casting\": {}", ""))
    }

    @Test fun tablesOfTheStock() {
        val table = "vendors/v/stock-settings/anti_rbe.tsv"
        named("o0001: the row picture.anti_rbe is there, and its stock has no such thing", "GmpfFirmware offers picture.anti_rbe on O0001 v1.0.1", "GmpfFirmware offers picture.anti_rbe on O0001 v1.0.2", change = with(table, "yes\ttrue", "no\t-"))
        named("GmpfFirmware does not offer picture.anti_rbe on O0001 v1.0.1", "GmpfFirmware does not offer picture.anti_rbe on O0001 v1.0.2", firmware = Fake(rainbow = false))
        named("o0001: the row picture.anti_rbe_mode is missing, and its stock has it", change = with(table, "x\tno", "x\tyes"))
        named("o0001: $table has no row for O0001", change = with(table, "O0001", "O0009"))
        // The tables are about the settings app of one maker. The menu alone answers for the models of another one.
        named(change = listOf("anti_rbe", "pq_hold", "nodes").associate { "vendors/v/stock-settings/$it.tsv" to null })
        named("hal/model_features.tsv hides ANTI_RBE on O0001", change = mapOf("$ONE/hal/model_features.tsv" to "# code\toff\nO0001\tBOOST ANTI_RBE\n"))
        named("$table: there is no model gone", change = with(table, "t0002\t", "gone\tGONE\ta\tno\t-\topen\tx\tno\nt0002\t"))
        val hold = "vendors/v/stock-settings/pq_hold.tsv"
        named("the row picture.keep_contrast is there, and its stock has no such thing ($hold)", change = with(hold, "\tyes\t", "\tunread\t"))
        named("t0002: the row picture.keep_contrast is there, and the menu has none of picture.ai_contrast", change = mapOf(second("picture.keep_contrast")))
        named(change = mapOf(second("picture.dynamic_contrast", "picture.keep_contrast")))
        named("$hold has no row for O0001", "$hold: no model has the code O0009", change = with(hold, "O0001", "O0009"))
    }

    @Test fun profileAgainstTheStock() {
        named("[device] vendor_firmware is [v1.0.1, v1.0.2], and the stock says [v1.0.1]", change = mapOf("$ONE/stock/v1.0.2.tsv" to null))
        named("[device] product is Product_one, and the stock says Product_two", change = with(FACTS, "product\tProduct_one", "product\tProduct_two"))
        named("[device] phone_remote is [205, v2.5], and the stock says [206, v2.5]", change = with(FACTS, "v2.5 205", "v2.5 206"))
        named("the hash that the app expects on O0001 v1.0.1 is null", firmware = Fake(hash = null))
        named("remotes.tsv does not say that the stock of O0001 has the remote 000d:3842", change = with(FACTS, "000d:3841", "000d:3842"))
        named("restore_files: v1.0.1:5:https://example.com/a/ONE.bin is not TWO.bin", "restore_files: v1.0.2:5:https://example.com/b/ONE.bin is not TWO.bin", change = with(FACTS, "restore_bin\tONE.bin", "restore_bin\tTWO.bin"))
        named("restore_files: v1.0.3:5:https://example.com/b/ONE.bin is not ONE.bin of a stock", "goes back to v1.0.2, which has no file", change = with("$ONE/model.toml", "v1.0.2:5", "v1.0.3:5"))
        named("[catalog] restore_stock of O0001 is [v1.0.1], and the stock says [v1.0.1, v1.0.2]", change = with("$ONE/model.toml", ",v1.0.2>v1.0.2", ""))
        named(change = with("$ONE/model.toml", "restore_stock = 'O0001:v1.0.1>v1.0.1,v1.0.2>v1.0.2'\n", ""))
        named("$FACTS: \"facts a b c\" is no kind, key, value and evidence", change = with(FACTS, "# what", "facts\ta\tb\tc\n# what"))
    }

    /** A trial that is offered on a stock whose kernel the signed list does not name ends before it begins, and nothing else says so. */
    @Test fun kernelsOfATrial() {
        val (first, second) = "a".repeat(64) to "b".repeat(64)
        val read = with(FACTS, "tree\tabsent", "fact\tkernel_sha256\t$first\tboot image\ntree\tabsent") + ("$ONE/stock/v1.0.2.tsv" to "fact\tfirmware\tv1.0.2\tbuild.prop\nfact\tkernel_sha256\t$second\tboot image\n")
        fun model(word: String, start: String) = read + ("$ONE/model.toml" to with("$ONE/model.toml", "v1.0.2 refuse", "v1.0.2 $word").getValue("$ONE/model.toml") + start)
        fun start(vararg kernels: String) = "[start]\nroute = 'jump'\nkernels = '${kernels.joinToString(" ")}'\n"
        // The table of the properties has no row for the second stock, and says so as soon as that is open.
        val row = "a_model_props.tsv has no row for O0001 on v1.0.2"
        named(row, change = model("dry", ""))
        named(change = model("refuse", start(first)))
        named(row, change = model("dry", start(second, first)))
        named(row, "o0001: [start] kernels has no $second, the kernel of v1.0.2, and [release] install does not refuse that stock", change = model("dry", start(first)))
        named(row, "[start] kernels has no $first, the kernel of v1.0.1", "[start] kernels has no $second, the kernel of v1.0.2", change = model("dry", start("c".repeat(64))))
    }

    @Test fun menuAgainstTheStock() {
        named("the choice of picture.mode is [ai, movie], and the stock says [ai, sport]", change = with(FACTS, "ai movie", "ai sport"))
        named("the row picture.iris is there, and the settings of its stock have no such node", "the row picture.iris on t0002", change = with("$ONE/menu.json", "\"zoom\": {}", "\"zoom\": {}, \"picture.iris\": {}"))
        named("the row zoom is there, and its stock has no such thing (support_optical_zoom)", change = with(FACTS, "support_optical_zoom\ttrue", "support_optical_zoom\tfalse"))
        named("the row eye.elder_color is missing, and its stock has it", change = with(FACTS, "feature\tsupport_hfr", "feature\tsupport_elder_color\ttrue\tx\nfeature\tsupport_hfr"))
        named("dv_bright of picture.mode is there", "dv_dark of picture.mode is there", "the row picture.dv_screen.size is there", "dv_mode of the signal panel is there", change = with(FACTS, "support_dolby_vision\ttrue", "support_dolby_vision\tfalse"))
        named("hfr of the game menu is missing", change = with("$ONE/menu.json", "[\"hfr\"]", "[]"))
        named("vrr_top_speed of the game menu is true, and the stock says false", change = with(FACTS, "vrr_top_speed\ttrue", "vrr_top_speed\tfalse"))
        named("hgig of the signal panel is there", change = mapOf("$ONE/signal.model.tsv" to null))
        named("the ports of the signal panel is 1:2,2:0, and the stock says 1:1,2:0", change = with(FACTS, "1:2,2:0", "1:1,2:0"))
        named("the row eye is there, and its stock has no such thing", change = with(FACTS, "source_type\t4", "source_type\t0"))
        // The one angle that the stock hides over a pan-tilt head, of either type, and the shift of the screen that every model with a head has.
        val angles = with("$ONE/menu.json", "\"zoom\": {}", "\"zoom\": {}, \"zoom.move\": {}, \"keystone.angle_h\": {}, \"keystone.angle_v\": {}") + second("zoom.move", "keystone.angle_h", "keystone.angle_v")
        named("the row keystone.angle_h is there, and its stock has no such thing (support_pantilt_type)", change = angles + with(FACTS, "feature\tsupport_hfr", "feature\tsupport_pantilt_type\t1\tx\nfeature\tsupport_hfr"))
        named("the row zoom.move is missing, and its stock has it (support_pantilt_type)", change = with(FACTS, "feature\tsupport_hfr", "feature\tsupport_pantilt_type\t1\tx\nfeature\tsupport_hfr"))
        named("a [device] person_detector is missing", change = with(FACTS, "source_type\t4", "source_type\t2"))
        named("the choice of hdmi.edid is [hdmi_1_4]", change = with("$ONE/menu.json", ", \"hdmi_2_0\"", ""))
        named("Boost is there, and its stock has no such thing", "the row boost on t0002", change = with("$ONE/menu.json", "\"zoom\": {}", "\"zoom\": {}, \"boost\": {}"))
        named("[wallcolor] type is 3, and the stock says 5", change = with(FACTS, "adjust_type\t3", "adjust_type\t5"))
        named("[wallcolor] camera is not of the CameraType 6", change = with(FACTS, "camera_type\t5", "camera_type\t6"))
    }

    /** The Z6X Pro took every corner and its menu did not move: its vendor leaves the interface to SurfaceFlinger, and its base had no patch for that. */
    @Test fun keystoneThatTheBaseHasToDraw() {
        val menu = "$ONE/menu.json"
        val shown = with(menu, "\"zoom\": {}", "\"zoom\": {}, \"keystone.manual\": {}, \"zoom.digital\": {}") + second("keystone.manual", "zoom.digital")
        val away = with(menu, "\"game_menu\"", "\"off\": {\"keystone.manual zoom.digital\": {\"state\": \"adapter\", \"why\": \"the base does not bend\"}}, \"game_menu\"") + second("keystone.manual", "zoom.digital")
        val absent = with(menu, "\"game_menu\"", "\"off\": {\"keystone.manual zoom.digital\": \"no page\"}, \"game_menu\"") + second("keystone.manual", "zoom.digital")
        val vendor = with(FACTS, "hw\tcamera_type", "hw\tkeystone\tSurfaceFlinger\tkstAdjust.ini\nhw\tcamera_type") + with("$ONE/model.toml", "budget = ", "base = 'b'\nbudget = ")
        fun base(vararg patches: String) = vendor + ("image-plan/bases/b/sources.tsv" to (listOf("name\trevision", "patch/bt/1.patch\t0") + patches.map { "patch/$it\t0" }).joinToString("\n") + "\n")
        val (bare, patched) = base() to base("sf/1.patch")
        named("o0001: the row keystone.manual is there, and its base b does not bend the picture", "o0001: the row zoom.digital is there, and its base b does not bend", change = shown + bare)
        named("o0001: the row keystone.manual is off, and its base b bends the picture", "o0001: the row zoom.digital is off, and its base b bends", change = away + patched)
        for (good in listOf(shown + patched, away + bare, absent + patched, absent + bare)) named(change = good)
        // What takes corners away stays on every base: those of the stock bend the video.
        val back = arrayOf("keystone.restore", "keystone.realtime", "keystone.on_power")
        named(change = with(menu, "\"zoom\": {}", "\"zoom\": {}" + back.joinToString("") { ", \"$it\": {}" }) + second(*back) + bare)
        // A chip or the HWC bends the picture of the others, whatever their base has.
        named(change = shown + with("$ONE/model.toml", "budget = ", "base = 'b'\nbudget = "))
        named("image-plan/bases/b/sources.tsv: no such file", change = shown + vendor)
    }

    @Test fun settingsOfTheStockAgainstThoseOfTheFirstModel() {
        val more = "diff\tzoom_and_shift\tstock only\tx\ndiff\timage_ai\tZ9X only\tx\n"
        fun tree(rows: String) = with(FACTS, "tree\tabsent", rows + "tree\tabsent")
        named("picture.mode:ai is there, and the settings of its stock have no image_ai", change = tree(more))
        named(change = tree("diff\tzoom_and_shift\tstock only\tx\ndiff\tzoom_and_move\tZ9X only\tx\n"))
        named("nothing is said about the node smart_wall", change = tree("diff\tsmart_wall\tstock only\tx\n"))
        named(change = tree("diff\tsmart_wall\tstock only\tx\ngap\tsmart_wall\tnot shown\tx\n"))
    }

    @Test fun reasonForARowThatIsNotThere() {
        named("nothing is said about the row zoom on t0002: give it in features, or say in off why it is not there", change = with("$TWO/menu.json", " zoom ", " "))
        // A reason alone names a row too, and then the other models have to say something about it.
        fun off(reason: String) = with("$ONE/menu.json", "\"game_menu\"", "\"off\": {\"picture.hdr\": $reason}, \"game_menu\"") + with("$TWO/menu.json", "zoom", "zoom picture.hdr")
        named("nothing is said about the row picture.hdr on t0002", change = off("\"no page\"") - "$TWO/menu.json")
        val stock = with(FACTS, "tree\tabsent", "diff\thdr_page\tstock only\tx\ntree\tabsent") + with("vendors/v/stock-settings/nodes.tsv", "zoom\t", "picture.hdr\thdr_sheet hdr_page\tx\nzoom\t")
        named("o0001: picture.hdr is off as something that its stock does not have, and the settings of its stock have hdr_page", change = off("\"no page\"") + stock)
        named(change = off("{\"state\": \"adapter\", \"why\": \"no code\"}") + stock)
    }

    @Test fun libraryOfAHIDLInterface() {
        val tables = "vendors/v/hal-tables/one"
        fun said(library: String) = with(FACTS, "tree\tabsent", "fact\tgmpf_lib64\t$library\tx\ntree\tabsent") + with("$ONE/model.toml", "hal_family", "hal_tables = '$tables'\nhal_firmwares = 'one-v1.0.1'\nhal_family") +
            mapOf("$tables/codes.tsv" to "service\tmethod\tsignature\ta\nIGmpf\tget\t-\t1\n", "$tables/firmwares.tsv" to "firmware\tinterface\tanswer\tread\none-v1.0.1\ta\tabc\tx\n")
        named(change = said("abc"))
        named("the library of one-v1.0.1 in hal_firmwares is abc, and the stock says abd", change = said("abd"))
    }
}
