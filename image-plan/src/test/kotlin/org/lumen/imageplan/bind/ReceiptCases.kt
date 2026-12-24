// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.bind

import java.lang.StackWalker.Option.RETAIN_CLASS_REFERENCE
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import org.lumen.imageplan.Planner
import org.lumen.imageplan.PrepackTreeAudit
import org.lumen.imageplan.PrepackTreeAudit.Binding
import org.lumen.imageplan.apkdelta.ApkDelta
import org.lumen.imageplan.apkdelta.ApkDeltaIssue
import org.lumen.imageplan.apkdelta.ApkDeltaRejected
import org.lumen.imageplan.baseproof.BaseProofReason
import org.lumen.imageplan.baseproof.ReviewedSystemBase
import org.lumen.imageplan.digest
import org.lumen.imageplan.inputreceipt.InputReceipt
import org.lumen.imageplan.inputreceipt.InputReceiptIssue
import org.lumen.imageplan.inputreceipt.InputReceiptPart
import org.lumen.imageplan.inputreceipt.InputReceiptProblem
import org.lumen.imageplan.inputreceipt.InputSubject
import org.lumen.imageplan.inputreceipt.InputUse
import org.lumen.imageplan.inputreceipt.InputUse.*
import org.lumen.imageplan.inputreceipt.InventoryOrigin
import org.lumen.imageplan.inputreceipt.SourceInput
import org.lumen.imageplan.inputreceipt.UseRecord
import org.lumen.imageplan.receiptbind.ReceiptBind
import org.lumen.imageplan.receiptbind.ReceiptBindBound
import org.lumen.imageplan.receiptbind.ReceiptBindRefused
import org.lumen.imageplan.receiptbind.bindPackaging
import org.lumen.imageplan.treebind.TreeBind
import org.lumen.imageplan.treebind.TreeBindDeclared
import org.lumen.imageplan.treebind.TreeBindDigest
import org.lumen.imageplan.treebind.TreeBindInput
import org.lumen.imageplan.treebind.TreeBindIssue
import org.lumen.imageplan.treebind.TreeBindIssue.*
import org.lumen.imageplan.treebind.TreeBindKey
import org.lumen.imageplan.treebind.TreeBindPart
import org.lumen.imageplan.treebind.TreeBindPart.*
import org.lumen.imageplan.treebind.TreeBindRejected
import org.lumen.imageplan.treebind.TreeBindReview

/** Everything an independent reviewer keeps, for both checks. */
private data class Registers(val books: Books, val bases: List<ReviewedSystemBase>, val reviews: List<TreeBindReview>)

private data class Run(
    val registers: Registers, val subject: InputSubject, val sources: List<SourceInput>?, val input: TreeBindInput,
    val use: InputUse = PACKAGING,
) {
    fun binder(planner: Planner) = registers.run { ReceiptBind(planner, books.receipt(planner.registry), bases, reviews, roots(reviews)) }
    fun bind(planner: Planner): ReceiptBindBound = binder(planner).bind(subject, use, sources, input)

    fun registers(change: Registers.() -> Registers) = copy(registers = registers.change())
    fun books(change: Books.() -> Books) = registers { copy(books = books.change()) }
    fun input(change: TreeBindInput.() -> TreeBindInput) = copy(input = input.change())
}

private val BindPair.run get() = Run(Registers(books, listOf(base()), listOf(review)), subject, sources, input)

private val BindPair.packaging get() = books.uses.single()
private val BindPair.comparison get() = packaging.copy(use = LOCAL_COMPARISON, decision = "neutral-comparison")
private fun BindPair.allowing(vararg uses: UseRecord) = run.books { copy(uses = uses.toList()) }.binder(lab.planner)

/** Stands in for the base. Any call on it, even for its name or its file system, ends the run and is kept. */
private class Tripwire {
    class Tripped : RuntimeException()
    var calls = 0
    var by: Class<*>? = null

    val path = Proxy.newProxyInstance(Tripwire::class.java.classLoader, arrayOf(Path::class.java)) { _, _, _ ->
        calls++
        by = StackWalker.getInstance(RETAIN_CLASS_REFERENCE).walk { frames ->
            frames.map { it.declaringClass }.filter { it == InputReceipt::class.java || it == TreeBind::class.java }.findFirst().orElse(null)
        }
        throw Tripped()
    } as Path
}

