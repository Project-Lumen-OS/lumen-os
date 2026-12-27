// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packimage

import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.util.SortedMap
import org.lumen.imageplan.FileCapability
import org.lumen.imageplan.Node
import org.lumen.imageplan.Payload
import org.lumen.imageplan.createPrivateDirectory
import org.lumen.imageplan.createPrivateFile

/**
 * What an ext4 image is made of. `mke2fs -d` takes kinds, names, contents, link targets and times from the directory [TREE]. Owner, mode, label and capability of every node come from [COMMANDS] for debugfs,
 * and nothing is left to what this computer says about a file. A label or a capability is a file of its own beside the commands, which name it by its place below [VALUES].
 */
internal object Ext4Stage {
    const val TREE = "tree"
    const val VALUES = "values"
    const val COMMANDS = "commands"
    /** mke2fs always makes this directory, and puts nothing into it. */
    private const val LOST = "lost+found"

    fun write(nodes: SortedMap<String, Node>, capabilities: Map<String, ULong>, epoch: Long, directory: Path, content: (String, OutputStream) -> Unit) {
        require(nodes[LOST]?.payload == Payload.Directory && nodes.keys.none { it.startsWith("$LOST/") }) { "BLOCKED: an ext4 image has an empty $LOST" }
        // debugfs reads its commands word by word. A name of this form needs no quotes, and nobody has to know how it reads them.
        nodes.keys.firstOrNull { path -> path.any { it in "\"'`<>" || it !in '!'..'~' } }?.let { throw IllegalArgumentException("BLOCKED: debugfs cannot be told about $it") }
        tree(nodes, epoch, directory.resolve(TREE), content)
        commands(nodes, capabilities, createPrivateDirectory(directory.resolve(VALUES)))
    }

    private fun tree(nodes: SortedMap<String, Node>, epoch: Long, root: Path, content: (String, OutputStream) -> Unit) {
        for ((path, node) in nodes) root.resolve(path).let { target ->
            when (val payload = node.payload) {
                Payload.Directory -> createPrivateDirectory(target)
                is Payload.Regular -> createPrivateFile(target).use { content(path, it) }
                is Payload.Symlink -> {
                    Files.createSymbolicLink(target, Path.of(payload.target))
                    require("${Files.readSymbolicLink(target)}" == payload.target) { "BLOCKED: the target of the link $path cannot be written unchanged" }
                }
            }
        }
        // Afterwards, because every node changes the time of its directory.
        for ((path, node) in nodes) if (node.payload !is Payload.Symlink) Files.setLastModifiedTime(root.resolve(path), FileTime.fromMillis(epoch * 1000))
    }

    private fun commands(nodes: SortedMap<String, Node>, capabilities: Map<String, ULong>, directory: Path) {
        val files = mutableMapOf<Any, String>()
        fun file(value: Any, kind: String, bytes: () -> ByteArray) = files.getOrPut(value) { "$VALUES/$kind-${files.size}".also { name -> Files.write(directory.resolveSibling(name), bytes()) } }
        Files.write(directory.resolve(COMMANDS), nodes.flatMap { (path, node) ->
            val type = when (node.payload) { Payload.Directory -> "04"; is Payload.Regular -> "010"; is Payload.Symlink -> "012" }
            val (mode, uid, gid, label) = node.attributes
            listOfNotNull(
                "set_inode_field /$path mode $type$mode",
                "set_inode_field /$path uid $uid",
                "set_inode_field /$path gid $gid",
                // A label is stored with its final zero byte, as the Android build stores it.
                "ea_set -f ${file(label!!, "label") { label.encodeToByteArray() + 0 }} /$path security.selinux",
                capabilities[path]?.let { mask -> "ea_set -f ${file(mask, "capability") { FileCapability.encode(mask) }} /$path security.capability" },
            )
        })
    }
}
