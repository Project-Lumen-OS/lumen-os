// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

import org.lumen.models.Json

/**
 * Keeps the one menu of all models from growing copies. ProjectorMenu merges the layers of one model and refuses a layer that repeats what it
 * inherits. This looks at the layers of all models together, and at the Java sources of the menu and of the vendor interfaces.
 */
internal class MenuGuard(private val checkout: Checkout, private val folders: ModelFolders) {
    private class Layer(val name: String, val of: Map<String, Json>) {
        val below: String? = (of["include"] as? Json.Text)?.of
        fun table(key: String): Map<String, Json> = (of[key] as? Json.Table)?.of.orEmpty()
        /** The rows that it says to be missing. Some of them share a reason. */
        val off: Set<String> get() = table("off").keys.flatMap { it.split(' ') }.toSet()
        fun rows(key: String): List<String> = (of[key] as? Json.Row)?.of.orEmpty().filterIsInstance<Json.Text>().map { it.of }
    }

    private val layers = sortedMapOf<String, Layer>()

    private fun layer(name: String): Layer = layers.getOrPut(name) {
        val table = atLine(name) { Json.parse(checkout.bytes(name)) } as? Json.Table ?: refuse("$name: no table")
        Layer(name, table.of)
    }

    /** The layers of a model from the widest to its own one. */
    private fun chain(own: String): List<Layer> {
        val chain = mutableListOf(layer(own))
        while (true) chain += layer(chain.last().below ?: return chain.reversed()).also { if (it in chain) refuse("${it.name}: include cycle") }
    }

    fun problems(): List<String> {
        val problems = mutableListOf<String>()
        val chains = checkout.entries("devices").filter { folders.isModel(it) && checkout.isFile("devices/$it/menu.json") }.associateWith { chain("devices/$it/menu.json") }
        for ((model, chain) in chains) {
            if (chain.first().name != BASE) problems += "devices/$model/menu.json: the menu of a model begins at $BASE, this one at ${chain.first().name}"
            // beside its families, what projectors of several makers have in common lies with the widest layer
            val family = folders.of(model).drop(1) + BASE.substringBeforeLast('/')
            for (layer in chain.drop(1).dropLast(1)) if (layer.name.substringBeforeLast('/') !in family) problems += "devices/$model/menu.json: builds on ${layer.name}, and that is no family of the model"
        }
        problems += unknown() + unread() + wrongPlaces(chains.values) + copies() + handled()
        return problems
    }

    /** A row that the menu does not have. With one of them a projector shows no menu at all. */
    private fun unknown(): List<String> {
        val known = ids.map { it.groupValues[2] }.toSet()
        return layers.values.flatMap { layer ->
            val named = listOf("features", "hints").flatMap { layer.table(it).keys } + layer.off + layer.table("sections").values.flatMap { inOrder((it as? Json.Table)?.of?.get("groups")) }
            named.distinct().filter { it !in known }.map { "${layer.name}: the menu has no row $it, see $IDS" }
        }
    }

    /** The order of a page without the place where it was read. The app takes no such menu, and a new model would inherit the gap from its family. */
    private fun unread(): List<String> = layers.values.flatMap { layer ->
        layer.table("sections").filterValues { it is Json.Table && "groups" in it.of && "stock" !in it.of }.keys.map { "${layer.name}: sections.$it has an order of its own, and no \"stock\" that says where it was read" }
    }

    /** The rows in the order of a section, and those on the pages in it. */
    private fun inOrder(groups: Json?): List<String> = (groups as? Json.Row)?.of.orEmpty().flatMap { ((it as? Json.Table)?.of?.get("rows") as? Json.Row)?.of.orEmpty() }.flatMap { row ->
        when (row) {
            is Json.Text -> listOf(row.of)
            is Json.Table -> listOf((row.of["page"] as? Json.Text)?.of ?: row.line()) + inOrder(row.of["groups"])
            else -> listOf(row.line())
        }
    }

