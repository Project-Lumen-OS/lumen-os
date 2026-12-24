// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxprofile

import org.lumen.gradle.erofs.ErofsProfile
import org.lumen.gradle.erofs.PackagingTarget
import org.lumen.gradle.erofs.PreparedErofsIdentity
import org.lumen.gradle.erofs.identityread.ErofsIdentityField
import org.lumen.gradle.erofs.identityread.ErofsIdentityIssue
import org.lumen.gradle.erofs.identityread.ErofsIdentitySeen
import org.lumen.gradle.erofs.identityread.readbackIssues
import org.lumen.gradle.erofs.identityread.requireReadback
import org.lumen.gradle.erofs.paxhandover.PaxHandover
import org.lumen.gradle.erofs.paxprofile.PaxErofsAttribute.GID
import org.lumen.gradle.erofs.paxprofile.PaxErofsAttribute.LABEL
import org.lumen.gradle.erofs.paxprofile.PaxErofsAttribute.LINK_TARGET
import org.lumen.gradle.erofs.paxprofile.PaxErofsAttribute.MODE
import org.lumen.gradle.erofs.paxprofile.PaxErofsAttribute.UID
import org.lumen.gradle.erofs.paxprofile.PaxErofsFate.KEPT
import org.lumen.gradle.erofs.paxprofile.PaxErofsFate.LOST
import org.lumen.gradle.erofs.paxprofile.PaxErofsFate.UNPROVEN
import org.lumen.gradle.erofs.localimage.imageAnswersCase
import org.lumen.gradle.erofs.localimage.imageFactsCase
import org.lumen.gradle.erofs.localimage.imageSelectionCase
import org.lumen.tracks.gateproof.GateReceipt
import java.nio.file.Files

// Values only: no archive, image, reader or packer. The documents and the readback are written out separately, so
// that neither is derived from the other. Spaces in the documents stand for tabs.
private const val INVENTORY = """paxstream-inventory 2
type neutral_file
node . directory 0x0 -
node bin directory 0x0 -
node bin/link symlink 0x0 ->tool
node bin/tool regular 0x0 1111111111111111111111111111111111111111111111111111111111111111
node etc directory 0x0 -
node etc/conf regular 0x0 2222222222222222222222222222222222222222222222222222222222222222
end 7
"""
private const val DECLARATIONS = """paxstream-declarations 1
entry . 0755 0 0 u:object_r:neutral_file:s0
entry bin 0751 0 2000 u:object_r:neutral_file:s0
entry bin/link 0777 0 2000 u:object_r:neutral_link:s0
entry bin/tool 0755 0 2000 u:object_r:neutral_tool:s0
entry etc 0755 0 0 u:object_r:neutral_file:s0
entry etc/conf 0640 1000 1001 u:object_r:neutral_conf:s0
end 6
"""
private const val CONF = "etc/conf"
private const val LINK = "bin/link"
private val READ = listOf(
    read(".", 'D', 0, 0, "0755", "neutral_file"),
    read("bin", 'D', 0, 2000, "0751", "neutral_file"),
    read(LINK, 'L', 0, 2000, "0777", "neutral_link", "tool"),
    read("bin/tool", 'F', 0, 2000, "0755", "neutral_tool"),
    read("etc", 'D', 0, 0, "0755", "neutral_file"),
    read(CONF, 'F', 1000, 1001, "0640", "neutral_conf"),
)

private fun read(path: String, type: Char, uid: Long, gid: Long, mode: String, label: String, target: String? = null) =
    PaxErofsNode(path, type, uid, gid, mode, mapOf("security.selinux" to "u:object_r:$label:s0"), target)

// The same documents with one reviewed capability, and the 20 bytes that a reader has to return for it.
private const val TOOL = "bin/tool"
private const val STORED = "01000002c0000000000000000000000000000000"
private val CAPABLE = INVENTORY.replace("inventory 2", "inventory 3").replace("node . ", "capability $TOOL 0xc0\nnode . ")
    .replace("tool regular 0x0", "tool regular 0xc0").replace("end 7", "end 8")
