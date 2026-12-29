// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import com.google.gson.JsonObject
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.time.LocalDateTime
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.lumen.imageplan.jsonObject
import org.lumen.release.hex
import org.lumen.release.need
import org.lumen.release.publicAddress
import org.lumen.release.sha256

/** A package with a whole system, as the file of a channel offers it. */
interface WholePackage {
    val file: Path
    /** Refuses a package that is not the one of [image] by these [rules]. */
    fun hold(rules: UpdateRules, image: Content)
    /** The row of the package in the file of a channel. Its files lie in the release [tag]. */
    fun row(tag: String): JsonObject
}

/**
 * The package of a projector with one half, whose image writes its next version itself (apps/core/lumen-areas): the system image and nothing else, compressed. It has no signature of its own. The
 * file of the channel is signed, and names the digest of the package and that of the image in it. The same image gives the same bytes.
 */
class AreaPackage(override val file: Path) : WholePackage {
    val image: Content = ZipFile(file.toFile()).use { zip ->
        val entry = zip.stream().toList().singleOrNull()
        need(entry != null && entry.name == ENTRY) { "${file.fileName} has other files than $ENTRY" }
        val sha = MessageDigest.getInstance("SHA-256")
        Content(zip.getInputStream(entry).use { it.pour { bytes, count -> sha.update(bytes, 0, count) } }, sha.digest().hex())
    }

    override fun hold(rules: UpdateRules, image: Content) {
        need("${file.fileName}" == rules.facts.fullPackage) { "${file.fileName} is called ${rules.facts.fullPackage} in ${rules.facts.tag}" }
        need(this.image == image) { "${file.fileName} has ${this.image}, and the image is $image" }
    }

    override fun row(tag: String): JsonObject = jsonObject("type" to "full", "url" to publicAddress(tag, "${file.fileName}"), "size" to Files.size(file), "sha256" to sha256(file).hex(),
        "image_size" to image.size, "image_sha256" to image.sha256)

    companion object {
        /** The one file, by the name that AreaOrder of lumen-areas asks for. */
        const val ENTRY = "system.img"
        private const val PIECE = 1 shl 20

        /** Makes the package [to] of [image], and reads it back. */
        fun make(image: Path, to: Path): AreaPackage {
            val draft = Files.createDirectories(to.parent).resolve("${to.fileName}.part")
            ZipOutputStream(Files.newOutputStream(draft).buffered(PIECE)).use { zip ->
                zip.setLevel(Deflater.BEST_COMPRESSION)
                zip.putNextEntry(ZipEntry(ENTRY).apply { timeLocal = LocalDateTime.of(1980, 1, 1, 0, 0) })
                Files.newInputStream(image).use { from -> from.pour { bytes, count -> zip.write(bytes, 0, count) } }
            }
            Files.move(draft, to, ATOMIC_MOVE, REPLACE_EXISTING)
            return AreaPackage(to)
        }

        private fun InputStream.pour(take: (ByteArray, Int) -> Unit): Long {
            val bytes = ByteArray(PIECE)
            var all = 0L
            while (true) {
                val count = read(bytes)
                if (count < 0) return all
                take(bytes, count)
                all += count
            }
        }
    }
}
