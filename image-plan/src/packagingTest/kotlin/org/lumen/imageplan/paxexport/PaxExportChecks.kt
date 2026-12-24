// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.paxexport

import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.ImageMetadataWriter.Binding
import org.lumen.imageplan.ImageMetadataWriter.Declaration
import org.lumen.imageplan.ImageMetadataWriter.Declarations
import org.lumen.imageplan.ImageMetadataWriter.Kind
import org.lumen.imageplan.ImageMetadataWriter.VerifiedInventory
import org.lumen.imageplan.ImageMetadataWriter.VerifiedNode
import org.lumen.imageplan.Planner
import org.lumen.imageplan.digest
import org.lumen.imageplan.packwire.PackWireLayout
import org.lumen.tracks.gateproof.GateReceipt
import paxstream.PaxStreamDocuments
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.attribute.PosixFilePermissions
import java.util.Locale

private const val SYSTEM = "u:object_r:system_file:s0"
private const val SHELL = "u:object_r:shell_exec:s0"
// printf 'content of bin/sample' | sha256sum, not computed by the code under test.
private const val SAMPLE_SHA = "d013bf06dd6e70a034cc9f5a3da343221c65bccc16654da60d05dc88d213e96c"
private const val SMALL = 64 * 1024L
private const val PAGE = 4096L

/**
 * The volume that the full-disk group fills up. An ordinary directory would stand for the whole disk around it.
 * ci/local.gradle.kts holds checkAll to the same terms before any suite starts.
 */
private class SmallVolume(val separate: Boolean = true, val total: Long = SMALL, val usable: Long = SMALL,
                          val empty: Boolean = true, val writable: Boolean = true) {
    fun accept(name: Any) {
        val problem = when {
            !separate -> "not a file system of its own"
            total != SMALL -> "$total bytes in size instead of $SMALL"
            usable != SMALL -> "$usable bytes free instead of $SMALL"
            !empty -> "not empty"
            !writable -> "not writable"
            else -> return
        }
        throw IllegalArgumentException("small file system $name: $problem")
    }

    companion object {
        /** Reads metadata only, nothing is written to find out. */
        fun accept(path: Path) {
            require(Files.isDirectory(path, NOFOLLOW_LINKS) && path.toRealPath() == path) {
                "small file system $path: not a canonical directory"
            }
            fun device(at: Path) = Files.getAttribute(at, "unix:dev", NOFOLLOW_LINKS)
            val store = Files.getFileStore(path)
            SmallVolume(path.parent != null && device(path) != device(path.parent), store.totalSpace, store.usableSpace,
                Files.list(path).use { it.findAny().isEmpty }, Files.isWritable(path)).accept(path)
        }
    }
}

/** Size of a file that leaves [room] pages of [usable] bytes. Bounded as a Long, before it can become an array size. */
private fun fillerSize(usable: Long, room: Int): Int {
    require(usable in 0..SMALL) { "$usable bytes free on a file system of $SMALL" }
    val size = usable - room * PAGE
    require(size >= 0) { "$usable bytes free, less than $room pages" }
    return size.toInt()
}

/** A layout of the teaching tables with synthetic owners, labels, neighbours and content. */
private class Sample(val layout: AppLayout, flavour: String = "one") {
    val binding = Binding(layout.identity, digest("synthetic base"), "system")
    val files = layout.entries.map { it.path } + listOf("bin/sample", "etc/empty.conf")
    private val dirs = files.flatMap { path ->
        path.split('/').dropLast(1).runningFold("") { a, b -> if (a.isEmpty()) b else "$a/$b" }
    }.toSet() + "etc/nothing"
    val census = VerifiedInventory(binding, dirs.map { VerifiedNode(it, Kind.DIRECTORY, 0uL) } +
        files.map { VerifiedNode(it, Kind.REGULAR, 0uL) }, setOf("system_file", "shell_exec"))
    private val wanted = layout.entries.associate { it.path to it.attributes }
    val declarations = Declarations(binding, census.nodes.map { node ->
        val path = node.relativePath
        Declaration(path, when {
            node.kind == Kind.DIRECTORY -> ImageAttributes("0755", 0, if (path == "bin") 2000 else 0, SYSTEM)
            path == "bin/sample" -> ImageAttributes("0755", 0, 2000, SHELL)
            else -> ImageAttributes(wanted[path]?.mode ?: "0644", wanted[path]?.uid ?: 0, wanted[path]?.gid ?: 0, SYSTEM)
        })
    })
    val digests = files.associateWith { digest(if (flavour == "one") "content of $it" else "$flavour content of $it") }
    val content = PaxExportContent(binding, PaxExport.censusId(census), digests)

