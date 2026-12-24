// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.published

import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.ZipException
import java.util.zip.ZipFile
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.createPrivateDirectory
import org.lumen.imageplan.packinputs.PackStage
import org.lumen.imageplan.packread.PackReadCompare.Capability
import org.lumen.imageplan.published.PublishedList.Companion.NONE
import org.lumen.imageplan.published.PublishedList.Companion.ROOT
import org.lumen.imageplan.systemlayer.LayerEditRefused
import org.lumen.imageplan.systemlayer.LayerManifest
import org.lumen.tracks.ext4reader.BaseTree
import org.lumen.tracks.ext4reader.Ext4Reader
import org.lumen.tracks.ext4reader.Ext4Type
import org.lumen.tracks.largeio.LargeFile
import org.lumen.tracks.paxreader.BLOCK
import org.lumen.tracks.paxreader.PaxReaderCapability
import org.lumen.tracks.paxreader.PaxReaderFile
import org.lumen.tracks.paxreader.PaxReaderProfile
import org.lumen.tracks.paxreader.PaxReaderType
import org.lumen.tracks.paxreader.readPaxReaderImage

/** Makes the list of an image from the image itself, and in the same form that of a delivery which is no image yet. */
internal object PublishedRead {
    private const val SUPERBLOCK = 1024L
    private const val EROFS = 0xE0F5E1E2L
    /** Where the superblock of EROFS has its number of blocks. */
    private const val BLOCKS = SUPERBLOCK + 0x24
    private val archives = setOf("apk", "apex", "capex", "jar", "zip")
    private val propertyFiles = setOf("build.prop", "default.prop", "prop.default")
    /** Entries with a private value. Neither the value nor its digest or length goes anywhere. */
    private val closed = setOf("assets/tmdb_key")

    fun isPackage(path: String) = path.substringAfterLast('/').substringAfterLast('.', "") in archives
    fun isProperties(path: String) = path.substringAfterLast('/') in propertyFiles

    /**
     * The list of a published [image], EROFS with LZ4 or ext4. What lies behind the file system is not read, such as the tail with a check that an image for Lumen Live has.
     * [scratch] is an existing directory for the packages of the image, and nothing is left there.
     */
    fun image(image: Path, scratch: Path): PublishedList = LargeFile.open(image).use { file ->
        val whole = file.sha256() to file.size
        val kept = mutableMapOf<String, Path>()
        /** A new file for the content of [path], null if no list says more about it than its digest. */
        fun keep(path: String): OutputStream? = if (!isPackage(path) && !isProperties(path)) null
            else Files.newOutputStream(scratch.resolve("${kept.size}").also { kept[path] = it }, CREATE_NEW).buffered()
        try {
            val nodes = if (number(file, SUPERBLOCK) == EROFS) erofs(file, ::keep) else ext4(file, whole.first, ::keep)
            file.requireUnchanged()
            list(nodes, whole) { kept.getValue(it) }
        } finally {
            kept.values.forEach(Files::deleteIfExists)
        }
    }

    /** What the archive [file] holds, null if it is none. */
    fun archive(file: Path): PublishedPackage? {
        val entries = try {
            ZipFile(file.toFile()).use { zip ->
                zip.entries().toList().filterNot { it.isDirectory }.associate { entry -> entry.name to if (entry.name in closed) null else zip.getInputStream(entry).use(::measured) }
            }
        } catch (_: ZipException) {
            return null
        }
        return PublishedPackage(entries, try { LayerManifest.identity(file) } catch (_: LayerEditRefused) { null })
    }

    private fun list(nodes: Map<String, PublishedNode>, image: Pair<String, Long>?, file: (String) -> Path): PublishedList {
        val files = nodes.filterValues { it.kind == PublishedNode.FILE }.keys
        val packages = files.filter(::isPackage).mapNotNull { path -> archive(file(path))?.let { path to it } }.toMap()
        return PublishedList(nodes, packages, files.filter(::isProperties).associateWith { lines(file(it)) }, image)
    }

