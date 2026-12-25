// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.privacy

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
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
 *  - any tracked path of the tree (code, tests, data, docs, the published list, the catalog inputs, binary files and
 *    symbolic links too) names a RETIRED domain: by its path or a symbolic link's
 *    target (raw bytes, any case, anywhere in it, separators read as dots), its content in the index (read by git) and
 *    in the working tree (read from the file system, whatever git's index flags say), searched by bytes in the forms
 *    of retiredPattern, also with NUL bytes dropped (UTF-16) and inside gzip, zip, tar and PNG text (retiredInTree);
 *    content in a packed format the guard cannot open, a broken or cut archive and any failure of git there are red;
 *  - a tracked path of Lumen code has a name that is no valid UTF-8 (the address scan could not open it).
 * Rows of kind listen (a port the projector listens on) are the list's part for the listeners: not found in URLs.
 *
 * Threat model of the RETIRED search (decided 2026-12-16): it stops an ACCIDENTAL return of a retired domain: a copy-paste, an old doc or config, a generated file, an archive or an image checked in, a
 * path named after it. It is not a defence against a deliberate obfuscator with commit rights. Known limits, out of
 * scope: a name built at run time from pieces, encryption or a home-made encoding, base64 or hex of the name written
 * in mixed case (the all-lower- and all-upper-case forms are searched, retiredPattern), a compressed
 * stream in a format the guard neither opens nor knows (it knows the ones packed() lists), a pre-POSIX tar without
 * the ustar magic (its member names are searched as bytes only).
 */
object NetEndpoints {
    const val USAGE = "usage: kt net-endpoints [--root GSI] (check | list)"
    const val TABLE = "docs/privacy/endpoints.tsv"
    val ROOTS = listOf("apps", "platform", "vendors", "devices")
    val KINDS = setOf("out", "ref", "build", "local", "listen")
    val OWNERS = setOf("lumen", "vendor", "third", "user")
    /**
     * The retired domains as stored here: each letter rotated by 13 (rot13, a letter-for-letter reversible code; dots
     * and other characters stay), so that not even this guard spells a name it forbids. A name is decoded once, by
     * unrot, and searched in every form of retiredPattern; the test builds its probe strings from the same value.
     */
    private val RETIRED_ENCODED = listOf("cebzcg.nm")

    /** TEXT with every ASCII letter rotated by 13 (its own inverse: unrot(unrot(x)) == x) */
    fun unrot(text: String): String = text.map { c ->
        when (c) {
            in 'a'..'z' -> 'a' + (c - 'a' + 13) % 26
            in 'A'..'Z' -> 'A' + (c - 'A' + 13) % 26
            else -> c
        }
    }.joinToString("")

    /**
     * Domains Lumen used once and gave up (2026-12-16: the test domain of the first builds; every Lumen server is
     * a name under lumen-os.net). Builds already shipped call it, some as their only address (no unit can be told to
     * forget it), so the server keeps answering it as an alias with no end date. No file of this tree may name it, this
     * guard and its test included: the names are decoded from RETIRED_ENCODED.
     */
    val RETIRED: List<String> = RETIRED_ENCODED.map { unrot(it) }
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
                errors.addAll(undecodableNames(root))
                errors.addAll(retiredInTree(root))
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
     * with a NUL byte in its first SNIFF bytes is binary and not read (the address scan only: the RETIRED domain is
     * searched in every file by bytes, eachByteLine); a missing file has no lines.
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

    /**
     * The ways a file writes the dot between two labels of a domain: itself, escaped for a regex or a string (any number
     * of backslashes), in brackets, percent-, hex-, Unicode- or HTML-encoded, or spelled out ("[dot]", "(dot)").
     */
    private const val DOT = """(?:\.|\\{1,4}\.|\[\.\]|\(\.\)|%2e|\\{1,2}x2e|\\{1,2}u002e|&#0{0,4}46;|&#x0{0,4}2e;|""" +
        """\s{0,2}[\[(]dot[\])]\s{0,2})"""

    /**
     * The base64 text the bytes of D alone decide, at each of the three offsets D can start at in a base64 stream, in
     * the standard and the URL-safe alphabet (the characters that also hold bits of the neighbours are left out).
     */
    fun base64Cores(d: String): List<String> {
        val w = d.toByteArray(Charsets.US_ASCII)
        val out = LinkedHashSet<String>()
        for (k in 0..2) {
            val enc = java.util.Base64.getEncoder().withoutPadding().encodeToString(ByteArray(k) + w)
            val core = enc.substring((8 * k + 5) / 6, 8 * (k + w.size) / 6)
            out.add(core)
            out.add(core.replace('+', '-').replace('/', '_'))
        }
        return out.toList()
    }

    /** the name D written all in lower case and all in upper case (the forms hex and base64 are searched in) */
    private fun cases(d: String) = listOf(d.lowercase(), d.uppercase()).distinct()

    /**
     * Each domain of DOMAINS in the forms files write a name in, case-insensitive: as a whole name (also below it, never
     * inside a longer one) with any DOT form between its labels or the DNS wire form (each label after its length
     * byte), the name's labels in reverse order (a Java or Android package), its bytes as hex, and its base64
     * (case-sensitive: base64Cores), these two of the name in lower and in upper case. BOUNDED = false: the forward
     * forms only, wherever they stand, also inside a longer word (pathNamesRetired: a path naming it in any way is red).
     */
    fun retiredPattern(domains: List<String>, bounded: Boolean = true): Regex {
        val names = ArrayList<String>()
        val raw = ArrayList<String>()
        val b64 = ArrayList<String>()
        for (d in domains) {
            val labels = d.lowercase().split('.')
            val fwd = StringBuilder(Regex.escape(labels[0]))
            for (l in labels.drop(1)) {
                fwd.append("(?:").append(DOT).append("|").append("\\x%02x".format(l.length)).append(")")
                fwd.append(Regex.escape(l))
            }
            names.add(fwd.toString())
            if (!bounded) continue
            names.add(labels.reversed().joinToString(DOT) { Regex.escape(it) })
            for (c in cases(d)) {
                raw.add(c.toByteArray(Charsets.US_ASCII).joinToString("") { "%02x".format(it) })
                b64.addAll(base64Cores(c).map { Regex.escape(it) })
            }
        }
        if (!bounded) return Regex(names.joinToString("|"), RegexOption.IGNORE_CASE)
        // a name starts after a character that cannot be in one, or after an escaped one (%2F, \x2f, \u002f)
        val start = """(?:(?<![A-Za-z0-9-])|(?<=%[0-9A-Fa-f]{2})|(?<=\\x[0-9A-Fa-f]{2})|(?<=\\u[0-9A-Fa-f]{4}))"""
        return Regex(start + "(?:" + names.joinToString("|") + ")(?![A-Za-z0-9-])|" + raw.joinToString("|") +
            "|(?-i:" + b64.joinToString("|") + ")", RegexOption.IGNORE_CASE)
    }

    /** A RETIRED domain in any form of retiredPattern. */
    private val RETIRED_RX = retiredPattern(RETIRED)
    /** A RETIRED domain anywhere in a path, also inside a longer word (a backup-<name>-copy folder). */
    private val RETIRED_IN_PATH = retiredPattern(RETIRED, bounded = false)

    /**
     * Literals one of which every match of retiredPattern(DOMAINS) holds: the longest label of each domain and its hex
     * (any case: first), and the base64 cores (as they are: second). A text holding none has no match, so the
     * expensive pattern only runs where one of them is.
     */
    fun anchors(domains: List<String>): Pair<List<String>, List<String>> {
        val ci = ArrayList<String>()
        val cs = ArrayList<String>()
        for (d in domains) {
            ci.add(d.lowercase().split('.').maxByOrNull { it.length }!!)
            ci.add(d.lowercase().toByteArray(Charsets.US_ASCII).joinToString("") { "%02x".format(it) })
            ci.add(d.uppercase().toByteArray(Charsets.US_ASCII).joinToString("") { "%02x".format(it) })
            for (c in cases(d)) cs.addAll(base64Cores(c))
        }
        return ci to cs
    }

    private val RETIRED_ANCHORS = anchors(RETIRED)

    /** may TEXT hold a match of RETIRED_RX (false = surely not) */
    private fun mayNameRetired(text: String): Boolean {
        if (RETIRED_ANCHORS.second.any { text.contains(it) }) return true
        val lower = text.lowercase()
        return RETIRED_ANCHORS.first.any { lower.contains(it) }
    }
    /** the mode of a submodule entry: a commit of another repository, no blob of this one */
    private const val GITLINK = "160000"
    /** the mode of a symbolic link: its blob is the link's target, a path */
    private const val SYMLINK = "120000"
    /** the longest link target the guard takes for one (far above PATH_MAX); a longer one is red */
    private const val LINK_MAX = 1 shl 16

    /** Any failure of git while the guard reads the tree: the guard is red then, never green for lack of an answer. */
    class GitFailed(message: String) : Exception(message)

    /**
     * One entry of a git index (git ls-files -s -z): its mode, the object id of its content and its path exactly as
     * git keeps it, bytes, never decoded (a name that is no valid UTF-8 has no String that opens it).
     */
    class Entry(val mode: String, val sha: String, val path: ByteArray) {
        /** the path for a message: as is when it is plain UTF-8, else in quotes with octal escapes (like git) */
        val shown: String get() = shown(path)
    }

    /** a path of raw bytes for a message: UTF-8 text without control characters as is, else C-quoted (git's style) */
    fun shown(path: ByteArray): String {
        val text = try {
            Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(path)).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            null
        }
        if (text != null && text.none { it < ' ' || it == '\u007f' } && !text.startsWith("\"")) return text
        val b = StringBuilder("\"")
        for (x in path) {
            val c = x.toInt() and 0xff
            when {
                c == '"'.code -> b.append("\\\"")
                c == '\\'.code -> b.append("\\\\")
                c == '\t'.code -> b.append("\\t")
                c == '\n'.code -> b.append("\\n")
                c in 0x20..0x7e -> b.append(c.toChar())
                else -> b.append('\\').append(Integer.toOctalString(c).padStart(3, '0'))
            }
        }
        return b.append('"').toString()
    }

    /** git -C ROOT ARGS with ENV: its standard output; GitFailed on a non-zero exit. */
    private fun git(root: File, env: Map<String, String>, vararg args: String): ByteArray {
        val r = Tree.exec(listOf("git", "-C", root.path) + args, null, env)
        if (r.rc != 0) throw GitFailed("git ${args.joinToString(" ")} exited ${r.rc}: ${String(r.err, Charsets.UTF_8).trim()}")
        return r.out
    }

    /** Every entry of the index git -C ROOT reads under ENV (all stages), in git's order (by path bytes). */
    fun entries(root: File, env: Map<String, String> = emptyMap()): List<Entry> {
        val out = git(root, env, "ls-files", "-s", "-z")
        val list = ArrayList<Entry>()
        var i = 0
        while (i < out.size) {
            var end = i
            while (end < out.size && out[end] != 0.toByte()) end++
            if (end == out.size) throw GitFailed("git ls-files -s -z: a record without its NUL end")
            var tab = i
            while (tab < end && out[tab] != '\t'.code.toByte()) tab++
            val meta = String(out, i, tab - i, Charsets.US_ASCII).split(' ')
            if (tab == end || meta.size != 3 || !meta[0].matches(Regex("[0-7]{6}")) ||
                !meta[1].matches(Regex("[0-9a-f]{40}|[0-9a-f]{64}"))) {
                throw GitFailed("git ls-files -s -z: a record of an unknown form: ${shown(out.copyOfRange(i, end))}")
            }
            list.add(Entry(meta[0], meta[1], out.copyOfRange(tab + 1, end)))
            i = end + 1
        }
        return list
    }

    /** the charset the JVM turns a file name into bytes with (sun.jnu.encoding: the locale's; UTF-8 on the hosts) */
    private val NAME_CHARSET: java.nio.charset.Charset =
        try {
            java.nio.charset.Charset.forName(System.getProperty("sun.jnu.encoding"))
        } catch (e: Exception) {
            Charsets.UTF_8
        }

    /**
     * The name that opens the tracked path PATH (raw bytes) in the working tree, null when no Java name maps to exactly
     * these bytes (not valid in NAME_CHARSET): such a path cannot be read there by name.
     */
    fun openable(path: ByteArray): String? {
        val s = try {
            NAME_CHARSET.newDecoder().decode(java.nio.ByteBuffer.wrap(path)).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            return null
        }
        return if ('\u0000' !in s && s.toByteArray(NAME_CHARSET).contentEquals(path)) s else null
    }

    /**
     * Does the path PATH (raw bytes) name a RETIRED domain: anywhere in it, also inside a longer word
     * (a backup-<name>-copy folder), in any case, as it is or with its separators / and \ read as dots, or in any other form
     * of retiredPattern.
     */
    fun pathNamesRetired(path: ByteArray): Boolean {
        val s = String(path, Charsets.ISO_8859_1)
        val dotted = s.replace('/', '.').replace('\\', '.')
        return RETIRED_IN_PATH.containsMatchIn(dotted) || RETIRED_RX.containsMatchIn(s) || RETIRED_RX.containsMatchIn(dotted)
    }

    /** Content the guard cannot search (a compression it cannot undo, a broken archive): red, never skipped. */
    class Unreadable(message: String) : Exception(message)

    /** at most this many archives inside each other are opened (a deeper one is Unreadable) */
    private const val MAX_DEPTH = 4
    /** the packed formats the guard opens; every other one packed() knows is Unreadable */
    private val OPENED = setOf("gzip", "zip", "png", "tar")
    /** the bytes packed() looks at: a tar header block (its magic is at 257) */
    private const val HEAD = 512

    /** The packed format whose magic bytes start H, null for none the guard knows. */
    private fun packed(h: ByteArray): String? {
        fun at(vararg b: Int) = h.size >= b.size && b.indices.all { (h[it].toInt() and 0xff) == b[it] }
        return when {
            at(0x1f, 0x8b) -> "gzip"
            at(0x50, 0x4b, 0x03, 0x04) -> "zip"
            at(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a) -> "png"
            h.size >= 262 && String(h, 257, 5, Charsets.ISO_8859_1) == "ustar" -> "tar"
            at(0xfd, 0x37, 0x7a, 0x58, 0x5a, 0x00) -> "xz"
            at(0x42, 0x5a, 0x68) && h.size >= 10 && h[3].toInt() in 0x31..0x39 &&
                (at(0x42, 0x5a, 0x68, h[3].toInt(), 0x31, 0x41, 0x59, 0x26, 0x53, 0x59) ||
                    at(0x42, 0x5a, 0x68, h[3].toInt(), 0x17, 0x72, 0x45, 0x38, 0x50, 0x90)) -> "bzip2"
            at(0x28, 0xb5, 0x2f, 0xfd) -> "zstd"
            at(0x37, 0x7a, 0xbc, 0xaf, 0x27, 0x1c) -> "7z"
            at(0x04, 0x22, 0x4d, 0x18) -> "lz4"
            at(0x52, 0x61, 0x72, 0x21, 0x1a, 0x07) -> "rar"
            at(0x1f, 0x9d) -> "compress (.Z)"
            at(0x4c, 0x5a, 0x49, 0x50, 0x01) -> "lzip"
            at(0x77, 0x4f, 0x46, 0x32) -> "woff2"
            at(0x77, 0x4f, 0x46, 0x46) -> "woff"
            else -> null
        }
    }

    /**
     * Where RETIRED_RX matches in one content, each as a suffix of its path: ":LINE" (its bytes as they are),
     * ":LINE (NUL bytes dropped)" (text of two or four bytes a character, UTF-16 or UTF-32, read as its ASCII), and
     * inside a gzip stream, a zip (jar, apk), a tar or the compressed chunks of a PNG (zTXt, iTXt, iCCP) "!MEMBER" + the
     * same, to MAX_DEPTH levels; the name of a zip or tar member (and a tar link's target) is judged like a path
     * (" (member name)", " (link target)"). Content in any other packed format packed() knows (xz, bzip2, zstd, 7z, lz4,
     * rar, compress, lzip, woff fonts) or a broken archive = Unreadable: cut short or a bad checksum anywhere; a zip
     * member whose CRC or size does not match its bytes, read through its local header and again through the central
     * directory, or whose central and local records disagree, or that only one of them lists; a tar without its two
     * zero end blocks or with data after them; a PNG whose first chunk is not IHDR, a chunk CRC that does not match,
     * or one without IEND as its last chunk. Reads S to its end, never closes it; TMP holds the copy of
     * an archive while it is opened.
     */
    fun retiredIn(s: java.io.InputStream, tmp: File, depth: Int = 0): List<String> {
        val input = java.io.BufferedInputStream(s, CHUNK)
        input.mark(HEAD)
        val head = input.readNBytes(HEAD)
        input.reset()
        val kind = packed(head) ?: return scanBytes(input)
        if (kind !in OPENED) {
            throw Unreadable("$kind data, which the guard cannot unpack to search: keep such a file out of the tree or " +
                "keep it unpacked")
        }
        if (depth >= MAX_DEPTH) throw Unreadable("$kind packed in more than $MAX_DEPTH archives")
        val f = File.createTempFile("blob", null, tmp)
        try {
            f.outputStream().use { input.copyTo(it, CHUNK) }
            val hits = ArrayList(f.inputStream().use { scanBytes(it) })
            fun inner(name: String, c: java.io.InputStream) {
                val found = try {
                    retiredIn(c, tmp, depth + 1)
                } catch (e: Unreadable) {
                    throw Unreadable("!$name: ${e.message}")
                }
                for (h in found) hits.add("!$name$h")
            }
            fun named(name: String, what: String, shown: String = name) {
                if (pathNamesRetired(name.toByteArray(Charsets.ISO_8859_1))) hits.add("!$shown ($what)")
            }
            try {
                when (kind) {
                    "gzip" -> java.util.zip.GZIPInputStream(f.inputStream(), CHUNK).use { inner("gunzip", it) }
                    "zip" -> {
                        // every member read to its end through its local header: ZipInputStream checks its CRC and
                        // size there (a bad one = ZipException); what each local header and data descriptor said
                        val local = HashMap<String, MutableList<List<Long>>>()
                        var members = 0
                        java.util.zip.ZipInputStream(f.inputStream().buffered(CHUNK), Charsets.ISO_8859_1).use { z ->
                            while (true) {
                                val e = z.nextEntry ?: break
                                named(e.name, "member name")
                                inner(e.name, z)
                                z.transferTo(java.io.OutputStream.nullOutputStream())
                                z.closeEntry()
                                local.getOrPut(e.name) { ArrayList() }.add(zipMeta(e))
                                members++
                            }
                        }
                        // the central directory (a zip cut short or without one does not open here) must list exactly
                        // these members with the same CRC, sizes and method, and each member read through it must
                        // have that CRC and size: a member only one of the two readers sees, or bytes that differ, = red
                        java.util.zip.ZipFile(f, Charsets.ISO_8859_1).use { z ->
                            var listed = 0
                            for (e in z.entries()) {
                                listed++
                                if (local[e.name]?.remove(zipMeta(e)) != true) {
                                    throw java.util.zip.ZipException("member ${e.name}: the central directory and its " +
                                        "local header disagree (CRC, sizes or method), or it has no local header")
                                }
                                val crc = java.util.zip.CRC32()
                                var size = 0L
                                z.getInputStream(e).use { c ->
                                    val b = ByteArray(CHUNK)
                                    while (true) {
                                        val n = c.read(b)
                                        if (n < 0) break
                                        crc.update(b, 0, n)
                                        size += n
                                    }
                                }
                                if (crc.value != e.crc || size != e.size) {
                                    throw java.util.zip.ZipException("member ${e.name}: its bytes read through the " +
                                        "central directory do not have its CRC or size")
                                }
                            }
                            if (listed != members) {
                                throw java.util.zip.ZipException("${members - listed} member(s) with a local header " +
                                    "the central directory does not list")
                            }
                        }
                    }
                    "tar" -> tarMembers(f, { name, what, shown -> named(name, what, shown) }) { name, c -> inner(name, c) }
                    else -> pngChunks(f) { chunk, c -> inner(chunk, c) }
                }
            } catch (e: java.io.IOException) {
                throw Unreadable("a $kind the guard cannot open: $e")
            } catch (e: IllegalArgumentException) {
                throw Unreadable("a $kind the guard cannot open: $e")
            }
            return hits
        } finally {
            f.delete()
        }
    }

    /** what a zip entry says of its bytes: CRC, sizes, method (its local header and the central directory agree) */
    private fun zipMeta(e: java.util.zip.ZipEntry) = listOf(e.crc, e.size, e.compressedSize, e.method.toLong())

    /** At most LEFT bytes of IN; an EOFException when IN ends before them (an archive cut short). */
    private class Slice(private val input: java.io.InputStream, private var left: Long) : java.io.InputStream() {
        override fun read(): Int {
            if (left == 0L) return -1
            val c = input.read()
            if (c < 0) throw java.io.EOFException("the data ends inside a member")
            left--
            return c
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left == 0L) return -1
            if (len == 0) return 0
            val n = input.read(b, off, minOf(len.toLong(), left).toInt())
            if (n < 0) throw java.io.EOFException("the data ends inside a member")
            left -= n
            return n
        }

        /** reads what is left of the member */
        fun drain() {
            val b = ByteArray(1 shl 16)
            while (read(b, 0, b.size) >= 0) continue
        }
    }

    /** a NUL-ended text field of a tar header (ISO-8859-1: its bytes as they are) */
    private fun ByteArray.field(at: Int, len: Int): String {
        var end = at
        while (end < at + len && this[end] != 0.toByte()) end++
        return String(this, at, end - at, Charsets.ISO_8859_1)
    }

    /** a number field of a tar header: octal text, or base-256 when its first byte has the high bit (GNU) */
    private fun ByteArray.number(at: Int, len: Int): Long {
        if (this[at].toInt() and 0x80 != 0) {
            var v = (this[at].toLong() and 0x7f)
            for (i in at + 1 until at + len) v = (v shl 8) or (this[i].toLong() and 0xff)
            return v
        }
        val t = field(at, len).trim(' ', '\u0000')
        if (t.isEmpty()) return 0
        if (!t.all { it in '0'..'7' }) throw java.io.IOException("tar header: a number field \"$t\" that is not octal")
        return t.toLong(8)
    }

    /**
     * The members of the tar F: NAMED(judged name, what, shown as) for each member's name (GNU long names and pax paths
     * applied) and a link's target, CONTENT(name, its bytes) for each regular file. A header with a wrong checksum, a
     * field that is no number, data cut short, no two zero end blocks or anything but zeros after them = IOException
     * (red: Unreadable).
     */
    private fun tarMembers(f: File, named: (String, String, String) -> Unit, content: (String, java.io.InputStream) -> Unit) {
        java.io.DataInputStream(f.inputStream().buffered(CHUNK)).use { d ->
            val h = ByteArray(512)
            var longName: String? = null
            var longLink: String? = null
            var pax = HashMap<String, String>()
            while (true) {
                val got = d.readNBytes(h, 0, 512)
                if (got < 512) throw java.io.EOFException("tar ends ${if (got == 0) "without its end block" else "inside a header"}")
                if (h.all { it == 0.toByte() }) {
                    // the end: a second zero block, then nothing but the zeros a record is padded with
                    val second = d.readNBytes(512)
                    if (second.size < 512 || second.any { it != 0.toByte() }) {
                        throw java.io.IOException("tar without its second zero end block")
                    }
                    val rest = ByteArray(CHUNK)
                    while (true) {
                        val n = d.read(rest)
                        if (n < 0) return
                        for (i in 0 until n) {
                            if (rest[i] != 0.toByte()) throw java.io.IOException("tar with data after its end blocks")
                        }
                    }
                }
                var sum = 0L
                for (i in 0 until 512) sum += if (i in 148..155) 32 else (h[i].toInt() and 0xff)
                if (h.number(148, 8) != sum) throw java.io.IOException("tar header checksum does not match")
                val type = h[156].toInt().toChar()
                val size = h.number(124, 12)
                var name = h.field(0, 100)
                if (h.field(257, 5) == "ustar") h.field(345, 155).let { if (it.isNotEmpty()) name = "$it/$name" }
                val data = Slice(d, size)
                fun text() = String(data.readAllBytes(), Charsets.ISO_8859_1)
                when (type) {
                    'L' -> longName = text().trimEnd('\u0000')
                    'K' -> longLink = text().trimEnd('\u0000')
                    'x', 'g' -> {
                        // pax records "LEN key=value\n": path and linkpath name the next member (x) or all (g); the
                        // header's own name (GNU writes the member's name into it) is judged too
                        named(name, "member name", name)
                        val m = HashMap<String, String>()
                        for (r in text().split('\n')) {
                            val kv = r.substringAfter(' ', "")
                            if ('=' in kv) m[kv.substringBefore('=')] = kv.substringAfter('=')
                        }
                        for ((k, v) in m) if (k == "path" || k == "linkpath") named(v, "pax $k", v)
                        if (type == 'x') pax = m
                    }
                    else -> {
                        val n = pax["path"] ?: longName ?: name
                        val link = pax["linkpath"] ?: longLink ?: h.field(157, 100)
                        named(n, "member name", n)
                        if (link.isNotEmpty()) named(link, "link target", "$n -> $link")
                        if (type == '0' || type == '\u0000' || type == '7') content(n, data)
                        longName = null
                        longLink = null
                        pax = HashMap()
                    }
                }
                data.drain()
                d.skipNBytes((512 - size % 512) % 512)
            }
        }
    }

    /**
     * each(type, its text unpacked) for every compressed chunk of the PNG F (zTXt, iCCP; iTXt when compressed). Each
     * chunk's CRC is checked; a PNG whose first chunk is not IHDR, cut short, without its IEND chunk, with data in IEND
     * or bytes after it = IOException (red: Unreadable).
     */
    private fun pngChunks(f: File, each: (String, java.io.InputStream) -> Unit) {
        java.io.DataInputStream(f.inputStream().buffered(CHUNK)).use { d ->
            d.skipNBytes(8)
            val buf = ByteArray(CHUNK)
            var first = true
            while (true) {
                val len = try {
                    d.readInt()
                } catch (e: java.io.EOFException) {
                    throw java.io.EOFException("PNG ends before its IEND chunk")
                }
                if (len < 0) throw java.io.IOException("PNG chunk length $len")
                val typeBytes = d.readNBytes(4)
                if (typeBytes.size != 4) throw java.io.EOFException("PNG ends inside a chunk")
                val type = String(typeBytes, Charsets.ISO_8859_1)
                if (first && (type != "IHDR" || len != 13)) throw java.io.IOException("PNG whose first chunk is not IHDR")
                first = false
                val crc = java.util.zip.CRC32()
                crc.update(typeBytes)
                if (type == "zTXt" || type == "iCCP" || type == "iTXt") {
                    val data = d.readNBytes(len)
                    if (data.size != len) throw java.io.EOFException("PNG ends inside its $type chunk")
                    crc.update(data)
                    if (d.readInt().toLong() and 0xffffffffL != crc.value) throw java.io.IOException("PNG $type chunk CRC")
                    val k = data.nul(0)
                    val from = when {
                        k < 0 -> throw java.io.IOException("PNG $type chunk without its keyword end")
                        type != "iTXt" -> k + 2
                        data.getOrNull(k + 1) == 0.toByte() -> -1     // an iTXt stored as is: its bytes are searched
                        else -> {
                            // language tag, then translated keyword, each ended by a NUL, then the text
                            val lang = data.nul(k + 3)
                            val word = if (lang < 0) -1 else data.nul(lang + 1)
                            if (word < 0) throw java.io.IOException("PNG iTXt chunk without its header ends")
                            word + 1
                        }
                    }
                    if (from >= 0) each(type, java.util.zip.InflaterInputStream(data.inputStream(from, data.size - from)))
                } else {
                    var left = len
                    while (left > 0) {
                        val n = d.read(buf, 0, minOf(left, buf.size))
                        if (n < 0) throw java.io.EOFException("PNG ends inside its $type chunk")
                        crc.update(buf, 0, n)
                        left -= n
                    }
                    if (d.readInt().toLong() and 0xffffffffL != crc.value) throw java.io.IOException("PNG $type chunk CRC")
                }
                if (type == "IEND") {
                    // the last chunk, empty, and nothing after it
                    if (len != 0) throw java.io.IOException("PNG IEND chunk with data")
                    if (d.read() >= 0) throw java.io.IOException("PNG with bytes after its IEND chunk")
                    return
                }
            }
        }
    }

    /** the index of the first NUL byte at FROM or after, -1 for none */
    private fun ByteArray.nul(from: Int): Int {
        for (i in from until size) if (this[i] == 0.toByte()) return i
        return -1
    }

    /** the matches of RETIRED_RX in the bytes of S as they are and, when S holds NUL bytes, with them dropped */
    private fun scanBytes(s: java.io.InputStream): List<String> {
        val raw = ByteLines(RETIRED_RX) { mayNameRetired(it) }
        var wide: ByteLines? = null
        val buf = ByteArray(CHUNK)
        val narrow = ByteArray(CHUNK)
        while (true) {
            val n = s.read(buf)
            if (n < 0) break
            // until the first NUL byte both readings are the same text: the second starts as a copy of the first
            if (wide == null && (0 until n).any { buf[it] == 0.toByte() }) wide = raw.copy()
            raw.feed(buf, n)
            if (wide != null) {
                var m = 0
                for (i in 0 until n) if (buf[i] != 0.toByte()) narrow[m++] = buf[i]
                wide.feed(narrow, m)
            }
        }
        val r = raw.end()
        val w = wide?.end().orEmpty().filter { it !in r }
        return r.map { ":$it" } + w.map { ":$it (NUL bytes dropped)" }
    }

    /** "blob SIZE\0": what git hashes before a blob's bytes */
    private fun blobHeader(size: Long) = "blob $size\u0000".toByteArray(Charsets.US_ASCII)

    /** counts the bytes read through it */
    private class Counted(input: java.io.InputStream) : java.io.FilterInputStream(input) {
        var n = 0L
        override fun read(): Int = super.read().also { if (it >= 0) n++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) n += it }
    }

    /** At most SIZE bytes of IN; GitFailed when IN ends before them. */
    private class Part(private val input: java.io.InputStream, private var left: Long) : java.io.InputStream() {
        override fun read(): Int {
            if (left == 0L) return -1
            val c = input.read()
            if (c < 0) throw GitFailed("git cat-file --batch: the output ended inside an object")
            left--
            return c
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left == 0L) return -1
            val n = input.read(b, off, minOf(len.toLong(), left).toInt())
            if (n < 0) throw GitFailed("git cat-file --batch: the output ended inside an object")
            left -= n
            return n
        }

        /** reads what the body left of the object */
        fun drain() {
            val b = ByteArray(1 shl 16)
            while (read(b, 0, b.size) >= 0) continue
        }
    }

    /**
     * body(sha, content) for every object id of SHAS, in order, its bytes as git produces them (git cat-file --batch
     * under ENV, one process for all). Anything but a blob of the given id, a missing object, an output cut short or
     * a non-zero exit of git = GitFailed.
     */
    fun eachBlob(root: File, env: Map<String, String>, shas: List<String>, body: (String, java.io.InputStream) -> Unit) {
        val pb = ProcessBuilder(listOf("git", "-C", root.path, "cat-file", "--batch"))
        pb.environment().putAll(env)
        val p = pb.start()
        var err = ByteArray(0)
        val errReader = Thread { err = p.errorStream.readBytes() }.apply { start() }
        val feeder = Thread {
            try {
                p.outputStream.bufferedWriter(Charsets.US_ASCII).use { w -> for (s in shas) w.write(s + "\n") }
            } catch (e: java.io.IOException) {
                // git stopped reading: its exit code and output say why
            }
        }.apply { start() }
        try {
            val input = java.io.BufferedInputStream(p.inputStream, 1 shl 16)
            for (sha in shas) {
                val head = StringBuilder()
                while (true) {
                    val c = input.read()
                    if (c < 0) throw GitFailed("git cat-file --batch: the output ended before $sha (${String(err, Charsets.UTF_8).trim()})")
                    if (c == '\n'.code) break
                    head.append(c.toChar())
                }
                val h = head.split(' ')
                if (h.size != 3 || h[0] != sha || h[1] != "blob" || h[2].toLongOrNull() == null) {
                    throw GitFailed("git cat-file --batch: \"$head\" where the blob $sha was asked for")
                }
                val part = Part(input, h[2].toLong())
                body(sha, part)
                part.drain()
                if (input.read() != '\n'.code) throw GitFailed("git cat-file --batch: no line end after $sha")
            }
            if (input.read() >= 0) throw GitFailed("git cat-file --batch: more output than objects asked for")
            feeder.join()
            errReader.join()
            val rc = p.waitFor()
            if (rc != 0) throw GitFailed("git cat-file --batch exited $rc: ${String(err, Charsets.UTF_8).trim()}")
        } finally {
            p.destroy()
        }
    }

    /**
     * The guard's findings for a RETIRED domain over the whole tracked tree, never through a decoded name where git
     * keeps bytes:
     *  1. every path of the index (git ls-files -s -z: all stages, gitlinks too), its raw bytes, also
     *     with its separators read as dots (pathNamesRetired): " (path)";
     *  2. every content of the index (regular files, binary files and symbolic links, whose blob is the link's target
     *     text) as git produces it (git cat-file --batch, the repository alone), searched by retiredIn; a link's target
     *     is also judged as a PATH (pathNamesRetired: a link to ../backup-<name>-copy is red): " (link target)";
     *  3. every tracked path as the working tree holds it, read directly from the file system for each index path, so
     *     no index flag (assume-unchanged, skip-worktree, fsmonitor), cached stat data or clean filter of git hides a
     *     change: a regular file by its bytes, a symbolic link by its target (as content and as a path: " (link target,
     *     working tree)", unless the index holds that very link), without following links; a content equal
     *     to an index blob of that path (same object id) was searched in 2; any other is searched by retiredIn and
     *     marked " (working tree)". A gitlink's place is read the same way: its folder (the submodule) holds no content
     *     of this repository, a file or a link there is searched. A path absent from the checkout, a directory in its
     *     place or one behind a symbolic link (git itself would drop it) has no working-tree content; anything else that
     *     is neither a file nor a link, and a path the JVM cannot open by name (openable), is red.
     * No path is exempt: the old alias files, the changelog, this guard and its test are judged like any other.
     * Content the guard cannot search (Unreadable) is red, and any failure of git is a red of its own, never an empty
     * answer. Untracked files are not the tree's (a commit cannot carry them before they are added, and then they are
     * in the index).
     */
    fun retiredInTree(root: File): List<String> {
        val tmp = java.nio.file.Files.createTempDirectory("net-endpoints").toFile()
        val names = "names a retired domain: every Lumen server is a name under " +
            "${LumenServers.DOMAINS.joinToString()} (LumenServers); only the server keeps the old name for builds " +
            "already shipped"
        try {
            val index = entries(root)
            val found = ArrayList<Pair<String, String>>()
            fun red(e: Entry, what: String) = found.add(e.shown to "${e.shown}$what")
            /** the matches in one content, or why it cannot be searched */
            fun search(read: () -> List<String>): Pair<List<String>, String?> =
                try {
                    read() to null
                } catch (e: Unreadable) {
                    emptyList<String>() to "its content cannot be searched, so it is not proven clean: ${e.message}"
                }

            // 1. the paths
            val byPath = LinkedHashMap<String, MutableList<Entry>>()
            for (e in index) byPath.getOrPut(String(e.path, Charsets.ISO_8859_1)) { ArrayList() }.add(e)
            for (es in byPath.values) if (pathNamesRetired(es[0].path)) red(es[0], " (path): $names")

            // 2. the index's contents, from the repository alone (a missing object is red, never stood in for by the
            // working tree's copy); object id -> the paths that hold it
            val holders = LinkedHashMap<String, MutableList<Entry>>()
            for (e in index) if (e.mode != GITLINK) holders.getOrPut(e.sha) { ArrayList() }.add(e)
            eachBlob(root, emptyMap(), holders.keys.toList()) { sha, content ->
                val links = holders.getValue(sha).filter { it.mode == SYMLINK }
                var input: java.io.InputStream = content
                if (links.isNotEmpty()) {
                    // a link's blob is its target: a path, judged like the index paths (a link to
                    // ../backup-<name>-copy is red); its bytes are searched below as well
                    val head = content.readNBytes(LINK_MAX + 1)
                    val why = when {
                        head.size > LINK_MAX -> " (link target): longer than $LINK_MAX bytes, which no link of a " +
                            "checkout is, so it is not proven clean"
                        pathNamesRetired(head) -> " (link target): $names"
                        else -> null
                    }
                    if (why != null) for (e in links) red(e, why)
                    input = java.io.SequenceInputStream(head.inputStream(), content)
                }
                val (hits, bad) = search { retiredIn(input, tmp) }
                for (e in holders.getValue(sha)) {
                    for (h in hits) red(e, "$h: $names")
                    if (bad != null) red(e, ": $bad")
                }
            }

            // 3. the working tree, by the file system
            val algorithm = if (index.firstOrNull()?.sha?.length == 64) "SHA-256" else "SHA-1"
            val dirs = HashMap<String, Boolean>()
            /**
             * A path whose leading folders are not all real folders (a link, a file, none at all): git drops it too.
             * Only a folder that is truly not there (ENOENT) or is no folder counts as gone; a folder that cannot be
             * looked at (no permission, an I/O error, ...) throws, so the caller makes it red.
             */
            fun gone(name: String): Boolean {
                var at = name.indexOf('/')
                while (at > 0) {
                    val dir = name.substring(0, at)
                    val real = dirs.getOrPut(dir) {
                        try {
                            Files.readAttributes(File(root, dir).toPath(), java.nio.file.attribute.BasicFileAttributes::class.java,
                                LinkOption.NOFOLLOW_LINKS).isDirectory
                        } catch (x: java.nio.file.NoSuchFileException) {
                            false
                        }
                    }
                    if (!real) return true
                    at = name.indexOf('/', at + 1)
                }
                return false
            }
            for (es in byPath.values) {
                // a gitlink's place normally holds the submodule's folder (no content of this repository); a file or a
                // link standing there is read like any other (no index blob of this repository to take it for)
                val files = es.filter { it.mode != GITLINK }
                val e = files.firstOrNull() ?: es.first()
                val name = openable(e.path)
                if (name == null) {
                    red(e, " (working tree): a tracked path that cannot be opened by its name here (file names are " +
                        "$NAME_CHARSET), so its working-tree content is not proven clean: rename it")
                    continue
                }
                val vanished = try {
                    gone(name)
                } catch (x: java.io.IOException) {
                    red(e, " (working tree): a folder on its path cannot be looked at ($x), so it is not proven clean")
                    continue
                }
                if (vanished) continue
                val p = File(root, name).toPath()
                val md = java.security.MessageDigest.getInstance(algorithm)
                var link: ByteArray? = null
                val (hits, bad) = try {
                    val a = Files.readAttributes(p, java.nio.file.attribute.BasicFileAttributes::class.java,
                        LinkOption.NOFOLLOW_LINKS)
                    when {
                        a.isSymbolicLink -> {
                            val target = Files.readSymbolicLink(p).toString().toByteArray(NAME_CHARSET)
                            link = target
                            md.update(blobHeader(target.size.toLong()))
                            md.update(target)
                            search { retiredIn(target.inputStream(), tmp) }
                        }
                        a.isRegularFile -> Files.newInputStream(p, LinkOption.NOFOLLOW_LINKS).use { s ->
                            val c = Counted(java.security.DigestInputStream(s, md))
                            md.update(blobHeader(a.size()))
                            val r = search { retiredIn(c, tmp) }
                            c.transferTo(java.io.OutputStream.nullOutputStream())
                            // a file that changed while read has no object id: never taken for the index's copy
                            if (c.n != a.size()) md.update(byteArrayOf(1))
                            r
                        }
                        a.isDirectory -> continue
                        else -> {
                            red(e, " (working tree): neither a file nor a symbolic link, so it cannot be searched")
                            continue
                        }
                    }
                } catch (x: java.nio.file.NoSuchFileException) {
                    // the one skip: the tracked file is truly not there (deleted from the checkout; the index copy was
                    // read in 2); every other failure of the file system (permission, I/O error, ...) is red below
                    continue
                } catch (x: java.io.IOException) {
                    red(e, " (working tree): cannot be read ($x), so it is not proven clean")
                    continue
                }
                val id = md.digest().joinToString("") { "%02x".format(it) }
                // a link's target is a path: judged here unless the index holds this very link (judged in 2); a regular
                // file of the index with the same bytes was searched only as content
                if (link != null && files.none { it.sha == id && it.mode == SYMLINK } && pathNamesRetired(link)) {
                    red(e, " (link target, working tree): $names")
                }
                if (files.any { it.sha == id }) continue
                for (h in hits) red(e, "$h (working tree): $names")
                if (bad != null) red(e, " (working tree): $bad")
            }
            return found.sortedBy { it.first }.map { it.second }
        } catch (e: GitFailed) {
            return listOf("the search for a retired domain could not read the tree, so it is not proven clean: ${e.message}")
        } finally {
            tmp.deleteRecursively()
        }
    }

    /**
     * The tracked paths under ROOTS whose names are no valid UTF-8: the address scan opens files by name and could
     * not open these, so each is red (rename it).
     */
    fun undecodableNames(root: File): List<String> {
        val out = Tree.gitBytes(root, "ls-files", "-z", "--", *ROOTS.toTypedArray())
        val bad = ArrayList<String>()
        var i = 0
        while (i < out.size) {
            var end = i
            while (end < out.size && out[end] != 0.toByte()) end++
            val p = out.copyOfRange(i, end)
            try {
                Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(p))
            } catch (e: java.nio.charset.CharacterCodingException) {
                bad.add("${shown(p)}: a tracked file whose name is no valid UTF-8: the address scan cannot open it, rename it")
            }
            i = end + 1
        }
        return bad
    }

    /** the longest stretch a match plus the one character the boundary test looks at can take */
    private const val OVERLAP = 128
    private const val CONTEXT = 16
    private const val CHUNK = 1 shl 16

    /**
     * The numbers of the lines of the stream S (1-based, '\n' ends one) in which a match of RX lies. S is read as
     * bytes, any kind of content (text, binary with NUL bytes, any size): each byte is one character (ISO-8859-1), so
     * an ASCII word is found wherever its bytes are, and only a window of the stream is held (ByteLines).
     */
    fun eachByteLine(s: java.io.InputStream, rx: Regex): List<Int> {
        val lines = ByteLines(rx)
        val buf = ByteArray(CHUNK)
        while (true) {
            val n = s.read(buf)
            if (n < 0) break
            lines.feed(buf, n)
        }
        return lines.end()
    }

    /** eachByteLine over bytes given in pieces: feed() each, then end() for the line numbers. MAY(text) = false says
     *  no match of RX lies in text (a fast test before the pattern; the default runs the pattern everywhere). */
    class ByteLines(private val rx: Regex, private val may: (String) -> Boolean = { true }) {
        private var hits = ArrayList<Int>()
        // carry = CONTEXT characters already judged (the boundary test looks one back) + the ones not judged yet
        private var carry = ""
        private var context = 0
        private var lineAtCut = 1

        /** a reader in the same state, which goes on by itself */
        fun copy() = ByteLines(rx, may).also {
            it.hits = ArrayList(hits)
            it.carry = carry
            it.context = context
            it.lineAtCut = lineAtCut
        }

        fun feed(buf: ByteArray, n: Int) {
            if (n > 0) step(carry + String(buf, 0, n, Charsets.ISO_8859_1), false)
        }

        fun end(): List<Int> {
            step(carry, true)
            return hits
        }

        /** the line ends in TEXT from FROM up to TO */
        private fun ends(text: String, from: Int, to: Int): Int {
            var n = 0
            var i = text.indexOf('\n', from)
            while (i in 0 until to) {
                n++
                i = text.indexOf('\n', i + 1)
            }
            return n
        }

        private fun step(text: String, eof: Boolean) {
            val cut = if (eof) text.length else maxOf(context, text.length - OVERLAP)
            var line = lineAtCut
            var pos = context
            // every match lies whole in TEXT (the carry holds the cut-off rest), so a TEXT without may() has none
            if (may(text)) {
                for (m in rx.findAll(text)) {
                    if (m.range.first < context) continue
                    if (m.range.first >= cut) break
                    line += ends(text, pos, m.range.first)
                    pos = m.range.first
                    if (hits.isEmpty() || hits.last() != line) hits.add(line)
                }
            }
            if (eof) return
            line += ends(text, pos, cut)
            lineAtCut = line
            val from = maxOf(0, cut - CONTEXT)
            carry = text.substring(from)
            context = cut - from
        }
    }
}
