// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.io.IOException
import java.nio.file.Path
import javax.xml.parsers.DocumentBuilderFactory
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
