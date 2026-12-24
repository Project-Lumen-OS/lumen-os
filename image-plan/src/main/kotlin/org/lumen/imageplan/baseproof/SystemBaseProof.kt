// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.baseproof

import java.io.IOException
import java.nio.channels.Channels
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.HexFormat
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Registry

/** An in-memory row from an independently checked source of truth, never supplied by the image. */
data class ReviewedSystemBase(
    val model: String,
    val stock: String,
    val sourceId: String,
    val sha256: String,
)

enum class BaseProofStatus { VERIFIED, FILE_MISSING, DIGEST_MISMATCH, UNCONFIRMED_ORIGIN, FILE_UNUSABLE }

enum class BaseProofReason {
    FULL_SHA256_MATCH, FULL_SHA256_MISMATCH, NO_INPUT, PATH_NOT_FOUND,
    UNKNOWN_SELECTION, IMAGE_HELD, SOURCE_ID_NOT_DECLARED, NO_REVIEWED_BINDING,
    AMBIGUOUS_BINDING, INVALID_REVIEWED_SHA256, NOT_REGULAR_FILE,
    NON_CANONICAL_PATH, FILE_IDENTITY_UNAVAILABLE, CHANGED_DURING_READ, READ_FAILED,
}

data class BaseProofResult(
    val status: BaseProofStatus,
    val reason: BaseProofReason,
    /** Present only after a complete read of a stable candidate, including on mismatch. */
    val actualSha256: String? = null,
)

/**
 * Verifies byte identity only, not installation/Live authorization or the format of the contents.
 * Supply reviewed bindings independently of the untrusted candidate and its declared source ID.
 * Use a private, immutable staging directory through verification and subsequent consumption.
 */
class SystemBaseProof(private val registry: Registry, reviewedBases: Collection<ReviewedSystemBase>) {
    private data class Key(val model: String, val stock: String, val sourceId: String)
    private val byKey = reviewedBases.groupBy { Key(it.model, it.stock, it.sourceId) }

    fun verify(model: String, stock: String, declaredSourceId: String?, candidate: Path?): BaseProofResult {
        val declaration = try {
            registry.plan(model, stock)
        } catch (_: IllegalArgumentException) {
            return unconfirmed(BaseProofReason.UNKNOWN_SELECTION)
        }
        if (declaration.boundary == Boundary.HOLD || declaration.profile.routes.image == "none") {
            return unconfirmed(BaseProofReason.IMAGE_HELD)
        }
        if (candidate == null) return missing(BaseProofReason.NO_INPUT)
        return try {
            verifyFile(candidate, declaration.profile.id, declaration.stock, declaredSourceId)
        } catch (_: NoSuchFileException) {
            missing(BaseProofReason.PATH_NOT_FOUND)
        } catch (_: IOException) {
            unusable(BaseProofReason.READ_FAILED)
        } catch (_: SecurityException) {
            unusable(BaseProofReason.READ_FAILED)
        }
    }

    private fun verifyFile(candidate: Path, model: String, stock: String, sourceId: String?): BaseProofResult {
        val path = candidate.toAbsolutePath()
        if (path != path.normalize()) return unusable(BaseProofReason.NON_CANONICAL_PATH)
        val before = attributes(path)
        if (!before.isRegularFile) return unusable(BaseProofReason.NOT_REGULAR_FILE)
        if (path.toRealPath() != path) return unusable(BaseProofReason.NON_CANONICAL_PATH)
        val fileKey = before.fileKey() ?: return unusable(BaseProofReason.FILE_IDENTITY_UNAVAILABLE)

        if (sourceId.isNullOrBlank()) return unconfirmed(BaseProofReason.SOURCE_ID_NOT_DECLARED)
        val matches = byKey[Key(model, stock, sourceId)] ?: return unconfirmed(BaseProofReason.NO_REVIEWED_BINDING)
        val expected = matches.singleOrNull()?.sha256 ?: return unconfirmed(BaseProofReason.AMBIGUOUS_BINDING)
        if (!fullSha256.matches(expected)) return unconfirmed(BaseProofReason.INVALID_REVIEWED_SHA256)

        val sha = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var sizeRead = 0L
        Channels.newInputStream(Files.newByteChannel(path, READ, NOFOLLOW_LINKS)).use { input ->
            while (true) {
                val size = input.read(buffer)
                if (size < 0) break
                sha.update(buffer, 0, size)
                sizeRead += size
            }
        }
        val after = attributes(path)
        if (!after.isRegularFile || after.fileKey() != fileKey || path.toRealPath() != path ||
            after.size() != before.size() || sizeRead != before.size() ||
            after.lastModifiedTime() != before.lastModifiedTime()
        ) {
            return unusable(BaseProofReason.CHANGED_DURING_READ)
        }
        val actual = HexFormat.of().formatHex(sha.digest())
        return if (actual == expected) {
            BaseProofResult(BaseProofStatus.VERIFIED, BaseProofReason.FULL_SHA256_MATCH, actual)
        } else {
            BaseProofResult(BaseProofStatus.DIGEST_MISMATCH, BaseProofReason.FULL_SHA256_MISMATCH, actual)
        }
    }

    private fun attributes(path: Path): BasicFileAttributes =
        Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)

    private fun missing(reason: BaseProofReason) = BaseProofResult(BaseProofStatus.FILE_MISSING, reason)
    private fun unusable(reason: BaseProofReason) = BaseProofResult(BaseProofStatus.FILE_UNUSABLE, reason)
    private fun unconfirmed(reason: BaseProofReason) = BaseProofResult(BaseProofStatus.UNCONFIRMED_ORIGIN, reason)

    private companion object {
        val fullSha256 = Regex("[0-9a-f]{64}")
    }
}
