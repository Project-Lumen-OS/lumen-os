// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.projectionbind

import java.nio.file.Files
import java.nio.file.Path
import java.security.Security
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.AppProjection
import org.lumen.imageplan.Bench
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.PairPackages
import org.lumen.imageplan.Planner
import org.lumen.imageplan.PrepackTreeAudit
import org.lumen.imageplan.PrepackTreeAudit.ApprovedDelta
import org.lumen.imageplan.PrepackTreeAudit.AttributeEntry
import org.lumen.imageplan.PrepackTreeAudit.BaseInventory
import org.lumen.imageplan.PrepackTreeAudit.Binding
import org.lumen.imageplan.PrepackTreeAudit.Edit
import org.lumen.imageplan.PrepackTreeAudit.EffectivePolicy
import org.lumen.imageplan.PrepackTreeAudit.Entry
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.ReviewApk
import org.lumen.imageplan.StandIns
import org.lumen.imageplan.teachingModule
import org.lumen.imageplan.apkdelta.ApkDelta
import org.lumen.imageplan.apkdelta.ApkDeltaRejected
import org.lumen.imageplan.baseproof.ReviewedSystemBase
import org.lumen.imageplan.createPrivateDirectory
import org.lumen.imageplan.digest
import org.lumen.imageplan.taken
import org.lumen.imageplan.projector
import org.lumen.imageplan.treebind.TreeBind
import org.lumen.imageplan.treebind.TreeBindBound
import org.lumen.imageplan.treebind.TreeBindDeclared
import org.lumen.imageplan.treebind.TreeBindDigest
import org.lumen.imageplan.treebind.TreeBindInput
import org.lumen.imageplan.treebind.TreeBindKey
import org.lumen.imageplan.treebind.TreeBindReview
import org.lumen.imageplan.treebind.TreeBindRoot
import org.lumen.imageplan.treebind.TreeBindRootReview
import org.lumen.tracks.gateproof.GateReceipt

// The real AppProjection on the neutral packages of ProducerBindTest. A changed byte has its own digest. No APK, image, real base or policy.
private const val SOURCE = "neutral-source"
private const val SPARE = "etc/neutral-spare.bin"
private const val PROJECTOR = "LumenProjector"
private const val LABEL = "u:object_r:system_file:s0"
private val directory = Node(Payload.Directory, ImageAttributes("0755", 0, 0, LABEL))
private val base = "NEUTRAL base\n".encodeToByteArray()

private fun node(data: ByteArray) = Node(Payload.Regular(data.size.toLong(), digest(data)), ImageAttributes("0644", 0, 0, LABEL))
private fun parents(path: String): List<String> =
    generateSequence(path.substringBeforeLast("/", "")) { it.substringBeforeLast("/", "") }.takeWhile { it.isNotEmpty() }.toList()
private fun <T> List<T>.with(old: T, new: T) = map { if (it == old) new else it }
/** One changed byte in the stored text of a neutral ZIP: same length, and still a ZIP. */
private fun ByteArray.damaged() = clone().also { it[45] = (it[45].toInt() xor 1).toByte() }

