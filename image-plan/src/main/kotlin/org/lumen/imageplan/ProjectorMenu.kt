// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import org.lumen.models.Json

/**
 * The menu profile of a model, which its Projector reads. It is made of layers, the widest first: one for everybody, one of a family and
 * the one of the model, which says only what differs. Every layer but the widest names the one below it in its first key, `include`.
 *
 * `features` replaces a row in its place or adds one, behind the row that `after` names or at the end. `off` says why a row is not there, see [Off],
 * and takes it away with its hint if a layer below gives it. The names of several rows with a space between them share one reason, and it holds for every
 * layer above that does not give the row or say another one. `hints`, `keys` and `game_menu` are merged key by key, and null takes a key away. In `sections` a layer may
 * give the stock order of two sections. Any other key is replaced. A layer that only repeats what it inherits is refused: a copy
 * stops following the layer below it. `model` is the code of the model and `device` its folder, unless the layer of the model gives the name that its stock has.
 *
 * A `note` is for the reader of a layer: where the facts were found out. It may stand at the top, in a row and in `game_menu`, and none goes into the package.
 */
internal object ProjectorMenu {
    const val PLACE = "assets/lumen_menu/menu.json"

    private const val INCLUDE = "include"
    private const val FEATURES = "features"
    private const val AFTER = "after"
    private const val OFF = "off"
    private const val STATE = "state"
    private const val WHY = "why"
    private const val SECTIONS = "sections"
    private const val GROUPS = "groups"
    private const val HINTS = "hints"
    private const val GAME = "game_menu"
    private const val NOTE = "note"
    /** Which rows of the shared sections a layer may add. Only the widest layer says it, for a check of the old tree. */
    private const val MODEL_ROWS = "model_rows"
    private val order = listOf("schema", "device", "model", FEATURES, HINTS, "keys", GAME, SECTIONS, "pending")
    private val replaced = setOf("schema", "device", "model", NOTE, "pending")
    /** Only the layer of the model itself names the device. */
    private val ownOnly = setOf("device", "model")
    /** Merged key by key. The names here come first, in this order, and any other one stays in the order of the layers. */
    private val keyed: Map<String, List<String>> = mapOf(HINTS to emptyList<String>(), "keys" to listOf("gear_short", "gear_long", "eye_gear_short"),
        GAME to listOf("enabled", "gated", "items", "sound", "themes", "cec_detect", "vrr_top_speed"))
    private val stockOrder = setOf("keystone", "picture")
    private val sectionParts = listOf("stock", GROUPS)

    /** One file of the menu. */
    private class Layer(val name: String, val of: Map<String, Json>) {
        fun refuse(what: String): Nothing = throw IllegalArgumentException("$name: $what")
        fun demand(sound: Boolean, what: () -> String) { if (!sound) refuse(what()) }
        fun table(key: String, value: Json = of.getValue(key)): Map<String, Json> = (value as? Json.Table)?.of ?: refuse("$key is no table")
        fun text(key: String, value: Json): String = (value as? Json.Text)?.of ?: refuse("$key is no text")
    }

    /**
     * Why a model does not show a row. A text alone in `off` means [ABSENT]. Any other state is said with it: `{"state": "adapter", "why": "..."}`.
     */
    enum class Off {
        /** Its stock or its hardware has no such thing, or the model has it in another place. */ ABSENT,
        /** The projector could do it, and Lumen does not drive it there yet: code is missing, or a look at a unit. */ ADAPTER,
        /** Nobody has read the files of its stock that would say it. */ UNREAD;

        val word = name.lowercase()
    }

    data class Reason(val state: Off, val why: String)

    /** The rows that a model shows, and the reason for each other one that its layers name. */
    class Rows(val on: Set<String>, val off: Map<String, Reason>)

    /** The rows of the profile whose own layer has this [name]. */
    fun rows(name: String, read: (String) -> ByteArray): Rows {
        val off = linkedMapOf<String, Reason>()
        return Rows((merge(chain(name, read), off)[FEATURES] as? Json.Table)?.of?.keys.orEmpty(), off)
    }

