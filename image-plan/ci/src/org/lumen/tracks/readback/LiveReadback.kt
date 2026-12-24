// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.readback

import org.lumen.imageplan.Beta
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Declaration

internal data class ImageIdentity(val name: String?, val size: Long?, val sha256: String?)
internal data class LiveEntry(val model: String?, val version: String?, val image: ImageIdentity)
internal data class StockCompatibility(val model: String, val stock: String, val compatible: Boolean?)
internal enum class SignatureCheck { VERIFIED, INVALID, UNKNOWN }

internal sealed interface OtaReadback {
    data object Absent : OtaReadback
    data class Present(val signature: SignatureCheck) : OtaReadback
}

internal data class ReadbackFacts(
    val catalog: LiveEntry?,
    val image: ImageIdentity?,
    val filesystem: String?,
    val stock: StockCompatibility?,
    val metadataSignature: SignatureCheck,
    val liveSignature: SignatureCheck,
    val ota: OtaReadback?,
)

internal enum class ReadbackIssue {
    EXPECTED_CONTEXT, EXPECTED_IDENTITY, MODEL, VERSION, CATALOG_IMAGE,
    IMAGE_NAME, IMAGE_SIZE, IMAGE_SHA256, EROFS, STOCK,
    METADATA_SIGNATURE, LIVE_SIGNATURE, OTA_PRESENCE, OTA_SIGNATURE,
}

private val sha256 = Regex("[0-9a-f]{64}")

/** Empty means these facts match, not release readiness or installation authority. */
internal fun compareLiveReadback(
    declaration: Declaration,
    expected: LiveEntry,
    expectsOta: Boolean,
    facts: ReadbackFacts,
): Set<ReadbackIssue> = buildSet {
    val profile = declaration.profile
    val model = expected.model
    val name = expected.image.name
    if (model == null || model !in profile.members || declaration.stock !in profile.versions ||
        profile.capabilities.fs != "erofs" || profile.beta != Beta.REVIEW_ONLY ||
        declaration.boundary == Boundary.HOLD || (declaration.boundary == Boundary.LIVE_ONLY && expectsOta)
    ) add(ReadbackIssue.EXPECTED_CONTEXT)
    if (name.isNullOrBlank() || name == "." || name == ".." ||
        name.any { it == '/' || it == '\\' || it.isISOControl() } ||
        expected.image.size?.let { it > 0 } != true || expected.image.sha256?.let(sha256::matches) != true ||
        expected.version.isNullOrBlank() || expected.version.any { it.isWhitespace() || it.isISOControl() }
    ) add(ReadbackIssue.EXPECTED_IDENTITY)

    if (facts.catalog?.model == null || facts.catalog.model != model) add(ReadbackIssue.MODEL)
    if (facts.catalog?.version == null || facts.catalog.version != expected.version) add(ReadbackIssue.VERSION)
    if (facts.catalog?.image != expected.image) add(ReadbackIssue.CATALOG_IMAGE)
    if (facts.image?.name == null || facts.image.name != name) add(ReadbackIssue.IMAGE_NAME)
    if (facts.image?.size == null || facts.image.size != expected.image.size) add(ReadbackIssue.IMAGE_SIZE)
    if (facts.image?.sha256 == null || facts.image.sha256 != expected.image.sha256) add(ReadbackIssue.IMAGE_SHA256)
    if (facts.filesystem != "erofs") add(ReadbackIssue.EROFS)
    if (facts.stock?.compatible != true || facts.stock.model != model || facts.stock.stock != declaration.stock) {
        add(ReadbackIssue.STOCK)
    }
    if (facts.metadataSignature != SignatureCheck.VERIFIED) add(ReadbackIssue.METADATA_SIGNATURE)
    if (facts.liveSignature != SignatureCheck.VERIFIED) add(ReadbackIssue.LIVE_SIGNATURE)
    if (expectsOta) {
        when (val ota = facts.ota) {
            is OtaReadback.Present -> if (ota.signature != SignatureCheck.VERIFIED) add(ReadbackIssue.OTA_SIGNATURE)
            else -> add(ReadbackIssue.OTA_PRESENCE)
        }
    } else if (facts.ota != OtaReadback.Absent) {
        add(ReadbackIssue.OTA_PRESENCE)
    }
}
