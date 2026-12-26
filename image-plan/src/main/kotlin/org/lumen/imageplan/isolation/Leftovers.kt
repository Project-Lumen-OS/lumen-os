// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.isolation

import org.lumen.imageplan.apprules.AppTree
import org.lumen.imageplan.appsource.ModuleResources

/**
 * The texts and pictures that no app names, which is what a screen leaves behind when it goes. A text that one app of several with the same folder needs is none of them: it is named somewhere.
 *
 * A name counts where the app uses it: `R.string.x` in a class, `@string/x` in a resource or a manifest, any word in a table of the assets, and `"x"` in a class of any app, for one app can ask
 * for a text of another one. `"@x"` is the same: a note of the menu names a text so that stands in its title or in another text. A text in quotes that ends with `_` names all that begin so, and one that begins with `_` all that end so.
 */
internal class Leftovers(packages: List<AppTree>) : Side {
    /** What a file names: resources with their type, and words that could be the name of one. */
    private class Names(val typed: Set<String>, val words: Set<String>, val starts: Set<String>, val ends: Set<String>)
    /** A resource by its type and name, and the file in the checkout that it is from. */
    private data class Own(val resource: String, val origin: String)

    // An overlay changes the values of another package by their names, so nothing of its own names them.
    private val apps = packages.filter { "<overlay" !in it.manifest }
    private val read = HashMap<String, Names>()
    private val names: Map<AppTree, List<Names>> = apps.associateWith { tree -> tree.files.entries.filter { it.key.substringAfterLast('.') in readable }.map { (name, file) -> read.getOrPut("$name ${file.sha256}") { names(name, tree.text(name)) } } }
    private val owned: Map<AppTree, Map<Own, Long>> = apps.associateWith(::owned)
    private val live: Set<Own> = names.values.flatten().toSet().let { all ->
        val (words, starts, ends) = Triple(all.flatMap { it.words }.toSet(), all.flatMap { it.starts }.toSet(), all.flatMap { it.ends }.toSet())
        apps.flatMap { tree ->
            val typed = names.getValue(tree).flatMap { it.typed }.toSet()
            owned.getValue(tree).keys.filter { own -> own.resource.substringAfter('/').let { name -> own.resource in typed || name in words || starts.any(name::startsWith) || ends.any(name::endsWith) } }
        }.toSet()
    }

    private fun names(file: String, text: String): Names {
        if (file.startsWith("assets/")) return Names(emptySet(), word.findAll(text).map { it.value }.toSet(), emptySet(), emptySet())
        val typed = (used.findAll(text) + asked.findAll(text)).map { "${it.groupValues[1]}/${it.groupValues[2]}" }.toSet()
        val quoted = if (file.endsWith(".java")) literal.findAll(text).map { it.groupValues[1] }.toSet() else emptySet()
        return Names(typed, quoted, quoted.filter { it.length > 2 && it.endsWith("_") }.toSet(), quoted.filter { it.length > 2 && it.startsWith("_") }.toSet())
    }

    private fun owned(tree: AppTree): Map<Own, Long> = tree.files.entries.filter { it.key.startsWith("res/") }.flatMap { (name, file) ->
        val origin = file.origin.substringBefore(" with ")
        val (folder, own) = name.split('/').let { it[1] to it.last().substringBefore('.') }
        if (folder == "values") ModuleResources.entry.findAll(tree.text(name)).map { Own("${it.groupValues[1].replace("string-array", "array")}/${it.groupValues[2]}", origin) to it.value.length.toLong() }.toList()
        else if (folder.startsWith("values-")) emptyList() else listOf(Own("${folder.substringBefore('-')}/$own", origin) to file.size)
    }.toMap()

    override fun needs(image: ModelImage): Map<Item, String> = emptyMap()
    /** Each of them once, in the first package that has it. */
    private val left: Map<AppTree, Map<Own, Long>> = apps.flatMap { tree -> (owned.getValue(tree) - live).map { it to tree } }.distinctBy { it.first.key }.groupBy({ it.second }) { it.first.toPair() }.mapValues { it.value.toMap() }
    override fun has(image: ModelImage): Map<Item, Found> = image.packages.filter { it.models.first() == image.id }.flatMap { tree ->
        left[tree].orEmpty().map { (own, size) -> Item(Kind.RESOURCE, "named by nobody", own.resource) to Found("${own.origin} in ${tree.key}", size) }
    }.toMap()

    private companion object {
        val readable = setOf("java", "xml", "json", "tsv", "txt", "conf", "js", "html")
        val used = Regex("(?<!android\\.)\\bR\\.([a-z]+)\\.(\\w+)")
        val asked = Regex("@\\+?(?:(?!android:)[\\w.]+:)?([a-z]+)/(\\w+)")
        val literal = Regex("\"@?(\\w+)\"")
        val word = Regex("\\w+")
    }
}
