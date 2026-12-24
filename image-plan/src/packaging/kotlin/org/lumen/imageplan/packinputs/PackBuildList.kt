// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.digest
import org.lumen.imageplan.dirpolicy.dirPolicyKey
import org.lumen.imageplan.packinputs.PackInputsIssue.*

/** One file or link of the list. [name] is its place on the device and [line] the one that says so. */
internal class PackInstalled(val name: String, val size: Long, val sha256: String, val line: Int)

/**
 * The list of installed files that the Android build writes for its system directory (installed-files.json). It is made from
 * the staged files and not from the image, so it can confirm what an inventory of the finished image only says about itself.
 *
 * Only the text of that tool is read, line by line, with one line end after the last bracket or none. The three fields have
 * this order, and the digest of a link is the one of its target text:
 *
 *     [
 *       {
 *         "SHA256": "64 lowercase digits",
 *         "Name": "/system/etc/hosts",
 *         "Size": 56
 *       }
 *     ]
 *
 * This is no JSON reader. Another text is refused even if it means the same, and nothing is skipped or converted.
 */
internal class PackBuildList private constructor(val sha256: String, val rows: List<PackInstalled>) {
    companion object {
        const val MAX_BYTES = 32 shl 20
        const val MAX_ROWS = PackBase.MAX_NODES
        /** The longest path of an inventory with "/system/" before it. */
        const val MAX_NAME = PackBase.MAX_PATH + 8
        /** The line of the longest name: four spaces, the field with its colon and space, two quotes and a comma. */
        const val MAX_LINE = 4 + 8 + 2 + MAX_NAME + 1

        private val sum = Regex("\"[0-9a-f]{64}\"")
        private val size = Regex("0|[1-9][0-9]{0,18}")

        /** [expected] is the digest that the records name. A list with another one is not even looked into. [what] is how a refusal calls it. */
        fun read(path: Path, expected: String, what: String = "build list"): PackBuildList {
            demand(Files.exists(path, NOFOLLOW_LINKS), MISSING, what)
            demand(Files.isRegularFile(path, NOFOLLOW_LINKS), NOT_A_FILE, what)
            val bytes = Files.newInputStream(path, NOFOLLOW_LINKS).use { it.readNBytes(MAX_BYTES + 1) }
            demand(bytes.size <= MAX_BYTES, LIMIT, "$what has more than $MAX_BYTES bytes")
            val found = digest(bytes)
            demand(found == expected, LIST_DIGEST, "$what is not the one that origin.tsv names")
            // Every form below is ASCII, so any other byte is refused where it stands.
            return PackBuildList(found, rows(bytes.toString(Charsets.ISO_8859_1), what))
        }

        private fun rows(text: String, what: String): List<PackInstalled> {
            val lines = text.splitToSequence('\n').iterator()
            var line = 0
            fun next(): String {
                val more = if (lines.hasNext()) lines.next() else ""
                demand(more.isNotEmpty() || lines.hasNext(), LIST_END, "$what ends before its last bracket")
                line++
                demand(more.length <= MAX_LINE, LIMIT, "$what line $line has more than $MAX_LINE characters")
                return more
            }
            fun one(vararg forms: String): String = next().also { demand(it in forms, LIST_FORM, "$what line $line has another form") }
            /** The value of one field as it is written. Every field but the last one of a row has a comma. */
            fun field(name: String, last: Boolean = false): String {
                val start = "    \"$name\": "
                val whole = next()
                demand(whole.startsWith(start), LIST_FIELD, "$what line $line needs the field $name")
                demand(whole.endsWith(',') != last, LIST_FIELD, "$what line $line ${if (last) "has a field after" else "has no field after"} $name")
                return whole.substring(start.length, whole.length - if (last) 0 else 1)
            }
            val rows = mutableListOf<PackInstalled>()
            val names = mutableSetOf<String>()
            one("[")
            do {
                one("  {")
                demand(rows.size < MAX_ROWS, LIMIT, "$what has more than $MAX_ROWS rows")
                val sha256 = field("SHA256").also { demand(sum.matches(it), VALUE, "$what line $line SHA256") }.trim('"')
                val quoted = field("Name")
                val name = quoted.removeSurrounding("\"")
                demand(quoted.length == name.length + 2 && '"' !in name && name.startsWith('/') && PackBase.path.matches(name.drop(1)) &&
                    PackBase.direct(name), VALUE, "$what line $line Name")
                demand(names.add(name), DUPLICATE, "$what line $line", name)
                val at = line
                val length = field("Size", last = true).takeIf(size::matches)?.toLongOrNull() ?: throw PackInputsRefused(VALUE, "$what line $line Size")
                rows += PackInstalled(name, length, sha256, at)
            } while (one("  },", "  }").endsWith(','))
            one("]")
            demand(!lines.hasNext() || lines.next().isEmpty() && !lines.hasNext(), LIST_END, "$what goes on after its last bracket")
            return rows
        }
    }
}

