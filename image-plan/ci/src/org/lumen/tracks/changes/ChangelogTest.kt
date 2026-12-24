// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.changes

import org.lumen.imageplan.AppLists
import org.lumen.imageplan.Beta
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Capabilities
import org.lumen.imageplan.Component
import org.lumen.imageplan.Declaration
import org.lumen.imageplan.DeclaredRoutes
import org.lumen.imageplan.Hardware
import org.lumen.imageplan.Profile
import org.lumen.imageplan.Target

private val common = Component("demo-hal", "demo-transport")
private val other = Component("demo-hal", "demo-other-transport")

private fun declaration(id: String, brand: String, component: Component, target: Target) = Declaration(
    Profile(
        id, Hardware(brand, "demo-vendor", "demo-platform", null, null),
        Capabilities(target, "demo-fs", component, "demo-slots"),
        DeclaredRoutes("demo-flow", "demo-engine", "demo-revision", null),
        listOf("v1.0.0", "v1.1.0"), AppLists(emptyList(), emptyList()), listOf(id),
        "demo-recipe", Beta.REVIEW_ONLY, emptyMap(),
    ),
    "v1.0.0", Boundary.DECLARATION_ONLY,
)

fun main(args: Array<String>) {
    val alpha = declaration("demo-alpha", "DemoBrandA", common, Target.ARM32)
    val beta = declaration("demo-beta", "DemoBrandB", common, Target.ARM64)
    val matrix = listOf(beta, declaration("demo-gamma", "DemoBrandA", other, Target.ARM64),
        alpha.copy(stock = "v1.1.0"), alpha)
    val shared = ApprovedChange("z-shared", common, "Синтетическое общее изменение")
    val exclude = ApprovedChange("a-scoped", common, "Синтетическое изменение с исключением", setOf("demo-beta"))

    when (args.single()) {
        "shared-exclusion-determinism" -> {
            val changes = listOf(shared, exclude, shared, exclude.copy(excludedModels = emptySet()))
            val expected = listOf(
                "demo-alpha" to listOf(ChangelogEntry(exclude.id, exclude.text), ChangelogEntry(shared.id, shared.text)),
                "demo-beta" to listOf(ChangelogEntry(shared.id, shared.text)),
                "demo-gamma" to emptyList(),
            )
            for (orderedMatrix in listOf(matrix, matrix.reversed())) {
                for (orderedChanges in listOf(changes, changes.reversed())) {
                    check(changelogByModel(orderedMatrix, orderedChanges).toList() == expected)
                }
            }
            println("shared-exclusion-determinism: assertions satisfied")
        }
        "conflicting-text" -> changelogByModel(matrix, listOf(shared,
            shared.copy(component = other, text = "Другой синтетический текст")))
        "unknown-exclusion" -> changelogByModel(matrix, listOf(exclude.copy(excludedModels = setOf("demo-typo"))))
        else -> error("unknown case")
    }
}
