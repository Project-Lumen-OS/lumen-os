// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.applabelbind

import org.lumen.imageplan.AppLabels
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.applabelbind.AppLabelIssue.*
import org.lumen.imageplan.dirpolicy.DirPolicyField
import org.lumen.imageplan.dirpolicy.fields
import org.lumen.imageplan.treebind.TreeBindReceipt

internal enum class AppLabelIssue { NO_TREE, LAYOUT, PAIR, BINDING, PARTITION, MISSING_APP, CONTRADICTION }

/** UNCONFIRMED: nothing contradicts the declaration, but it does not name every attribute of every app. */
internal enum class AppLabelVerdict { MATCHES_DECLARATION, UNCONFIRMED }

/** The declaration comes from earlier recipes. No device policy, libselinux or image takes part in this check. */
internal enum class AppLabelDevicePolicy { NOT_TESTED }

internal data class AppLabelContradiction(
    val app: String, val field: DirPolicyField, val declared: String, val actual: String?,
)

/** The default text only counts the fields. Apps and values are in [app] and [contradictions]. */
internal class AppLabelRejected(
    val issue: AppLabelIssue, val app: String? = null, val contradictions: List<AppLabelContradiction> = emptyList(),
) : IllegalStateException("app labels: $issue ${contradictions.map { it.field }.counted()}".trimEnd())

/** [actual] is the audited node. For a field in [undeclared] it is the only value, and it does not confirm itself. */
internal data class AppLabelRow(
    val app: String, val path: String, val actual: ImageAttributes, val undeclared: Set<DirPolicyField>,
)

private fun List<DirPolicyField>.counted(): String =
    groupingBy { it }.eachCount().toSortedMap().entries.joinToString(",") { "${it.key}:${it.value}" }

private fun demand(ok: Boolean, issue: AppLabelIssue) {
    if (!ok) throw AppLabelRejected(issue)
}

/**
 * Compares the declared attributes of every app with the audited final tree, after the audit and before packaging.
 * [AppLayout] declares the mode and, for most pairs, the owner. [AppLabels] declares the label that it leaves open, and the owner with it.
 * No other check compares that label: TreeBind accepts any value for an open one, and ImageMetadataWriter only
 * looks up its type. Other files and all directories have no declaration here. They are counted, not checked.
 */
internal class AppLabelBind private constructor(val receipt: TreeBindReceipt, val rows: List<AppLabelRow>, val otherNodes: Int) {
    val verdict = if (rows.all { it.undeclared.isEmpty() }) AppLabelVerdict.MATCHES_DECLARATION else AppLabelVerdict.UNCONFIRMED
    val devicePolicy = AppLabelDevicePolicy.NOT_TESTED

    /** No paths. */
    fun summary() = "APPLABELS $verdict pair=${receipt.review.key.run { "$model-$stock" }} delta=${receipt.review.deltaSha256} " +
        "apps=${rows.size} undeclared=${rows.flatMap { it.undeclared }.counted().ifEmpty { "-" }} other=$otherNodes:NOT_CHECKED " +
        "device-policy=$devicePolicy authorization=NOT_GRANTED"

    /** For a step that needs a complete declaration. Passing it is not permission to package. */
    fun requireDeclared() = check(verdict == AppLabelVerdict.MATCHES_DECLARATION) { summary() }

    companion object {
        /** [receipt] has to come from the audit itself: a copy of its counts has no tree. */
        fun bind(labels: AppLabels, layout: AppLayout, receipt: TreeBindReceipt): AppLabelBind {
            val tree = receipt.checked.tree ?: throw AppLabelRejected(NO_TREE)
            val key = receipt.review.key
            demand(tree.binding.layoutId == layout.identity, LAYOUT)
            demand(key.model == layout.declaration.profile.id && key.stock == layout.declaration.stock, PAIR)
            demand(key.binding == tree.binding, BINDING)
            demand(tree.binding.partition == "system", PARTITION) // The only one that has places for the layout.

            // AppLabels answers for a whole layout or refuses it. A refusal leaves every label undeclared:
            // neither the audited value nor the label of another pair takes its place.
            val declared = try { labels.attributes(layout) } catch (_: IllegalArgumentException) { emptyMap() }
            val nodes = tree.entries.associate { it.path to it.node }
            val contradictions = mutableListOf<AppLabelContradiction>()
            val rows = layout.entries.zip(receipt.root.place(layout)) { entry, placed ->
                val node = nodes[placed.path]
                if (node?.payload !is Payload.Regular) throw AppLabelRejected(MISSING_APP, entry.app)
                val wanted = (declared[entry.path] ?: entry.attributes.copy(label = null)).fields()
                val found = node.attributes.fields()
                for ((field, value) in wanted) {
                    if (found[field] != value) contradictions += AppLabelContradiction(entry.app, field, value, found[field])
                }
                AppLabelRow(entry.app, placed.path, node.attributes, DirPolicyField.entries.toSet() - wanted.keys)
            }
            if (contradictions.isNotEmpty()) throw AppLabelRejected(CONTRADICTION, contradictions = contradictions)
            return AppLabelBind(receipt, rows, nodes.size - rows.size)
        }
    }
}