    fun export(to: Path, census: VerifiedInventory = this.census, declarations: Declarations = this.declarations,
               content: PaxExportContent = this.content, layout: AppLayout = this.layout) =
        PaxExport.export(layout, census, declarations, content, to)
}

private class Checks(planner: Planner, private val scratch: Path, private val small: Path) {
    private val layouts = planner.registry.matrix().filter { it.boundary != Boundary.HOLD }
        .map { AppLayout.resolve(planner, it.profile.id, it.stock) }
    private val erofs = layouts.filter { it.declaration.profile.capabilities.fs == "erofs" }
    private val one = Sample(erofs.minBy { it.entries.size })
    private val two = Sample(one.layout, "two")
    private val foreignLayout = erofs.first { it.identity != one.layout.identity }
    private var refused = 0

    private fun fresh(name: String): Path = Files.createDirectory(scratch.resolve(name))

    /** Everything below [dir], hidden names included, with the bytes. */
    private fun state(dir: Path): Map<String, String> = Files.walk(dir).use { all ->
        all.toList().associate { path ->
            dir.relativize(path).toString() to when {
                Files.isSymbolicLink(path) -> "link ${Files.readSymbolicLink(path)}"
                Files.isDirectory(path, NOFOLLOW_LINKS) -> "directory"
                else -> digest(Files.readAllBytes(path))
            }
        }
    }

    private fun refuse(name: String, text: String, action: () -> Unit) {
        val failure = runCatching(action).exceptionOrNull()
        check(failure is IllegalArgumentException && failure.message.orEmpty().contains(text)) { "$name: wanted '$text', got $failure" }
        println("  REFUSED $name: ${failure.message}")
        refused++
    }

    /** Refused both without and with an earlier delivery; neither run may leave a trace. */
    private fun denied(name: String, text: String, action: (Path) -> Unit) {
        val dir = fresh(name)
        refuse(name, text) { action(dir.resolve("out")) }
        check(state(dir).size == 1) { "$name: something is left" }
        two.export(dir.resolve("out"))
        val before = state(dir)
        check(before.size == 7)
        refuse("$name, earlier delivery", text) { action(dir.resolve("out")) }
        check(state(dir) == before) { "$name: earlier delivery changed" }
    }

    /** The consumer's view, using only its own codec and /36. */
    private fun consume(dir: Path, s: Sample) {
        fun bytes(name: String) = Files.readAllBytes(dir.resolve(name))
        val inventory = PaxStreamDocuments.inventory(bytes("inventory.tsv"))
        val declarations = PaxStreamDocuments.declarations(bytes("declarations.tsv"))
        check(inventory.census.binding == s.binding && declarations.binding == s.binding)
        check(inventory.census.nodes.size == s.census.nodes.size && inventory.census.nodes.toSet() == s.census.nodes.toSet())
        check(inventory.census.resolvedSelinuxTypes == s.census.resolvedSelinuxTypes && inventory.digests == s.digests)
        check(declarations.entries.size == s.declarations.entries.size && declarations.entries.toSet() == s.declarations.entries.toSet())
        val output = ImageMetadataWriter.render(inventory.census, declarations)
        check(output.fsConfig.contentEquals(bytes("fs_config")) && output.fileContexts.contentEquals(bytes("file_contexts")))
    }

