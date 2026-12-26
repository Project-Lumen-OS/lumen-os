// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.charset.Charset
import java.nio.file.Path
import java.util.zip.CRC32
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import org.lumen.imageplan.PackageIdentity
import org.w3c.dom.Element
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

/** The first element of a document. */
internal fun layerXml(place: String, file: ByteArray): Element {
    val parser = DocumentBuilderFactory.newInstance().apply { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }.newDocumentBuilder()
    // The default handler prints to the log of the build.
    parser.setErrorHandler(DefaultHandler())
    return try {
        parser.parse(file.inputStream()).documentElement
    } catch (_: SAXException) {
        layerRefuse("no readable XML in ${place.substringAfterLast('/')}")
    } catch (_: IOException) {
        layerRefuse("no readable XML in ${place.substringAfterLast('/')}")
    }
}

/** The allow lists of privileged apps, as Android 14 reads them: every partition has its own. */
internal object LayerEditApps {
    private const val NAME = 0x01010003
    private const val LEVEL = 0x01010009
    private const val PRIVILEGED = 0x10
    private const val DENIED = "deny-permission"
    private const val SIGNATURE_OR_SYSTEM = 3
    private val word = Regex("[A-Za-z0-9_.]+")
    private val partitions = listOf("system", "product", "system_ext")
    private val appPlace = Regex("(?:system/)?(?:(product|system_ext)/)?priv-app/[^/]+/[^/]+\\.apk")
    private val listPlace = Regex("(?:system/)?(?:(product|system_ext)/)?etc/(sysconfig|permissions)/[^/]+\\.xml")

    private const val HEAD = """<?xml version="1.0" encoding="utf-8"?>
<!-- Lumen OS: /system/etc/permissions/privapp-permissions-lumen.xml (0644, root:root, system_file), made
     by LayerEditApps of image-plan: every privileged permission (framework-res) that the manifest of
     this tree's own app in /system/priv-app requests. The image build writes it: do not edit. -->
<permissions>
"""

    private class App(val name: String, val requested: Set<String>)

    fun privileged(frameworkRes: Path): Set<String> {
        val found = sortedSetOf<String>()
        LayerManifest.read(frameworkRes) { element ->
            if (element.name == "permission") {
                val level = element.number(LEVEL, "protectionLevel") ?: 0
                if (level and PRIVILEGED != 0 || level and 0xf == SIGNATURE_OR_SYSTEM) found += element.word(NAME, "name")
            }
        }
        layerDemand(found.isNotEmpty()) { "${frameworkRes.fileName}: defines no privileged permission" }
        return found
    }

    fun list(apps: Map<String, Path>, privileged: Set<String>, denied: Map<String, Set<String>>): ByteArray {
        val own = placed(apps, appPlace)
        layerDemand(own.isNotEmpty()) { "allow list: no privileged app" }
        val rows = sortedMapOf<String, MutableSet<String>>()
        for ((place, partition, file) in own) {
            layerDemand(partition == partitions.first()) { "allow list: $place is not in the system partition" }
            val app = app(file)
            val missing = (app.requested intersect privileged) - denied[app.name].orEmpty()
            if (missing.isNotEmpty()) rows.getOrPut(app.name) { sortedSetOf() } += missing
        }
        return buildString {
            append(HEAD)
            for ((app, permissions) in rows) {
                append("    <privapp-permissions package=\"$app\">\n")
                for (permission in permissions) append("        <permission name=\"$permission\"/>\n")
                append("    </privapp-permissions>\n")
            }
            append("</permissions>\n")
        }.encodeToByteArray()
    }

    fun denied(lists: Map<String, ByteArray>): Map<String, Set<String>> {
        val rows = mutableMapOf<String, MutableMap<String, String>>()
        for ((place, partition, file) in placed(lists, listPlace)) if (partition == partitions.first()) read(place, file, rows)
        return rows.mapValues { (_, answers) -> answers.filterValues { it == DENIED }.keys }.filterValues { it.isNotEmpty() }
    }

    fun missing(apps: Map<String, Path>, lists: Map<String, ByteArray>, privileged: Set<String>): List<String> {
        val problems = mutableListOf<String>()
        fun attempt(place: String, action: () -> Unit) = try {
            action()
        } catch (e: LayerEditRefused) {
            problems += "$place: ${e.message}"
        }
        val rows = partitions.associateWith { mutableMapOf<String, MutableMap<String, String>>() }
        for ((place, partition, file) in placed(lists, listPlace)) attempt(place) { read(place, file, rows.getValue(partition)) }
        for ((place, partition, file) in placed(apps, appPlace)) attempt(place) {
            val app = app(file)
            val open = (app.requested intersect privileged) - rows.getValue(partition)[app.name]?.keys.orEmpty()
            layerDemand(open.isEmpty()) { "${app.name} has no answer in the lists of $partition for ${open.sorted().joinToString()}" }
        }
        return problems
    }

