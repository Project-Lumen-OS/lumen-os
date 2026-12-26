// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxprofile

import org.lumen.gradle.erofs.ErofsProfile
import org.lumen.gradle.erofs.PreparedErofsIdentity
import org.lumen.gradle.erofs.identityread.ErofsIdentitySeen
import org.lumen.gradle.erofs.identityread.readbackIssues
import org.lumen.gradle.erofs.paxhandover.PaxHandover
import org.lumen.gradle.erofs.paxprofile.PaxErofsAttribute.GID
import org.lumen.gradle.erofs.paxprofile.PaxErofsAttribute.LABEL
import org.lumen.gradle.erofs.paxprofile.PaxErofsAttribute.LINK_TARGET
import org.lumen.gradle.erofs.paxprofile.PaxErofsAttribute.MODE
import org.lumen.gradle.erofs.paxprofile.PaxErofsAttribute.UID
import org.lumen.gradle.erofs.paxreceipt.SHA256
import org.lumen.gradle.erofs.paxreceipt.hex
import org.lumen.gradle.erofs.paxreceipt.storedCapability
import java.nio.file.Files
import java.nio.file.Path

/** What an image has to keep of the nodes of its archive. */
enum class PaxErofsAttribute { UID, GID, MODE, LABEL, LINK_TARGET }

/** Where the packer takes an attribute from. Only ARCHIVE can keep it. */
enum class PaxErofsSource { ARCHIVE, FORCED, DROPPED }

/**
 * Everything that decides how a PAX archive becomes an image, for a build and for its control alike. Describes a run,
 * not a command line. ErofsProfile only names what a task implements.
 */
data class PaxErofsProfile(
    val compression: String, val blockSize: Int, val workers: Int, val epochSeconds: Long, val uuid: String,
    val mkfsVersion: String, val mkfsSha256: String, val fsckVersion: String, val fsckSha256: String,
    val sources: Map<PaxErofsAttribute, PaxErofsSource>,
    /** The most bytes that are compressed into one piece. [blockSize] is the format of the first kernels with EROFS. */
    val clusterSize: Int = blockSize,
) {
    init {
        require(sources.keys == PaxErofsAttribute.entries.toSet()) { "Every attribute needs an explicit source" }
    }

    companion object {
        /**
         * LZ4 with the command of the outside recipe: -b4096 -zlz4hc -E noinline_data -T -U --tar=f. One,
         * four and twenty workers wrote the same bytes for 1.7 GB. Four are enough, and the number is a part of the profile.
         * Time and UUID belong to the build, so the values here are none, and [of] puts in the declared ones. A version of a tool is
         * the one that exactly its pinned bytes print for -V, and the gradle scripts take it from here. What it
         * says about [sources] is a declaration: [conclude] believes it only with a control of the same archive.
         */
        val PAX_LZ4HC_NOINLINE_V1 = PaxErofsProfile(
            "lz4hc", 4096, 4, 0L, "",
            "1.9", "d770f4cf4d3579da63584972ee1ad6b8da0c008947874dc469ebb1ef6648867d",
            "1.9", "8bc2596495e8d832cd94008aed4b301b1ec3fe512e430b39e608d5122a609d20",
            PaxErofsAttribute.entries.associateWith { PaxErofsSource.ARCHIVE },
        )

        /** The same command with -C65536. */
        val PAX_LZ4HC_NOINLINE_64K_V1 = PAX_LZ4HC_NOINLINE_V1.copy(clusterSize = 65536)

        /** The profile of this name for one declaration, null for a value that packs no archive into EROFS. */
        internal fun of(profile: ErofsProfile, identity: PreparedErofsIdentity): PaxErofsProfile? = when (profile) {
            ErofsProfile.PAX_EXT4_V1 -> null
            ErofsProfile.PAX_LZ4HC_NOINLINE_V1 -> PAX_LZ4HC_NOINLINE_V1.copy(epochSeconds = identity.epochSeconds, uuid = identity.uuid)
            ErofsProfile.PAX_LZ4HC_NOINLINE_64K_V1 -> PAX_LZ4HC_NOINLINE_64K_V1.copy(epochSeconds = identity.epochSeconds, uuid = identity.uuid)
        }
    }

    /** True for an LZ4 profile with the time and UUID of any build. */
    internal val local: Boolean get() = listOf(PAX_LZ4HC_NOINLINE_V1, PAX_LZ4HC_NOINLINE_64K_V1).any { this == it.copy(epochSeconds = epochSeconds, uuid = uuid) }
}

