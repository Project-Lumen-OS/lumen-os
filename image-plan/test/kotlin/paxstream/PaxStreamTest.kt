// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package paxstream

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermissions
import java.util.Locale
import java.util.TimeZone
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import paxstream.PaxStreamExample.Companion.EPOCH
import paxstream.PaxStreamExample.Companion.with

private lateinit var work: Path
/** pax1/A/test.tar of the independent EROFS control, compared by digest only. */
private const val GOLDEN = "e3e0f7987f1fcdbbd767d5bb0bb749a86cd32516496e31108716bf057bec1c23"
private var serial = 0

private fun fresh(): Path = Files.createDirectory(work.resolve("t${serial++}"))
private fun same(what: String, actual: Any?, expected: Any?) = check(actual == expected) { "$what: got $actual, expected $expected" }

private fun rejected(what: String, message: String? = null, block: () -> Unit) {
    val error = runCatching(block).exceptionOrNull() ?: error("accepted: $what")
    check((error is IllegalArgumentException || error is IllegalStateException) &&
        (message == null || message in error.message.orEmpty())) { "wrong failure for $what: $error" }
}

/** A handoff directory plus output, driven exactly as PaxStreamMain does. */
private class Run(val example: PaxStreamExample, val base: Path = fresh()) {
    val output: Path = base.resolve("out")
    init {
        example.writeTree(base.resolve("tree"))
        example.writeDocuments(base)
        Files.createDirectory(output)
    }
    fun prepare(epoch: Long = EPOCH, expected: String? = null): String {
        val stage = Files.createTempDirectory(base, "stage")
        return PaxStreamArchive.prepare(PaxStreamRequest(base.resolve("tree"), base.resolve("inventory.tsv"),
            base.resolve("declarations.tsv"), base.resolve("fs_config"), base.resolve("file_contexts"), epoch, expected, stage, output))
    }
    fun file(name: String): Path = base.resolve(name)
    fun archive(): ByteArray = Files.readAllBytes(output.resolve("image.tar"))
    fun state() = Files.newDirectoryStream(output).use { all -> all.associate { it.fileName.toString() to PaxStreamArchive.digest(it) } }
}

/** Offsets come from the header itself, not from PaxStreamReader. */
private fun payloads(tar: ByteArray): List<ByteArray> {
    val result = mutableListOf<ByteArray>()
    var at = 0
    while (tar[at] != 0.toByte()) {
        val size = String(tar, at + 124, 11, Charsets.US_ASCII).toInt(8)
        if (tar[at + 156].toInt() == 0x30) result += tar.copyOfRange(at + 512, at + 512 + size)
        at += 512 + (size + 511) / 512 * 512
    }
    return result
}

private fun compareAll(example: PaxStreamExample, tar: ByteArray) {
    same("headers", PaxStreamReader.read(tar.inputStream()), example.entries(EPOCH))
    val files = example.nodes.filter { it.payload != null }.sortedBy { it.path }
    val actual = payloads(tar)
    same("payload count", actual.size, files.size)
    files.zip(actual).forEach { (node, bytes) -> check(bytes.contentEquals(node.payload)) { "payload" } }
    // A second reader, from the library.
    TarArchiveInputStream(tar.inputStream()).use { input ->
        for (node in example.nodes.sortedBy { it.path }) {
            val entry = checkNotNull(input.nextEntry)
            val directory = node.payload == null && node.target == null
            same("library name", entry.name, if (directory) node.path.ifEmpty { "." } + "/" else node.path)
            same("library link", if (entry.isSymbolicLink) entry.linkName else null, node.target)
            same("library fields", listOf<Any>(entry.mode, entry.longUserId, entry.longGroupId, entry.lastModifiedTime, entry.isDirectory),
                listOf<Any>(node.mode.toInt(8), node.uid.toLong(), node.gid.toLong(), FileTime.fromMillis(EPOCH * 1000), directory))
            same("library label", entry.getExtraPaxHeader("SCHILY.xattr.security.selinux"), PaxStreamExample.label(node) + Char(0))
            same("library capability", entry.extraPaxHeaders.filterKeys { "capability" in it },
                node.capability?.let { mapOf("LIBARCHIVE.xattr.security.capability" to it.record) }.orEmpty())
            check(input.readAllBytes().contentEquals(node.payload ?: ByteArray(0))) { "library payload" }
        }
        check(input.nextEntry == null)
    }
}