/** One description under another key, or under the right key with another binding inside. */
private fun TreeBindInput.relabelled(part: TreeBindPart, key: TreeBindKey, body: Binding = key.binding) = relabelled(key, body, part)

/** The tree bind only for a confirmed input, and packaging apart from a comparison until the tree is handed over. */
internal class ReceiptCases(private val lab: BindLab) {
    private val planner = lab.planner
    private val described = listOf(INVENTORY, DELTA, POLICY)

    /** Two builds of one pair and one source ID: only the revision, the bytes and the inventory of each are its own. */
    private fun two() = lab.pair("a") to lab.pair("b")

    /** Control for the refusals below: with nothing wrong the base is opened, and by the receipt first. */
    private fun opened(run: Run) {
        val wire = Tripwire()
        val e = runCatching { run.input { copy(candidate = wire.path) }.bind(planner) }.exceptionOrNull()
        check(e is Tripwire.Tripped && wire.calls == 1 && wire.by == InputReceipt::class.java) { "expected the receipt to open the base: ${wire.by} $e" }
    }

    private fun early(run: Run): Throwable {
        val wire = Tripwire()
        val e = lab.refusal<Throwable> { run.input { copy(candidate = wire.path) }.bind(planner) }
        check(wire.calls == 0) { "the base was opened first, by ${wire.by}" }
        return e
    }

    private fun refuse(issue: TreeBindIssue, part: TreeBindPart, run: Run) = rejected(issue, part, early(run))
    private fun rejected(issue: TreeBindIssue, part: TreeBindPart, e: Throwable) =
        check(e is TreeBindRejected && e.issue == issue && e.part == part && e.proof == null) { "expected $issue $part, got $e" }

    private fun unconfirmed(run: Run, vararg issues: Pair<InputReceiptPart, InputReceiptProblem>) {
        val e = early(run)
        check(e is ReceiptBindRefused && e.refusal.proof == null &&
            e.refusal.issues == issues.map { InputReceiptIssue(it.first, it.second) }.toSet()) { "expected ${issues.toList()}, got $e" }
    }

