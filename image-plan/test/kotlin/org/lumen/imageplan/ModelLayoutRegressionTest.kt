// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import org.lumen.models.Beta
import org.lumen.models.Boundary

private data class LayoutAbi(
    val model: String, val system: String, val primary: String, val boundary: Boundary
)

internal fun Planner.layoutAbiRegression() {
    // Fixed 04V target tuples; the common platform isn't an ABI.
    val cases = listOf(
        LayoutAbi("g0082", "arm64", "arm64-v8a", Boundary.DECLARATION_ONLY),
        LayoutAbi("g0171", "arm32", "armeabi-v7a", Boundary.DECLARATION_ONLY)
    )
    for (expected in cases) {
        val plan = plan(expected.model)
        check(plan.profile.boundary == expected.boundary)
        val event = plan.events.single { it.action == "target" }
        check(event.enabled && listOf(event.item, event.input, event.output) ==
            listOf(expected.system, "mt5877", expected.primary)) { "target event ABI of ${expected.model}" }
        val layout = AppLayout.resolve(this, expected.model)
        check(layout.target.system == expected.system && layout.target.primary == expected.primary) {
            "layout target ABI of ${expected.model}"
        }
    }
}

internal fun Planner.brandComponentRegression() {
    val shared = Component("mt9681-aidl", "aidl")
    val control = listOf(
        "g0171" to "xgimi",
        "g0153" to "dangbei",
        "kd11cn" to "jmgo",
        "g0082" to "xgimi"
    )
    for ((model, brand) in control) {
        val base = plan(model)
        val changed = plan(model, componentVersions = mapOf(shared to 2))
        val expected = when (model) {
            "g0171", "g0153" -> shared
            "kd11cn" -> Component("jmgo-hidl", "hidl")
            else -> Component("hidl-gmpf", "hidl")
        }
        check(base.profile.hardware.brand == brand && base.profile.capabilities.component == expected)
        val component = base.events.single { it.action == "component" }
        check(component.enabled && component.item == expected.hal && component.input == expected.transport && component.output == "1")
        check(changed.profile == base.profile && changed.store == base.store)
        val revision = if (model == "g0171" || model == "g0153") "2" else "1"
        check(changed.events == base.events.map { if (it === component) it.copy(output = revision) else it }) {
            "shared revision must follow the component, not the brand or SoC ($model)"
        }
    }
}

/** What is said about a model on hold can be read, and nothing is planned for it. */
internal fun Planner.heldModelChecks() {
    val held = plan("held000")
    val profile = held.profile
    check(profile.boundary == Boundary.HOLD && profile.beta == Beta.HOLD)
    check(profile.routes.image == "none" && profile.routes.flow == "live" && profile.routes.engine == "none")
    val abi = profile.capabilities.abi
    val target = held.events.single { it.action == "target" }
    check(abi == Target.ARM32 && target.enabled && target.item == abi.system && target.output == abi.primary) { "target ABI of the held model" }
    check(held.events.filter { it.enabled }.map { it.action } == listOf("select", "target", "component", "review", "store", "hold"))
    rejects("held profile") { AppLayout.resolve(this, "held000") }
}
