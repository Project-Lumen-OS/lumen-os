// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.security.MessageDigestSpi
import java.security.Provider
import java.security.Security
import java.util.HexFormat
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.lumen.tracks.gateproof.GateReceipt

/** The digests of the teaching tables are answered with the reviewed ones, see teachingModule. All others are real. */
internal object StandIns : Provider("LumenStandIns", "1", "teaching tables, test JVM only") {
    val pins = mutableMapOf<String, String>()

    init {
        putService(object : Service(this, "MessageDigest", "SHA-256", Sha256::class.java.name, null, null) {
            override fun newInstance(parameter: Any?): Any = Sha256()
        })
    }

    fun real(): MessageDigest = MessageDigest.getInstance("SHA-256", "SUN")

    class Sha256 : MessageDigestSpi() {
        private val sha = real()
        override fun engineUpdate(input: Byte) = sha.update(input)
        override fun engineUpdate(input: ByteArray, offset: Int, len: Int) = sha.update(input, offset, len)
        override fun engineReset() = sha.reset()
        override fun engineDigest(): ByteArray {
            val sum = sha.digest()
            return pins[HexFormat.of().formatHex(sum)]?.let { HexFormat.of().parseHex(it) } ?: sum
        }
    }
}

/** The real AppProjection on neutral archives in the place of the packages of [table]. This proves nothing about a real package. */
internal class Bench(private val source: Path, private val scratch: Path, private val table: Path = source.resolve(PACKAGES)) {
    /** What `apps` leaves: a neutral archive for every package, and apps.tsv with its size and its SHA-256. */
    fun bundle(): Path {
        val bundle = Files.createTempDirectory(scratch, "packages-").toRealPath()
        val rows = Files.readAllLines(table).drop(1).map { line ->
            val key = line.substringBefore('\t')
            val file = bundle.resolve("$key.apk")
            // Two packages can have the same bytes. Then only the key tells them apart.
            archive(file, if (key in twins) twins.first() else key)
            "$line\t${Files.size(file)}\t${digest(Files.readAllBytes(file))}\t-"
        }
        Files.write(bundle.resolve(AppBundle.INDEX), listOf((AppRows.head + AppRows.finished).joinToString("\t")) + rows)
        return bundle
    }

    private fun archive(file: Path, name: String) = ZipOutputStream(Files.newOutputStream(file)).use { zip ->
        // Without compression the size follows from the length of the name alone.
        zip.setLevel(java.util.zip.Deflater.NO_COMPRESSION)
        zip.putNextEntry(ZipEntry("neutral.txt").also { it.time = 946684800000 })
        zip.write(name.padEnd(40).encodeToByteArray())
    }

    fun projection(): AppProjection = bundle().let { AppProjection(source, it, it.resolveSibling("${it.fileName}-projection")) }

    /** Every model has its own package of the Projector. */
    val models = planner().registry.planned().map { it.profile.id }.distinct().size
    /** How many packages there are. */
    val packages = Files.readAllLines(table).size - 1

    /** Nothing is left to open, so only a check made before reading can give its own reason. */
    fun withoutFiles(): AppProjection {
        val set = projection()
        set.producers.values.forEach { Files.delete(it.file) }
        for ((layout, apks) in set.jobs.values) rejects("missing or unsafe file") { set.tree(layout, apks) }
        return set
    }

    /**
     * Offers each forged record in place of the own one, for every record of every pair. A miss is counted by app
     * and by what happened instead: reaching the absent file is not a refusal.
     */
    fun forge(reason: (ReviewApk) -> String, forged: AppProjection.(ReviewApk) -> List<ReviewApk>): Map<String, Int> {
        val set = withoutFiles()
        val refused = sortedMapOf<String, Int>()
        val missed = sortedMapOf<String, Int>()
        for ((layout, apks) in set.jobs.values) for ((i, own) in apks.withIndex()) for (other in set.forged(own)) {
            val actual = runCatching { set.tree(layout, apks.with(i, other)) }.fold({ "accepted" }, { it.message })
            if (actual == reason(own)) refused.merge(own.app, 1, Int::plus)
            else missed.merge("${own.app}: $actual", 1, Int::plus)
        }
        check(missed.isEmpty()) { "missed=$missed refused=$refused" }
        return refused
    }