    private val confirmed = linkedMapOf<String, () -> Unit>(
        "receipt-exact" to {
            // The receipt knows two images of the pair and source ID. Only the expected one is bound.
            val (a, b) = two()
            val bound = a.run.books { this + b.books }.bind(planner)
            check(bound.input.run { subject == a.subject && revisionId == a.packaging.revisionId && inventorySha256 == a.review.inventorySha256 &&
                use == PACKAGING })
            val receipt = bound.tree.audit(a.stage())
            check(receipt.review == a.review && receipt.checked.nodes == a.after.size)
        },
        "same-pair-other-sha" to {
            val (a, b) = two()
            check(a.subject.copy(imageSha256 = b.subject.imageSha256) == b.subject)
            opened(a.run)
            opened(b.run)
            refuse(BASE_SHA, INVENTORY, a.run.copy(input = b.input))
            for (part in described) {
                refuse(BASE_SHA, part, a.run.input { relabelled(part, b.key) })
                refuse(BASE_SHA, part, a.run.input { relabelled(part, a.key, b.key.binding) })
                refuse(BASE_SHA, part, a.run.input { relabelled(part, b.key, a.key.binding) })
            }
            // One register is about the other image. TreeBind alone finds this review by the pair.
            refuse(BASE_SHA, REVIEW, a.run.registers { copy(reviews = b.run.registers.reviews) })
            refuse(BASE_SHA, REVIEW, b.run.registers { copy(reviews = a.run.registers.reviews) })
            refuse(BASE_SHA, REVIEW, a.run.registers { copy(reviews = listOf(a.review.copy(key = b.key))) })
            refuse(BASE_SHA, BASE, a.run.registers { copy(bases = b.run.registers.bases) })
            refuse(BASE_SHA, BASE, a.run.registers { copy(bases = bases + b.run.registers.bases) })
            refuse(BASE_SHA, BASE, a.run.registers { copy(bases = bases + bases) })
            refuse(BASE_SHA, BASE, a.run.registers { copy(bases = emptyList()) })
            // Everything the run and TreeBind hold agrees on the other image; the request does not.
            refuse(BASE_SHA, REVIEW, b.run.copy(subject = a.subject))
        },
        "same-pair-other-inventory" to {
            // The key is copied, so pair, source ID, image and layout agree. Only the rows differ.
            val (a, b) = two()
            val other = a.input.copy(inventory = TreeBindDeclared(a.key, b.input.inventory.body.copy(binding = a.key.binding)))
            val reviewed = a.review.copy(inventorySha256 = TreeBindDigest.inventory(other.inventory))
            check(reviewed != a.review)
            opened(a.run)
            refuse(CONTENT, INVENTORY, a.run.copy(input = other))
            refuse(CONTENT, INVENTORY, a.run.registers { copy(reviews = listOf(reviewed)) })
            // The review of the tree took the other inventory over. Only the receipt still knows better.
            unconfirmed(a.run.copy(input = other).registers { copy(reviews = listOf(reviewed)) },
                InputReceiptPart.INVENTORY to InputReceiptProblem.DIFFERENT_INVENTORY)
            // A path that cannot be encoded has no digest to compare.
            refuse(CONTENT, INVENTORY, a.run.input { copy(inventory = inventory.run {
                copy(body = body.copy(entries = body.entries + body.entries.last().copy(path = "etc/\uD800")))
            }) })
        },
        "other-pair-or-source" to {
            val (a) = two()
            opened(a.run)
            for (part in described) {
                refuse(PAIR, part, a.run.input { relabelled(part, a.key.copy(model = "x")) })
                refuse(PAIR, part, a.run.input { relabelled(part, a.key.copy(stock = "x")) })
                refuse(SOURCE, part, a.run.input { relabelled(part, a.key.copy(sourceId = "x")) })
            }
            fun reviews(vararg rows: TreeBindReview) = a.run.registers { copy(reviews = rows.toList()) }
            refuse(SOURCE, REVIEW, reviews(a.review.copy(key = a.key.copy(sourceId = "x"))))
            refuse(NO_REVIEW, REVIEW, reviews())
            refuse(NO_REVIEW, REVIEW, reviews(a.review.copy(key = a.key.copy(model = "x"))))
            refuse(NO_REVIEW, REVIEW, reviews(a.review.copy(key = a.key.copy(stock = "x"))))
            refuse(AMBIGUOUS_REVIEW, REVIEW, reviews(a.review, a.review))
        },
        "no-confirmation" to {
            // Every description, the review and the base table are right in all of these.
            val (a, b) = two()
            val absent = InputReceiptProblem.NOT_RECORDED
            val nothing = arrayOf(InputReceiptPart.REVISION to absent, InputReceiptPart.INVENTORY to absent, InputReceiptPart.USE to absent)
            opened(a.run)
            unconfirmed(a.run.books { Books(emptyList(), emptyList(), emptyList()) }, *nothing)
            unconfirmed(a.run.books { copy(revisions = emptyList()) }, nothing[0])
            unconfirmed(a.run.books { copy(inventories = emptyList()) }, nothing[1])
            unconfirmed(a.run.books { copy(uses = emptyList()) }, nothing[2])
            // Only the other image of the pair is confirmed.
            unconfirmed(a.run.books { b.books }, *nothing)
            unconfirmed(a.run.copy(sources = null), InputReceiptPart.REVISION to InputReceiptProblem.NOT_PRESENTED)
            unconfirmed(a.run.copy(sources = b.sources), InputReceiptPart.REVISION to InputReceiptProblem.DIFFERENT_REVISION)
            unconfirmed(a.run.copy(use = LOCAL_COMPARISON), InputReceiptPart.USE to InputReceiptProblem.OTHER_USE)
            unconfirmed(a.run.books { copy(inventories = inventories.map { it.copy(origin = InventoryOrigin.READ_FROM_IMAGE) }) },
                InputReceiptPart.INVENTORY to InputReceiptProblem.NOT_INDEPENDENT)
        },
        "wrong-bytes" to {
            // Right documents, but the file is the other image. The receipt answers, TreeBind is not asked.
            val (a, b) = two()
            val e = lab.refusal<ReceiptBindRefused> { a.run.input { copy(candidate = b.image) }.bind(planner) }
            check(e.refusal.issues == setOf(InputReceiptIssue(InputReceiptPart.IMAGE, InputReceiptProblem.BASE_PROOF)) &&
                e.refusal.proof?.reason == BaseProofReason.FULL_SHA256_MISMATCH) { "$e" }
        },
        "changed-in-between" to {
            // The rows change while the receipt reads the sources: after their digest, before TreeBind copies them.
            val (a, b) = two()
            val entries = a.input.inventory.body.entries.toMutableList()
            val sources = object : AbstractList<SourceInput>() {
                override val size = a.sources.size
                override fun get(index: Int): SourceInput {
                    entries.clear()
                    entries += b.input.inventory.body.entries
                    return a.sources[index]
                }
            }
            val run = a.run.copy(sources = sources).input { copy(inventory = inventory.run { copy(body = body.copy(entries = entries)) }) }
            rejected(CONTENT, INVENTORY, lab.refusal { run.bind(planner) })
            check(entries == b.input.inventory.body.entries)
        },
        // The boundary of this check, not a desired feature: only TreeBind knows these rules, and it runs second.
        "refused-after-the-first-read" to {
            val (a, b) = two()
            val delta = a.run.input { copy(delta = TreeBindDeclared(a.key, b.input.delta.body.copy(binding = a.key.binding))) }
            val layout = a.run.input { relabelled(POLICY, a.key.copy(binding = a.key.binding.copy(layoutId = digest("x")))) }
            for ((run, issue, part) in listOf(Triple(delta, CONTENT, DELTA), Triple(layout, LAYOUT, POLICY))) {
                opened(run)
                rejected(issue, part, lab.refusal { run.bind(planner) })
            }
        },
    )