    private fun lines(file: Path) = Files.readAllBytes(file).decodeToString().lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

    private fun measured(input: InputStream): Pair<Long, String> {
        val sha = MessageDigest.getInstance("SHA-256")
        val size = DigestInputStream(input, sha).transferTo(OutputStream.nullOutputStream())
        return size to HexFormat.of().formatHex(sha.digest())
    }

    private fun mask(permitted: ULong?) = "0x" + (permitted ?: 0uL).toString(16)
    private fun number(file: LargeFile, at: Long) = ByteBuffer.wrap(file.bytes(at, 4)).order(ByteOrder.LITTLE_ENDIAN).getInt().toLong() and 0xffffffffL

    private fun erofs(file: LargeFile, keep: (String) -> OutputStream?): Map<String, PublishedNode> {
        val end = minOf(number(file, BLOCKS) * BLOCK, file.size)
        return readPaxReaderImage(file, PaxReaderProfile.LZ4_PUBLISHED, end) { keep(it.removePrefix("/")) }.entries.associate { entry ->
            val kind = when (entry.type) {
                PaxReaderType.DIRECTORY -> PublishedNode.DIRECTORY
                PaxReaderType.FILE -> PublishedNode.FILE
                PaxReaderType.SYMLINK -> PublishedNode.LINK
            }
            entry.path.removePrefix("/").ifEmpty { ROOT } to PublishedNode(kind, listOf(entry.mode.toString(8).padStart(4, '0'), "${entry.uid}", "${entry.gid}", entry.label, mask(entry.capability?.permitted)),
                entry.size.takeIf { kind == PublishedNode.FILE }, entry.sha256, entry.link?.text)
        }
    }

    private fun ext4(file: LargeFile, sha256: String, keep: (String) -> OutputStream?): Map<String, PublishedNode> {
        val reader = Ext4Reader(PaxReaderFile(file))
        val volume = reader.read()
        for ((path, inode) in volume.names) if (inode.type == Ext4Type.REGULAR) keep(path)?.use { out -> reader.stream(inode) { bytes, count -> out.write(bytes, 0, count) } }
        return BaseTree.census(reader, volume, sha256, file.size).entries().zip(volume.names).associate { (entry, name) ->
            val own = entry.node.attributes
            val capability = (name.inode.capability as? Capability.Raw)?.let { PaxReaderCapability.read(name.path, HexFormat.of().parseHex(it.hex)).permitted }
            val (kind, size, content) = when (val payload = entry.node.payload) {
                is Payload.Regular -> Triple(PublishedNode.FILE, payload.length, payload.sha256)
                is Payload.Symlink -> Triple(PublishedNode.LINK, null, null)
                Payload.Directory -> Triple(PublishedNode.DIRECTORY, null, null)
            }
            name.path.ifEmpty { ROOT } to PublishedNode(kind, listOf(own.mode, "${own.uid ?: NONE}", "${own.gid ?: NONE}", own.label ?: NONE, mask(capability)), size, content, name.inode.target)
        }
    }
}

/** Writes the list of one published image. Arguments: the image, a new directory for the packages in it, and the list, a new file. */
fun main(args: Array<String>) {
    require(args.size == 3) { "BLOCKED: image, a new directory and a new list required" }
    val scratch = createPrivateDirectory(Path.of(args[1]))
    val list = try { PublishedRead.image(Path.of(args[0]), scratch) } finally { PackStage.discard(scratch) }
    for ((path, node) in list.nodes) if (node.kind == PublishedNode.FILE && PublishedRead.isPackage(path) && path !in list.packages) println("PUBLISHED LIST no archive: $path")
    Files.writeString(Path.of(args[2]), list.text(), CREATE_NEW)
    println("PUBLISHED LIST nodes=${list.nodes.size} packages=${list.packages.size} entries=${list.packages.values.sumOf { it.entries.size }} properties=${list.properties.values.sumOf { it.size }} image=${list.image?.first}")
}
