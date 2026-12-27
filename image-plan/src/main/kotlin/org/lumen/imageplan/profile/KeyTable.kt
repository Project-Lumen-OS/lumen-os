// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import org.lumen.models.Model
import org.lumen.models.ModelRefused

/**
 * What the computer with the keys has to know about each model, because it has no checkout: the folder of its keys, which keys its packages get, what becomes of its APEX modules, and the brand and the line by which a
 * run of the button can name it. The folder is [Model.keys], what is signed with which key is said by the rows of its recipe in layer/signing.tsv. [read] gives a file of the checkout.
 */
internal class KeyTable(private val models: List<Model>, private val read: (String) -> String?) {
    /** What is found and the key that it gets, by the recipe. */
    private val rows: Map<String, List<Pair<String, String>>> by lazy {
        val lines = (read(SIGNING) ?: throw ModelRefused(SIGNING, "is not there")).removeSuffix("\n").split('\n').drop(1).map { it.split('\t') }
        val (recipe, found, role) = listOf("recipe", "found", "role").map { name -> lines.first().indexOf(name).also { if (it < 0) throw ModelRefused(SIGNING, "has no column $name") } }
        lines.drop(1).flatMap { row -> row[recipe].split(',').map { it to (row[found] to row[role]) } }.groupBy({ it.first }, { it.second })
    }

    /** A model whose recipe signs nothing has no row, and nothing of it is signed. */
    fun table(): String = NOTE + "model\tkeys\tpackages\tmodules\tbrand\tline\n" + models.mapNotNull { model ->
        val (modules, packages) = (rows[model.image("recipe")] ?: return@mapNotNull null).partition { it.first == MODULE }
        val module = modules.singleOrNull()?.second ?: throw ModelRefused(SIGNING, "says ${modules.size} times what the modules of ${model.image("recipe")} get")
        listOf(model.id, model.keys, packages.map { it.second }.filter { it != "-" }.distinct().sorted().joinToString(","), module, model.brand, model.line ?: "-").joinToString("\t")
    }.joinToString("") { "$it\n" }

    fun all(): Map<String, String> = mapOf(FILE to table())

    companion object {
        const val FILE = "tools/sign/keys.tsv"
        const val SIGNING = "image-plan/layer/signing.tsv"
        private const val MODULE = "module"
        private const val NOTE = "# Which keys sign the files of a model, for the signer (tools/sign). ${AppTables.NOTE}\n"
    }
}
