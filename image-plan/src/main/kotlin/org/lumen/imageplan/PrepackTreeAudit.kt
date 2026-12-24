// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.io.IOException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.Collections
import java.util.HexFormat

/** Comparison only. The caller verifies provenance and completeness, and prevents stage/policy
 * changes (including changing ancestors or mounting subtrees) from audit through packaging.
 * These are in-memory boundaries, not parsers, file schemas or permission to package.
 */
internal object PrepackTreeAudit {
    data class Binding(val layoutId: String, val baseArtifactSha256: String, val partition: String)

    sealed interface Payload {
        data object Directory : Payload
        data class Regular(val length: Long, val sha256: String) : Payload
        data class Symlink(val target: String) : Payload
    }

    // ImageAttributes is the target contract from AppLayout, not the staging inode metadata.
    data class Node(val payload: Payload, val attributes: ImageAttributes)
    data class Entry(val path: String, val node: Node)
    data class BaseInventory(val binding: Binding, val entries: List<Entry>)
    data class Edit(val path: String, val before: Node?, val after: Node?)
    data class ApprovedDelta(val binding: Binding, val edits: List<Edit>)
    data class AttributeEntry(val path: String, val attributes: ImageAttributes)
    data class EffectivePolicy(val binding: Binding, val entries: List<AttributeEntry>)
    data class Checked(val nodes: Int, val regularFiles: Int, val symlinks: Int) {
        /** The tree behind these counts, issued only by [verify]: a copy or a hand-made value has none.
         * It is not part of equality, because equal counts do not mean equal trees.
         */
        var tree: Tree? = null
            private set

        constructor(tree: Tree) : this(tree.entries.size, tree.entries.count { it.node.payload is Payload.Regular },
            tree.entries.count { it.node.payload is Payload.Symlink }) { this.tree = tree }
    }

    /** The complete final tree of one passed audit, unmodifiable. */
    sealed interface Tree {
        val binding: Binding
        val entries: List<Entry>
    }

    private class Audited(override val binding: Binding, override val entries: List<Entry>) : Tree

    enum class Issue {
        NO_BASE, NO_DELTA, NO_POLICY, BINDING, INVENTORY, DELTA, POLICY_ENTRY,
        POLICY_EXTRA, POLICY_MISSING, POLICY_DIFFERENT,
        ROOT, EXTRA, MISSING, KIND, HARD_LINK, LINK_TARGET, LENGTH, DIGEST, IO,
    }

    // Paths can be sensitive; leave them out of the default text/log, including unexpected paths.
    class Mismatch(val issue: Issue, val relativePath: String? = null) : IllegalStateException("prepack tree: $issue")

    private val sha = Regex("[0-9a-f]{64}")
    private val mode = Regex("[0-7]{4}")
    private val contextShape = Regex("[A-Za-z0-9_]+:[A-Za-z0-9_]+:[A-Za-z0-9_]+:[A-Za-z0-9_.,:-]+")

    private fun demand(ok: Boolean, issue: Issue, path: String? = null) {
        if (!ok) throw Mismatch(issue, path)
    }

    private fun text(value: String): Boolean = value.isNotEmpty() &&
        value.none { Character.isISOControl(it) || it == '\uFFFD' } && Charsets.UTF_8.newEncoder().canEncode(value)

    private fun pathKey(value: String): Boolean = value.isEmpty() ||
        (text(value) && value.split('/').none { it.isEmpty() || it == "." || it == ".." })

    private fun full(a: ImageAttributes): Boolean = mode.matches(a.mode) &&
        (a.uid?.let { it >= 0 } == true) && (a.gid?.let { it >= 0 } == true) &&
        (a.label?.let(contextShape::matches) == true)

    private fun valid(node: Node, issue: Issue, path: String) {
        demand(full(node.attributes), issue, path)
        demand(when (val p = node.payload) {
            Payload.Directory -> true
            is Payload.Regular -> p.length >= 0 && sha.matches(p.sha256)
            is Payload.Symlink -> text(p.target)
        }, issue, path)
    }

    // The empty key denotes the partition root; directories, including empty ones, are explicit.
    private fun shape(nodes: Map<String, Node>, issue: Issue) {
        demand(nodes.size > 1 && nodes[""]?.payload == Payload.Directory, issue, "")
        for (path in nodes.keys) if (path.isNotEmpty()) {
            demand(nodes[path.substringBeforeLast('/', "")]?.payload == Payload.Directory, issue, path)
        }
    }

