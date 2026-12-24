// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.bind

import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE_NEW
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.PrepackTreeAudit
import org.lumen.imageplan.PrepackTreeAudit.Binding
import org.lumen.imageplan.PrepackTreeAudit.Edit
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.baseproof.BaseProofReason
import org.lumen.imageplan.digest
import org.lumen.imageplan.dirpolicy.DirPolicyBase
import org.lumen.imageplan.dirpolicy.DirPolicyExceptions
import org.lumen.imageplan.dirpolicy.dirPolicy
import org.lumen.imageplan.treebind.TreeBindDeclared
import org.lumen.imageplan.treebind.TreeBindInput
import org.lumen.imageplan.treebind.TreeBindIssue
import org.lumen.imageplan.treebind.TreeBindIssue.*
import org.lumen.imageplan.treebind.TreeBindKey
import org.lumen.imageplan.treebind.TreeBindPart
import org.lumen.imageplan.treebind.TreeBindPart.*
import org.lumen.imageplan.treebind.TreeBindReceipt
import org.lumen.imageplan.treebind.TreeBindRejected
import org.lumen.imageplan.treebind.TreeBindReview
import org.lumen.imageplan.treebind.TreeBindRoot
import org.lumen.imageplan.treebind.TreeBindRootIssue
import org.lumen.imageplan.treebind.TreeBindRootIssue.*
import org.lumen.imageplan.treebind.TreeBindRootProof
import org.lumen.imageplan.treebind.TreeBindRootRejected
import org.lumen.imageplan.treebind.TreeBindRootReview

private const val CONF = "etc/neutral.conf"
private val described = arrayOf(INVENTORY, DELTA, POLICY)

/** The same rows under the key of another run, as a mistaken or hostile producer would send them. */
internal fun TreeBindInput.relabelled(key: TreeBindKey, body: Binding = key.binding, vararg parts: TreeBindPart) = copy(
    inventory = if (INVENTORY in parts) TreeBindDeclared(key, inventory.body.copy(binding = body)) else inventory,
    delta = if (DELTA in parts) TreeBindDeclared(key, delta.body.copy(binding = body)) else delta,
    policy = if (POLICY in parts) TreeBindDeclared(key, policy.body.copy(binding = body)) else policy)

/** The reviewed change of one pair against its base and the staged tree, and then the root that its apps lie under. */
internal class TreeCases(private val lab: BindLab) {
    private val planner = lab.planner
    private fun fixture(tag: String, layout: AppLayout = lab.layout) = lab.pair(tag, layout)

    private fun refuse(issue: TreeBindIssue, part: TreeBindPart, reason: BaseProofReason? = null, action: () -> Any) {
        val e = lab.refusal<TreeBindRejected>(action)
        check(e.issue == issue && e.part == part && e.proof?.reason == reason) { "expected $issue $part, got $e" }
    }

