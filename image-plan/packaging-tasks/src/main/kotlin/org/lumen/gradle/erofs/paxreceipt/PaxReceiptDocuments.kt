// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxreceipt

import org.lumen.gradle.erofs.packwire.PACKWIRE_LAYOUT
import org.lumen.gradle.erofs.packwire.PackWirePlan

internal class PaxReceiptLayout(
    val modelId: String, val layoutId: String, val base: String, val partition: String,
    val fsConfigSha256: String, val fileContextsSha256: String, val plan: PackWirePlan,
)

/**
 * One expected archive position. [path] is "" for the partition root, [sha256] is set for a file, [target] for a link.
 * [capability] is the permitted mask, 0 for none.
 */
internal class PaxReceiptEntry(
    val path: String, val sha256: String?, val mode: String, val uid: Int, val gid: Int, val label: String, val target: String? = null,
    val capability: ULong = 0uL,
)

/**
 * Strict reader of the current side: inventory and declarations as written for /60, layout.txt and the record of /53.
 * Shares no code with /60 on purpose. Missing evidence is refused, never defaulted.
 */
internal object PaxReceiptDocuments {
    private const val ABSENT = "-"
    private const val MAX_ID = 2_097_151 // seven octal digits of the archive header
    private val ID = Regex("0|[1-9][0-9]{0,6}")
    private val MODE = Regex("[0-7]{4}")
    private val LINK = Regex("->([!-~]{1,4095})")
    private val MASK = Regex("0x([1-9a-f][0-9a-f]{0,10})")
    private const val CAPABILITIES = 41 // in Linux, so a mask has no bit from here on
    private val CONTEXT = Regex("[A-Za-z0-9_]+:[A-Za-z0-9_]+:([A-Za-z0-9_]+):[A-Za-z0-9_.,:-]+")
    private val REGEX_META = Regex("[\\\\.^$|?*+()\\[\\]{}]")

    /** No /60 document names the model. They all name this layout, and the plan says whether it is the one of the model. */
    fun layout(bytes: ByteArray, plan: PackWirePlan): PaxReceiptLayout {
        val fields = requireNotNull(PACKWIRE_LAYOUT.matchEntire(text(bytes))) { "Invalid layout record" }.groupValues.drop(1)
        plan.requireLayout(fields[0], fields[1], fields[2], fields[3])
        return PaxReceiptLayout(fields[0], fields[1], fields[2], fields[3], fields[4], fields[5], plan)
    }

    /** Expected positions in archive order. Both metadata files have to follow from the same documents. */
    fun entries(documents: Map<String, ByteArray>, layout: PaxReceiptLayout): List<PaxReceiptEntry> {
        val types = mutableSetOf<String>()
        val digests = sortedMapOf<String, String?>()
        val targets = mutableMapOf<String, String>()
        val reviewed = mutableMapOf<String, ULong>()
        for (row in rows("inventory", documents, layout)) when {
            row.size == 2 && row[0] == "type" -> types += row[1]
            row.size == 3 && row[0] == "capability" && digests.isEmpty() -> {
                val mask = MASK.matchEntire(row[2])?.groupValues?.get(1)?.toULong(16)
                require(mask != null && mask shr CAPABILITIES == 0uL) { "inventory: unsupported mask of a reviewed capability" }
                require(reviewed.put(path(row[1]), mask) == null) { "inventory: duplicate reviewed capability" }
            }
            row.size == 5 && row[0] == "node" -> {
                val path = path(row[1])
                require(path !in digests) { "inventory: duplicate path" }
                val permitted = reviewed[path]
                if (permitted == null) require(row[3] == "0x0") { "inventory: capability is unproven or unsupported" }
                else {
                    require(row[2] == "regular") { "inventory: reviewed capability of a node that is not a file" }
                    require(row[3] == "0x" + permitted.toString(16)) { "inventory: capability differs from its reviewed row" }
                }
                digests[path] = when (row[2]) {
                    "directory" -> null.also { require(row[4] == ABSENT) { "inventory: digest of a directory" } }
                    "regular" -> row[4].also { require(SHA256.matches(it)) { "inventory: missing content digest" } }
                    "symlink" -> null.also {
                        targets[path] = requireNotNull(LINK.matchEntire(row[4])) { "inventory: missing link target" }.groupValues[1]
                    }
                    else -> throw IllegalArgumentException("inventory: unsupported kind")
                }
            }
            else -> throw IllegalArgumentException("inventory: unknown row")
        }
        val version = version(text(documents.getValue("inventory")))
        require(version == "3" || targets.isEmpty() != (version == "2")) { "inventory: version without its links" }
        require(reviewed.isEmpty() != (version == "3")) { "inventory: version without its capabilities" }
        require(digests.keys.containsAll(reviewed.keys)) { "inventory: reviewed capability without its node" }
        // The rows of a document can only repeat a review. Which ones were reviewed is known from the plan alone.
        layout.plan.requireCapabilities("inventory", reviewed)
        val declared = mutableMapOf<String, PaxReceiptEntry>()
        for (row in rows("declarations", documents, layout)) {
            require(row.size == 6 && row[0] == "entry") { "declarations: unknown row" }
            val path = path(row[1])
            require(MODE.matches(row[2]) && row.subList(3, 5).all { ID.matches(it) && it.toInt() <= MAX_ID }) {
                "declarations: missing or unsupported owner or mode"
            }
            require(CONTEXT.matchEntire(row[5])?.groupValues?.get(1) in types) { "declarations: missing or unresolved label" }
            val entry = PaxReceiptEntry(path, digests[path], row[2], row[3].toInt(), row[4].toInt(), row[5], targets[path], reviewed[path] ?: 0uL)
            require(declared.put(path, entry) == null) { "declarations: duplicate path" }
        }
        require(declared.keys == digests.keys) { "inventory and declarations list different entries" }
        require("" in digests && digests[""] == null && "" !in targets) { "inventory: missing partition root" }

        val entries = digests.keys.map(declared::getValue)
        requireMetadata("fs_config", documents, layout.fsConfigSha256, entries) {
            "${full(it, layout)} ${it.uid} ${it.gid} ${it.mode} capabilities=0x${it.capability.toString(16)}\n"
        }
        requireMetadata("file_contexts", documents, layout.fileContextsSha256, entries) {
            val pattern = REGEX_META.replace(full(it, layout)) { meta -> "\\" + meta.value }
            "/$pattern\\z ${if (it.target != null) "-l" else if (it.sha256 == null) "-d" else "--"} ${it.label}\n"
        }
        return entries
    }

