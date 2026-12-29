// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.modelrules

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import org.lumen.imageplan.ProjectorMenu
import org.lumen.imageplan.profile.AppTables
import org.lumen.imageplan.profile.ModelMenus
import org.lumen.imageplan.items
import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.textOrNull
import org.lumen.models.Model
import org.lumen.models.Verdict
import org.lumen.models.words

/** The finished menu of a model. */
internal class Menu(text: String) {
    private val of = readJsonObject(text.encodeToByteArray())
    private val features = of["features"] as? JsonObject ?: JsonObject()
    private val game = of["game_menu"] as? JsonObject ?: JsonObject()
    operator fun contains(row: String) = features.has(row)
    /** The choices of a row, none if the menu does not have it. */
    fun options(row: String): List<String> = words((features[row] as? JsonObject)?.get("options"))
    val gameItems: List<String> get() = words(game["items"])
    val topSpeedOnly: Boolean get() = game["vrr_top_speed"] == JsonPrimitive(true)
    private fun words(value: JsonElement?): List<String> = value.items().mapNotNull { it.textOrNull() }
}

/**
 * What somebody has read in the official firmware of a model, `stock.tsv` and `stock/v*.tsv` in its folder and in those of its families: kind, key, value, evidence.
 * A `fact` is about the model or about one firmware, a `tree` or `node` about the settings app of the stock, a `diff` about a node that the Z9X has not, a `gap` is a node that
 * Lumen does not offer and says so, `feature` is a line of its feature.xml and `hw` one of its hardware files.
 */
internal class StockFacts(files: RuleFiles, model: Model) {
    private class Fact(val kind: String, val key: String, val values: List<String>)

    /** One file about one firmware, or what is not said about a certain one. The nearest folder comes first. */
    private val documents: List<List<Fact>> = (listOf(model.own) + model.families).map { it.path }.flatMap { folder -> listOf("$folder/stock.tsv").filter { files.text(it) != null } + files.all(folder, "stock").filter { it.endsWith(".tsv") } }
        .map { name -> files.rows(name).map { row -> if (row.size < 3 || row[0] !in kinds) throw RuleBroken("$name: \"${row.joinToString(" ")}\" is no kind, key, value and evidence") else Fact(row[0], row[1], row.drop(2)) } }
    private val all = documents.flatten()

    val none: Boolean get() = all.isEmpty()
    fun first(kind: String, key: String): String? = all.firstOrNull { it.kind == kind && it.key == key }?.values?.first()
    fun fact(key: String): String? = first("fact", key)
    /** The second value of a node of the settings app, which has its choices. */
    fun choices(tree: String): List<String>? = all.firstOrNull { it.kind == "tree" && it.key == tree }?.values?.getOrNull(1)?.let(::words)
    fun values(kind: String, key: String): List<String> = all.filter { it.kind == kind && it.key == key }.map { it.values.first() }
    fun keys(kind: String, value: String? = null): Set<String> = all.filter { it.kind == kind && (value == null || it.values.first() == value) }.map { it.key }.toSet()

    /** The facts about each firmware by its version, which its file has as its fingerprint or in plain words. */
    val firmware: Map<String, Map<String, String>> = values("fact", "firmware").associateWith { emptyMap<String, String>() } + documents.mapNotNull { rows ->
        val facts = rows.filter { it.kind == "fact" }.associate { it.key to it.values.first() }
        (facts["fingerprint"]?.let { it.split('/')[4].substringBefore(':') } ?: facts["firmware"])?.let { it to facts }
    }

    private companion object { val kinds = setOf("fact", "tree", "node", "diff", "gap", "feature", "hw") }
}

/**
 * A menu shows what the stock of the model has, and says of everything else why it is off. Every rule ties a piece of the profile to a fact, so a row that the stock does not have and
 * one that got lost are both found. A model without facts of its own is asked by the tables of its maker alone.
 */
internal class StockRules(private val files: RuleFiles, private val menus: ModelMenus, private val firmware: AppFirmware) {
    private class Line(val row: List<String>) { operator fun get(at: Int) = row.getOrElse(at) { "" } }

    /** What somebody has written down about the settings app of a maker, in [folder]. */
    private inner class Settings(folder: String) {
        /** The rainbow reduction by model and code. */
        val rainbows = "$folder/anti_rbe.tsv"
        val rainbow = files.rows(rainbows).map(::Line).groupBy { it[0] }
        /** Whether the stock keeps its contrast for each input and picture mode, by code. */
        val holds = "$folder/pq_hold.tsv"
        val contrast = files.rows(holds).associate { it[0] to it[2] }
        /** The nodes behind a row of the menu. */
        val nodes = files.rows("$folder/nodes.tsv").map { it[0] to words(it[1]) }
    }
    private val known = HashMap<String, Settings?>()