    fun planner() = Planner.load(source.resolve("registry.toml"))
    /** App, model, stock and package of every place of every pair, by the table. */
    fun placements(): List<List<String>> = AppRows.parse(PACKAGES, Files.readString(table)).let { rows ->
        planner().registry.planned().flatMap { pair -> pair.profile.apps.build.map { app -> listOf(app, pair.profile.id, pair.stock, rows.of(pair.profile.id, app).key) } }
    }

    private companion object { val twins = listOf("UpdaterB", "UpdaterC", "UpdaterD") }
}

private const val OTHER_STAGE = "not the reviewed unsigned producer"
private const val INCOMPLETE = "incomplete or unordered app inputs"
private fun wrong(own: ReviewApk) = "wrong ${own.app.removePrefix("Lumen")} variant"
private fun signed(own: ReviewApk) =
    own.copy(file = own.file.resolveSibling("signed.apk"), pin = digest("signed ${own.recipe}"))
private fun <T> List<T>.with(index: Int, value: T) = toMutableList().also { it[index] = value }

private val cases = linkedMapOf<String, (Bench) -> String>(
    "bindings" to { bench ->
        val set = bench.projection()
        for ((layout, apks) in set.jobs.values) {
            val own = apks.map { Content(it.app, layout.identity, Files.size(it.file), it.pin, null) { error("unopened") } }
            check(set.tree(layout, apks.toList()).identity == AppTree(layout, own, CONTROL_TIME).identity)
        }
        val rows = bench.placements()
        for ((name, model, stock, recipe) in rows) {
            val (layout, apks) = set.jobs.getValue("$model-$stock")
            // A package of the test images has its producer and no place in a public tree.
            val wanted = if (name in layout.declaration.profile.apps.test) emptyList() else listOf(recipe)
            check(apks.filter { it.app == name }.map { it.recipe } == wanted) { "$name $model $stock" }
        }
        val placed = set.jobs.values.flatMap { it.second }.map { it.recipe }.toSet()
        // Only a test image has the others.
        check(set.producers.keys - placed == rows.filter { (app, model) -> app in bench.planner().registry.profiles.getValue(model).apps.test }.map { it[3] }.toSet() - placed)
        "pairs=${set.jobs.size} records=${set.jobs.values.sumOf { it.second.size }} packages=${set.producers.size} placed=${placed.size} rows=${rows.size}"
    },
    // What apps.tsv and the directory say about each other, and about this registry.
    "table" to { bench ->
        fun refused(reason: String, change: (Path) -> Unit) = bench.bundle().let { bundle ->
            change(bundle)
            val failure = runCatching { AppProjection(bench.planner(), bundle, bundle.resolveSibling("unused")) }.exceptionOrNull()
            check(failure is IllegalArgumentException && failure.message == reason) { "$reason: $failure" }
        }
        fun edit(bundle: Path, change: (List<String>) -> List<String>) { bundle.resolve(AppBundle.INDEX).let { Files.write(it, change(Files.readAllLines(it))) } }
        fun row(start: String, change: (String) -> String) = { bundle: Path -> edit(bundle) { all -> all.map { if (it.startsWith("$start\t")) change(it) else it } } }
        refused("Home.apk is missing, and apps.tsv has it. ./gradlew apps makes both") { Files.delete(it.resolve("Home.apk")) }
        refused("beside the packages of apps.tsv lies the foreign notes.txt") { Files.writeString(it.resolve("notes.txt"), "x") }
        refused("Home is not the package of apps.tsv. ./gradlew apps makes both") { Files.copy(it.resolve("Store.apk"), it.resolve("Home.apk"), java.nio.file.StandardCopyOption.REPLACE_EXISTING) }
        refused("apps.tsv has packages for g9999, which this registry does not have. ./gradlew apps makes those of this checkout", row("Home") { it.replace("g0082", "g0082,g9999") })
        refused("g0082 gets TvInput and TvInputHb as LumenTvInput", row("TvInputHb") { it.replace("hb000", "g0082,hb000") })
        refused("a package is there twice") { edit(it) { all -> all + all.last() } }
        refused("apps.tsv line 2: no version code", row("DsuInstall") { it.replaceFirst("\t1\t", "\tx\t") })
        refused("apps.tsv line 2: no SHA-256", row("DsuInstall") { it.replace(Regex("[0-9a-f]{64}"), "0") })
        refused("apps.tsv line 2: 9 cells are needed", row("DsuInstall") { it.substringBeforeLast('\t') })
        refused("apps.tsv: DsuInstall is not finished") { edit(it) { all -> all.map { line -> line.split('\t').take(6).joinToString("\t") } } }
        // The packages of one model are enough for its own pairs, and for the others it is said what they lack.
        val one = bench.bundle()
        edit(one) { all -> all.filterIndexed { index, line -> index == 0 || "g0082" in line.split('\t')[5].split(',') || Files.deleteIfExists(one.resolve(line.substringBefore('\t') + ".apk")).not() } }
        val some = AppProjection(bench.planner(), one, one.resolveSibling("unused"))
        check(some.jobs.keys.isNotEmpty() && some.jobs.keys.all { it.startsWith("g0082-") } && some.packages(some.jobs.keys.first()).isNotEmpty())
        rejects("the packages of eye000-v1.0.1 are not complete: there is no package of LumenEyeGuard for eye000") { some.packages("eye000-v1.0.1") }
        rejects("the packages of held000-v1.0.1 are not complete: no such pair can be built") { some.packages("held000-v1.0.1") }
        "refused=10"
    },
    // The right name and the variant's own valid pin. Four Updater recipes even share one pin.
    "variant" to { bench ->
        var samePin = 0
        val refused = bench.forge(::wrong) { own ->
            producers.values.filter { it.app == own.app && it != own }.onEach { if (it.pin == own.pin) samePin++ }
        }
        val set = bench.projection()
        val foreign = set.jobs.values.flatMap { (_, apks) -> apks.flatMap { own -> set.producers.values.filter { it.app == own.app && it != own }.map { it.pin == own.pin } } }
        check(refused["LumenProjector"] == set.jobs.size * (bench.models - 1) && set.producers.size == bench.packages && refused.values.sum() == foreign.size && samePin == foreign.count { it } && samePin > 0)
        "$refused samePin=$samePin"
    },
    "recipe" to { bench ->
        val refused = bench.forge(::wrong) { own -> (producers.keys - own.recipe).map { own.copy(recipe = it) } }
        "refused=${refused.values.sum()}"
    },
    "content" to { bench ->
        val refused = bench.forge({ OTHER_STAGE }) { own ->
            (producers.values - own).map { own.copy(file = it.file, pin = it.pin) }
        }
        "refused=${refused.values.sum()}"
    },
    "signed" to { bench ->
        val refused = bench.forge({ OTHER_STAGE }) { own ->
            val after = signed(own)
            listOf(after, own.copy(pin = after.pin), own.copy(file = after.file))
        }
        val set = bench.withoutFiles()
        for ((layout, apks) in set.jobs.values) rejects(OTHER_STAGE) { set.tree(layout, apks.map(::signed)) }
        "refused=${refused.values.sum()} complete=${set.jobs.size}"
    },
    "order" to { bench ->
        val set = bench.withoutFiles()
        var swapped = 0
        for ((layout, apks) in set.jobs.values) {
            for (bad in listOf(apks.reversed(), apks.drop(1), apks.dropLast(1), apks + apks.last(), emptyList())) {
                rejects(INCOMPLETE) { set.tree(layout, bad) }
            }
            for (i in 1 until apks.size) {
                val (a, b) = apks.subList(i - 1, i + 1)
                rejects(INCOMPLETE) { set.tree(layout, apks.with(i - 1, b).with(i, a)) }
                // The names stay in order while the producers behind them change places.
                rejects(wrong(a)) { set.tree(layout, apks.with(i - 1, b.copy(app = a.app)).with(i, a.copy(app = b.app))) }
                swapped++
            }
        }
        "lists=${set.jobs.size * 5} swapped=$swapped"
    },
    "pairs" to { bench ->
        val set = bench.withoutFiles()
        var refused = 0
        var same = 0
        for ((layout, own) in set.jobs.values) for ((_, other) in set.jobs.values) {
            if (other === own || other.map { it.app } != layout.required) continue
            if (other == own) {
                set.validateBindings(layout, other)
                same++
            } else {
                val first = own.zip(other).first { (a, b) -> a != b }.first
                rejects(wrong(first)) { set.tree(layout, other) }
                refused++
            }
        }
        check(refused > 0)
        "refused=$refused sameChoice=$same"
    },
    "layout" to { bench ->
        val set = bench.withoutFiles()
        val planner = bench.planner()
        for ((layout, apks) in set.jobs.values) {
            val row = layout.declaration
            val revised = AppLayout.resolve(planner, row.profile.id, row.stock,
                revisions = mapOf(row.profile.capabilities.component to 2))
            check(revised.required == layout.required && revised.identity != layout.identity)
            rejects("unreviewed app layout") { set.tree(revised, apks) }
        }
        "refused=${set.jobs.size}"
    },
    "shifting" to { bench ->
        val set = bench.projection()
        var accepted = 0
        for ((layout, apks) in set.jobs.values) {
            val i = apks.indexOfFirst { it.app == "LumenTvInput" }
            val other = set.producers.values.first { it.app == "LumenTvInput" && it != apks[i] }
            val reviewed = set.tree(layout, apks).identity
            for (reads in 1..6) {
                var left = reads
                // A caller may still hold the list and change it between the check and the reading.
                val moving = object : AbstractList<ReviewApk>() {
                    override val size = apks.size
                    override fun get(index: Int) = apks[index]
                    override fun iterator() = (if (left-- > 0) apks else apks.with(i, other)).iterator()
                }
                val tree = runCatching { set.tree(layout, moving) }.getOrNull() ?: continue
                check(tree.identity == reviewed) { "another variant after $reads reads" }
                accepted++
            }
        }
        check(accepted > 0)
        "accepted=$accepted"
    },
    // The trees of all pairs as a stage makes them, and every damage to them or to their inventory. The root belongs to the caller, so this one has to make it private.
    "staged" to { bench ->
        val set = bench.projection()
        createPrivateDirectory(set.root)
        set.prepare()
        check(set.verify() == set.jobs.keys && Files.readString(regular(set.root.resolve("inventory.tsv"))) == set.inventory)
        val scratch = createPrivateDirectory(set.root.resolveSibling("${set.root.fileName}-copies"))
        ProjectionMetadataAuditTest.exercise(set.root, scratch, digest(set.inventory), set.staging(), set.verifyExisting(), set.jobs.values.map { it.first })
        val (layout, apks) = set.jobs.values.first()
        val tree = set.tree(layout, apks)
        val dir = scratch.resolve("apps")
        tree.prepare(dir)
        val item = dir.resolve(layout.entries.first().path)
        Files.setPosixFilePermissions(item, PosixFilePermissions.fromString("rw-------"))
        rejects("tree metadata mismatch") { tree.verify(dir) }
        Files.setPosixFilePermissions(item, PosixFilePermissions.fromString("rw-r--r--"))
        tree.verify(dir)
        val (time, bytes) = Files.getLastModifiedTime(item) to Files.readAllBytes(item)
        Files.write(item, bytes.also { it[0] = (it[0].toInt() xor 1).toByte() })
        Files.setLastModifiedTime(item, time)
        rejects("tree digest mismatch") { tree.verify(dir) }
        rejects("unsafe or occupied output") { tree.prepare(dir) }
        "pairs=${set.jobs.size}"
    },
)

/** Arguments: teaching tables, private scratch directory, "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 3)
    val names = if (args[2] == "all") cases.keys.toList() else args[2].split(',')
    require(names.distinct().size == names.size && names.all { it in cases }) { "BLOCKED: no matching producer cases" }
    check(Security.insertProviderAt(StandIns, 1) == 1)
    val scratch = Path.of(args[1]).toRealPath()
    val bench = Bench(teachingModule(Path.of(args[0]), scratch), scratch)
    val passed = mutableListOf<String>()
    for (name in names) {
        println("PRODUCER BIND $name ${cases.getValue(name)(bench)}")
        passed += name
    }
    println("PRODUCER BIND REVIEW_ONLY cases=${names.size} neutral files, no APK, NOT_GRANTED")
    if (passed.isNotEmpty()) GateReceipt.asked()?.write(cases.keys, passed)
}