    /** The base proof is joined to the audit before packing for one pair. */
    private val changes: Map<String, () -> Unit> = linkedMapOf(
        "tree-exact" to {
            val f = fixture("a")
            val input = f.input()
            val expected = PrepackTreeAudit.Checked(f.after.size, f.layout.entries.size + 2, 0)
            val stage = f.stage()
            val receipt = f.binder().bind(f.model, f.stock, input).audit(stage)
            check(receipt.checked == expected && receipt.review == f.review())
            // The order of independent rows carries no meaning, the set does.
            val reordered = input.copy(inventory = input.inventory.run { copy(body = body.copy(entries = body.entries.reversed())) })
            check(f.binder().bind(f.model, f.stock, reordered).audit(stage).checked == expected)
        },
        "changed-file" to {
            val f = fixture("a")
            val bound = f.binder().bind(f.model, f.stock, f.input())
            val stage = f.stage()
            val file = stage.resolve("etc/edit")
            Files.writeString(file, Files.readString(file).replace("changed", "CHANGED"))
            val e = lab.refusal<PrepackTreeAudit.Mismatch> { bound.audit(stage) }
            check(e.issue == PrepackTreeAudit.Issue.DIGEST && e.relativePath == "etc/edit") { "$e" }
            val g = fixture("a")
            Files.writeString(g.image, Files.readString(g.image).uppercase())
            refuse(BASE_PROOF, BASE, BaseProofReason.FULL_SHA256_MISMATCH) { g.binder().bind(g.model, g.stock, g.input()) }
        },
        "foreign-delta" to {
            val f = fixture("a")
            val foreign = fixture("b", lab.layouts.first { it.identity != f.layout.identity })
            val mixed = f.input().copy(delta = foreign.input().delta)
            refuse(PAIR, DELTA) { f.binder().bind(f.model, f.stock, mixed) }
            // With a copied key only the reviewed content still tells it apart.
            refuse(CONTENT, DELTA) { f.binder().bind(f.model, f.stock, mixed.relabelled(f.key, parts = arrayOf(DELTA))) }
        },
        "foreign-set" to {
            // Control: a consistent foreign set with copied bindings satisfies the audit on its own.
            val f = fixture("a")
            val foreign = fixture("b")
            val copied = foreign.input().relabelled(f.key, parts = described)
            val stage = foreign.stage()
            check(PrepackTreeAudit.verify(stage, f.key.binding, copied.inventory.body, copied.delta.body, copied.policy.body).nodes == f.after.size)
            refuse(CONTENT, INVENTORY) { f.binder().bind(f.model, f.stock, copied.copy(candidate = f.image)) }
            for (part in described) {
                val one = f.input().run {
                    when (part) {
                        INVENTORY -> copy(inventory = copied.inventory)
                        DELTA -> copy(delta = copied.delta)
                        else -> copy(policy = copied.policy.run { copy(body = body.copy(entries = body.entries.drop(1))) })
                    }
                }
                refuse(CONTENT, part) { f.binder().bind(f.model, f.stock, one) }
            }
        },
        "every-field" to {
            val f = fixture("a")
            val k = f.key
            val b = k.binding
            // An absent base would answer BASE_PROOF, so any other refusal came before reading it.
            val input = f.input().copy(candidate = f.dir.resolve("absent"))
            val shared = mapOf(PARTITION to b.copy(partition = "product"), LAYOUT to b.copy(layoutId = digest("x")),
                BASE_SHA to b.copy(baseArtifactSha256 = digest("x")))
            val wrong = listOf(PAIR to k.copy(model = "x"), PAIR to k.copy(stock = "x"), SOURCE to k.copy(sourceId = "x")) +
                shared.map { it.key to k.copy(binding = it.value) }
            for (part in described) {
                for ((issue, key) in wrong) refuse(issue, part) { f.binder().bind(f.model, f.stock, input.relabelled(key, b, part)) }
                for ((issue, body) in shared) refuse(issue, part) { f.binder().bind(f.model, f.stock, input.relabelled(k, body, part)) }
            }
            refuse(BASE_PROOF, BASE, BaseProofReason.PATH_NOT_FOUND) { f.binder().bind(f.model, f.stock, input) }
        },
        "review-row" to {
            val f = fixture("a")
            val row = f.review()
            fun bind(vararg rows: TreeBindReview) = f.binder(rows.toList()).bind(f.model, f.stock, f.input())
            refuse(NO_REVIEW, REVIEW) { bind() }
            refuse(NO_REVIEW, REVIEW) { bind(row.copy(key = row.key.copy(stock = "x"))) }
            refuse(AMBIGUOUS_REVIEW, REVIEW) { bind(row, row) }
            // The layout comes from the planner and the partition from the kind of proof, not from the row.
            refuse(LAYOUT, REVIEW) { bind(row.copy(key = row.key.copy(binding = row.key.binding.copy(layoutId = digest("x"))))) }
            refuse(PARTITION, REVIEW) { bind(row.copy(key = row.key.copy(binding = row.key.binding.copy(partition = "product")))) }
            refuse(SELECTION, REVIEW) { f.binder().bind(lab.held.first, lab.held.second, f.input()) }
            refuse(SELECTION, REVIEW) { f.binder().bind(f.model, "x", f.input()) }
        },
        "complete-changes" to {
            // Every digest here is the reviewed one: the review itself approved an unsuitable delta.
            val f = fixture("a")
            val app = f.layout.entries.first().path
            fun bind(edits: List<Edit>) = f.input(edits).let { f.binder(listOf(f.review(it))).bind(f.model, f.stock, it) }
            refuse(CHANGE_MISSING, DELTA) { bind(f.edits.filter { it.path != app }) }
            refuse(CHANGE_MISSING, DELTA) { bind(f.edits.map { if (it.path == app) it.copy(after = null) else it }) }
            refuse(CHANGE_MISSING, DELTA) { bind(f.edits.filter { it.path != "etc/drop" }) }
            refuse(CHANGE_UNDECLARED, DELTA) { bind(f.edits + Edit("etc/more", null, f.before.getValue("etc/keep"))) }
            refuse(CHANGE_UNDECLARED, DELTA) { bind(f.edits + Edit("empty", null, f.before.getValue("etc"))) }
            val other = file("another app", ImageAttributes("0600", 0, 0, SYSTEM_FILE))
            refuse(CHANGE_ATTRIBUTES, DELTA) { bind(f.edits.map { if (it.path == app) it.copy(after = other) else it }) }
        },
        "base-source" to {
            val f = fixture("a")
            val input = f.input()
            // The proof accepts these bytes for this source, but the descriptions are for another base.
            val actual = Files.writeString(f.dir.resolve("newer"), "newer base", CREATE_NEW)
            refuse(BASE_SHA, BASE) {
                f.binder(bases = listOf(f.base(sha = digest("newer base")))).bind(f.model, f.stock, input.copy(candidate = actual))
            }
            // The right bytes known only under another source must not be borrowed.
            refuse(BASE_PROOF, BASE, BaseProofReason.NO_REVIEWED_BINDING) {
                f.binder(bases = listOf(f.base(sourceId = "x"))).bind(f.model, f.stock, input)
            }
        },
        "replaced-base" to {
            val f = fixture("a")
            val bound = f.binder().bind(f.model, f.stock, f.input())
            val stage = f.stage()
            bound.audit(stage)
            // Even identical bytes: the proven file is not the one a packer would now open.
            Files.move(Files.copy(f.image, f.dir.resolve("copy")), f.image, REPLACE_EXISTING)
            refuse(BASE_REPLACED, BASE) { bound.audit(stage) }
        },
        "frozen-lists" to {
            val f = fixture("a")
            val edits = f.edits.toMutableList()
            val bound = f.binder().bind(f.model, f.stock, f.input(edits))
            edits.clear()
            check(bound.audit(f.stage()).checked.nodes == f.after.size)
            refuse(CONTENT, DELTA) { f.binder().bind(f.model, f.stock, f.input(edits)) }
        },
    )

