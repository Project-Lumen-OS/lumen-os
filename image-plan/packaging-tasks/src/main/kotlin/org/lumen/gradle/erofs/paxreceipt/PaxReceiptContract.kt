// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxreceipt

import org.lumen.gradle.erofs.packwire.PackWirePlan
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat

/**
 * What the consumer expects, only from its own side: the documents of the current metadata stage, the two /53 files
 * and the approved plan of the model, which comes from none of them. [archiveSha256] is the reference that was
 * declared for /60, null when none was declared.
 */
internal class PaxReceiptInputs(
    val inventory: Path, val declarations: Path, val fsConfig: Path, val fileContexts: Path,
    val layoutRecord: Path, val planRecord: Path, val packwireRecord: Path,
    val modelId: String, val epochSeconds: Long, val archiveSha256: String?,
)

/** Values that were checked against each other. A statement about inputs, never an approval. [read] has the SHA-256 of every file that was read for it, the archive among them. */
internal class PaxReceiptBinding(val layoutId: String, val entries: Int, val archiveSize: Long, val archiveSha256: String, val read: Map<Path, String>)

/**
 * /60 keeps its previous archive and receipt when a run fails, and that pair agrees with itself. Therefore the
 * receipt is only ever compared with values calculated here, and the archive with bytes predicted here.
 */
internal object PaxReceiptContract {
    const val ARCHIVE = "image.tar"
    const val RECEIPT = "receipt.tsv"
    private const val RECEIPT_LIMIT = 4096

    fun verify(archiveDirectory: Path, current: PaxReceiptInputs): PaxReceiptBinding {
        require(current.epochSeconds in 1..4_294_967_295L) { "Invalid consumer epoch" }
        require(current.archiveSha256 == null || SHA256.matches(current.archiveSha256)) { "Invalid consumer reference" }

        // The expectation is complete before the archive directory is opened.
        val read = linkedMapOf<Path, String>()
        fun take(name: String, path: Path) = readPlain(name, path).also { read[path] = sha256(it) }
        val documents = linkedMapOf(
            "inventory" to current.inventory, "declarations" to current.declarations,
            "fs_config" to current.fsConfig, "file_contexts" to current.fileContexts,
        ).mapValues { (name, path) -> take(name, path) }
        val plan = PackWirePlan.read(current.planRecord, current.modelId).also { read[current.planRecord] = it.recordSha256 }
        val layout = PaxReceiptDocuments.layout(take("layout record", current.layoutRecord), plan)
        val entries = PaxReceiptDocuments.entries(documents, layout)
        PaxReceiptDocuments.requirePackwire(take("packwire record", current.packwireRecord), layout, entries, current.epochSeconds)

        requirePair(archiveDirectory)
        val receipt = Files.newInputStream(archiveDirectory.resolve(RECEIPT), NOFOLLOW_LINKS).use { it.readNBytes(RECEIPT_LIMIT) }
        val rows = receipt.toString(Charsets.ISO_8859_1).split('\n')
        require(rows.size == 6 + documents.size && rows.last().isEmpty()) { "Receipt is incomplete" }
        fun row(index: Int, name: String, vararg values: Any) = require(rows[index] == listOf(name, *values).joinToString("\t")) {
            "Receipt '$name' does not describe the current input"
        }
        row(0, "paxstream-receipt", 1)
        documents.entries.forEachIndexed { index, (name, bytes) -> row(5 + index, name, bytes.size, sha256(bytes)) }
        row(2, "reference", current.archiveSha256 ?: "none")
        row(3, "epoch", current.epochSeconds)
        row(4, "entries", entries.size)

        val archive = Files.newInputStream(archiveDirectory.resolve(ARCHIVE), NOFOLLOW_LINKS).use {
            PaxReceiptArchive.compare(it, entries, current.epochSeconds)
        }
        row(1, ARCHIVE, archive.size, archive.sha256)
        require(current.archiveSha256 == null || archive.sha256 == current.archiveSha256) { "Archive differs from the consumer reference" }
        read[archiveDirectory.resolve(RECEIPT)] = sha256(receipt)
        read[archiveDirectory.resolve(ARCHIVE)] = archive.sha256
        return PaxReceiptBinding(layout.layoutId, entries.size, archive.size, archive.sha256, read)
    }

    private fun requirePair(directory: Path) {
        require(directory.isAbsolute && Files.isDirectory(directory, NOFOLLOW_LINKS) && directory.toRealPath() == directory) {
            "Archive directory is missing or linked"
        }
        val names = Files.newDirectoryStream(directory).use { items -> items.map { it.fileName.toString() }.toSet() }
        val missing = listOf(ARCHIVE, RECEIPT) - names
        require(missing.isEmpty()) { "Incomplete archive result, missing $missing" }
        require(names.size == 2) { "Foreign file in the archive directory" }
        for (name in names) {
            val path = directory.resolve(name)
            require(Files.isRegularFile(path, NOFOLLOW_LINKS) && Files.getAttribute(path, "unix:nlink", NOFOLLOW_LINKS) == 1) {
                "$name is linked or not a file"
            }
        }
    }

    private fun readPlain(name: String, path: Path): ByteArray {
        require(path.isAbsolute && Files.isRegularFile(path, NOFOLLOW_LINKS) && path.toRealPath() == path) { "$name is missing or linked" }
        return Files.newInputStream(path, NOFOLLOW_LINKS).use { it.readAllBytes() }
    }
}

internal val SHA256 = Regex("[0-9a-f]{64}")

internal fun sha256(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))
internal fun hex(bytes: ByteArray): String = HexFormat.of().formatHex(bytes)

/**
 * security.capability as an image has to store it: revision 2 with the effective flag, then the permitted and the
 * inheritable word of the low and of the high half, little endian. Written out here on purpose, /60 has code of its own.
 */
internal fun storedCapability(permitted: ULong): ByteArray = ByteArray(20).also {
    it[0] = 1
    it[3] = 2
    for (byte in 0..3) {
        it[4 + byte] = (permitted shr 8 * byte).toByte()
        it[12 + byte] = (permitted shr 32 + 8 * byte).toByte()
    }
}
