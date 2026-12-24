// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.apkdelta

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.AppTree
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Content
import org.lumen.imageplan.ImageAttributes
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
import org.lumen.imageplan.Target
import org.lumen.imageplan.apkdelta.ApkDeltaIssue.*
import org.lumen.imageplan.baseproof.ReviewedSystemBase
import org.lumen.imageplan.digest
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

// Neutral text only: no APK, image, real inventory or policy. The base file is never a file system.
private const val OTHER = "etc/sysconfig/neutral.xml"
private const val SOURCE = "neutral-source"
private const val LABEL = "u:object_r:system_file:s0"
private const val TREE_TIME = 946684800L
private val directory = Node(Payload.Directory, ImageAttributes("0755", 0, 0, LABEL))
private val base = "NEUTRAL base\n".encodeToByteArray()

private fun file(data: ByteArray) =
    Node(Payload.Regular(data.size.toLong(), digest(data)), ImageAttributes("0644", 0, 0, LABEL))
private fun parents(path: String): List<String> =
    generateSequence(path.substringBeforeLast("/", "")) { it.substringBeforeLast("/", "") }.takeWhile { it.isNotEmpty() }.toList()

// Every app has the same length, so a wrong digest is never reported as a wrong size.
private fun AppLayout.produced(): Map<String, ByteArray> =
    required.associateWith { digest("NEUTRAL $identity $it").encodeToByteArray() }
private fun AppLayout.contents(): List<Content> = produced().map { (app, data) ->
    Content(app, identity, data.size.toLong(), digest(data), null) { error("producer output opened") }
}

/** A stage and descriptions which agree with each other. [staged] may differ from the producers. */
private class Staged(
    planner: Planner, val layout: AppLayout, root: Path, staged: Map<String, ByteArray> = layout.produced(),
    other: String = "NEUTRAL other\n", rows: (List<Edit>) -> List<Edit> = { it },
) {
    val dir: Path = Files.createDirectory(root.resolve("stage"))
    val delta: TreeBindDeclared<ApprovedDelta>
    val bound: TreeBindBound

    init {
        val row = layout.declaration
        val model = row.profile.id
        val binding = Binding(layout.identity, digest(base), "system")
        val key = TreeBindKey(model, row.stock, SOURCE, binding)
        // The first placement replaces a stock file, the others are new.
        val first = layout.entries.first().path
        val stock = linkedMapOf("" to directory, "etc" to directory, "etc/neutral.conf" to file(base))
        for (path in parents(first)) stock[path] = directory
        stock[first] = file("NEUTRAL stock app\n".encodeToByteArray())

        val data = layout.entries.associate { it.path to staged.getValue(it.app) } + (OTHER to other.encodeToByteArray())
        val added = data.keys.flatMap(::parents).distinct().sorted().filter { it !in stock }
        val edits = added.map { Edit(it, null, directory) } + data.map { (path, bytes) -> Edit(path, stock[path], file(bytes)) }
        val after = stock + edits.associate { it.path to it.after!! }
        for ((path, node) in after.toSortedMap()) if (path.isNotEmpty()) {
            if (node == directory) Files.createDirectory(dir.resolve(path)) else Files.write(dir.resolve(path), data[path] ?: base)
        }

        delta = TreeBindDeclared(key, ApprovedDelta(binding, rows(edits)))
        val inventory = TreeBindDeclared(key, BaseInventory(binding, stock.map { Entry(it.key, it.value) }))
        val policy = TreeBindDeclared(key, EffectivePolicy(binding, after.map { AttributeEntry(it.key, it.value.attributes) }))
        val review = TreeBindReview(key, TreeBindDigest.inventory(inventory), TreeBindDigest.delta(delta),
            TreeBindDigest.policy(policy), setOf(OTHER))
        val candidate = Files.write(root.resolve("base.bin"), base)
        bound = TreeBind(planner, listOf(ReviewedSystemBase(model, row.stock, SOURCE, digest(base))), listOf(review), listOf(review).map { TreeBindRootReview(it.key.model, it.key.stock, it.inventorySha256, TreeBindRoot.PARTITION) })
            .bind(model, row.stock, TreeBindInput(candidate, inventory, delta, policy))
    }

    fun check(contents: List<Content> = this.layout.contents(), delta: TreeBindDeclared<ApprovedDelta> = this.delta,
              layout: AppLayout = this.layout) = ApkDelta.audit(bound, dir, layout, contents, delta)
}