    /** Control for the refusals below: with a packaging record the same request does reach the base. */
    private fun BindPair.opened(vararg uses: UseRecord) {
        val base = Tripwire()
        val e = runCatching { allowing(*uses).bindPackaging(subject, sources, input.copy(candidate = base.path)) }.exceptionOrNull()
        check(e is Tripwire.Tripped && base.calls == 1) { "expected the base to be opened, got $e" }
    }

    /** Refused by exactly this one problem of the use record, with the base untouched. */
    private fun BindPair.unopened(problem: InputReceiptProblem, vararg uses: UseRecord) {
        val base = Tripwire()
        val e = lab.refusal<ReceiptBindRefused> { allowing(*uses).bindPackaging(subject, sources, input.copy(candidate = base.path)) }
        check(base.calls == 0) { "the base was opened first" }
        check(e.refusal.proof == null && e.refusal.issues == setOf(InputReceiptIssue(InputReceiptPart.USE, problem))) { "expected $problem, got $e" }
    }

    // One image whose revision, inventory, review and tree all agree. Only the use records differ from case to case.
    private val handed = linkedMapOf<String, () -> Unit>(
        // Why the type exists. A comparison is a valid request of its own and still passes to the end, but neither
        // the tree nor its receipts say what they were confirmed for.
        "comparison-by-itself" to {
            with(lab.pair()) {
                val compared = allowing(comparison).bind(subject, LOCAL_COMPARISON, sources, input)
                val packed = allowing(packaging).bind(subject, PACKAGING, sources, input)
                check(compared.input.use == LOCAL_COMPARISON && packed.input.use == PACKAGING)
                val stage = stage()
                val (one, two) = listOf(compared, packed).map { ApkDelta.audit(it.tree, stage, layout, contents, input.delta) }
                check(one == two) { "the receipts now differ: is the separate type still needed?" }
            }
        },
        "comparison-is-not-packaging" to {
            with(lab.pair()) {
                opened(packaging)
                unopened(InputReceiptProblem.OTHER_USE, comparison)
                unopened(InputReceiptProblem.NOT_RECORDED)
                // A comparison that has already passed on the same registers grants nothing.
                val binder = allowing(comparison)
                binder.bind(subject, LOCAL_COMPARISON, sources, input)
                val e = lab.refusal<ReceiptBindRefused> { binder.bindPackaging(subject, sources, input) }
                check(e.refusal.issues == setOf(InputReceiptIssue(InputReceiptPart.USE, InputReceiptProblem.OTHER_USE)))
            }
        },
        "packaging" to {
            with(lab.pair()) {
                val stage = stage()
                val bound = allowing(packaging).bindPackaging(subject, sources, input)
                check(bound.input.use == PACKAGING && bound.input.decision == packaging.decision && bound.input.subject == subject)
                val tree = allowing(packaging).bind(subject, PACKAGING, sources, input).tree
                check(bound.auditContents(stage, layout, contents) == ApkDelta.audit(tree, stage, layout, contents, input.delta))
            }
        },
        // Both uses are recorded for one image. Each request takes its own record, in either order.
        "both-recorded" to {
            with(lab.pair()) {
                val stage = stage()
                for (uses in listOf(arrayOf(comparison, packaging), arrayOf(packaging, comparison))) {
                    val binder = allowing(*uses)
                    val bound = binder.bindPackaging(subject, sources, input)
                    bound.auditContents(stage, layout, contents)
                    check(bound.input.use == PACKAGING && bound.input.decision == packaging.decision)
                    val compared = binder.bind(subject, LOCAL_COMPARISON, sources, input).input
                    check(compared.use == LOCAL_COMPARISON && compared.decision == comparison.decision)
                }
            }
        },
        // A sound comparison record next to an unusable packaging one does not stand in for it.
        "unusable-packaging-record" to {
            with(lab.pair()) {
                opened(comparison, packaging)
                unopened(InputReceiptProblem.DIFFERENT_REVISION, comparison, packaging.copy(revisionId = digest("x")))
                unopened(InputReceiptProblem.DIFFERENT_INVENTORY, comparison, packaging.copy(inventorySha256 = digest("x")))
                unopened(InputReceiptProblem.MALFORMED, comparison, packaging.copy(decision = " "))
                unopened(InputReceiptProblem.AMBIGUOUS, comparison, packaging, packaging)
                unopened(InputReceiptProblem.OTHER_USE, comparison, packaging.copy(subject = subject.copy(imageSha256 = digest("x"))))
            }
        },
        // One refusal of every check behind this call. The cases above have the rest.
        "original-checks" to {
            with(lab.pair()) {
                val binder = allowing(packaging)
                val base = Tripwire()
                val foreign = lab.refusal<TreeBindRejected> {
                    binder.bindPackaging(subject.copy(imageSha256 = digest("x")), sources, input.copy(candidate = base.path))
                }
                check(foreign.issue == BASE_SHA && foreign.part == REVIEW)
                val unknown = lab.refusal<ReceiptBindRefused> { binder.bindPackaging(subject, null, input.copy(candidate = base.path)) }
                check(unknown.refusal.issues == setOf(InputReceiptIssue(InputReceiptPart.REVISION, InputReceiptProblem.NOT_PRESENTED)))
                check(base.calls == 0) { "the base was opened first" }

                val other = Files.writeString(dir.resolve("other"), "another base\n", CREATE_NEW)
                val bytes = lab.refusal<ReceiptBindRefused> { binder.bindPackaging(subject, sources, input.copy(candidate = other)) }
                check(bytes.refusal.proof?.reason == BaseProofReason.FULL_SHA256_MISMATCH)

                val bound = binder.bindPackaging(subject, sources, input)
                val stage = stage()
                val app = contents.first().app
                val alien = contents.map { if (it.app == app) it.copy(sha256 = digest("x")) else it }
                val content = lab.refusal<ApkDeltaRejected> { bound.auditContents(stage, layout, alien) }
                check(content.issue == ApkDeltaIssue.SHA && content.app == app)
                val kept = stage.resolve("etc/keep")
                Files.writeString(kept, Files.readString(kept).uppercase())
                val changed = lab.refusal<PrepackTreeAudit.Mismatch> { bound.auditContents(stage, layout, contents) }
                check(changed.issue == PrepackTreeAudit.Issue.DIGEST)
            }
        },
    )

    val all = together(confirmed, handed)
}