    /** The text of the profile whose own layer has this [name]. [read] gives the files by their names. */
    fun text(name: String, read: (String) -> ByteArray): String = dumps(merge(chain(name, read)))

    /** Whether the finished [profile] has the game menu. */
    fun hasGameMenu(profile: ByteArray): Boolean = ((Json.parse(profile) as? Json.Table)?.of?.get(GAME) as? Json.Table)?.of?.get("enabled") == Json.Word("true")

    /** The rows that the finished [profile] shows. */
    fun rows(profile: ByteArray): Set<String> = ((Json.parse(profile) as? Json.Table)?.of?.get(FEATURES) as? Json.Table)?.of?.keys.orEmpty()

    private fun chain(name: String, read: (String) -> ByteArray): List<Layer> {
        val chain = mutableListOf<Layer>()
        var next: String? = name
        while (next != null) {
            val own: String = next
            require(chain.none { it.name == own }) { "$own: include cycle" }
            val bytes = read(own)
            val value = try { Json.parse(bytes) } catch (wrong: IllegalArgumentException) { throw IllegalArgumentException("$own: ${wrong.message}", wrong) }
            val layer = Layer(own, (value as? Json.Table)?.of ?: throw IllegalArgumentException("$own: no table"))
            val include = layer.of[INCLUDE]
            layer.demand(include == null || layer.of.keys.first() == INCLUDE) { "include must be the first key" }
            chain += layer
            next = include?.let { layer.text(INCLUDE, it) }
        }
        return chain.reversed()
    }

    /** The profile, and in [missing] the reason for each row that it does not have. */
    private fun merge(layers: List<Layer>, missing: MutableMap<String, Reason> = linkedMapOf()): Map<String, Json> {
        val folder = layers.last().name.substringBeforeLast('/').substringAfterLast('/')
        val single = mutableMapOf<String, Json>("device" to Json.Text(folder), "model" to Json.Text(folder.uppercase()))
        val tables = mutableMapOf<String, LinkedHashMap<String, Json>>()
        val sections = linkedMapOf<String, LinkedHashMap<String, Json>>()
        for ((index, layer) in layers.withIndex()) for ((key, value) in layer.of) {
            layer.demand(key !in ownOnly || index == layers.lastIndex) { "$key belongs into the layer of the model" }
            when (key) {
                INCLUDE -> Unit
                FEATURES -> features(layer, tables.getOrPut(FEATURES) { linkedMapOf() }).also { missing -= layer.table(FEATURES).keys }
                AFTER -> layer.demand(FEATURES in layer.of) { "after without features" }
                OFF -> for ((row, reason) in off(layer)) {
                    layer.demand(missing.put(row, reason) != reason) { "off $row repeats the inherited reason" }
                    tables[FEATURES]?.remove(row)
                    tables[HINTS]?.remove(row)
                }
                SECTIONS -> sections(layer, sections)
                MODEL_ROWS -> layer.demand(index == 0) { "$key is a list of the widest layer" }
                in keyed -> keys(layer, key, tables.getOrPut(key) { linkedMapOf() })
                in replaced -> layer.demand(single.put(key, value) != value) { "$key repeats the inherited value" }
                else -> layer.refuse("unknown key $key")
            }
        }
        for ((key, wanted) in keyed) {
            val table = tables[key] ?: continue
            val sorted = table.toList().sortedBy { (name, _) -> wanted.indexOf(name).let { if (it < 0) wanted.size else it } }
            table.clear()
            table.putAll(sorted)
        }
        if (layers.any { SECTIONS in it.of }) single[SECTIONS] = Json.Table(sections.mapValues { (_, own) -> Json.Table(sectionParts.filter { it in own }.associateWith { own.getValue(it) }) })
        tables[GAME]?.remove(NOTE)
        tables[FEATURES]?.replaceAll { _, row -> if (row is Json.Table && NOTE in row.of) Json.Table(row.of - NOTE) else row }
        for ((key, table) in tables) single[key] = Json.Table(table)
        return order.filter { it in single }.associateWith { single.getValue(it) }
    }

