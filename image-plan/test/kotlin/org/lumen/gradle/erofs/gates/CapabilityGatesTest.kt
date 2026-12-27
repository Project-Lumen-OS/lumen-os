// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.gates

import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.HexFormat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.gradle.erofs.ErofsProfile
import org.lumen.gradle.erofs.packwire.PackWireAttribute
import org.lumen.gradle.erofs.packwire.PackWireBinding
import org.lumen.gradle.erofs.packwire.PackWireEntry
import org.lumen.gradle.erofs.packwire.losses
import org.lumen.gradle.erofs.paxprofile.PaxErofsAttribute
import org.lumen.gradle.erofs.paxprofile.PaxErofsProfile
import org.lumen.gradle.erofs.paxprofile.PaxErofsSource
import org.lumen.gradle.erofs.paxreceipt.storedCapability
import org.lumen.imageplan.FileCapabilities
import org.lumen.imageplan.FileCapability
import org.lumen.imageplan.FileCapabilityRow
import org.lumen.imageplan.Here
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.ImageMetadataWriter.Declaration
import org.lumen.imageplan.ImageMetadataWriter.Declarations
import org.lumen.imageplan.ImageMetadataWriter.Issue
import org.lumen.imageplan.ImageMetadataWriter.Kind
import org.lumen.imageplan.ImageMetadataWriter.VerifiedInventory
import org.lumen.imageplan.ImageMetadataWriter.VerifiedNode
import org.lumen.imageplan.packchain.NEUTRAL_CAPABILITIES
import org.lumen.imageplan.packchain.PackChainTables
import org.lumen.imageplan.packchain.PackHandoff
import org.lumen.imageplan.packchain.PackRouteIssue
import org.lumen.imageplan.packchain.PackRouteRejected
import org.lumen.imageplan.packmanifest.PackManifestIssue
import org.lumen.imageplan.packmanifest.PackManifestPart
import org.lumen.imageplan.packmanifest.PackManifestRejected
import org.lumen.imageplan.packread.PackReadCompare.Capability
import org.lumen.imageplan.packread.PackReadCompare.Difference
import org.lumen.imageplan.packread.PackReadCompare.Field
import org.lumen.imageplan.packread.PackReadCompare.Issue as Gap
import org.lumen.imageplan.packwire.PackWireLayout
import org.lumen.imageplan.treebind.TreeBindDigest
import org.lumen.imageplan.treebind.TreeBindReceipt
import org.lumen.imageplan.treebind.TreeBindRoot

// One attribute from its reviewed row to the comparison of the finished archive, past both readers of that archive. No attribute is set on any file.
private const val FILE = "bin/neutral-capable"
private const val TWIN = "bin/neutral-capable-twin"
private const val FOLDER = "etc/empty"

// Written out by hand: the value of both files of an Android base, and one with a bit in every byte of both halves.
private const val USUAL = 0xc0uL
private const val USUAL_BYTES = "01000002c0000000000000000000000000000000"
private const val WIDE = 0x123456789abuL
private const val WIDE_BYTES = "01000002ab896745000000002301000000000000"

private const val RECORD = "LIBARCHIVE.xattr.security.capability"
private const val RAW_RECORD = "SCHILY.xattr.security.capability"
private const val UNREVIEWED = "capabilities are not the reviewed ones"
private const val UNPLANNED = "capabilities are not those of the approved plan"
private const val UNSUPPORTED = "inventory: capability is unproven or unsupported"
private const val CAPABLE = "path, label or capability"

private fun hex(bytes: ByteArray): String = HexFormat.of().formatHex(bytes)
private fun bytes(hex: String): ByteArray = HexFormat.of().parseHex(hex)
private fun base64(hex: String): String = Base64.getEncoder().encodeToString(bytes(hex))
private fun rows(vararg rows: Pair<String, ULong>) = FileCapabilities(rows.map { FileCapabilityRow(it.first, it.second) })

private fun GatesLab.capable(capabilities: Map<String, ULong> = NEUTRAL_CAPABILITIES, links: Boolean = true, system: TreeBindRoot = TreeBindRoot.PARTITION) =
    deliver(links = links, capabilities = capabilities, system = system)
private fun Delivery.paths() = nodes().map { it[1] }

private fun record(key: String, value: ByteArray): ByteArray {
    val rest = " $key=".toByteArray() + value + '\n'.code.toByte()
    val length = generateSequence(rest.size) { rest.size + "$it".length }.zipWithNext().first { (a, b) -> a == b }.first
    return "$length".toByteArray() + rest
}
private fun record(key: String, value: String): ByteArray = record(key, value.toByteArray(Charsets.US_ASCII))

