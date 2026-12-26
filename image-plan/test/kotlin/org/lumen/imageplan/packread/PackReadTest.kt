// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packread

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Here
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.ImageMetadataWriter.Kind
import org.lumen.imageplan.ImageMetadataWriter.VerifiedNode
import org.lumen.imageplan.PrepackTreeAudit
import org.lumen.imageplan.PrepackTreeAudit.Checked
import org.lumen.imageplan.PrepackTreeAudit.Entry
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.ProjectionMetadataAudit.ImageInodes
import org.lumen.imageplan.baseproof.ReviewedSystemBase
import org.lumen.imageplan.digest
import org.lumen.imageplan.largeio.LargeFileReason
import org.lumen.imageplan.largeio.LargeFileRefusal
import org.lumen.imageplan.packchain.PackChainSample
import org.lumen.imageplan.packchain.PackChainTables
import org.lumen.imageplan.packmanifest.PackManifest
import org.lumen.imageplan.packmanifest.PackManifestIssue
import org.lumen.imageplan.packmanifest.PackManifestIssue.*
import org.lumen.imageplan.packmanifest.PackManifestPacked
import org.lumen.imageplan.packmanifest.PackManifestPart
import org.lumen.imageplan.packmanifest.PackManifestPart.*
import org.lumen.imageplan.packmanifest.PackManifestRejected
import org.lumen.imageplan.packread.PackReadCompare.Capability
import org.lumen.imageplan.packread.PackReadCompare.Field
import org.lumen.imageplan.packread.PackReadCompare.Found
import org.lumen.imageplan.packread.PackReadCompare.Issue
import org.lumen.imageplan.packread.PackReadCompare.Readback
import org.lumen.imageplan.packread.PackReadCompare.Reference
import org.lumen.imageplan.packread.PackReadCompare.Report
import org.lumen.imageplan.packread.PackReadCompare.Seen
import org.lumen.imageplan.packread.PackReadCompare.Subject
import org.lumen.imageplan.packread.PackReadCompare.Verdict
import org.lumen.imageplan.paxreader.NeutralBytes
import org.lumen.imageplan.paxreader.NeutralImage
import org.lumen.imageplan.paxreader.NeutralNode
import org.lumen.imageplan.treebind.TreeBind
import org.lumen.imageplan.treebind.TreeBindKey
import org.lumen.imageplan.treebind.TreeBindReceipt
import org.lumen.imageplan.treebind.TreeBindRoot
import org.lumen.imageplan.treebind.TreeBindRootReview

// From the audited tree of one model to the comparison with what was read back: PackManifest hands the tree over as the reference,
// PackReadCompare holds a reading against it. The tree is the one of PackChainSample. Most readings are values written here, some come
// from an image that NeutralImage lays out. No packer, mount or device, and nothing here is evidence about a real image.
private const val MODEL = "g0082"
private val IMAGE = "3c".repeat(32)
private val OTHER_IMAGE = "4d".repeat(32)

private const val TOOL = "bin/neutral-capable"
private const val HIGH = "bin/neutral-high"
private const val LINK = "bin/neutral-link"
private const val BLANK = "etc/added.conf"
/** Owner and group 0 and no capability: whatever is not read would be right if somebody filled it in. */
private const val NOTE = "etc/changed.conf"
private const val CONF = "etc/neutral.conf"
private const val EMPTY = "etc/empty"
private const val FILE_LABEL = "u:object_r:system_file:s0"
private const val EXEC_LABEL = "u:object_r:neutral_tool_exec:s0"

// Digests were computed with sha256sum, not with the code under test.
private const val AFTER = "7b9a72466d3960eb2aacccfc848939453490db0678bd4725def3f789b891c919"
private const val CHANGED = "13ebfbfd6c4c10a91cab3efa434aa8c2110a2d3ed45a84ee1dc14fef461bd92e" // one letter of it, the same length
private const val NOTHING = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

// Bits 12, 13 and 36, and bit 36 alone, whose low half is zero. The 20 stored bytes of each are written out by hand.
private val masks = mapOf(TOOL to 0x1000003000uL, HIGH to 0x1000000000uL)
private const val TOOL_CAPS = "0100000200300000000000001000000000000000"
private const val HIGH_CAPS = "0100000200000000000000001000000000000000"
private val stored = mapOf(TOOL to TOOL_CAPS, HIGH to HIGH_CAPS)