/** The PAX archive, its reader and its receipt byte by byte. */
class PaxStreamTest {
    @BeforeEach fun aPlace(@TempDir place: Path) { work = place }

    @Test fun importSystem() {
        val run = Run(PaxStreamExample.system)
        same("hash", run.prepare(expected = GOLDEN), GOLDEN)
        same("archive bytes", PaxStreamArchive.digest(run.archive()), GOLDEN)
        compareAll(PaxStreamExample.system, run.archive())
    }

    @Test fun importVendor() {
        val run = Run(PaxStreamExample.vendor)
        val hash = run.prepare()
        compareAll(PaxStreamExample.vendor, run.archive())
        val receipt = Files.readString(run.output.resolve("receipt.tsv")).lines()
        same("receipt", receipt.take(5), listOf("paxstream-receipt\t1", "image.tar\t${run.archive().size}\t$hash", "reference\tnone",
            "epoch\t$EPOCH", "entries\t10"))
        same("receipt inputs", receipt.drop(5), listOf("inventory.tsv", "declarations.tsv", "fs_config", "file_contexts").map {
            "${it.removeSuffix(".tsv")}\t${Files.size(run.file(it))}\t${PaxStreamArchive.digest(run.file(it))}" } + "")
    }

    /** A colon is legal in a file name and in the archive. Only the separator is replaced in the PAX header name. */
    @Test fun colonNames() {
        val label = "vendor_file"
        val example = PaxStreamExample("vendor", listOf(PaxStreamNode("", "0755", 0, 0, label, null),
            PaxStreamNode("a:b", "0755", 0, 0, label, null), PaxStreamNode("a:b/c:d", "0644", 0, 0, label, "colon".encodeToByteArray()),
            PaxStreamNode("a_b", "0644", 0, 0, label, ByteArray(0)), PaxStreamNode("a:b/" + "e:".repeat(60), "0600", 1, 2, label, byteArrayOf(1))))
        val run = Run(example)
        run.prepare()
        compareAll(example, run.archive())
    }

    @Test fun links() {
        val example = PaxStreamExample.links
        val run = Run(example)
        run.prepare()
        compareAll(example, run.archive())
        val inventory = PaxStreamDocuments.encode(example.inventory)
        same("inventory", PaxStreamDocuments.inventory(inventory), example.inventory.let {
            it.copy(census = it.census.copy(nodes = it.census.nodes.sortedBy { node -> node.relativePath })) })
        val before = run.state()
        fun case(what: String, message: String?, edit: (Run) -> Unit) {
            edit(run)
            rejected(what, message) { run.prepare() }
            same("$what: previous result", run.state(), before)
            Files.write(run.file("inventory.tsv"), inventory)
        }
        fun relink(path: String, target: String) { Files.delete(run.file("tree/$path")); Files.createSymbolicLink(run.file("tree/$path"), Path.of(target)) }
        case("retargeted link", "Link mismatch") { relink("bin/alias", "../bin/tool") }
        relink("bin/alias", "tool")
        // Equal bytes for anything that follows links.
        case("file instead of a link", "Link mismatch") { Files.delete(it.file("tree/bin/alias")); Files.writeString(it.file("tree/bin/alias"), "tool") }
        Files.delete(run.file("tree/bin/alias"))
        relink("dangling", "/system/etc/none")
        case("missing link", "Tree differs") {}
        Files.createSymbolicLink(run.file("tree/bin/alias"), Path.of("tool"))
        case("link instead of a file", null) { Files.move(it.file("tree/bin/tool"), it.file("aside")); Files.createSymbolicLink(it.file("tree/bin/tool"), it.file("aside")) }
        Files.delete(run.file("tree/bin/tool")); Files.move(run.file("aside"), run.file("tree/bin/tool"))
        val text = String(inventory, Charsets.US_ASCII)
        fun document(what: String, message: String, value: String) {
            check(value != text) { "ineffective edit: $what" }
            case(what, message) { Files.writeString(it.file("inventory.tsv"), value) }
        }
        document("another target in the document", "Link mismatch", text.replace("\t->tool\n", "\t->Tool\n"))
        document("target without its mark", "link target", text.replace("\t->tool\n", "\ttool\n"))
        document("no target", "link target", text.replace("\t->tool\n", "\t-\n"))
        document("old version", "digest of a non-file", text.replaceFirst("inventory\t2", "inventory\t1"))
        document("a link without evidence", "UNSUPPORTED_KIND", text.replaceFirst("inventory\t2", "inventory\t1").replace(Regex("\t->.*"), "\t-"))
        run.prepare()
        same("repeated result", run.state(), before)
    }

