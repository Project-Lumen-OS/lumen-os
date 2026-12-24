// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.dirpolicy

/** One line per layout directory. The basis column keeps what was found or decided apart from what is proposed;
 * the proposed column names the individual fields that come from the norm. */
internal fun DirPolicyResult.report(): String {
    val profile = layout.declaration.profile
    val lines = mutableListOf(listOf("model", "stock", "abi", "path", "app", "assignment", "basis",
        "mode", "uid", "gid", "label", "proposed", "detail"))
    fun row(path: String, app: String, origin: String, vararg rest: String) {
        lines += listOf(profile.id, layout.declaration.stock, layout.target.system, dirPolicyKey(prefix, path), app, origin) + rest
    }
    for (outcome in outcomes) {
        val (path, app, origin) = outcome.directory
        when (outcome) {
            is DirPolicyStop -> row(path, app, origin, "STOPPED", "-", "-", "-", "-", "-", outcome.issue.name)
            is DirPolicyEntry -> {
                val (basis, detail) = when (val reason = outcome.reason) {
                    is DirPolicyReason.Inherited -> "OBSERVED_IN_BASE" to reason.baseArtifactSha256
                    is DirPolicyReason.Exception -> "EXCEPTION" to "${reason.evidenceSha256} ${reason.justification}"
                    is DirPolicyReason.Recipe -> "RECIPE" to reason.sources.joinToString(" ")
                    DirPolicyReason.Norm -> "PROPOSED_NORM" to "-"
                }
                val a = outcome.attributes
                row(path, app, origin, basis, a.mode, a.uid.toString(), a.gid.toString(), a.label.toString(),
                    outcome.reason.proposed.joinToString(",").ifEmpty { "-" }, detail)
            }
        }
    }
    for (path in outside) row(path, "-", "-", "OUTSIDE", "-", "-", "-", "-", "-", "-")
    require(lines.all { line -> line.none { cell -> cell.any { it.isISOControl() } } }) { "unprintable report field" }
    return lines.joinToString("\n", postfix = "\n") { it.joinToString("\t") }
}
