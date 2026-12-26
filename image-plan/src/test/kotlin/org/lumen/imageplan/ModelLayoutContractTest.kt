// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.models.Beta
import org.lumen.models.Boundary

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
    val first = AppLayout.resolve(this, "g0169")
    val second = AppLayout.resolve(this, "g0171")
    check(first.entries == second.entries && first.required == second.required)
    val shared = first.profile.capabilities.component
    check(second.profile.capabilities.component == shared)

    val inputs = first.controls()
    AppTree(first, inputs, CONTROL_TIME)
    // Neither equal placements nor a component revision makes existing outputs reusable.
    rejects("foreign app input") { AppTree(second, inputs, CONTROL_TIME) }
    for (original in listOf(first, second)) {
        val id = original.profile.id
        val revised = AppLayout.resolve(this, id, revisions = mapOf(shared to 2))
        check(revised.entries == original.entries && revised.required == original.required)
        rejects("foreign app input") { AppTree(revised, original.controls(), CONTROL_TIME) }
        AppTree(revised, revised.controls(), CONTROL_TIME)
    }
}

internal fun Planner.layoutAbiChecks() {
    // Both models share platform and HAL/transport, but not the system/app ABI.
    val arm32 = plan("g0171")
    val arm64 = plan("g0100")
    check(arm32.profile.capabilities.component == arm64.profile.capabilities.component)
    check(arm32.profile.hardware.platform == arm64.profile.hardware.platform)
    for ((planned, system, primary) in listOf(
        Triple(arm32, "arm32", "armeabi-v7a"), Triple(arm64, "arm64", "arm64-v8a")
    )) {
        val profile = planned.profile
        val target = planned.events.single { it.action == "target" }
        val layout = AppLayout.resolve(this, profile.id)
        check(target.enabled && target.item == system && target.output == primary &&
            target.input == profile.hardware.platform && layout.target.system == system && layout.target.primary == primary) {
            "target event and layout must retain the ABI of ${profile.id}"
        }
    }
}

private fun String.modelTable(id: String): String {
    val header = "[model_$id]\n"
    check(lineSequence().count { it == "[model_$id]" } == 1)
    return header + substringAfter(header).substringBefore("\n[").trimEnd()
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
    val first = AppLayout.resolve(this, "g0058")
    val expected = mapOf("LumenKeyboard" to "product/app/LeanbackIME/LeanbackIME.apk",
        "LumenFrameworkOverlay" to "product/overlay/LumenFrameworkOverlay.apk")
    check(first.entries.filter { it.app in expected }.associate { it.app to it.path } == expected)
    // The review tree is no beta dispatch.
    val test = AppLayout.resolve(this, "g0058", variant = ImageVariant.TEST)
    check(first.entries.none { it.app == "LumenUpdater" } && test.entries.any { it.app == "LumenUpdater" })
    check(registry.betaCandidates(Request.GROUP, "xgimi").let { "g0171" in it && "g0058" !in it })
}

internal fun Planner.jmgoLayoutChecks() {
    val jmgo = AppLayout.resolve(this, "kd11cn")
    val xgimi = AppLayout.resolve(this, "g0100")
    check(jmgo.profile.recipe == xgimi.profile.recipe)
    val jmgoPaths = jmgo.entries.associate { it.app to it.path }
    check(jmgoPaths["LumenFrameworkOverlay"] == "product/overlay/LumenFrameworkOverlay.apk")
    val vendorOnly = setOf("LumenEyeGuard", "LumenPowerOverlay", "LumenDsuInstall", "LumenUpdater")
    check(xgimi.entries.map { it.app }.containsAll(vendorOnly))
    check(jmgoPaths.keys.intersect(vendorOnly).isEmpty())
    // Its betas are for Lumen Live alone.
    check(jmgo.profile.boundary == Boundary.LIVE_ONLY && registry.betaReview(Request.LIVE_SYNC, "kd11cn") == mapOf("kd11cn" to Beta.REVIEW_ONLY))
    check(registry.betaCandidates(Request.LIVE_SYNC, "kd11cn") == setOf("kd11cn"))
}