/** The records of one entry as they are in the archive. */
private fun records(tar: ByteArray, position: Int): ByteArray = entries(tar)[position].first.let { tar.copyOfRange(it + BLOCK, it + BLOCK + size(tar, it)) }

/** [tar] with other records for the entry at [position]. */
private fun splice(tar: ByteArray, position: Int, records: ByteArray): ByteArray {
    val (extension, main) = entries(tar)[position]
    return tar.copyOf(extension) + header(tar, extension, 'x', records) + tar.copyOfRange(main, tar.size)
}

private fun GatesLab.refused(issue: Issue, block: () -> Any?) = refused("image metadata: $issue", block)

class CapabilityGatesTest {
    @TempDir lateinit var scratch: Path
    private val lab by lazy { GatesLab(PackChainTables(Here.teachingTables), scratch.toRealPath()) }

    // The stored value, by three encoders that share no code: planner, receipt check and these bytes.
    @Test fun value(): Unit = lab.run {
        for ((mask, stored) in listOf(USUAL to USUAL_BYTES, WIDE to WIDE_BYTES, 1uL to "0100000201000000000000000000000000000000",
            0x80000000uL to "0100000200000080000000000000000000000000", 0x100000000uL to "0100000200000000000000000100000000000000",
            0x10000000000uL to "0100000200000000000000000001000000000000")) {
            check(hex(FileCapability.encode(mask)) == stored && hex(storedCapability(mask)) == stored && FileCapability.decode(bytes(stored)) == mask) { stored }
        }
        for (bit in 0..40) (1uL shl bit).let { check(FileCapability.encode(it).contentEquals(storedCapability(it)) && FileCapability.decode(storedCapability(it)) == it) { "bit $bit" } }
        val forms = listOf(
            "LENGTH" to "", "LENGTH" to "010000", "LENGTH" to USUAL_BYTES.dropLast(2), "LENGTH" to USUAL_BYTES + "00", "LENGTH" to "01000002c000000000000000",
            // Revision 1 has one half only, revision 3 names a root user behind the same words.
            "REVISION" to "01000001c000000000000000", "REVISION" to "01000003c000000000000000000000000000000000000000", "REVISION" to USUAL_BYTES.replaceFirst("02", "00"),
            "EFFECTIVE" to "00" + USUAL_BYTES.drop(2), "EFFECTIVE" to "03" + USUAL_BYTES.drop(2), "EFFECTIVE" to "010100" + USUAL_BYTES.drop(6),
            "INHERITABLE" to "01000002c0000000010000000000000000000000", "INHERITABLE" to "01000002c0000000000000000000000001000000",
            "PERMITTED" to "0100000200000000000000000000000000000000", "PERMITTED" to "0100000200000000000000000002000000000000", "PERMITTED" to "01000002c0000000000000000000008000000000")
        for ((issue, stored) in forms) refused("file capability: $issue") { FileCapability.decode(bytes(stored)) }
        for (mask in listOf(0uL, 1uL shl 41, ULong.MAX_VALUE)) refused("file capability: PERMITTED") { FileCapability.encode(mask) }
    }

