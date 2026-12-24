// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import org.lumen.imageplan.FileCapabilities
import org.lumen.imageplan.FileCapability
import org.lumen.imageplan.FileCapabilityRow
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.inputreceipt.InputRevision
import org.lumen.imageplan.inputreceipt.InventoryOrigin
import org.lumen.imageplan.inputreceipt.SourceInput
import org.lumen.imageplan.packinputs.PackInputsIssue.*
import org.lumen.imageplan.selfbuild.SelfBase
import org.lumen.imageplan.systemlayer.LayerGround
import org.lumen.imageplan.treebind.TreeBindRoot
import paxstream.PaxStreamDocuments

/** One node of the base as it is recorded. [capability] is the permitted set of security.capability, 0 if there is none. */
internal data class PackNode(val path: String, val node: Node, val capability: ULong)

/** A document that stands behind the origin of the inventory. It is named here and not opened, only the build list is later. */
internal data class PackEvidence(val name: String, val sha256: String, val proves: String)

/**
 * The recorded facts about one base. They have names, sizes, digests and attributes of its files and no content, and they are the same for every image on this base. The ones of a
 * recorded base lie in bases/<name>/ of the module, those of a base of one's own in its directory, where baseRecords has written them. They are taken at their word: nothing here
 * creates, completes or corrects a record.
 *
 * Each file has its header in the first line. Lines are sorted by the first column in the order of the character codes.
 *
 *     inventory.tsv  path type mode uid gid label capability size sha256 target     the root "." comes first; type is d, f or l
 *     sources.tsv    name revision     what the base was built from
 *     origin.tsv     name sha256 proves     first BUILD_STAGE, SELF_BUILD or READ_FROM_IMAGE with "-" "-", or RESTORED_STAGE with "-" and its decision, then one row for every document
 *     capabilities.tsv     path permitted source     one row for every file that may have security.capability, with its permitted set
 *
 * The row "inventory" of origin.tsv has the SHA-256 of inventory.tsv, the row "sources" InputRevision.id: the SHA-256 of the rows of sources.tsv without the header.
 *
 * BUILD_STAGE is only a word, so it needs the row "build-list" with the digest of the list that the Android build wrote. A regular file that is not in that list needs a row "file/"
 * with its path and its own digest. [covered] compares both. SELF_BUILD is the same for the base of somebody who builds it for himself, see SelfBase.
 *
 * RESTORED_STAGE is for an image whose build list is lost, see [PackRestored]. It needs two more files and more evidence, and restored-bases.tsv of the module has to accept it for
 * exactly this image. No other origin may have any of that.
 *
 * A mask in the inventory says what was read, a row of capabilities.tsv what somebody looked at. Both have to be there and agree.
 *
 *     blanked.tsv    path reason     only if the published image is another one than the recorded one, see LayerGround
 *
 * Each file in it has zeros in the place of its content there, as many bytes as before, because it has no licence of its own to be published. No image has such a file: every recipe takes it
 * away, or the stage refuses. The inventory keeps the content that the Android build wrote, which its list confirms, and everything that is compared with the image is told of the zeros.
 */
