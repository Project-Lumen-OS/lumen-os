// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.receiptbind

import java.nio.file.Path
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Content
import org.lumen.imageplan.PairPackages
import org.lumen.imageplan.PrepackTreeAudit.ApprovedDelta
import org.lumen.imageplan.apkdelta.ApkDelta
import org.lumen.imageplan.apkdelta.ApkDeltaReceipt
import org.lumen.imageplan.inputreceipt.ConfirmedInput
import org.lumen.imageplan.inputreceipt.InputSubject
import org.lumen.imageplan.inputreceipt.InputUse
import org.lumen.imageplan.inputreceipt.SourceInput
import org.lumen.imageplan.projectionbind.ProjectionBind
import org.lumen.imageplan.projectionbind.ProjectionBindReceipt
import org.lumen.imageplan.treebind.TreeBindDeclared
import org.lumen.imageplan.treebind.TreeBindInput

/** A tree confirmed for packaging, not only for a comparison. Issued only by [bindPackaging]. */
internal sealed interface PackagingBound {
    val input: ConfirmedInput

    /** [ProjectionBind.audit] with the delta given to the bind: the apps are the finished packages of the pair. */
    fun audit(stage: Path, packages: PairPackages): PackagingAudit

    /**
     * [ApkDelta.audit] for contents that no producer stands behind, such as those of a neutral tree. The tree is
     * checked the same way, but the result is no [PackagingAudit] and cannot become one.
     */
    fun auditContents(stage: Path, layout: AppLayout, contents: List<Content>): ApkDeltaReceipt
}

/**
 * The type for whoever hands a tree over to the packer: the receipts inside are the same for a comparison
 * and cannot tell. Issued only by [PackagingBound.audit]. Not permission to package.
 */
internal sealed interface PackagingAudit {
    val input: ConfirmedInput
    val receipt: ProjectionBindReceipt
}

private class PackagingAudited(override val input: ConfirmedInput, override val receipt: ProjectionBindReceipt) : PackagingAudit

private class PackagingSession(
    private val bound: ReceiptBindBound, private val delta: TreeBindDeclared<ApprovedDelta>,
) : PackagingBound {
    override val input get() = bound.input

    override fun audit(stage: Path, packages: PairPackages): PackagingAudit {
        // The pair is the confirmed one. Nobody can name another here.
        require(packages.layout.declaration.run { profile.id to stock } == bound.input.subject.run { model to stock }) { "packages of another pair" }
        return PackagingAudited(bound.input, ProjectionBind.audit(packages, bound.tree, stage, delta))
    }

    override fun auditContents(stage: Path, layout: AppLayout, contents: List<Content>): ApkDeltaReceipt =
        ApkDelta.audit(bound.tree, stage, layout, contents, delta)
}

/**
 * [ReceiptBind.bind] for packaging. The use is not a parameter: an image recorded only for a comparison is
 * refused with the other documents, before the base is opened. Nothing turns a [ReceiptBindBound] into a
 * [PackagingBound]. After a comparison, packaging is a new request and needs a use record of its own.
 */
internal fun ReceiptBind.bindPackaging(subject: InputSubject, sources: List<SourceInput>?, input: TreeBindInput): PackagingBound =
    PackagingSession(bind(subject, InputUse.PACKAGING, sources, input), input.delta)
