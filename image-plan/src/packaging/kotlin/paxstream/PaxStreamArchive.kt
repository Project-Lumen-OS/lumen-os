// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package paxstream

import org.lumen.imageplan.ErofsPax
import org.lumen.imageplan.FileCapability
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.ImageMetadataWriter.Kind
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.security.MessageDigest
import java.util.HexFormat

internal class PaxStreamRequest(
    val tree: Path, val inventory: Path, val declarations: Path, val fsConfig: Path, val fileContexts: Path,
    val epoch: Long, val expectedSha256: String?, val stage: Path, val destination: Path,
)

/**
 * Archive and receipt are one result. Both are complete and verified in [PaxStreamRequest.stage] before the
 * destination is touched, so any rejected input leaves the previous result, or its absence, as it was.
 */
internal object PaxStreamArchive {
    const val ARCHIVE = "image.tar"
    const val RECEIPT = "receipt.tsv"
    private val sha256 = Regex("[0-9a-f]{64}")

    fun prepare(request: PaxStreamRequest): String {
        require(request.expectedSha256 == null || sha256.matches(request.expectedSha256)) { "expected archive SHA-256" }
        directory(request.stage)
        directory(request.destination)
        require(names(request.stage).isEmpty()) { "stage is occupied" }
        val tree = directory(request.tree)
        require(listOf(request.stage, request.destination).none { it.startsWith(tree) || tree.startsWith(it) }) { "overlapping directories" }
        occupied(request.destination)

        // One read per document: the bytes that are checked are the bytes that are named in the receipt.
        val documents = listOf("inventory" to request.inventory, "declarations" to request.declarations,
            "fs_config" to request.fsConfig, "file_contexts" to request.fileContexts).associate { (name, path) -> name to document(name, path) }
        val inventory = PaxStreamDocuments.inventory(documents.getValue("inventory"))
        val declarations = PaxStreamDocuments.declarations(documents.getValue("declarations"))
        val metadata = ImageMetadataWriter.Output(documents.getValue("fs_config"), documents.getValue("file_contexts"))

        val archive = request.stage.resolve(ARCHIVE)
        Files.newOutputStream(archive, CREATE_NEW).use {
            ErofsPax.write(tree, inventory.census, declarations, metadata, inventory.digests, request.epoch, it, inventory.targets)
        }
        compare(PaxStreamReader.read(archive), inventory, declarations, request.epoch)
        val hash = digest(archive)
        require(request.expectedSha256 == null || hash == request.expectedSha256) { "archive SHA-256 differs from the expected one" }

        val receipt = listOf(listOf("paxstream-receipt", "1"), listOf(ARCHIVE, Files.size(archive).toString(), hash),
            listOf("reference", request.expectedSha256 ?: "none"), listOf("epoch", request.epoch.toString()),
            listOf("entries", inventory.census.nodes.size.toString())) +
            documents.map { (name, bytes) -> listOf(name, bytes.size.toString(), digest(bytes)) }
        Files.write(request.stage.resolve(RECEIPT), receipt.joinToString("") { it.joinToString("\t", postfix = "\n") }
            .encodeToByteArray(), CREATE_NEW)
        publish(request.stage, request.destination)
        return hash
    }

    /** The receipt leaves first and arrives last: an interrupted process never leaves a pair that looks complete. */
    fun publish(stage: Path, destination: Path, move: (Path, Path) -> Unit = ::rename) {
        val retired = mutableListOf<String>()
        val placed = mutableListOf<String>()
        try {
            for (name in listOf(RECEIPT, ARCHIVE)) if (Files.exists(destination.resolve(name), NOFOLLOW_LINKS)) {
                move(destination.resolve(name), stage.resolve("previous-$name"))
                retired += name
            }
            for (name in listOf(ARCHIVE, RECEIPT)) {
                move(stage.resolve(name), destination.resolve(name))
                placed += name
            }
        } catch (failure: Throwable) {
            for (name in placed.asReversed()) restore(failure) { rename(destination.resolve(name), stage.resolve(name)) }
            for (name in retired.asReversed()) restore(failure) { rename(stage.resolve("previous-$name"), destination.resolve(name)) }
            throw failure
        }
    }

    private fun restore(failure: Throwable, step: () -> Unit) {
        try { step() } catch (error: Throwable) { failure.addSuppressed(error) }
    }

    private fun rename(from: Path, to: Path) {
        require(Files.notExists(to, NOFOLLOW_LINKS)) { "occupied output" }
        Files.move(from, to, ATOMIC_MOVE)
    }

    fun compare(actual: List<PaxStreamReader.Entry>, inventory: PaxStreamInventory,
                declarations: ImageMetadataWriter.Declarations, epoch: Long) {
        val attributes = declarations.entries.associate { it.relativePath to it.attributes }
        val expected = inventory.census.nodes.sortedBy { it.relativePath }.map { node ->
            val a = attributes.getValue(node.relativePath)
            node to PaxStreamReader.Entry(node.relativePath, a.mode, requireNotNull(a.uid), requireNotNull(a.gid),
                requireNotNull(a.label), epoch, 0, inventory.digests[node.relativePath], inventory.targets[node.relativePath],
                node.verifiedCapabilityMask?.takeIf { it != 0uL }?.let { HexFormat.of().formatHex(FileCapability.encode(it)) })
        }
        require(actual.size == expected.size) { "archive entry count" }
        actual.zip(expected).forEachIndexed { index, (entry, wanted) ->
            // The length is implied by the content digest, which the reader computed over exactly that many bytes.
            require(entry.copy(size = 0) == wanted.second && (entry.sha256 != null) == (wanted.first.kind == Kind.REGULAR) &&
                (entry.target != null) == (wanted.first.kind == Kind.SYMLINK)) {
                "archive entry $index differs from the inventory"
            }
        }
    }

    private fun directory(path: Path): Path = path.also {
        require(it.isAbsolute && Files.isDirectory(it, NOFOLLOW_LINKS) && it.toRealPath() == it) { "missing or linked directory" }
    }

    private fun names(path: Path): Set<String> =
        Files.newDirectoryStream(path).use { items -> items.map { it.fileName.toString() }.toSet() }

    private fun occupied(destination: Path) {
        val found = names(destination)
        require(found.all { it == ARCHIVE || it == RECEIPT } &&
            found.all { Files.isRegularFile(destination.resolve(it), NOFOLLOW_LINKS) }) { "foreign file in the destination" }
    }

    private fun document(name: String, path: Path): ByteArray {
        require(path.isAbsolute && Files.isRegularFile(path, NOFOLLOW_LINKS) && path.toRealPath() == path) { "$name is missing or linked" }
        return Files.newInputStream(path, NOFOLLOW_LINKS).use { it.readAllBytes() }
    }

    fun digest(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun digest(path: Path): String {
        val hash = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path, NOFOLLOW_LINKS).use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                hash.update(buffer, 0, count)
            }
        }
        return HexFormat.of().formatHex(hash.digest())
    }
}