/** A stage and reviewed descriptions which agree with it, whatever [files] are: only the producers can refuse them. */
private class Staged(
    planner: Planner, val layout: AppLayout, root: Path, files: Map<String, ByteArray>, old: Map<String, ByteArray>,
) {
    val model = layout.declaration.profile.id
    val stock = layout.declaration.stock
    val dir: Path = Files.createDirectory(root.resolve("stage"))
    val delta: TreeBindDeclared<ApprovedDelta>
    val bound: TreeBindBound

    init {
        val binding = Binding(layout.identity, digest(base), "system")
        val key = TreeBindKey(model, stock, SOURCE, binding)
        val data = old + ("etc/neutral.conf" to base)
        val before = mapOf("" to directory, "etc" to directory) + data.mapValues { node(it.value) }
        val added = files.keys.flatMap(::parents).distinct().sorted().filter { it !in before }
        val edits = added.map { Edit(it, null, directory) } + files.map { (path, bytes) -> Edit(path, null, node(bytes)) }
        val after = before + edits.associate { it.path to it.after!! }
        for ((path, node) in after.toSortedMap()) if (path.isNotEmpty()) {
            if (node == directory) Files.createDirectory(dir.resolve(path))
            else Files.write(dir.resolve(path), files[path] ?: data.getValue(path))
        }
        delta = TreeBindDeclared(key, ApprovedDelta(binding, edits))
        val inventory = TreeBindDeclared(key, BaseInventory(binding, before.map { Entry(it.key, it.value) }))
        val policy = TreeBindDeclared(key, EffectivePolicy(binding, after.map { AttributeEntry(it.key, it.value.attributes) }))
        val review = TreeBindReview(key, TreeBindDigest.inventory(inventory), TreeBindDigest.delta(delta),
            TreeBindDigest.policy(policy), files.keys - layout.entries.map { it.path }.toSet())
        val candidate = Files.write(root.resolve("base.bin"), base)
        bound = TreeBind(planner, listOf(ReviewedSystemBase(model, stock, SOURCE, digest(base))), listOf(review), listOf(review).map { TreeBindRootReview(it.key.model, it.key.stock, it.inventorySha256, TreeBindRoot.PARTITION) })
            .bind(model, stock, TreeBindInput(candidate, inventory, delta, policy))
    }

    fun packages(set: AppProjection) = set.taken("$model-$stock")
    fun check(packages: PairPackages, delta: TreeBindDeclared<ApprovedDelta> = this.delta) = ProjectionBind.audit(packages, bound, dir, delta)
    fun check(set: AppProjection, delta: TreeBindDeclared<ApprovedDelta> = this.delta) = check(packages(set), delta)

    /** The call without the bind. Where this accepts, the refusal is made by the bind alone. */
    fun plain(set: AppProjection) = ApkDelta.audit(bound, dir, layout, packages(set).contents(), delta)
}

private class Lab(module: Path, private val scratch: Path) {
    val bench = Bench(module, scratch)
    private val planner = bench.planner()
    var refused = 0
    val set by lazy(::published)
    /** The pair with the most apps. */
    val pair by lazy { set.jobs.maxBy { it.value.second.size }.key }

    /** With the trees of all pairs, as a stage has them. */
    fun published(): AppProjection = bench.projection().also { createPrivateDirectory(it.root); it.prepare(); it.verify() }

    fun staged(set: AppProjection = this.set, pair: String = this.pair, files: Map<String, ByteArray> = emptyMap(),
               old: Map<String, ByteArray> = emptyMap()): Staged {
        val (layout, apks) = set.jobs.getValue(pair)
        val own = apks.associate { layout.path(it.app) to Files.readAllBytes(it.file) }
        return Staged(planner, layout, Files.createTempDirectory(scratch, "run-"), own + files, old)
    }

    fun refuse(want: String, action: () -> Unit) {
        val told = when (val e = runCatching(action).exceptionOrNull()) {
            is ProjectionBindRejected -> listOfNotNull("bind", e.issue, e.app, e.relativePath).joinToString(" ").also {
                check(e.relativePath == null || e.relativePath !in "$e") { "path in the default text" }
            }
            is ApkDeltaRejected -> listOfNotNull("delta", e.issue, e.app).joinToString(" ")
            is PrepackTreeAudit.Mismatch -> "stage ${e.issue}"
            is IllegalArgumentException -> "projection ${e.message}"
            else -> "$e"
        }
        check(told == want) { "expected $want, got $told" }
        refused++
    }
}

private fun AppLayout.path(app: String) = entries.single { it.app == app }.path
private fun AppProjection.others(own: ReviewApk) = producers.values.filter { it.app == own.app && it != own }

