// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.treebind

import org.lumen.imageplan.FileCapabilities
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.PrepackTreeAudit.ApprovedDelta
import org.lumen.imageplan.PrepackTreeAudit.BaseInventory
import org.lumen.imageplan.PrepackTreeAudit.EffectivePolicy
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.digest

/** Commitment to a whole description, including who it was made for. The order of rows is not
 * significant: paths are unique in every valid description and the audit rejects duplicates.
 */
internal object TreeBindDigest {
    fun inventory(from: TreeBindDeclared<BaseInventory>): String = commit("inventory", from) {
        for ((path, node) in from.body.entries.sortedBy { it.path }) { text(path); node(node) }
    }

    fun delta(from: TreeBindDeclared<ApprovedDelta>): String = commit("delta", from) {
        for ((path, before, after) in from.body.edits.sortedBy { it.path }) { text(path); node(before); node(after) }
    }

    fun policy(from: TreeBindDeclared<EffectivePolicy>): String = commit("policy", from) {
        for ((path, attributes) in from.body.entries.sortedBy { it.path }) { text(path); attributes(attributes) }
    }

    /**
     * The reviewed capabilities of the final tree of [binding]. No source is named, because whoever holds the finished
     * documents repeats this value from them: packaging-tasks does so in PackWirePlan. The layout belongs to one pair.
     */
    fun capabilities(binding: ImageMetadataWriter.Binding, from: FileCapabilities): String {
        val fields = Fields()
        for (field in listOf("treebind-v1", "capabilities", binding.partition, binding.layoutId, binding.baseArtifactSha256)) fields.text(field)
        for ((path, permitted) in from.rows.sortedBy { it.relativePath }) { fields.text(path); fields.text("0x" + permitted.toString(16)) }
        return digest(fields.bytes())
    }

    private fun commit(kind: String, from: TreeBindDeclared<*>, rows: Fields.() -> Unit): String {
        val key = from.key
        val fields = Fields()
        for (field in listOf("treebind-v1", kind, key.model, key.stock, key.sourceId, key.binding.partition,
            key.binding.layoutId, key.binding.baseArtifactSha256)) fields.text(field)
        fields.rows()
        return digest(fields.bytes())
    }

    // Length-prefixed, so no path, link target or label can imitate a neighbouring field.
    private class Fields {
        private val out = StringBuilder()
        fun bytes(): ByteArray = out.toString().encodeToByteArray(throwOnInvalidSequence = true)

        fun text(value: String?) {
            if (value == null) out.append("-,") else out.append(value.length).append(":").append(value).append(",")
        }

        fun attributes(a: ImageAttributes) {
            text(a.mode); text(a.uid?.toString()); text(a.gid?.toString()); text(a.label)
        }

        fun node(node: Node?) {
            when (val p = node?.payload) {
                null -> return text(null)
                Payload.Directory -> text("directory")
                is Payload.Regular -> { text("regular"); text(p.length.toString()); text(p.sha256) }
                is Payload.Symlink -> { text("symlink"); text(p.target) }
            }
            attributes(node.attributes)
        }
    }
}