    fun delivery() {
        val dir = fresh("delivery")
        val out = dir.resolve("out")
        val receipt = one.export(out)
        check(Files.list(out).use { all -> all.map { it.fileName.toString() }.toList().sorted() } ==
            listOf("declarations.tsv", "file_contexts", "fs_config", "inventory.tsv", "layout.txt"))
        check(state(dir).keys == setOf("", "out") + PaxExport.names.map { "out/$it" } && receipt.leftover == null)
        check(receipt.sha256ByName == PaxExport.names.associateWith { digest(Files.readAllBytes(out.resolve(it))) })
        consume(out, one)
        // The three files are those of /53, byte for byte.
        val direct = dir.resolve("direct")
        PackWireLayout.export(one.layout, one.census, one.declarations, direct)
        for (name in listOf("fs_config", "file_contexts", "layout.txt"))
            check(Files.mismatch(direct.resolve(name), out.resolve(name)) == -1L)
        // Written by hand from the format, not by the codec.
        val inventory = Files.readString(out.resolve("inventory.tsv")).lines()
        check(inventory.take(4) == listOf("paxstream-inventory\t1", "layout\t${one.layout.identity}",
            "base\t${digest("synthetic base")}", "partition\tsystem"))
        check("node\t.\tdirectory\t0x0\t-" in inventory && "node\tbin/sample\tregular\t0x0\t$SAMPLE_SHA" in inventory)
        val declarations = Files.readString(out.resolve("declarations.tsv")).lines()
        check(declarations.first() == "paxstream-declarations\t1" && "entry\tbin/sample\t0755\t0\t2000\t$SHELL" in declarations)
        val row = one.layout.declaration
        println("  layout=${row.profile.id}-${row.stock} files=${one.files.size} nodes=${one.census.nodes.size}")
        for ((name, sha) in receipt.sha256ByName.toSortedMap()) println("  $sha  $name")
    }

