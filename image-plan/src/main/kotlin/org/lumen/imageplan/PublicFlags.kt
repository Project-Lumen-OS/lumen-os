// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

/**
 * The flags of the public image of each model, as it was published. They say which rows of a recipe hold. The planner finds its own flags in the apps of a model and layer/models.tsv states them, so neither can be asked about itself.
 */
internal val publishedFlags: Map<String, Set<String>> = listOf(
    "ota pub xgimi" to "g0100 g0111 h0061 h0062 h0063",
    "ota pub" to "g0063 g0067 g0070 g0077 g0078 g0079 g0086 g0087 g0088 g0089 g0114 g0115 g0124 g0125 g0155 g0168 g0169 g0170 g0171",
    "pub" to "g0082 g0104 g0109 g0110 kd11cn",
    "install lumen ota pub rel" to "g0130",
    "addcodes liveonly lumen pub rel" to "g0147",
    "pub rel" to "g0058"
).flatMap { (flags, models) -> models.split(' ').map { it to flags.split(' ').toSet() } }.toMap()

/**
 * What the flags of the public image of [id] can be: the published ones. A model without a published image has
 * to agree with one that has it, of the same recipe.
 */
internal fun Registry.publicFlags(id: String): List<Set<String>> = publishedFlags[id]?.let(::listOf) ?: profiles.getValue(id).recipe.let { recipe ->
    publishedFlags.filterKeys { profiles[it]?.recipe == recipe }.values.distinct()
}