/** One audited delivery, its reference, and what a right reader reports. The [nodes] come from the sample, not from the audit or a reader. */
private class Packed(private val tables: PackChainTables, val root: Path, capabilities: Map<String, ULong>, more: Map<String, String>) {
    val sample = PackChainSample(tables, MODEL, links = true, capabilities = capabilities, more = more)
    val receipt = sample.deliver(root)
    val key = receipt.review.key
    val nodes = sample.tree.map { (path, node) ->
        Seen(path, Found.Node(node.payload), node.attributes, stored[path].takeIf { path in capabilities }?.let(Capability::Raw) ?: Capability.Absent)
    }
    val reference: Reference = reference()

    fun packed(sha: String? = IMAGE) = PackManifestPacked(MODEL, key.binding, sha)
    fun reference(receipt: TreeBindReceipt = this.receipt, evidence: ImageMetadataWriter.VerifiedInventory = sample.evidence,
                  packed: PackManifestPacked = packed(), on: AppLayout = sample.layout) = PackManifest.reference(on, receipt, evidence, packed)

    fun edited(path: String, change: (Seen) -> Seen): List<Seen> = nodes.edited(path, change)
    fun attributes(path: String, change: (ImageAttributes) -> ImageAttributes) = edited(path) { it.copy(attributes = change(checkNotNull(it.attributes))) }
    fun evidence(change: (List<VerifiedNode>) -> List<VerifiedNode>) = sample.evidence.copy(nodes = change(sample.evidence.nodes))

    fun compare(nodes: List<Seen> = this.nodes, from: Reference = reference) = read(readback(nodes), from)
    fun read(readback: Readback, from: Reference = reference) = PackReadCompare.compare(from, readback)

    /** The tree as an image, whose length and content nobody but its builder knows. */
    fun image(change: (String, NeutralBytes?) -> NeutralBytes? = { _, data -> data }) = NeutralImage(sample.tree.map { (path, node) ->
        val data = change(path, when (val payload = node.payload) {
            Payload.Directory -> null
            is Payload.Regular -> NeutralBytes(Files.readAllBytes(root.resolve("tree").resolve(path)))
            is Payload.Symlink -> NeutralBytes(payload.target.toByteArray())
        })
        node.attributes.run { NeutralNode("/$path", data, data == null || data.size > 0, true, label!!, mode.toInt(8), uid!!, gid!!, node.payload is Payload.Symlink) }
    }).bytes

    /** The report of the file. The array has to give the same one, down to the path and value of every finding. */
    fun checkImage(bytes: NeutralBytes, recorded: String, file: Path): Report {
        val report = sample.checkImage(receipt, recorded, bytes.write(file))
        check(sample.checkImage(receipt, recorded, bytes.array()) == report) { "file and array disagree: ${report.summary()}" }
        return report
    }
}

private fun readback(nodes: List<Seen>) = Readback(IMAGE, "system", nodes.size, nodes)
private fun List<Seen>.edited(path: String, change: (Seen) -> Seen): List<Seen> {
    check(count { it.path == path } == 1) { "stale fixture path" }
    return map { if (it.path == path) change(it) else it }
}

private class Lab(val tables: PackChainTables, private val scratch: Path) {
    private var serial = 0
    fun fresh(): Path = Files.createDirectory(scratch.resolve("run${serial++}"))
    fun pack(capabilities: Map<String, ULong> = emptyMap(), more: Map<String, String> = emptyMap()) = Packed(tables, fresh(), capabilities, more)

    /** Two of its files have a capability. No case changes what lies in its directory. */
    val here by lazy { pack(masks) }
    /** The same without one, as the parser of an uncompressed image wants it. */
    val plain by lazy { pack() }

    /** Every finding names the model, the partition and the image; the summary names no path. */
    private fun bound(report: Report) {
        val key = here.key.binding.run { listOf(MODEL, "system", layoutId, baseArtifactSha256, IMAGE) }
        val rows = report.rows().map { it.split('\t') }
        check(rows.size == report.gaps.size + report.differences.size && rows.all { it.size == 11 && it.take(5) == key }) { "unbound finding" }
        val summary = report.summary()
        check("model=$MODEL partition=system image=$IMAGE " in summary && "inodes=NOT_TESTED" in summary) { summary }
        check(listOf("neutral", "etc", "bin").none { it in summary }) { "path in summary" }
        check(report.imageInodes == ImageInodes.NOT_TESTED)
    }