    private fun features(layer: Layer, rows: LinkedHashMap<String, Json>) {
        val own = layer.table(FEATURES)
        val after = if (AFTER in layer.of) layer.table(AFTER) else emptyMap()
        for (row in after.keys) layer.demand(row in own && row !in rows) { "after.$row: only a row that this layer adds gets a place" }
        for ((row, value) in own) {
            layer.demand(rows[row] != value) { "features.$row repeats the inherited value" }
            val anchor = after[row]?.let { layer.text("after.$row", it) }
            if (anchor == null) {
                rows[row] = value
                continue
            }
            layer.demand(anchor in rows) { "after.$row: $anchor is no row here" }
            val before = rows.toList()
            rows.clear()
            for ((name, there) in before) {
                rows[name] = there
                if (name == anchor) rows[row] = value
            }
        }
    }

    /** The rows that a layer names in `off`, each with its reason. */
    private fun off(layer: Layer): Map<String, Reason> {
        val own = if (FEATURES in layer.of) layer.table(FEATURES).keys else emptySet()
        val reasons = linkedMapOf<String, Reason>()
        for ((rows, why) in layer.table(OFF)) for (row in rows.split(' ')) {
            layer.demand(row !in own) { "off $row, a row that this layer gives" }
            layer.demand(reasons.put(row, reason(layer, row, why)) == null) { "off $row twice" }
        }
        return reasons
    }

    private fun reason(layer: Layer, row: String, said: Json): Reason {
        val more = (said as? Json.Table)?.of ?: mapOf(WHY to said)
        val why = (more[WHY] as? Json.Text)?.of.orEmpty()
        layer.demand(why.isNotBlank()) { "off $row needs its reason" }
        if (said !is Json.Table) return Reason(Off.ABSENT, why)
        val state = Off.entries.singleOrNull { Json.Text(it.word) == more[STATE] && it != Off.ABSENT }
        layer.demand(state != null && more.size == 2) { "off $row: a table has the state ${Off.ADAPTER.word} or ${Off.UNREAD.word} and its reason, and nothing else" }
        return Reason(state!!, why)
    }

    private fun sections(layer: Layer, sections: MutableMap<String, LinkedHashMap<String, Json>>) {
        for ((name, value) in layer.table(SECTIONS)) {
            layer.demand(name in stockOrder) { "sections.$name: only the stock order of ${stockOrder.joinToString(" and ")} is data of a model" }
            val own = sections.getOrPut(name) { linkedMapOf() }
            for ((part, said) in layer.table("sections.$name", value)) {
                layer.demand(part in sectionParts) { "sections.$name.$part: unknown" }
                layer.demand(own.put(part, said) != said) { "sections.$name.$part repeats the inherited one" }
            }
        }
    }

    private fun keys(layer: Layer, key: String, table: MutableMap<String, Json>) {
        for ((name, value) in layer.table(key)) {
            if (value == Json.Word("null")) layer.demand(table.remove(name) != null) { "$key.$name: null takes an inherited key away, and there is none" }
            else layer.demand(table.put(name, value) != value) { "$key.$name repeats the inherited value" }
        }
    }

    /** One feature and one group of a stock order per line, and any other key on a line of its own. */
    private fun dumps(profile: Map<String, Json>): String = profile.entries.joinToString(",\n", "{\n", "\n}\n") { (key, value) ->
        val name = Json.Text(key).line()
        val table = (value as? Json.Table)?.of.orEmpty()
        when {
            key == FEATURES && table.isNotEmpty() -> table.entries.joinToString(",\n", "  $name: {\n", "\n  }") { (row, own) -> "    ${Json.Text(row).line()}: ${own.line()}" }
            key == SECTIONS && table.isNotEmpty() -> table.entries.joinToString(",\n", "  $name: {\n", "\n  }") { (section, own) ->
                (own as Json.Table).of.entries.joinToString(",\n", "    ${Json.Text(section).line()}: {\n", "\n    }") { (part, said) ->
                    if (part == GROUPS && said is Json.Row) said.of.joinToString(",\n", "      \"$GROUPS\": [\n", "\n      ]") { "        ${it.line()}" }
                    else "      ${Json.Text(part).line()}: ${said.line()}"
                }
            }
            else -> "  $name: ${value.line()}"
        }
    }
}
