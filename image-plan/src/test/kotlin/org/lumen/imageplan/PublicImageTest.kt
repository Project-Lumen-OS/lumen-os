// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

/** Rows of the recipe that the plan switches otherwise than [flags] say, as action and app. */
internal fun Planner.disagreements(row: Declaration, flags: Set<String>): Set<String> {
    fun holds(guard: String) = guard == "*" || guard.split(',').all { (it.removePrefix("!") in flags) != it.startsWith("!") }
    val active = mutableMapOf(row.profile.recipe to true)
    val rows = plan(row.profile.id, row.stock).events.filter { it.origin != "contract" }
    check(rows.isNotEmpty()) { "no rows for ${row.profile.id}" }
    return rows.filter { event ->
        val on = holds(event.guard) && active.getValue(event.origin.substringBefore(':'))
        if (event.action == Action.include.name) active[event.item] = on
        event.enabled != on
    }.map { "${it.action} ${it.item}" }.toSet()
}

/** The plan is the one of the public image: every row of every recipe is on or off as there. */
internal fun Planner.publicImageChecks() {
    val rows = registry.planned()
    check(rows.map { it.profile.id }.containsAll(publishedFlags.keys))
    for (row in rows) {
        val id = row.profile.id
        val found = registry.publicFlags(id).map { disagreements(row, it) }
        check(found.any { it.isEmpty() }) { "$id ${row.stock}: not as in the public image: $found" }
    }
    testImageChecks()
}

/**
 * LumenInfo is built for the hb line and stands in its test images only. The same for the
 * updater of the Play 6, whose public image takes no update over the network.
 */
private fun Planner.testImageChecks() {
    val info = Triple("LumenInfo", "priv-app/LumenInfo/LumenInfo.apk", "hb:143:3")
    val updater = Triple("LumenUpdater", "app/LumenUpdater/LumenUpdater.apk", "play6:125:3")
    // The recipe places the app, so every model with this recipe has it. The numbers are the ones of the public images.
    val public = mapOf("hb" to info, "play6" to updater)
    val sizes = mapOf("g0130" to 15, "g0147" to 13, "g0058" to 14)
    check(registry.profiles.filterValues { it.apps.test.isNotEmpty() }.mapValues { it.value.apps.test } ==
        registry.profiles.filterValues { it.recipe in public }.mapValues { listOf(public.getValue(it.value.recipe).first) })
    for ((profile, stock) in registry.matrix()) {
        val id = profile.id
        val only = public[profile.recipe]
        if (only == null) {
            rejects("no test image") { plan(id, stock, variant = ImageVariant.TEST) }
            continue
        }
        val (name, path, origin) = only
        val shared = profile.capabilities.component
        val open = AppLayout.resolve(this, id, stock)
        val test = AppLayout.resolve(this, id, stock, variant = ImageVariant.TEST)
        check(open.entries.size == (sizes[id] ?: open.entries.size) && open.required == profile.apps.build - name) { "public image of $id" }
        check(test.required == profile.apps.build && test.entries.filterNot { it.app == name } == open.entries)
        val own = test.entries.single { it.app == name }
        check(own.path == path && own.origin == origin && test.identity != open.identity)
        // A new revision of the shared part leaves the variant as it is.
        val revised = plan(id, stock, componentVersions = mapOf(shared to 2), variant = ImageVariant.TEST)
        val priors = registry.matrix().map { plan(it.profile.id, it.stock, variant = if (it.profile.id == id) ImageVariant.TEST else ImageVariant.PUBLIC) }
        check(replanComponent(priors, shared, 2).single { it.declaration == revised.declaration } == revised)
    }
}
