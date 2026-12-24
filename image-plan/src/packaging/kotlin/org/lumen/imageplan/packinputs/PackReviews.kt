// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Path
import org.lumen.imageplan.PrepackTreeAudit.Edit
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.digest
import org.lumen.imageplan.packinputs.PackInputsIssue.*

/**
 * What a person has looked at about the image of one pair. The first four are digests of TreeBindDigest: every node of the base, every path that the image changes with its node before
 * and after, the owner, mode and label of every node, and the capabilities. [other] is the digest of the paths alone that the system layer changes. [marks] has a short mark for each
 * changed path and its new node. They prove nothing, the digests do. They name the paths that are other ones since the review.
 *
 * An image has its version, its build id and, as a release, its commit in its property files. A review is about the same image with the version 0.0.0, the build id [MINUTE] and no
 * commit, so one row stands for every version and every commit as long as nothing else changes.
 *
 * It says what a checking image is made of, and nothing about how it works. Only if somebody has [tried] this image on a projector the row may say so, and that is written by hand.
 */
internal data class PackReview(val inventory: String, val delta: String, val policy: String, val capabilities: String?, val other: String, val marks: Set<String>, val tried: Boolean = false) {
    val state get() = if (tried) TRIED else CHECKING
    /** In the columns of [PackReviews], without the pair. */
    val cells get() = listOf(state, inventory, delta, policy, capabilities ?: NONE, other, marks.sorted().joinToString("").ifEmpty { NONE })

    companion object {
        const val NONE = "-"
        const val CHECKING = "checking"
        const val TRIED = "tried"
        const val MARK = 6
        const val MINUTE = "200001010000"
        fun mark(edit: Edit): String = digest("${edit.path}\n${text(edit.after)}").take(MARK)

        /** A node in words, for the person who looks at a change. */
        fun text(node: Node?): String = node?.run {
            val (kind, content) = when (val payload = payload) {
                Payload.Directory -> "d" to NONE
                is Payload.Regular -> "f" to "${payload.length} ${payload.sha256}"
                is Payload.Symlink -> "l" to payload.target
            }
            attributes.run { listOf(kind, mode, uid, gid, label, content).joinToString(" ") }
        } ?: NONE
    }
}

/** reviews.tsv of the module: `model stock state inventory delta policy capabilities other_changes marks`, one row for each pair that somebody has looked at. reviewDraft writes the rows. */
internal class PackReviews private constructor(private val rows: Map<String, PackReview>) {
    val pairs: Set<String> get() = rows.keys
    fun of(pair: String): PackReview? = rows[pair]

    companion object {
        const val TABLE = "reviews.tsv"
        val columns = listOf("model", "stock", "state", "inventory", "delta", "policy", "capabilities", "other_changes", "marks")
        private val table = PackTable(TABLE, 0..10_000, *columns.toTypedArray(), longest = 1 shl 16)
        private val sha256 = Regex("[0-9a-f]{64}")
        private val name = Regex("[a-z0-9]+")
        private val stock = Regex("v?[0-9.]+")
        private val state = Regex("${PackReview.CHECKING}|${PackReview.TRIED}")
        private val marks = Regex("([0-9a-f]{${PackReview.MARK}})+")

        fun load(module: Path): PackReviews {
            val rows = table.read(module).first.map { row ->
                "${row.text("model", name)}-${row.text("stock", stock)}" to PackReview(row.text("inventory", sha256), row.text("delta", sha256), row.text("policy", sha256), row.optional("capabilities", sha256),
                    row.text("other_changes", sha256), row.optional("marks", marks)?.chunked(PackReview.MARK).orEmpty().toSet(), row.text("state", state) == PackReview.TRIED)
            }
            table.sorted(rows.map { it.first })
            return PackReviews(rows.toMap())
        }

        /** The whole table with these rows in the place of the ones that it has for the same pairs. What somebody has tried stays so only if nothing has changed. */
        fun text(module: Path, drafts: Map<String, PackReview>): String = load(module).rows.let { old -> old + drafts.mapValues { (pair, draft) -> old[pair]?.takeIf { it.copy(tried = false) == draft } ?: draft } }.toSortedMap().entries.joinToString("", columns.joinToString("\t", postfix = "\n")) { (pair, review) ->
            (listOf(pair.substringBefore('-'), pair.substringAfter('-')) + review.cells).joinToString("\t", postfix = "\n")
        }
    }
}

/** What an image is otherwise than the [review] of its pair: [columns] of reviews.tsv with other digests, the changed [paths] that nobody has looked at, and how many reviewed ones are [gone] or are among those. */
internal class PackDifference(val review: PackReview?, found: PackReview, edits: List<Edit>) {
    val columns: List<String> = if (review == null) emptyList() else PackReviews.columns.drop(3).dropLast(1).zip(review.cells.drop(1).zip(found.cells.drop(1))).filter { (_, both) -> both.first != both.second }.map { it.first }
    val paths: List<Edit> = if (review == null || columns.isEmpty()) emptyList() else edits.filter { PackReview.mark(it) !in review.marks }.sortedBy { it.path }
    val gone: Int = if (columns.isEmpty()) 0 else review!!.marks.size - review.marks.count(found.marks::contains)
    val same get() = review != null && columns.isEmpty()

    /** In one sentence. */
    val text: String get() = when {
        review == null -> "nobody has reviewed this pair, ${PackReviews.TABLE} has no row for it"
        columns.isEmpty() -> "every path is as ${PackReviews.TABLE} has it"
        else -> "${PackReviews.TABLE} has another ${columns.joinToString(", ")}: ${paths.size} paths are new or have another content or attribute, $gone reviewed ones are gone or among them"
    }
    /** Each path with what it is in the base and in the image. */
    val rows: List<String> get() = listOf("path\tin the base\tin the image") + paths.map { edit -> listOf(edit.path.ifEmpty { "." }, PackReview.text(edit.before), PackReview.text(edit.after)).joinToString("\t") }

    fun requireSame(pair: String) = demand(same, REVIEW, "$pair: $text. Look at the change with reviewDraft, then put its row into ${PackReviews.TABLE}")
}
