// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packwire

import org.lumen.imageplan.treebind.TreeBind
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW

/**
 * Writes what the approved plan of one pair requires of its layout.txt, for packwirePrepare and paxReceiptVerify.
 * Takes no tree, inventory or layout record, so that a delivery cannot vouch for itself. Data only, never an approval.
 */
internal object PackWirePlanExport {
    fun export(plans: TreeBind, model: String, stock: String, destination: Path, /** Only of a base that rests on something else than a record of its build. */ origin: String? = null) {
        val review = plans.approved(model, stock)
        val key = review.key
        Files.writeString(destination, buildString {
            appendLine("schema=packwire-plan-v1")
            appendLine("pairId=${key.model}-${key.stock}")
            appendLine("layoutId=${key.binding.layoutId}")
            appendLine("baseArtifactSha256=${key.binding.baseArtifactSha256}")
            appendLine("partition=${key.binding.partition}")
            // Only for a pair with reviewed capabilities. The plan of any other pair forbids them by saying nothing.
            review.capabilitiesSha256?.let { appendLine("capabilitiesSha256=$it") }
            origin?.let { appendLine("baseOrigin=$it") }
        }, CREATE_NEW)
    }
}
