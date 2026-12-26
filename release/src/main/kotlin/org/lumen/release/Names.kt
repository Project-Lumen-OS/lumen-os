// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release

import org.lumen.models.Model
import org.lumen.models.ReleaseVersion

/** A release that is out, by its [tag]. */
data class Tagged(val tag: String, val model: Model, val version: ReleaseVersion)

/** Whose release a tag is, for the tags that the [models] have and had. */
class ReleaseTags(models: List<Model>) {
    private val owners: Map<String, Model> = HashMap<String, Model>().also { all ->
        for (model in models) for (slug in model.slugs) all.put(slug, model)?.let { model.refuse(Model.CATALOG, "tag", "begins with $slug, as the tags of ${it.id} do") }
    }

    /** Null for a tag of nobody, such as that of an update channel. */
    fun of(tag: String): Tagged? = form.matchEntire(tag)?.destructured?.let { (slug, said) -> owners[slug]?.let { model -> ReleaseVersion.read(said)?.let { Tagged(tag, model, it) } } }

    /** The releases of [model] among [tags], the newest first. */
    fun line(model: Model, tags: Collection<String>): List<Tagged> = tags.mapNotNull(::of).filter { it.model == model }.sortedByDescending { it.version }

    private companion object { val form = Regex("(.+?)-([0-9]+[.][0-9]+[.][0-9]+(?:-[a-z]+[0-9]+)?)") }
}

/** The versions of a stock by their numbers: 6.15.100 is newer than 6.15.99. */
val stockOrder: Comparator<String> = Comparator { one, other ->
    val (a, b) = listOf(one, other).map { version -> version.trimStart('v', 'V').split('.').map(String::toInt) }
    a.zip(b).map { it.first.compareTo(it.second) }.firstOrNull { it != 0 } ?: a.size.compareTo(b.size)
}
