// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.privacy

import java.io.File
import java.nio.file.Files
import org.lumen.kt.Io
import org.lumen.kt.Kt
import org.lumen.kt.ToolError
import org.lumen.kt.Tree
import org.lumen.kt.UsageError
import org.lumen.privacy.LumenServers

/**
 * kt net-endpoints: every network address Lumen code names is a row of the published list docs/privacy/endpoints.tsv
 * (the privacy page), with what it is for, what is sent and the switch that stops it.
 *
 *   kt net-endpoints [--root GSI] check   the guard (./gradlew :kt:guardNetEndpoints, part of ./gradlew guards)
 *   kt net-endpoints [--root GSI] list    every address found: host, then the files that name it
 *
 * Lumen code = the tracked files under apps/, platform/, vendors/ and devices/ (sources, scripts, init files, assets,
 * model data), not tests, third-party trees, patches of third-party code, the SDK jars or Markdown. An address is the
 * host of an http(s) URL in a file (a name with a dot and a top-level label of letters, or an IPv4 address). The guard
 * is red when
 *  - a host of Lumen code has no row (a new call nobody listed);
 *  - a row's host is named by no file any more (the list only holds what the code names, and what Lumen Installer calls
 *    from its own repository, which the row says);
 *  - a row of a Lumen server (maintainer lumen, kind out) is not cut by the switch "No contact with Lumen servers"
 *    (lumen-privacy LumenServers.isLumen of its host and path) or its switch column names neither no_contact nor
 *    stock_side (only Lumen Installer calls it, on the stock system, where no Lumen setting exists);
 *  - a row is cut by that switch but is not marked owner lumen (the published list would hide one of our servers);
 *  - a domain of LumenServers.DOMAINS has no row;
 *  - any tracked file of the tree, by its path or its content, names a domain that Lumen gave up (RetiredNames).
 * Rows of kind listen (a port the projector listens on) are the list's part for the listeners: not found in URLs.
 */
object NetEndpoints {
    const val USAGE = "usage: kt net-endpoints [--root GSI] (check | list)"
    const val TABLE = "docs/privacy/endpoints.tsv"
    val ROOTS = listOf("apps", "platform", "vendors", "devices")
    val KINDS = setOf("out", "ref", "build", "local", "listen")
    val OWNERS = setOf("lumen", "vendor", "third", "user")
    private const val NO_CONTACT = "no_contact"
    /** a switch word of a Lumen server only Lumen Installer calls, on the stock system (no Lumen setting exists there) */
    private const val STOCK_SIDE = "stock_side"
    /** the start of the column where of an address that only the code of Lumen Installer names */
    private const val INSTALLER = "Lumen Installer, a repository of its own"
    /** a file with a NUL byte in its first SNIFF bytes is binary (git's own test, 8000 bytes, fits in it) */
    private const val SNIFF = 8192
    private val URL = Regex("""https?://([A-Za-z0-9.-]+)""")
    private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")
    private val TLD = Regex("""[a-z]{2,}""")

    /** One row of the table. */
    data class Row(val line: Int, val host: String, val path: String, val kind: String, val owner: String,
                   val switch: String, val purpose: String, val payload: String, val where: String)

    fun main(args: List<String>, io: Io): Int {
        var root = Kt.defaultRoot()
        val rest = ArrayList<String>()
        var i = 0
        while (i < args.size) {
            if (args[i] == "--root") {
                root = File(args.getOrNull(i + 1) ?: throw UsageError(USAGE, "--root needs a folder"))
                i += 2
            } else {
                rest.add(args[i++])
            }
        }
        if (rest.size != 1) throw UsageError(USAGE, "one command: check or list")
        val found = scan(root, files(root))
        return when (rest[0]) {
            "check" -> {
                val errors = ArrayList<String>()
                val rows = rows(File(root, TABLE).readText(), errors)
                errors.addAll(check(found, rows))
                errors.addAll(RetiredNames.inTree(root))
                for (e in errors) io.out.println("net-endpoints: RED $e")
                if (errors.isEmpty()) {
                    io.out.println("net-endpoints: ok (${found.size} hosts in Lumen code, every one a row of $TABLE, " +
                        "${rows.size} rows)")
                }
                if (errors.isEmpty()) 0 else 1
            }
            "list" -> {
                for ((h, fs) in found.toSortedMap()) io.out.println("$h\t${fs.sorted().joinToString(" ")}")
                0
            }
            else -> throw UsageError(USAGE, "unknown net-endpoints command ${rest[0]}")
        }
    }

    /** The tracked files of Lumen code (relative paths). */
    fun files(root: File): List<String> =
        Tree.git(root, "ls-files", "-z", "--", *ROOTS.toTypedArray()).split('\u0000').filter { it.isNotEmpty() && lumenCode(it) }

    /** Is this tracked path Lumen code the guard reads. */
    fun lumenCode(path: String): Boolean {
        val parts = path.split('/')
        if (parts.dropLast(1).any { it == "test" || it == "tests" || it == "third_party" || it == "patches" }) return false
        if (path.startsWith("apps/sdk/")) return false
        return !path.endsWith(".md")
    }