internal class PackBase private constructor(
    val ground: LayerGround, /** Null for a recorded base. */ val own: SelfBase?, val sources: List<SourceInput>, /** As the Android build made them. */ val recorded: List<PackNode>, /** As the published image has them. */ val nodes: List<PackNode>, /** The files with zeros in the place of their content there. */ val blanked: Set<String>, val origin: InventoryOrigin, /** What accepts a restored stage. */ val decision: String?,
    val evidence: List<PackEvidence>, /** Null if no file may have one. */ val capabilities: FileCapabilities?, /** Null for every other origin. */ val restored: PackRestored?, val sha256ByName: Map<String, String>,
) {
    /** InputRevision.id of the [sources]. */
    val sourcesSha256: String = checkNotNull(InputRevision.id(sources))

    companion object {
        const val MAX_NODES = 50_000
        const val MAX_SOURCES = 10_000
        const val MAX_EVIDENCE = 1_000
        const val MAX_CAPABILITIES = 1_000
        const val MAX_PATH = 1024
        const val BUILD_LIST = "build-list"
        const val OWN_EVIDENCE = "file/"
        const val INVENTORY = "inventory"
        const val SOURCES = "sources"
        /** The first line of origin.tsv with evidence, after the header and the origin. */
        const val EVIDENCE_LINE = 3
        /** A system image of Android has its system directory below its root. */
        val ROOT = TreeBindRoot.BELOW

        private val sourcesTable = PackTable("sources.tsv", 1..MAX_SOURCES, "name", "revision")
        private val inventoryTable = PackTable("inventory.tsv", 2..MAX_NODES,
            "path", "type", "mode", "uid", "gid", "label", "capability", "size", "sha256", "target")
        private val originTable = PackTable("origin.tsv", 1..MAX_EVIDENCE, "name", "sha256", "proves")
        private val capabilitiesTable = PackTable("capabilities.tsv", 0..MAX_CAPABILITIES, "path", "permitted", "source")
        private val blankedTable = PackTable("blanked.tsv", 1..MAX_NODES, "path", "reason")
        /** The ones that every base needs. */
        val names = listOf(sourcesTable, inventoryTable, originTable, capabilitiesTable).map { it.name }.toSet()

        private val any = Regex(".+")
        private val stated = Regex("(?!-$)(?! ).+(?<! )") // free text, but neither empty nor "-"
        private val sha256 = Regex("[0-9a-f]{64}")
        private val revision = Regex("[0-9a-f]{40}|[0-9a-f]{64}")
        private val mode = Regex("[0-7]{4}")
        private val label = Regex("[A-Za-z0-9_]+:[A-Za-z0-9_]+:[A-Za-z0-9_]+:[A-Za-z0-9_.,:-]+")
        // The names that the image metadata can carry. Any other would be refused only after the whole base was copied.
        val path = Regex("[!-~&&[^#\\\\/]]+(/[!-~&&[^#\\\\/]]+)*")

        /** The records in [directory] about [ground], the recorded base of bases.tsv, or about [own]. */
        fun load(directory: Path, ground: LayerGround, own: SelfBase? = null): PackBase {
            demand(directory.isAbsolute && Files.isDirectory(directory, NOFOLLOW_LINKS) && directory.toRealPath() == directory, DIRECTORY, "the records of the base ${ground.name}")
            val found = Files.newDirectoryStream(directory).use { all -> all.map { it.fileName.toString() }.toSet() }
            (names - found).firstOrNull()?.let { throw PackInputsRefused(MISSING, "$it of the base ${ground.name}") }
            val known = names + PackRestored.documents + blankedTable.name
            if (own == null) demand(known.containsAll(found), UNKNOWN_FILE, "the records of the base ${ground.name}", (found - known).firstOrNull())
            val sums = mutableMapOf<String, String>()
            fun rows(table: PackTable) = table.read(directory).let { (rows, sum) -> rows.also { sums[table.name] = sum } }

            val sources = rows(sourcesTable).map { SourceInput(it.text("name", any), it.text("revision", revision)) }
            sourcesTable.sorted(sources.map { it.name })
            val sourcesId = InputRevision.id(sources) ?: throw PackInputsRefused(VALUE, "sources.tsv has a name or a revision that is none")
            val nodes = inventory(rows(inventoryTable))
            demand((blankedTable.name in found) == (ground.file != ground.image), BLANKED, "${blankedTable.name} says what is blanked in the published image of ${ground.name}, and bases.tsv ${if (ground.file != ground.image) "names such an image" else "names none"}")
            val blanked = if (blankedTable.name in found) rows(blankedTable).associate { it.text("path", path) to it.text("reason", stated) }.also { blankedTable.sorted(it.keys.toList()) } else emptyMap()
            (blanked.keys - nodes.filter { it.node.payload is Payload.Regular }.map { it.path }.toSet()).firstOrNull()?.let { throw PackInputsRefused(BLANKED, "${blankedTable.name} names a file that inventory.tsv does not have", it) }
            val published = nodes.map { entry -> if (entry.path !in blanked) entry else entry.copy(node = entry.node.copy(payload = zeros((entry.node.payload as Payload.Regular).length))) }

            val originRows = rows(originTable)
            val (origin, decision) = originRows.first().run {
                none("sha256")
                val origin = InventoryOrigin.entries.singleOrNull { it.name == text("name", any) } ?: refuse(VALUE, "name")
                origin to if (origin == InventoryOrigin.RESTORED_STAGE) text("proves", PackRestored.decision) else null.also { none("proves") }
            }
            demand((origin == InventoryOrigin.SELF_BUILD) == (own != null), ORIGIN, if (own == null) "origin.tsv is about a base of somebody's own, which stands in no records of the module" else "origin.tsv calls your base $origin, and its word is ${InventoryOrigin.SELF_BUILD}")
            originTable.sorted(originRows.drop(1).map { it.text("name", stated) }, first = EVIDENCE_LINE)
            // A lost document has no digest. Only a restored stage can say so, and only below this name.
            val (lost, documents) = originRows.drop(1).partition { decision != null && it.text("name", stated).startsWith(PackRestored.MISSING_ROW) }
            val evidence = documents.map { PackEvidence(it.text("name", stated), it.text("sha256", sha256), it.text("proves", stated)) }
            for ((name, now) in listOf(SOURCES to sourcesId, INVENTORY to sums.getValue(inventoryTable.name))) {
                val said = evidence.singleOrNull { it.name == name }?.sha256 ?: throw PackInputsRefused(ROWS, "origin.tsv needs the row $name")
                demand(said == now, EVIDENCE_DOCUMENT, "origin.tsv is about another $name.tsv, the digest of this one is $now")
            }
            // A build stage is a claim that needs a document of the build.
            val built = origin == InventoryOrigin.BUILD_STAGE || origin == InventoryOrigin.SELF_BUILD
            demand(!built || evidence.any { it.name == BUILD_LIST }, ROWS, "origin.tsv needs the row $BUILD_LIST as evidence of a build stage")
            val restored = if (decision != null) PackRestored.read(directory, decision, originTable.sum(originRows.filter { it.text("name", any) != INVENTORY }), ground.image, ROOT, nodes, evidence, lost.associate {
                it.none("sha256")
                it.text("name", stated).removePrefix(PackRestored.MISSING_ROW) to it.text("proves", stated)
            }, sums) else {
                demand(!built || evidence.none { it.name == PackRestored.LIST }, RESTORED_LIST, "origin.tsv has a ${PackRestored.LIST}, which is no evidence of a build stage")
                (found intersect PackRestored.documents).firstOrNull()?.let { throw PackInputsRefused(UNKNOWN_FILE, "the records of the base ${ground.name}", it) }
                null
            }
            return PackBase(ground, own, sources, nodes, published, blanked.keys, origin, decision, evidence, capabilities(rows(capabilitiesTable), nodes), restored, sums)
        }

        /** Rows and masks of the same files. A mask alone is only what was read, and a row alone speaks about another base. */
        private fun capabilities(rows: List<PackRow>, nodes: List<PackNode>): FileCapabilities? {
            val reviewed = rows.map {
                val name = it.text("path", path)
                if (!plain(name)) it.refuse(VALUE, "path")
                it.text("source", stated)
                FileCapabilityRow(name, it.mask("permitted").also { mask -> if (!FileCapability.known(mask)) it.refuse(VALUE, "permitted") })
            }
            capabilitiesTable.sorted(reviewed.map { it.relativePath })
            val known = nodes.associateBy { it.path }
            for ((index, row) in reviewed.withIndex()) {
                val where = "capabilities.tsv line ${index + 2}"
                val entry = known[row.relativePath] ?: throw PackInputsRefused(CAPABILITY_NODE_MISSING, "$where names a file that inventory.tsv does not have", row.relativePath)
                demand(entry.node.payload is Payload.Regular, CAPABILITY_NODE_KIND, "$where is not about a file", row.relativePath)
                demand(entry.capability == row.permitted, CAPABILITY_DIFFERENT, "$where has another permitted set than inventory.tsv", row.relativePath)
            }
            val paths = reviewed.map { it.relativePath }.toSet()
            for ((index, entry) in nodes.withIndex()) demand(entry.capability == 0uL || entry.path in paths, CAPABILITY_ROW_MISSING,
                "inventory.tsv line ${index + 2} has a capability without a row in capabilities.tsv", entry.path)
            return if (reviewed.isEmpty()) null else FileCapabilities(reviewed)
        }

        private fun zeros(length: Long): Payload.Regular {
            val sha = MessageDigest.getInstance("SHA-256")
            val block = ByteArray(1 shl 16)
            var left = length
            while (left > 0) minOf(left, block.size.toLong()).toInt().let { sha.update(block, 0, it); left -= it }
            return Payload.Regular(length, HexFormat.of().formatHex(sha.digest()))
        }

        private fun plain(name: String) = name.length <= MAX_PATH && direct(name)
        fun direct(name: String) = name.split('/').none { it == "." || it == ".." }

        private fun inventory(rows: List<PackRow>): List<PackNode> {
            val nodes = rows.mapIndexed { index, row ->
                val name = row.text("path", path)
                if (if (index == 0) name != "." else !plain(name)) row.refuse(VALUE, "path")
                val payload = when (row.text("type", any)) {
                    "d" -> Payload.Directory.also { row.none("size", "sha256", "target") }
                    "f" -> Payload.Regular(row.number("size"), row.text("sha256", sha256)).also { row.none("target") }
                    // "-" stands for no target. Any other one that the archive cannot carry would be refused only after the copy.
                    "l" -> Payload.Symlink(row.text("target", stated).also { if (!PaxStreamDocuments.target.matches(it)) row.refuse(VALUE, "target") })
                        .also { row.none("size", "sha256") }
                    else -> row.refuse(VALUE, "type")
                }
                if (index == 0 && payload != Payload.Directory) row.refuse(VALUE, "type")
                PackNode(if (index == 0) "" else name, Node(payload,
                    ImageAttributes(row.text("mode", mode), row.id("uid"), row.id("gid"), row.text("label", label))), row.mask("capability"))
            }
            inventoryTable.sorted(nodes.map { it.path })
            val directories = mutableSetOf<String>()
            for ((index, entry) in nodes.withIndex()) {
                // Sorted, so a directory comes before everything in it. A link is no directory, whatever it points at.
                demand(index == 0 || entry.path.substringBeforeLast('/', "") in directories, PARENT, "inventory.tsv line ${index + 2}", entry.path)
                if (entry.node.payload == Payload.Directory) directories += entry.path
            }
            return nodes
        }
    }
}