/** One inode as a separate reader returned it. Null means "not read" and is never replaced by the expected value. */
data class PaxErofsNode(
    /** Spelled as in the inventory, "." is the root. */
    val path: String,
    /** D, F or L, the letters of the tree digest. */
    val type: Char?,
    val uid: Long?, val gid: Long?, val mode: String?,
    /** Every extended attribute by its full name: a label as its text, a capability as its bytes in hex. An empty map says that there are none. */
    val xattrs: Map<String, String>?,
    val target: String?,
)

/**
 * Record of builds made elsewhere from one archive with one set of parameters, and of what a separate reader found in
 * the image. Nothing here can tell a true record from an invented one: that is up to whoever admits the record.
 * Outside this module only [PaxErofsRuns] creates it.
 */
@ConsistentCopyVisibility
data class PaxErofsControl internal constructor(
    val archiveSha256: String, val profile: PaxErofsProfile,
    /** SHA-256 of the image as reported by each of at least two builds. */
    val builds: List<String>,
    /** SHA-256 of the bytes that the reader consumed. */
    val readSha256: String,
    val header: ErofsIdentitySeen, val nodes: List<PaxErofsNode>,
)

/** A process as noted by whoever started it, in nanoseconds of the wall clock. */
data class PaxErofsProcess(val pid: Long, val startNs: Long, val endNs: Long)

/** The note of one build and of the check of its image, before anything is concluded from it. */
data class PaxErofsRun(
    val name: String, val archiveSha256: String, val profile: PaxErofsProfile, val imageSha256: String,
    val mkfs: PaxErofsProcess, val fsck: PaxErofsProcess,
)

/**
 * Notes of two or more runs that are not one run noted twice. A control keeps only digests, which are the same after
 * two builds and after one, so this has to be settled before there is a control.
 *
 * Every process needs a PID and a time of its own. Runs at the same time are refused as well: nothing in such notes
 * tells them from one run with another PID written to it. Notes that were invented as a whole look like true ones.
 */
class PaxErofsRuns private constructor(private val runs: List<PaxErofsRun>) {
    /** Equal images, the parameters in use and what the reader found are left to [conclude], as for every control. */
    fun control(readSha256: String, header: ErofsIdentitySeen, nodes: List<PaxErofsNode>): PaxErofsControl =
        PaxErofsControl(runs[0].archiveSha256, runs[0].profile, runs.map { it.imageSha256 }, readSha256, header, nodes)

    companion object {
        fun of(runs: List<PaxErofsRun>): PaxErofsRuns {
            val reasons = listOfNotNull(
                "fewer than two runs".takeIf { runs.size < 2 },
                "one run noted twice".takeIf { runs.distinctBy { it.name }.size < runs.size },
                // A control has room for one archive and one set of parameters, so a difference would vanish in it.
                "runs with different archives".takeIf { runs.distinctBy { it.archiveSha256 }.size > 1 },
                "runs with different parameters".takeIf { runs.distinctBy { it.profile }.size > 1 },
                "an image checked before it was built".takeIf { runs.any { it.fsck.startNs < it.mkfs.endNs } },
            ) + repeats(runs.flatMap { listOf(it.mkfs, it.fsck) })
            check(reasons.isEmpty()) { "No control from these notes: ${reasons.joinToString()}" }
            return PaxErofsRuns(runs.toList())
        }

        /** Reasons why notes of processes that ran one after another do not stand for as many processes. */
        internal fun repeats(processes: List<PaxErofsProcess>): List<String> = listOfNotNull(
            "one process noted twice".takeIf { processes.distinctBy { it.pid }.size < processes.size },
            "a process without a duration".takeIf { processes.any { it.startNs >= it.endNs } },
            "processes overlap".takeIf {
                processes.sortedBy { it.startNs }.zipWithNext().any { (one, next) -> next.startNs < one.endNs }
            },
        )
    }
}

enum class PaxErofsFate { KEPT, LOST, UNPROVEN }

/** [nodes] have the attribute. In [telling] of them it differs from what a packer would write without the archive. */
data class PaxErofsFinding(
    val attribute: PaxErofsAttribute, val fate: PaxErofsFate,
    val nodes: Int, val telling: Int, val different: Int, val unread: Int,
)

/**
 * The same for security.capability, by its exact bytes. It is no [PaxErofsAttribute], because few archives have one and
 * the others say nothing about it. No packer invents a capability, so every one that was read tells something.
 */
