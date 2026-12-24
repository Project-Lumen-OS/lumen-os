// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.deviceproof

import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.ImageMetadataWriter.VerifiedInventory
import org.lumen.imageplan.Planner
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.Verdict
import org.lumen.imageplan.deviceproof.DeviceProofIssue.*
import org.lumen.imageplan.packmanifest.PackManifest
import org.lumen.imageplan.packmanifest.PackManifestPacked
import org.lumen.imageplan.packmanifest.PackManifestRejected
import org.lumen.imageplan.packread.PackReadCompare
import org.lumen.imageplan.treebind.TreeBindReceipt

// The two models for which this proof is written. Not a list of supported models.
private val ownerDevices = setOf("g0082", "g0171")

private val sha256 = Regex("[0-9a-f]{64}")
private val gitId = Regex("(?!0{40})[0-9a-f]{40}")
private val name = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")

/** How the owner would start the candidate. Naming a mode does not permit it. */
internal enum class DeviceProofMode { LIVE, INSTALLED }

/** [commit] and [tree] are the Git object names of the sources, not digests of the packed files. */
internal data class DeviceProofBuild(
    val variant: String, val mode: DeviceProofMode, val commit: String, val tree: String, val buildId: String,
)

/** One row per pair from an independent review. Never fill it in from the candidate, from
 * [DeviceProofPacking] or from a report of the run being checked: nothing here can tell.
 */
internal data class DeviceProofListing(
    val model: String, val stock: String, val build: DeviceProofBuild, val imageSha256: String,
    /** SHA-256 of every app of the pair, as it lies in the image. */
    val packages: Map<String, String>,
)

/** What one packing run left: the packer's own record, the audited tree and the finished image as read back. */
internal data class DeviceProofPacking(
    val packed: PackManifestPacked, val build: DeviceProofBuild,
    val audit: TreeBindReceipt, val evidence: VerifiedInventory,
    /** Null when nobody has read the image. A reading of the archive before it is not a replacement. */
    val readback: PackReadCompare.Readback?,
)

internal enum class DeviceProofIssue {
    TARGET, MODE,
    NO_CANDIDATE, CANDIDATE_UNUSABLE, WRONG_KIND,
    NO_LISTING, AMBIGUOUS_LISTING, INVALID_LISTING,
    NO_PACKING, PACKING_REJECTED, NO_READBACK, READBACK_DIFFERS,
    BUILD_MODE, VARIANT, SOURCE_COMMIT, SOURCE_TREE, BUILD_ID, IMAGE_SHA, PACKAGE_SHA,
}

/** [detail] holds no paths. */
internal data class DeviceProofReason(val issue: DeviceProofIssue, val detail: String? = null) {
    override fun toString() = if (detail == null) "$issue" else "$issue($detail)"
}

internal class DeviceProofReport(
    val model: String, val stock: String, val mode: DeviceProofMode,
    /** Digest of the candidate itself. Null unless it is a file system image that was read completely. */
    val imageSha256: String?, val reasons: List<DeviceProofReason>,
) {
    /** The evidence agrees. Not permission to boot, install, sign or publish the candidate. */
    val ready = reasons.isEmpty()

    fun summary() = "DEVICEPROOF ${if (ready) "READY_FOR_OWNER" else "BLOCKED"} pair=$model-$stock mode=$mode " +
        "image=${imageSha256 ?: "-"} authorization=NOT_GRANTED ${reasons.joinToString(" ").ifEmpty { "-" }}"

    fun requireReady() = check(ready) { summary() }
}

/**
 * Tells a device candidate from an output of an earlier step, and compares it with the independent listing
 * and with the packing run. The image is only hashed, never mounted or unpacked. Keep the candidate in
 * private immutable storage from here until the owner takes it.
 */
internal class DeviceProof(private val planner: Planner, listings: Collection<DeviceProofListing>) {
    private val listings = listings.map { it.copy(packages = it.packages.toMap()) }

    /** Collects every reason instead of stopping at the first, so that one run names all missing evidence. */
    fun verify(
        model: String, stock: String, mode: DeviceProofMode, candidate: Path?, packing: DeviceProofPacking?,
    ): DeviceProofReport {
        val layout = try {
            if (model in ownerDevices) AppLayout.resolve(planner, model, stock) else null
        } catch (_: IllegalArgumentException) {
            null
        }
        if (layout == null) return DeviceProofReport(model, stock, mode, null, listOf(DeviceProofReason(TARGET)))
        val attempt = Attempt(layout, mode)
        val image = attempt.image(candidate)
        val listing = attempt.listing()
        if (image != null && listing != null) attempt.same(IMAGE_SHA, listing.imageSha256, image, "candidate")
        if (packing == null) attempt.block(NO_PACKING) else attempt.packing(packing, listing, image)
        return DeviceProofReport(model, stock, mode, image, attempt.reasons)
    }

