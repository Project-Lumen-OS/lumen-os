// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.resume

import java.time.Instant

private val sha1 = Regex("[a-f0-9]{40}")
private val digestPattern = Regex("[a-f0-9]{64}")
private val label = Regex("[A-Za-z0-9][A-Za-z0-9._+-]{0,95}")
private val validId = Regex("[a-f0-9]{32}")

// Identity from the caller; this is not a model support or release policy.
data class RunKey(
    val commitSha: String,
    val inputsSha256: String,
    val model: String,
    val stockVersion: String,
    val mode: String,
    val tag: String,
) {
    init {
        require(sha1.matches(commitSha) && digestPattern.matches(inputsSha256))
        require(listOf(model, stockVersion, mode, tag).all(label::matches))
    }
}

enum class Status { PASS, FAIL, BLOCKED, SKIPPED }
enum class ArtifactKind { APK, IMAGE }
enum class Checkpoint { NONE, APK, IMAGE, LOCAL_SIGN_CONFIRMED, LOCAL_TAG_CONFIRMED, LOCAL_PUBLISH_CONFIRMED }
enum class Next { COPY_APK, COPY_IMAGE, SIMULATE_SIGN, SIMULATE_TAG, SIMULATE_PUBLISH, COMPLETE, STOP }
enum class Reason {
    READY, ARTIFACT_INVALID, COPY_FAILED, PENDING_RECONCILIATION,
    IDENTITY_MISMATCH, JOURNAL_UNAVAILABLE, JOURNAL_BUSY, CLOCK_REGRESSED, ALREADY_COMPLETE,
}

data class ResumePlan(
    val status: Status,
    val next: Next,
    val reason: Reason,
    val lastConfirmedStep: Checkpoint?,
    val slotActive: Boolean,
    val requiredSha256: String? = null,
)

@ConsistentCopyVisibility
data class Lease internal constructor(val worker: String, val token: String, val expiresAt: Instant) {
    init { require(label.matches(worker) && validId.matches(token)) }
}

enum class Simulation { SIGN, TAG, PUBLISH }

/** IMAGE explicitly identifies the APK used by the producer, not just the current journal APK. */
data class ArtifactInput(val kind: ArtifactKind, val sha256: String, val inputApkSha256: String? = null) {
    init {
        require(digestPattern.matches(sha256))
        when (kind) {
            ArtifactKind.APK -> require(inputApkSha256 == null)
            ArtifactKind.IMAGE -> require(inputApkSha256 != null && digestPattern.matches(inputApkSha256))
        }
    }
}

internal val Simulation.next: Next get() = when (this) {
    Simulation.SIGN -> Next.SIMULATE_SIGN
    Simulation.TAG -> Next.SIMULATE_TAG
    Simulation.PUBLISH -> Next.SIMULATE_PUBLISH
}

// A reservation for a local simulation, not authorization for an external operation.
@ConsistentCopyVisibility
data class LocalReservation internal constructor(val kind: Simulation, val id: String, val imageSha256: String) {
    init { require(validId.matches(id) && digestPattern.matches(imageSha256)) }
}

internal data class Artifact(val kind: ArtifactKind, val id: String, val sha: String, val apkSha: String?) {
    init {
        require(validId.matches(id) && digestPattern.matches(sha))
        require(if (kind == ArtifactKind.APK) apkSha == null else apkSha != null && digestPattern.matches(apkSha))
    }
    val filename: String get() = "${kind.name}-$id.blob"
}

internal data class Receipt(val reservation: LocalReservation, val confirmed: Boolean)

internal data class JournalState(
    val key: RunKey,
    val updatedAt: Instant,
    val status: Status = Status.SKIPPED,
    val lease: Lease? = null,
    val apk: Artifact? = null,
    val image: Artifact? = null,
    val sign: Receipt? = null,
    val tag: Receipt? = null,
    val publish: Receipt? = null,
) {
    val hasPending: Boolean get() = listOf(sign, tag, publish).any { it?.confirmed == false }

    fun receipt(kind: Simulation): Receipt? = when (kind) {
        Simulation.SIGN -> sign
        Simulation.TAG -> tag
        Simulation.PUBLISH -> publish
    }

    fun withReceipt(receipt: Receipt, now: Instant): JournalState {
        val status = when {
            !receipt.confirmed -> Status.BLOCKED
            receipt.reservation.kind == Simulation.PUBLISH -> Status.PASS
            else -> Status.SKIPPED
        }
        return when (receipt.reservation.kind) {
            Simulation.SIGN -> copy(sign = receipt, status = status, updatedAt = now)
            Simulation.TAG -> copy(tag = receipt, status = status, updatedAt = now)
            Simulation.PUBLISH -> copy(publish = receipt, status = status, updatedAt = now)
        }
    }
    val lastConfirmedStep: Checkpoint get() = when {
        publish?.confirmed == true -> Checkpoint.LOCAL_PUBLISH_CONFIRMED
        tag?.confirmed == true -> Checkpoint.LOCAL_TAG_CONFIRMED
        sign?.confirmed == true -> Checkpoint.LOCAL_SIGN_CONFIRMED
        image != null -> Checkpoint.IMAGE
        apk != null -> Checkpoint.APK
        else -> Checkpoint.NONE
    }

    init {
        require(apk == null || apk.kind == ArtifactKind.APK)
        require(image == null || (image.kind == ArtifactKind.IMAGE && image.apkSha == apk?.sha))
        require(sign == null || (sign.reservation.kind == Simulation.SIGN && sign.reservation.imageSha256 == image?.sha))
        require(tag == null || (sign?.confirmed == true && tag.reservation.kind == Simulation.TAG &&
            tag.reservation.imageSha256 == image?.sha))
        require((status == Status.BLOCKED) == hasPending)
        require(publish == null || (tag?.confirmed == true && publish.reservation.kind == Simulation.PUBLISH &&
            publish.reservation.imageSha256 == image?.sha))
        require(status != Status.PASS || publish?.confirmed == true)
    }
}

internal fun JournalState.plan(now: Instant, verify: (Artifact) -> Boolean): ResumePlan {
    val active = lease?.expiresAt?.isAfter(now) == true
    fun result(status: Status, next: Next, reason: Reason, sha: String? = null) =
        ResumePlan(status, next, reason, lastConfirmedStep, active, sha)
    fun copy(next: Next, prior: Artifact?, required: String?): ResumePlan = when {
        prior != null -> result(Status.FAIL, next, Reason.ARTIFACT_INVALID, required)
        status == Status.FAIL -> result(Status.FAIL, next, Reason.COPY_FAILED, required)
        else -> result(Status.SKIPPED, next, Reason.READY, required)
    }
    if (hasPending) return result(Status.BLOCKED, Next.STOP, Reason.PENDING_RECONCILIATION)
    // Once signing was reserved, even a local repair must reproduce the pinned bytes.
    if (apk == null || !verify(apk)) return copy(Next.COPY_APK, apk, sign?.let { image?.apkSha })
    if (image == null || !verify(image)) return copy(Next.COPY_IMAGE, image, sign?.reservation?.imageSha256)
    if (sign == null) return result(Status.SKIPPED, Next.SIMULATE_SIGN, Reason.READY)
    if (tag == null) return result(Status.SKIPPED, Next.SIMULATE_TAG, Reason.READY)
    if (publish == null) return result(Status.SKIPPED, Next.SIMULATE_PUBLISH, Reason.READY)
    return result(Status.PASS, Next.COMPLETE, Reason.ALREADY_COMPLETE)
}