    /** A row that every model shows belongs into the widest layer. A model without it says so with `off`. */
    private fun wrongPlaces(chains: Collection<List<Layer>>): List<String> {
        val shared = sharedRows() - layer(BASE).rows("model_rows").toSet()
        return layers.values.filter { it.name != BASE }.flatMap { layer ->
            val inherited = mutableSetOf<String>()
            for (wider in chains.first { layer in it }.takeWhile { it != layer }) inherited += wider.table("features").keys - wider.off
            (layer.table("features").keys.filter { it in shared } - inherited).map { "${layer.name}: adds $it, a row of all models. It belongs into $BASE" }
        }
    }

    /** Two layers on the same one that say the same. */
    private fun copies(): List<String> {
        val said = layers.values.flatMap { layer ->
            val single = listOf("features", "hints", "keys", "game_menu").flatMap { key -> layer.table(key).filterValues { it != Json.Word("null") }.map { (name, value) -> "$key.$name" to value } }
            val orders = layer.table("sections").mapNotNull { (name, section) -> (section as? Json.Table)?.of?.get("groups")?.let { "sections.$name.groups" to it } }
            (single + orders).map { (what, value) -> Triple(layer.below, what, value) to layer.name }
        }
        return said.groupBy({ it.first }) { it.second }.filterValues { it.size > 1 }.map { (what, names) -> "${names.joinToString(" and ")} say the same about ${what.second}. Move it into a layer below both" }
    }

    /** The rows of the shared sections and of the modules, by the sources of the menu. */
    private fun sharedRows(): Set<String> {
        val menu = checkout.text(SPEC)
        val ids = ids.associate { it.groupValues[1] to it.groupValues[2] }
        val rows = sections.flatMap { constants(menu, "section($it,", "))") } + moduleRows
        return rows.map { ids[it] ?: refuse("$IDS: no row $it, which $SPEC has") }.toSet()
    }

    /** The name, the id and the facts of every row, each on a line of its own. */
    private val ids by lazy { Regex("(?m)^\\s+([A-Z][A-Z0-9_]*)\\(\"([a-z0-9_.]+)\", FeatureKind\\.[A-Z]+(.*)$").findAll(checkout.text(IDS)).toList() }

    /** The rows that the app keeps itself on every model. The volume is one that no profile names. */
    private val moduleRows by lazy {
        ids.filter { own.containsMatchIn(it.groupValues[3]) && "Trait.EVERY_MODEL" !in it.groupValues[3] }.map { it.groupValues[1] }.toSet().ifEmpty { refuse("$IDS: no row of a module") }
    }

    private fun constants(text: String, from: String, to: String): List<String> {
        val start = text.indexOf(from)
        val end = text.indexOf(to, maxOf(start, 0))
        if (start < 0 || end < 0) refuse("$SPEC: no part \"$from\"")
        return Regex("FeatureId\\.([A-Z0-9_]+)").findAll(text.substring(start, end)).map { it.groupValues[1] }.toList()
    }

    /** A vendor interface that handles a row of a module itself. */
    private fun handled(): List<String> {
        val rows = Regex("FeatureId\\.(${moduleRows.joinToString("|")})\\b|case (${moduleRows.joinToString("|")}):")
        return (listOf("apps/LumenProjector") + checkout.entries("vendors").map { "vendors/$it/hal" }).filter(checkout::isFolder).flatMap { checkout.files(it).values }.filter { it.endsWith(".java") && "/src/" in it }.flatMap { file ->
            val text = checkout.text(file)
            if ("org.lumen.menu.FeatureId" !in text && "package org.lumen.menu" !in text) emptyList()
            else rows.findAll(text).map { found -> found.groupValues.drop(1).first { it.isNotEmpty() } }.distinct().map { "$file: handles the row $it, which belongs to a module" }.toList()
        }
    }

    companion object {
        const val BASE = "devices/_menu/base.menu.json"
        const val SPEC = "apps/core/lumen-menu/src/org/lumen/menu/MenuSpec.java"
        const val IDS = "apps/core/lumen-menu/src/org/lumen/menu/FeatureId.java"
        private val sections = listOf("GENERAL", "DEVELOPER", "NETWORK", "SOURCE", "BLUETOOTH")
        private val own = Regex("Trait\\.OWN(_SCREEN)?\\b")
    }
}
