// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import org.lumen.imageplan.ext4reader.Ext4Reader
import org.lumen.imageplan.ext4reader.Ext4Type
import org.lumen.imageplan.imagepolicy.PolicyFile
import org.lumen.imageplan.imagepolicy.PolicyTree
import org.lumen.imageplan.imagepolicy.PropertyFile
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.packsign.SignRefused
import org.lumen.imageplan.packsign.SignScheme
import org.lumen.imageplan.packsign.SignZip
import org.lumen.imageplan.paxreader.PaxReaderArray
import org.lumen.imageplan.paxreader.PaxReaderFile
import org.lumen.imageplan.paxreader.PaxReaderProfile
import org.lumen.imageplan.paxreader.PaxReaderType
import org.lumen.imageplan.paxreader.readPaxReaderImage
import org.lumen.imageplan.systemlayer.LayerEditRefused
import org.lumen.imageplan.systemlayer.LayerManifest
import org.lumen.release.Refused
import org.lumen.release.hex

/**
 * What a package says about itself: its [name], the permissions that it [asks] for and those that it [declares], each with its protection level, and whether it [has] an entry.
 * [signer] is the SHA-256 of the one certificate behind its signature, which was worked out again. Without a sound one it is null, and [fault] says why.
 */
class ImagePackage(val name: String?, val asks: Set<String>, val declares: Map<String, Int>, private val entries: Set<String>, val signer: String?, val fault: String?) {
    fun has(entry: String) = entry in entries

    companion object {
        private const val NAME = 0x01010003
        private const val LEVEL = 0x01010009
        private const val MANIFEST = "AndroidManifest.xml"

        internal fun of(bytes: ByteArray): ImagePackage {
            val entries = HashSet<String>()
            var manifest: ByteArray? = null
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip -> generateSequence(zip::getNextEntry).forEach { entries += it.name; if (it.name == MANIFEST) manifest = zip.readAllBytes() } }
            var name: String? = null
            val asks = sortedSetOf<String>()
            val declares = HashMap<String, Int>()
            manifest?.let { said ->
                LayerManifest.read(said) { tag ->
                    when (tag.name) {
                        "manifest" -> name = tag.text(0, "package")
                        "uses-permission" -> tag.text(NAME, "name")?.let(asks::add)
                        "permission" -> tag.text(NAME, "name")?.let { declares[it] = tag.number(LEVEL, "protectionLevel") ?: 0 }
                    }
                }
            }
            val (signer, fault) = try {
                val zip = SignZip(PaxReaderArray(bytes))
                (if (zip.signatures.isEmpty()) null to "has no signature" else SignScheme.verified(zip) { manifest?.let(LayerManifest::least) }.sha256 to null)
            } catch (refused: SignRefused) { null to refused.why }
            return ImagePackage(name, asks, declares, entries, signer, fault)
        }
    }
}

/**
 * Every node of a finished system image, EROFS or ext4, out of its own bytes: nothing is mounted, and no program is started. A path begins at the root of the partition, as system/build.prop.
 * What lies behind the file system is not read, such as the seal behind an image of Lumen OS Live.
 */
internal class ImageTree private constructor(private val files: Map<String, File?>, val links: Set<String>) : PolicyTree {
    /** [text] is the content of a file that somebody asks for, and [packed] what a package says. */
    class File(val seen: PolicyFile, val text: ByteArray?, val packed: ImagePackage?)

    override val nodes: Map<String, PolicyFile?> = files.mapValues { it.value?.seen }
    val packages: Map<String, ImagePackage> = files.mapNotNull { (path, file) -> file?.packed?.let { path to it } }.toMap()
    /** The properties in force: a later file wins, and inside of one a later line. */
    val properties: Map<String, String> = PropertyFile.order.mapNotNull { files["$SYSTEM/$it"]?.text }.fold(emptyMap()) { all, text -> all + PropertyFile.read(text).values }

    override fun bytes(path: String): ByteArray = files[path]?.text ?: throw Refused("/$path is no file of the image that somebody reads")
    override fun owner(path: String): String? = packages[path]?.name
    fun text(path: String): String? = files[path]?.text?.decodeToString()
    fun isDirectory(path: String): Boolean = path in files && files[path] == null && path !in links
    /** The files in [folder] of /system and of the partitions that lie in it. */
    fun under(folder: String): List<String> = PARTITIONS.flatMap { partition -> files.keys.filter { files[it] != null && it.startsWith("$SYSTEM/$partition$folder/") } }.sorted()

