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

/** What some questions need beyond the names and the small contents of a finished tree. Every path is below the system directory. */
internal interface LayerImageFiles {
    /** Every file, the packages too. */ val files: Map<String, Payload.Regular>
    /** The ones that the base does not have there with this content. */ val changed: Set<String>
    /** A file that can be too big for a content. */ fun file(path: String): Path
    /** What the base has in this place. */ fun before(path: String): ByteArray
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
    private val blobRow = Regex("([0-9a-f]{64}) .*")
    private val blobWords = listOf(Regex("from=([0-9a-f]{64})"), Regex("alt=v[0-9.]+:([0-9a-f]{64})"))

    private fun <T> zip(file: Path, read: (ZipFile) -> T): T = try { ZipFile(file.toFile()).use(read) } catch (_: IOException) { layerRefuse("${file.fileName}: not a readable package") }

    fun entries(file: Path): List<String> = zip(file) { all -> all.entries().asSequence().map { it.name }.toList() }

    /** The bytes of the entries as texts, one character for each byte. */
    fun code(file: Path, names: Regex): List<String> = zip(file) { all -> all.entries().asSequence().filter { names.matches(it.name) }.map { entry -> String(all.getInputStream(entry).use { it.readAllBytes() }, Charsets.ISO_8859_1) }.toList() }

    /** The SHA-256 of a certificate in its text form, or null. */
    fun certificate(text: ByteArray): String? = if (!text.decodeToString().startsWith("-----BEGIN CERTIFICATE-----")) null else
        try { digest(CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(text)).encoded) } catch (_: CertificateException) { null }

    /** The file that a row of an allow list is about. */
    fun blob(row: String): String? = blobRow.matchEntire(row)?.groupValues?.get(1)
    /** That one and the other ones that the row knows. */
    fun blobs(list: ByteArray): List<String> = layerRows("list of the device", list).flatMap { (_, row) -> listOfNotNull(blob(row)) + blobWords.flatMap { word -> word.findAll(row).map { it.groupValues[1] } } }

    /** The place of an app in a document with an object for each. No other member is read. */
    fun place(document: ByteArray, name: String): String? =
        Regex("\"${Regex.escape(name)}\"\\s*:\\s*\\{[^{}]*?\"path\"\\s*:\\s*\"([^\"\\\\]+)\"").find(document.decodeToString())?.groupValues?.get(1)

    /**
     * The files that name an interface of the vendor, without its [users]. The ones of the base stay out: they are the same in every build, and
     * somebody asked them once.
     */
    fun naming(tree: LayerFinished, whole: LayerImageFiles, users: Set<String>, names: List<Regex>): List<String> {
        fun named(text: String) = names.any { it.containsMatchIn(text) }
        return (whole.changed - users).sorted().filter { path ->
            if (archives.any(path::endsWith)) code(whole.file(path), Regex(".*\\.(dex|so)")).any(::named)
            else whole.files.getValue(path).length < LIMIT && String(tree.bytes(path), Charsets.ISO_8859_1).let { text -> (text.startsWith("\u007fELF") || native.any(path.lowercase()::endsWith)) && named(text) }
        }
    }

    /** A file with permissions that is new or changed has to be about packages that are there. Otherwise it gives nothing, and nobody hears of it. */
    fun grants(tree: LayerFinished, whole: LayerImageFiles, named: (String) -> String?): List<String> {
        val packages = tree.paths.filter { (path, sight) -> sight == LayerSight.FILE && appPlace.matches(path) }.keys.mapNotNull { try { named(it) } catch (_: LayerEditRefused) { null } }.toSet() + "android"
        return whole.changed.filter(grantPlace::matches).sorted().flatMap { path ->
            val root = layerXml(path, tree.bytes(path))
            listOf("exception", "privapp-permissions", "signature-permissions").flatMap { tag -> root.getElementsByTagName(tag).let { all -> (0 until all.length).map { all.item(it).attributes.getNamedItem("package")?.nodeValue.orEmpty() } } }
                .filter { it.isNotEmpty() && it !in packages }.map { "$path is about $it, which is not in the image" }
        }
    }
}
