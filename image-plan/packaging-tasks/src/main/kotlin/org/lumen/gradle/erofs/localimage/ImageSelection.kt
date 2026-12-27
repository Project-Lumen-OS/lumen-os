// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.localimage

import org.lumen.models.Decision
import org.lumen.models.Model
import org.lumen.models.Models

/**
 * Which images somebody means. A model has one image, whatever its stock is, so an image is named by its model. A build asks it before its first task, only to know which tasks there are: what a model means for an
 * image, and whether it is right, is read and checked by the planner in every process.
 */
class ImageSelection(all: Models) {
    private val models: Map<String, Model> = all.built.associateBy { it.id }
    /** Models that are described and have no image yet. */
    private val prepared: Set<String> = all.all.filterNot { it.hasImage }.map { it.id }.toSet()

    /** Everything that somebody could call the family of a model. */
    private val Model.groups get() = setOfNotNull(image("recipe"), line, get(Model.DEVICE, "family"))
    private val Model.held get() = release.decision == Decision.HOLD

    /** The one image of [model]. */
    fun one(model: String): String = free(model(model)).id

    /**
     * The images of the models that all given words allow: [names] with commas, a [family], which is the recipe, the line or the family of a model in the registry, a [brand], or [all] of them.
     * A model on hold has none and is only named by its own name.
     */
    fun many(names: String?, family: String?, brand: String?, all: Boolean): List<String> {
        require(names != null || family != null || brand != null || all) { "BLOCKED: say which images: -Pmodels=g0111,g0063, -Pfamily=x50, -Pbrand=xgimi or -Pall" }
        val named = names?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()?.map(::model)
        fun known(what: String, word: String, words: Set<String>) = require(word in words) { "BLOCKED: the registry has no $what $word, only ${words.sorted().joinToString(", ")}" }
        family?.let { word -> known("family", word, models.values.flatMap { it.groups }.toSet()) }
        brand?.let { word -> known("brand", word, models.values.map { it.brand }.toSet()) }
        val chosen = (named ?: models.values.filterNot { it.held }).filter { (family == null || family in it.groups) && (brand == null || it.brand == brand) }
        require(chosen.isNotEmpty()) { "BLOCKED: no model of the registry fits all of these words" }
        return chosen.map { free(it).id }
    }

    /** Every image that can be made: each model that is not on hold. */
    fun every(): List<String> = models.values.filterNot { it.held }.map { it.id }

    private fun model(id: String) = requireNotNull(models[id.lowercase()]) {
        if (id.lowercase() in prepared) "BLOCKED: $id is in preparation and has no image yet. ./gradlew :image-plan:modelGaps -Pmodel=${id.lowercase()} says what it lacks"
        else "BLOCKED: the registry has no model $id. It has ${models.keys.sorted().joinToString(", ")}"
    }
    private fun free(model: Model) = model.also { require(!it.held) { "BLOCKED: ${it.id} is on hold, no image is made of it" } }
}
