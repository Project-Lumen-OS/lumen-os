// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package paxstream

import org.lumen.imageplan.FileCapabilities
import org.lumen.imageplan.FileCapabilityRow
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter.Binding
import org.lumen.imageplan.ImageMetadataWriter.Declaration
import org.lumen.imageplan.ImageMetadataWriter.Declarations
import org.lumen.imageplan.ImageMetadataWriter.Kind
import org.lumen.imageplan.ImageMetadataWriter.VerifiedInventory
import org.lumen.imageplan.ImageMetadataWriter.VerifiedNode

/** A census as handed over by the metadata stage, plus the digest of every regular file and the target of every link. */
internal data class PaxStreamInventory(
    val census: VerifiedInventory, val digests: Map<String, String>, val targets: Map<String, String> = emptyMap(),
)

/**
 * Process boundary between the metadata stage and the archive task. ASCII, tab separated, LF only.
 * The two documents stay separate because they have separate origins; their agreement is checked later
 * by ImageMetadataWriter, not assumed here. Missing evidence is carried through, never defaulted.
 * Version 2 of the inventory is the one with link targets. Without them the bytes of version 1 are unchanged.
 * Version 3 has the reviewed capabilities in front of the nodes, and link targets if there are links.
 */
internal object PaxStreamDocuments {
    private const val INVENTORY = "paxstream-inventory"
    private const val DECLARATIONS = "paxstream-declarations"
    private const val VERSION = "1"
    private const val WITH_LINKS = "2"
    private const val WITH_CAPABILITIES = "3"
    private const val LINK = "->"
    private const val ROOT = "."
    private const val ABSENT = "-"
    private const val LIMIT = 32 * 1024 * 1024
    private val sha256 = Regex("[0-9a-f]{64}")
    /** The targets that these documents can carry. Whoever reads a record for them asks for the same ones. */
    val target = Regex("[!-~]{1,4095}")
    private val decimal = Regex("0|[1-9][0-9]{0,9}")
    private val mask = Regex("0x(0|[1-9a-f][0-9a-f]{0,15})")
    private val kinds = Kind.entries.associateBy { it.name.lowercase() }

    fun encode(value: PaxStreamInventory): ByteArray = document(INVENTORY, value.census.binding,
        if (value.census.capabilities != null) WITH_CAPABILITIES else if (value.targets.isEmpty()) VERSION else WITH_LINKS) {
        val links = value.census.nodes.filter { it.kind == Kind.SYMLINK }.map { it.relativePath }.toSet()
        require(value.targets.isEmpty() || value.targets.keys == links && value.targets.values.all(target::matches)) { "inventory: link targets" }
        for (type in value.census.resolvedSelinuxTypes.sorted()) add(listOf("type", type))
        for ((key, permitted) in value.census.capabilities?.rows.orEmpty().sortedBy { it.relativePath }) add(listOf("capability", token(key), hex(permitted)))
        for (node in value.census.nodes.sortedBy { it.relativePath }) add(listOf("node", token(node.relativePath),
            node.kind.name.lowercase(), node.verifiedCapabilityMask?.let(::hex) ?: ABSENT,
            value.digests[node.relativePath] ?: value.targets[node.relativePath]?.let { LINK + it } ?: ABSENT))
    }

    fun encode(value: Declarations): ByteArray = document(DECLARATIONS, value.binding, VERSION) {
        for ((key, a) in value.entries.sortedBy { it.relativePath }) add(listOf("entry", token(key),
            a.mode, a.uid?.toString() ?: ABSENT, a.gid?.toString() ?: ABSENT, a.label ?: ABSENT))
    }