    private data class Placed<T>(val place: String, val partition: String, val file: T)

    /** The files of one kind in the order of their partitions. Of two answers in one partition the first counts, sysconfig before permissions. */
    private fun <T> placed(files: Map<String, T>, shape: Regex): List<Placed<T>> = files.mapNotNull { (place, file) ->
        shape.matchEntire(place)?.let { Placed(place, it.groupValues[1].ifEmpty { partitions.first() }, file) }
    }.sortedWith(compareBy({ partitions.indexOf(it.partition) }, { "/sysconfig/" !in it.place }, { it.place }))

    /** Adds the answers of one list: package, permission, and whether it is given or denied. */
    private fun read(place: String, file: ByteArray, rows: MutableMap<String, MutableMap<String, String>>) {
        val packages = layerXml(place, file).getElementsByTagName("privapp-permissions")
        for (one in (0 until packages.length).map { packages.item(it) as Element }) {
            val answers = rows.getOrPut(one.getAttribute("package")) { mutableMapOf() }
            for (child in generateSequence(one.firstChild) { it.nextSibling }.filterIsInstance<Element>())
                if (child.tagName == "permission" || child.tagName == DENIED) answers.putIfAbsent(child.getAttribute("name"), child.tagName)
        }
    }

    private fun app(file: Path): App {
        var name: String? = null
        val requested = mutableSetOf<String>()
        LayerManifest.read(file) { element ->
            when (element.name) {
                "manifest" -> if (name == null) name = element.word(0, "package")
                "uses-permission", "uses-permission-sdk-23" -> requested += element.word(NAME, "name")
            }
        }
        return App(name ?: layerRefuse("${file.fileName}: no package name"), requested)
    }

    /** Names go into a list that a device reads at boot, so a damaged one is no name. */
    private fun LayerManifest.Tag.word(id: Int, plain: String): String =
        text(id, plain)?.takeIf(word::matches) ?: layerRefuse("a $name without a sound $plain")
}

/**
 * The elements of the binary AndroidManifest.xml of a package. No other part of the package is read, and every place in the
 * document is checked against the chunk that it lies in.
 */
internal object LayerManifest {
    private const val LIMIT = 8 shl 20
    private const val TEXT = 0x03
    private const val DECIMAL = 0x10
    private const val HEXADECIMAL = 0x11
    private const val BOOLEAN = 0x12
    private const val VERSION_CODE = 0x0101021b
    private const val VERSION_NAME = 0x0101021c
    private const val LEAST = 0x0101020c

    /** What the package says about itself. Null for an archive without a manifest, as the neutral packages of the checks are. No pinned package is one. */
    fun identity(apk: Path): PackageIdentity? {
        val there = try { ZipFile(apk.toFile()).use { zip -> zip.getEntry("AndroidManifest.xml") != null } } catch (_: IOException) { layerRefuse("${apk.fileName}: not a readable package") }
        if (!there) return null
        var found: PackageIdentity? = null
        read(apk) { tag ->
            if (tag.depth == 0 && tag.name == "manifest") found = PackageIdentity(tag.text(0, "package") ?: layerRefuse("no package name"), tag.number(VERSION_CODE, "versionCode"), tag.text(VERSION_NAME, "versionName"))
        }
        return found ?: layerRefuse("${apk.fileName}: no package name")
    }

    /** The oldest Android that a package is for, out of its [manifest]. Null if it does not say so, which means the first one. */
    fun least(manifest: ByteArray): Int? {
        var found: Int? = null
        read(manifest) { tag -> if (tag.name == "uses-sdk") found = tag.number(LEAST, "minSdkVersion") }
        return found
    }

    /** Every tag of a [manifest] that was taken out of its package already. */
    fun read(manifest: ByteArray, visit: (Tag) -> Unit) = try { parse(manifest, visit) } catch (_: IndexOutOfBoundsException) { layerRefuse("damaged manifest") }

    fun read(apk: Path, visit: (Tag) -> Unit) = try {
        parse(entry(apk), visit)
    } catch (e: LayerEditRefused) {
        layerRefuse("${apk.fileName}: ${e.message}")
    } catch (_: IndexOutOfBoundsException) {
        layerRefuse("${apk.fileName}: damaged manifest")
    } catch (_: IOException) {
        layerRefuse("${apk.fileName}: not a readable package")
    }