    /** From the reviewed rows of the document to the bytes in the archive, and every row that has to be refused by name. */
    @Test fun capabilities() {
        for ((example, version) in listOf(PaxStreamExample.capable to "3", PaxStreamExample.capableLinks to "3", PaxStreamExample.system to "1", PaxStreamExample.links to "2")) {
            val run = Run(example)
            run.prepare()
            compareAll(example, run.archive())
            val lines = Files.readAllLines(run.file("inventory.tsv"))
            same("version", lines.first(), "paxstream-inventory\t$version")
            same("rows", lines.filter { it.startsWith("capability") }, example.nodes.filter { it.capability != null }.sortedBy { it.path }
                .map { "capability\t${it.path}\t${if (it.capability === PaxStreamExample.wide) "0x123456789ab" else "0xc0"}" })
            val decoded = PaxStreamDocuments.inventory(Files.readAllBytes(run.file("inventory.tsv")))
            same("decoded", decoded, example.inventory.let { it.copy(census = it.census.copy(nodes = it.census.nodes.sortedBy { node -> node.relativePath },
                capabilities = it.census.capabilities?.let { all -> all.copy(rows = all.rows.sortedBy { row -> row.relativePath }) })) })
        }

        val example = PaxStreamExample.capableLinks
        val run = Run(example)
        run.prepare()
        val before = run.state()
        val text = Files.readString(run.file("inventory.tsv"))
        val row = "capability\tbin/one\t0xc0\n"
        val sha = PaxStreamArchive.digest(example.nodes.single { it.path == "bin/one" }.payload!!)
        val node = "node\tbin/one\tregular\t0xc0\t$sha\n"
        fun document(what: String, message: String, change: (String) -> String) {
            val lines = change(text).removeSuffix("\n").split("\n").dropLast(1)
            val edited = (lines + "end\t${lines.size - 4}").joinToString("\n", postfix = "\n")
            check(edited != text) { "ineffective edit: $what" }
            Files.writeString(run.file("inventory.tsv"), edited)
            rejected(what, message) { run.prepare() }
            same("$what: previous result", run.state(), before)
        }
        check(text.split(row).size == 2 && text.split(node).size == 2)
        document("no row for a mask", "CAPABILITY_UNSUPPORTED") { it.replace(row, "") }
        document("another mask in the row", "CAPABILITY_ROW_DIFFERENT") { it.replace(row, row.replace("0xc0", "0xc1")) }
        document("another mask in the evidence", "CAPABILITY_ROW_DIFFERENT") { it.replace(node, node.replace("0xc0", "0x40")) }
        document("unused row", "CAPABILITY_ROW_UNUSED") { it.replace(node, node.replace("0xc0", "0x0")) }
        document("unknown evidence", "CAPABILITY_UNPROVEN") { it.replace(node, node.replace("0xc0", "-")) }
        document("row for a missing node", "CAPABILITY_ROW_ABSENT") { it.replace(row, "$row${row.replace("one", "none")}") }
        document("repeated row", "CAPABILITY_ROW_DUPLICATE") { it.replace(row, row + row) }
        document("repeated row with another mask", "CAPABILITY_ROW_DUPLICATE") { it.replace(row, row + row.replace("0xc0", "0xc1")) }
        document("row for a directory", "CAPABILITY_ROW_KIND") { it.replace(row, "capability\tbin\t0xc0\n$row").replace("node\tbin\tdirectory\t0x0", "node\tbin\tdirectory\t0xc0") }
        document("row for the root", "CAPABILITY_ROW_KIND") { it.replace(row, "capability\t.\t0xc0\n$row").replace("node\t.\tdirectory\t0x0", "node\t.\tdirectory\t0xc0") }
        document("row for a link", "CAPABILITY_ROW_KIND") { it.replace(row, "capability\tbin/alias\t0xc0\n$row").replace("node\tbin/alias\tsymlink\t0x0", "node\tbin/alias\tsymlink\t0xc0") }
        document("empty mask", "CAPABILITY_ROW_MASK") { it.replace(row, row.replace("0xc0", "0x0")).replace(node, node.replace("0xc0", "0x0")) }
        document("bit 41", "CAPABILITY_ROW_MASK") { it.replace(row, row.replace("0xc0", "0x20000000000")).replace(node, node.replace("0xc0", "0x20000000000")) }
        document("spelling of a mask", "capability row") { it.replace(row, row.replace("0xc0", "0x0c0")) }
        document("mask with a sign", "capability row") { it.replace(row, row.replace("0xc0", "+0xc0")) }
        document("row without a mask", "capability row") { it.replace(row, "capability\tbin/one\n") }
        document("row behind the nodes", "capability row") { it.replace(row, "").replace(node, node + row) }
        document("link without its target", "link target") { it.replace("\t->one\n", "\t-\n") }
        document("version with links", "capability row") { it.replaceFirst("inventory\t3", "inventory\t2") }
        document("version without links", "capability row") { it.replaceFirst("inventory\t3", "inventory\t1") }
        document("version without its rows", "version without its capabilities") { all ->
            all.replace(Regex("capability\t.*\n"), "").replace(Regex("\tregular\t0x[0-9a-f]+\t"), "\tregular\t0x0\t")
        }
        Files.writeString(run.file("inventory.tsv"), text)
        val metadata = Files.readString(run.file("fs_config"))
        Files.writeString(run.file("fs_config"), metadata.replaceFirst("capabilities=0xc0", "capabilities=0x0"))
        rejected("fs_config without a capability", "Metadata mismatch") { run.prepare() }
        Files.writeString(run.file("fs_config"), metadata)
        run.prepare()
        same("repeated result", run.state(), before)

        // The archive itself: one capability missing, added or changed.
        val entries = example.entries(EPOCH)
        fun compare(actual: List<PaxStreamReader.Entry>) = PaxStreamArchive.compare(actual, example.inventory, example.declarations, EPOCH)
        compare(entries)
        for (index in entries.indices) for (value in listOf(null, PaxStreamExample.usual.stored, PaxStreamExample.wide.stored)) if (value != entries[index].capability) {
            rejected("capability $value of entry $index", "differs from the inventory") {
                compare(entries.mapIndexed { at, entry -> if (at == index) entry.copy(capability = value) else entry })
            }
        }
    }