    // Only an explicit row allows a mask, and only the one it names on the file it names.
    @Test fun writer(): Unit = lab.run {
        val binding = ImageMetadataWriter.Binding("a".repeat(64), "b".repeat(64), "system")
        val kinds = mapOf("" to Kind.DIRECTORY, "bin" to Kind.DIRECTORY, "bin/a" to Kind.REGULAR, "bin/ab" to Kind.REGULAR, "bin/l" to Kind.SYMLINK)
        val declarations = Declarations(binding, kinds.keys.map { Declaration(it, ImageAttributes("0755", 0, 0, "u:object_r:neutral_file:s0")) })
        fun render(capabilities: FileCapabilities?, vararg masks: Pair<String, ULong?>) = ImageMetadataWriter.renderLinks(VerifiedInventory(binding,
            kinds.map { (path, kind) -> VerifiedNode(path, kind, if (path in masks.toMap()) masks.toMap()[path] else 0uL) }, setOf("neutral_file"), capabilities),
            declarations, mapOf("bin/l" to "a")).fsConfig.decodeToString().lines()
        val plain = render(null)
        val line = "system/bin/a 0 0 0755 capabilities="
        check(line + "0x0" in plain && render(rows("bin/a" to USUAL), "bin/a" to USUAL) == plain.map { if (it.startsWith(line)) line + "0xc0" else it })
        check(render(rows("bin/ab" to USUAL, "bin/a" to WIDE), "bin/a" to WIDE, "bin/ab" to USUAL).filter { !it.endsWith("=0x0") } ==
            listOf(line + "0x123456789ab", "system/bin/ab 0 0 0755 capabilities=0xc0", ""))

        for (path in kinds.keys) refused(Issue.CAPABILITY_UNSUPPORTED) { render(null, path to USUAL) }
        refused(Issue.CAPABILITY_UNSUPPORTED) { render(rows("bin/ab" to USUAL), "bin/a" to USUAL, "bin/ab" to USUAL) }
        refused(Issue.CAPABILITY_UNPROVEN) { render(null, "bin/a" to null) }
        // A row is no evidence.
        refused(Issue.CAPABILITY_UNPROVEN) { render(rows("bin/a" to USUAL), "bin/a" to null) }
        refused(Issue.CAPABILITY_ROW_UNUSED) { render(rows("bin/a" to USUAL)) }
        for (path in listOf("", "bin", "bin/l")) for (mask in listOf(0uL, USUAL)) refused(Issue.CAPABILITY_ROW_KIND) { render(rows(path to USUAL), path to mask) }
        for (path in listOf("bin/none", "bin/", "/bin/a", "system/bin/a", "bin/A")) refused(Issue.CAPABILITY_ROW_ABSENT) { render(rows("bin/a" to USUAL, path to USUAL), "bin/a" to USUAL) }
        for (mask in listOf(0x40uL, 0xc1uL, USUAL shl 32, USUAL or (1uL shl 40))) refused(Issue.CAPABILITY_ROW_DIFFERENT) { render(rows("bin/a" to USUAL), "bin/a" to mask) }
        for (mask in listOf(USUAL, WIDE)) refused(Issue.CAPABILITY_ROW_DUPLICATE) { render(rows("bin/a" to USUAL, "bin/a" to mask), "bin/a" to USUAL) }
        for (mask in listOf(0uL, 1uL shl 41, USUAL or (1uL shl 63))) refused(Issue.CAPABILITY_ROW_MASK) { render(rows("bin/a" to mask), "bin/a" to mask) }
        refused(Issue.CAPABILITY_ROWS_EMPTY) { render(FileCapabilities(emptyList())) }
    }