private fun stored(value: String?, path: String = TOOL, nodes: List<PaxErofsNode> = READ) =
    nodes.map { if (it.path == path && value != null) it.copy(xattrs = it.xattrs.orEmpty() + ("security.capability" to value)) else it }

private const val UUID = "00000000-0000-4000-8000-000000000001"
/** What an image has that was built elsewhere with a UUID of its own. */
private const val ELSEWHERE = "0b7c1d2e-3f40-4a5b-8c6d-7e8f9a0b1c2d"
private const val EPOCH = 946684800L
private const val MAKER = "d770f4cf4d3579da63584972ee1ad6b8da0c008947874dc469ebb1ef6648867d"
private const val CHECKER = "8bc2596495e8d832cd94008aed4b301b1ec3fe512e430b39e608d5122a609d20"
private val LAYOUT = "a".repeat(64)
private val ARCHIVE = "b".repeat(64)
private val IMAGE = "c".repeat(64)
private val OTHER = "d".repeat(64)
private val PROFILE = PaxErofsProfile.PAX_LZ4HC_NOINLINE_V1.copy(epochSeconds = 946684800, uuid = UUID)
private val HEADER = ErofsIdentitySeen(UUID, 946684800)
private val FIRST = PaxErofsRun("neutral-a", ARCHIVE, PROFILE, IMAGE, PaxErofsProcess(101, 1000, 2000), PaxErofsProcess(102, 2000, 2500))
private val SECOND = PaxErofsRun("neutral-b", ARCHIVE, PROFILE, IMAGE, PaxErofsProcess(103, 3000, 4000), PaxErofsProcess(104, 4100, 4600))
private val CONTROL = control(FIRST, SECOND)

private fun control(vararg runs: PaxErofsRun) = PaxErofsRuns.of(runs.toList()).control(IMAGE, HEADER, READ)

private fun identity(version: String = "local", revision: String = "unsigned", epoch: Long = 946684800, uuid: String = UUID,
                     maker: String = "1.9", checker: String = "1.9") =
    PreparedErofsIdentity(PackagingTarget(version, "g0082-v6.15.58", revision), epoch, uuid, "neutral", maker, checker)

private fun uuidIssue(actual: String?, expected: String = UUID) = ErofsIdentityIssue(ErofsIdentityField.UUID, expected, actual)
private fun epochIssue(actual: Long?, expected: Long = EPOCH) = ErofsIdentityIssue(ErofsIdentityField.EPOCH_SECONDS, "$expected", actual?.toString())

/** The UUID and the time that were read back from an image against the declaration of its build. */
private fun seen(uuid: String?, epoch: Long?, vararg issues: ErofsIdentityIssue, declared: PreparedErofsIdentity = identity()) {
    val seen = ErofsIdentitySeen(uuid, epoch)
    val actual = declared.readbackIssues(seen)
    check(actual == issues.toList()) { "$declared, $seen: $actual" }
    val refusal = runCatching { declared.requireReadback(seen) }.exceptionOrNull()
    check((refusal == null) == issues.isEmpty()) { "$declared, $seen: $refusal" }
}

private val scratch = Files.createTempDirectory("paxprofile")
private fun input(inventory: String = INVENTORY, declarations: String = DECLARATIONS, entries: Int = 6): PaxHandover {
    val root = Files.createTempDirectory(scratch, "input")
    fun write(name: String, text: String) = Files.writeString(root.resolve(name), text.replace(' ', '\t'))
    return PaxHandover(root.resolve("image.tar"), write("inventory.tsv", inventory), write("declarations.tsv", declarations),
        LAYOUT, entries, 10240, ARCHIVE)
}

private fun conclude(control: PaxErofsControl? = CONTROL, input: PaxHandover = input(), profile: PaxErofsProfile = PROFILE,
                     identity: PreparedErofsIdentity = identity(), maker: String = MAKER, checker: String = CHECKER) =
    profile.conclude(input, identity, maker, checker, control)