    fun verify(
        root: Path, binding: Binding, base: BaseInventory?, delta: ApprovedDelta?, policy: EffectivePolicy?,
    ): Checked {
        if (base == null) throw Mismatch(Issue.NO_BASE)
        if (delta == null) throw Mismatch(Issue.NO_DELTA)
        if (policy == null) throw Mismatch(Issue.NO_POLICY)
        demand(sha.matches(binding.layoutId) && sha.matches(binding.baseArtifactSha256) &&
            binding.partition.isNotEmpty() && '/' !in binding.partition && pathKey(binding.partition) &&
            base.binding == binding && delta.binding == binding && policy.binding == binding, Issue.BINDING)

        val expected = linkedMapOf<String, Node>()
        for ((path, node) in base.entries) {
            demand(pathKey(path) && path !in expected, Issue.INVENTORY)
            valid(node, Issue.INVENTORY, path)
            expected[path] = node
        }
        shape(expected, Issue.INVENTORY)
        val edited = mutableSetOf<String>()
        for ((path, before, after) in delta.edits) {
            demand(pathKey(path) && edited.add(path), Issue.DELTA)
            demand(before != after && expected[path] == before, Issue.DELTA, path)
            if (after == null) expected.remove(path) else {
                valid(after, Issue.DELTA, path)
                expected[path] = after
            }
        }
        shape(expected, Issue.DELTA)

        // This is the packer's resolved policy for exactly these keys. Do not copy it into
        // expected, use it to complete the reference, or stat/chown the host to compare it.
        val coverage = mutableSetOf<String>()
        for ((path, attrs) in policy.entries) {
            demand(pathKey(path) && coverage.add(path) && full(attrs), Issue.POLICY_ENTRY)
            val node = expected[path] ?: throw Mismatch(Issue.POLICY_EXTRA, path)
            demand(attrs == node.attributes, Issue.POLICY_DIFFERENT, path)
        }
        expected.keys.firstOrNull { it !in coverage }?.let { throw Mismatch(Issue.POLICY_MISSING, it) }

        try {
            compareStage(root, expected)
        } catch (_: IOException) {
            throw Mismatch(Issue.IO)
        } catch (_: SecurityException) {
            throw Mismatch(Issue.IO)
        } catch (_: UnsupportedOperationException) {
            throw Mismatch(Issue.IO)
        }
        return Checked(Audited(binding, Collections.unmodifiableList(expected.map { (path, node) -> Entry(path, node) })))
    }

    private fun compareStage(root: Path, expected: Map<String, Node>) {
        demand(root.fileSystem == FileSystems.getDefault() && root.isAbsolute && root.parent != null &&
            root.normalize() == root && Files.isDirectory(root, NOFOLLOW_LINKS) && root.toRealPath() == root, Issue.ROOT)
        val left = expected.toMutableMap()
        val files = mutableListOf<Pair<Path, Payload.Regular>>()
        val directories = ArrayDeque<Path>()
        fun observe(path: Path) {
            val relative = root.relativize(path).toString()
            val payload = left.remove(relative)?.payload ?: throw Mismatch(Issue.EXTRA)
            val attr = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            when (payload) {
                Payload.Directory -> demand(attr.isDirectory, Issue.KIND, relative)
                is Payload.Regular -> demand(attr.isRegularFile, Issue.KIND, relative)
                is Payload.Symlink -> demand(attr.isSymbolicLink, Issue.KIND, relative)
            }
            if (payload != Payload.Directory) {
                demand(Files.getAttribute(path, "unix:nlink", NOFOLLOW_LINKS) == 1, Issue.HARD_LINK, relative)
            }
            when (payload) {
                Payload.Directory -> directories.addLast(path)
                is Payload.Regular -> {
                    demand(attr.size() == payload.length, Issue.LENGTH, relative)
                    files.add(path to payload)
                }
                is Payload.Symlink -> demand(Files.readSymbolicLink(path).toString() == payload.target,
                    Issue.LINK_TARGET, relative)
            }
        }
        observe(root)
        while (directories.isNotEmpty()) {
            Files.newDirectoryStream(directories.removeLast()).use { entries ->
                for (path in entries) observe(path)
            }
        }
        if (left.isNotEmpty()) throw Mismatch(Issue.MISSING, left.keys.first())

        val buffer = ByteArray(65536)
        val hash = MessageDigest.getInstance("SHA-256")
        for ((file, want) in files) {
            val relative = root.relativize(file).toString()
            Files.newInputStream(file, NOFOLLOW_LINKS).use { input ->
                var remaining = want.length
                while (remaining > 0) {
                    val n = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                    demand(n > 0, Issue.LENGTH, relative)
                    hash.update(buffer, 0, n)
                    remaining -= n.toLong()
                }
                demand(input.read() == -1, Issue.LENGTH, relative)
            }
            demand(HexFormat.of().formatHex(hash.digest()) == want.sha256, Issue.DIGEST, relative)
        }
    }
}
