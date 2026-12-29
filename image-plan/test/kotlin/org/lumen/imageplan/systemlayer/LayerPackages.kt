// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// Neutral packages for the checks of the 32-bit editors, made here. No APK of a base or of a build.
/** One element of a manifest with its attributes as name, number of the framework, type, text and value. For a package that somebody has made by hand: a [LayerWord.space], and the text [LayerWord.raw] beside the value. */
internal class LayerTag(val name: String, val attributes: List<LayerWord>, vararg val inside: LayerTag)
internal class LayerWord(val name: String, val id: Int, val type: Int, val text: String?, val data: Int = 0, val space: String? = null, val raw: String? = null)

internal fun layerName(text: String) = LayerWord("name", 0x01010003, 3, text)
internal fun layerFlag(name: String, id: Int, value: Boolean?) = if (value == null) LayerWord(name, id, 1, null, 0x7f010001) else LayerWord(name, id, 0x12, null, if (value) -1 else 0)
internal fun layerFilter(priority: Int?, vararg categories: String) =
    LayerTag("intent-filter", listOfNotNull(priority?.let { LayerWord("priority", 0x0101001c, 0x10, null, it) }), *categories.map { LayerTag("category", listOf(layerName(it))) }.toTypedArray())
internal fun layerPart(kind: String, enabled: List<Boolean?>, vararg filters: LayerTag) = LayerTag(kind, listOf(layerName("x")) + enabled.map { layerFlag("enabled", 0x0101000e, it) }, *filters)
internal fun layerActivity(vararg filters: LayerTag) = layerPart("activity", emptyList(), *filters)
internal fun layerApp(name: String, vararg parts: LayerTag, attributes: List<LayerWord> = emptyList()) =
    LayerTag("manifest", listOf(LayerWord("package", 0, 3, name)), LayerTag("application", attributes, *parts))

internal fun manifest(vararg roots: LayerTag): ByteArray {
    fun all(tag: LayerTag): List<LayerTag> = listOf(tag) + tag.inside.flatMap(::all)
    val ids = roots.flatMap(::all).flatMap { it.attributes }.filter { it.id != 0 }.map { it.id to it.name }.distinct()
    val strings = ids.map { it.second }.toMutableList()
    fun place(text: String): Int = (ids.size until strings.size).firstOrNull { strings[it] == text } ?: strings.size.also { strings += text }
    fun buffer(size: Int, fill: ByteBuffer.() -> Unit): ByteArray = ByteBuffer.allocate(size).order(LITTLE_ENDIAN).apply(fill).array()
    fun chunk(type: Int, header: Int, body: ByteArray) = buffer(8 + body.size) { putShort(type.toShort()); putShort(header.toShort()); putInt(8 + body.size); put(body) }
    fun written(tag: LayerTag): ByteArray = chunk(0x0102, 16, buffer(28 + 20 * tag.attributes.size) {
        putInt(1); putInt(-1); putInt(-1); putInt(place(tag.name))
        putShort(20); putShort(20); putShort(tag.attributes.size.toShort()); repeat(3) { putShort(0) }
        for (attribute in tag.attributes) {
            putInt(attribute.space?.let(::place) ?: -1); putInt(if (attribute.id != 0) ids.indexOf(attribute.id to attribute.name) else place(attribute.name))
            putInt(attribute.raw?.let(::place) ?: -1); putShort(8); put(0); put(attribute.type.toByte()); putInt(attribute.text?.let(::place) ?: attribute.data)
        }
    }) + tag.inside.fold(ByteArray(0)) { bytes, one -> bytes + written(one) } + chunk(0x0103, 16, buffer(16) { putInt(1); putInt(-1); putInt(-1); putInt(place(tag.name)) })
    val tags = roots.fold(ByteArray(0)) { bytes, one -> bytes + written(one) }
    val texts = strings.map { val raw = it.toByteArray(Charsets.UTF_16LE); buffer(4 + raw.size) { putShort(it.length.toShort()); put(raw) } }
    val data = texts.fold(ByteArray(0), ByteArray::plus).let { it.copyOf((it.size + 3) / 4 * 4) }
    val pool = chunk(0x0001, 28, buffer(20 + 4 * strings.size + data.size) {
        putInt(strings.size); putInt(0); putInt(0); putInt(28 + 4 * strings.size); putInt(0)
        texts.fold(0) { at, text -> putInt(at); at + text.size }
        put(data)
    })
    return chunk(0x0003, 8, pool + chunk(0x0180, 8, buffer(4 * ids.size) { for (id in ids) putInt(id.first) }) + tags)
}

/** Files of a check, each in a directory of its own. */
internal open class LayerPackages(private val scratch: Path) {
    private var serial = 0

    fun file(name: String, bytes: ByteArray): Path = Files.createDirectory(scratch.resolve("${serial++}")).resolve(name).also { Files.write(it, bytes) }

    fun zip(name: String, vararg entries: Pair<String, ByteArray>, stored: Boolean = false): Path = file(name, ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { out ->
            for ((entry, content) in entries) {
                out.putNextEntry(ZipEntry(entry).apply { if (stored) { method = ZipEntry.STORED; size = content.size.toLong(); crc = CRC32().apply { update(content) }.value } })
                out.write(content); out.closeEntry()
            }
        }
    }.toByteArray())

    fun apk(root: LayerTag): Path = zip("app.apk", "AndroidManifest.xml" to manifest(root))
}