    /**
     * line(index, text) for every line of a text file, read as a stream: any size, nothing held but one line. A file
     * with a NUL byte in its first SNIFF bytes is binary and not read (RetiredNames reads those); a missing file has no lines.
     */
    fun eachTextLine(f: File, line: (Int, String) -> Unit) {
        // only a file that is truly not there (ENOENT: deleted from the checkout) or no regular file has no lines; a file
        // or folder that cannot be looked at or read (no permission, an I/O error, ...) stops the guard red
        try {
            val a = try {
                Files.readAttributes(f.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java)
            } catch (x: java.nio.file.NoSuchFileException) {
                return
            }
            if (!a.isRegularFile) return
            f.inputStream().buffered(1 shl 16).use { s ->
                s.mark(SNIFF)
                val head = ByteArray(SNIFF)
                var got = 0
                while (got < SNIFF) {
                    val r = s.read(head, got, SNIFF - got)
                    if (r < 0) break
                    got += r
                }
                for (i in 0 until got) if (head[i] == 0.toByte()) return
                s.reset()
                s.bufferedReader(Charsets.UTF_8).useLines { lines -> lines.forEachIndexed(line) }
            }
        } catch (x: java.io.IOException) {
            throw ToolError("net-endpoints: ${f.path} cannot be read ($x), so it is not proven clean")
        }
    }

    /** host -> the files that name it, over the given files of the tree (binary files skipped, text of any size read). */
    fun scan(root: File, files: List<String>): Map<String, Set<String>> {
        val out = HashMap<String, MutableSet<String>>()
        for (p in files) {
            eachTextLine(File(root, p)) { _, text ->
                for (m in URL.findAll(text)) {
                    val h = host(m.groupValues[1]) ?: continue
                    out.getOrPut(h) { HashSet() }.add(p)
                }
            }
        }
        return out
    }

    /** The host of a URL's authority as the guard counts it, null for no real host (a placeholder, a pattern). */
    fun host(raw: String): String? {
        val h = raw.trimEnd('.', '-').lowercase()
        if (IPV4.matches(h)) return h
        if (!h.contains('.')) return null
        return if (TLD.matches(h.substringAfterLast('.'))) h else null
    }

    /** The rows of the table text; format faults go to errors. */
    fun rows(text: String, errors: MutableList<String>): List<Row> {
        val rows = ArrayList<Row>()
        for ((n, line) in text.lines().withIndex()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val c = line.split('\t')
            if (c.size != 8 || c.any { it.isBlank() }) {
                errors.add("$TABLE:${n + 1}: 8 tab-separated columns, none empty (host path kind maintainer switch purpose payload where)")
                continue
            }
            val r = Row(n + 1, c[0].trim(), c[1].trim(), c[2].trim(), c[3].trim(), c[4].trim(), c[5].trim(), c[6].trim(), c[7].trim())
            if (r.kind !in KINDS) errors.add("$TABLE:${r.line}: kind ${r.kind} is not one of ${KINDS.sorted()}")
            if (r.owner !in OWNERS) errors.add("$TABLE:${r.line}: owner ${r.owner} is not one of ${OWNERS.sorted()}")
            if (r.kind != "listen" && host(r.host) != r.host) errors.add("$TABLE:${r.line}: ${r.host} is not a host name")
            if (r.kind != "listen" && r.path != "-" && !r.path.startsWith("/")) errors.add("$TABLE:${r.line}: path ${r.path} is - or starts with /")
            rows.add(r)
        }
        return rows
    }

    /** The guard's findings over what the code names and the rows, empty = green. */
    fun check(found: Map<String, Set<String>>, rows: List<Row>): List<String> {
        val errors = ArrayList<String>()
        val listed = rows.filter { it.kind != "listen" }.map { it.host }.toSet()
        for ((h, fs) in found.toSortedMap()) {
            if (h !in listed) {
                errors.add("$h (named in ${fs.sorted().take(3).joinToString(", ")}${if (fs.size > 3) " and ${fs.size - 3} more" else ""}) " +
                    "has no row in $TABLE: add it with its purpose, payload and switch")
            }
        }
        for (r in rows) {
            if (r.kind == "listen") continue
            if (r.host !in found && !r.where.startsWith(INSTALLER)) errors.add("$TABLE:${r.line}: no Lumen code names ${r.host} any more: remove the row")
            val url = "https://" + r.host + (if (r.path == "-") "/" else r.path)
            val cut = LumenServers.isLumen(url)
            if (r.owner == "lumen" && r.kind == "out") {
                if (!cut) errors.add("$TABLE:${r.line}: ${r.host}${if (r.path == "-") "" else r.path} is a Lumen server " +
                    "but No contact (lumen-privacy LumenServers) does not cut it")
                if (!r.switch.contains(NO_CONTACT) && !r.switch.contains(STOCK_SIDE)) {
                    errors.add("$TABLE:${r.line}: a Lumen server's switch names $NO_CONTACT (or $STOCK_SIDE: only Lumen " +
                        "Installer on the stock system calls it)")
                }
            }
            if (cut && r.kind == "out" && r.owner != "lumen") {
                errors.add("$TABLE:${r.line}: ${r.host} is cut by No contact (LumenServers) but its row says owner ${r.owner}")
            }
        }
        for (d in LumenServers.DOMAINS) {
            if (rows.none { it.owner == "lumen" && (it.host == d || it.host.endsWith(".$d")) }) {
                errors.add("LumenServers.DOMAINS names $d but $TABLE has no row of it")
            }
        }
        return errors
    }
}