    fun repeat() {
        val dir = fresh("repeat")
        val first = one.export(dir.resolve("a")).sha256ByName
        val turned = one.census.copy(nodes = one.census.nodes.reversed(),
            resolvedSelinuxTypes = one.census.resolvedSelinuxTypes.reversed().toSet())
        check(PaxExport.censusId(turned) == PaxExport.censusId(one.census))
        val content = one.content.copy(sha256ByPath = one.digests.entries.reversed().associate { it.key to it.value })
        val old = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            val again = one.export(dir.resolve("b"), turned,
                one.declarations.copy(entries = one.declarations.entries.reversed()), content).sha256ByName
            check(again == first) { "input order or locale leaks into the files" }
        } finally {
            Locale.setDefault(old)
        }
        val same = one.export(dir.resolve("a"))
        check(same.sha256ByName == first && same.leftover == null)
        val other = two.export(dir.resolve("a")).sha256ByName
        check(other.filter { first[it.key] != it.value }.keys == setOf("inventory.tsv")) { "only content digests changed" }
        consume(dir.resolve("a"), two)
        check(one.export(dir.resolve("a")).sha256ByName == first)
        check(state(dir).size == 13) { "residue after replacement" }
    }

    fun composition() {
        fun with(map: Map<String, String>) = one.content.copy(sha256ByPath = map)
        val app = one.layout.entries.first().path
        denied("no-digests", "content digest is missing") { one.export(it, content = with(emptyMap())) }
        denied("one-digest-missing", "content digest is missing") { one.export(it, content = with(one.digests - app)) }
        denied("extra-digest", "foreign path") { one.export(it, content = with(one.digests + ("bin/other" to SAMPLE_SHA))) }
        denied("renamed-digest", "foreign path") { one.export(it, content = with(one.digests - app + ("$app/" to SAMPLE_SHA))) }
        denied("climbing-digest", "foreign path") { one.export(it, content = with(one.digests + ("../$app" to SAMPLE_SHA))) }
        denied("directory-digest", "foreign path") { one.export(it, content = with(one.digests + ("bin" to SAMPLE_SHA))) }
        denied("root-digest", "foreign path") { one.export(it, content = with(one.digests + ("" to SAMPLE_SHA))) }
        for ((name, bad) in listOf("upper" to SAMPLE_SHA.uppercase(), "short" to SAMPLE_SHA.drop(1), "dash" to "-", "empty" to "",
            "tabbed" to "$SAMPLE_SHA\tx"))
            denied("digest-$name", "inventory: ") { one.export(it, content = with(one.digests + (app to bad))) }

        // A census with a matching identity and digests, so that only the metadata side can object.
        fun census(nodes: List<VerifiedNode>, out: Path, declarations: Declarations = one.declarations) {
            val census = one.census.copy(nodes = nodes)
            val regular = nodes.filter { it.kind == Kind.REGULAR }.map { it.relativePath }.toSet()
            one.export(out, census, declarations, one.content.copy(censusSha256 = PaxExport.censusId(census),
                sha256ByPath = (one.digests + ("../bin/x" to SAMPLE_SHA)).filterKeys { it in regular }))
        }
        val nodes = one.census.nodes
        denied("layout-file-missing", "layout file missing from the inventory") {
            census(nodes.filter { n -> n.relativePath != app }, it,
                one.declarations.copy(entries = one.declarations.entries.filter { d -> d.relativePath != app }))
        }
        denied("node-missing", "EXTRA_DECLARATION") { census(nodes.filter { n -> n.relativePath != "bin/sample" }, it) }
        denied("node-twice", "DUPLICATE_NODE") { census(nodes + nodes.last(), it) }
        denied("node-climbs", "PATH") { census(nodes + VerifiedNode("../bin/x", Kind.REGULAR, 0uL), it) }
        denied("node-link", "UNSUPPORTED_KIND") {
            census(nodes.map { n -> if (n.relativePath == "bin/sample") n.copy(kind = Kind.SYMLINK) else n }, it)
        }
        denied("capabilities-unknown", "CAPABILITY_UNPROVEN") {
            census(nodes.map { n -> if (n.relativePath == "bin/sample") n.copy(verifiedCapabilityMask = null) else n }, it)
        }
        fun declared(change: (ImageAttributes) -> ImageAttributes) = one.declarations.copy(entries =
            one.declarations.entries.map { if (it.relativePath == app) it.copy(attributes = change(it.attributes)) else it })
        denied("declaration-missing", "MISSING_DECLARATION") {
            one.export(it, declarations = one.declarations.copy(entries = one.declarations.entries.drop(1)))
        }
        denied("label-unknown", "LABEL") { one.export(it, declarations = declared { a -> a.copy(label = null) }) }
        denied("owner-unknown", "UID") { one.export(it, declarations = declared { a -> a.copy(uid = null) }) }
        denied("mode-of-layout", "contradicts the layout") { one.export(it, declarations = declared { a -> a.copy(mode = "0600") }) }
    }

    fun context() {
        val other = digest("other")
        for ((name, binding) in listOf("layout" to one.binding.copy(layoutId = other),
            "base" to one.binding.copy(baseArtifactSha256 = other), "partition" to one.binding.copy(partition = "vendor")))
            denied("content-of-other-$name", "another binding") { one.export(it, content = one.content.copy(binding = binding)) }
        // Same binding and the same regular files, so the set of paths alone would not reveal the mix-up.
        val typed = one.census.copy(resolvedSelinuxTypes = one.census.resolvedSelinuxTypes + "vendor_file")
        denied("content-of-other-census", "another census") { one.export(it, census = typed) }
        val wider = one.census.copy(nodes = one.census.nodes + VerifiedNode("etc/more", Kind.DIRECTORY, 0uL))
        denied("census-with-one-more-directory", "another census") { one.export(it, census = wider) }
        denied("census-id-missing", "another census") { one.export(it, content = one.content.copy(censusSha256 = "")) }
        denied("declarations-of-other-base", "BINDING") {
            one.export(it, declarations = one.declarations.copy(binding = one.binding.copy(baseArtifactSha256 = other)))
        }
        denied("other-layout", "metadata of another layout") { one.export(it, layout = foreignLayout) }
        denied("ext4-layout", "not an EROFS layout") {
            one.export(it, layout = layouts.first { l -> l.declaration.profile.capabilities.fs == "ext4" })
        }
    }

    fun occupied() {
        val dir = fresh("occupied")
        fun keep(name: String, text: String = "occupied output", prepare: (Path) -> Unit) {
            val out = dir.resolve(name)
            prepare(out)
            val before = state(dir)
            refuse("occupied by $name", text) { one.export(out) }
            check(state(dir) == before) { "$name: foreign data changed" }
        }
        keep("file") { Files.writeString(it, "mine") }
        keep("only-three") { PackWireLayout.export(one.layout, one.census, one.declarations, it) }
        keep("sixth") { one.export(it); Files.writeString(it.resolve("note"), "mine") }
        keep("linked-file") {
            one.export(it)
            Files.move(it.resolve("inventory.tsv"), dir.resolve("aside"))
            Files.createSymbolicLink(it.resolve("inventory.tsv"), dir.resolve("aside"))
        }
        val real = dir.resolve("real").also { one.export(it) }
        keep("link") { Files.createSymbolicLink(it, real) }
        refuse("parent is a link", "unsafe output") { one.export(dir.resolve("link/inner")) }
        refuse("climbing output", "unsafe output") { one.export(dir.resolve("x/../out")) }
        refuse("relative output", "unsafe output") { one.export(Path.of("out")) }
        val empty = Files.createDirectory(dir.resolve("empty"))
        one.export(empty)
        consume(empty, one)
    }

    fun interrupted() {
        fun rename(from: Path, to: Path) { Files.move(from, to, ATOMIC_MOVE) }
        fun run(out: Path, step: (Int) -> Unit) {
            var n = 0
            PaxExport.export(one.layout, one.census, one.declarations, one.content, out) { a, b -> step(++n); rename(a, b) }
        }
        fun failing(out: Path, vararg at: Int) =
            runCatching { run(out) { if (it in at) throw IOException("step $it") } }.exceptionOrNull()

        val first = fresh("interrupted-first")
        check(failing(first.resolve("out"), 1)?.message == "step 1" && state(first).size == 1)

        val dir = fresh("interrupted")
        val out = dir.resolve("out")
        two.export(out)
        val before = state(dir)
        for (at in 1..2) check(failing(out, at)?.message == "step $at" && state(dir) == before) { "step $at" }
        // The earlier delivery cannot be put back either: it is kept, and the error names the place.
        val lost = checkNotNull(failing(out, 2, 3))
        val kept = Path.of(lost.suppressed.single().message!!.substringAfter("kept in "))
        check(lost.message == "step 2" && Files.notExists(out) && Files.notExists(kept.resolveSibling("new")))
        consume(kept, two)
        rename(kept, out)
        Files.delete(kept.parent)
        check(state(dir) == before)

        // What an observer finds at each step: the old five, then nothing, then the new five.
        run(out) { step ->
            if (step == 1) consume(out, two) else check(Files.notExists(out, NOFOLLOW_LINKS))
            val staged = Files.list(dir).use { all -> all.toList() }.single { it != out }.resolve("new")
            consume(staged, one)
        }
        consume(out, one)
        check(state(dir).size == 7)

        // The replaced delivery cannot be removed: still a success, and the receipt names the remains.
        val receipt = PaxExport.export(two.layout, two.census, two.declarations, two.content, out) { a, b ->
            rename(a, b)
            if (b == out) Files.setPosixFilePermissions(a.resolveSibling("previous"), PosixFilePermissions.fromString("r-x------"))
        }
        consume(out, two)
        val left = checkNotNull(receipt.leftover)
        consume(left.resolve("previous"), one)
        check(Files.notExists(left.resolve("new")))
        // The next run of this check has to be able to clean its own scratch directory.
        Files.setPosixFilePermissions(left.resolve("previous"), PosixFilePermissions.fromString("rwx------"))
    }

    /** What [full] may be let loose on. The sizes are plain numbers, no volume of such a size is involved. */
    fun volume() {
        val wraps = (1L shl 32) + SMALL // toInt() makes 64 KiB of it
        check(wraps.toInt().toLong() == SMALL)
        SmallVolume().accept("exact")
        for (size in listOf(-1L, 0L, SMALL - PAGE, SMALL - 1, SMALL + 1, SMALL + PAGE, Int.MAX_VALUE.toLong(), wraps, 1L shl 40, Long.MAX_VALUE)) {
            refuse("volume of $size", "$size bytes in size") { SmallVolume(total = size, usable = size).accept("sample") }
            refuse("volume with $size free", "$size bytes free") { SmallVolume(usable = size).accept("sample") }
        }
        refuse("volume inside another", "not a file system of its own") { SmallVolume(separate = false).accept("sample") }
        refuse("volume in use", "not empty") { SmallVolume(empty = false).accept("sample") }
        refuse("volume without write access", "not writable") { SmallVolume(writable = false).accept("sample") }

        check(fillerSize(SMALL, 0) == 65536 && fillerSize(SMALL, 5) == 45056 && fillerSize(5 * PAGE, 5) == 0)
        for (size in listOf(-1L, SMALL + 1, Int.MAX_VALUE + 1L, wraps, Long.MAX_VALUE))
            refuse("filler from $size", "$size bytes free on") { fillerSize(size, 0) }
        refuse("filler without room", "less than 5 pages") { fillerSize(5 * PAGE - 1, 5) }

        // The directories of this run belong to a larger file system. Looking at them must not leave a trace.
        val dir = fresh("volume")
        val plain = Files.createDirectory(dir.resolve("plain"))
        Files.createSymbolicLink(dir.resolve("link"), plain)
        Files.writeString(dir.resolve("file"), "mine")
        val before = state(dir)
        refuse("volume is an ordinary directory", "not a file system of its own") { SmallVolume.accept(plain) }
        for (name in listOf("link", "file", "missing", "plain/../plain"))
            refuse("volume is $name", "not a canonical directory") { SmallVolume.accept(dir.resolve(name)) }
        refuse("volume is relative", "not a canonical directory") { SmallVolume.accept(Path.of(".")) }
        for (selection in listOf("all", "full"))
            refuse("$selection on an ordinary directory", "not a file system of its own") {
                main(arrayOf("$dir/no-module", "$dir/no-scratch", "$plain", selection))
            }
        check(state(dir) == before) { "a refused volume was touched" }
    }

    /** Real ENOSPC on a tmpfs, with room for some of the new files only. */
    fun full() {
        val out = small.resolve("out")
        two.export(out)
        val before = state(small)
        val pages = PaxExport.names.sumOf { (Files.size(out.resolve(it)) + 4095) / 4096 }.toInt()
        val filler = small.resolve("filler")
        for (room in 0 until pages) {
            Files.write(filler, ByteArray(fillerSize(Files.getFileStore(small).usableSpace, room)), CREATE_NEW)
            val failure = runCatching { one.export(out) }.exceptionOrNull()
            check(failure is IOException && failure.message.orEmpty().contains("No space left")) { "room $room: $failure" }
            println("  room=$room of $pages: ${failure.message?.substringAfterLast('/')}")
            Files.delete(filler)
            check(state(small) == before) { "room $room: earlier delivery changed" }
        }
        Files.write(filler, ByteArray(fillerSize(Files.getFileStore(small).usableSpace, pages)), CREATE_NEW)
        one.export(out)
        consume(out, one)
    }

    /** The process disappears before step [at]; the next process checks the result. */
    fun halt(at: Int) {
        val out = fresh("halt-$at").resolve("out")
        two.export(out)
        var n = 0
        PaxExport.export(one.layout, one.census, one.declarations, one.content, out) { a, b ->
            if (++n == at) Runtime.getRuntime().halt(40 + at)
            Files.move(a, b, ATOMIC_MOVE)
        }
        error("not halted")
    }

    fun halted() {
        for (at in 1..2) {
            val dir = scratch.resolve("halt-$at")
            val out = dir.resolve("out")
            val staging = Files.list(dir).use { all -> all.toList() }.single { it != out }
            check(staging.fileName.toString().startsWith(".out.paxexport-"))
            consume(staging.resolve("new"), one)
            if (at == 1) consume(out, two) else {
                check(Files.notExists(out, NOFOLLOW_LINKS))
                consume(staging.resolve("previous"), two)
            }
            val left = state(staging)
            one.export(out)
            consume(out, one)
            check(state(staging) == left) { "remains of another run were touched" }
        }
    }

    fun summary() { if (refused > 0) println("REFUSALS $refused") }
}