private fun TreeBindDeclared<ApprovedDelta>.edits(edits: List<Edit>) = copy(body = body.copy(edits = edits))

/** The first reading shows other rows than the later ones. */
private class Shifting<T>(private val first: List<T>, private val later: List<T>) : java.util.AbstractList<T>() {
    private var reads = 0
    override val size get() = first.size
    override fun get(index: Int): T = later[index]
    override fun iterator(): MutableIterator<T> = (if (reads++ == 0) first else later).toMutableList().iterator()
}

private class Lab(val planner: Planner, private val scratch: Path) {
    var refused = 0
    val layouts = planner.registry.matrix().filterNot { it.boundary == Boundary.HOLD }
        .map { AppLayout.resolve(planner, it.profile.id, it.stock) }
    val layout = layouts.maxBy { it.entries.size }

    fun root(): Path = Files.createTempDirectory(scratch, "run-")
    fun staged(layout: AppLayout = this.layout) = Staged(planner, layout, root())
    /** One app replaced both on the stage and in the reviewed delta. */
    fun replaced(app: String, data: String) =
        Staged(planner, layout, root(), layout.produced() + (app to data.encodeToByteArray()))

    fun refuse(issue: ApkDeltaIssue, app: String? = null, reason: String? = null, action: () -> Unit) {
        val failure = runCatching(action).exceptionOrNull()
        check(failure is ApkDeltaRejected && failure.issue == issue && failure.app == app &&
            (reason == null || failure.cause?.message == reason)) { "expected $issue $app $reason, got $failure" }
        refused++
    }
}