    @Test fun determinism() {
        for (example in listOf(PaxStreamExample.system, PaxStreamExample.vendor, PaxStreamExample.links, PaxStreamExample.capableLinks)) {
            val first = Run(example)
            first.prepare()
            val zone = TimeZone.getDefault()
            val locale = Locale.getDefault()
            try {
                TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kathmandu"))
                Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"))
                val second = Run(example)
                // Physical times and modes and the row order are not part of the declared content.
                Files.walk(second.file("tree")).use { all -> all.toList().filterNot(Files::isSymbolicLink).asReversed().forEach {
                    if (Files.isRegularFile(it)) Files.setPosixFilePermissions(it, PosixFilePermissions.fromString("rwx------"))
                    Files.setLastModifiedTime(it, FileTime.fromMillis(12345678))
                } }
                for (name in listOf("inventory.tsv", "declarations.tsv")) {
                    val rows = Files.readAllLines(second.file(name))
                    val (nodes, rest) = rows.partition { it.startsWith("node\t") || it.startsWith("entry\t") }
                    check(nodes.size == example.nodes.size)
                    Files.writeString(second.file(name), (rest.dropLast(1) + nodes.reversed() + rest.last()).joinToString("\n", postfix = "\n"))
                }
                second.prepare()
                check(first.archive().contentEquals(second.archive())) { "archive depends on the environment" }
            } finally {
                TimeZone.setDefault(zone)
                Locale.setDefault(locale)
            }
            val before = first.state()
            first.prepare()
            same("repeated result", first.state(), before)
        }
    }