    // The rows of a run against the digest of the reviewed row, wherever a run hands them over.
    @Test fun capabilityReview(): Unit = lab.run {
        val d = capable()
        val evidence = d.sample.evidence
        val reviewed = checkNotNull(evidence.capabilities)
        val sum = checkNotNull(d.receipt.review.capabilitiesSha256)
        fun digest(rows: FileCapabilities, binding: ImageMetadataWriter.Binding = evidence.binding) = TreeBindDigest.capabilities(binding, rows)
        check(digest(reviewed) == sum && digest(FileCapabilities(reviewed.rows.reversed())) == sum)
        val others = listOf(rows(FILE to USUAL), rows(FILE to USUAL, TWIN to 0xc1uL), rows(FILE to USUAL, "$TWIN-2" to USUAL), rows(FILE to USUAL, TWIN to USUAL, TOOL to USUAL),
            FileCapabilities(emptyList()))
        val foreign = evidence.binding.run { listOf(copy(partition = "vendor"), copy(layoutId = "a".repeat(64)), copy(baseArtifactSha256 = "a".repeat(64))) }
        check((others.map { digest(it) } + foreign.map { digest(reviewed, it) } + sum).toSet().size == others.size + foreign.size + 1) { "one digest for two reviews" }

        val again = fresh().resolve("documents")
        fun handed(rows: FileCapabilities?, receipt: TreeBindReceipt = d.receipt) {
            val changed = evidence.copy(capabilities = rows)
            refused(UNREVIEWED) { PackHandoff.export(d.sample.layout, receipt, changed, again) }
            val error = runCatching { PackHandoff.check(d.sample.layout, receipt, changed, d.archives) }.exceptionOrNull()
            check(error is PackManifestRejected && error.issue == PackManifestIssue.EVIDENCE && error.part == PackManifestPart.CAPABILITY && error.gaps.isEmpty()) { "$error" }
            check(Files.notExists(again))
        }
        // Half of a character has no digest at all. That is the same refusal, not an error of its own.
        for (rows in others + rows(FILE to USUAL, TWIN to USUAL, "bin/" + Char(0xD800) to USUAL) + null) {
            handed(rows)
            // The route refuses them before the attributes of any app.
            val root = d.root
            val (route, request) = d.sample.request(root.resolve("base.bin"))
            val error = runCatching { route.check(request.copy(evidence = evidence.copy(capabilities = rows)), root.resolve("tree"), d.sample.contents) }.exceptionOrNull()
            check(error is PackRouteRejected && error.issue == PackRouteIssue.CAPABILITIES_DIFFERENT) { "$error" }
        }
        // The other way round: the review allows nothing, or something else.
        handed(reviewed, d.receipt.copy(review = d.receipt.review.copy(capabilitiesSha256 = null)))
        handed(reviewed, d.receipt.copy(review = d.receipt.review.copy(capabilitiesSha256 = digest(others[0]))))
        // Without an audit there is no review either.
        val declared = Declarations(evidence.binding, d.receipt.checked.tree!!.entries.map { Declaration(it.path, it.node.attributes) })
        refused("capabilities without the reviewed row of their model") { PackWireLayout.export(d.sample.layout, evidence, declared, again) }

        // A review that is wrong itself agrees with its own rows. The writer still refuses the tree by name.
        fun mistaken(issue: Issue, rows: FileCapabilities, vararg masks: Pair<String, ULong>) = refused(issue) {
            val census = evidence.copy(capabilities = rows, nodes = evidence.nodes.map { it.copy(verifiedCapabilityMask = masks.toMap()[it.relativePath] ?: it.verifiedCapabilityMask) })
            PackHandoff.export(d.sample.layout, d.receipt.copy(review = d.receipt.review.copy(capabilitiesSha256 = digest(rows))), census, again)
        }
        mistaken(Issue.CAPABILITY_UNSUPPORTED, others[0])
        mistaken(Issue.CAPABILITY_ROW_DIFFERENT, others[1])
        mistaken(Issue.CAPABILITY_ROW_ABSENT, others[2])
        mistaken(Issue.CAPABILITY_ROW_UNUSED, others[3])
        for (path in listOf(FOLDER, LINK)) mistaken(Issue.CAPABILITY_ROW_KIND, rows(FILE to USUAL, TWIN to USUAL, path to USUAL), path to USUAL)
        check(Files.notExists(again))
    }

    // From the reviewed rows to the comparison, with names that need a record of their own as well.
    @Test fun chain(): Unit = lab.run {
        val long = "bin/" + "n".repeat(130)
        for (links in listOf(false, true)) for (masks in listOf(NEUTRAL_CAPABILITIES, mapOf(FILE to WIDE, "bin/" + "m".repeat(96) to USUAL, long to 0x10000000000uL))) {
            val d = capable(masks, links)
            val stored = masks.mapValues { hex(storedCapability(it.value)) }
            check(NEUTRAL_CAPABILITIES !== masks || stored.values.toSet() == setOf(USUAL_BYTES))
            val inventory = Files.readAllLines(d.document("inventory.tsv"))
            val spelled = masks.toSortedMap().mapValues { "0x" + it.value.toString(16) }
            check(inventory.first() == "paxstream-inventory\t3")
            check(inventory.filter { it.startsWith("capability\t") } == spelled.map { (path, mask) -> "capability\t$path\t$mask" })
            check(Files.readAllLines(d.document("fs_config")).filter { !it.endsWith("=0x0") } ==
                spelled.map { (path, mask) -> "system/$path 0 2000 0750 capabilities=$mask" })
            // The bytes themselves, found without either reader.
            val tar = d.tar()
            val nodes = d.paths()
            for ((position, path) in nodes.withIndex()) {
                val found = Regex("[0-9]+ $RECORD=([A-Za-z0-9+/=]*)\\n").findAll(String(records(tar, position), Charsets.ISO_8859_1))
                    .map { hex(Base64.getDecoder().decode(it.groupValues[1])) }.toList()
                check(found == listOfNotNull(stored[path])) { "$path $found" }
            }
            val seen = PackHandoff.readback(d.archives.resolve("image.tar"), "system").nodes.associate { it.path to it.capability }
            check(seen == nodes.associate { path -> (if (path == ".") "" else path) to (stored[path]?.let(Capability::Raw) ?: Capability.Absent) })
            val plan = Files.readAllLines(d.plan)
            check(plan.last() == "capabilitiesSha256=${d.receipt.review.capabilitiesSha256}" && plan.last() in Files.readAllLines(d.record))
            println("  ACCEPTED links=$links files=${masks.size} entries=${d.sample.nodes}")
        }
        // A tree without one says nothing about capabilities, in the plan, the documents or the record.
        for (links in listOf(false, true)) {
            val d = capable(emptyMap(), links)
            check(d.receipt.review.capabilitiesSha256 == null && Files.readAllLines(d.plan).size == 5)
            check(Files.readAllLines(d.document("inventory.tsv")).first() == "paxstream-inventory\t${if (links) 2 else 1}")
            check(listOf(d.plan, d.document("inventory.tsv"), d.record).none { "capabilit" in Files.readString(it).lowercase() } && RECORD !in String(d.tar(), Charsets.ISO_8859_1))
        }
    }

