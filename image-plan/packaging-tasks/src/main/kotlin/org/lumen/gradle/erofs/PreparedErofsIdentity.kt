// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs

import org.gradle.api.tasks.TaskInputs

private val PORTABLE_ID = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")
private val EROFS_UUID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
private val EROFS_TOOL_VERSION = Regex("[0-9]+(?:\\.[0-9]+){1,2}")

/** Opaque identifiers of the approved version, target model and revision. Not paths or lookups. */
data class PackagingTarget(val versionId: String, val modelId: String, val revisionId: String) {
    init {
        require(PORTABLE_ID.matches(versionId)) { "Invalid packaging versionId" }
        require(PORTABLE_ID.matches(modelId)) { "Invalid packaging modelId" }
        require(PORTABLE_ID.matches(revisionId)) { "Invalid packaging revisionId" }
    }
}

/**
 * One explicit declaration for one target. No defaults, inference, I/O or normalization.
 */
data class PreparedErofsIdentity(
    val target: PackagingTarget,
    val epochSeconds: Long,
    val uuid: String,
    val buildId: String,
    val mkfsVersion: String,
    val fsckVersion: String,
) {
    init {
        require(epochSeconds in 1L..4_294_967_295L) { "Invalid fixed EROFS epoch in seconds" }
        require(EROFS_UUID.matches(uuid)) { "Expected canonical lowercase UUID" }
        require(PORTABLE_ID.matches(buildId)) { "Invalid packaging buildId" }
        require(EROFS_TOOL_VERSION.matches(mkfsVersion)) { "Invalid declared mkfsVersion" }
        require(EROFS_TOOL_VERSION.matches(fsckVersion)) { "Invalid declared fsckVersion" }
    }
}

/** Stable names and scalar Gradle values. No paths, tool lookup, or task instance state. */
internal fun PreparedErofsIdentity.inputValues(): Map<String, Any> = linkedMapOf(
    "versionId" to target.versionId,
    "modelId" to target.modelId,
    "revisionId" to target.revisionId,
    "epochSeconds" to epochSeconds,
    "uuid" to uuid,
    "buildId" to buildId,
    "mkfsVersion" to mkfsVersion,
    "fsckVersion" to fsckVersion,
)

/** Register the same explicit identity on an existing Gradle task. */
fun TaskInputs.declarePreparedErofsIdentity(identity: PreparedErofsIdentity) {
    properties(identity.inputValues().mapKeys { (key, _) -> "packagingIdentity.$key" })
}
