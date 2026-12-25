// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.identityread

import org.lumen.gradle.erofs.PreparedErofsIdentity

/**
 * The superblock values of one packed image, as its reader returned them. Null means "not read" and is never
 * replaced by zero or by the declared value. The UUID is text in the spelling of PreparedErofsIdentity.
 */
data class ErofsIdentitySeen(val uuid: String?, val epochSeconds: Long?)

enum class ErofsIdentityField { UUID, EPOCH_SECONDS }

/** [actual] is null when the value was not read. */
data class ErofsIdentityIssue(val field: ErofsIdentityField, val expected: String, val actual: String?)

/**
 * Compares the declaration an image was built from with the values read back from that image. Opens no image.
 * The node comparison (PackReadCompare) sees neither value, so its EXACT cannot stand in for this check.
 */
fun PreparedErofsIdentity.readbackIssues(seen: ErofsIdentitySeen): List<ErofsIdentityIssue> = buildList {
    if (seen.uuid != uuid) add(ErofsIdentityIssue(ErofsIdentityField.UUID, uuid, seen.uuid))
    if (seen.epochSeconds != epochSeconds) {
        add(ErofsIdentityIssue(ErofsIdentityField.EPOCH_SECONDS, epochSeconds.toString(), seen.epochSeconds?.toString()))
    }
}

/** Refuses with every finding at once, so that a wrong UUID does not hide a wrong time. */
fun PreparedErofsIdentity.requireReadback(seen: ErofsIdentitySeen) {
    val issues = readbackIssues(seen)
    check(issues.isEmpty()) {
        issues.joinToString("; ", "EROFS readback does not match the declaration of ${target.modelId}: ") {
            "${it.field} expected ${it.expected}, " + if (it.actual == null) "not read" else "found '${it.actual}'"
        }
    }
}
