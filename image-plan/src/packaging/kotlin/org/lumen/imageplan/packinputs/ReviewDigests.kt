// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Edit
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.Node
import org.lumen.imageplan.Payload
import org.lumen.imageplan.SYSTEM
import org.lumen.imageplan.digest
import org.lumen.imageplan.systemlayer.LayerGround

/** The digests in reviews.tsv about one model. Each of them also covers the layout of the model and the base that it is about. */
internal class ReviewDigests(private val layout: AppLayout, private val base: LayerGround) {
    fun inventory(nodes: Map<String, Node>): String = commit("inventory") { for ((path, node) in nodes.toSortedMap()) { text(path); node(node) } }
    fun delta(edits: List<Edit>): String = commit("delta") { for ((path, before, after) in edits.sortedBy { it.path }) { text(path); node(before); node(after) } }
    fun policy(nodes: Map<String, Node>): String = commit("policy") { for ((path, node) in nodes.toSortedMap()) { text(path); attributes(node.attributes) } }

    /** Null if no file has one. */
    fun capabilities(masks: Map<String, ULong>): String? = if (masks.isEmpty()) null else Fields("treebind-v1", "capabilities", SYSTEM, layout.identity, base.image).run {
        for ((path, permitted) in masks.toSortedMap()) { text(path); text("0x" + permitted.toString(16)) }
        sha256()
    }

    private fun commit(kind: String, rows: Fields.() -> Unit) = Fields("treebind-v2", kind, layout.profile.id, base.source, SYSTEM, layout.identity, base.image).apply(rows).sha256()

    /** Each value with its length in front, so no path, link target or label can look like the one beside it. */
    private class Fields(vararg head: String) {
        private val out = StringBuilder()
        init { head.forEach(::text) }

        fun text(value: String?) { if (value == null) out.append("-,") else out.append(value.length).append(':').append(value).append(',') }
        fun attributes(of: ImageAttributes) { text(of.mode); text("${of.uid}"); text("${of.gid}"); text(of.label) }

        fun node(node: Node?) {
            when (val payload = node?.payload) {
                null -> return text(null)
                Payload.Directory -> text("directory")
                is Payload.Regular -> { text("regular"); text("${payload.length}"); text(payload.sha256) }
                is Payload.Symlink -> { text("symlink"); text(payload.target) }
            }
            attributes(node.attributes)
        }

        fun sha256() = digest(out.toString())
    }
}
