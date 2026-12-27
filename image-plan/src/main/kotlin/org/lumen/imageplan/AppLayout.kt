// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import org.lumen.models.Boundary

/** [path] is below the system directory. */
internal data class Placement(val app: String, val path: String, val attributes: ImageAttributes)

/**
 * The apps of one model at their places, in the order in which the model names them. [identity] stands for all of it. It goes into the
 * digests of a review, so a review of another layout is none of this one.
 */
internal class AppLayout private constructor(val profile: Profile, val entries: List<Placement>, val identity: String) {
    val target = profile.capabilities.abi
    val required = entries.map { it.app }

    companion object {
        /** Those of every app in every published image. */
        private val attributes = ImageAttributes("0644", 0, 0, "u:object_r:system_file:s0")

        fun resolve(planner: Planner, model: String): AppLayout {
            val p = planner.registry.model(model)
            require(p.boundary != Boundary.HOLD) { "held profile" }
            val entries = p.apps.placed.map { Placement(it, planner.places.of(it, p.recipe), attributes) }
            entries.groupBy { it.path }.values.firstOrNull { it.size > 1 }?.let { throw IllegalArgumentException("${it[0].app} and ${it[1].app} lie both at ${it[0].path}") }
            val identity = digest(buildString {
                appendLine(listOf("app-layout-v3", model, p.capabilities.abi.system, p.capabilities.abi.primary, p.capabilities.fs, p.hardware.platform, p.beta, p.boundary).joinToString("\t"))
                for (entry in entries) appendLine("${entry.app}\t${entry.path}")
            })
            return AppLayout(p, entries, identity)
        }
    }
}
