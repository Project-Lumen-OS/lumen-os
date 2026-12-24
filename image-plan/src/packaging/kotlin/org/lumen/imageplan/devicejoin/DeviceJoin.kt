// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.devicejoin

import java.io.IOException
import java.nio.file.Path
import org.lumen.imageplan.devicejoin.DeviceJoinIssue.*
import org.lumen.imageplan.deviceproof.DeviceProof
import org.lumen.imageplan.deviceproof.DeviceProofMode
import org.lumen.imageplan.deviceproof.DeviceProofPacking
import org.lumen.imageplan.deviceproof.DeviceProofReason
import org.lumen.imageplan.packchain.PackHandoff
import org.lumen.imageplan.packread.PackReadCompare.Readback
import org.lumen.tracks.largeio.LargeFile
import org.lumen.tracks.largeio.LargeFileReason
import org.lumen.tracks.largeio.LargeFileRefusal
import org.lumen.tracks.paxreader.PaxReaderImage
import org.lumen.tracks.paxreader.PaxReaderRefusal
import org.lumen.tracks.paxreader.readPaxReaderImage

/**
 * What the image was ordered with, copied from its PreparedErofsIdentity. That type belongs to the packaging
 * tasks, which this module is compiled without. Never fill it in from the image or from a report about it.
 */
internal data class DeviceJoinDeclared(val pairId: String, val buildId: String, val uuid: String, val epochSeconds: Long)

internal enum class DeviceJoinIssue {
    UNREADABLE, REPORT_DIFFERS, NO_DECLARATION, DECLARED_PAIR, DECLARED_BUILD, UUID, EPOCH_SECONDS, ORIGIN,
}

/** [detail] holds no paths and nothing that the caller wrote. */
internal data class DeviceJoinReason(val issue: DeviceJoinIssue, val detail: String? = null) {
    override fun toString() = if (detail == null) "$issue" else "$issue($detail)"
}

/** [evidence] is what DeviceProof refused, [findings] what only a reading of the file shows. There is no accepted state. */
internal class DeviceJoinReport(
    private val request: String, val imageSha256: String?, val uuid: String?, val epochSeconds: Long?,
    val evidence: List<DeviceProofReason>, val findings: List<DeviceJoinReason>,
) {
    fun summary() = "DEVICEJOIN BLOCKED $request image=${imageSha256 ?: "-"} uuid=${uuid ?: "-"} " +
        "epoch=${epochSeconds ?: "-"} candidate=NOT_ISSUED ${(evidence + findings).joinToString(" ")}"
}

/**
 * [DeviceProof.verify] with a readback made here from the candidate itself. Header, nodes and digest come from one
 * opened file, which is never held in memory as a whole, and a file that changes meanwhile is refused.
 * DeviceProof hashes the file again and ties that digest to the readback, so a file replaced in between is refused.
 *
 * A readback already in [packing] is only a claim: it has to equal the one made here and is never passed on.
 * [DeviceJoinIssue.ORIGIN] always remains. The listing, the build and the declaration are taken at their word, and
 * nothing in this build can show that they were not derived from the image.
 */
internal fun DeviceProof.verifyRead(
    model: String, stock: String, mode: DeviceProofMode, candidate: Path?, packing: DeviceProofPacking?,
    declared: DeviceJoinDeclared?,
): DeviceJoinReport {
    val findings = mutableListOf<DeviceJoinReason>()
    fun note(issue: DeviceJoinIssue, detail: String? = null) { findings += DeviceJoinReason(issue, detail) }

    val reading = try {
        candidate?.let { read(it, packing) }
    } catch (refusal: PaxReaderRefusal) {
        note(UNREADABLE, refusal.reason.name)
        null
    } catch (refusal: LargeFileRefusal) {
        // DeviceProof names a path without a plain file. It cannot see a change that is over before it looks.
        if (refusal.reason != LargeFileReason.PATH && refusal.reason != LargeFileReason.KIND) note(UNREADABLE, refusal.reason.name)
        null
    } catch (_: IOException) {
        null
    }
    val image = reading?.image
    val readback = reading?.readback
    if (packing?.readback != null && packing.readback != readback) note(REPORT_DIFFERS)
    val proof = verify(model, stock, mode, candidate, packing?.copy(readback = readback))

    if (declared == null) note(NO_DECLARATION) else {
        if (declared.pairId != "$model-$stock") note(DECLARED_PAIR)
        if (packing != null && declared.buildId != packing.build.buildId) note(DECLARED_BUILD)
        if (image != null && declared.uuid != image.uuid.toString()) note(UUID, "read=${image.uuid}")
        if (image != null && declared.epochSeconds != image.epoch) note(EPOCH_SECONDS, "read=${image.epoch}")
    }
    note(ORIGIN, "listing,build,declaration")
    return DeviceJoinReport("pair=$model-$stock mode=$mode", proof.imageSha256, image?.uuid?.toString(), image?.epoch,
        proof.reasons, findings)
}

private class Reading(val image: PaxReaderImage, val readback: Readback?)

/** Both or neither: a header is not kept if the file changes before its nodes and its digest are read. */
private fun read(path: Path, packing: DeviceProofPacking?): Reading = LargeFile.open(path).use { file ->
    // The partition is the audited one, since an image does not name its own.
    Reading(readPaxReaderImage(file), packing?.let { PackHandoff.readback(file, it.audit.review.key.binding.partition) })
}