    @Test fun metadataChanges() {
        val key = "etc/test.txt"
        val base = Run(PaxStreamExample.system).also { it.prepare() }.archive()
        val changes = listOf<(PaxStreamNode) -> PaxStreamNode>({ it.with(type = "alternate") }, { it.with(mode = "0600") },
            { it.with(uid = 1) }, { it.with(gid = 1) })
        for ((index, change) in changes.withIndex()) {
            val example = PaxStreamExample.system.change(key, change)
            val run = Run(example)
            // The value recorded for pax1/Changed/test.tar in the verified result.json; that file itself is not read.
            run.prepare(expected = if (index == 0) "e8b7907082f0e7d73845edd6294443ed06142095eddf8af985fe5b57bafd1980" else null)
            compareAll(example, run.archive())
            val old = PaxStreamReader.read(base.inputStream())
            val new = PaxStreamReader.read(run.archive().inputStream())
            same("changed entries", old.zip(new).filter { it.first != it.second }.map { it.first.path }, listOf(key))
            check(payloads(base).zip(payloads(run.archive())).all { (a, b) -> a.contentEquals(b) }) { "payload changed" }
        }
        val later = Run(PaxStreamExample.system)
        later.prepare(epoch = EPOCH + 1)
        same("epoch", PaxStreamReader.read(later.archive().inputStream()), PaxStreamExample.system.entries(EPOCH + 1))
    }

    @Test fun disagreement() {
        fun case(what: String, message: String? = null, epoch: Long = EPOCH, edit: (Run) -> Unit) {
            val run = Run(PaxStreamExample.system)
            run.prepare()
            val before = run.state()
            edit(run)
            rejected(what, message) { run.prepare(epoch) }
            same("$what: previous result", run.state(), before)
        }
        fun replace(run: Run, name: String, from: String, to: String) {
            val text = Files.readString(run.file(name))
            check(from in text) { "ineffective edit" }
            Files.writeString(run.file(name), text.replace(from, to))
        }
        val empty = PaxStreamArchive.digest(ByteArray(0))
        case("fs_config", "Metadata mismatch") { replace(it, "fs_config", " 0640 ", " 0644 ") }
        case("file_contexts", "Metadata mismatch") { replace(it, "file_contexts", "system_test", "system_etc") }
        case("declaration only", "Metadata mismatch") { replace(it, "declarations.tsv", "\t2000\t", "\t2001\t") }
        case("binding", "BINDING") { replace(it, "declarations.tsv", "b".repeat(64), "c".repeat(64)) }
        case("undeclared type", "UNRESOLVED_TYPE") { replace(it, "inventory.tsv", "type\tsystem_test\n", "type\tother\n") }
        case("capability evidence", "CAPABILITY_UNPROVEN") { replace(it, "inventory.tsv", "\tregular\t0x0\t", "\tregular\t-\t") }
        case("capability", "CAPABILITY_UNSUPPORTED") { replace(it, "inventory.tsv", "\tregular\t0x0\t", "\tregular\t0x1\t") }
        case("missing uid", "UID") { replace(it, "declarations.tsv", "\t1000\t2000\t", "\t-\t2000\t") }
        case("content digest", "Content mismatch") { replace(it, "inventory.tsv", empty, "0".repeat(64)) }
        case("content bytes", "Content mismatch") { Files.writeString(it.file("tree/etc/test.txt"), "ordinary test filE\n") }
        case("extra file", "Tree differs") { Files.createFile(it.file("tree/extra")) }
        case("missing file", "Tree differs") { Files.delete(it.file("tree/etc/test.txt")) }
        case("symbolic link") {
            Files.move(it.file("tree/etc/test.txt"), it.file("outside"))
            Files.createSymbolicLink(it.file("tree/etc/test.txt"), it.file("outside"))
        }
        case("hard link") { Files.createLink(it.file("alias"), it.file("tree/etc/test.txt")) }
        case("linked document", "inventory is missing or linked") {
            Files.move(it.file("inventory.tsv"), it.file("moved"))
            Files.createSymbolicLink(it.file("inventory.tsv"), it.file("moved"))
        }
        case("epoch 0", epoch = 0) {}
        case("epoch 2^32", epoch = 1L shl 32) {}
        val wide = Run(PaxStreamExample.system.change("etc/test.txt") { it.with(uid = 2097152) })
        rejected("uid wider than the header") { wide.prepare() }
        same("nothing published", wide.state(), emptyMap<String, String>())
        val foreign = Run(PaxStreamExample.system)
        Files.writeString(foreign.output.resolve("other.txt"), "keep")
        rejected("foreign file", "foreign file") { foreign.prepare() }
        same("foreign file kept", foreign.state(), mapOf("other.txt" to PaxStreamArchive.digest("keep".encodeToByteArray())))
    }