    /** The layout with most apps. */
    private val layout: AppLayout = lab.layouts.maxBy { it.entries.size }

    /** [more] is what the reviewed delta does beside the applications, null removes a file. */
    private fun rows(layout: AppLayout, stock: Nodes, more: Map<String, Node?> = emptyMap()): BindPair {
        val before = tree(stock)
        val after = more.entries.fold(before) { nodes, (path, node) -> if (node == null) nodes - path else nodes.adding(mapOf(path to node)) }
        return BindPair(lab, layout, before, after.adding(apps(layout)), more.keys)
    }
    private fun run(layout: AppLayout, stock: Nodes = emptyMap(), more: Map<String, Node?> = emptyMap()): BindPair =
        rows(layout, mapOf(CONF to file("kept"), layout.entries.first().path to file("stock app")) + stock, more)

    /** However the second copy came into the rows: named by the review, kept, changed or removed by the delta. */
    private fun copied(layout: AppLayout, path: String, node: Node) = listOf(
        run(layout, more = mapOf(path to node)), run(layout, mapOf(path to node)),
        run(layout, mapOf(path to node), mapOf(path to file("changed"))), run(layout, mapOf(path to node), mapOf(path to null)))

    private fun refuse(issue: TreeBindRootIssue, app: String? = null, action: () -> Any) {
        val e = lab.refusal<TreeBindRootRejected>(action)
        check(e.issue == issue && (app == null || e.app == app)) { "expected $issue $app, got $e" }
    }