    /** Null for a maker without these tables. The menu alone answers for its models. */
    private fun settings(model: Model): Settings? = "vendors/${model.vendor}/$SETTINGS".let { folder -> known.getOrPut(folder) { if (files.text("$folder/anti_rbe.tsv") == null) null else Settings(folder) } }

    fun faults(model: Model): List<String> {
        // Without a menu nobody has read the stock of the model yet.
        val rows = menus.of(model) ?: return casting(model, null).map { "${model.id}: $it" }
        val menu = Menu(ProjectorMenu.text("devices/${model.id}/menu.json") { files.need(it).encodeToByteArray() })
        val facts = StockFacts(files, model)
        return (casting(model, rows.on) + rainbow(model, menu) + contrast(model, menu) + if (facts.none) emptyList() else profile(model, facts) + restore(model, facts) + start(model, facts) + choices(facts, menu) + tree(facts, menu, rows, settings(model)?.nodes.orEmpty()) + features(model, facts, menu) + corners(model, facts, rows)).map { "${model.id}: $it" }
    }

    /** To be asked behind all models. */
    fun unused(models: List<Model>): List<String> = models.mapNotNull(::settings).distinct().flatMap { tables ->
        (tables.rainbow.keys - models.map { it.id }.toSet()).map { "${tables.rainbows}: there is no model $it" } + (tables.contrast.keys - models.flatMap { it.codes }.toSet()).map { "${tables.holds}: no model has the code $it" }
    }

    /** Every model says of each row that any of them names whether it has it, or why not. To be asked behind all models. */
    fun unanswered(models: List<Model>): List<String> {
        val said = models.mapNotNull { model -> menus.of(model)?.let { model.id to it.on + it.off.keys } }
        return said.flatMap { it.second }.distinct().mapNotNull { row ->
            val silent = said.filter { row !in it.second }.map { it.first }
            if (silent.isEmpty()) null else "nothing is said about the row $row on ${silent.joinToString(" ")}: give it in features, or say in off why it is not there"
        }
    }

    private fun same(what: String, profile: Any?, stock: Any?): List<String> = if (profile == stock) emptyList() else listOf("$what is $profile, and the stock says $stock")
    private fun shown(what: String, has: Boolean, stock: Boolean, why: String): List<String> = if (has == stock) emptyList() else listOf("$what is ${if (has) "there, and its stock has no such thing" else "missing, and its stock has it"} ($why)")

    /** Every model has both receivers for the screen of a phone. That of Android is part of the image, the one of Apple comes from the Store. */
    private fun casting(model: Model, rows: Set<String>?): List<String> = listOf("LumenMiracast", "LumenWifiP2pOverlay").filter { it !in model.apps }.map { "[device] apps has no $it, so no phone can show its screen" } +
        (if (rows == null) emptyList() else listOf("airplay", "miracast").filter { model["cast", it] != "1" }.map { "[cast] $it is not '1'" } + listOf("mirroring", "settings.casting").filter { it !in rows }.map { "the menu has no row $it" })

    private fun rainbow(model: Model, menu: Menu): List<String> {
        val table = settings(model) ?: return emptyList()
        val rows = table.rainbow[model.id].orEmpty()
        val lost = model.codes.filter { code -> rows.none { it[1] == code } }.map { "${table.rainbows} has no row for $it" }
        // Stock shows the switch only with both: the node in the tree of its settings and the line in its feature.xml.
        val has = rows.associate { it[1] to (it[3] == "yes" && it[4] == "true") }
        val modes = rows.any { it[7] == "yes" }
        val own = files.text("devices/${model.id}/hal/model_features.tsv")?.let { files.rows("devices/${model.id}/hal/model_features.tsv") }?.associate { it[0] to words(it.getOrElse(1) { "" }) }
        val hidden = own?.let { table -> has.filter { (code, stock) -> (ANTI in table[code].orEmpty()) == stock }.map { (code, stock) -> "hal/model_features.tsv ${if (stock) "hides" else "does not hide"} $ANTI on $code" } }.orEmpty()
        val calls = if (!AppTables.asksFirmware(model)) emptyList() else has.filterKeys { it in model.codes }.flatMap { (code, stock) -> model.stocks.filter { firmware.offered(RAINBOW, code, it) != stock }.map { "GmpfFirmware ${if (stock) "does not offer" else "offers"} $RAINBOW on $code $it" } }
        return lost + shown("the row $RAINBOW", RAINBOW in menu, has.values.any { it }, table.rainbows) + shown("the row ${RAINBOW}_mode", "${RAINBOW}_mode" in menu, modes, table.rainbows) + hidden + calls
    }

