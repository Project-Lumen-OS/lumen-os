// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.Path

internal fun Registry.brandBoundaryChecks() {
    // The Xgimi vendor layer does not make the Dangbei model part of the Xgimi brand.
    val xgimi = betaReview(Request.GROUP, "xgimi")
    check(xgimi["g0171"] == Beta.REVIEW_ONLY && "g0153" !in xgimi && "kd11cn" !in xgimi) {
        "brand review must not select by vendor"
    }
    val dangbei = betaReview(Request.GROUP, "dangbei")
    check(dangbei["g0153"] == Beta.REVIEW_ONLY && dangbei.keys.all { profiles.getValue(it).hardware.brand == "dangbei" })
    check("g0153" in betaCandidates(Request.GROUP, "dangbei"))
}

internal fun Planner.sharedLayoutChecks() {
    val stock = "v1.2.11"
    val first = AppLayout.resolve(this, "g0169", stock)
    val second = AppLayout.resolve(this, "g0171", stock)
    check(first.entries == second.entries && first.required == second.required)
    val shared = first.declaration.profile.capabilities.component
    check(second.declaration.profile.capabilities.component == shared)

    val inputs = first.controls()
    AppTree(first, inputs, CONTROL_TIME)
    // Neither equal placements nor a component revision makes existing outputs reusable.
    rejects("foreign app input") { AppTree(second, inputs, CONTROL_TIME) }
    for (original in listOf(first, second)) {
        val id = original.declaration.profile.id
        val revised = AppLayout.resolve(this, id, stock, revisions = mapOf(shared to 2))
        check(revised.entries == original.entries && revised.required == original.required)
        rejects("foreign app input") { AppTree(revised, original.controls(), CONTROL_TIME) }
        AppTree(revised, revised.controls(), CONTROL_TIME)
    }
}

internal fun Planner.layoutAbiChecks() {
    // Both models share platform and HAL/transport, but not the system/app ABI.
    val arm32 = plan("g0171", "v1.2.11")
    val arm64 = plan("g0100", "v1.2.64")
    check(arm32.declaration.profile.capabilities.component == arm64.declaration.profile.capabilities.component)
    check(arm32.declaration.profile.hardware.platform == arm64.declaration.profile.hardware.platform)
    for ((planned, system, primary) in listOf(
        Triple(arm32, "arm32", "armeabi-v7a"), Triple(arm64, "arm64", "arm64-v8a")
    )) {
        val (profile, stock) = planned.declaration
        val target = planned.events.single { it.action == "target" }
        val layout = AppLayout.resolve(this, profile.id, stock)
        check(target.enabled && target.item == system && target.output == primary &&
            target.input == profile.hardware.platform && layout.target.system == system && layout.target.primary == primary) {
            "target event and layout must retain the ABI of ${profile.id}"
        }
    }
}

internal fun Planner.foreignStockChecks() {
    // Well-formed versions accepted by one model must not be inherited by a sibling.
    val first = AppLayout.resolve(this, "g0168", "v1.2.5")
    val second = AppLayout.resolve(this, "g0171", "v1.2.11")
    check(first.declaration.profile.recipe == second.declaration.profile.recipe)
    rejects("unknown stock") { AppLayout.resolve(this, "g0168", second.declaration.stock) }
    rejects("unknown stock") { AppLayout.resolve(this, "g0171", first.declaration.stock) }
}

private fun String.modelTable(id: String): String {
    val header = "[model_$id]\n"
    check(lineSequence().count { it == "[model_$id]" } == 1)
    return header + substringAfter(header).substringBefore("\n[").trimEnd()
}

internal fun heldAppOrderChecks(input: Path) {
    val snapshot = Files.readString(input)
    val held = snapshot.modelTable("held000")
    val original = Registry.parse(snapshot).plan("held000", "v1.0.1").profile.apps
    check(original.build.size == 15 && original.device.size == 13)
    // Keep length and membership intact; the 13-app device projection is ordered too.
    val reordered = listOf(original.device[1], original.device[0]) + original.device.drop(2)
    val declared = "deviceApps = '${original.device.joinToString(" ")}'"
    val changed = "deviceApps = '${reordered.joinToString(" ")}'"
    check(held.lineSequence().count { it == declared } == 1)
    rejects("hold contract") { Registry.parse(snapshot.replace(held, held.replace(declared, changed))) }
}

internal fun excludedModelIngressChecks(input: Path) {
    val snapshot = Files.readString(input)
    val table = snapshot.modelTable("g0171")
    check(table.lineSequence().count { it == "members = 'g0171'" } == 1)
    // Test the registry ingress, not another lookup of the already-excluded ID.
    val direct = table.replace("[model_g0171]", "[model_g0092]").replace("members = 'g0171'", "members = 'g0092'")
    rejects("excluded model") { Registry.parse(snapshot + "\n" + direct + "\n") }
    val alias = table.replace("members = 'g0171'", "members = 'g0171 g0092'")
    rejects("conflicting member") { Registry.parse(snapshot.replace(table, alias)) }
}

internal fun Planner.outsideWaveLayoutChecks() {
    val first = AppLayout.resolve(this, "g0058", "v1.7.116")
    val second = AppLayout.resolve(this, "g0058", "v1.8.127")
    check(first.required.size == 14 && first.required == second.required && first.entries == second.entries)
    check(first.identity != second.identity)
    val expected = mapOf("LumenKeyboard" to "product/app/LeanbackIME/LeanbackIME.apk",
        "LumenFrameworkOverlay" to "product/overlay/LumenFrameworkOverlay.apk")
    check(first.entries.filter { it.app in expected }.associate { it.app to it.path } == expected)
    // The review tree is not a device list or a beta dispatch.
    val test = AppLayout.resolve(this, "g0058", "v1.7.116", variant = ImageVariant.TEST)
    check(first.entries.none { it.app == "LumenUpdater" } && test.entries.any { it.app == "LumenUpdater" } && first.declaration.profile.apps.device.isEmpty())
    check(registry.betaCandidates(Request.GROUP, "xgimi").let { "g0171" in it && "g0058" !in it })
}

internal fun Planner.jmgoLayoutChecks() {
    val jmgo = AppLayout.resolve(this, "kd11cn", "1.1.52.6")
    val xgimi = AppLayout.resolve(this, "g0100", "v1.2.64")
    check(jmgo.declaration.profile.recipe == xgimi.declaration.profile.recipe)
    val jmgoPaths = jmgo.entries.associate { it.app to it.path }
    check(jmgoPaths["LumenFrameworkOverlay"] == "product/overlay/LumenFrameworkOverlay.apk")
    val vendorOnly = setOf("LumenEyeGuard", "LumenPowerOverlay", "LumenDsuInstall", "LumenUpdater")
    check(xgimi.entries.map { it.app }.containsAll(vendorOnly))
    check(jmgoPaths.keys.intersect(vendorOnly).isEmpty())
    // Its betas are for Lumen Live alone.
    check(jmgo.declaration.boundary == Boundary.LIVE_ONLY && registry.betaReview(Request.LIVE_SYNC, "kd11cn") == mapOf("kd11cn" to Beta.REVIEW_ONLY))
    check(registry.betaCandidates(Request.LIVE_SYNC, "kd11cn") == setOf("kd11cn"))
}
