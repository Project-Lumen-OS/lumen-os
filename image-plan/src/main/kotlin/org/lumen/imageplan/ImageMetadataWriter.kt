// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

/** Serialization of the verified final names only. This does not inspect a staging tree or policy. */
internal object ImageMetadataWriter {
    data class Binding(val layoutId: String, val baseArtifactSha256: String, val partition: String)

    enum class Kind { DIRECTORY, REGULAR, SYMLINK, OTHER }

    /** '' denotes the partition root. Null capability evidence is not evidence of zero. */
    data class VerifiedNode(val relativePath: String, val kind: Kind, val verifiedCapabilityMask: ULong?)

    /**
     * Caller attests that the census, capability evidence and types refer to the same audited input.
     * [capabilities] are the reviewed rows for it. They allow a mask that the evidence has and never replace the evidence.
     */
    data class VerifiedInventory(
        val binding: Binding,
        val nodes: List<VerifiedNode>,
        val resolvedSelinuxTypes: Set<String>,
        val capabilities: FileCapabilities? = null,
    )

    data class Declaration(val relativePath: String, val attributes: ImageAttributes)
    data class Declarations(val binding: Binding, val entries: List<Declaration>)

    class Output internal constructor(val fsConfig: ByteArray, val fileContexts: ByteArray)

    enum class Issue {
        BINDING, PATH, ROOT, DUPLICATE_NODE, DUPLICATE_DECLARATION, CONFLICTING_DECLARATION,
        MISSING_DECLARATION, EXTRA_DECLARATION, UNSUPPORTED_KIND,
        MODE, UID, GID, LABEL, UNRESOLVED_TYPE, CAPABILITY_UNPROVEN, CAPABILITY_UNSUPPORTED,
        AUDIT_NODES, AUDIT_KIND, AUDIT_ATTRIBUTES, LINK_TARGETS,
        // About a reviewed row, not about a node.
        CAPABILITY_ROWS_EMPTY, CAPABILITY_ROW_DUPLICATE, CAPABILITY_ROW_MASK, CAPABILITY_ROW_ABSENT, CAPABILITY_ROW_KIND,
        CAPABILITY_ROW_UNUSED, CAPABILITY_ROW_DIFFERENT,
    }

    class Rejected(val issue: Issue) : IllegalArgumentException("image metadata: $issue")

    private val digest = Regex("[0-9a-f]{64}")
    private val partitionName = Regex("[a-z][a-z0-9_]*")
    private val mode = Regex("[0-7]{4}")
    private val context = Regex("[A-Za-z0-9_]+:[A-Za-z0-9_]+:([A-Za-z0-9_]+):[A-Za-z0-9_.,:-]+")
    private const val REGEX_META = "\\.^\$|?*+()[]{}"

    /** Refuses every symbolic link: nothing in this call proves where a link points. */
    fun render(inventory: VerifiedInventory, declarations: Declarations): Output = render(inventory, declarations, null)

    /** The explicit mode for a tree with symbolic links. Only PrepackTreeAudit issues [audited], after it
     * compared the target of every link, so it is the evidence of the targets. It has to describe the same
     * binding and the same nodes, kinds and attributes. It only confirms them: a value missing from the
     * inventory or the declarations is refused, never taken from the audit or from the target of a link.
     */
    fun renderAudited(inventory: VerifiedInventory, declarations: Declarations, audited: PrepackTreeAudit.Tree): Output {
        val proven = audited.binding.run { Binding(layoutId, baseArtifactSha256, partition) }
        demand(proven == inventory.binding, Issue.BINDING)
        return render(inventory, declarations, audited.entries.associate { it.path to it.node })
    }

    /**
     * For the archive process, which has the documents written from an audit but not the audit. [targets] names the
     * target of every symbolic link of the inventory and of nothing else. It is a claim: the caller compares it with
     * the links it packs, and the finished archive is compared with the audit again.
     */
    fun renderLinks(inventory: VerifiedInventory, declarations: Declarations, targets: Map<String, String>): Output {
        demand(targets.keys == inventory.nodes.filter { it.kind == Kind.SYMLINK }.map { it.relativePath }.toSet() &&
            targets.values.none { it.isEmpty() }, Issue.LINK_TARGETS)
        return render(inventory, declarations, null, targets.keys)
    }