    /** ErofsPax has no known defect to trigger this check, so the archive content is altered after reading. */
    @Test fun readback() {
        val example = PaxStreamExample.system
        val entries = example.entries(EPOCH)
        fun compare(actual: List<PaxStreamReader.Entry>) =
            PaxStreamArchive.compare(actual, example.inventory, example.declarations, EPOCH)
        compare(entries)
        val edits = mapOf<String, (PaxStreamReader.Entry) -> PaxStreamReader.Entry>(
            "path" to { it.copy(path = it.path + "x") }, "mode" to { it.copy(mode = "0700") }, "uid" to { it.copy(uid = it.uid + 1) },
            "gid" to { it.copy(gid = it.gid + 1) }, "label" to { it.copy(label = "u:object_r:alternate:s0") },
            "epoch" to { it.copy(epoch = EPOCH + 1) }, "digest" to { it.copy(sha256 = "0".repeat(64)) },
            "kind" to { it.copy(sha256 = if (it.sha256 == null) PaxStreamArchive.digest(ByteArray(0)) else null) })
        for ((what, edit) in edits) for (index in entries.indices) {
            rejected("$what of entry $index", "differs from the inventory") {
                compare(entries.mapIndexed { at, entry -> if (at == index) edit(entry) else entry })
            }
        }
        rejected("missing entry", "entry count") { compare(entries.dropLast(1)) }
        rejected("repeated entry", "entry count") { compare(entries + entries.last()) }
        rejected("order", "differs from the inventory") { compare(entries.reversed()) }
    }

    @Test fun checksumRollback() {
        val run = Run(PaxStreamExample.system)
        val right = GOLDEN
        val wrong = right.dropLast(1) + if (right.last() == Char(0x30)) "1" else "0"
        rejected("first result", "archive SHA-256 differs") { run.prepare(expected = wrong) }
        same("nothing published", run.state(), emptyMap<String, String>())
        run.prepare(expected = right)
        val before = run.state()
        rejected("next result", "archive SHA-256 differs") { run.prepare(epoch = EPOCH + 1, expected = right) }
        same("previous result", run.state(), before)
        for (bad in listOf("", "0", right.uppercase(), "$right ")) rejected("format of the expected value") { run.prepare(expected = bad) }
        same("previous result", run.state(), before)
    }

    @Test fun publishRollback() {
        for (previous in listOf(true, false)) for (failing in 1..if (previous) 4 else 2) {
            val stage = fresh()
            val output = fresh()
            for (name in listOf("image.tar", "receipt.tsv")) {
                Files.writeString(stage.resolve(name), "new $name")
                if (previous) Files.writeString(output.resolve(name), "old $name")
            }
            var step = 0
            rejected("step $failing", "injected") {
                PaxStreamArchive.publish(stage, output) { from, to ->
                    // What a killed process would leave behind: never an archive next to a receipt of another generation.
                    val left = listOf("image.tar", "receipt.tsv").map { output.resolve(it) }.filter { Files.exists(it) }
                    check(left.size < 2 || left.map { Files.readString(it).take(3) }.toSet().size == 1) { "mixed pair" }
                    check(++step != failing) { "injected" }
                    Files.move(from, to)
                }
            }
            same("moves", step, failing)
            for (name in listOf("image.tar", "receipt.tsv")) {
                same("restored $name", output.resolve(name).takeIf { Files.exists(it, NOFOLLOW_LINKS) }?.let { Files.readString(it) },
                    "old $name".takeIf { previous })
            }
        }
    }