    fun inventory(bytes: ByteArray): PaxStreamInventory {
        val (binding, rows, version) = parse(bytes, INVENTORY, setOf(VERSION, WITH_LINKS, WITH_CAPABILITIES))
        val types = mutableSetOf<String>()
        val capabilities = mutableListOf<FileCapabilityRow>()
        val nodes = mutableListOf<VerifiedNode>()
        val digests = mutableMapOf<String, String>()
        val targets = mutableMapOf<String, String>()
        for (row in rows) when (row.first()) {
            "type" -> require(row.size == 2 && nodes.isEmpty() && types.add(row[1])) { "inventory: type row" }
            "capability" -> {
                require(version == WITH_CAPABILITIES && row.size == 3 && nodes.isEmpty() && mask.matches(row[2])) { "inventory: capability row" }
                capabilities += FileCapabilityRow(key(row[1]), row[2].drop(2).toULong(16))
            }
            "node" -> {
                require(row.size == 5) { "inventory: node row" }
                val key = key(row[1])
                val kind = requireNotNull(kinds[row[2]]) { "inventory: node kind" }
                require(row[3] == ABSENT || mask.matches(row[3])) { "inventory: capability mask" }
                nodes += VerifiedNode(key, kind, row[3].takeIf { it != ABSENT }?.drop(2)?.toULong(16))
                if (kind == Kind.REGULAR) {
                    require(sha256.matches(row[4]) && digests.put(key, row[4]) == null) { "inventory: content digest" }
                } else if (kind == Kind.SYMLINK && version != VERSION) {
                    val value = row[4].removePrefix(LINK)
                    require(row[4].startsWith(LINK) && target.matches(value) && targets.put(key, value) == null) { "inventory: link target" }
                } else require(row[4] == ABSENT) { "inventory: digest of a non-file" }
            }
            else -> throw IllegalArgumentException("inventory: unknown row")
        }
        require(version == WITH_CAPABILITIES || (version == WITH_LINKS) == targets.isNotEmpty()) { "inventory: version without its links" }
        require((version == WITH_CAPABILITIES) == capabilities.isNotEmpty()) { "inventory: version without its capabilities" }
        return PaxStreamInventory(VerifiedInventory(binding, nodes, types, FileCapabilities(capabilities).takeIf { capabilities.isNotEmpty() }), digests, targets)
    }

    fun declarations(bytes: ByteArray): Declarations {
        val (binding, rows) = parse(bytes, DECLARATIONS, setOf(VERSION))
        return Declarations(binding, rows.map { row ->
            require(row.size == 6 && row.first() == "entry") { "declarations: entry row" }
            Declaration(key(row[1]), ImageAttributes(row[2], id(row[3]), id(row[4]), row[5].takeIf { it != ABSENT }))
        })
    }

    private fun hex(mask: ULong) = "0x" + mask.toString(16)
    private fun token(key: String) = key.ifEmpty { ROOT }
    // "" is not a legal spelling of the root, otherwise one node would have two spellings.
    private fun key(token: String) = if (token == ROOT) "" else token.also { require(it.isNotEmpty()) { "empty path" } }

    private fun id(value: String): Int? {
        if (value == ABSENT) return null
        require(decimal.matches(value)) { "declarations: numeric id" }
        return requireNotNull(value.toIntOrNull()) { "declarations: numeric id" }
    }

    private fun document(name: String, binding: Binding, version: String, rows: MutableList<List<String>>.() -> Unit): ByteArray {
        val body = buildList(rows)
        val all = listOf(listOf(name, version), listOf("layout", binding.layoutId),
            listOf("base", binding.baseArtifactSha256), listOf("partition", binding.partition)) +
            body + listOf(listOf("end", body.size.toString()))
        return all.joinToString("") { it.joinToString("\t", postfix = "\n") }.encodeToByteArray().also { check(it) }
    }

    private fun check(bytes: ByteArray) {
        require(bytes.size in 1..LIMIT && bytes.last() == 0x0a.toByte()) { "document size or termination" }
        require(bytes.all { it in 0x20..0x7e || it == 0x09.toByte() || it == 0x0a.toByte() }) { "document encoding" }
    }

    private fun parse(bytes: ByteArray, name: String, versions: Set<String>): Triple<Binding, List<List<String>>, String> {
        check(bytes)
        val rows = String(bytes, Charsets.US_ASCII).dropLast(1).split("\n").map { it.split("\t") }
        require(rows.size >= 5 && rows[0].size == 2 && rows[0][0] == name && rows[0][1] in versions) { "document name or version" }
        fun header(index: Int, label: String): String {
            require(rows[index].size == 2 && rows[index][0] == label) { "document $label" }
            return rows[index][1]
        }
        val binding = Binding(header(1, "layout"), header(2, "base"), header(3, "partition"))
        val body = rows.subList(4, rows.size - 1)
        // The count makes a file cut at a line boundary distinguishable from a complete one.
        require(rows.last() == listOf("end", body.size.toString())) { "document is truncated" }
        return Triple(binding, body, rows[0][1])
    }
}
