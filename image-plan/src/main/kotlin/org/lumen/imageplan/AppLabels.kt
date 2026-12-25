// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

// The two kinds of application rows that a declaration completes. Every other row is refused, and so is a layout with both kinds.
// The first one leaves its label open.
private val openRow = ImageAttributes("0644", 0, 0, "{LABEL}")
// The second one is of a recipe that leaves owner and label to its packer. That packer gives 0:0 to every app, so the declared label stands for both.
private val packerRow = ImageAttributes("0644", null, null, null)

/**
 * The label of the applications of a pair, null if nobody declares one. A label belongs only to [AppLayout] rows that carry
 * the literal {LABEL}, or no owner and no label at all. The Home policy file, directories and capabilities are not declared here.
 */
internal class AppLabels(private val label: (Declaration) -> String?) {

    /** Exact path to label for every application of [layout]. Refuses the whole layout rather than part of it. */
    fun bind(layout: AppLayout): Map<String, String> {
        val declared = label(layout.declaration)
        val rows = layout.entries.map { it.attributes }
        require(rows.all { it == openRow } || declared != null && rows.all { it == packerRow }) { "application row without owner or open label" }
        requireNotNull(declared) { "no application label declared" }
        return layout.entries.associate { it.path to declared }
    }

    /** Exact path to what a declared app has to be: mode, owner and the label of its pair. */
    fun attributes(layout: AppLayout): Map<String, ImageAttributes> = bind(layout).mapValues { openRow.copy(label = it.value) }

    companion object {
        /** What every app of every published image has. */
        const val SYSTEM_FILE = "u:object_r:system_file:s0"
        /** The declaration of every build. */
        val every = AppLabels { SYSTEM_FILE }
    }
}
