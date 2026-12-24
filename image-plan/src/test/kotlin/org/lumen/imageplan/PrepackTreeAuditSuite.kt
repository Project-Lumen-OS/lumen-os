// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import org.lumen.tracks.gateproof.GateReceipt

/** Every audit scenario in one JVM. The locked list keeps a removed scenario from narrowing the run. */
private val scenarios = listOf(
    "exact", "missing-base", "missing-delta", "missing-policy", "missing-policy-row", "extra-policy-row",
    "unresolved-policy", "unresolved-reference", "mode", "uid", "gid", "context", "foreign-policy",
    "unannounced-content", "unannounced-length", "extra", "missing", "link-text", "linked-directory",
    "linked-root", "hardlink", "duplicate-delta", "stale-delta", "orphan",
)

/** Arguments: existing private scratch directory, then "all" or a comma-separated list. */
fun main(args: Array<String>) {
    require(args.size == 2) { "scratch and selection required" }
    val selected = if (args[1] == "all") scenarios else args[1].split(',')
    require(selected.distinct().size == selected.size && selected.all { it in scenarios }) { "unknown or repeated scenario" }
    val passed = mutableListOf<String>()
    for (name in selected) {
        PrepackTreeAuditChecks.main(arrayOf(name, args[0]))
        passed += name
    }
    println("PREPACK TREE ${selected.size}/${scenarios.size} neutral trees")
    if (passed.isNotEmpty()) GateReceipt.asked()?.write(scenarios, passed)
}
