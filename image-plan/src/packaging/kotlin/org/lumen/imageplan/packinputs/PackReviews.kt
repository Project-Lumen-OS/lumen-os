// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Path
import org.lumen.imageplan.Edit
import org.lumen.imageplan.Node
import org.lumen.imageplan.Payload
import org.lumen.imageplan.SHA256
import org.lumen.imageplan.digest
import org.lumen.imageplan.imageanswers.AnswerRow as Row
import org.lumen.imageplan.packinputs.PackInputsIssue.*

/**
 * What a person has looked at about the image of one model. The first four are those of ReviewDigests: every node of the base, every path that the image changes with its node before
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
    /** In the columns of [PackReviews], without the model. */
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

/** reviews.tsv of the module: `model state inventory delta policy capabilities other_changes marks`, one row for each model whose image somebody has looked at. reviewDraft writes the rows. */
internal class PackReviews private constructor(private val rows: Map<String, PackReview>) {
    val models: Set<String> get() = rows.keys
    fun of(model: String): PackReview? = rows[model]

    companion object {
        const val TABLE = "reviews.tsv"
        val columns = listOf("model", "state", "inventory", "delta", "policy", "capabilities", "other_changes", "marks")
        private val table = PackTable(TABLE, 0..10_000, *columns.toTypedArray(), longest = 1 shl 16)
        private val name = Regex("[a-z0-9]+")
        private val state = Regex("${PackReview.CHECKING}|${PackReview.TRIED}")
        private val marks = Regex("([0-9a-f]{${PackReview.MARK}})+")

        fun load(module: Path): PackReviews {
            val rows = table.read(module).first.map { row ->
                row.text("model", name) to PackReview(row.text("inventory", SHA256), row.text("delta", SHA256), row.text("policy", SHA256), row.optional("capabilities", SHA256),
                    row.text("other_changes", SHA256), row.optional("marks", marks)?.chunked(PackReview.MARK).orEmpty().toSet(), row.text("state", state) == PackReview.TRIED)
            }
            table.sorted(rows.map { it.first })
            return PackReviews(rows.toMap())
        }

        /** The whole table with these rows in the place of the ones that it has for the same models. What somebody has tried stays so only if nothing has changed. */
        fun text(module: Path, drafts: Map<String, PackReview>): String = load(module).rows.let { old -> old + drafts.mapValues { (model, draft) -> old[model]?.takeIf { it.copy(tried = false) == draft } ?: draft } }.toSortedMap().entries.joinToString("", columns.joinToString("\t", postfix = "\n")) { (model, review) ->
            (listOf(model) + review.cells).joinToString("\t", postfix = "\n")
        }
    }
}

/** What an image is otherwise than the [review] of its model: [columns] of reviews.tsv with other digests, the changed [paths] that nobody has looked at, and how many reviewed ones are [gone] or are among those. */
internal class PackDifference(val review: PackReview?, found: PackReview, edits: List<Edit>) {
    val columns: List<String> = if (review == null) emptyList() else PackReviews.columns.drop(2).dropLast(1).zip(review.cells.drop(1).zip(found.cells.drop(1))).filter { (_, both) -> both.first != both.second }.map { it.first }
    val paths: List<Edit> = if (review == null || columns.isEmpty()) emptyList() else edits.filter { PackReview.mark(it) !in review.marks }.sortedBy { it.path }
    val gone: Int = if (columns.isEmpty()) 0 else review!!.marks.size - review.marks.count(found.marks::contains)
    val same get() = review != null && columns.isEmpty()

    /** For the answers about an image. */
    val row: List<String> get() = Row.REVIEW.row(if (same) Row.SAME else if (review == null) Row.NONE else Row.OTHER, paths.size, columns.joinToString(",").ifEmpty { Row.NONE }, review?.state ?: Row.NONE)
    /** In one sentence. */
    val text: String get() = when {
        review == null -> "nobody has reviewed this model, ${PackReviews.TABLE} has no row for it"
        columns.isEmpty() -> "every path is as ${PackReviews.TABLE} has it"
        else -> "${PackReviews.TABLE} has another ${columns.joinToString(", ")}: ${paths.size} paths are new or have another content or attribute, $gone reviewed ones are gone or among them"
    }
    /** Each path with what it is in the base and in the image. */
    val rows: List<String> get() = listOf("path\tin the base\tin the image") + paths.map { edit -> listOf(edit.path.ifEmpty { "." }, PackReview.text(edit.before), PackReview.text(edit.after)).joinToString("\t") }

    fun requireSame(model: String) = demand(same, REVIEW, "$model: $text. Look at the change with reviewDraft, then put its row into ${PackReviews.TABLE}")
}