    fun exact(report: Report) {
        check(report.verdict == Verdict.EXACT && report.gaps.isEmpty() && report.differences.isEmpty() && report.nodes == here.sample.nodes) { report }
        report.requireExact()
        bound(report)
    }

    private fun refused(report: Report, verdict: Verdict) {
        check(report.verdict == verdict) { report }
        check(runCatching { report.requireExact() }.exceptionOrNull() is IllegalStateException) { "$verdict accepted" }
        bound(report)
    }

    /** The complete list, in order: a difference that hides another one is a failure. */
    fun differs(report: Report, vararg want: String) {
        refused(report, Verdict.DIFFERENT)
        val got = report.differences.map { "/${it.path} ${it.field} ${it.expected ?: "-"} ${it.actual ?: "-"}" }
        check(report.gaps.isEmpty() && got == want.toList()) { "expected ${want.toList()} got $got" }
    }

    fun rejected(report: Report, vararg want: String) {
        refused(report, Verdict.REJECTED)
        val got = report.gaps.map { "${it.side} ${it.issue} ${it.path?.let { p -> "/$p" } ?: "-"}" }
        check(report.differences.isEmpty() && got == want.toList()) { "expected ${want.toList()} got $got" }
    }

    /** No reference at all. */
    fun denied(issue: PackManifestIssue, part: PackManifestPart, vararg gaps: Issue, block: () -> Unit): PackManifestRejected {
        val error = try { block(); null } catch (e: PackManifestRejected) { e }
        checkNotNull(error) { "accepted, expected $issue $part" }
        check(error.issue == issue && error.part == part && error.gaps.map { it.issue }.toSet() == gaps.toSet()) {
            "expected $issue $part ${gaps.toList()}, got ${error.message}"
        }
        return error
    }

    fun fixed(what: String, block: () -> Unit) {
        val refused = try { block(); false } catch (_: UnsupportedOperationException) { true }
        check(refused) { "$what can be modified" }
    }
}

class PackReadTest {
    @TempDir lateinit var scratch: Path
    private val lab by lazy { Lab(PackChainTables(Here.teachingTables), scratch.toRealPath()) }

    @Test fun exact(): Unit = lab.run {
        // The audited value itself is handed over, and it is the tree that the sample was told to make.
        here.reference.run {
            check(entries === here.receipt.checked.tree?.entries && entries.associate { it.path to it.node } == here.sample.tree && entries.size == here.sample.nodes)
            check(subject == Subject(MODEL, here.key.binding, IMAGE) && metadata == here.sample.evidence)
        }
        exact(here.compare())
        exact(here.compare(here.nodes.reversed(), here.reference.copy(entries = here.reference.entries.reversed())))
    }

    @Test fun registryModels(): Unit = lab.run {
        val planner = tables.planner
        val models = planner.registry.planned()
        val subjects = models.map { model ->
            val layout = AppLayout.resolve(planner, model.id)
            PackReadCompare.subject(layout, here.key.binding.baseArtifactSha256, "system", IMAGE).also {
                check(it.model == model.id && it.binding.layoutId == layout.identity)
            }
        }
        check(subjects.map { it.binding.layoutId }.toSet().size == models.size) { "ambiguous model" }
        // Evidence written for one model must not serve another one with an identical tree.
        val other = subjects.first { it.model != MODEL }
        val report = here.compare(from = here.reference.copy(subject = other))
        check(report.verdict == Verdict.REJECTED && report.gaps.single().issue == Issue.BINDING)
        check(report.rows().single().startsWith("${other.model}\tsystem\t"))
    }

    @Test fun contentSameLength(): Unit = lab.run {
        differs(here.compare(here.edited(NOTE) { it.copy(found = Found.Node(Payload.Regular(6, CHANGED))) }), "/$NOTE SHA256 $AFTER $CHANGED")
    }

    @Test fun contentLength(): Unit = lab.run {
        differs(here.compare(here.edited(NOTE) { it.copy(found = Found.Node(Payload.Regular(0, NOTHING))) }), "/$NOTE LENGTH 6 0", "/$NOTE SHA256 $AFTER $NOTHING")
    }