    // The reviewed paths follow the system directory of the base, so the plan of one place is none for the other.
    @Test fun systemBelow(): Unit = lab.run {
        val (at, below) = TreeBindRoot.entries.map { capable(system = it) }
        check(below.paths().filter { "neutral-capable" in it } == listOf("system/$FILE", "system/$TWIN"))
        check(Files.readAllLines(below.document("fs_config")).filter { !it.endsWith("=0x0") } ==
            listOf(FILE, TWIN).map { "system/system/$it 0 2000 0750 capabilities=0xc0" })
        for ((one, other) in listOf(at to below, below to at)) {
            check(one.receipt.review.capabilitiesSha256 != other.receipt.review.capabilitiesSha256)
            refused("fs_config: $UNPLANNED") { wire(one, plan = other.plan) }
            refused("inventory: $UNPLANNED") { receipt(one, plan = other.plan) }
        }
    }

    // A census that contradicts the reviewed rows it carries is no evidence, not even for an archive that agrees with it.
    @Test fun census(): Unit = lab.run {
        val sound = capable()
        val none = capable(NEUTRAL_CAPABILITIES + (FILE to 0uL))
        val again = fresh().resolve("documents")
        fun contradicted(d: Delivery, mask: ULong?, there: Delivery, issue: Issue, vararg gaps: Gap, rows: FileCapabilities? = d.sample.evidence.capabilities) {
            val census = d.sample.evidence.run { copy(nodes = nodes.map { if (it.relativePath == FILE) it.copy(verifiedCapabilityMask = mask) else it }, capabilities = rows) }
            val receipt = d.receipt.copy(review = d.receipt.review.copy(capabilitiesSha256 = TreeBindDigest.capabilities(census.binding, checkNotNull(rows))))
            check(receipt.review.allows(census))
            val stored = PackHandoff.readback(there.archives.resolve("image.tar"), "system").nodes.single { it.path == FILE }.capability
            check(mask == null || stored == if (mask == 0uL) Capability.Absent else Capability.Raw(hex(storedCapability(mask)))) { "$stored" }
            // The one comparison before an archive is believed, and the one before an image is.
            for (compare in listOf({ PackHandoff.check(d.sample.layout, receipt, census, there.archives) },
                { PackHandoff.checkImage(d.sample.layout, receipt, census, "a".repeat(64), ByteArray(0)) })) {
                val error = runCatching(compare).run { exceptionOrNull() ?: error("accepted: ${getOrThrow().summary()}") }
                check(error is PackManifestRejected && error.issue == PackManifestIssue.EVIDENCE && error.part == PackManifestPart.CAPABILITY &&
                    error.gaps.map { it.issue } == gaps.toList()) { "$error" }
            }
            refused(issue) { PackHandoff.export(d.sample.layout, receipt, census, again) }
        }
        contradicted(sound, 0uL, none, Issue.CAPABILITY_ROW_UNUSED)
        contradicted(sound, WIDE, capable(NEUTRAL_CAPABILITIES + (FILE to WIDE)), Issue.CAPABILITY_ROW_DIFFERENT)
        contradicted(none, USUAL, sound, Issue.CAPABILITY_UNSUPPORTED)
        // Two rows for one file are no answer, although the census agrees with the last one.
        contradicted(sound, USUAL, sound, Issue.CAPABILITY_ROW_DIFFERENT, rows = rows(FILE to WIDE, FILE to USUAL, TWIN to USUAL))
        contradicted(sound, USUAL, sound, Issue.CAPABILITY_ROW_DUPLICATE, rows = rows(FILE to USUAL, FILE to USUAL, TWIN to USUAL))
        // What was not read is still named as a gap, with a row for the file or without one.
        contradicted(sound, null, sound, Issue.CAPABILITY_UNPROVEN, Gap.CAPABILITY)
        contradicted(none, null, none, Issue.CAPABILITY_UNPROVEN, Gap.CAPABILITY)
        check(Files.notExists(again))
    }