    @Test fun documents() {
        val example = PaxStreamExample.vendor
        val inventory = PaxStreamDocuments.encode(example.inventory)
        val declarations = PaxStreamDocuments.encode(example.declarations)
        check(PaxStreamDocuments.encode(PaxStreamDocuments.inventory(inventory)).contentEquals(inventory))
        check(PaxStreamDocuments.encode(PaxStreamDocuments.declarations(declarations)).contentEquals(declarations))
        same("inventory", PaxStreamDocuments.inventory(inventory).digests, example.inventory.digests)
        same("declarations", PaxStreamDocuments.declarations(declarations).entries.toSet(), example.declarations.entries.toSet())
        val text = String(inventory, Charsets.US_ASCII)
        val row = text.lines().first { it.startsWith("node\tbin/tool\t") }
        val bad = mapOf(
            "other document" to String(declarations, Charsets.US_ASCII),
            "version" to text.replaceFirst("inventory\t1", "inventory\t2"),
            "no final newline" to text.dropLast(1),
            "CRLF" to text.replace("\n", "\r\n"),
            "cut at a line" to text.lines().dropLast(3).joinToString("\n", postfix = "\n"),
            "removed row" to text.replace("$row\n", ""),
            "rows after the end" to text + "node\tx\tdirectory\t0x0\t-\n",
            "unknown kind" to text.replace("\tregular\t", "\tfile\t"),
            "unknown row" to text.replace("node\tbin/tool", "nodes\tbin/tool"),
            "extra column" to text.replace(row, row + "\t"),
            "duplicate node" to text.replace("$row\n", "$row\n$row\n").replace("end\t13", "end\t14"),
            "capability spelling" to text.replace(row, row.replace("0x0", "0x00")),
            "directory digest" to text.replace("node\tbin\tdirectory\t0x0\t-", "node\tbin\tdirectory\t0x0\t" + "0".repeat(64)),
            "missing digest" to text.replace(row, row.dropLast(64) + "-"),
            "empty path" to text.replace("node\t.\t", "node\t\t"),
            "control byte" to text.replace("bin/tool", "bin/\u0001ool"),
            "not ASCII" to text.replace("bin/tool", "bin/\u0442ool"),
            "empty" to "",
        )
        check(text.endsWith("end\t13\n"))
        for ((what, value) in bad) {
            check(value != text) { "ineffective edit: $what" }
            rejected(what) { PaxStreamDocuments.inventory(value.encodeToByteArray()) }
        }
        val lines = String(declarations, Charsets.US_ASCII)
        for ((from, to) in listOf("\t2000\t" to "\t02000\t", "\t2000\t" to "\t-1\t", "\t2097151\t" to "\t2147483648\t", "entry\t" to "node\t")) {
            rejected("$from -> $to") { PaxStreamDocuments.declarations(lines.replaceFirst(from, to).also { check(it != lines) }.encodeToByteArray()) }
        }
    }

    /** Header checksums are repaired after the change, so every single byte has to be covered by a rule of its own. */
    @Test fun everyByte() {
        var changed = 0
        for (example in listOf(PaxStreamExample.system, PaxStreamExample.vendor, PaxStreamExample.links, PaxStreamExample.capable)) {
            val tar = Run(example).also { it.prepare() }.archive()
            val expected = example.entries(EPOCH)
            val headers = mutableListOf<Int>()
            var at = 0
            while (tar[at] != 0.toByte()) {
                headers += at
                at += 512 + (String(tar, at + 124, 11, Charsets.US_ASCII).toInt(8) + 511) / 512 * 512
            }
            fun differs(bytes: ByteArray) = runCatching { PaxStreamReader.read(bytes.inputStream()) }
                .fold({ it != expected }, { it is IllegalArgumentException })
            for (position in tar.indices) for (bit in listOf(1, 0x40)) {
                val copy = tar.copyOf()
                copy[position] = (copy[position].toInt() xor bit).toByte()
                check(differs(copy)) { "byte $position is not checked" }
                val header = headers.firstOrNull { position in it until it + 512 } ?: continue
                if (position - header in 148..155) continue
                val sum = (0 until 512).sumOf { if (it in 148..155) 0x20 else copy[header + it].toInt() and 0xff }
                sum.toString(8).padStart(6, Char(0x30)).encodeToByteArray().copyInto(copy, header + 148)
                check(differs(copy)) { "byte $position is covered by the checksum only" }
                changed++
            }
            for (length in tar.indices step 256) check(differs(tar.copyOf(length))) { "cut at $length" }
            check(differs(tar + 0)) { "trailing byte" }
        }
        println("  header bytes with a repaired checksum: $changed")
    }
}