    /** Lumen offers one value for all inputs and picture modes where the model has a setting that it can hold, and on the MT9681 only if its stock keeps a value for each of them. */
    private fun contrast(model: Model, menu: Menu): List<String> {
        val holds = held.any { it in menu }
        if (!AppTables.asksFirmware(model)) return if (CONTRAST in menu && !holds) listOf("the row $CONTRAST is there, and the menu has none of ${held.joinToString(", ")}") else emptyList()
        val table = settings(model) ?: return emptyList()
        return model.codes.flatMap { code ->
            val stock = table.contrast[code] ?: return@flatMap listOf("${table.holds} has no row for $code")
            shown("the row $CONTRAST", CONTRAST in menu, stock == "yes" && holds, table.holds)
        }
    }


    private fun profile(model: Model, facts: StockFacts): List<String> {
        val stocks = model.stocks
        // Only a maker whose remotes somebody has written down has the table.
        val voice = facts.fact("vendor_remotes")?.let(::words).orEmpty().let { ids ->
            val remotes = if (ids.isEmpty()) emptyList() else files.rows("vendors/${model.vendor}/remotes/remotes.tsv")
            ids.filter { id -> remotes.none { it[remotes.first().indexOf("vid_pid")] == id && it[remotes.first().indexOf("stock")].split(',').containsAll(model.codes) } }
        }
        // The version name comes first in the package of the stock.
        val phone = facts.firmware[stocks.first()]?.get("vcontrol")?.let { words(it).take(2).reversed() }
        return same("[device] vendor_firmware", stocks.sorted(), facts.firmware.keys.sorted()) + (facts.fact("code")?.let { if (it in model.codes) emptyList() else listOf("[device] models has no $it, whose stock was read") }.orEmpty()) +
            (facts.fact("product")?.let { same("[device] product", model[Model.DEVICE, "product"], it) }.orEmpty()) + voice.map { "remotes.tsv does not say that the stock of ${model.codes.joinToString(" ")} has the remote $it" } +
            (phone?.let { same("[device] phone_remote", words(model[Model.DEVICE, "phone_remote"].orEmpty()).take(2), it) }.orEmpty()) +
            facts.firmware.flatMap { (stock, said) -> said["gmpf_hash"]?.let { hash -> model.codes.flatMap { same("the hash that the app expects on $it $stock", firmware.hash(it, stock), hash) } }.orEmpty() } +
            (facts.fact("gmpf_lib64")?.let { library -> same("the library of ${model.hal?.firmwares?.first()?.name} in hal_firmwares", model.hal?.firmwares?.first()?.answer, library) }.orEmpty())
    }

    /** The way back to the stock: one file of the vendor for each version, with the name that this projector takes. */
    private fun restore(model: Model, facts: StockFacts): List<String> {
        val name = facts.fact("update_bin") ?: facts.fact("restore_bin") ?: return emptyList()
        val stocks = model.stocks
        val offered = words(model["catalog", "restore_files"] ?: return emptyList()).map { it.split(':', limit = 3) }
        val wrong = offered.filter { it.size != 3 || it[0] !in stocks || !it[2].endsWith("/$name") || facts.fact("folder")?.let { folder -> folder in it[2] } == false }
        val ways = words(model.waysBack).associate { way -> way.substringBefore(':') to way.substringAfter(':').split(',').associate { it.substringBefore('>') to it.substringAfter('>') } }
        return wrong.map { "[catalog] restore_files: ${it.joinToString(":")} is not $name of a stock of this model" } +
            model.codes.flatMap { code -> same("[catalog] restore_stock of $code", ways[code]?.keys?.sorted(), stocks.sorted()) + ways[code].orEmpty().values.filter { to -> offered.none { it[0] == to } }.map { "[catalog] restore_stock of $code goes back to $it, which has no file" } }
    }