data class PaxErofsCapability(val fate: PaxErofsFate, val nodes: Int, val different: Int, val unread: Int)

/** A separate conclusion for every attribute of one archive. A statement about that archive, never an approval. */
class PaxErofsConclusion internal constructor(
    val modelId: String, val layoutId: String, val archiveSha256: String, val entries: Int,
    /** The control image, null if there is no usable control. */
    val imageSha256: String?,
    /** Reasons to disregard the control or the declaration as a whole. */
    val objections: List<String>, val findings: List<PaxErofsFinding>,
    /** Null for an archive without a capability. */
    val capability: PaxErofsCapability? = null,
) {
    fun render(): String = buildString {
        appendLine("schema=pax-erofs-conclusion-v1\npurpose=conclusion-not-an-approval")
        appendLine("modelId=$modelId\nlayoutId=$layoutId\narchiveSha256=$archiveSha256\nentries=$entries\nimageSha256=${imageSha256 ?: "none"}")
        for (f in findings) appendLine("${f.attribute}=${f.fate} nodes=${f.nodes} telling=${f.telling} different=${f.different} unread=${f.unread}")
        capability?.run { appendLine("CAPABILITY=$fate nodes=$nodes different=$different unread=$unread") }
        for (reason in objections) appendLine("objection=$reason")
    }

    fun requireKept() = check(objections.isEmpty() && findings.map { it.attribute } == PaxErofsAttribute.entries.toList() &&
        findings.all { it.fate == PaxErofsFate.KEPT } && (capability == null || capability.fate == PaxErofsFate.KEPT)) {
        "Refused before packaging, not every attribute of this archive is proven to be kept:\n${render()}"
    }

    /** The findings describe the control image. They cover another build only if it produced the same bytes. */
    fun requireSameImage(sha256: String) {
        requireKept()
        check(sha256 == imageSha256) { "The image of $modelId differs from its control: $sha256" }
    }
}

/** [input] can only come from PaxHandoverInputs.open, so its archive and documents were checked against each other. */
internal fun PaxErofsProfile.conclude(
    input: PaxHandover, identity: PreparedErofsIdentity, mkfsSha256: String, fsckSha256: String, control: PaxErofsControl?,
): PaxErofsConclusion {
    val expected = expectedNodes(input)
    val declared = copy(epochSeconds = identity.epochSeconds, uuid = identity.uuid, mkfsVersion = identity.mkfsVersion,
        mkfsSha256 = mkfsSha256, fsckVersion = identity.fsckVersion, fsckSha256 = fsckSha256)
    val objections = listOfNotNull(
        "profile without control builds".takeIf { !local },
        "declared time, UUID or tools are not those of the profile".takeIf { this != declared },
        "target is not local and unsigned".takeIf { identity.target.versionId != LOCAL || identity.target.revisionId != UNSIGNED },
        "no control".takeIf { control == null },
    ) + control?.objections(this, input, identity, expected).orEmpty()

    val usable = control?.takeIf { objections.isEmpty() }
    val seen = usable?.nodes.orEmpty().associateBy { it.path }
    val findings = PaxErofsAttribute.entries.map { attribute ->
        val nodes = expected.filter { it.value(attribute) != null }
        val telling = nodes.count { it.tells(attribute) }
        val unread = nodes.count { seen[it.path]?.value(attribute) == null }
        val different = nodes.count { node -> seen[node.path]?.value(attribute).let { it != null && it != node.value(attribute) } }
        PaxErofsFinding(attribute, when {
            sources[attribute] != PaxErofsSource.ARCHIVE || different > 0 -> PaxErofsFate.LOST
            unread > 0 || telling == 0 -> PaxErofsFate.UNPROVEN
            else -> PaxErofsFate.KEPT
        }, nodes.size, telling, different, unread)
    }
    return PaxErofsConclusion(identity.target.modelId, input.layoutId, input.archiveSha256, input.entries,
        usable?.readSha256, objections, findings, capability(expected, seen))
}