    // A missing, an extra and a changed capability, each in an archive that agrees with its own documents.
    @Test fun difference(): Unit = lab.run {
        val sound = capable()
        val none = capable(NEUTRAL_CAPABILITIES + (FILE to 0uL))
        for ((now, there, expected, actual) in listOf(listOf(sound, none, USUAL_BYTES, "absent"), listOf(none, sound, "absent", USUAL_BYTES),
            listOf(sound, capable(NEUTRAL_CAPABILITIES + (FILE to WIDE)), USUAL_BYTES, WIDE_BYTES))) {
            val (one, other) = listOf(now, there).map { it as Delivery }
            val report = one.sample.check(one.receipt, other.archives)
            check(report.gaps.isEmpty() && report.differences == listOf(Difference(FILE, Field.CAPABILITY, "$expected", "$actual"))) { "${report.differences}" }
            println("  ${report.summary()}")
            refused(receipted("inventory")) { receipt(one, other.archives) }
            val what = if (one === none) EXTENSION else CAPABLE
            refused(one.differs(FILE, what)) { receipt(one, forged(one, other.tar())) }
            // The plan of the other review does not accept this delivery, whatever its documents say.
            refused("inventory: $UNPLANNED") { receipt(one, plan = other.plan) }
            refused("fs_config: $UNPLANNED") { wire(one, plan = other.plan) }
        }
    }

    // Both readers against one archive in which only the records of one entry were replaced.
    @Test fun archive(): Unit = lab.run {
        val now = capable()
        val tar = now.tar()
        fun plainRecords(position: Int) = String(records(tar, position), Charsets.ISO_8859_1).split('\n')
            .filter { it.isNotEmpty() && RECORD !in it }.joinToString("") { "$it\n" }.toByteArray(Charsets.ISO_8859_1)
        fun forge(path: String, vararg more: ByteArray): Path = now.position(path).let { at -> forged(now, splice(tar, at, more.fold(plainRecords(at), ByteArray::plus))) }
        fun read(archives: Path) = PackHandoff.readback(archives.resolve("image.tar"), "system")
        fun faulty(path: String, reason: String, vararg more: ByteArray) {
            val archives = forge(path, *more)
            refused(reason) { read(archives) }
            val what = if (path in NEUTRAL_CAPABILITIES) CAPABLE else EXTENSION
            refused(now.differs(path, what)) { receipt(now, archives) }
        }
        // The helpers change nothing in a sound archive, whatever the order of the two records was.
        val sound = read(now.archives)
        check(read(forge(FILE, record(RECORD, base64(USUAL_BYTES)))).nodes == sound.nodes)
        // The first reader returns what is there. The second one has only one answer.
        for ((path, value) in listOf(FILE to WIDE_BYTES, TOOL to USUAL_BYTES, FILE to null)) {
            val archives = forge(path, *listOfNotNull(value?.let { record(RECORD, base64(it)) }).toTypedArray())
            check(read(archives).nodes == sound.nodes.map { if (it.path == path) it.copy(capability = value?.let(Capability::Raw) ?: Capability.Absent) else it })
            refused(now.differs(path, if (path == FILE) CAPABLE else EXTENSION)) { receipt(now, archives) }
        }
        val records = "entry header: records"
        for ((issue, value) in listOf("LENGTH" to USUAL_BYTES + "00", "LENGTH" to "", "REVISION" to "01000003c000000000000000000000000000000000000000",
            "REVISION" to "01000001c000000000000000", "EFFECTIVE" to "00" + USUAL_BYTES.drop(2), "INHERITABLE" to "01000002c0000000c00000000000000000000000",
            "PERMITTED" to "0100000200000000000000000000000000000000", "PERMITTED" to "0100000200000000000000000002000000000000")) {
            for (path in listOf(FILE, TOOL)) faulty(path, "$records, capability $issue", record(RECORD, base64(value)))
        }
        // The same bytes, but not the one spelling: no padding, unused bits that are not zero, a blank in front.
        val right = base64(USUAL_BYTES)
        for (text in listOf(right.dropLast(1), right.dropLast(2) + "B=", " $right")) faulty(FILE, "$records, capability ENCODING", record(RECORD, text))
        // Hex digits are sound base64 of other bytes, so they are read as those.
        faulty(FILE, "$records, capability REVISION", record(RECORD, USUAL_BYTES))
        for (path in listOf(FOLDER, LINK)) faulty(path, "$records, capability of another type than a file", record(RECORD, right))
        faulty(FILE, "PAX record encoding", record(RAW_RECORD, bytes(USUAL_BYTES)))
        faulty(FILE, "PAX record encoding", record(RECORD, right), record(RAW_RECORD, bytes(USUAL_BYTES)))
        faulty(FILE, records, record(RECORD, right), record(RAW_RECORD, "neutral"))
        faulty(FILE, "PAX record key", record(RECORD, right), record(RECORD, right))
        faulty(FILE, records, record(RECORD, right), record("LIBARCHIVE.xattr.user.neutral", right))
        // In the spelling of another archiver it is refused as well, of a file that has none and of a directory. It never becomes "there is none".
        for (path in listOf(TOOL, FOLDER)) {
            faulty(path, "PAX record encoding", record(RAW_RECORD, bytes(USUAL_BYTES)))
            faulty(path, records, record(RAW_RECORD, "neutral"))
        }
        // The same for a record that stands for every entry behind it.
        val first = entries(tar)[now.position(TOOL)].first
        val global = tar.copyOf(first) + header(tar, first, 'g', record(RAW_RECORD, "neutral")) + tar.copyOfRange(first, tar.size)
        refused("PAX header: fields") { read(forged(now, global)) }
    }