    /**
     * Where the stock cannot start a trial, Lumen OS Live does it out of a kernel that the signed list names in `[start]`, and out of no other one. So the kernel of each stock on which a code of the
     * model may at least try Lumen OS stands there. A model without that table is started by its stock.
     */
    private fun start(model: Model, facts: StockFacts): List<String> {
        val named = words(model[Model.START, "kernels"] ?: return emptyList())
        val open = model.release.install.filter { it.verdict != Verdict.REFUSE }.map { it.stock }.toSet()
        return facts.firmware.filterKeys { it in open }.mapNotNull { (stock, said) -> said["kernel_sha256"]?.takeIf { it !in named }?.let { "[start] kernels has no $it, the kernel of $stock, and [release] install does not refuse that stock" } }
    }

    private fun choices(facts: StockFacts, menu: Menu): List<String> = listOf("iris" to "picture.iris", "memc" to "picture.memc", "color_temp" to "picture.color_temp", "picture_modes" to "picture.mode").flatMap { (tree, row) ->
        // The Dolby Vision pair is in the list only while Dolby Vision plays, and has nodes of its own.
        facts.choices(tree)?.let { stock -> same("the choice of $row", menu.options(row).filter { it != "dv_bright" && it != "dv_dark" }, stock) }.orEmpty()
    } + facts.values("tree", "absent").filter { it in menu }.map { "the row $it is there, and the settings of its stock have no such node" }

    /** Against the settings of the Z9X, whose [nodes] are in nodes.tsv. */
    private fun tree(facts: StockFacts, menu: Menu, rows: ProjectorMenu.Rows, nodes: List<Pair<String, List<String>>>): List<String> {
        val (more, less) = facts.keys("diff", "stock only") to facts.keys("diff", "Z9X only")
        if (more.isEmpty() && less.isEmpty()) return emptyList()
        val shown = nodes.filter { (what, _) -> what.substringBefore(':') in menu && (':' !in what || what.substringAfter(':') in menu.options(what.substringBefore(':'))) }
        val absent = nodes.filter { (what, any) -> rows.off[what]?.state == ProjectorMenu.Off.ABSENT && any.any(more::contains) }
        return shown.filter { (_, any) -> any.none { it in more || it !in less } }.map { (what, any) -> "$what is there, and the settings of its stock have no ${any.joinToString(" or ")}" } +
            absent.map { (what, any) -> "$what is off as something that its stock does not have, and the settings of its stock have ${any.first(more::contains)}" } +
            (more - nodes.flatMap { it.second }.toSet() - facts.keys("gap")).map { "nothing is said about the node $it of its stock: offer it, or write it down as a gap" }
    }

    private fun features(model: Model, facts: StockFacts, menu: Menu): List<String> {
        if (facts.keys("feature").isEmpty() || facts.keys("tree").isEmpty()) return emptyList()
        fun said(key: String) = facts.first("feature", key) ?: "-"
        fun on(key: String) = said(key) in setOf("true", "1")
        val signal = signal(model)
        val rows = listOf("support_elder_color" to "eye.elder_color", "support_dolby_vision" to "picture.dv_screen.size", "support_optical_zoom" to "zoom").flatMap { (key, row) -> shown("the row $row", row in menu, on(key), key) }
        val options = listOf(Triple("support_dolby_vision", "picture.mode", "dv_bright"), Triple("support_dolby_vision", "picture.mode", "dv_dark"), Triple("support_dts_vx_effect", "sound.enhancement", "dts_vx"))
            .flatMap { (key, row, option) -> shown("$option of $row", option in menu.options(row), on(key), key) }
        val lines = listOf("support_filmmaker" to "filmmaker", "support_imax" to "imax", "support_amd_free_sync_premium" to "freesync", "hgig_mode" to "hgig", "support_dolby_vision" to "dv_mode").flatMap { (key, item) -> shown("$item of the signal panel", item in signal, on(key), key) }
        // The page that moves the picture belongs to every model with a head. Others have it too.
        val moves = if (on("support_pantilt_type")) shown("the row zoom.move", "zoom.move" in menu, true, "support_pantilt_type") else emptyList()
        // The dialog of the level angles has the vertical one alone where the projector stands on a pan-tilt head, whatever its type.
        val head = if (said("support_pantilt_type") in setOf("0", "-")) emptyList() else shown("the row keystone.angle_h", "keystone.angle_h" in menu, false, "support_pantilt_type")
        // Each version of the stock can say it in another way, and the menu keeps the strictest for a unit whose own file cannot be read.
        val speed = on(SPEED) || facts.firmware.values.any { it["vrr_top_speed"] in setOf("true", "1") }
        val detector = said("support_human_detect_source_type")
        val eye = if (detector == "0") shown("the row eye", "eye" in menu, false, "support_human_detect_source_type") else if (said("support_human_detect_type") == "1") same("the choice of eye", menu.options("eye"), listOf("off", "on")) else emptyList()
        return rows + options + lines + moves + head + eye + shown("the original frame of picture.memc", "original" in menu.options("picture.memc"), said("real_cinema_mode") !in setOf("-", "0", "false"), "real_cinema_mode") +
            shown("hfr of the game menu", "hfr" in menu.gameItems, on("support_hfr"), "support_hfr") + same("vrr_top_speed of the game menu", menu.topSpeedOnly, speed) +
            // Lumen has no row for the optical output of the MIRA projectors.
            (if (on("support_spdif")) emptyList() else shown("spdif of sound.output", "spdif" in menu.options("sound.output"), false, "support_spdif")) +
            (if (said("support_brightness_boost") in setOf("0", "-")) shown("Boost", "boost" in menu || "boost" in menu.options("picture.mode"), false, "support_brightness_boost") else emptyList()) +
            (if (said("edid_2_version_val") == "1") same("the choice of hdmi.edid", menu.options("hdmi.edid"), listOf("hdmi_1_4", "hdmi_2_0")) else emptyList()) +
            shown("a [device] person_detector", model[Model.DEVICE, "person_detector"] != null, detector !in setOf("0", "4"), "support_human_detect_source_type") +
            (facts.first("hw", "hdmi_map")?.let { same("the ports of the signal panel", ports.find(signal["hdmi_format"].orEmpty())?.groupValues?.get(1), it) }.orEmpty()) + wall(model, facts, ::said)
    }