    private fun render(
        inventory: VerifiedInventory, declarations: Declarations, audited: Map<String, PrepackTreeAudit.Node>?,
        links: Set<String> = emptySet(),
    ): Output {
        val binding = inventory.binding
        demand(declarations.binding == binding && partitionName.matches(binding.partition) &&
            digest.matches(binding.baseArtifactSha256) && digest.matches(binding.layoutId), Issue.BINDING)
        val nodes = mutableMapOf<String, VerifiedNode>()
        for (node in inventory.nodes) {
            demand(validKey(node.relativePath), Issue.PATH)
            demand(nodes.putIfAbsent(node.relativePath, node) == null, Issue.DUPLICATE_NODE)
        }
        demand(nodes[""]?.kind == Kind.DIRECTORY, Issue.ROOT)
        demand(audited == null || audited.keys == nodes.keys, Issue.AUDIT_NODES)
        val attrsByKey = mutableMapOf<String, ImageAttributes>()
        for ((key, attrs) in declarations.entries) {
            demand(validKey(key), Issue.PATH)
            val previous = attrsByKey.putIfAbsent(key, attrs)
            if (previous != null) reject(if (previous == attrs) Issue.DUPLICATE_DECLARATION else Issue.CONFLICTING_DECLARATION)
            demand(key in nodes, Issue.EXTRA_DECLARATION)
        }
        val reviewed = reviewed(inventory.capabilities, nodes)
        val fs = StringBuilder()
        val contexts = StringBuilder()
        for (key in nodes.keys.sorted()) {
            val node = nodes.getValue(key)
            val proof = audited?.getValue(key)
            val kindToken = when (node.kind) {
                Kind.DIRECTORY -> "-d"
                Kind.REGULAR -> "--"
                Kind.SYMLINK -> if (proof != null || key in links) "-l" else reject(Issue.UNSUPPORTED_KIND)
                Kind.OTHER -> reject(Issue.UNSUPPORTED_KIND)
            }
            demand(proof == null || kind(proof.payload) == node.kind, Issue.AUDIT_KIND)
            val mask = node.verifiedCapabilityMask ?: reject(Issue.CAPABILITY_UNPROVEN)
            // A nonzero mask is accepted only from the reviewed row of this very path.
            demand(mask == 0uL || reviewed[key] == mask, Issue.CAPABILITY_UNSUPPORTED)
            val attrs = attrsByKey[key] ?: reject(Issue.MISSING_DECLARATION)
            demand(mode.matches(attrs.mode), Issue.MODE)
            val uid = attrs.uid?.takeIf { it >= 0 } ?: reject(Issue.UID)
            val gid = attrs.gid?.takeIf { it >= 0 } ?: reject(Issue.GID)
            val label = attrs.label ?: reject(Issue.LABEL)
            val type = context.matchEntire(label)?.groupValues?.get(1) ?: reject(Issue.LABEL)
            demand(type in inventory.resolvedSelinuxTypes, Issue.UNRESOLVED_TYPE)
            demand(proof == null || attrs == proof.attributes, Issue.AUDIT_ATTRIBUTES)

            val path = if (key.isEmpty()) binding.partition else "${binding.partition}/$key"
            fs.append(path).append(' ').append(uid).append(' ').append(gid).append(' ')
                .append(attrs.mode).append(" capabilities=0x").append(mask.toString(16)).append('\n')
            // libselinux anchors the start. Use PCRE's strict end, not a trailing '$'.
            contexts.append('/').append(literalRegex(path)).append("\\z ").append(kindToken)
                .append(' ').append(label).append('\n')
        }
        return Output(fs.toString().encodeToByteArray(), contexts.toString().encodeToByteArray())
    }

    /** Every row has to be used by the file that it names, so none is left to allow something later. */
    private fun reviewed(capabilities: FileCapabilities?, nodes: Map<String, VerifiedNode>): Map<String, ULong> {
        val masks = mutableMapOf<String, ULong>()
        for ((path, permitted) in capabilities?.rows ?: return masks) {
            demand(masks.put(path, permitted) == null, Issue.CAPABILITY_ROW_DUPLICATE)
            demand(FileCapability.known(permitted), Issue.CAPABILITY_ROW_MASK)
            val node = nodes[path] ?: reject(Issue.CAPABILITY_ROW_ABSENT)
            demand(node.kind == Kind.REGULAR, Issue.CAPABILITY_ROW_KIND)
            val found = node.verifiedCapabilityMask ?: reject(Issue.CAPABILITY_UNPROVEN)
            demand(found != 0uL, Issue.CAPABILITY_ROW_UNUSED)
            demand(found == permitted, Issue.CAPABILITY_ROW_DIFFERENT)
        }
        // No row at all is spelled as no rows, not as an empty list.
        demand(masks.isNotEmpty(), Issue.CAPABILITY_ROWS_EMPTY)
        return masks
    }

    private fun kind(payload: PrepackTreeAudit.Payload): Kind = when (payload) {
        PrepackTreeAudit.Payload.Directory -> Kind.DIRECTORY
        is PrepackTreeAudit.Payload.Regular -> Kind.REGULAR
        is PrepackTreeAudit.Payload.Symlink -> Kind.SYMLINK
    }

    // Conservative common subset of the two text formats; never normalize or repair a key.
    private fun validKey(key: String) = key.isEmpty() ||
        (key.all { it in '!'..'~' && it != '#' && it != '\\' } &&
            key.split('/').none { it.isEmpty() || it == "." || it == ".." })

    private fun literalRegex(value: String) = buildString {
        for (char in value) {
            if (char in REGEX_META) append('\\')
            append(char)
        }
    }

    private fun demand(ok: Boolean, issue: Issue) {
        if (!ok) reject(issue)
    }

    private fun reject(issue: Issue): Nothing = throw Rejected(issue)
}
