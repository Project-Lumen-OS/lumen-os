// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.SAXException

/** What the manifest of an app declares. [name] is for a message. */
internal class AppManifest(name: String, bytes: ByteArray) {
    /** An activity, a service, a receiver or a provider: the class [type], who may use it, and for a provider its [authorities]. */
    class Component(val type: String, val permission: String?, val authorities: List<String>)

    private val root: Element = try {
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newDocumentBuilder().apply { setErrorHandler(null) }.parse(ByteArrayInputStream(bytes)).documentElement
    } catch (wrong: SAXException) { refuse("$name: ${wrong.message}") }

    val owner: String = root.getAttribute("package")
    private fun Element.children() = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
    private fun Element.word(name: String): String? = getAttributeNS(ANDROID, name).ifEmpty { null }
    private fun full(type: String) = if (type.startsWith(".")) owner + type else if ('.' in type) type else "$owner.$type"

    private val application = root.children().firstOrNull { it.tagName == "application" }
    val components: List<Component> = application?.children().orEmpty().filter { it.tagName in kinds }.map { element ->
        Component(full(element.word("name") ?: refuse("$name: a ${element.tagName} without a name")), element.word("permission"), element.word("authorities")?.split(';').orEmpty())
    }
    /** Every class that Android looks for by its name. */
    val types: List<String> = listOfNotNull(application?.word("name")?.let(::full)) + components.map { it.type } + application?.children().orEmpty().filter { it.tagName == "activity-alias" }.mapNotNull { it.word("targetActivity")?.let(::full) }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
        val kinds = setOf("activity", "service", "receiver", "provider")
    }
}