/** Attributes that are not named have the fate [rest]. Anything but KEPT everywhere without objections has to be refused. */
private fun PaxErofsConclusion.expect(rest: PaxErofsFate, vararg named: Pair<PaxErofsAttribute, PaxErofsFate>, objections: List<String> = emptyList()) {
    val want = PaxErofsAttribute.entries.associateWith { rest } + named
    check(findings.size == want.size && findings.associate { it.attribute to it.fate } == want && this.objections == objections) { render() }
    check(imageSha256 == if (objections.isEmpty()) IMAGE else null) { render() }
    val accepted = objections.isEmpty() && want.values.all { it == KEPT }
    for (action in listOf({ requireKept() }, { requireSameImage(IMAGE) })) {
        val refusal = runCatching(action).exceptionOrNull()
        check(if (accepted) refusal == null else refusal is IllegalStateException && render() in refusal.message.orEmpty()) { "$refusal" }
    }
}

private fun readback(path: String, change: (PaxErofsNode) -> PaxErofsNode) =
    CONTROL.copy(nodes = READ.map { if (it.path == path) change(it) else it })

private fun stagedMode(node: PaxErofsNode) = when (node.type) { 'D' -> "0755"; 'L' -> "0777"; else -> "0644" }

private fun PaxErofsRun.pids(mkfs: Long, fsck: Long) = copy(mkfs = this.mkfs.copy(pid = mkfs), fsck = this.fsck.copy(pid = fsck))

private fun refused(text: String, block: () -> Unit) {
    val error = runCatching(block).exceptionOrNull()
    check(error is IllegalArgumentException && text in error.message.orEmpty()) { "expected '$text', got $error" }
}

