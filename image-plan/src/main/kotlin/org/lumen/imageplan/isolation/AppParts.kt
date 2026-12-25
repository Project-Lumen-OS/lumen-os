// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.isolation

import org.lumen.imageplan.ProjectorMenu
import org.lumen.imageplan.apprules.AppTree
import org.lumen.imageplan.appsource.AppManifest
import org.lumen.imageplan.appsource.AppModule
import org.lumen.imageplan.appsource.Assembler
import org.lumen.imageplan.appsource.Checkout
import org.lumen.imageplan.appsource.ManifestParts
import org.lumen.imageplan.appsource.ModelFolders
import org.lumen.imageplan.appsource.Part
import org.lumen.imageplan.appsource.Pattern
import org.lumen.imageplan.appsource.Recipe
import org.lumen.imageplan.appsource.Recipes
import org.lumen.imageplan.digest
import org.lumen.imageplan.profile.TreeModel

/**
 * The optional parts of the apps: the folders that a recipe takes with `parts`, the tables `<folder>.features`, and the module with the game menu.
 *
 * A model needs a part whose table names a row of the menu (`row:NAME`) if its menu shows that row, and any other part if the recipe of its app names it. The table of an adapter speaks for the
 * shared part of the same name too. An app has a file of a
 * part if it comes from there or is the same byte for byte, and a component if its manifest declares it.
 */
internal class AppParts(private val checkout: Checkout, images: List<ModelImage>) : Side {
    /** [files] are the names in an app with those in the checkout. */
    private class Piece(val part: String, val rows: Set<String>, val files: Map<String, String>)

    private val folders = ModelFolders(checkout)
    private val recipes = Recipes(checkout, folders)
    private val tables = HashMap<String, List<Piece>>()
    private val made = HashMap<Pair<String, String>, Recipe>()

    /** Every part that some app could have. */
    private val pieces: List<Piece> = images.flatMap { image -> image.packages.flatMap { offered(recipe(it, image)) } }.distinct()
    private val byOrigin: Map<String, Pair<Piece, String>> = pieces.flatMap { piece -> piece.files.entries.filter { !it.key.startsWith(ManifestParts.PLACE) }.map { (name, from) -> from to (piece to name) } }.toMap()
    private val byBytes: Map<String, Pair<Piece, String>> by lazy { byOrigin.entries.associate { (from, own) -> digest(checkout.bytes(from)) to own } }
    private val components: Map<String, Item> = pieces.flatMap(::declared).associateBy { it.name }

    /** Whether the file [origin] of the checkout is of an optional part. */
    fun optional(origin: String): Boolean = origin in byOrigin

    private fun recipe(tree: AppTree, image: ModelImage): Recipe = made.getOrPut(tree.recipe to image.id) { recipes.read(tree.recipe, image.id) }

    /** The parts in the folders of this recipe, taken or not. */
    private fun offered(recipe: Recipe): List<Piece> = (recipe.parts.filterIsInstance<Part.Folder>().map { it.from } + listOfNotNull(recipe.top?.text)).distinct().flatMap(::table) +
        recipe.parts.filterIsInstance<Part.Optional>().flatMap { folders(it.from) } + recipe.parts.filterIsInstance<Part.Module>().filter { it.from == GAME }.flatMap { table(GAME) }

    private fun belongs(name: String) = Assembler.isProduct(name) || name.startsWith(ManifestParts.PLACE)
    private fun folders(folder: String): List<Piece> = tables.getOrPut("$folder/") { Assembler.partsOf(checkout, folder).map { (part, files) -> Piece(part, emptySet(), files.filterKeys(::belongs)) } }

    private fun table(folder: String): List<Piece> = tables.getOrPut(folder) {
        if (folder == GAME) return@getOrPut listOf(Piece(MENU, emptySet(), AppModule.read(checkout, folder).files(emptyList()).filterKeys(Assembler::isProduct)))
        val table = "$folder.features".takeIf(checkout::isFile) ?: return@getOrPut emptyList()
        checkout.lines(table).groupBy({ it.words.first() }) { it.words.drop(1) }.map { (part, said) ->
            val (rows, names) = said.flatten().partition { it.startsWith(Assembler.ROW) }
            val patterns = names.map(::Pattern)
            Piece(part, rows.map { it.removePrefix(Assembler.ROW) }.toSet(), checkout.files(folder).filterKeys { name -> belongs(name) && patterns.any { it.means(name) } })
        }
    }