private val cases = linkedMapOf<String, Lab.() -> Unit>(
    // Every declared pair, with the same identity that AppTree gives these contents.
    "exact" to {
        for (layout in layouts) {
            val run = staged(layout)
            val receipt = run.check()
            check(receipt.appTree == AppTree(layout, layout.contents(), TREE_TIME).identity)
            check(receipt.tree == run.bound.audit(run.dir) && receipt.tree.review.key == run.delta.key)
        }
        println("APKDELTA pairs=${layouts.size} placements=${layouts.sumOf { it.entries.size }}")
    },
    // The gap: delta and stage agree on a foreign app, and the bind and its audit accept it.
    "foreign-sha" to {
        for (app in layout.required) {
            val run = replaced(app, digest("foreign $app"))
            run.bound.audit(run.dir)
            refuse(SHA, app) { run.check() }
        }
    },
    "foreign-size" to {
        val app = layout.required.last()
        val run = replaced(app, "NEUTRAL longer than any produced app, which is a hexadecimal digest\n")
        run.bound.audit(run.dir)
        refuse(SIZE, app) { run.check() }
    },
    "swapped-apps" to {
        val made = layout.produced()
        val (one, two) = layout.entries.map { it.app }
        val run = Staged(planner, layout, root(), made + mapOf(one to made.getValue(two), two to made.getValue(one)))
        run.bound.audit(run.dir)
        refuse(SHA, one) { run.check() }
    },
    "duplicate" to {
        val run = staged()
        val all = layout.contents()
        for (wrong in listOf(all + all.first(), all.dropLast(1) + all.first(), all.flatMap { listOf(it, it) })) {
            refuse(CONTENT, reason = "incomplete or unordered app inputs") { run.check(wrong) }
        }
        // The bind keeps the last of two rows for a path. Refuse both orders before the audit.
        val (app, path) = layout.entries.last()
        val foreign = file(digest("foreign").encodeToByteArray())
        for (last in listOf(false, true)) {
            val twice = Staged(planner, layout, root()) { edits ->
                val extra = edits.single { it.path == path }.copy(after = foreign)
                if (last) edits + extra else listOf(extra) + edits
            }
            refuse(CHANGE_REPEATED, app) { twice.check() }
        }
    },
    "other-layout" to {
        // Same apps in the same order, so only the layout identity separates the two.
        val (one, two) = layouts.groupBy { it.required }.values.first { it.size > 1 }
        val run = staged(one)
        val alien = staged(two)
        refuse(CONTENT, reason = "foreign app input") { run.check(two.contents()) }
        refuse(CONTENT, reason = "foreign app input") { run.check(one.contents().dropLast(1) + two.contents().last()) }
        refuse(LAYOUT) { run.check(two.contents(), layout = two) }
        refuse(LAYOUT) { run.check(delta = alien.delta) }
        // Contents, layout and delta agree, but the audited stage belongs to the first layout.
        refuse(DELTA) { run.check(two.contents(), alien.delta, two) }
    },
    // A clean description must not vouch for a stage audited against another one.
    "unaudited-delta" to {
        val app = layout.required.first()
        val run = replaced(app, digest("foreign $app"))
        refuse(DELTA) { run.check(delta = staged().delta) }
        val clean = staged()
        val odd = Edit("etc/\uD800", null, file(base))
        refuse(DELTA) { clean.check(delta = clean.delta.edits(clean.delta.body.edits + odd)) }
    },
    "missing-change" to {
        val run = staged()
        val edits = run.delta.body.edits
        for ((app, path) in layout.entries) {
            refuse(CHANGE_MISSING, app) { run.check(delta = run.delta.edits(edits.filter { it.path != path })) }
        }
        val (app, path) = layout.entries.first()
        for (after in listOf(null, directory, Node(Payload.Symlink("neutral"), directory.attributes))) {
            val wrong = edits.map { if (it.path == path) it.copy(after = after) else it }
            refuse(CHANGE_MISSING, app) { run.check(delta = run.delta.edits(wrong)) }
        }
    },
    "contract" to {
        val run = staged()
        val all = layout.contents()
        val order = "incomplete or unordered app inputs"
        for (wrong in listOf(emptyList(), all.drop(1), all.reversed())) refuse(CONTENT, reason = order) { run.check(wrong) }
        fun first(change: Content.() -> Content) = listOf(all.first().change()) + all.drop(1)
        refuse(CONTENT, reason = "missing content commitment") { run.check(first { copy(sha256 = "") }) }
        refuse(CONTENT, reason = "missing content commitment") { run.check(first { copy(size = 0) }) }
        val primary = layout.target.primary
        val opposite = Target.entries.single { it != layout.target }.primary
        refuse(CONTENT, reason = "incompatible native app") { run.check(first { copy(native = setOf(opposite)) }) }
        check(run.check(first { copy(native = setOf(primary)) }).appTree != run.check().appTree)
    },
    // Reviewed system files need no producer contract and never change the app result.
    "other-files" to {
        val one = staged()
        val two = Staged(planner, layout, root(), other = "NEUTRAL other, changed\n")
        check(one.delta != two.delta && one.check().appTree == two.check().appTree)
        val extra = layout.contents().first().copy(app = "HomePolicy")
        refuse(CONTENT, reason = "incomplete or unordered app inputs") { one.check(layout.contents() + extra) }
    },
    // A stage changed after the bind fails in the audit itself, not as an app mismatch.
    "changed-stage" to {
        val run = staged()
        Files.write(run.dir.resolve(layout.entries.first().path), digest("later").encodeToByteArray())
        val failure = runCatching { run.check() }.exceptionOrNull()
        check(failure is PrepackTreeAudit.Mismatch && failure.issue == PrepackTreeAudit.Issue.DIGEST) { "got $failure" }
        refused++
    },
    "shifting-lists" to {
        val app = layout.required.first()
        val run = replaced(app, digest("foreign $app"))
        val rows = Shifting(staged().delta.body.edits, run.delta.body.edits)
        refuse(DELTA) { run.check(delta = run.delta.edits(rows)) }
        val foreign = layout.contents().map {
            if (it.app == app) it.copy(sha256 = digest(digest("foreign $app"))) else it
        }
        refuse(SHA, app) { run.check(Shifting(layout.contents(), foreign)) }
    },
)

fun main(args: Array<String>) {
    require(args.size == 3) { "module, scratch directory and case selection required" }
    val names = if (args[2] == "all") cases.keys.toList() else args[2].split(',')
    require(names.distinct().size == names.size && names.all { it in cases }) { "BLOCKED: no matching apkdelta cases" }
    val lab = Lab(Planner.unreviewed(Path.of(args[0])), Path.of(args[1]).toRealPath())
    val passed = mutableListOf<String>()
    for (name in names) {
        cases.getValue(name)(lab)
        println("APKDELTA PASS $name")
        passed += name
    }
    println("APKDELTA cases=${names.size} refused=${lab.refused}")
    if (passed.isNotEmpty()) GateReceipt.asked()?.write(cases.keys, passed)
}