    @Test fun missingAndExtra(): Unit = lab.run {
        differs(here.compare(here.edited(NOTE) { it.copy(path = "etc/changed.CONF") }.filter { it.path != EMPTY }),
            "/etc/changed.CONF EXTRA - regular", "/$NOTE MISSING regular -", "/$EMPTY MISSING directory -")
    }

    @Test fun linkTarget(): Unit = lab.run {
        differs(here.compare(here.edited(LINK) { it.copy(found = Found.Node(Payload.Symlink("./neutral-tool"))) }), "/$LINK LINK_TARGET neutral-tool ./neutral-tool")
    }

    @Test fun type(): Unit = lab.run {
        fun found(path: String, found: Found) = here.compare(here.edited(path) { it.copy(found = found) })
        differs(found(BLANK, Found.Node(Payload.Directory)), "/$BLANK TYPE regular directory", "/$BLANK LENGTH 0 -", "/$BLANK SHA256 $NOTHING -")
        differs(found(EMPTY, Found.Special), "/$EMPTY TYPE directory special")
        // What following a link gives: the bytes of its target as a file.
        differs(found(LINK, Found.Node(Payload.Regular(6, AFTER))), "/$LINK TYPE symlink regular", "/$LINK LENGTH - 6", "/$LINK SHA256 - $AFTER", "/$LINK LINK_TARGET neutral-tool -")
    }

    @Test fun mode(): Unit = lab.run {
        differs(here.compare(here.attributes(TOOL) { it.copy(mode = "4750") }), "/$TOOL MODE 0750 4750")
        differs(here.compare(here.attributes("") { it.copy(mode = "0700") }), "/ MODE 0755 0700")
    }

    @Test fun owner(): Unit = lab.run {
        differs(here.compare(here.attributes(CONF) { it.copy(uid = 0) }), "/$CONF UID 1000 0")
        differs(here.compare(here.attributes(TOOL) { it.copy(gid = 0) }), "/$TOOL GID 2000 0")
    }

    @Test fun selinux(): Unit = lab.run {
        differs(here.compare(here.attributes(TOOL) { it.copy(label = FILE_LABEL) }), "/$TOOL SELINUX $EXEC_LABEL $FILE_LABEL")
        differs(here.compare(here.attributes("etc") { it.copy(label = "unlabeled") }), "/etc SELINUX $FILE_LABEL unlabeled")
    }

    @Test fun capabilities(): Unit = lab.run {
        fun stored(path: String, value: Capability) = here.compare(here.edited(path) { it.copy(capability = value) })
        differs(stored(TOOL, Capability.Absent), "/$TOOL CAPABILITY $TOOL_CAPS absent")
        // Neither side may drop a bit of the upper half.
        differs(stored(HIGH, Capability.Absent), "/$HIGH CAPABILITY $HIGH_CAPS absent")
        val changed = listOf(
            "0000000200300000000000001000000000000000", // not effective
            "0100000200300000003000001000000000000000", // inheritable as well
            "0100000200300000000000000000000000000000", // high half lost
            "010000030030000000000000100000000000000000000000", // revision 3
        )
        for (value in changed) differs(stored(TOOL, Capability.Raw(value)), "/$TOOL CAPABILITY $TOOL_CAPS $value")
        // An explicit empty set is not the same as no xattr.
        val empty = "0100000200000000000000000000000000000000"
        differs(stored(NOTE, Capability.Raw(empty)), "/$NOTE CAPABILITY absent $empty")
    }

    @Test fun allDifferences(): Unit = lab.run {
        val nodes = here.edited(TOOL) { Seen(TOOL, Found.Node(Payload.Regular(6, CHANGED)), ImageAttributes("0755", 1, 1, FILE_LABEL), Capability.Absent) }
            .edited("") { it.copy(attributes = it.attributes?.copy(uid = 1000)) }
        val tool = here.sample.tree.getValue(TOOL).payload as Payload.Regular
        differs(here.compare(nodes), "/ UID 0 1000", "/$TOOL LENGTH ${tool.length} 6", "/$TOOL SHA256 ${tool.sha256} $CHANGED", "/$TOOL MODE 0750 0755",
            "/$TOOL UID 0 1", "/$TOOL GID 2000 1", "/$TOOL SELINUX $EXEC_LABEL $FILE_LABEL", "/$TOOL CAPABILITY $TOOL_CAPS absent")
    }

