// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Path
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.util.zip.ZipFile
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.digest

/** The finished tree of an image as the questions see it, with the packages of the plan in it. Every path is below the system directory. */
internal interface LayerFinished {
    /** Everything that is there: files, links, directories. */ val paths: Set<String>
    /** Every file with its length. */ val files: Map<String, Long>
    /** The packages of this build, and every other file that the base does not have there with this content. */ val changed: Set<String>
    /** The packages of this build. The application plan says which one lies where. */ val packages: Set<String>
    fun bytes(path: String): ByteArray
    /** A file that can be too big for a content. */ fun file(path: String): Path
    /** What the base has in this place. */ fun before(path: String): ByteArray
    /** The name that a package says about itself. One beside the system directory has "/" in front of its path. */ fun owner(path: String): String?
    /** What the partition has that is not below the system directory, by the path in it. The digests are those of the records, so nobody reads a file for them. */
    val beside: Map<String, Payload>
}

/** The questions of [LayerEditImage] that look into packages and into lists of digests. */
internal object LayerImageQuestions {
    private const val LIMIT = 64L shl 20
    private val grantPlace = Regex("(?:(?:product|system_ext)/)?etc/(?:default-permissions|permissions|sysconfig)/[^/]+\\.xml")
    private val appPlace = Regex("(?:(?:product|system_ext)/)?(?:app|priv-app|framework)/.+\\.apk")
    private val archives = listOf(".apk", ".jar", ".apex", ".capex")
    private val native = listOf(".dex", ".odex", ".vdex", ".oat", ".art", ".so")

    private fun <T> zip(file: Path, read: (ZipFile) -> T): T = try { ZipFile(file.toFile()).use(read) } catch (_: IOException) { layerRefuse("${file.fileName}: not a readable package") }

    /** The bytes of the entries as texts, one character for each byte. */
    fun code(file: Path, names: Regex): List<String> = zip(file) { all -> all.entries().asSequence().filter { names.matches(it.name) }.map { entry -> String(all.getInputStream(entry).use { it.readAllBytes() }, Charsets.ISO_8859_1) }.toList() }

    /** The SHA-256 of a certificate in its text form, or null. */
    fun certificate(text: ByteArray): String? = if (!text.decodeToString().startsWith("-----BEGIN CERTIFICATE-----")) null else
        try { digest(CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(text)).encoded) } catch (_: CertificateException) { null }

    /** The place of an app in a document with an object for each. No other member is read. */
    fun place(document: ByteArray, name: String): String? =
        Regex("\"${Regex.escape(name)}\"\\s*:\\s*\\{[^{}]*?\"path\"\\s*:\\s*\"([^\"\\\\]+)\"").find(document.decodeToString())?.groupValues?.get(1)

    /**
     * The files that name an interface of the vendor, without its [users]. The ones of the base stay out: they are the same in every build, and
     * somebody asked them once.
     */
    fun naming(tree: LayerFinished, users: Set<String>, names: List<Regex>): List<String> {
        fun named(text: String) = names.any { it.containsMatchIn(text) }
        return (tree.changed - users).sorted().filter { path ->
            if (archives.any(path::endsWith)) code(tree.file(path), Regex(".*\\.(dex|so)")).any(::named)
            else tree.files.getValue(path) < LIMIT && String(tree.bytes(path), Charsets.ISO_8859_1).let { text -> (text.startsWith("\u007fELF") || native.any(path.lowercase()::endsWith)) && named(text) }
        }
    }

    /** A file with permissions that is new or changed has to be about packages that are there. Otherwise it gives nothing, and nobody hears of it. */
    fun grants(tree: LayerFinished): List<String> {
        val packages = tree.files.keys.filter(appPlace::matches).mapNotNull { try { tree.owner(it) } catch (_: LayerEditRefused) { null } }.toSet() + "android"
        return tree.changed.filter(grantPlace::matches).sorted().flatMap { path ->
            val root = layerXml(path, tree.bytes(path))
            listOf("exception", "privapp-permissions", "signature-permissions").flatMap { tag -> root.getElementsByTagName(tag).let { all -> (0 until all.length).map { all.item(it).attributes.getNamedItem("package")?.nodeValue.orEmpty() } } }
                .filter { it.isNotEmpty() && it !in packages }.map { "$path is about $it, which is not in the image" }
        }
    }
}
