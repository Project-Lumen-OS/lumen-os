// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

private const val XGIMI_64_STOCK = "v6.15.58"
private const val XGIMI_32_STOCK = "v1.2.11"
private const val DANGBEI_STOCK = "v6.9.26"
private const val JMGO_STOCK = "1.1.52.6"

private data class LayoutAbi(
    val model: String, val stock: String, val system: String, val primary: String, val boundary: Boundary
)

internal fun Planner.layoutAbiRegression() {
    // Fixed 04V target tuples; the common platform isn't an ABI.
    val cases = listOf(
        LayoutAbi("g0082", XGIMI_64_STOCK, "arm64", "arm64-v8a", Boundary.DECLARATION_ONLY),
        LayoutAbi("g0171", XGIMI_32_STOCK, "arm32", "armeabi-v7a", Boundary.DECLARATION_ONLY)
    )
    for (expected in cases) {
        val plan = plan(expected.model, expected.stock)
        check(plan.declaration.boundary == expected.boundary)
        val event = plan.events.single { it.action == "target" }
        check(event.enabled && listOf(event.item, event.input, event.output) ==
            listOf(expected.system, "mt5877", expected.primary)) { "target event ABI of ${expected.model}" }
        val layout = AppLayout.resolve(this, expected.model, expected.stock)
        check(layout.target.system == expected.system && layout.target.primary == expected.primary) {
            "layout target ABI of ${expected.model}"
        }
    }
}

internal fun Planner.stockOwnershipRegression() {
    // Each positive is accepted by its owner. An actually admitted stock is still foreign to its peer.
    val stocks = linkedMapOf("g0082" to XGIMI_64_STOCK, "g0171" to XGIMI_32_STOCK, "kd11cn" to JMGO_STOCK)
    for ((model, stock) in stocks) {
        val own = AppLayout.resolve(this, model, stock).declaration
        check(own.profile.id == model && own.stock == stock)
        for ((other, foreign) in stocks) if (other != model) {
            rejects("unknown stock") { plan(model, foreign) }
            rejects("unknown stock") { AppLayout.resolve(this, model, foreign) }
        }
    }
    // An unsupported but well-formed same-model neighbour must not resolve by prefix or by range.
    rejects("unknown stock") { AppLayout.resolve(this, "g0082", "v6.15.59") }
}

internal fun Planner.brandComponentRegression() {
    val shared = Component("mt9681-aidl", "aidl")
    val control = listOf(
        Triple("g0171", XGIMI_32_STOCK, "xgimi"),
        Triple("g0153", DANGBEI_STOCK, "dangbei"),
        Triple("kd11cn", JMGO_STOCK, "jmgo"),
        Triple("g0082", XGIMI_64_STOCK, "xgimi")
    )
    for ((model, stock, brand) in control) {
        val base = plan(model, stock)
        val changed = plan(model, stock, componentVersions = mapOf(shared to 2))
        val expected = when (model) {
            "g0171", "g0153" -> shared
            "kd11cn" -> Component("jmgo-hidl", "hidl")
            else -> Component("hidl-gmpf", "hidl")
        }
        check(base.declaration.profile.hardware.brand == brand && base.declaration.profile.capabilities.component == expected)
        val component = base.events.single { it.action == "component" }
        check(component.enabled && component.item == expected.hal && component.input == expected.transport && component.output == "1")
        check(changed.declaration == base.declaration && changed.finding == base.finding && changed.store == base.store)
        val revision = if (model == "g0171" || model == "g0153") "2" else "1"
        check(changed.events == base.events.map { if (it === component) it.copy(output = revision) else it }) {
            "shared revision must follow the component, not the brand or SoC ($model)"
        }
    }
}

internal fun Planner.heldAppOrderRegression() {
    // Fixed ordered 04V review lists, not counts or two sides of the same runtime registry lookup.
    val build = ("LumenEyeGuard LumenPowerOverlay LumenDsuInstall LumenProjector LumenTvInput LumenSetup " +
        "LumenHome LumenMiracast LumenWifiP2pOverlay LumenKeyboard LumenUpdater LumenPackageInstallerOverlay " +
        "LumenSystemUIOverlay LumenFiles LumenStore").split(' ')
    val device = ("LumenEyeGuard LumenPowerOverlay LumenProjector LumenTvInput LumenSetup LumenHome " +
        "LumenMiracast LumenWifiP2pOverlay LumenKeyboard LumenPackageInstallerOverlay LumenSystemUIOverlay " +
        "LumenFiles LumenStore").split(' ')
    val held = plan("held000", "v1.0.1")
    check(held.declaration.boundary == Boundary.HOLD && held.declaration.profile.beta == Beta.HOLD)
    // The layer declares arm32, and the held model does not override that fact.
    // No layout or resource target is required to inspect a declaration.
    val abi = held.declaration.profile.capabilities.abi
    check(abi == Target.ARM32 && abi.system == "arm32" && abi.primary == "armeabi-v7a") {
        "inherited declaration ABI of the held model"
    }
    val target = held.events.single { it.action == "target" }
    check(target.enabled && target.item == abi.system && target.output == abi.primary) { "target ABI of the held model" }
    check(held.declaration.profile.apps.build == build) { "build order of the held model (15)" }
    check(held.declaration.profile.apps.device == device) { "device order of the held model (13)" }
    check(held.events.filter { it.enabled }.map { it.action } ==
        listOf("select", "target", "component", "review", "store", "hold"))
    rejects("held profile") { AppLayout.resolve(this, "held000", "v1.0.1") }
}