fun main(args: Array<String>) {
    require(args.size == 4) { "usage: registry scratch small|- selection" }
    val limited = args[2] != "-"
    // Before anything is read or written. The other groups never touch the volume and run without one.
    if (limited && args[3] in setOf("all", "full")) SmallVolume.accept(Path.of(args[2]))
    val (registry, scratch, small) = listOf(args[0], args[1], if (limited) args[2] else args[1]).map { Path.of(it).toRealPath() }
    val checks = Checks(Planner.unreviewed(registry), scratch, small)
    val groups = linkedMapOf("delivery" to checks::delivery, "repeat" to checks::repeat, "composition" to checks::composition,
        "context" to checks::context, "occupied" to checks::occupied, "interrupted" to checks::interrupted,
        "volume" to checks::volume, "full" to checks::full)
    val single = mapOf("halt1" to { checks.halt(1) }, "halt2" to { checks.halt(2) }, "halted" to checks::halted)
    require(limited || args[3] != "full") { "group full needs a small file system" }
    val selected = if (args[3] == "all") groups.filterKeys { limited || it != "full" } else
        mapOf(args[3] to requireNotNull(groups[args[3]] ?: single[args[3]]) { "unknown selection" })
    val passed = mutableListOf<String>()
    for ((name, group) in selected) {
        println("RUN $name")
        group()
        println("OK $name")
        passed += name
    }
    checks.summary()
    println("PAXEXPORT GROUPS ${selected.size}" + if (args[3] == "all" && !limited) " NOT_TESTED full: no small file system" else "")
    // All groups, "full" included when it had no volume. The steps in [single] need three processes and are never part of "all".
    GateReceipt.asked()?.write(groups.keys, passed)
}
