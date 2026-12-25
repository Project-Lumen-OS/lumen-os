// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.apkdelta

import java.nio.charset.CharacterCodingException
import java.nio.file.Path
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.AppTree
import org.lumen.imageplan.Content
import org.lumen.imageplan.PrepackTreeAudit.ApprovedDelta
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.apkdelta.ApkDeltaIssue.*
import org.lumen.imageplan.treebind.TreeBindBound
import org.lumen.imageplan.treebind.TreeBindDeclared
import org.lumen.imageplan.treebind.TreeBindDigest
import org.lumen.imageplan.treebind.TreeBindReceipt

// The epoch of the full app trees in 09. Here it only enters their identity.
private const val APP_TREE_TIME = 946684800L

internal enum class ApkDeltaIssue { LAYOUT, CONTENT, CHANGE_MISSING, CHANGE_REPEATED, SIZE, SHA, DELTA }

internal class ApkDeltaRejected(val issue: ApkDeltaIssue, val app: String? = null, cause: Throwable? = null) :
    IllegalStateException("apk delta: $issue" + cause?.message?.let { " ($it)" }.orEmpty(), cause)

/** [appTree] is the [AppTree.identity] of exactly the matched contents. Not permission to package. */
internal data class ApkDeltaReceipt(val tree: TreeBindReceipt, val appTree: String)

private fun demand(ok: Boolean, issue: ApkDeltaIssue, app: String? = null) {
    if (!ok) throw ApkDeltaRejected(issue, app)
}

/**
 * Joins the producers' [Content] to the delta behind a [TreeBindBound]. The bind proves that the delta
 * is the reviewed one and the audit that the stage equals it, but neither knows the producers' digests.
 * Only placements of the layout are compared: other reviewed changes have no producer contract here.
 * No app is opened. Once the audit of this very delta passes, its rows are the facts of the stage.
 */
internal object ApkDelta {
    /** Call instead of [TreeBindBound.audit], with the delta given to the bind. */
    fun audit(
        bound: TreeBindBound, stage: Path, layout: AppLayout, contents: List<Content>,
        delta: TreeBindDeclared<ApprovedDelta>,
    ): ApkDeltaReceipt {
        // The caller may still hold these lists. Compare and digest one private copy.
        val inputs = contents.toList()
        val rows = delta.run { copy(body = body.copy(edits = body.edits.toList())) }
        demand(rows.key.binding.layoutId == layout.identity, LAYOUT)
        // AppTree owns the contract: complete, ordered, this layout, committed, compatible ABI.
        val tree = try {
            AppTree(layout, inputs, APP_TREE_TIME)
        } catch (e: IllegalArgumentException) {
            throw ApkDeltaRejected(CONTENT, cause = e)
        }
        val byApp = inputs.associateBy { it.app }
        val byPath = rows.body.edits.groupBy { it.path }
        for ((app, path) in bound.root.place(layout)) {
            val content = byApp.getValue(app)
            val edits = byPath[path].orEmpty()
            demand(edits.size < 2, CHANGE_REPEATED, app)
            val file = edits.singleOrNull()?.after?.payload as? Payload.Regular
                ?: throw ApkDeltaRejected(CHANGE_MISSING, app)
            demand(file.length == content.size, SIZE, app)
            demand(file.sha256 == content.sha256, SHA, app)
        }
        val receipt = bound.audit(stage)
        // The rows compared above must be the audited ones, not another description of the same model.
        val sha = try { TreeBindDigest.delta(rows) } catch (_: CharacterCodingException) { null }
        demand(sha == receipt.review.deltaSha256, DELTA)
        return ApkDeltaReceipt(receipt, tree.identity)
    }
}
