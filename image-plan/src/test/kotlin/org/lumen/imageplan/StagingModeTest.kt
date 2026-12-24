// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.io.FilterInputStream
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.Security
import org.lumen.tracks.gateproof.GateReceipt

// Host modes of the projection staging under the umask this JVM inherited. Neutral bytes only, no application.
// Nodes are inspected when they appear, before their first byte, because a later chmod would hide a wide start.
private const val PRIVATE_DIR = 0x1c0 // 0700
private const val PRIVATE_FILE = 0x180 // 0600

private fun mode(path: Path) = Files.getAttribute(path, "unix:mode", NOFOLLOW_LINKS) as Int and 0xfff
private fun octal(mode: Int) = mode.toString(8)
private fun mode(path: Path, wanted: Int) =
    check(mode(path) == wanted) { "${path.fileName} is ${octal(mode(path))}, not ${octal(wanted)}" }

private fun directories(root: Path) = Files.walk(root).use { all -> all.filter { Files.isDirectory(it, NOFOLLOW_LINKS) }.toList() }
private fun Path.create(mode: Int): Path = apply {
    Files.createDirectory(this)
    Files.setAttribute(this, "unix:mode", mode)
}

private fun denied(issue: ProjectionMetadataAudit.Issue, action: () -> Unit) {
    val failure = runCatching(action).exceptionOrNull()
    check(failure is ProjectionMetadataAudit.Mismatch && failure.issue == issue) { "expected $issue, got $failure" }
}

/** Mode, time and content of everything below [top], as it is on disk. */
private fun onDisk(top: Path): List<String> = Files.walk(top).use { all ->
    all.toList().filter { it != top }.map { path ->
        val content = if (Files.isDirectory(path, NOFOLLOW_LINKS)) "-" else digest(Files.readAllBytes(regular(path)))
        listOf(top.relativize(path), octal(mode(path)), Files.getLastModifiedTime(path, NOFOLLOW_LINKS).toMillis(), content)
            .joinToString("\t")
    }.sorted()
}

/** The same rows from the declarations alone: the tree modes do not depend on the umask or on the staging modes. */
private fun declared(pair: String, layout: AppLayout, sha: (String) -> String): List<String> {
    val time = CONTROL_TIME * 1000
    val files = layout.entries.associate { "$pair/${it.path}" to sha(it.app) }
    val dirs = files.keys.flatMap { path ->
        generateSequence(path) { it.substringBeforeLast('/', "").ifEmpty { null } }.drop(1)
    }.toSet()
    return (files.map { (path, sum) -> "$path\t644\t$time\t$sum" } + dirs.map { "$it\t755\t$time\t-" }).sorted()
}

private fun Bench.layouts() = planner().let { planner ->
    planner.registry.matrix().filterNot { it.boundary == Boundary.HOLD }
        .associate { "${it.profile.id}-${it.stock}" to AppLayout.resolve(planner, it.profile.id, it.stock) }
}

private fun Content.reading(before: () -> Unit) = copy(open = {
    object : FilterInputStream(open()) {
        private var started = false
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (!started) before()
            started = true
            return super.read(b, off, len)
        }
    }
})

