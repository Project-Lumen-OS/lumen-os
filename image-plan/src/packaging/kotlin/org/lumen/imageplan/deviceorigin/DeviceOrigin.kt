// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.deviceorigin

import java.nio.file.Path
import org.lumen.imageplan.deviceorigin.DeviceOriginIssue.*
import org.lumen.imageplan.devicejoin.DeviceJoinDeclared
import org.lumen.imageplan.devicejoin.DeviceJoinReport
import org.lumen.imageplan.devicejoin.verifyRead
import org.lumen.imageplan.deviceproof.DeviceProof
import org.lumen.imageplan.deviceproof.DeviceProofBuild
import org.lumen.imageplan.deviceproof.DeviceProofMode
import org.lumen.imageplan.deviceproof.DeviceProofPacking
import org.lumen.imageplan.packchain.PackAdmitted

/**
 * What was known before the packer started. Each part comes from its own owner and is null when that owner gave nothing.
 * Never complete it from [DeviceProofPacking], the image or a DeviceProofListing: a listing names the finished image,
 * so it is always a record of afterwards.
 */
internal data class DeviceOriginBefore(
    /** The checked tree and the published producers of its apps. Only PackRoute issues it, without ever seeing the finished image. */
    val admitted: PackAdmitted?,
    /** The sources, mode and build ID that were ordered. Neither [admitted] nor an image names any of them. */
    val ordered: DeviceProofBuild?,
    val declared: DeviceJoinDeclared?,
    /** PackagingTarget.revisionId of the identity behind [declared], which leaves it out. */
    val revisionId: String?,
)

internal enum class DeviceOriginIssue {
    NO_ADMISSION, ADMITTED_PAIR, ADMITTED_TREE, NO_REVISION, REVISION,
    NO_ORDER, ORDERED_MODE, ORDERED_VARIANT, ORDERED_COMMIT, ORDERED_TREE, ORDERED_BUILD,
}

/** [findings] is where the records from before and after disagree, [join] what the image itself shows. There is no accepted state. */
internal class DeviceOriginReport(
    private val request: String, val join: DeviceJoinReport, val findings: List<DeviceOriginIssue>,
) {
    fun summary() = "DEVICEORIGIN BLOCKED $request image=${join.imageSha256 ?: "-"} candidate=NOT_ISSUED " +
        (join.evidence + findings + join.findings).joinToString(" ")
}

/**
 * [verifyRead] with everything that was known before packing compared with what the packing run and the image say after it.
 * DeviceProof ties the listing to the packing, so a record that equals the packing equals the listing as well.
 *
 * Agreement is not origin. A record copied from the result gives the same report as one written before it, and nothing
 * in these types can tell them apart. Therefore the ORIGIN refusal of [verifyRead] stays in every report.
 */
internal fun DeviceProof.verifyOrigin(
    model: String, stock: String, mode: DeviceProofMode, candidate: Path?, packing: DeviceProofPacking?, before: DeviceOriginBefore,
): DeviceOriginReport {
    val join = verifyRead(model, stock, mode, candidate, packing, before.declared)
    val findings = mutableListOf<DeviceOriginIssue>()
    fun demand(ok: Boolean, issue: DeviceOriginIssue) { if (!ok) findings += issue }

    val admitted = before.admitted
    if (admitted == null) findings += NO_ADMISSION else {
        val row = admitted.layout.declaration
        demand(row.profile.id == model && row.stock == stock, ADMITTED_PAIR)
        // The receipt of a neutral tree or of a comparison has the same type as an admitted one. A receipt can also carry
        // the review of another tree, so the entries themselves are compared.
        if (packing != null) {
            val own = admitted.checked.tree
            val used = packing.audit
            demand(used.review == own.review && used.checked.tree?.entries == own.checked.tree?.entries &&
                packing.evidence == admitted.evidence, ADMITTED_TREE)
        }
    }
    // The approved revision is the one that the admission was confirmed for. No other record has one to compare.
    if (before.revisionId == null) findings += NO_REVISION
    else if (admitted != null) demand(before.revisionId == admitted.apps.input.revisionId, REVISION)

    val ordered = before.ordered
    if (ordered == null) findings += NO_ORDER else {
        val made = packing?.build ?: ordered // without a run only the declaration is left to compare
        demand(ordered.mode == mode, ORDERED_MODE)
        demand(ordered.variant == made.variant, ORDERED_VARIANT)
        demand(ordered.commit == made.commit, ORDERED_COMMIT)
        demand(ordered.tree == made.tree, ORDERED_TREE)
        demand(ordered.buildId == made.buildId && ordered.buildId == (before.declared?.buildId ?: ordered.buildId), ORDERED_BUILD)
    }
    return DeviceOriginReport("pair=$model-$stock mode=$mode", join, findings)
}