    // What the receipt check demands of the documents alone.
    @Test fun documents(): Unit = lab.run {
        val row = "capability\t$FILE\t"
        val node = "node\t$FILE\t"
        fun faulty(reason: String, inject: (Delivery) -> Unit) = receiptFault(reason, NEUTRAL_CAPABILITIES, inject)
        fun Delivery.inventory(prefix: String, change: (String) -> String?) = editLine(document("inventory.tsv"), prefix, change = change)
        faulty(UNSUPPORTED) { d -> d.inventory(row) { null } }
        faulty("inventory: capability differs from its reviewed row") { d -> d.inventory(row) { it.replace("0xc0", "0xc1") } }
        for (value in listOf("0xc1", "0x0", "-", "0x0c0")) faulty("inventory: capability differs from its reviewed row") { d -> d.inventory(node) { it.replace("0xc0", value) } }
        for (value in listOf("0x0", "0x20000000000", "c0", "0x0c0", "0xffffffffffffffff")) {
            faulty("inventory: unsupported mask of a reviewed capability") { d -> d.inventory(row) { it.replace("0xc0", value) } }
        }
        faulty("inventory: duplicate reviewed capability") { d -> d.inventory(row) { "$it\n$it" } }
        faulty("inventory: reviewed capability without its node") { d -> d.inventory(row) { "$it\ncapability\tbin/none\t0xc0" } }
        for (path in listOf(FOLDER, LINK)) faulty("inventory: reviewed capability of a node that is not a file") { d ->
            d.inventory(row) { "$it\ncapability\t$path\t0xc0" }
            d.inventory("node\t$path\t") { it.replace("0x0", "0xc0") }
        }
        // Every row stands in front of the nodes: one that comes later allows nothing, not even for a node behind it.
        faulty(UNSUPPORTED) { d -> d.inventory(row) { null }; d.inventory(node) { "$it\n${row}0xc0" } }
        faulty("inventory: unknown row") { d -> d.inventory(row) { null }; d.inventory("node\t.\t") { "$it\n${row}0xc0" } }
        // A link needs its target in this version as well.
        faulty("inventory: missing link target") { d -> d.inventory("node\t$LINK\t") { it.substringBeforeLast('\t') + "\t-" } }
        faulty("inventory: version without its capabilities") { d -> d.inventory("paxstream-inventory\t") { "paxstream-inventory\t2" } }
        faulty("inventory: version without its capabilities") { d ->
            for (path in NEUTRAL_CAPABILITIES.keys) { d.inventory("capability\t$path\t") { null }; d.inventory("node\t$path\t") { it.replace("0xc0", "0x0") } }
        }
        // Rows and nodes that agree with each other are still not the reviewed ones.
        faulty("inventory: $UNPLANNED") { d -> d.inventory("capability\t$TWIN\t") { null }; d.inventory("node\t$TWIN\t") { it.replace("0xc0", "0x0") } }
        faulty("inventory: $UNPLANNED") { d -> d.inventory(row) { it.replace("0xc0", "0xc1") }; d.inventory(node) { it.replace("0xc0", "0xc1") } }
        faulty(follows("fs_config")) { d -> editLine(d.document("fs_config"), "system/$FILE ") { it.replace("0xc0", "0x0") }; rebind(d) }
        for (value in listOf(null, "capabilitiesSha256=" + "a".repeat(64))) faulty(recorded("capabilitiesSha256")) { d ->
            editLine(d.record, "capabilitiesSha256=") { value }
        }
        // A plan that says nothing forbids, and one that is spelled otherwise is no plan.
        val d = capable()
        val plain = plan(sample(capabilities = NEUTRAL_CAPABILITIES.mapValues { 0uL }))
        refused("inventory: $UNPLANNED") { receipt(d, plan = plain) }
        for (line in listOf("capabilitiesSha256=", "capabilitiesSha256=none", "capabilitySha256=" + "a".repeat(64))) {
            val plan = plan(d.sample).also { editLine(it, "capabilitiesSha256=") { line } }
            refused("Invalid approved plan") { receipt(d, plan = plan) }
        }
        // The plan of an own base says so in its last line. It asks for nothing else, and there is no other word and no other place for it.
        fun said(change: (List<String>) -> List<String>) = plan(d.sample).also { Files.write(it, change(Files.readAllLines(it))) }
        receipt(d, plan = said { it + "baseOrigin=SELF_BUILD" })
        for (change in listOf<(List<String>) -> List<String>>({ it + "baseOrigin=BUILD_STAGE" }, { it + "baseOrigin=" }, { it.dropLast(1) + "baseOrigin=SELF_BUILD" + it.last() }, { it + "baseOrigin=SELF_BUILD" + "baseOrigin=SELF_BUILD" }))
            refused("Invalid approved plan") { receipt(d, plan = said(change)) }
        // A delivery without any capability under a plan that requires two of them.
        refused("inventory: $UNPLANNED") { receipt(capable(NEUTRAL_CAPABILITIES.mapValues { 0uL }), plan = d.plan) }
    }

