// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.Channels
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermissions
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.HexFormat

// Host staging, not the declared Android modes. The mode is part of the mkdir or open call that creates the node,
// so a wider inherited umask never exposes it. An existing node is refused, not reused or repaired.
private fun ownerOnly(mode: String) = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(mode))

internal fun createPrivateDirectory(path: Path): Path = Files.createDirectory(path, ownerOnly("rwx------"))

internal fun createPrivateFile(path: Path): OutputStream = Channels.newOutputStream(
    Files.newByteChannel(path, setOf(CREATE_NEW, WRITE, NOFOLLOW_LINKS), ownerOnly("rw-------"))
)

// A producer must supply the target binding and content commitment. This layer checks
// that contract; it does not discover files or infer native compatibility from names.
internal data class Content(
    val app: String, val layoutId: String, val size: Long, val sha256: String,
    val native: Set<String>?, val open: () -> InputStream
)

internal class AppTree(val layout: AppLayout, inputs: List<Content>, epochSeconds: Long) {
    private val byName = inputs.associateBy { it.app }
    private val time = FileTime.from(Instant.ofEpochSecond(epochSeconds))
    private val files = layout.entries.associateBy { it.path }
    private val dirs = linkedSetOf("")
    val identity: String

    init {
        require(epochSeconds >= 0 && inputs.map { it.app } == layout.required && byName.size == inputs.size) {
            "incomplete or unordered app inputs"
        }
        identity = digest(buildString {
            appendLine("${layout.identity}\t$epochSeconds")
            for (input in inputs) {
                require(input.layoutId == layout.identity) { "foreign app input" }
                require(input.size > 0 && input.sha256.matches(Regex("[0-9a-f]{64}"))) { "missing content commitment" }
                require(input.native == null || input.native.all { abi -> Target.entries.any { it.primary == abi } }) {
                    "unknown native ABI"
                }
                layout.target.requireApplication(input.native)
                appendLine(listOf(input.app, input.size, input.sha256,
                    input.native?.sorted()?.joinToString(",") ?: "managed").joinToString("\t"))
            }
        })
        for (path in files.keys) {
            var parent = ""
            for (part in path.split('/').dropLast(1)) {
                parent = if (parent.isEmpty()) part else "$parent/$part"
                dirs.add(parent)
            }
        }
        require(files.isNotEmpty() && files.size == inputs.size && dirs.none { it in files }) { "tree conflict" }
    }

    private fun attributes(path: Path, directory: Boolean) {
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(if (directory) "rwxr-xr-x" else "rw-r--r--"))
        Files.setLastModifiedTime(path, time)
    }

    private fun checkAttributes(path: Path, directory: Boolean) {
        val mode = Files.getAttribute(path, "unix:mode", NOFOLLOW_LINKS) as Int
        val wanted = if (directory) 0x1ed else 0x1a4 // 0755 or 0644, no special bits
        require((mode and 0xfff) == wanted && Files.getLastModifiedTime(path, NOFOLLOW_LINKS) == time) {
            "tree metadata mismatch"
        }
    }

    /** Use a fresh direct child of an existing private staging directory. Never merge or clean. */
    fun prepare(root: Path) {
        require(root.isAbsolute && root.parent != null && root.normalize() == root &&
            root.parent.toRealPath() == root.parent && Files.notExists(root, NOFOLLOW_LINKS)) { "unsafe or occupied output" }
        // Owner-only until every byte is checked. attributes() then assigns the declared tree modes, as before.
        for (dir in dirs) createPrivateDirectory(root.resolve(dir))
        for ((path, entry) in files) {
            val source = byName.getValue(entry.app)
            val file = root.resolve(path)
            val hash = MessageDigest.getInstance("SHA-256")
            DigestInputStream(source.open(), hash).use { input ->
                createPrivateFile(file).use { out ->
                    val buffer = ByteArray(65536)
                    var left = source.size
                    while (left > 0) {
                        val n = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                        require(n > 0) { "short producer output" }
                        out.write(buffer, 0, n)
                        left -= n
                    }
                    require(input.read() == -1) { "long producer output" }
                }
            }
            require(HexFormat.of().formatHex(hash.digest()) == source.sha256) { "producer digest mismatch" }
            attributes(file, false)
        }
        for (dir in dirs) attributes(root.resolve(dir), true)
        verify(root)
    }

    /** Check the complete set before opening file data. Do not follow links or read extras. */
    fun verify(root: Path) {
        require(root.isAbsolute && root.normalize() == root && Files.isDirectory(root, NOFOLLOW_LINKS) &&
            root.toRealPath() == root) { "unsafe tree root" }
        val seen = mutableSetOf<String>()
        Files.walk(root).use { paths ->
            paths.forEach { path ->
                val relative = root.relativize(path).toString()
                require(seen.add(relative)) { "duplicate tree entry" }
                when (relative) {
                    in dirs -> require(Files.isDirectory(path, NOFOLLOW_LINKS)) { "invalid tree directory" }
                    in files -> require(Files.isRegularFile(path, NOFOLLOW_LINKS) &&
                        Files.getAttribute(path, "unix:nlink", NOFOLLOW_LINKS) == 1) { "invalid tree file" }
                    else -> throw IllegalArgumentException("unexpected tree entry")
                }
            }
        }
        require(seen == dirs + files.keys) { "incomplete tree" }
        for (dir in dirs) checkAttributes(root.resolve(dir), true)
        for ((path, entry) in files) {
            val file = root.resolve(path)
            val input = byName.getValue(entry.app)
            checkAttributes(file, false)
            require(Files.size(file) == input.size) { "tree length mismatch" }
            val hash = MessageDigest.getInstance("SHA-256")
            DigestInputStream(Files.newInputStream(file, NOFOLLOW_LINKS), hash).use { it.transferTo(java.io.OutputStream.nullOutputStream()) }
            require(HexFormat.of().formatHex(hash.digest()) == input.sha256) { "tree digest mismatch" }
        }
    }
}
