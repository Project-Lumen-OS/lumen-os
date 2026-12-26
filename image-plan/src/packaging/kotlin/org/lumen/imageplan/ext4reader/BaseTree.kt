// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.ext4reader

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.util.HexFormat
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.ext4reader.Ext4Reason.*
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.largeio.LargeFileRange
import org.lumen.imageplan.paxreader.PaxReaderFile
import org.lumen.imageplan.paxreader.PaxReaderSource

/**
 * Reads one ext4 image into a new private directory with [TREE_NAME] and [CENSUS_NAME]. Owners, modes, labels and capabilities
 * are only in the census. The tree has neutral modes of the host: 0755 for directories and 0644 for files.
 */
internal object BaseTree {
    const val TREE_NAME = "tree"
    const val CENSUS_NAME = "census.tsv"
    private val DIRECTORY_MODE = PosixFilePermissions.fromString("rwxr-xr-x")
    private val FILE_MODE = PosixFilePermissions.fromString("rw-r--r--")
    private val PRIVATE_FILE = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))
    private val PRIVATE_DIRECTORY = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))

    /** [expectedSha256] of the whole image comes from outside, never from a file beside the image. */
    fun read(image: Path, expectedSha256: String, destination: Path, limits: Ext4Limits = Ext4Limits()): Ext4Census =
        LargeFile.open(image).use { read(it, expectedSha256, destination, limits) }

    /** Reads [image] into [destination] unless it is there. What is left of another image, such as the base before this one, makes room for it. */
    fun current(image: Path, expectedSha256: String, destination: Path) {
        val census = destination.resolve(CENSUS_NAME)
        if (Files.isRegularFile(census, NOFOLLOW_LINKS) && Ext4Census.decode(Files.readAllBytes(census)).imageSha256 != expectedSha256) discard(destination)
        if (Files.notExists(destination, NOFOLLOW_LINKS)) read(image, expectedSha256, destination)
    }

    /**
     * The digest, the census and every file come from the same open [file]. All of it has to have that digest at the end
     * too, because a writer with a mapping of the file can change it and leave its size and times alone. A change that is
     * taken back before the end stays unseen. Only a copy that nobody else can write excludes that.
     * [destination] appears complete or not at all. [source] is replaced only by checks of a file that changes meanwhile.
     */
    fun read(file: LargeFile, expectedSha256: String, destination: Path, limits: Ext4Limits, source: PaxReaderSource = PaxReaderFile(file)): Ext4Census {
        demand(destination.isAbsolute && destination.normalize() == destination && destination.parent != null &&
            destination.parent.toRealPath() == destination.parent && Files.notExists(destination, NOFOLLOW_LINKS), DESTINATION) { "a new directory in a real one required" }
        demand(file.size <= limits.image, LIMIT) { "${file.size} bytes, at most ${limits.image}" }
        val whole = listOf(LargeFileRange(0, file.size))
        file.verify(whole, expectedSha256)
        val reader = Ext4Reader(source, limits)
        val volume = reader.read()
        // A file with several names is written once for each of them: the stage of a package has no hard links.
        val needed = volume.names.sumOf { if (it.inode.type == Ext4Type.REGULAR) it.inode.size else 0 }
        demand(needed <= limits.content, LIMIT) { "$needed bytes to write, at most ${limits.content}" }
        demand(needed < Files.getFileStore(destination.parent).usableSpace, DESTINATION) { "no room for $needed bytes" }
        val census = census(reader, volume, expectedSha256, file.size)
        file.requireUnchanged()
        val staging = Files.createTempDirectory(destination.parent, ".${destination.fileName}.basetree-") // for its owner only
        try {
            val tree = staging.resolve(TREE_NAME)
            write(tree, census) { index, sink -> reader.stream(volume.names[index].inode, sink) }
            check(tree, census)
            val document = staging.resolve(CENSUS_NAME)
            Files.write(document, census.encode(), CREATE_NEW, NOFOLLOW_LINKS)
            demand(Ext4Census.decode(Files.readAllBytes(document)) == census, CENSUS) { "differs after reading" }
            file.verify(whole, expectedSha256)
            demand(Files.notExists(destination, NOFOLLOW_LINKS), DESTINATION) { "occupied meanwhile" }
            Files.move(staging, destination, ATOMIC_MOVE)
        } catch (failure: Throwable) {
            try { discard(staging) } catch (second: Exception) { failure.addSuppressed(second) }
            throw failure
        }
        return census
    }

    /** The digest of every file is taken from the image here and compared with what is written later. */
    fun census(reader: Ext4Reader, volume: Ext4Volume, imageSha256: String, imageBytes: Long): Ext4Census {
        val digests = mutableMapOf<Long, String>()
        return Ext4Census(imageSha256, imageBytes, volume.uuid, volume.bytes, volume.names.map { (path, inode) ->
            val payload = when (inode.type) {
                Ext4Type.DIRECTORY -> Payload.Directory
                Ext4Type.SYMLINK -> Payload.Symlink(checkNotNull(inode.target))
                Ext4Type.REGULAR -> Payload.Regular(inode.size, digests.getOrPut(inode.number) { digestOf { reader.stream(inode, it) } })
            }
            Ext4Node(path, Node(payload, ImageAttributes(inode.mode.toString(8).padStart(4, '0'), inode.uid, inode.gid, inode.label)),
                inode.capability, inode.number, if (inode.type == Ext4Type.DIRECTORY) 1 else inode.links)
        })
    }

    /**
     * Creates [root] and everything in it. [content] hands out the data of the file with that index in the census.
     * Nothing that exists is opened, replaced or followed. The census has only paths below directories that are written here.
     */
    fun write(root: Path, census: Ext4Census, content: (Int, (ByteArray, Int) -> Unit) -> Unit) {
        for ((index, entry) in census.nodes.withIndex()) {
            val target = root.resolve(entry.path)
            demand(target.normalize() == target && target.startsWith(root) && (entry.path.isEmpty() || target != root), DESTINATION) { "${entry.path} leaves the tree" }
            when (val payload = entry.node.payload) {
                Payload.Directory -> {
                    Files.createDirectory(target, PRIVATE_DIRECTORY)
                    Files.setPosixFilePermissions(target, DIRECTORY_MODE)
                }
                is Payload.Regular -> {
                    val digest = FileChannel.open(target, setOf(CREATE_NEW, WRITE, NOFOLLOW_LINKS), PRIVATE_FILE).use { channel ->
                        digestOf { sink ->
                            content(index) { bytes, count ->
                                val buffer = ByteBuffer.wrap(bytes, 0, count)
                                while (buffer.hasRemaining()) channel.write(buffer)
                                sink(bytes, count)
                            }
                        }
                    }
                    demand(digest == payload.sha256, TREE) { "${entry.path} differs from the census while it is written" }
                    Files.setPosixFilePermissions(target, FILE_MODE)
                }
                is Payload.Symlink -> {
                    // Java drops a repeated or final slash, which would make another link.
                    demand(Path.of(payload.target).toString() == payload.target, LINK) { "${entry.path} has a target that cannot be written unchanged" }
                    Files.createSymbolicLink(target, Path.of(payload.target))
                }
            }
        }
    }

    /** Reads the finished tree from the disk again. Shares nothing with [write] but the census. */
    fun check(root: Path, census: Ext4Census) {
        val left = census.nodes.associateByTo(mutableMapOf()) { it.path }
        Files.walk(root).use { paths -> // does not follow links
            for (path in paths) {
                val name = root.relativize(path).toString()
                val payload = left.remove(name)?.node?.payload ?: throw Ext4Refusal(TREE, "$name is not in the census")
                val state = Files.readAttributes(path, "unix:mode,nlink,size", NOFOLLOW_LINKS)
                val mode = state.getValue("mode") as Int
                fun same(ok: Boolean, what: String) = demand(ok, TREE) { "$name: $what" }
                when (payload) {
                    Payload.Directory -> same(mode == 0x41ed, "mode ${mode.toString(8)}")
                    is Payload.Regular -> {
                        same(mode == 0x81a4 && state["nlink"] == 1, "mode ${mode.toString(8)} or ${state["nlink"]} links")
                        same(state["size"] == payload.length, "${state["size"]} bytes")
                        same(LargeFile.open(path).use { it.sha256() } == payload.sha256, "content")
                    }
                    is Payload.Symlink -> same(mode and 0xf000 == 0xa000 && Files.readSymbolicLink(path).toString() == payload.target, "link target")
                }
            }
        }
        demand(left.isEmpty(), TREE) { "${left.size} nodes are missing" }
    }

    private fun digestOf(feed: ((ByteArray, Int) -> Unit) -> Unit): String {
        val sha = MessageDigest.getInstance("SHA-256")
        feed { bytes, count -> sha.update(bytes, 0, count) }
        return HexFormat.of().formatHex(sha.digest())
    }

    private fun discard(root: Path) = Files.walk(root).use { paths -> paths.toList().asReversed().forEach(Files::delete) }
}

/** Arguments: image, its expected SHA-256 and the directory to create. */
fun main(args: Array<String>) {
    require(args.size == 3) { "BLOCKED: image, SHA-256 and destination required" }
    val start = System.nanoTime()
    val census = BaseTree.read(Path.of(args[0]), args[1], Path.of(args[2]))
    val payloads = census.nodes.map { it.node.payload }
    println("BASE TREE image=${census.imageSha256} nodes=${census.nodes.size} files=${payloads.count { it is Payload.Regular }} " +
        "links=${payloads.count { it is Payload.Symlink }} severalNames=${census.nodes.count { it.names > 1 }} " +
        "unread=${census.imageBytes - census.bytes} ms=${(System.nanoTime() - start) / 1_000_000}")
    println("BASE TREE origin=${census.origin}: it repeats the image and is no permission to package")
}