private val stagingCases = linkedMapOf<String, (Bench, Path) -> String>(
    // The parent is deliberately not private: it must be left as it was.
    "created" to { bench, scratch ->
        val top = scratch.resolve("created").create(0x1e8)
        val expected = mutableListOf<String>()
        var seen = 0
        for ((pair, layout) in bench.layouts()) {
            val root = top.resolve(pair)
            val controls = layout.controls()
            val inputs = controls.map { own ->
                val file = root.resolve(layout.entries.single { it.app == own.app }.path)
                own.reading {
                    mode(file, PRIVATE_FILE)
                    check(Files.size(file) == 0L && Files.getAttribute(file, "unix:nlink", NOFOLLOW_LINKS) == 1)
                    directories(root).forEach { mode(it, PRIVATE_DIR) }
                    seen++
                }
            }
            AppTree(layout, inputs, CONTROL_TIME).prepare(root)
            expected += declared(pair, layout) { app -> controls.single { it.app == app }.sha256 }
        }
        val rows = onDisk(top)
        check(rows == expected.sorted() && seen == bench.layouts().values.sumOf { it.entries.size })
        mode(top, 0x1e8)
        "inspected=$seen rows=${rows.size} sha256=${digest(rows.joinToString("\n", postfix = "\n"))}"
    },
    // What a failed producer leaves behind is not readable by others either, and is never reused.
    "failed" to { bench, scratch ->
        val layout = bench.layouts().values.first()
        val inputs = layout.controls()
        val last = inputs.last()
        val path = layout.entries.single { it.app == last.app }.path
        val broken = linkedMapOf(
            "short producer output" to last.copy(size = last.size + 1),
            "long producer output" to last.copy(size = last.size - 1),
            "producer digest mismatch" to last.copy(sha256 = digest("other")),
            "stopped" to last.reading { throw IOException("stopped") },
        )
        for ((reason, input) in broken) {
            val root = scratch.resolve("failed-${reason.substringBefore(' ')}-${broken.keys.indexOf(reason)}")
            val tree = AppTree(layout, inputs.dropLast(1) + input, CONTROL_TIME)
            check(runCatching { tree.prepare(root) }.exceptionOrNull()?.message == reason) { reason }
            directories(root).forEach { mode(it, PRIVATE_DIR) }
            mode(root.resolve(path), PRIVATE_FILE)
            val left = onDisk(root)
            rejects("unsafe or occupied output") { tree.prepare(root) }
            check(onDisk(root) == left)
        }
        "reasons=${broken.size}"
    },
    // A node that is already there is refused as it is: not followed, not overwritten, not given another mode.
    "planted" to { bench, scratch ->
        val layout = bench.layouts().values.first()
        val inputs = layout.controls()
        val outside = Files.writeString(scratch.resolve("outside"), "outside\n")
        Files.setAttribute(outside, "unix:mode", 0x1a4)
        val absent = scratch.resolve("absent")
        val plants = linkedMapOf<String, (Path) -> Unit>(
            "file" to { Files.copy(outside, it); Files.setAttribute(it, "unix:mode", 0x1b6) },
            "link" to { Files.createSymbolicLink(it, outside) },
            "dangling" to { Files.createSymbolicLink(it, absent) },
            "directory" to { it.create(0x1ff) },
        )
        for ((name, plant) in plants) {
            val root = scratch.resolve("planted-$name")
            val file = root.resolve(layout.entries.single { it.app == inputs.first().app }.path)
            var before = 0
            val input = inputs.first().let { own -> own.copy(open = { plant(file); before = mode(file); own.open() }) }
            val failure = runCatching { AppTree(layout, listOf(input) + inputs.drop(1), CONTROL_TIME).prepare(root) }.exceptionOrNull()
            check(failure is FileAlreadyExistsException) { "$name: $failure" }
            mode(file, before)
            val occupied = scratch.resolve("occupied-$name").also(plant)
            val given = mode(occupied)
            rejects("unsafe or occupied output") { AppTree(layout, inputs, CONTROL_TIME).prepare(occupied) }
            mode(occupied, given)
        }
        check(Files.readString(outside) == "outside\n" && Files.notExists(absent, NOFOLLOW_LINKS))
        mode(outside, 0x1a4)
        "refused=${plants.size * 2}"
    },
    // The caller's root is checked before anything is written there, and never repaired.
    "root" to { bench, scratch ->
        val set = bench.projection()
        val occupied = "unexpected projection entries"
        rejects(occupied) { set.prepare() }
        check(Files.notExists(set.root, NOFOLLOW_LINKS))
        val wide = listOf(0x1ed, 0x1fd, 0x1ff, 0x1e8, 0x1c1, 0x5c0, 0x3c0)
        for (given in wide) {
            set.root.create(given)
            denied(ProjectionMetadataAudit.Issue.MODE) { set.prepare() }
            mode(set.root, given)
            Files.delete(set.root) // Fails unless it is still empty.
        }
        val target = scratch.resolve("root-target").create(PRIVATE_DIR)
        Files.createSymbolicLink(set.root, target)
        rejects(occupied) { set.prepare() }
        Files.delete(set.root)
        Files.delete(target)
        val trees = set.root.create(PRIVATE_DIR).resolve("trees").create(0x1ed)
        rejects(occupied) { set.prepare() }
        mode(trees, 0x1ed)
        Files.delete(trees)
        "wide=${wide.map(::octal)} missing link occupied"
    },
    "projection" to { bench, _ ->
        val set = bench.projection()
        Files.createDirectory(set.root, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
        set.prepare()
        val trees = set.root.resolve("trees")
        mode(trees, PRIVATE_DIR)
        set.verify()
        val index = set.root.resolve("inventory.tsv")
        mode(index, PRIVATE_FILE)
        check(Files.readString(regular(index)) == set.inventory)
        val rows = onDisk(trees)
        check(rows == set.jobs.flatMap { (pair, job) ->
            declared(pair, job.first) { app -> job.second.single { it.app == app }.pin }
        }.sorted())
        // The audit still decides. A wide envelope and a tree left with staging modes are both refused.
        val nested = trees.resolve(set.jobs.keys.first())
        val file = nested.resolve(set.jobs.values.first().first.entries.first().path)
        val damage = listOf(set.root to 0x1ed, set.root to 0x1fd, trees to 0x1ed, trees to 0x1fd,
            index to 0x1a4, index to 0x1b4, nested to PRIVATE_DIR, file to PRIVATE_FILE)
        for ((path, bad) in damage) {
            val good = mode(path)
            Files.setAttribute(path, "unix:mode", bad)
            denied(ProjectionMetadataAudit.Issue.MODE) { set.verifyExisting() }
            Files.setAttribute(path, "unix:mode", good)
        }
        set.verifyExisting()
        rejects("unexpected projection entries") { set.prepare() }
        "rows=${rows.size} damaged=${damage.size} inventory=${digest(set.inventory)} " +
            "sha256=${digest(rows.joinToString("\n", postfix = "\n"))}"
    },
)

/**
 * Arguments as in ProducerBindTest: teaching tables, scratch directory, "all" or a comma-separated list of cases.
 * A JVM cannot change its umask. The optional fourth argument is the expected one, so that a run cannot claim another.
 */
fun main(args: Array<String>) {
    require(args.size in 3..4)
    val names = if (args[2] == "all") stagingCases.keys.toList() else args[2].split(',')
    require(names.distinct().size == names.size && names.all { it in stagingCases }) { "BLOCKED: no matching staging cases" }
    val umask = Files.readAllLines(Path.of("/proc/self/status")).single { it.startsWith("Umask:") }.substringAfter(':').trim()
    require(args.size == 3 || umask.toInt(8) == args[3].toInt(8)) { "BLOCKED: umask is $umask, not ${args[3]}" }
    check(Security.insertProviderAt(StandIns, 1) == 1)
    val scratch = Files.createTempDirectory(Path.of(args[1]).toRealPath(), "staging-mode-")
    mode(scratch, PRIVATE_DIR)
    val bench = Bench(teachingModule(Path.of(args[0]), scratch), scratch)
    val passed = mutableListOf<String>()
    for (name in names) {
        println("STAGING MODE $name ${stagingCases.getValue(name)(bench, scratch)}")
        passed += name
    }
    println("STAGING MODE REVIEW_ONLY umask=$umask cases=${names.size} neutral files, no APK, NOT_GRANTED")
    if (passed.isNotEmpty()) GateReceipt.asked()?.write(stagingCases.keys, passed)
}
