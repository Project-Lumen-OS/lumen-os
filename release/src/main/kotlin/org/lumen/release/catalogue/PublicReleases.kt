// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.flag
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.largeio.LargeFileRange
import org.lumen.imageplan.paxreader.PaxReaderSource
import org.lumen.imageplan.pretty
import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.texts
import org.lumen.release.publish.GitHub
import org.lumen.release.publish.HubRelease

/** The releases on GitHub. What an image has inside stays in the file [memory] under the digest of the image, so each one is asked once. */
class PublicReleases(private val hub: GitHub, private val memory: Path) : Published {
    private val known: MutableMap<String, ImageFacts> = if (!Files.isRegularFile(memory)) linkedMapOf() else readJsonObject(Files.readAllBytes(memory)).asMap().mapValuesTo(linkedMapOf()) { (_, said) ->
        (said as JsonObject).let { ImageFacts(it.flag("installer"), it.flag("reads_stock"), it.texts("models")) }
    }

    override fun releases(): List<HubRelease> = hub.releases()
    override fun file(tag: String, name: String): ByteArray? = hub.file(tag, name)
    override fun source(tag: String, path: String): ByteArray? = hub.source(tag, path)
    override fun look(tag: String, image: String, size: Long, sha256: String): ImageFacts? = known[sha256] ?: factsOf(FarImage(size) { at, count -> hub.part(tag, image, at, count) })?.also {
        known[sha256] = it
        Files.createDirectories(memory.parent)
        Files.writeString(memory, jsonObject(known.mapValues { (_, facts) -> mapOf("installer" to facts.installer, "reads_stock" to facts.readsStock, "models" to facts.models) }).pretty(1) + "\n")
    }
}

/** An image on a server, which gives out any [part] of it. What lies near the last question is there already. */
private class FarImage(override val size: Long, private val part: (Long, Int) -> ByteArray) : PaxReaderSource {
    private var window = ByteArray(0)
    private var from = 0L

    override fun bytes(start: Long, count: Int): ByteArray {
        require(start >= 0 && start + count <= size) { "$start+$count is not in the image" }
        if (start < from || start + count > from + window.size) {
            from = start / WINDOW * WINDOW
            window = part(from, minOf(size - from, maxOf(WINDOW, start + count - from)).toInt())
        }
        return (start - from).toInt().let { window.copyOfRange(it, it + count) }
    }

    override fun cluster(start: Long, count: Int) = bytes(start, count)
    override fun isZero(start: Long, end: Long) = bytes(start, (end - start).toInt()).all { it.toInt() == 0 }
    override fun sha256(ranges: List<LargeFileRange>) = throw UnsupportedOperationException("nobody reads all of an image that is far away")

    private companion object { const val WINDOW = 1L shl 16 }
}
