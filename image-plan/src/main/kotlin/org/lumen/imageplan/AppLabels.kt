// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Path

private const val HEADER = "model\tstock\tlabel"
private const val UNDECLARED = "-"
private val concreteLabel = Regex("u:object_r:[a-z][a-z0-9_]*:s0")

// The two kinds of application rows that a declaration completes. Every other row is refused, and so is a layout with both kinds.
// The first one leaves its label open.
private val openRow = ImageAttributes("0644", 0, 0, "{LABEL}")
// The second one is of a recipe that leaves owner and label to its packer. That packer gives 0:0 to every app, so the declared label stands for both.
private val packerRow = ImageAttributes("0644", null, null, null)

/**
 * Application labels declared for exact model and stock pairs. A label belongs only to [AppLayout] rows that carry
 * the literal {LABEL}, or no owner and no label at all. The Home policy file, directories and capabilities are not declared here.
 */
internal class AppLabels private constructor(private val declared: Map<Pair<String, String>, String?>) {

    /** Exact path to label for every application of [layout]. Refuses the whole layout rather than part of it. */
    fun bind(layout: AppLayout): Map<String, String> {
        val pair = layout.declaration.profile.id to layout.declaration.stock
        val rows = layout.entries.map { it.attributes }
        require(rows.all { it == openRow } || declared[pair] != null && rows.all { it == packerRow }) { "application row without owner or open label" }
        val label = requireNotNull(declared[pair]) { "no application label declared" }
        return layout.entries.associate { it.path to label }
    }

    /** Exact path to what a declared app has to be: mode, owner and the label of its pair. */
    fun attributes(layout: AppLayout): Map<String, ImageAttributes> = bind(layout).mapValues { openRow.copy(label = it.value) }

    companion object {
        const val TABLE = "app-labels.tsv"

        fun load(registry: Registry, input: Path): AppLabels = of(registry, read(input))

        /** The rows of the reviewed table. */
        internal fun read(input: Path): Map<Pair<String, String>, String?> = rows(reviewed(input, "application labels", Reviewed.digests.getValue(TABLE)))

        internal fun parse(registry: Registry, text: String): AppLabels = of(registry, rows(text))

        /** The label by model and stock, null for a pair that declares none. */
        internal fun rows(text: String): Map<Pair<String, String>, String?> {
            require(text.startsWith("$HEADER\n") && text.endsWith('\n')) { "malformed label table" }
            val declared = linkedMapOf<Pair<String, String>, String?>()
            for ((index, line) in text.dropLast(1).split('\n').withIndex().drop(1)) atRow(TABLE, index + 1) {
                val row = line.split('\t')
                require(row.size == 3 && (row[2] == UNDECLARED || concreteLabel.matches(row[2]))) { "unknown label attributes" }
                val pair = row[0] to row[1]
                require(pair !in declared) { "repeated label pair" }
                declared[pair] = row[2].takeUnless { it == UNDECLARED }
            }
            return declared
        }

        /** Every pair that is not held needs its own row, even when it declares no label. */
        internal fun of(registry: Registry, declared: Map<Pair<String, String>, String?>): AppLabels {
            val planned = registry.planned().map { it.profile.id to it.stock }
            require(declared.keys == planned.toSet()) { "label pairs differ from the registry" }
            return AppLabels(declared)
        }
    }
}