    // PackWire sees fs_config and the plan, but no inventory.
    @Test fun wire(): Unit = lab.run {
        val line = "system/$FILE "
        fun faulty(reason: String, inject: (Delivery) -> Unit) = wireFault(reason, NEUTRAL_CAPABILITIES) { inject(it); rebind(it) }
        fun Delivery.config(prefix: String, value: String) = editLine(document("fs_config"), prefix) { it.substringBefore(" capabilities=") + " capabilities=$value" }
        val plain = sample(capabilities = NEUTRAL_CAPABILITIES.mapValues { 0uL })
        // As before for every model whose plan names no capability.
        val d = capable()
        refused("Unsupported fs_config line") { wire(d, plan = plan(plain)) }
        for (value in listOf("0xc1", "0x0", "0x1000000000")) faulty("fs_config: $UNPLANNED") { it.config(line, value) }
        faulty("fs_config: $UNPLANNED") { it.config("system/$TOOL ", "0xc0") }
        for (path in listOf(FOLDER, LINK)) faulty("Capability of an entry that is not a file") { it.config("system/$path ", "0xc0") }
        for (value in listOf("0x0c0", "0xC0", "192", "0x", "0x100000000000", "0xc0 ")) faulty("Unsupported fs_config line") { it.config(line, value) }
        faulty("fs_config: $UNPLANNED") { delivery -> NEUTRAL_CAPABILITIES.keys.forEach { delivery.config("system/$it ", "0x0") } }
        // A profile that drops labels drops this one as well, and has to count it. The one in use keeps both.
        val dropping = PaxErofsProfile.PAX_LZ4HC_NOINLINE_V1.run { copy(sources = sources + (PaxErofsAttribute.LABEL to PaxErofsSource.DROPPED)) }
        fun lost(mask: ULong) = dropping.losses(PackWireEntry(FILE, 'F', "0 0", "0644", mask))
        check(lost(0uL) == setOf(PackWireAttribute.LABEL) && lost(USUAL) == setOf(PackWireAttribute.LABEL, PackWireAttribute.CAPABILITY))
        wire(d).requireNoLoss()
        fun record(vararg losses: Pair<PackWireAttribute, Int>) = PackWireBinding(emptyMap(), ErofsProfile.PAX_LZ4HC_NOINLINE_V1, mapOf(*losses), "").render()
        check("lost.CAPABILITY=2" in record(PackWireAttribute.CAPABILITY to 2).lines() && "CAPABILITY" !in record() && "CAPABILITY" !in wire(d).render())
    }
}