    /**
     * /53 listed and digested the physical tree on its own, so an inventory that is out of date fails here.
     * Only the fields used are read; the record has more of them.
     */
    fun requirePackwire(bytes: ByteArray, layout: PaxReceiptLayout, entries: List<PaxReceiptEntry>, epochSeconds: Long) {
        val record = text(bytes)
        require(record.endsWith('\n')) { "packwire record is incomplete" }
        val fields = record.dropLast(1).split('\n').groupBy({ it.substringBefore('=') }, { it.substringAfter('=', "") })
        val expected = mapOf(
            "schema" to "packwire-v1", "layoutId" to layout.layoutId, "baseArtifactSha256" to layout.base,
            "partition" to layout.partition, "treeSha256" to treeDigest(entries), "entries" to "${entries.size}",
            "epochSeconds" to "$epochSeconds", "fsConfigSha256" to layout.fsConfigSha256, "fileContextsSha256" to layout.fileContextsSha256,
            "modelId" to layout.modelId,
        ) + listOfNotNull(layout.plan.capabilitiesSha256?.let { "capabilitiesSha256" to it })
        for ((name, value) in expected) require(fields[name] == listOf(value)) { "packwire record '$name' does not match the current input" }
    }

    /** The treeSha256 of /53, calculated from the inventory: preorder, siblings sorted by name. */
    private fun treeDigest(entries: List<PaxReceiptEntry>): String = sha256(
        entries.sortedBy { it.path.replace('/', Char(0)) }.joinToString("", prefix = "erofs-neutral-v1\n") {
            if (it.target != null) "L\t${it.path}\t${it.target}\n"
            else if (it.sha256 == null) "D\t${it.path.ifEmpty { "." }}\n" else "F\t${it.path}\t${it.sha256}\n"
        }.encodeToByteArray()
    )

    private fun requireMetadata(name: String, documents: Map<String, ByteArray>, digest: String,
                                entries: List<PaxReceiptEntry>, line: (PaxReceiptEntry) -> String) {
        val bytes = documents.getValue(name)
        require(sha256(bytes) == digest) { "$name does not belong to the layout record" }
        require(text(bytes) == entries.joinToString("", transform = line)) { "$name does not follow from the current inventory" }
    }

    private fun full(entry: PaxReceiptEntry, layout: PaxReceiptLayout) =
        if (entry.path.isEmpty()) layout.partition else "${layout.partition}/${entry.path}"

    /** The rows between the header, which has to name the layout of /53, and the closing row count. */
    private fun rows(name: String, documents: Map<String, ByteArray>, layout: PaxReceiptLayout): List<List<String>> {
        val lines = text(documents.getValue(name)).split('\n')
        // Version 2 is the inventory with link targets, version 3 the one with reviewed capabilities; the caller checks that it has some.
        val version = if (name == "inventory") version(lines.first()) else "1"
        val header = listOf("paxstream-$name\t$version", "layout\t${layout.layoutId}", "base\t${layout.base}", "partition\t${layout.partition}")
        header.forEachIndexed { index, line ->
            require(lines.getOrNull(index) == line) { "$name '${line.substringBefore('\t')}' does not match the layout record" }
        }
        require(lines.size >= 6 && lines.last().isEmpty() && lines[lines.size - 2] == "end\t${lines.size - 6}") { "$name is incomplete" }
        return lines.subList(4, lines.size - 2).map { it.split('\t') }
    }

    /** "1" for anything unknown, which then differs from the first line. */
    private fun version(inventory: String): String =
        inventory.substringBefore('\n').substringAfterLast('\t').takeIf { it == "2" || it == "3" } ?: "1"

    /** The key rules of /36. "." is the only spelling of the root. */
    private fun path(token: String): String {
        if (token == ".") return ""
        require(token.all { it in '!'..'~' && it != '#' && it != '\\' } &&
            token.split('/').none { it.isEmpty() || it == "." || it == ".." }) { "unsupported path" }
        return token
    }

    // One character per byte: a foreign byte stays visible to every comparison.
    private fun text(bytes: ByteArray) = bytes.toString(Charsets.ISO_8859_1)
}