    companion object {
        const val SYSTEM = "system"
        /** What stands before a folder of system itself, of product and of system_ext. */
        val PARTITIONS = listOf("", "product/", "system_ext/")
        private const val SUPERBLOCK = 1024L
        private const val EROFS = 0xE0F5E1E2L
        private const val BLOCK = 4096L
        /** A text is short. The policy looks into nothing that is longer. */
        private const val TEXT = 1L shl 20
        private val etc = Regex("system/(?:product/|system_ext/)?etc/.*")

        private fun isText(path: String) = etc.matches(path) || PropertyFile.isOne(path) || path.endsWith(".rc") || path.endsWith(".sh")

        /** Every file of [image], or only the properties if that is all that somebody wants to know about it. */
        fun read(image: Path, propertiesAlone: Boolean = false): ImageTree = LargeFile.open(image.toRealPath()).use { file ->
            val reading = Reading(propertiesAlone)
            if (number(file, SUPERBLOCK) == EROFS) {
                val end = minOf(number(file, SUPERBLOCK + 0x24) * BLOCK, file.size)
                for (entry in readPaxReaderImage(file, PaxReaderProfile.LZ4_PUBLISHED, end) { reading.content(it.removePrefix("/")) }.entries) entry.path.removePrefix("/").let { path ->
                    when (entry.type) {
                        PaxReaderType.FILE -> reading.file(path, entry.size, entry.sha256!!)
                        PaxReaderType.DIRECTORY -> reading.other(path, false)
                        PaxReaderType.SYMLINK -> reading.other(path, true)
                    }
                }
            } else {
                val reader = Ext4Reader(PaxReaderFile(file))
                for ((path, inode) in reader.read().names) if (inode.type != Ext4Type.REGULAR) reading.other(path, inode.type == Ext4Type.SYMLINK) else {
                    val sha = MessageDigest.getInstance("SHA-256")
                    reading.content(path).use { out -> reader.stream(inode) { bytes, count -> sha.update(bytes, 0, count); out?.write(bytes, 0, count) } }
                    reading.file(path, inode.size, sha.digest().hex())
                }
            }
            file.requireUnchanged()
            reading.tree()
        }

        /** Collects the nodes of an image, whichever file system it has. The content of a file comes before its digest. */
        internal class Reading(private val propertiesAlone: Boolean = false) {
            private val kept = HashMap<String, Kept>()
            private val nodes = sortedMapOf<String, File?>()
            private val links = HashSet<String>()

            /** Where the content of [path] is wanted, null if its digest is enough. */
            fun content(path: String): OutputStream? = when {
                PropertyFile.isOne(path) || !propertiesAlone && (isText(path) || path.endsWith(PACKAGE)) -> Kept(path.endsWith(PACKAGE)).also { kept[path] = it }
                else -> null
            }
            fun file(path: String, size: Long, sha256: String) { nodes[path] = kept[path].let { File(PolicyFile(sha256, size), it?.text, it?.packed) } }
            fun other(path: String, link: Boolean) { if (path.isNotEmpty()) nodes[path] = null; if (link) links += path }
            fun tree() = ImageTree(nodes, links)
        }

        private const val PACKAGE = ".apk"
        private fun number(file: LargeFile, at: Long) = if (file.size < at + 4) 0L else ByteBuffer.wrap(file.bytes(at, 4)).order(LITTLE_ENDIAN).getInt().toLong() and 0xffffffffL

        /** Takes the content of one file and says about a package what somebody will ask, so that no package stays in the memory. */
        private class Kept(private val isPackage: Boolean) : OutputStream() {
            private var all = ByteArrayOutputStream()
            private var size = 0L
            var text: ByteArray? = null
                private set
            var packed: ImagePackage? = null
                private set

            override fun write(one: Int) = write(byteArrayOf(one.toByte()), 0, 1)
            override fun write(bytes: ByteArray, from: Int, count: Int) {
                size += count
                if (isPackage || size <= TEXT) all.write(bytes, from, count)
            }

            override fun close() {
                if (isPackage) packed = try { ImagePackage.of(all.toByteArray()) } catch (e: IOException) { broken(e) } catch (e: LayerEditRefused) { broken(e) }
                else if (size <= TEXT) text = all.toByteArray()
                all = ByteArrayOutputStream()
            }

            private fun broken(why: Exception) = ImagePackage(null, emptySet(), emptyMap(), emptySet(), null, "cannot be read: ${why.message}")
        }
    }
}