private val cases: Map<String, () -> Unit> = linkedMapOf(
    "kept" to {
        val conclusion = conclude()
        conclusion.expect(KEPT)
        // Every attribute speaks for itself and for this archive.
        check(conclusion.render() == """
            schema=pax-erofs-conclusion-v1
            purpose=conclusion-not-an-approval
            pairId=g0082-v6.15.58
            layoutId=$LAYOUT
            archiveSha256=$ARCHIVE
            entries=6
            imageSha256=$IMAGE
            UID=KEPT nodes=6 telling=1 different=0 unread=0
            GID=KEPT nodes=6 telling=4 different=0 unread=0
            MODE=KEPT nodes=6 telling=3 different=0 unread=0
            LABEL=KEPT nodes=6 telling=6 different=0 unread=0
            LINK_TARGET=KEPT nodes=1 telling=1 different=0 unread=0

        """.trimIndent()) { conclusion.render() }
        print(conclusion.render())
        // The next build is covered only by equal bytes.
        check(runCatching { conclusion.requireSameImage(OTHER) }.exceptionOrNull() is IllegalStateException)
        // The reader is free to choose its order.
        conclude(CONTROL.copy(nodes = READ.reversed())).expect(KEPT)
    },
    // Nothing is assumed to be kept. The refusal lists all five attributes, not an empty set of losses.
    "no-control" to { conclude(null).expect(UNPROVEN, objections = listOf("no control")) },
    // Two equal digests are the same control after two runs and after one, so one run must not get as far as a control.
    "runs" to {
        val twice = PaxErofsControl(ARCHIVE, PROFILE, listOf(IMAGE, IMAGE), IMAGE, HEADER, READ)
        check(CONTROL == twice && control(SECOND, FIRST) == twice) { "$CONTROL" }
        conclude(CONTROL).expect(KEPT)

        fun rejected(vararg runs: PaxErofsRun, reasons: String) {
            val error = runCatching { control(*runs) }.exceptionOrNull()
            check(error is IllegalStateException && error.message == "No control from these notes: $reasons") { "expected '$reasons', got $error" }
            println("  REFUSED $reasons")
        }
        val again = FIRST.copy(name = SECOND.name)
        rejected(FIRST, FIRST, reasons = "one run noted twice, one process noted twice, processes overlap")
        rejected(FIRST, again, reasons = "one process noted twice, processes overlap")
        rejected(FIRST, SECOND, FIRST.copy(name = "neutral-c"), reasons = "one process noted twice, processes overlap")
        // Another name, another PID or another time alone does not make another run.
        rejected(FIRST, again.pids(103, 104), reasons = "processes overlap")
        rejected(FIRST, SECOND.pids(101, 102), reasons = "one process noted twice")
        rejected(FIRST, SECOND.copy(name = FIRST.name), reasons = "one run noted twice")
        // One build whose image was checked twice, and one check that stands for two builds.
        rejected(FIRST, SECOND.copy(mkfs = FIRST.mkfs), reasons = "one process noted twice, processes overlap")
        rejected(FIRST, SECOND.copy(fsck = FIRST.fsck), reasons = "an image checked before it was built, one process noted twice, processes overlap")
        rejected(FIRST, SECOND.copy(mkfs = SECOND.fsck, fsck = SECOND.mkfs), reasons = "an image checked before it was built")
        rejected(FIRST, SECOND.copy(fsck = SECOND.fsck.copy(endNs = 4100)), reasons = "a process without a duration")
        rejected(FIRST, SECOND.copy(archiveSha256 = OTHER), reasons = "runs with different archives")
        for (other in listOf(PROFILE.copy(workers = 2), PROFILE.copy(mkfsVersion = "1.9.1"), PROFILE.copy(fsckSha256 = OTHER))) {
            rejected(FIRST, SECOND.copy(profile = other), reasons = "runs with different parameters")
        }
        rejected(FIRST, reasons = "fewer than two runs")
        rejected(reasons = "fewer than two runs")

        // Separate runs are not yet equal ones. That comparison stays where it was.
        conclude(control(FIRST, SECOND.copy(imageSha256 = OTHER))).expect(UNPROVEN, objections = listOf("control without two equal builds"))
        // The limit: a copy with an invented PID and time is accepted, because nothing in it is wrong.
        val invented = SECOND.copy(mkfs = PaxErofsProcess(103, 3000, 4000), fsck = PaxErofsProcess(104, 4000, 4500))
        conclude(control(FIRST, invented)).expect(KEPT)
    },
    // An empty or incomplete list of findings is not a conclusion, and no finding outweighs an objection.
    "incomplete" to {
        fun of(findings: List<PaxErofsFinding>, vararg objections: String) =
            PaxErofsConclusion("g0082-v6.15.58", LAYOUT, ARCHIVE, 6, IMAGE, objections.toList(), findings)
        val kept = conclude().findings
        of(kept).requireKept()
        for (faulty in listOf(of(emptyList()), of(kept.drop(1)), of(kept + kept.first()), of(kept, "no control"))) {
            check(runCatching { faulty.requireKept() }.exceptionOrNull() is IllegalStateException) { faulty.render() }
        }
    },
    "lost" to {
        conclude(readback(CONF) { it.copy(uid = 0) }).expect(KEPT, UID to LOST)
        conclude(readback(CONF) { it.copy(gid = 0) }).expect(KEPT, GID to LOST)
        conclude(readback(CONF) { it.copy(mode = "0644") }).expect(KEPT, MODE to LOST)
        conclude(readback(CONF) { it.copy(xattrs = mapOf("security.selinux" to "u:object_r:neutral_file:s0")) }).expect(KEPT, LABEL to LOST)
        conclude(readback(LINK) { it.copy(target = "./tool") }).expect(KEPT, LINK_TARGET to LOST)
        // The attributes were listed and there is no label among them: lost, not unread.
        conclude(readback(CONF) { it.copy(xattrs = emptyMap()) }).expect(KEPT, LABEL to LOST)
        // The lower 16 bits of an ID are not the ID.
        conclude(readback(CONF) { it.copy(uid = 1000 + 65536) }).expect(KEPT, UID to LOST)
        // What a packer does that ignores the archive: root, staged modes and no label.
        conclude(CONTROL.copy(nodes = READ.map { it.copy(uid = 0, gid = 0, mode = stagedMode(it), xattrs = emptyMap()) }))
            .expect(LOST, LINK_TARGET to KEPT)
    },
    "unread" to {
        conclude(readback("etc") { it.copy(uid = null) }).expect(KEPT, UID to UNPROVEN)
        conclude(readback("etc") { it.copy(gid = null) }).expect(KEPT, GID to UNPROVEN)
        conclude(readback("etc") { it.copy(mode = null) }).expect(KEPT, MODE to UNPROVEN)
        conclude(readback(LINK) { it.copy(target = null) }).expect(KEPT, LINK_TARGET to UNPROVEN)
        // Without a listing it is also unknown whether there is anything but a label.
        conclude(readback("etc") { it.copy(xattrs = null) })
            .expect(UNPROVEN, objections = listOf("extended attributes not listed or more than a label"))
    },
    // A profile that does not take an attribute from the archive loses it, whatever its control claims to have read.
    "losing-profile" to {
        for (attribute in PaxErofsAttribute.entries) for (source in listOf(PaxErofsSource.FORCED, PaxErofsSource.DROPPED)) {
            val losing = PROFILE.copy(sources = PROFILE.sources + (attribute to source))
            conclude(CONTROL.copy(profile = losing), profile = losing)
                .expect(UNPROVEN, attribute to LOST, objections = listOf("profile without control builds"))
        }
        refused("explicit source") { PROFILE.copy(sources = PROFILE.sources - LABEL) }
        refused("explicit source") { PROFILE.copy(sources = emptyMap()) }
    },
    "declaration" to {
        val foreign = listOf("declared time, UUID or tools are not those of the profile")
        // Only the exact text is the version: no later patch level, longer spelling or other release.
        for (version in listOf("1.9.1", "1.9.0", "1.10")) {
            conclude(identity = identity(maker = version)).expect(UNPROVEN, objections = foreign)
            conclude(identity = identity(checker = version)).expect(UNPROVEN, objections = foreign)
        }
        conclude(maker = OTHER).expect(UNPROVEN, objections = foreign)
        conclude(checker = OTHER).expect(UNPROVEN, objections = foreign)
        val header = "image header is not the declared one"
        conclude(identity = identity(epoch = 1)).expect(UNPROVEN, objections = foreign + header)
        conclude(identity = identity(uuid = UUID.dropLast(1) + "2")).expect(UNPROVEN, objections = foreign + header)
        // A real target is refused even with the time, UUID and tools of a local build.
        conclude(identity = identity(version = "v6.15.58")).expect(UNPROVEN, objections = listOf("target is not local and unsigned"))
        conclude(identity = identity(revision = "beta16")).expect(UNPROVEN, objections = listOf("target is not local and unsigned"))
    },
    "control" to {
        fun rejected(control: PaxErofsControl, vararg objections: String) = conclude(control).expect(UNPROVEN, objections = objections.toList())
        rejected(CONTROL.copy(archiveSha256 = OTHER), "control of another archive")
        val repeated = "control without two equal builds"
        rejected(CONTROL.copy(builds = listOf(IMAGE)), repeated)
        rejected(CONTROL.copy(builds = listOf(IMAGE, OTHER)), repeated)
        rejected(CONTROL.copy(builds = listOf("", ""), readSha256 = ""), repeated)
        rejected(CONTROL.copy(builds = emptyList()), repeated, "reader consumed another image")
        rejected(CONTROL.copy(readSha256 = OTHER), "reader consumed another image")
        for (header in listOf(ErofsIdentitySeen(null, 946684800), ErofsIdentitySeen(UUID, null), ErofsIdentitySeen(UUID, 0),
            ErofsIdentitySeen(ELSEWHERE, EPOCH))) {
            rejected(CONTROL.copy(header = header), "image header is not the declared one")
        }
        // Independent findings do not hide each other.
        rejected(CONTROL.copy(archiveSha256 = OTHER, readSha256 = OTHER), "control of another archive", "reader consumed another image")
    },
    "nodes" to {
        fun rejected(nodes: List<PaxErofsNode>, vararg more: String) = conclude(CONTROL.copy(nodes = nodes))
            .expect(UNPROVEN, objections = listOf("reader found other nodes or types") + more)
        rejected(emptyList())
        rejected(READ.dropLast(1))
        rejected(READ + read("etc/late", 'F', 0, 0, "0644", "neutral_file"))
        rejected(READ + READ.last())
        rejected(READ.dropLast(1) + READ.first())
        rejected(READ.map { if (it.path == CONF) it.copy(path = "etc/other") else it })
        for (type in listOf('F', 'D')) rejected(readback(LINK) { it.copy(type = type) }.nodes, "target of a node that is not a link")
        for (type in listOf('X', null)) rejected(readback(CONF) { it.copy(type = type) }.nodes)
    },
    "extra" to {
        for (name in listOf("security.capability", "user.neutral", "system.posix_acl_access")) {
            conclude(readback(CONF) { it.copy(xattrs = it.xattrs.orEmpty() + (name to "00")) })
                .expect(UNPROVEN, objections = listOf("extended attributes not listed or more than a label"))
        }
        conclude(readback(CONF) { it.copy(target = "tool") }).expect(UNPROVEN, objections = listOf("target of a node that is not a link"))
    },
    // The profile of a local image has one command and one target. Time and UUID are those of the build.
    "lz4hc" to {
        val value = PaxErofsProfile.PAX_LZ4HC_NOINLINE_V1
        val all = PaxErofsAttribute.entries.associateWith { PaxErofsSource.ARCHIVE }
        check(value == PaxErofsProfile("lz4hc", 4096, 4, 0, "", "1.9", MAKER, "1.9", CHECKER, all)) { "$value" }
        val uuid = ELSEWHERE
        val local = identity(epoch = 1230768000, uuid = uuid)
        val declared = checkNotNull(PaxErofsProfile.of(ErofsProfile.PAX_LZ4HC_NOINLINE_V1, local))
        check(declared == value.copy(epochSeconds = 1230768000, uuid = uuid))
        check(PaxErofsProfile.of(ErofsProfile.PAX_EXT4_V1, local) == null)
        val control = CONTROL.copy(profile = declared, header = ErofsIdentitySeen(uuid, 1230768000))
        conclude(control, profile = declared, identity = local).expect(KEPT)
        conclude(control.copy(nodes = readback(CONF) { it.copy(uid = 0) }.nodes), profile = declared, identity = local).expect(KEPT, UID to LOST)

        fun rejected(vararg objections: String, profile: PaxErofsProfile = declared, identity: PreparedErofsIdentity = local, control: PaxErofsControl = CONTROL.copy(
            profile = profile, header = ErofsIdentitySeen(identity.uuid, identity.epochSeconds))) =
            conclude(control, profile = profile, identity = identity).expect(UNPROVEN, objections = objections.toList())
        val target = "target is not local and unsigned"
        rejected(target, identity = identity("neutral", "neutral", 1230768000, uuid))
        rejected(target, identity = identity("v1.3.38", "unsigned", 1230768000, uuid))
        rejected(target, identity = identity("local", "beta16", 1230768000, uuid))
        val foreign = "declared time, UUID or tools are not those of the profile"
        rejected(foreign, profile = value)
        rejected(foreign, identity = identity(epoch = 1230768001, uuid = uuid))
        // The header and the control are those of the declaration, and still nobody has seen this command.
        for (other in listOf(declared.copy(compression = "lz4"), declared.copy(compression = "none"), declared.copy(workers = 20), declared.copy(blockSize = 16384),
            declared.copy(sources = all + (UID to PaxErofsSource.FORCED)))) {
            val objections = conclude(CONTROL.copy(profile = other, header = control.header), profile = other, identity = local).objections
            check(objections == listOf("profile without control builds")) { "$objections" }
        }
        rejected("control with other parameters", control = control.copy(profile = PROFILE))
        rejected("control with other parameters", control = control.copy(profile = declared.copy(workers = 20)))
        rejected("image header is not the declared one", control = control.copy(header = HEADER))
    },
    "image-facts" to { imageFactsCase() },
    "image-selection" to { imageSelectionCase() },
    "image-answers" to { imageAnswersCase(Files.createTempDirectory(scratch, "image")) },
    // Proven only by the exact bytes in the control: equal builds, a separate reader and nothing else on any other node.
    "capability" to {
        fun of(nodes: List<PaxErofsNode>, control: PaxErofsControl = CONTROL, inventory: String = CAPABLE) = conclude(control.copy(nodes = nodes), input(inventory))
        fun expect(conclusion: PaxErofsConclusion, fate: PaxErofsFate, different: Int, unread: Int, rest: PaxErofsFate = KEPT, objections: List<String> = emptyList()) {
            check(conclusion.capability == PaxErofsCapability(fate, 1, different, unread) && conclusion.objections == objections &&
                conclusion.findings.map { it.fate } == PaxErofsAttribute.entries.map { rest }) { conclusion.render() }
            check("\nCAPABILITY=$fate nodes=1 different=$different unread=$unread\n" in conclusion.render()) { conclusion.render() }
            for (action in listOf({ conclusion.requireKept() }, { conclusion.requireSameImage(IMAGE) })) {
                check(if (fate == KEPT) runCatching(action).isSuccess else runCatching(action).exceptionOrNull() is IllegalStateException) { conclusion.render() }
            }
        }
        expect(of(stored(STORED)), KEPT, 0, 0)
        // Lost, one bit less, without the effective flag, and the form with a root id.
        for (value in listOf(null, STORED.replace("c0", "80"), STORED.replaceFirst("01", "00"), STORED.replace("0002c0", "0003c0") + "00000000")) expect(of(stored(value)), LOST, 1, 0)
        val listing = "extended attributes not listed or more than a label"
        expect(of(READ.map { if (it.path == TOOL) it.copy(xattrs = null) else it }), UNPROVEN, 0, 1, UNPROVEN, listOf(listing))
        // On any other node it is a surprise, with the right bytes as well.
        for (path in listOf(CONF, "bin", LINK)) expect(of(stored(STORED, path, stored(STORED))), UNPROVEN, 0, 1, UNPROVEN, listOf(listing))
        // Without two equal builds and their own image no byte that was read counts.
        for ((control, reason) in listOf(CONTROL.copy(builds = listOf(IMAGE)) to "control without two equal builds",
            CONTROL.copy(builds = listOf(IMAGE, OTHER)) to "control without two equal builds", CONTROL.copy(readSha256 = OTHER) to "reader consumed another image")) {
            expect(of(stored(STORED), control), UNPROVEN, 0, 1, UNPROVEN, listOf(reason))
        }
        expect(conclude(null, input(CAPABLE)), UNPROVEN, 0, 1, UNPROVEN, listOf("no control"))
        // A profile that drops labels drops every extended attribute.
        val losing = PROFILE.copy(sources = PROFILE.sources + (LABEL to PaxErofsSource.DROPPED))
        check(conclude(CONTROL.copy(profile = losing, nodes = stored(STORED)), input(CAPABLE), losing).capability?.fate == LOST)
        // An archive without a capability gets no such finding, and one that appears in its image is refused as before.
        check(conclude().run { capability == null && "CAPABILITY" !in render() })
        check(of(stored(STORED), inventory = INVENTORY).run { capability == null && objections == listOf(listing) })
        // The document has to name the file, with the same mask.
        for (faulty in listOf(CAPABLE.replace("capability $TOOL 0xc0", "capability $TOOL 0xc1"), CAPABLE.replace("capability $TOOL", "capability $CONF"),
            CAPABLE.replace("tool regular 0xc0", "tool regular 0x0"), CAPABLE.replace("capability $TOOL 0xc0", "capability bin 0xc0").replace("bin directory 0x0", "bin directory 0xc0"))) {
            check(faulty != CAPABLE)
            refused("Capability outside the proven case") { conclude(input = input(faulty)) }
        }
    },
    "input" to {
        refused("Node type") { conclude(input = input(INVENTORY.replace("conf regular", "conf fifo"))) }
        refused("Capability") { conclude(input = input(INVENTORY.replace("conf regular 0x0", "conf regular 0x400"))) }
        refused("Documents") { conclude(input = input(entries = 7)) }
        refused("Documents") { conclude(input = input(declarations = DECLARATIONS.replace("entry etc/conf", "entry etc/other"))) }
        refused("Documents") { conclude(input = input(inventory = "", declarations = "")) }
    },
    // Equal values prove nothing if a packer that ignores the archive would have written them too.
    "telling" to {
        fun silent(attribute: PaxErofsAttribute, declarations: String, nodes: List<PaxErofsNode>, inventory: String = INVENTORY) {
            val conclusion = conclude(CONTROL.copy(nodes = nodes), input(inventory, declarations, nodes.size))
            conclusion.expect(KEPT, attribute to UNPROVEN)
            check(conclusion.findings.single { it.attribute == attribute }.run { telling == 0 && different == 0 && unread == 0 }) { conclusion.render() }
        }
        silent(UID, DECLARATIONS.replace("1000 1001", "0 1001"), READ.map { it.copy(uid = 0) })
        silent(GID, DECLARATIONS.replace(" 2000 ", " 0 ").replace(" 1001 ", " 0 "), READ.map { it.copy(gid = 0) })
        silent(MODE, DECLARATIONS.replace("bin 0751", "bin 0755").replace("tool 0755", "tool 0644").replace("conf 0640", "conf 0644"),
            READ.map { it.copy(mode = stagedMode(it)) })
        // Without a link nothing is known about link targets.
        fun unlinked(text: String) = text.lines().filter { LINK !in it }.joinToString("\n")
        silent(LINK_TARGET, unlinked(DECLARATIONS), READ.filter { it.path != LINK }, unlinked(INVENTORY))
    },
    // The header of an image alone: which build it says that it comes from.
    "match" to {
        seen(UUID, EPOCH)
        seen(ELSEWHERE, EPOCH, declared = identity(uuid = ELSEWHERE))
    },
    "uuid" to {
        // Another image, one digit, nothing written by the packer, and a reader that failed without saying so.
        for (uuid in listOf(ELSEWHERE, UUID.dropLast(1) + "2", "00000000-0000-0000-0000-000000000000", "")) seen(uuid, EPOCH, uuidIssue(uuid))
        // The same 128 bits in another spelling are refused, not normalized.
        for (uuid in listOf(ELSEWHERE.uppercase(), ELSEWHERE.replace("-", ""), " $ELSEWHERE")) {
            seen(uuid, EPOCH, uuidIssue(uuid, ELSEWHERE), declared = identity(uuid = ELSEWHERE))
        }
    },
    "epoch" to {
        for (epoch in listOf(EPOCH - 1, EPOCH + 1, 0L, EPOCH * 1000)) seen(UUID, epoch, epochIssue(epoch))
    },
    "not-read" to {
        seen(null, EPOCH, uuidIssue(null))
        seen(UUID, null, epochIssue(null))
        seen(null, null, uuidIssue(null), epochIssue(null))
    },
    "limits" to {
        val last = 4_294_967_295L
        for (epoch in listOf(1L, 1L shl 31, last)) seen(UUID, epoch, declared = identity(epoch = epoch))
        // One step outside, and the values that a reader truncating to 32 bits would confuse with the limits.
        for (epoch in listOf(0L, 1L + (1L shl 32))) seen(UUID, epoch, epochIssue(epoch, 1), declared = identity(epoch = 1))
        for (epoch in listOf(last + 1, last.toInt().toLong(), Long.MIN_VALUE, Long.MAX_VALUE)) seen(UUID, epoch, epochIssue(epoch, last), declared = identity(epoch = last))
        for (epoch in listOf(0L, last + 1)) check(runCatching { identity(epoch = epoch) }.exceptionOrNull() is IllegalArgumentException) { "declared $epoch" }
    },
    "message" to {
        fun message(uuid: String?, epoch: Long?) = runCatching { identity().requireReadback(ErofsIdentitySeen(uuid, epoch)) }.exceptionOrNull()?.message
        val prefix = "EROFS readback does not match the declaration of g0082-v6.15.58: "
        val both = message(ELSEWHERE, EPOCH + 1)
        check(both == "${prefix}UUID expected $UUID, found '$ELSEWHERE'; EPOCH_SECONDS expected 946684800, found '946684801'") { "$both" }
        val unread = message(null, null)
        check(unread == "${prefix}UUID expected $UUID, not read; EPOCH_SECONDS expected 946684800, not read") { "$unread" }
        println("  $both")
    },
)

/** Arguments: "all" or case names. */
fun main(args: Array<String>) {
    val names = if (args.toList() == listOf("all")) cases.keys else args.toSet()
    require(names.isNotEmpty() && names.all(cases::containsKey)) { "unknown selection" }
    for (name in names) {
        println("RUN $name")
        cases.getValue(name)()
    }
    println("PAXPROFILE ${names.size}/${cases.size} values only, no image")
    GateReceipt.asked()?.write(cases.keys, names)
}