    @Test fun unreadAttributes(): Unit = lab.run {
        fun unread(change: (Seen) -> Seen) = here.compare(here.edited(NOTE, change))
        rejected(here.compare(here.attributes(NOTE) { it.copy(uid = null) }), "READBACK UID /$NOTE")
        rejected(here.compare(here.attributes(NOTE) { it.copy(gid = null) }), "READBACK GID /$NOTE")
        rejected(here.compare(here.attributes(NOTE) { it.copy(label = null) }), "READBACK SELINUX /$NOTE")
        rejected(unread { it.copy(capability = null) }, "READBACK CAPABILITY /$NOTE")
        rejected(unread { it.copy(attributes = null) }, "READBACK MODE /$NOTE", "READBACK UID /$NOTE", "READBACK GID /$NOTE", "READBACK SELINUX /$NOTE")
        // Two unknowns are not an agreement.
        val unknown = here.evidence { all -> all.map { if (it.relativePath == NOTE) it.copy(verifiedCapabilityMask = null) else it } }
        rejected(here.compare(here.edited(NOTE) { it.copy(capability = null) }, here.reference.copy(metadata = unknown)), "REFERENCE CAPABILITY /$NOTE", "READBACK CAPABILITY /$NOTE")
    }

    @Test fun unusableAttributes(): Unit = lab.run {
        for (mode in listOf("", "644", "0888", "100644")) rejected(here.compare(here.attributes(NOTE) { it.copy(mode = mode) }), "READBACK MODE /$NOTE")
        rejected(here.compare(here.attributes(NOTE) { it.copy(uid = -1, gid = -1) }), "READBACK UID /$NOTE", "READBACK GID /$NOTE")
        rejected(here.compare(here.attributes(NOTE) { it.copy(label = "$FILE_LABEL\u0000") }), "READBACK SELINUX /$NOTE")
        // The last one is the word with which a report spells a proven absence. In place of bytes it is no reading.
        for (value in listOf("", "0", "0X", "AB", "absent")) {
            rejected(here.compare(here.edited(NOTE) { it.copy(capability = Capability.Raw(value)) }), "READBACK CAPABILITY /$NOTE")
        }
    }

    @Test fun unreadContent(): Unit = lab.run {
        fun content(path: String, found: Found?) = here.compare(here.edited(path) { it.copy(found = found) })
        rejected(content(NOTE, null), "READBACK CONTENT /$NOTE")
        for (value in listOf("", AFTER.uppercase(), AFTER.dropLast(1))) rejected(content(NOTE, Found.Node(Payload.Regular(6, value))), "READBACK CONTENT /$NOTE")
        rejected(content(NOTE, Found.Node(Payload.Regular(-1, AFTER))), "READBACK CONTENT /$NOTE")
        rejected(content(LINK, Found.Node(Payload.Symlink(""))), "READBACK CONTENT /$LINK")
    }

    @Test fun incompleteListing(): Unit = lab.run {
        val nodes = here.nodes
        fun listing(change: (Readback) -> Readback) = here.read(change(readback(nodes)))
        rejected(listing { it.copy(enumerated = null) }, "READBACK COUNT -")
        rejected(listing { it.copy(enumerated = nodes.size + 1) }, "READBACK COUNT -")
        rejected(listing { it.copy(nodes = nodes.dropLast(1)) }, "READBACK COUNT -")
        rejected(here.compare(emptyList()), "READBACK TREE -")
        rejected(here.compare(nodes.filter { it.path.isNotEmpty() }), "READBACK TREE -")
        val below = nodes.filter { it.path.startsWith("bin/") }.also { check(it.size > 1) }
        rejected(here.compare(nodes.filter { it.path != "bin" }), *below.map { "READBACK TREE /${it.path}" }.toTypedArray())
        rejected(here.compare(nodes + nodes.last()), "READBACK DUPLICATE /${nodes.last().path}")
        for (path in listOf("/etc", "etc/", "etc//x", "etc/../x", "etc/a\tb", "etc/\uFFFD")) rejected(here.compare(nodes + nodes.last().copy(path = path)), "READBACK PATH -")
    }