    /** An application under two roots of the system partition is refused. No real root is known here. */
    private val places: Map<String, () -> Unit> = linkedMapOf(
        "two-roots" to {
            for (placement in layout.entries) {
                for (node in listOf(file("NOT AN APK ${placement.app}"), file("FOREIGN CONTENT"), link("elsewhere"), folder())) {
                    // Removing a directory is no different from removing a file here.
                    for (run in copied(layout, "system/${placement.path}", node)) refuse(TWO_ROOTS, placement.app) { run.receipt() }
                }
            }
        },
        "all-pairs" to {
            val rows = lab.layouts.map { run(it).rooted() }
            for (layout in lab.layouts) {
                val run = run(layout)
                val receipt = run.receipt()
                check(receipt.checked.regularFiles == layout.entries.size + 1)
                val proof = TreeBindRootProof.confirm(layout, receipt, rows)
                check(proof.root == TreeBindRoot.PARTITION && proof.apps == layout.entries.associate { it.app to it.path })
                check(layout.entries.all { TreeBindRoot.BELOW.path(it) == "system/${it.path}" })
                // A reviewed root below system/ admits nothing: the applications of an accepted delta are not there.
                refuse(NOT_UNDER_ROOT, layout.entries.first().app) {
                    TreeBindRootProof.confirm(layout, receipt, listOf(run.rooted(TreeBindRoot.BELOW)))
                }
                val last = layout.entries.last()
                for (copy in copied(layout, "system/${last.path}", file("FOREIGN CONTENT"))) refuse(TWO_ROOTS, last.app) { copy.receipt() }
            }
            // The proven root is the one source for dirPolicy too: it accepts exactly these prefixes.
            val census = emptyMap<String, Node>().census(Binding(layout.identity, digest("neutral base"), "system"))
            fun policy(prefix: String) = dirPolicy(layout, prefix, census, DirPolicyBase(census.binding, emptyMap()), emptyList(), DirPolicyExceptions.of(planner, emptyList()))
            for (root in TreeBindRoot.entries) check(policy(root.prefix).prefix == root.prefix)
            check(runCatching { policy("other") }.exceptionOrNull()?.message == "unknown system prefix")
        },
        // Only the exact path of an assigned application is refused. Everything else below system/ stays where it was.
        "foreign-files" to {
            for (layout in lab.layouts) {
                val app = layout.entries.first().path
                val stock = listOf("system/$CONF", "system/app/Other/Other.apk", "system/$app.bak", "system/system/$app",
                    "system/${app.substringBeforeLast('/')}/other.txt", "other/$app").associateWith { file("foreign $it") } +
                    ("system/bin" to link("../bin"))
                val run = run(layout, stock, mapOf("system/etc/added.conf" to file("added"), "system/etc/more/added.conf" to file("added")))
                val tree = checkNotNull(run.receipt().checked.tree).entries.associate { it.path to it.node }
                check(stock.all { (path, node) -> tree[path] == node } && run.before.keys.all { it in tree })
            }
        },
        // Why the row is needed: two different bases give TreeBind the same input, down to the last byte.
        "unknown-root" to {
            val conf = file("kept")
            // The partition root is the system directory and holds a foreign directory that is called system.
            val foreign = rows(layout, mapOf("system/$CONF" to conf))
            // The system directory lies below, so the applications land beside it.
            val below = rows(layout, mapOf(CONF to conf).mapKeys { "system/${it.key}" })
            check(foreign.input.copy(candidate = below.image) == below.input && foreign.review == below.review)
            val receipt = below.receipt()
            refuse(NO_PROOF) { below.receipt(roots = emptyList()) }
            val other = runCatching { below.receipt(roots = listOf(below.rooted(TreeBindRoot.BELOW))) }.exceptionOrNull()
            check(other is TreeBindRejected && other.issue == CHANGE_MISSING) { "$other" }
            fun confirm(vararg rows: TreeBindRootReview) = TreeBindRootProof.confirm(layout, receipt, rows.toList())
            refuse(NO_PROOF) { confirm() }
            refuse(NOT_UNDER_ROOT, layout.entries.first().app) { confirm(below.rooted(TreeBindRoot.BELOW)) }
            check(confirm(foreign.rooted()).root == TreeBindRoot.PARTITION)
        },
        "foreign-proof" to {
            val run = run(layout)
            val row = run.rooted()
            val other = run(lab.layouts.first { it.declaration.profile.id != layout.declaration.profile.id })
            val receipt = run.receipt()
            fun confirm(vararg rows: TreeBindRootReview, layout: AppLayout = this.layout, receipt: TreeBindReceipt = run.receipt()) =
                TreeBindRootProof.confirm(layout, receipt, rows.toList())
            check(confirm(row, receipt = receipt).root == TreeBindRoot.PARTITION)
            val moved = other.rooted()
            refuse(NO_PROOF) { confirm(moved) }
            refuse(NO_PROOF) { confirm(row.copy(stock = "x")) }
            refuse(FOREIGN_PROOF) { confirm(moved.copy(model = row.model, stock = row.stock)) }
            refuse(FOREIGN_PROOF) { confirm(run(layout, mapOf("etc/more" to file("more"))).rooted()) }
            refuse(AMBIGUOUS_PROOF) { confirm(row, row) }
            refuse(FOREIGN_TREE) { confirm(row, moved, layout = other.layout) }
            refuse(FOREIGN_TREE) { confirm(row, moved, receipt = receipt.copy(review = other.review)) }
            refuse(FOREIGN_TREE) { confirm(row, receipt = receipt.copy(checked = receipt.checked.copy())) }
        },
    )

    val all = together(changes, places)
}