    /**
     * Where the vendor leaves the keystone to SurfaceFlinger, the base of Android has to bend the picture (lineage/patches/sf). On a base without the patch the vendor takes every corner and the interface
     * stays as it is, so the rows that set corners go. As soon as a base with it is recorded they come back. The reset and the switches of what the vendor starts by itself are none of them: its store has corners and
     * switches of the stock too, and they bend its video plane.
     */
    private fun corners(model: Model, facts: StockFacts, rows: ProjectorMenu.Rows): List<String> {
        if (facts.first("hw", "keystone") != "SurfaceFlinger") return emptyList()
        val base = model.image("base")
        val bends = files.rows("image-plan/bases/$base/sources.tsv").any { it[0].startsWith("patch/sf/") }
        return if (bends) bent.filter { rows.off[it]?.state == ProjectorMenu.Off.ADAPTER }.map { "the row $it is off, and its base $base bends the picture (patch sf): give the row back, also in hal/model_features.tsv" }
        else bent.filter { it in rows.on }.map { "the row $it is there, and its base $base does not bend the picture: it is built without the patch sf" }
    }

    private fun wall(model: Model, facts: StockFacts, said: (String) -> String): List<String> = same("[wallcolor] type", model["wallcolor", "type"], said("support_wall_color_adjust_type")) +
        same("[wallcolor] ambient_light", model["wallcolor", "ambient_light"], said("support_ambient_light").replace("-", "false")) +
        (facts.first("hw", "camera_type")?.let { type -> if (model["wallcolor", "camera"].orEmpty().startsWith("CameraType $type,")) emptyList() else listOf("[wallcolor] camera is not of the CameraType $type of its stock") }.orEmpty())

    /** The lines of the signal panel with their second cell. The own table of a model takes one away with a minus. */
    private fun signal(model: Model): Map<String, String> = listOfNotNull(model.file("signal.tsv"), model.file("signal.model.tsv")).flatMap(files::rows).filter { it[0] != "item" }
        .fold(emptyMap()) { rows, row -> if (row[0].startsWith("-")) rows - row[0].drop(1) else rows + (row[0] to row.getOrElse(1) { "" }) }

    private companion object {
        const val SETTINGS = "stock-settings"
        const val RAINBOW = "picture.anti_rbe"
        const val ANTI = "ANTI_RBE"
        const val CONTRAST = "picture.keep_contrast"
        const val SPEED = "support_vrr_only_at_top_speed"
        /** The rows with which the user sets the four corners. */
        val bent = listOf("ak_now", "fit_now", "manual", "rotation").map { "keystone.$it" } + "zoom.digital"
        val held = listOf("picture.ai_contrast", "picture.dynamic_black", "picture.db_page", "picture.local_contrast", "picture.dynamic_contrast")
        val ports = Regex("ports=([0-9:,]+)")
    }
}