    @Test fun wrongImage(): Unit = lab.run {
        val sound = readback(here.nodes)
        for (value in listOf(null, "", OTHER_IMAGE, IMAGE.uppercase())) rejected(here.read(sound.copy(imageSha256 = value)), "READBACK IMAGE -")
        check("read=$OTHER_IMAGE" in here.read(sound.copy(imageSha256 = OTHER_IMAGE)).summary())
        for (value in listOf(null, "vendor")) rejected(here.read(sound.copy(partition = value)), "READBACK BINDING -")
        for (value in listOf("", IMAGE.uppercase())) {
            check(runCatching { here.reference.subject.copy(imageSha256 = value) }.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test fun incompleteReference(): Unit = lab.run {
        val reference = here.reference
        val note = reference.entries.single { it.path == NOTE }
        fun attributes(change: (ImageAttributes) -> ImageAttributes) = reference.copy(entries = reference.entries.map {
            if (it === note) it.copy(node = it.node.copy(attributes = change(it.node.attributes))) else it
        })
        // AppLayout leaves a symbolic label or null owners until the policy is resolved.
        rejected(here.compare(from = attributes { it.copy(label = "{LABEL}") }), "REFERENCE SELINUX /$NOTE")
        rejected(here.compare(from = attributes { ImageAttributes("0644", null, null, null) }), "REFERENCE UID /$NOTE", "REFERENCE GID /$NOTE", "REFERENCE SELINUX /$NOTE")
        rejected(here.compare(from = reference.copy(entries = reference.entries + note)), "REFERENCE DUPLICATE /$NOTE")
        // Without the root both the listing and its evidence are incomplete.
        rejected(here.compare(from = Reference(reference.subject, reference.entries.filter { it.path.isNotEmpty() }, here.evidence { all -> all.filter { it.relativePath.isNotEmpty() } })), "REFERENCE TREE -")
        fun evidence(change: (List<VerifiedNode>) -> List<VerifiedNode>) = here.compare(from = reference.copy(metadata = here.evidence(change)))
        fun etc(change: (VerifiedNode) -> VerifiedNode?) = evidence { all -> all.mapNotNull { if (it.relativePath == "etc") change(it) else it } }
        rejected(etc { it.copy(verifiedCapabilityMask = null) }, "REFERENCE CAPABILITY /etc")
        rejected(etc { null }, "REFERENCE CAPABILITY /etc")
        rejected(etc { it.copy(kind = Kind.REGULAR) }, "REFERENCE CAPABILITY /etc")
        rejected(evidence { all -> all + all.last().copy(relativePath = "other") }, "REFERENCE CAPABILITY /other")
        rejected(evidence { all -> all + all.last() }, "REFERENCE DUPLICATE /${here.sample.evidence.nodes.last().relativePath}")
        val foreign = here.sample.evidence.run { copy(binding = binding.copy(partition = "vendor")) }
        rejected(here.compare(from = reference.copy(metadata = foreign)), "REFERENCE BINDING -")
    }

    @Test fun gapOutranksDifference(): Unit = lab.run {
        rejected(here.compare(here.edited(NOTE) { it.copy(found = Found.Node(Payload.Regular(6, CHANGED))) }.edited(EMPTY) { it.copy(capability = null) }), "READBACK CAPABILITY /$EMPTY")
    }

    // What PackManifest makes of an audit, the evidence and the record of the packer, before anything is read.
    @Test fun equalCounts(): Unit = lab.run {
        val (one, two) = listOf("one" to "after", "two" to "other").map { (name, text) -> pack(more = mapOf("etc/$name" to "added", "etc/text" to text)) }
        check(one.receipt.checked == two.receipt.checked && one.key == two.key) { "the fixture must have equal counts" }
        check(one.reference.subject == two.reference.subject && one.reference.entries != two.reference.entries)
        for (made in listOf(one, two)) check(made.compare().verdict == Verdict.EXACT)
        val crossed = one.compare(two.nodes)
        check(crossed.verdict == Verdict.DIFFERENT && crossed.differences.map { it.path to it.field }.toSet() ==
            setOf("etc/text" to Field.SHA256, "etc/one" to Field.MISSING, "etc/two" to Field.EXTRA)) { crossed.summary() }
        // Evidence taken for the other tree does not fit either.
        denied(EVIDENCE, CAPABILITY, Issue.CAPABILITY) { one.reference(evidence = two.sample.evidence) }
    }

    @Test fun changedLists(): Unit = lab.run {
        val made = pack()
        val (key, review) = made.receipt.review.run { key to this }
        val input = made.sample.request(made.root.resolve("base.bin")).second.input
        val lists = input.run { listOf(inventory.body.entries, delta.body.edits, policy.body.entries) }.map { it as MutableList<*> }
        val bases = listOf(ReviewedSystemBase(key.model, key.sourceId, key.binding.baseArtifactSha256))
        val roots = listOf(TreeBindRootReview(key.model, review.inventorySha256, TreeBindRoot.PARTITION))
        val stage = made.root.resolve("tree")
        // TreeBind: the caller changes its lists between the check and the audit. And the audit alone, without the copies that TreeBind makes.
        val bound = TreeBind(tables.planner, bases, listOf(review), roots).bind(key.model, input)
        val direct = PrepackTreeAudit.verify(stage, key.binding, input.inventory.body, input.delta.body, input.policy.body)
        lists.forEach { it.clear() }
        val receipt = bound.audit(stage)
        for (checked in listOf(receipt.checked, direct)) {
            val tree = checkNotNull(checked.tree)
            check(tree.binding == key.binding && tree.entries.associate { it.path to it.node } == made.sample.tree)
            val list = tree.entries as MutableList<Entry>
            fixed("tree") { list.removeAt(0) }
            fixed("tree") { list[0] = list[1] }
        }
        val evidence = made.sample.evidence
        val before = evidence.copy(nodes = evidence.nodes.toList(), resolvedSelinuxTypes = evidence.resolvedSelinuxTypes.toSet())
        val reference = made.reference(receipt)
        (evidence.nodes as MutableList<VerifiedNode>).clear()
        (evidence.resolvedSelinuxTypes as MutableSet<String>).clear()
        check(reference.metadata == before)
        fixed("evidence") { (reference.metadata.nodes as MutableList<VerifiedNode>).removeAt(0) }
        fixed("types") { (reference.metadata.resolvedSelinuxTypes as MutableSet<String>).clear() }
        check(made.compare(from = reference).verdict == Verdict.EXACT)
    }

    @Test fun countsOnly(): Unit = lab.run {
        val checked = plain.receipt.checked
        val counts = checked.run { Checked(nodes, regularFiles, symlinks) }
        // Whoever uses only the counts sees one value, one text and one equality.
        check(counts == checked && counts.hashCode() == checked.hashCode() && counts.nodes == plain.sample.nodes && counts.symlinks == 2)
        check(counts.regularFiles == plain.sample.tree.values.count { it.payload is Payload.Regular })
        check(checked.toString() == "Checked(nodes=${counts.nodes}, regularFiles=${counts.regularFiles}, symlinks=${counts.symlinks})")
        for (bare in listOf(counts, checked.copy())) denied(NO_TREE, RECEIPT) { plain.reference(plain.receipt.copy(checked = bare)) }
    }

    @Test fun fields(): Unit = lab.run {
        val other = digest("other")
        val (key, binding, packed) = plain.run { Triple(key, key.binding, packed()) }
        fun relabel(key: TreeBindKey) = plain.receipt.run { copy(review = review.copy(key = key)) }
        val others = listOf("line000", "hb000")
        for (name in others) denied(PackManifestIssue.MODEL, RECEIPT) { plain.reference(relabel(key.copy(model = name))) }
        denied(PackManifestIssue.MODEL, PACKED) { plain.reference(packed = packed.copy(model = others.first())) }
        for ((issue, wrong) in mapOf(PARTITION to binding.copy(partition = "vendor"), LAYOUT to binding.copy(layoutId = other), BASE_SHA to binding.copy(baseArtifactSha256 = other))) {
            denied(issue, RECEIPT) { plain.reference(relabel(key.copy(binding = wrong))) }
            denied(issue, PACKED) { plain.reference(packed = packed.copy(binding = wrong)) }
            val copied = ImageMetadataWriter.Binding(wrong.layoutId, wrong.baseArtifactSha256, wrong.partition)
            denied(EVIDENCE, CAPABILITY, Issue.BINDING) { plain.reference(evidence = plain.sample.evidence.copy(binding = copied)) }
        }
        // Another selected model, and then with the receipt and the packer record both relabelled to it.
        for (name in others) {
            val on = AppLayout.resolve(tables.planner, name)
            denied(LAYOUT, TREE) { plain.reference(on = on) }
            denied(LAYOUT, TREE) { plain.reference(relabel(key.copy(model = name)), packed = packed.copy(model = name), on = on) }
        }
    }

    @Test fun evidence(): Unit = lab.run {
        val at = plain.sample.evidence.nodes.single { it.relativePath == NOTE }
        fun with(change: (List<VerifiedNode>) -> List<VerifiedNode>) = plain.reference(evidence = plain.evidence(change))
        fun changed(change: (VerifiedNode) -> VerifiedNode) = with { all -> all.map { if (it === at) change(it) else it } }
        val missing = denied(EVIDENCE, CAPABILITY, Issue.CAPABILITY) { with { it - at } }
        check(missing.gaps.single().path == NOTE && "changed" !in missing.toString())
        denied(EVIDENCE, CAPABILITY, Issue.CAPABILITY) { changed { it.copy(verifiedCapabilityMask = null) } }
        denied(EVIDENCE, CAPABILITY, Issue.CAPABILITY) { changed { it.copy(kind = Kind.DIRECTORY) } }
        denied(EVIDENCE, CAPABILITY, Issue.CAPABILITY) { with { it + VerifiedNode("etc/unknown", Kind.REGULAR, 0uL) } }
        denied(EVIDENCE, CAPABILITY, Issue.DUPLICATE) { with { it + at } }
        denied(EVIDENCE, CAPABILITY, Issue.CAPABILITY) { with { emptyList() } }
        denied(EVIDENCE, CAPABILITY, Issue.CAPABILITY) { with { all -> all.map { it.copy(verifiedCapabilityMask = null) } } }
        // A proven nonzero mask is handed over as it is, not reduced to zero.
        val found = plain.compare(from = changed { it.copy(verifiedCapabilityMask = 0x400uL) })
        check(found.differences.map { it.path to it.field } == listOf(NOTE to Field.CAPABILITY)) { found.summary() }
    }

    // The same comparison of an image. The digest comes from its builder, and the one of the bytes that were read never stands in for it.
    @Test fun recorded(): Unit = lab.run {
        val sound = plain.image()
        val recorded = sound.sha256()
        plain.checkImage(sound, recorded, fresh().resolve("image")).run { requireExact(); check(nodes == plain.sample.nodes) }
        val foreign = plain.checkImage(sound, OTHER_IMAGE, fresh().resolve("image"))
        check(foreign.verdict == Verdict.REJECTED && foreign.gaps.map { it.issue } == listOf(Issue.IMAGE) && foreign.readImageSha256 == recorded && foreign.subject.imageSha256 == OTHER_IMAGE)
        // Without a usable one no image is even looked for.
        val missing = fresh().resolve("image")
        for (unusable in listOf(null, "", recorded.uppercase(), recorded.dropLast(1), "$recorded ", "$recorded\n")) {
            denied(IMAGE_SHA, PACKED) { plain.sample.checkImage(plain.receipt, unusable, missing) }
        }
        // One byte written after the record. The header does not cover it.
        val changed = plain.image { path, data -> if (path == CONF) NeutralBytes("Kept\n".toByteArray()) else data }
        val late = plain.checkImage(changed, recorded, fresh().resolve("image"))
        check(late.verdict == Verdict.REJECTED && late.gaps.map { it.issue } == listOf(Issue.IMAGE) && late.differences.isEmpty()) { late.summary() }
        val known = plain.checkImage(changed, changed.sha256(), fresh().resolve("image"))
        check(known.verdict == Verdict.DIFFERENT && known.differences.map { it.path to it.field } == listOf(CONF to Field.SHA256)) { known.summary() }
    }

    @Test fun file(): Unit = lab.run {
        val bytes = plain.image()
        val directory = fresh()
        val path = bytes.write(directory.resolve("image"))
        fun lost(reason: LargeFileReason, image: Path) {
            val error = runCatching { plain.sample.checkImage(plain.receipt, bytes.sha256(), image) }.exceptionOrNull()
            check(error is LargeFileRefusal && error.reason == reason) { "expected $reason, got $error" }
        }
        lost(LargeFileReason.PATH, Files.createSymbolicLink(directory.resolve("link"), path))
        lost(LargeFileReason.PATH, Files.createSymbolicLink(directory.resolve("here"), directory).resolve(path.fileName))
        lost(LargeFileReason.PATH, path.fileName)
        lost(LargeFileReason.PATH, directory.resolve("missing"))
        lost(LargeFileReason.KIND, directory)
        plain.sample.checkImage(plain.receipt, bytes.sha256(), path).requireExact()
    }
}
