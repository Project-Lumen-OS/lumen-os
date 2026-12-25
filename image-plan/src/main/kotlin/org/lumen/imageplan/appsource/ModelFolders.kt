// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

import org.lumen.imageplan.profile.ModelTree
import org.lumen.imageplan.profile.TreeModel

/** What an app needs of a model, looked up in the folders of the model and of its families from the nearest to the widest, see [ModelTree]. */
internal class ModelFolders(private val checkout: Checkout) {
    private val tree = ModelTree { name -> if (checkout.isFile(name)) checkout.text(name) else null }
    private val known = HashMap<String, TreeModel>()

    /** What [ask] gives. Whatever the tree refuses is a problem of the sources. */
    private fun <T> asked(ask: () -> T): T = try { ask() } catch (wrong: SourcesRefused) { throw wrong } catch (wrong: IllegalArgumentException) { refuse("${wrong.message}") }

    /** Whether [name] is a model of its own and not a folder with notes or with a second name of another model. */
    fun isModel(name: String): Boolean = asked { tree.folder("devices/$name") }?.has(TreeModel.DEVICE) ?: false

    private fun model(name: String): TreeModel = known.getOrPut(name) {
        if (!isModel(name)) refuse("devices/$name: no model.toml with a table [${TreeModel.DEVICE}]")
        asked { tree.model(name) }
    }

    /** The folders of [model], its own one first. */
    fun of(model: String): List<String> = model(model).run { listOf(own) + families }.map { it.path }

    /** The word of [model] about [key] of the device. */
    fun device(model: String, key: String): String? = asked { model(model)[TreeModel.DEVICE, key] }

    /** The words of the table that the name of a file stands for, as `wallcolor.conf` in the folder of a model does for [wallcolor] of the model. None if it stands for no table. */
    fun table(name: String): Map<String, String> {
        val (model, kind) = tables.matchEntire(name)?.destructured ?: return emptyMap()
        return if (kind in TreeModel.shared && isModel(model)) asked { model(model).table(kind) } else emptyMap()
    }

    /** The file or folder [name] of the nearest folder of [model] that has one, or the table of the model with this name. Null if there is neither. */
    fun find(model: String, name: String): String? = of(model).map { "$it/$name" }.firstOrNull { checkout.isFile(it) || checkout.isFolder(it) } ?: "devices/$model/$name".takeIf { table(it).isNotEmpty() }

    private companion object {
        val tables = Regex("devices/([^/]+)/([^/]+)\\.conf")
    }
}
