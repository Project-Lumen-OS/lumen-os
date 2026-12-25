// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

import org.lumen.imageplan.profile.ModelTree
import org.lumen.imageplan.profile.ModelTree.Folder
import org.lumen.imageplan.profile.TreeModel

/** What an app needs of a model, looked up in the folders of the model and of its families from the nearest to the widest, see [ModelTree]. */
internal class ModelFolders(private val checkout: Checkout) {
    private val tree = ModelTree { name -> if (checkout.isFile(name)) checkout.text(name) else null }
    private val chains = HashMap<String, List<String>>()

    /** What [ask] gives. Whatever the tree refuses is a problem of the sources. */
    private fun <T> asked(ask: () -> T): T = try { ask() } catch (wrong: SourcesRefused) { throw wrong } catch (wrong: IllegalArgumentException) { refuse("${wrong.message}") }
    private fun facts(folder: String): Folder? = asked { tree.folder(folder) }

    /** Whether [name] is a model of its own and not a folder with notes or with a second name of another model. */
    fun isModel(name: String): Boolean = facts("devices/$name")?.has(DEVICE) ?: false

    /** The folders of [model] that say something about the device, its own one first. One that has only other tables is passed over. */
    fun of(model: String): List<String> = chains.getOrPut(model) {
        if (!isModel(model)) refuse("devices/$model: no model.toml with a table [$DEVICE]")
        asked { tree.chain("devices/$model") }.filter { it.has(DEVICE) }.map { it.path }
    }

    /** What the table [kind] of [folder] says about [key], null if it is silent. */
    fun value(folder: String, kind: String, key: String): String? = asked { tree.folder(folder)?.get(kind, key) }

    /** The word of the nearest folder of [model] about [key] of the device. */
    fun device(model: String, key: String): String? = of(model).firstNotNullOfOrNull { value(it, DEVICE, key) }

    /** Whether the table of a TOML file stands for the file [name], as [wallcolor] of `<family>.toml` does for `wallcolor.conf`. */
    fun hasTable(name: String): Boolean = kind(name)?.let { facts(name.substringBeforeLast('/'))?.has(it) } ?: false

    private fun kind(name: String): String? = name.substringAfterLast('/').takeIf { it.endsWith(".conf") }?.removeSuffix(".conf")?.takeIf { it in tables }

    /** The lines `key=value` of that table, with its comments and blank lines in their places. */
    fun table(name: String): String {
        val own = checkNotNull(facts(name.substringBeforeLast('/')))
        val kind = checkNotNull(kind(name))
        val keys = own.keys(kind).iterator()
        val lines = checkout.text(own.file).split('\n').map { it to it.trim() }
        val start = lines.indexOfFirst { (_, text) -> text.startsWith("[$kind]") }
        return lines.drop(start + 1).takeWhile { (_, text) -> !text.startsWith("[") }.dropLastWhile { (_, text) -> text.isEmpty() }.joinToString("") { (line, text) ->
            (if (text.isEmpty() || text.startsWith("#")) line else keys.next().let { key -> "$key=${asked { own[kind, key] }}" }) + "\n"
        }
    }

    /** The file or folder [name] of the nearest folder of [model] that has one, null if none has. */
    fun find(model: String, name: String): String? = of(model).map { "$it/$name" }.firstOrNull { checkout.isFile(it) || checkout.isFolder(it) || hasTable(it) }

    private companion object {
        const val DEVICE = TreeModel.DEVICE
        /** The tables that a program reads as a file of their own. */
        val tables = setOf("catalog", "installer", "ota", "cast", "wallcolor", "base")
    }
}