    private inner class Attempt(private val layout: AppLayout, private val mode: DeviceProofMode) {
        private val row = layout.declaration
        val reasons = mutableListOf<DeviceProofReason>()

        init {
            // The registry can confirm Live for an exact stock. It has no rule that confirms an installation.
            val rule = planner.plan(row.profile.id, row.stock).finding.verdict
            if (mode != DeviceProofMode.LIVE || rule != Verdict.LIVE) block(MODE, "requested=$mode live-rule=$rule")
        }

        fun block(issue: DeviceProofIssue, detail: String? = null): Nothing? {
            reasons += DeviceProofReason(issue, detail)
            return null
        }

        fun same(issue: DeviceProofIssue, listed: String, actual: String, side: String) {
            if (listed != actual) block(issue, "listing=$listed $side=${actual.takeIf(name::matches) ?: "invalid"}")
        }

        fun image(path: Path?): String? = try {
            if (path == null) block(NO_CANDIDATE) else read(path)
        } catch (_: NoSuchFileException) {
            block(NO_CANDIDATE, "path not found")
        } catch (_: IOException) {
            block(CANDIDATE_UNUSABLE, "cannot be read")
        }

        private fun read(path: Path): String? {
            val wanted = row.profile.capabilities.fs
            val before = identity(path)
            if (Files.isDirectory(path, NOFOLLOW_LINKS)) return block(WRONG_KIND, "found=directory expected=$wanted")
            if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || path.toRealPath() != path || before["nlink"] != 1) {
                return block(CANDIDATE_UNUSABLE, "linked or not a regular file")
            }
            val hash = MessageDigest.getInstance("SHA-256")
            Files.newInputStream(path, NOFOLLOW_LINKS).use { input ->
                val head = input.readNBytes(2048)
                val found = kind(head)
                if (found != wanted) return block(WRONG_KIND, "found=$found expected=$wanted")
                hash.update(head)
                val buffer = ByteArray(1 shl 20)
                while (true) {
                    val size = input.read(buffer)
                    if (size < 0) break
                    hash.update(buffer, 0, size)
                }
            }
            if (identity(path) != before) return block(CANDIDATE_UNUSABLE, "changed while read")
            return HexFormat.of().formatHex(hash.digest())
        }

        fun listing(): DeviceProofListing? {
            val rows = listings.filter { it.model == row.profile.id && it.stock == row.stock }
            if (rows.isEmpty()) return block(NO_LISTING)
            val listing = rows.singleOrNull() ?: return block(AMBIGUOUS_LISTING)
            val build = listing.build
            val invalid = listOfNotNull(
                "variant".takeUnless { name.matches(build.variant) },
                "commit".takeUnless { gitId.matches(build.commit) },
                // A commit never has the name of its own tree: the same value twice is a copying mistake.
                "tree".takeUnless { gitId.matches(build.tree) && build.tree != build.commit },
                "buildId".takeUnless { name.matches(build.buildId) },
                "imageSha256".takeUnless { sha256.matches(listing.imageSha256) },
                "packages".takeUnless {
                    listing.packages.keys == layout.required.toSet() && listing.packages.values.all(sha256::matches)
                },
            )
            if (invalid.isNotEmpty()) return block(INVALID_LISTING, invalid.joinToString(","))
            if (build.mode != mode) block(BUILD_MODE, "requested=$mode listing=${build.mode}")
            return listing
        }

        fun packing(packing: DeviceProofPacking, listing: DeviceProofListing?, image: String?) {
            val build = packing.build
            if (build.mode != mode) block(BUILD_MODE, "requested=$mode packing=${build.mode}")
            if (listing != null) {
                same(VARIANT, listing.build.variant, build.variant, "packing")
                same(SOURCE_COMMIT, listing.build.commit, build.commit, "packing")
                same(SOURCE_TREE, listing.build.tree, build.tree, "packing")
                same(BUILD_ID, listing.build.buildId, build.buildId, "packing")
            }
            if (packing.readback == null) block(NO_READBACK)
            // Owns the rules for pair, layout, base, partition and evidence of an audited tree.
            val reference = try {
                PackManifest.reference(layout, packing.audit, packing.evidence, packing.packed)
            } catch (e: PackManifestRejected) {
                block(PACKING_REJECTED, "${e.issue} ${e.part}")
                return
            }
            val packed = reference.subject.imageSha256
            if (image != null && packed != image) block(IMAGE_SHA, "packing=$packed candidate=$image")
            if (packing.readback != null) {
                val report = PackReadCompare.compare(reference, packing.readback)
                if (report.verdict != PackReadCompare.Verdict.EXACT) block(READBACK_DIFFERS, report.summary())
            }
            if (listing == null) return
            val files = reference.entries.associate { it.path to (it.node.payload as? Payload.Regular)?.sha256 }
            for ((app, path) in packing.audit.root.place(layout)) if (files[path] != listing.packages[app]) block(PACKAGE_SHA, app)
        }
    }
}

private fun identity(path: Path): Map<String, Any?> =
    Files.readAttributes(path, "unix:dev,ino,nlink,size,lastModifiedTime,ctime", NOFOLLOW_LINKS)

/** What the bytes are, whatever the file is called. A container comes first: what it carries is not yet the image. */
private fun kind(head: ByteArray): String {
    fun at(offset: Int, vararg bytes: Int) =
        head.size >= offset + bytes.size && bytes.indices.all { head[offset + it] == bytes[it].toByte() }
    return when {
        at(257, 'u'.code, 's'.code, 't'.code, 'a'.code, 'r'.code) -> "tar"
        at(0, 'P'.code, 'K'.code, 3, 4) -> "zip"
        at(0, 0x1f, 0x8b) -> "gzip"
        at(0, 0x3a, 0xff, 0x26, 0xed) -> "sparse"
        at(1024, 0xe2, 0xe1, 0xf5, 0xe0) -> "erofs"
        at(1080, 0x53, 0xef) -> "ext4"
        head.isEmpty() -> "empty"
        head.none { it in 0..8 || it in 14..31 } -> "text"
        else -> "unknown"
    }
}