/**
 * What stands behind an inventory: [files] and [links] of the list [sha256], and [named] files with evidence of their own.
 */
internal class PackCovered(val sha256: String, val files: Int, val links: Int, val named: Int)

/**
 * Compares the inventory with the list in [path], in both directions. Every row of the list belongs to a file with its size and
 * digest or to a link with that target. A regular file that the list does not have needs a row of its own in origin.tsv.
 * The size of a link is not compared, its text is. Directories, modes, owners, labels, capabilities and the links that the
 * list does not have stay as they are recorded: no document of the build is read for them.
 * In a restored stage [path] is the restored list. It needs a row for every name that the run itself left in writing.
 */
internal fun PackBase.covered(path: Path): PackCovered {
    val (kind, what) = if (restored == null) PackBase.BUILD_LIST to "build list" else PackRestored.LIST to "restored list"
    val list = PackBuildList.read(path, evidence.single { it.name == kind }.sha256, what)
    // The list has places on the device, where the system directory is always /system. One that is not below it keeps its
    // first slash, and no path of an inventory has one.
    val above = "/"
    val known = recorded.associateBy { it.path }
    val listed = mutableSetOf<String>()
    var links = 0
    for (row in list.rows) {
        val where = "$what line ${row.line}"
        val name = row.name.removePrefix(above)
        val node = known[name] ?: throw PackInputsRefused(LIST_NODE_MISSING, "$where names something that inventory.tsv does not have", row.name)
        when (val payload = node.node.payload) {
            Payload.Directory -> throw PackInputsRefused(LIST_NODE_KIND, "$where names a directory of inventory.tsv", name)
            is Payload.Regular -> demand(row.size == payload.length && row.sha256 == payload.sha256, LIST_FILE_DIFFERENT, "$where has another content than inventory.tsv", name)
            is Payload.Symlink -> {
                demand(row.sha256 == digest(payload.target), LIST_LINK_DIFFERENT, "$where is not the target of the link in inventory.tsv", name)
                links++
            }
        }
        listed += name
    }
    val named = mutableSetOf<String>()
    for ((index, entry) in evidence.withIndex()) {
        if (!entry.name.startsWith(PackBase.OWN_EVIDENCE)) continue
        val where = "origin.tsv line ${index + PackBase.EVIDENCE_LINE}"
        val name = entry.name.removePrefix(PackBase.OWN_EVIDENCE)
        val file = known[name]?.node?.payload as? Payload.Regular ?: throw PackInputsRefused(EVIDENCE_FILE_MISSING, "$where is about no file of inventory.tsv", name)
        demand(name !in listed, EVIDENCE_FILE_LISTED, "$where is about a file that the $what has", name)
        demand(entry.sha256 == file.sha256, EVIDENCE_FILE_DIFFERENT, "$where has another content than inventory.tsv", name)
        named += name
    }
    for ((index, entry) in recorded.withIndex()) demand(entry.node.payload !is Payload.Regular || entry.path in listed || entry.path in named, LIST_FILE_MISSING,
        "inventory.tsv line ${index + 2} is a file without a row in the $what or evidence of its own", entry.path)
    restored?.names?.map { dirPolicyKey(PackBase.ROOT.prefix, it) }?.firstOrNull { it !in listed }?.let { throw PackInputsRefused(LIST_NAME_MISSING, "$what has no row for a name of ${PackRestored.NAMES}", it) }
    return PackCovered(list.sha256, listed.size - links, links, named.size)
}
