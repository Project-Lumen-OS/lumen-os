// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.file.Path

/** What an own app has to be for the home key. PERSISTENT and PLAIN also say whether the system keeps it running. */
internal enum class LayerRole { SETUP, HOME, PERSISTENT, PLAIN, NOHOME; val word = name.lowercase() }

/** The app at [place] below the system directory has the package name [app] and this [role]. */
internal data class LayerRoleRow(val place: String, val app: String, val role: LayerRole)

/**
 * Who answers the home key. The first start belongs to the setup app and later the home key to one launcher. If another privileged app
 * asks for it with the same priority, Android shows a chooser instead. Only a privileged app may ask for a priority at all.
 */
internal object LayerEditRoles {
    private const val NAME = 0x01010003
    private const val PERSISTENT = 0x0101000d
    private const val ENABLED = 0x0101000e
    private const val PRIORITY = 0x0101001c
    private const val HOME = "android.intent.category.HOME"
    private const val WIZARD = "android.intent.category.SETUP_WIZARD"
    private const val FIRST = 10

    /** One filter of a manifest. [live] means that Android will ask it: it belongs to an activity that is not switched off. */
    private class Filter(val priority: Int, val live: Boolean) { val categories = mutableSetOf<String>() }
    private class App(val name: String?, val persistent: Boolean, val filters: List<Filter>) {
        val home = filters.filter { HOME in it.categories }.map { it.priority }
        val live = filters.filter { it.live && HOME in it.categories }.map { it.priority }
    }

    /** One line for every app that is not what its row says or that takes the home key from them. [apps] are the packages of the finished tree by their place. */
    fun problems(rows: List<LayerRoleRow>, apps: Map<String, Path>): List<String> {
        layerDemand(rows.isNotEmpty() && rows.distinctBy { it.place }.size == rows.size) { "roles: none, or a place twice" }
        for (role in listOf(LayerRole.SETUP, LayerRole.HOME)) layerDemand(rows.count { it.role == role } <= 1) { "roles: more than one ${role.word}" }
        val problems = mutableListOf<String>()
        val own = rows.associateWith { app(apps[it.place] ?: layerRefuse("roles: no package at ${it.place}")) }
        for ((row, app) in own) if (app.name != row.app || !fits(app, row.role))
            problems += "${row.place}: ${app.name}, persistent ${app.persistent}, home ${app.home}, and not ${row.app} as ${row.role.word}"
        val setup = rows.find { it.role == LayerRole.SETUP }
        val home = rows.find { it.role == LayerRole.HOME }
        val priority = home?.let { own.getValue(it).home.maxOrNull() }
        if (setup != null || home != null) for ((place, file) in apps.toSortedMap()) if (LayerPlaces.privileged.matches(place) && place != setup?.place && place != home?.place) {
            val top = app(file).live.maxOrNull() ?: continue
            if (setup != null && top >= FIRST) problems += "$place: asks for the home key with $top, as the setup app with $FIRST"
            else if (priority != null && top >= priority) problems += "$place: asks for the home key with $top, the launcher with $priority"
        }
        return problems
    }

    private fun fits(app: App, role: LayerRole): Boolean = when (role) {
        LayerRole.SETUP -> app.home == listOf(FIRST) && app.filters.none { WIZARD in it.categories }
        LayerRole.HOME -> app.home.isNotEmpty() && app.home.max() < FIRST
        LayerRole.PERSISTENT -> app.persistent && app.home.isEmpty()
        LayerRole.PLAIN -> !app.persistent && app.home.isEmpty()
        LayerRole.NOHOME -> app.home.isEmpty()
    }

    private fun app(file: Path): App {
        var name: String? = null
        var persistent = false
        var running = true
        var activity: Int? = null
        var enabled = true
        val filters = mutableListOf<Filter>()
        var inside: Int? = null                                     // the depth of the filter that is open: <queries> have categories too
        LayerManifest.read(file) { tag ->
            if (activity?.let { tag.depth <= it } == true) activity = null
            if (inside?.let { tag.depth <= it } == true) inside = null
            when (tag.name) {
                "manifest" -> name = tag.text(0, "package")
                "application" -> { persistent = tag.flag(PERSISTENT, "persistent") == true; running = tag.flag(ENABLED, "enabled") != false }
                "activity", "activity-alias" -> { activity = tag.depth; enabled = tag.flag(ENABLED, "enabled") != false }
                "intent-filter" -> { inside = tag.depth; filters += Filter(tag.number(PRIORITY, "priority") ?: 0, activity != null && running && enabled) }
                "category" -> if (inside != null) tag.text(NAME, "name")?.let { filters.last().categories += it }
            }
        }
        return App(name, persistent, filters)
    }
}