/** The packer takes a capability from the archive in the way it takes a label, so the declared source is the same one. */
private fun PaxErofsProfile.capability(expected: List<PaxErofsNode>, seen: Map<String, PaxErofsNode>): PaxErofsCapability? {
    val nodes = expected.filter { it.capability() != null }.ifEmpty { return null }
    val unread = nodes.count { seen[it.path]?.xattrs == null }
    val different = nodes.count { node -> seen[node.path].let { it?.xattrs != null && it.capability() != node.capability() } }
    return PaxErofsCapability(when {
        sources[LABEL] != PaxErofsSource.ARCHIVE || different > 0 -> PaxErofsFate.LOST
        unread > 0 -> PaxErofsFate.UNPROVEN
        else -> PaxErofsFate.KEPT
    }, nodes.size, different, unread)
}

/** Version and revision of the only target that the LZ4 profile packs for. Whoever wants another one needs another profile. */
internal const val LOCAL = "local"
internal const val UNSIGNED = "unsigned"
private const val SELINUX = "security.selinux"
private const val CAPABILITY = "security.capability"

private fun PaxErofsNode.capability(): String? = xattrs?.get(CAPABILITY)

private fun PaxErofsControl.objections(
    used: PaxErofsProfile, input: PaxHandover, identity: PreparedErofsIdentity, expected: List<PaxErofsNode>,
): List<String> = listOfNotNull(
    "control of another archive".takeIf { archiveSha256 != input.archiveSha256 },
    "control with other parameters".takeIf { profile != used },
    "control without two equal builds".takeIf { builds.size < 2 || builds.toSet().size != 1 || !SHA256.matches(builds.first()) },
    "reader consumed another image".takeIf { readSha256 !in builds },
    "image header is not the declared one".takeIf { identity.readbackIssues(header).isNotEmpty() },
    // Equal sizes and equal maps leave no room for a duplicate.
    "reader found other nodes or types".takeIf {
        nodes.size != expected.size || nodes.associate { it.path to it.type } != expected.associate { it.path to it.type }
    },
    "extended attributes not listed or more than a label".takeIf {
        // A capability is no surprise only on a node that has one in the archive. Its value is compared later.
        val capable = expected.filter { it.capability() != null }.map { it.path }.toSet()
        nodes.any { it.xattrs == null || (it.xattrs.keys - SELINUX).any { name -> name != CAPABILITY || it.path !in capable } }
    },
    "target of a node that is not a link".takeIf { nodes.any { it.type != 'L' && it.target != null } },
)

/** Joins the rows of both documents. Their syntax and agreement with the archive were checked when it was opened. */
private fun expectedNodes(input: PaxHandover): List<PaxErofsNode> {
    fun rows(path: Path, name: String) = Files.readAllLines(path, Charsets.ISO_8859_1).map { it.split('\t') }.filter { it[0] == name }
    val declared = rows(input.declarations, "entry").associateBy { it[1] }
    val inventory = rows(input.inventory, "node")
    val reviewed = rows(input.inventory, "capability").associate { it[1] to it[2] }
    require(inventory.size == input.entries && inventory.map { it[1] }.toSet() == declared.keys && declared.size == inventory.size) {
        "Documents do not list the entries of the checked archive"
    }
    return inventory.map { (_, path, kind, capability, content) ->
        require(capability == (reviewed[path] ?: "0x0") && (path !in reviewed || kind == "regular")) { "Capability outside the proven case" }
        val type = when (kind) {
            "directory" -> 'D'
            "regular" -> 'F'
            "symlink" -> 'L'
            else -> throw IllegalArgumentException("Node type outside the proven case")
        }
        val row = declared.getValue(path)
        val stored = reviewed[path]?.let { mapOf(CAPABILITY to hex(storedCapability(it.removePrefix("0x").toULong(16)))) }.orEmpty()
        PaxErofsNode(path, type, row[3].toLong(), row[4].toLong(), row[2], mapOf(SELINUX to row[5]) + stored,
            if (type == 'L') content.removePrefix("->") else null)
    }
}

private fun PaxErofsNode.value(attribute: PaxErofsAttribute): String? = when (attribute) {
    UID -> uid?.toString()
    GID -> gid?.toString()
    MODE -> mode
    // Listed without a label is a loss, not a gap. No label is spelled like this.
    LABEL -> xattrs?.let { it[SELINUX] ?: "none" }
    LINK_TARGET -> target
}

/** False if the node looks the same after a packer that forces root and the modes of a staged tree. */
private fun PaxErofsNode.tells(attribute: PaxErofsAttribute): Boolean = when (attribute) {
    UID -> uid != 0L
    GID -> gid != 0L
    MODE -> mode != when (type) { 'D' -> "0755"; 'L' -> "0777"; else -> "0644" }
    LABEL, LINK_TARGET -> true
}
