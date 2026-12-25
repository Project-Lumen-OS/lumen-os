// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

/**
 * The manifest of an app whose optional parts bring entries of their own. Such a part has the file `manifest/<name>.xml`, a manifest with nothing but what it adds: the
 * tags of its `<application>` go to the end of the application, and all others to the end of the manifest. A fragment changes nothing that is there: a second component
 * or permission with a name that another one has is refused.
 */
internal object ManifestParts {
    const val PLACE = "manifest/"

    private val whole = Regex("<manifest\\b[^>]*>(.*)</manifest>\\s*$", RegexOption.DOT_MATCHES_ALL)
    private val application = Regex("[ \\t]*<application>\\n?(.*?)[ \\t]*</application>\\n?", RegexOption.DOT_MATCHES_ALL)
    private val declared = Regex("<(activity|activity-alias|service|receiver|provider|permission)\\s[^>]*?android:name=\"([^\"]+)\"")
    private val note = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)

    /** [manifest] with the [fragments], by their names, in their order. */
    fun join(manifest: String, fragments: Map<String, String>): String = fragments.entries.fold(manifest) { text, (name, fragment) ->
        val own = whole.find(fragment)?.groupValues?.get(1) ?: refuse("$name: no manifest")
        val inside = application.findAll(own).toList()
        if (inside.size > 1) refuse("$name: more than one application")
        val rest = application.replace(own, "")
        if ("<application" in rest) refuse("$name: its application is the plain tag, what belongs to all of the app is said by the app")
        text.before("</application>", inside.singleOrNull()?.groupValues?.get(1).orEmpty(), name).before("</manifest>", rest.trim('\n').ifBlank { "" }, name)
    }.also { made ->
        val names = declared.findAll(note.replace(made, "")).map { it.groupValues[1] to it.groupValues[2] }.toList()
        names.groupBy { it }.filterValues { it.size > 1 }.keys.firstOrNull()?.let { (tag, name) -> refuse("the $tag $name is declared twice, in the manifest and in ${fragments.keys.joinToString(" or ")}") }
    }

    /** With the lines of [more] before the line of the last [end]. */
    private fun String.before(end: String, more: String, name: String): String {
        if (more.isBlank()) return this
        val at = lastIndexOf(end).also { if (it < 0) refuse("$name: the manifest of the app has no $end") }
        val line = lastIndexOf('\n', at) + 1
        val place = if (substring(line, at).isBlank()) line else at
        return substring(0, place) + more.trimEnd('\n') + "\n" + substring(place)
    }
}
