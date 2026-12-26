// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

/**
 * What the computer with the keys has to know about each model, because it has no checkout: the folder of its keys, which keys its packages get, and what becomes of its APEX modules. The first is
 * `keys_dir` in [TreeModel.DEVICE], the others are said by the rows of its recipe in layer/signing.tsv. [read] gives a file of the checkout.
 */
internal class KeyTable(private val models: List<TreeModel>, private val read: (String) -> String?) {
    /** What is found and the key that it gets, by the recipe. */
    private val rows: Map<String, List<Pair<String, String>>> by lazy {
        val lines = (read(SIGNING) ?: throw TreeRefused(SIGNING, "is not there")).removeSuffix("\n").split('\n').drop(1).map { it.split('\t') }
        val (recipe, found, role) = listOf("recipe", "found", "role").map { name -> lines.first().indexOf(name).also { if (it < 0) throw TreeRefused(SIGNING, "has no column $name") } }
        lines.drop(1).flatMap { row -> row[recipe].split(',').map { it to (row[found] to row[role]) } }.groupBy({ it.first }, { it.second })
    }

    private fun folder(model: TreeModel, said: String): String = when {
        said == KEYS -> "."
        said.startsWith("$KEYS/") -> said.removePrefix("$KEYS/")
        else -> throw TreeRefused(checkNotNull(model.origin(TreeModel.DEVICE, FOLDER)), "[${TreeModel.DEVICE}] $FOLDER is $KEYS or a folder in it, not $said")
    }

    /** A model without keys, and one whose recipe signs nothing, has no row, and nothing of it is signed. */
    fun table(): String = NOTE + "model\tkeys\tpackages\tmodules\n" + models.mapNotNull { model ->
        val said = model[TreeModel.DEVICE, FOLDER] ?: return@mapNotNull null
        val (modules, packages) = (rows[model.image("recipe")] ?: return@mapNotNull null).partition { it.first == MODULE }
        val module = modules.singleOrNull()?.second ?: throw TreeRefused(SIGNING, "says ${modules.size} times what the modules of ${model.image("recipe")} get")
        listOf(model.id, folder(model, said), packages.map { it.second }.filter { it != "-" }.distinct().sorted().joinToString(","), module).joinToString("\t")
    }.joinToString("") { "$it\n" }

    fun all(): Map<String, String> = mapOf(FILE to table())

    companion object {
        const val FILE = "tools/sign/keys.tsv"
        const val SIGNING = "image-plan/layer/signing.tsv"
        private const val FOLDER = "keys_dir"
        /** The directory of the keys, whose place only the computer that has them knows. */
        private const val KEYS = "{keys}"
        private const val MODULE = "module"
        private const val NOTE = "# Which keys sign the files of a model, for sign_order.py. ${AppTables.NOTE}\n"
    }
}
