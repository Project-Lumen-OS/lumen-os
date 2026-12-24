// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

import org.lumen.imageplan.Toml
import org.lumen.imageplan.TomlDoc
import org.lumen.imageplan.TomlException
import org.lumen.imageplan.TomlValue

/**
 * The folder of a model, `devices/<model>`, and those of its families, `vendors/<vendor>/<axis>/<family>`. Each one has a TOML file with a
 * table for each kind of facts (devices/README.md), `model.toml` or `<family>.toml`, whose key `extends` names the wider folder. What an app
 * needs of a model is looked up in the folders from the nearest to the widest.
 */
internal class ModelFolders(private val checkout: Checkout) {
    private class Facts(val file: String, val doc: TomlDoc)

    private val known = HashMap<String, Facts?>()
    private val chains = HashMap<String, List<String>>()

    private fun facts(folder: String): Facts? = known.getOrPut(folder) {
        listOf("$folder/model.toml", "$folder/${folder.substringAfterLast('/')}.toml").firstOrNull(checkout::isFile)?.let { file ->
            Facts(file, try { Toml.parse(checkout.text(file), file) } catch (wrong: TomlException) { refuse("${wrong.message}") })
        }
    }

    private fun words(value: TomlValue?): List<String> = when (value) {
        null -> emptyList()
        is TomlValue.Str -> value.value.split(' ').filter { it.isNotEmpty() }
        is TomlValue.Strings -> value.items
        is TomlValue.Inline -> refuse("${value.entries}: a folder is named by its text")
    }

    /** Whether [name] is a model of its own and not a folder with notes or with a second name of another model. */
    fun isModel(name: String): Boolean = facts("devices/$name")?.let { DEVICE in it.doc.tables } ?: false

    /** The folders of [model], its own one first. */
    fun of(model: String): List<String> = chains.getOrPut(model) {
        if (!isModel(model)) refuse("devices/$model: no model.toml with a table [$DEVICE]")
        val chain = mutableListOf("devices/$model")
        while (true) {
            val next = wider(chain.last()) ?: break
            if (next in chain) refuse("${facts(chain.last())?.file}: a circle through $next")
            chain += next
        }
        chain
    }

    /** The next folder that says something about the device. One that has only other tables is passed over. A table may name its family itself. */
    private fun wider(folder: String): String? {
        val own = checkNotNull(facts(folder))
        words(own.doc.tables.getValue(DEVICE)["include"]).let { named ->
            if (named.size > 1) refuse("${own.file}: more than one family in include")
            if (named.isNotEmpty()) return named.single().substringBeforeLast('/')
        }
        var from = own
        val passed = mutableSetOf(folder)
        while (true) {
            val named = words(from.doc.top["extends"])
            if (named.size > 1) refuse("${from.file}: more than one family in extends")
            val next = named.singleOrNull()?.removeSuffix("/") ?: return null
            if (!passed.add(next)) refuse("${from.file}: a circle through $next")
            from = facts(next) ?: refuse("${from.file}: extends $next, which has no ${next.substringAfterLast('/')}.toml")
            if (DEVICE in from.doc.tables) return next
        }
    }

    private fun text(facts: Facts, value: TomlValue): String = when (value) {
        is TomlValue.Str -> value.value
        is TomlValue.Inline -> {
            val fact = value.entries["fact"]?.let { facts.doc.tables["facts"]?.get(it) } as? TomlValue.Str
            if (fact == null || (value.entries.keys - setOf("fact", "suffix")).isNotEmpty()) refuse("${facts.file}: ${value.entries} names no fact")
            fact.value + value.entries["suffix"].orEmpty()
        }
        is TomlValue.Strings -> refuse("${facts.file}: ${value.items} is a list")
    }

    /** What the table [kind] of [folder] says about [key], null if it is silent. */
    fun value(folder: String, kind: String, key: String): String? = facts(folder)?.let { own -> own.doc.tables[kind]?.get(key)?.let { text(own, it) } }

    /** The word of the nearest folder of [model] about [key] of the device. */
    fun device(model: String, key: String): String? = of(model).firstNotNullOfOrNull { value(it, DEVICE, key) }

    /** Whether the table of a TOML file stands for the file [name], as [wallcolor] of `<family>.toml` does for `wallcolor.conf`. */
    fun hasTable(name: String): Boolean = kind(name)?.let { facts(name.substringBeforeLast('/'))?.doc?.tables?.containsKey(it) } ?: false

    private fun kind(name: String): String? = name.substringAfterLast('/').takeIf { it.endsWith(".conf") }?.removeSuffix(".conf")?.takeIf { it in tables }

    /** The lines `key=value` of that table, with its comments and blank lines in their places. */
    fun table(name: String): String {
        val own = checkNotNull(facts(name.substringBeforeLast('/')))
        val kind = checkNotNull(kind(name))
        val keys = own.doc.tables.getValue(kind).entries.iterator()
        val lines = checkout.text(own.file).split('\n').map { it to it.trim() }
        val start = lines.indexOfFirst { (_, text) -> text.startsWith("[$kind]") }
        return lines.drop(start + 1).takeWhile { (_, text) -> !text.startsWith("[") }.dropLastWhile { (_, text) -> text.isEmpty() }.joinToString("") { (line, text) ->
            (if (text.isEmpty() || text.startsWith("#")) line else keys.next().let { (key, value) -> "$key=${text(own, value)}" }) + "\n"
        }
    }

    /** The file or folder [name] of the nearest folder of [model] that has one, null if none has. */
    fun find(model: String, name: String): String? = of(model).map { "$it/$name" }.firstOrNull { checkout.isFile(it) || checkout.isFolder(it) || hasTable(it) }

    private companion object {
        const val DEVICE = "device"
        /** The tables that a program reads as a file of their own. */
        val tables = setOf("catalog", "installer", "ota", "cast", "wallcolor", "base")
    }
}