private val cases = linkedMapOf<String, Lab.() -> String>(
    // Every declared pair. The expected variants come from the tables.
    "exact" to {
        val tables = (bench.placements()).groupBy { "${it[1]}-${it[2]}" }
        for ((pair, job) in set.jobs) {
            val run = staged(pair = pair)
            val receipt = run.check(set)
            check(receipt.apks == run.plain(set) && receipt.apks.appTree == run.packages(set).tree().identity)
            check(receipt.recipes.keys == job.first.required.toSet())
            val test = job.first.declaration.profile.apps.test
            for (row in tables.getValue(pair)) check(receipt.recipes[row[0]] == row[3].takeUnless { row[0] in test })
            check(receipt.recipes[PROJECTOR] == "Projector-${job.first.declaration.profile.id}")
        }
        "pairs=${set.jobs.size} apks=${set.jobs.values.sumOf { it.second.size }} projectors=${set.jobs.values.map { it.first.projector() }.distinct().size}"
    },
    // Stage, delta and review agree on another variant: right name, right place and its own valid pin.
    "foreign-variant" to {
        val seen = sortedMapOf<String, Int>()
        // One pair for each code build of the Projector with the packages of all other models, then the other apps of the largest pair.
        val targets = set.jobs.map { (pair, job) -> pair to job.second.single { it.app == PROJECTOR } }.distinctBy { (pair, _) -> set.jobs.getValue(pair).first.projector() } +
            set.jobs.getValue(pair).second.filter { it.app != PROJECTOR }.map { pair to it }
        for ((pair, own) in targets) for (other in set.others(own)) {
            if (other.pin == own.pin) continue
            val path = set.jobs.getValue(pair).first.path(own.app)
            val run = staged(pair = pair, files = mapOf(path to Files.readAllBytes(other.file)))
            run.bound.audit(run.dir)
            val issue = if (Files.size(own.file) == Files.size(other.file)) "SHA" else "SIZE"
            refuse("delta $issue ${own.app}") { run.check(set) }
            seen.merge("${own.app}/$issue", 1, Int::plus)
        }
        // The neutral files differ in length by chance, so only the total is fixed.
        check(seen.filterKeys { it.startsWith(PROJECTOR) }.values.sum() == set.jobs.values.distinctBy { it.first.projector() }.size * (bench.models - 1)) { "$seen" }
        "$seen"
    },
    // Another package than the one that was staged and reviewed, and not all of them. Where the bytes are the same the receipt still names the build that is said to have made them.
    "wrong-record" to {
        val clean = staged()
        val (layout, apks) = set.jobs.getValue(pair)
        var same = 0
        var all = 0
        for (own in apks) for (other in set.others(own)) {
            val packages = PairPackages(layout, apks.with(own, other))
            // The neutral files of builds with one pin differ in length by chance.
            val issue = if (Files.size(own.file) != Files.size(other.file)) "SIZE" else if (other.pin != own.pin) "SHA" else null
            if (issue == null) { check(clean.check(packages).recipes[own.app] == other.recipe); same++ } else refuse("delta $issue ${own.app}") { clean.check(packages) }
            all++
        }
        for (wrong in listOf(apks.dropLast(1), apks.drop(1), apks.reversed(), apks + apks.last(), emptyList())) refuse("projection incomplete or unordered app inputs") { PairPackages(layout, wrong) }
        clean.check(set)
        "records=$all same=$same"
    },
    // A file replaced after the projection was built. Its content still promises the pin, and the stage is right.
    "changed-producer" to {
        val set = published()
        val run = staged(set)
        val (_, apks) = set.jobs.getValue(pair)
        for (apk in apks) {
            val good = Files.readAllBytes(apk.file)
            Files.write(apk.file, good.damaged())
            run.plain(set)
            refuse("bind PRODUCER ${apk.app}") { run.check(set) }
            Files.write(apk.file, good + 0)
            refuse("bind PRODUCER ${apk.app}") { run.check(set) }
            Files.write(apk.file, good)
        }
        val own = apks.single { it.app == PROJECTOR }
        val good = Files.readAllBytes(own.file)
        for (other in set.others(own)) {
            Files.write(own.file, Files.readAllBytes(other.file))
            refuse("bind PRODUCER $PROJECTOR") { run.check(set) }
        }
        Files.delete(own.file)
        refuse("bind PRODUCER $PROJECTOR") { run.check(set) }
        val copy = Files.write(own.file.resolveSibling("copy"), good)
        Files.createSymbolicLink(own.file, copy)
        refuse("bind PRODUCER $PROJECTOR") { run.check(set) }
        Files.delete(own.file)
        Files.move(copy, own.file)
        run.check(set)
        "apps=${apks.size}"
    },
    // Reviewed as another change, or already in the base: the bytes of a producer outside its placement.
    "repeated" to {
        val (_, apks) = set.jobs.getValue(pair)
        for (apk in apks) {
            val bytes = mapOf(SPARE to Files.readAllBytes(apk.file))
            for (run in listOf(staged(files = bytes), staged(old = bytes))) {
                run.plain(set)
                refuse("bind REPEATED ${apk.app} $SPARE") { run.check(set) }
            }
        }
        val neutral = mapOf(SPARE to "NEUTRAL other\n".encodeToByteArray())
        staged(files = neutral).check(set)
        staged(old = neutral).check(set)
        "copies=${apks.size}"
    },
    "pair" to {
        // Two pairs with the same producers and places: only the layout identity separates them.
        val (one, two) = set.jobs.entries.groupBy { (_, job) -> job.second to job.first.entries.map { it.path } }
            .values.first { it.size > 1 }.map { staged(pair = it.key) }
        refuse("delta LAYOUT") { one.check(two.packages(set)) }
        refuse("delta LAYOUT") { one.check(set, delta = two.delta) }
        refuse("delta DELTA") { one.check(two.packages(set), two.delta) }
        "foreign"
    },
    // The delta or the stage lacks an app, or the stage changed after the bind.
    "incomplete" to {
        val run = staged()
        val edits = run.delta.body.edits
        for ((app, path) in run.layout.entries) {
            val short = run.delta.copy(body = run.delta.body.copy(edits = edits.filter { it.path != path }))
            refuse("delta CHANGE_MISSING $app") { run.check(set, delta = short) }
            val file = run.dir.resolve(path)
            val good = Files.readAllBytes(file)
            Files.delete(file)
            refuse("stage MISSING") { run.check(set) }
            Files.write(file, good.damaged())
            refuse("stage DIGEST") { run.check(set) }
            Files.write(file, good + 0)
            refuse("stage LENGTH") { run.check(set) }
            Files.write(file, good)
        }
        Files.write(run.dir.resolve(SPARE), base)
        refuse("stage EXTRA") { run.check(set) }
        Files.delete(run.dir.resolve(SPARE))
        run.check(set)
        "apps=${run.layout.entries.size}"
    },
)

/** Arguments: teaching tables, private scratch directory, "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 3)
    val names = if (args[2] == "all") cases.keys.toList() else args[2].split(',')
    require(names.distinct().size == names.size && names.all { it in cases }) { "BLOCKED: no matching projectionbind cases" }
    check(Security.insertProviderAt(StandIns, 1) == 1)
    val scratch = Path.of(args[1]).toRealPath()
    val lab = Lab(teachingModule(Path.of(args[0]), scratch), scratch)
    val passed = mutableListOf<String>()
    for (name in names) {
        println("PROJECTIONBIND PASS $name ${cases.getValue(name)(lab)}")
        passed += name
    }
    println("PROJECTIONBIND cases=${names.size} refused=${lab.refused} neutral files, no APK, NOT_GRANTED")
    if (passed.isNotEmpty()) GateReceipt.asked()?.write(cases.keys, passed)
}
