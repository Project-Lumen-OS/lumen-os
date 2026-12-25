// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.projectionbind

import java.nio.file.Path
import org.lumen.imageplan.ModelPackages
import org.lumen.imageplan.PrepackTreeAudit.ApprovedDelta
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.apkdelta.ApkDelta
import org.lumen.imageplan.apkdelta.ApkDeltaReceipt
import org.lumen.imageplan.projectionbind.ProjectionBindIssue.*
import org.lumen.imageplan.treebind.TreeBindBound
import org.lumen.imageplan.treebind.TreeBindDeclared

internal enum class ProjectionBindIssue { PRODUCER, REPEATED }

// A path can be sensitive; as in the audit, keep it out of the default text.
internal class ProjectionBindRejected(
    val issue: ProjectionBindIssue, val app: String? = null, val relativePath: String? = null, cause: Throwable? = null,
) : IllegalStateException("projection bind: $issue" + app?.let { " $it" }.orEmpty() +
    cause?.message?.let { " ($it)" }.orEmpty(), cause)

/** [recipes] is the build that made every app, which a content does not name. Not permission to package. */
internal data class ProjectionBindReceipt(val apks: ApkDeltaReceipt, val recipes: Map<String, String>)

/**
 * Joins the finished packages of one model to [ApkDelta.audit]. The expected apps are those of its [ModelPackages], never the stage, the delta or the files found on disk.
 * Refusals of the existing checks pass through unchanged. The packages are unsigned ones.
 */
internal object ProjectionBind {
    /** Call instead of [ApkDelta.audit], with the delta given to the bind. */
    fun audit(packages: ModelPackages, bound: TreeBindBound, stage: Path, delta: TreeBindDeclared<ApprovedDelta>): ProjectionBindReceipt {
        val layout = packages.layout
        // A content carries the digest that the file had when it was read, and it was read some time ago.
        for (apk in packages.apks) try {
            apk.check()
        } catch (e: IllegalArgumentException) {
            throw ProjectionBindRejected(PRODUCER, apk.app, cause = e)
        }
        val contents = packages.contents()
        val receipt = ApkDelta.audit(bound, stage, layout, contents, delta)
        // Every app is in its place. The same bytes must not lie anywhere else.
        val sums = contents.associate { it.app to it.sha256 }
        val placed = bound.root.place(layout).associate { it.path to sums.getValue(it.app) }
        val owners = sums.entries.associate { (app, sha256) -> sha256 to app }
        for ((path, node) in checkNotNull(receipt.tree.checked.tree).entries) {
            val sha = (node.payload as? Payload.Regular)?.sha256
            val owner = owners[sha] ?: continue
            if (placed[path] != sha) throw ProjectionBindRejected(REPEATED, owner, path)
        }
        return ProjectionBindReceipt(receipt, packages.recipes)
    }
}