    /** What the files of a part are for whoever looks at the finished app. */
    private fun items(piece: Piece): List<Item> = piece.files.keys.filterNot { it.startsWith(ManifestParts.PLACE) }.map { item(piece, it) } + declared(piece)
    private fun item(piece: Piece, name: String) = Item(if (name.startsWith("src/")) Kind.CLASS else Kind.RESOURCE, piece.part, name)
    private fun declared(piece: Piece) = piece.files.filterKeys { it.startsWith(ManifestParts.PLACE) }.values.flatMap { from -> AppManifest(from, checkout.bytes(from)).components.map { Item(Kind.COMPONENT, piece.part, it.type) } }

    override fun needs(image: ModelImage): Map<Item, String> = image.packages.flatMap { tree ->
        val recipe = recipe(tree, image)
        val menu = recipe.parts.filterIsInstance<Part.Menu>().firstOrNull()?.let { ProjectorMenu.text(it.from, checkout::bytes).encodeToByteArray() }
        val shown = menu?.let(ProjectorMenu::rows).orEmpty()
        val offered = offered(recipe).filter { it.part != MENU }
        val rows = offered.groupBy({ it.part }) { it.rows }.mapValues { it.value.flatten() }
        val game = if (menu != null && ProjectorMenu.hasGameMenu(menu)) table(GAME).map { it to "its menu has the game menu" } else emptyList()
        (offered.mapNotNull { piece ->
            val own = rows.getValue(piece.part)
            val row = own.firstOrNull { it in shown }
            when {
                row != null -> piece to "its menu shows the row $row"
                own.isEmpty() && piece.part in recipe.features -> piece to "${recipe.path} names the part"
                else -> null
            }
        } + game).flatMap { (piece, why) -> items(piece).map { it to why } }
    }.toMap()

    override fun has(image: ModelImage): Map<Item, Found> = image.packages.flatMap { tree ->
        val files = tree.files.entries.mapNotNull { (name, file) ->
            val own = byOrigin[file.origin.substringBefore(" with ")] ?: byBytes[file.sha256]
            own?.let { (piece, first) -> item(piece, first) to Found("${file.origin} as $name in ${tree.key}", file.size) }
        }
        // A fragment names a class of the package of its app by a dot, and any other one in full.
        val manifest = AppManifest(tree.key, tree.manifest.encodeToByteArray())
        val types = manifest.components.mapNotNull { own -> (components[own.type] ?: components[own.type.removePrefix(manifest.owner)])?.let { it to Found("the manifest of ${tree.key}", 0) } }
        files + types
    }.toMap()

    private companion object {
        /** The one module that is there for something that the menu of a model can have or not. */
        const val GAME = "apps/core/lumen-gamemenu"
        const val MENU = "game-menu"
    }
}

/**
 * The files of an app that only some of the models with the same vendor interface have, or have from another shared folder. Each of them has a reason: it is of an optional part, or
 * it lies in the folder of the model or of a family of it, or it is a text or a picture of a shared module, which an app gets if it names it. Any other one got into the app of one projector by accident, or was forgotten in that of its sisters.
 */
internal class Sisters(private val parts: AppParts, images: List<ModelImage>) : Side {
    private fun key(image: ModelImage, tree: AppTree) = image.model[TreeModel.DEVICE, "hal_family"] to tree.app
    /** The files of the app by their names there, and the origin of each one that is not the model's own. */
    private fun shared(image: ModelImage, tree: AppTree): Map<String, String?> = (listOf(image.model.own) + image.model.families).map { "${it.path}/" }.let { own ->
        tree.files.mapValues { (_, file) -> file.origin.substringBefore(" with ").takeIf { from -> own.none(from::startsWith) } }
    }
    private val sisters: Map<Pair<String?, String>, List<Map<String, String?>>> = images.flatMap { image -> image.packages.map { key(image, it) to shared(image, it) } }.groupBy({ it.first }) { it.second }
    /** The names that every sister has, with no more than one shared origin. */
    private val common: Map<Pair<String?, String>, Set<String>> = sisters.mapValues { (_, all) ->
        all.map { it.keys }.reduce { one, other -> one intersect other }.filter { name -> all.mapNotNull { it[name] }.distinct().size <= 1 }.toSet()
    }

    override fun needs(image: ModelImage): Map<Item, String> = emptyMap()
    override fun has(image: ModelImage): Map<Item, Found> = image.packages.flatMap { tree ->
        shared(image, tree).entries.filter { (name, from) -> from != null && name !in common.getValue(key(image, tree)) && !parts.optional(from) && !AppModule.isResource(from) }
            .map { (name, from) -> Item(if (name.startsWith("src/")) Kind.CLASS else Kind.RESOURCE, "no part of ${tree.app}", name) to Found("$from, which not every model with this vendor interface has", tree.files.getValue(name).size) }
    }.toMap()
}
