// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

/**
 * Which source trees there are, and which of them become a package. [images] has the apps that the images of each model need, [table] names the
 * file with the packages: `key app model`, where the model stands for all that get this package, and `-` is an app that no image has, as a module of the Store.
 *
 * The recipe of an app is that of the nearest folder of the model, `<folder>/app/<App>.layers`, else the own one of the app, `app.layers` beside
 * its sources. So most models share a tree. One that no package is made of has the name of the nearest folder that has a say in it, such as
 * `LumenSetup-hb`, and it has to be the same as a tree with a package: otherwise an image would get an app that is not the one of its recipe.
 */
internal class AppCatalog(private val checkout: Checkout, private val folders: ModelFolders, images: Map<String, List<String>>, table: String) {
    /** [model] is one of [models], which one makes no difference. An app that no image has is there without any, and its name is its key. */
    class Tree(val name: String, val key: String?, val recipe: Recipe, val version: BuildVersion?, val models: List<String>, /** No image has it, and the table names it. */ val alone: Boolean = false) { val model: String? get() = models.firstOrNull() }

    private val recipes = Recipes(checkout, folders)
    private val own: Map<String, String> = roots.flatMap { root -> checkout.entries(root).map { "$root/$it/app.layers" } }.filter(checkout::isFile).groupBy(recipes::appOf)
        .mapValues { (app, paths) -> paths.singleOrNull() ?: refuse("${paths.joinToString(" and ")} both make $app") }

    val trees: List<Tree>

    init {
        val problems = mutableListOf<String>()
        val found = sortedMapOf<String, Pair<Recipe, MutableList<String>>>()
        for ((model, apps) in images) {
            val nearer = folders.of(model).flatMap { folder -> checkout.entries("$folder/app").filter { it.endsWith(".layers") }.map { "$folder/app/$it" } }.groupBy(recipes::appOf).mapValues { it.value.first() }
            for (app in apps) try {
                val recipe = recipes.read(nearer[app] ?: own[app] ?: refuse("$app of devices/$model has no recipe. An app needs app.layers beside its sources, see image-plan/README-apps.md"), model)
                val name = if (recipe.folder == null) app else "$app-${recipe.folder.substringAfterLast('/')}"
                val (first, models) = found.getOrPut(name) { recipe to mutableListOf() }
                if (first.path != recipe.path || first.folder != recipe.folder) refuse("${first.path} and ${recipe.path} would both make the tree $name")
                models += model
            } catch (wrong: SourcesRefused) { problems += wrong.problems }
        }
        val keys = mutableMapOf<String, String>()
        val alone = mutableMapOf<String, String>()
        for (line in checkout.lines(table).drop(1)) {
            val (key, app, model) = line.words.also { if (it.size != 3) refuse("${line.at}: a row is a key, an app and a model") }
            if (model == NONE) {
                if (found.values.any { (recipe) -> recipe.app == app }) problems += "${line.at}: the images need $app, so a model has to stand for it"
                else if (app !in own) problems += "${line.at}: $app has no app.layers of its own"
                else alone.put(app, key)?.let { problems += "${line.at}: $it is the same package as $key" }
                continue
            }
            val name = found.entries.firstOrNull { (_, made) -> made.first.app == app && model in made.second }?.key
            if (name == null) { if (problems.isEmpty()) problems += "${line.at}: no image of $model needs $app" }
            else keys.put(name, key)?.let { problems += "${line.at}: $it is the same package as $key" }
        }
        if ((keys.values + alone.values).toSet().size != keys.size + alone.size) problems += "$table: a key is there twice"
        if (problems.isNotEmpty()) throw SourcesRefused(problems.distinct())
        val others = own.filterKeys { app -> found.values.none { (recipe) -> recipe.app == app } }.map { (app, path) -> recipes.read(path, null).let { Tree(app, alone[app] ?: app, it, version(it), emptyList(), app in alone) } }
        trees = (found.map { (name, made) -> Tree(keys[name] ?: name, keys[name], made.first, version(made.first), made.second.sorted()) } + others).sortedBy { it.name }
    }

    /** The version that the recipe says, else that of the file BUILD_VERSION beside the sources of the app. Null if its manifest has one. */
    private fun version(recipe: Recipe): BuildVersion? = recipe.version ?: own[recipe.app]?.let { "${it.substringBeforeLast('/')}/BUILD_VERSION" }?.takeIf(checkout::isFile)?.let { file ->
        checkout.lines(file).singleOrNull()?.words?.takeIf { it.size == 2 }?.let { (code, name) -> BuildVersion(code, name) } ?: refuse("$file: one line with a number and a name is needed")
    }

    /** The trees of these [names], each one the key of a package or an app with all of its packages. Without any all trees that the images need, also those without a package, and what the table names beside them. */
    fun select(names: Set<String>): List<Tree> {
        if (names.isEmpty()) return trees.filter { it.models.isNotEmpty() || it.alone }
        val packages = trees.filter { it.key != null }
        val unknown = names.filter { name -> packages.none { name == it.key || name == it.recipe.app } }
        if (unknown.isNotEmpty()) refuse("no app ${unknown.joinToString(", ")}. There are: ${packages.joinToString(", ") { it.name }}")
        return packages.filter { it.key in names || it.recipe.app in names }
    }

    companion object {
        val roots = listOf("apps", "apps/modules", "apps/overlays", "support/apps")
        private const val NONE = "-"
    }
}
