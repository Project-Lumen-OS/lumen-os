// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import org.lumen.imageplan.systemlayer.LayerIssue.*

/**
 * What becomes of a signature in the images of a [recipe]. [found] is the SHA-256 of the certificate that a package has, or one of the words [UNSIGNED] and [MODULE]. The key of the [role]
 * signs it anew, and [public] is where its public certificate lies in the checkout, with {codename} for the model and {module} for the name of a module. Without a role the signature stays as it
 * is. A certificate that no row knows is a refusal, so a base with another one cannot get through. A row of layer/signing.tsv.
 */
internal class LayerSigner(val line: Int, val recipe: String, val found: String, /** Whose certificate it is, for the reader. */ val what: String, val role: String?, private val public: String?) {
    fun certificate(model: String, module: String? = null): String? = public?.let { text -> layerFill(text) { name -> if (name == LayerTerm.CODENAME.table) model else if (name == NAME && module != null) module else "{$name}" } }

    companion object {
        /** A package as the build makes it, without any signature. Only the ones of Lumen OS are. */ const val UNSIGNED = "unsigned"
        /** Every APEX module, whatever its certificate is: the seal of its payload and the signature of its container belong together. */ const val MODULE = "module"
        /** The role of a module that keeps the keys that it has. It is only signed again if a package in it is. */ const val KEEPS = "module"
        /** The role of a module that gets the keys of its own name. */ const val RELEASE = "release"
        /** The same, but only for a module with a package that changes. Every other one stays as it is. An order knows two roles of a module, there it is [RELEASE]. */ const val CHANGED = "changed"
        /** What a key of ours can be. An order for the signing computer names them so. */
        val roles = setOf("platform", "shared", "media", "networkstack", "releasekey", "sdk_sandbox", "bluetooth", "nfc")
        private const val NAME = "module"
        /** The end of a certificate, and in its place that of the public key of a payload, which lies beside it as a module has it in apex_pubkey. */
        const val CERTIFICATE = ".x509.pem"
        const val PAYLOAD_KEY = ".avbpubkey"

        internal val header = listOf("recipe", "found", "what", "role", "public")

        /** One row for each recipe that a line of the table names, with commas. */
        internal fun rows(at: String, first: Int, lines: List<List<String>>): List<LayerSigner> {
            val all = lines.flatMapIndexed { index, cells ->
                val where = "$at line ${index + first}"
                layerNeed(cells.size == header.size, CELLS, where)
                val (recipes, found, what, role, public) = cells
                layerNeed(recipes.split(',').all(LayerFact.RECIPE.shape::matches) && (found == UNSIGNED || found == MODULE || LayerPlan.sha.matches(found)), VALUE, where)
                layerNeed(role == "-" && LayerPlan.sha.matches(found) || role in (if (found == MODULE) setOf(KEEPS, RELEASE, CHANGED) else roles), VALUE, "$where role")
                val file = public.takeIf { it != "-" }
                layerNeed((file != null) == (role != "-" && (found != MODULE || role != KEEPS)), VALUE, "$where public")
                layerNeed(file == null || LayerPlan.direct(file.replace(Regex("\\{[a-z]+}"), "a")) && file.endsWith(CERTIFICATE) && ("{$NAME}" in file) == (found == MODULE), VALUE, "$where public")
                recipes.split(',').map { LayerSigner(index + first, it, found, what, role.takeIf { it != "-" }, file) }
            }
            for ((recipe, own) in all.groupBy { it.recipe }) {
                own.groupBy { it.found }.values.firstOrNull { it.size > 1 }?.let { throw LayerRefused(DUPLICATE, "$at line ${it[1].line} for $recipe") }
                for (word in listOf(UNSIGNED, MODULE)) layerNeed(own.any { it.found == word }, ROWS, "$at has no row $word for $recipe")
                // One key signs everything of its role, so there is one certificate.
                own.filter { it.found != MODULE && it.role != null }.groupBy { it.role }.values.forEach { same -> same.firstOrNull { it.public != same.first().public }?.let { throw LayerRefused(VALUE, "$at line ${it.line}: ${it.role} has another certificate in line ${same.first().line}") } }
            }
            return all
        }
    }
}