    private fun entry(apk: Path): ByteArray = ZipFile(apk.toFile()).use { zip ->
        val entry = zip.entries().asSequence().filter { it.name == "AndroidManifest.xml" }.toList().singleOrNull() ?: layerRefuse("not one manifest")
        val bytes = zip.getInputStream(entry).use { it.readNBytes(LIMIT + 1) }
        layerDemand(bytes.size <= LIMIT) { "manifest over the limit" }
        layerDemand(CRC32().apply { update(bytes) }.value == entry.crc) { "damaged manifest" }
        bytes
    }

    private fun parse(bytes: ByteArray, visit: (Tag) -> Unit) {
        val document = Chunk(ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN), 0)
        layerDemand(document.type == 0x0003) { "not a binary manifest" }
        var strings: Strings? = null
        var ids: Chunk? = null
        var at = document.header
        var depth = 0
        while (at < document.size) {
            val chunk = document.inner(at)
            when (chunk.type) {
                0x0001 -> strings = Strings(chunk)
                0x0180 -> ids = chunk
                0x0102 -> visit(Tag(chunk, strings ?: layerRefuse("damaged manifest"), ids, depth++))
                0x0103 -> depth--
            }
            at += chunk.size
        }
    }

    /** A part with a header of its own. Nothing outside of it can be read through it. */
    class Chunk(from: ByteBuffer, start: Int) {
        val type = from.getShort(start).toInt() and 0xffff
        val header = from.getShort(start + 2).toInt() and 0xffff
        val size = from.getInt(start + 4)
        private val data: ByteBuffer

        init {
            layerDemand(header >= 8 && size >= header) { "damaged manifest" }
            data = from.slice(start, size).order(LITTLE_ENDIAN)
        }

        fun byte(at: Int) = data.get(at).toInt() and 0xff
        fun short(at: Int) = data.getShort(at).toInt() and 0xffff
        fun int(at: Int) = data.getInt(at)
        fun inner(at: Int) = Chunk(data, at)
        fun text(at: Int, length: Int, form: Charset): String = form.newDecoder().decode(data.slice(at, length)).toString()
    }

    class Strings(private val pool: Chunk) {
        private val count = pool.int(8)
        private val short = pool.int(16) and 0x100 != 0
        private val start = pool.int(20)

        init {
            layerDemand(count in 0..(pool.size - pool.header) / 4) { "damaged manifest" }
        }

        operator fun get(index: Int): String {
            layerDemand(index in 0 until count) { "damaged manifest" }
            var at = start + pool.int(pool.header + 4 * index)
            // In UTF-8 the length in characters comes first, then the one in bytes. A set high bit adds a second part.
            if (short) {
                at += if (pool.byte(at) and 0x80 != 0) 2 else 1
                var length = pool.byte(at++)
                if (length and 0x80 != 0) length = (length and 0x7f shl 8) or pool.byte(at++)
                return pool.text(at, length, Charsets.UTF_8)
            }
            var length = pool.short(at)
            at += 2
            if (length and 0x8000 != 0) {
                length = (length and 0x7fff shl 16) or pool.short(at)
                at += 2
            }
            return pool.text(at, 2 * length, Charsets.UTF_16LE)
        }
    }

    /** One start tag, [depth] tags below the root. An attribute of the framework is known by its number, one without a number by its name. */
    class Tag(private val chunk: Chunk, private val strings: Strings, private val ids: Chunk?, val depth: Int) {
        private val first = chunk.header + chunk.short(chunk.header + 8)
        private val width = chunk.short(chunk.header + 10)
        private val count = chunk.short(chunk.header + 12)
        val name = strings[chunk.int(chunk.header + 4)]

        init {
            layerDemand(count == 0 || width >= 20) { "damaged manifest" }
        }

        private fun find(id: Int, plain: String): Int? = (0 until count).map { first + it * width }.firstOrNull { at ->
            val index = chunk.int(at + 4)
            val number = ids?.takeIf { index in 0 until (it.size - it.header) / 4 }?.run { int(header + 4 * index) } ?: 0
            if (number != 0) number == id else strings[index] == plain
        }

        fun text(id: Int, plain: String): String? = find(id, plain)?.takeIf { chunk.byte(it + 15) == TEXT }?.let { strings[chunk.int(it + 16)] }

        /** Yes or no. A value that only the resources of the package know counts as yes. */
        fun flag(id: Int, plain: String): Boolean? = find(id, plain)?.let { chunk.byte(it + 15) != BOOLEAN || chunk.int(it + 16) != 0 }

        fun number(id: Int, plain: String): Int? = find(id, plain)?.let {
            layerDemand(chunk.byte(it + 15) in setOf(DECIMAL, HEXADECIMAL)) { "$plain is no number" }
            chunk.int(it + 16)
        }
    }
}
