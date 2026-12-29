// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.approval

import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.texts
import org.lumen.models.readToml
import org.lumen.models.text
import org.lumen.models.texts

/** apps/store/core_permissions.tsv as one tree has it: the recipe of each model, and what the Lumen Core of each recipe asks for. */
internal class CoreTable(text: String) {
    private val rows = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
    val recipes: Map<String, String> = rows.filter { it[0] == "family" }.flatMap { row -> row.drop(2).map { it to row[1] } }.toMap()
    fun asks(recipe: String): Set<String> = rows.filter { it[0] == "perm" && it[1] == recipe }.mapTo(sortedSetOf()) { it[2] }

    companion object { const val FILE = "apps/store/core_permissions.tsv" }
}

/** One entry of Lumen Store that the button may bring out: its [id] in the lists, its [pkg], and for a Lumen Core the [recipes] of [CoreTable] whose models have it. */
internal class StoreItem(val id: String, val kind: String, val pkg: String, val recipes: Set<String>) {
    val core get() = kind == CORE
    companion object { const val MODULE = "module"; const val CORE = "core" }
}

/**
 * tools/release/store.toml: what the button may bring into Lumen Store, and the one commit of lumen-modules out of which the [modules] are built. It is a file of main, so the commit that the owner has
 * pressed the button for says all of it. The plan, the stage on the computer that publishes and the computer with the keys read it with this class.
 */
internal class StoreTable private constructor(val modules: String, val items: Map<String, StoreItem>) {
    companion object {
        const val FILE = "tools/release/store.toml"
        private val id = Regex("[a-z][a-z0-9-]{1,39}")
        private val pkg = Regex("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+")

        fun read(text: String): StoreTable {
            val said = readToml(text, FILE)
            val modules = said.text("modules").orEmpty().also { require(Button.commit.matches(it)) { "$FILE: modules is a full commit of lumen-modules" } }
            return StoreTable(modules, (said.keySet() - "modules").sorted().associateWith { name ->
                val row = requireNotNull(said.getTable(listOf(name))) { "$FILE: $name is no table" }
                val item = StoreItem(name, row.text("kind").orEmpty(), row.text("package").orEmpty(), row.texts("recipes").orEmpty().toSet())
                require(id.matches(name) && pkg.matches(item.pkg) && item.kind in setOf(StoreItem.MODULE, StoreItem.CORE)) { "$FILE: [$name] has a kind, ${StoreItem.MODULE} or ${StoreItem.CORE}, and a package" }
                require(row.keySet() == setOf("kind", "package") + if (item.core) setOf("recipes") else emptySet()) { "$FILE: [$name] says ${row.keySet().joinToString(" ")}" }
                require(item.core == item.recipes.isNotEmpty()) { "$FILE: [$name] names no recipe" }
                item
            }).also { table -> table.items.values.flatMap { it.recipes }.let { all -> require(all.toSet().size == all.size) { "$FILE: a recipe has two Lumen Cores" } } }
        }
    }
}

/**
 * What one press of the button brings into Lumen Store: [offers] says which models get each entry. With [back] the same entries are taken back for them. [commit] is that of lumen-modules.
 *
 * The words of the form are the names of modules in [StoreTable], and `core` for Lumen Core, whose entry follows from the models. It never goes along by itself.
 */
internal class StorePress private constructor(val back: Boolean, val commit: String, val offers: List<Offer>) {
    class Offer(val item: StoreItem, val models: Set<String>)
    val ids: Set<String> = offers.map { it.item.id }.toSet()
    val models: Set<String> = offers.flatMap { it.models }.toSet()
    /** The offers of Lumen Core, one build for each model. */
    val cores = offers.filter { it.item.core }

    companion object {
        /** The word of the form for Lumen Core. */
        const val CORE = "core"
        /** The words of the field version. */
        const val AUTO = "auto"
        const val BACK = "back"

        /** [os] gives a text of the commit that the button was pressed for, and [modules] one of lumen-modules at that commit of it. Null stands for a file that is not there. */
        fun of(words: List<String>, models: Collection<String>, back: Boolean, os: (String) -> String?, modules: (commit: String, file: String) -> String?): StorePress {
            fun said(file: String, text: String?) = requireNotNull(text) { "there is no $file" }
            val table = StoreTable.read(said(StoreTable.FILE, os(StoreTable.FILE)))
            val recipes = CoreTable(said(CoreTable.FILE, os(CoreTable.FILE))).recipes
            val chosen = models.toSortedSet()
            require(words.isNotEmpty() && words.toSet().size == words.size) { "the field store names what goes out, each once, such as fan or core" }
            require(chosen.isNotEmpty()) { "a press for the Store names its models" }
            val offers = words.flatMap { word ->
                if (word == CORE) {
                    val of = chosen.groupBy { model -> table.items.values.firstOrNull { recipes[model] in it.recipes } }
                    require(back || null !in of) { "${StoreTable.FILE} has no Lumen Core for ${of.getValue(null).joinToString(" ")}" }
                    return@flatMap of.mapNotNull { (item, all) -> item?.let { Offer(it, all.toSet()) } }.sortedBy { it.item.id }.also { require(it.isNotEmpty()) { "${StoreTable.FILE} has no Lumen Core for these models" } }
                }
                val item = requireNotNull(table.items[word]?.takeIf { !it.core }) { "${StoreTable.FILE} has no ${word.take(40)}. It may bring out ${(table.items.values.filter { !it.core }.map { it.id } + CORE).joinToString(" ")}" }
                val file = "apps/modules/$word/store/entry.json"
                val named = readJsonObject(said("$file in lumen-modules ${table.modules.take(12)}", modules(table.modules, file)).encodeToByteArray()).texts("models").toSet()
                val fits = chosen.filter { it in named || recipes[it] in named }.toSet()
                require(fits.isNotEmpty() && (back || fits == chosen)) { "$word is not for ${(chosen - fits).joinToString(" ")}. It is for ${named.joinToString(" ")}" }
                listOf(Offer(item, fits))
            }
            return StorePress(back, table.modules, offers)
        }
    }
}
