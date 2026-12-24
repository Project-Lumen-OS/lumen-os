// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.localimage

import org.lumen.imageplan.PyText
import org.lumen.imageplan.Toml
import org.lumen.imageplan.TomlValue

/** A model with one of its stock versions, as the registry has them. */
data class ImagePair(val model: String, val stock: String) { override fun toString() = "$model-$stock" }

/**
 * Which images somebody means, out of the text of registry.toml. A build asks it before its first task, only to know which tasks there are: what the registry
 * means for an image, and whether it is right, is read and checked by the planner in every process.
 */
class ImageSelection(registry: String) {
    private class Model(val id: String, val words: Map<String, String>) {
        val stocks = PyText.words(words["stock"].orEmpty())
        /** Everything that somebody could call the family of a model. */
        val families = listOfNotNull(words["recipe"], words["line"], words["family"]).toSet()
        val held get() = words["boundary"] == "HOLD"
    }

    private val models: Map<String, Model>

    init {
        val tables = Toml.parse(registry, "registry.toml").tables.mapValues { (_, own) -> own.mapNotNull { (key, value) -> (value as? TomlValue.Str)?.let { key to it.value } }.toMap() }
        fun words(id: String, below: Int = 0): Map<String, String> {
            require(below < 20) { "BLOCKED: registry.toml: $id is its own parent" }
            val own = requireNotNull(tables[id]) { "BLOCKED: registry.toml has no $id" }
            return own["parent"]?.let { words(it, below + 1) }.orEmpty() + own
        }
        models = tables.keys.filter { it.startsWith(MODEL) }.map { Model(it.removePrefix(MODEL), words(it)) }.associateBy { it.id }
    }

    /** The one image of [model]. Without a [stock] it is the newest one that the model has. */
    fun one(model: String, stock: String? = null): ImagePair = pairs(listOf(model(model)), stock).single()

    /**
     * The images of the models that all given words allow: [names] with commas, a [family], which is the recipe, the line or the family of a model in the registry, a [brand], or [all] of them.
     * Each model has one image for its newest stock, or with [everyStock] one for each. A model on hold has none and is only named by its own name.
     */
    fun many(names: String?, family: String?, brand: String?, all: Boolean, everyStock: Boolean): List<ImagePair> {
        require(names != null || family != null || brand != null || all) { "BLOCKED: say which images: -Pmodels=g0111,g0063, -Pfamily=x50, -Pbrand=xgimi or -Pall" }
        val named = names?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()?.map(::model)
        fun known(what: String, word: String, words: Set<String>) = require(word in words) { "BLOCKED: the registry has no $what $word, only ${words.sorted().joinToString(", ")}" }
        family?.let { word -> known("family", word, models.values.flatMap { it.families }.toSet()) }
        brand?.let { word -> known("brand", word, models.values.mapNotNull { it.words["brand"] }.toSet()) }
        val chosen = (named ?: models.values.filterNot { it.held }).filter { (family == null || family in it.families) && (brand == null || it.words["brand"] == brand) }
        require(chosen.isNotEmpty()) { "BLOCKED: no model of the registry fits all of these words" }
        return if (everyStock) chosen.flatMap { model -> free(model).stocks.map { ImagePair(model.id, it) } } else pairs(chosen, null)
    }

    /** The file system of the image of [model]. */
    fun container(model: String): String = model(model).words["fs"].orEmpty().also { require(it in setOf("erofs", "ext4")) { "BLOCKED: registry.toml names no file system for $model" } }

    /** Every image that can be made: each model that is not on hold with each of its stocks. */
    fun every(): List<ImagePair> = models.values.filterNot { it.held }.flatMap { model -> model.stocks.map { ImagePair(model.id, it) } }

    private fun model(id: String) = requireNotNull(models[id.lowercase()]) { "BLOCKED: the registry has no model $id. It has ${models.keys.sorted().joinToString(", ")}" }
    private fun free(model: Model) = model.also { require(!it.held) { "BLOCKED: ${it.id} is on hold, no image is made of it" } }

    private fun pairs(chosen: List<Model>, stock: String?) = chosen.map { model ->
        free(model)
        require(stock == null || stock in model.stocks) { "BLOCKED: ${model.id} has no stock $stock, only ${model.stocks.sortedWith(order).joinToString(", ")}" }
        ImagePair(model.id, stock ?: model.stocks.maxWith(order))
    }

    private companion object {
        const val MODEL = "model_"
        /** v1.2.99 comes before v1.3.38. */
        val order = Comparator<String> { a, b ->
            fun numbers(text: String) = text.removePrefix("v").split('.').map { it.toInt() }
            numbers(a).zip(numbers(b)).firstOrNull { (one, other) -> one != other }?.let { (one, other) -> one.compareTo(other) } ?: a.length.compareTo(b.length)
        }
    }
}
