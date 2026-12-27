// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import org.lumen.models.Models

private fun table(name: String, words: Map<String, String>) = "[$name]\n" + words.entries.joinToString("") { (key, said) -> "${if ('.' in key) "'$key'" else key} = '$said'\n" }

/** The model.toml of [id] with these words. What a case does not say has a neutral one, and the model is only started live, so it needs no word about any stock. [line] is one of vendor v. */
internal fun modelText(id: String, device: Map<String, String> = emptyMap(), image: Map<String, String> = emptyMap(), line: String? = null, decision: String = "OPEN"): String = line?.let { "extends = 'vendors/v/lines/$it'\n" }.orEmpty() +
    table("device", mapOf("vendor" to "v", "models" to id.uppercase(), "vendor_firmware" to "1.0.0.0", "apps" to "LumenHome", "image_fs" to "erofs", "install_flow" to "live", "ota_engine" to "none") + device) +
    (if (device["image"] == "none") "" else table("image", image) + table("release", mapOf("decision" to decision)))

/** Models in memory, each with its text, and a line without a word for each one that they name. */
internal fun modelsOf(texts: Map<String, String>): Models = texts.mapKeys { (id, _) -> "devices/$id/model.toml" }.let { files ->
    val lines = texts.values.mapNotNull { Regex("extends = '(.*)'").find(it)?.groupValues?.get(1) }.distinct().associate { "$it/${it.substringAfterLast('/')}.toml" to "[device]\n" }
    Models(texts.keys.toList(), (files + lines)::get)
}
