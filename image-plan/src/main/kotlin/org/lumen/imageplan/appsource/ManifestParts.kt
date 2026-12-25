// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

/**
 * The manifest of an app out of its own one and the fragments of what it is made of. A module, a part or an adapter has the file `manifest/<name>.xml`, a manifest with
 * nothing but what it adds: the tags of its `<application>` go to the end of the application, and all others to the end of the manifest. The own components of the app
 * stay in front, then come the fragments by their names.
 *
 * A fragment changes nothing that is there. A second component or permission with a name that another one has is refused. Only `<uses-permission>` and `<uses-feature>`
 * may be said again, because two modules can need the same one: with the same words it is there once, with other ones it is refused. `${applicationId}` in a fragment
 * is the package of the app, for the authority of a provider that every app has for itself.
 */
internal object ManifestParts {
    const val PLACE = "manifest/"
    private const val OWNER = "\${applicationId}"

    private val whole = Regex("<manifest\\b[^>]*>(.*)</manifest>\\s*$", RegexOption.DOT_MATCHES_ALL)
    private val application = Regex("[ \\t]*<application>\\n?(.*?)[ \\t]*</application>\\n?", RegexOption.DOT_MATCHES_ALL)
    private val declared = Regex("<(activity|activity-alias|service|receiver|provider|permission)\\s[^>]*?android:name=\"([^\"]+)\"")
    private val asked = Regex("[ \\t]*<(uses-permission|uses-feature)\\s([^>]*?)\\s*/>[ \\t]*\\n?")
    private val attribute = Regex("[\\w:]+=\"[^\"]*\"")
    private val note = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val owner = Regex("<manifest\\b[^>]*?\\bpackage=\"([^\"]+)\"", RegexOption.DOT_MATCHES_ALL)

    /** [manifest] with the [fragments], by their names, in their order. */
    fun join(manifest: String, fragments: Map<String, String>): String {
        val app = owner.find(note.replace(manifest, ""))?.groupValues?.get(1).orEmpty()
        return fragments.entries.fold(manifest) { text, (name, fragment) ->
            val own = whole.find(fragment)?.groupValues?.get(1)?.replace(OWNER, app) ?: refuse("$name: no manifest")
            val inside = application.findAll(own).toList()
            if (inside.size > 1) refuse("$name: more than one application")
            val rest = application.replace(own, "")
            if ("<application" in rest) refuse("$name: its application is the plain tag, what belongs to all of the app is said by the app")
            text.before("</application>", inside.singleOrNull()?.groupValues?.get(1).orEmpty(), name).before("</manifest>", unsaid(text, rest, name).trim('\n').ifBlank { "" }, name)
        }.also { made ->
            val names = declared.findAll(note.replace(made, "")).map { it.groupValues[1] to it.groupValues[2].let { type -> if (type.startsWith(".")) app + type else type } }.toList()
            names.groupBy { it }.filterValues { it.size > 1 }.keys.firstOrNull()?.let { (tag, name) -> refuse("the $tag $name is declared twice, in the manifest and in ${fragments.keys.joinToString(" or ")}") }
        }
    }

    /** What an entry says, whatever the order of its words: its tag with its name, and all of its words. */
    private fun MatchResult.said(): Pair<String, Set<String>> = attribute.findAll(groupValues[2]).map { it.value }.toSet().let { words -> "${groupValues[1]} ${words.firstOrNull { it.startsWith("android:name=") }}" to words }

    /** [more] without the permissions and features that [text] asks for already. */
    private fun unsaid(text: String, more: String, name: String): String {
        val there = asked.findAll(note.replace(text, "")).associate { it.said() }
        return asked.replace(more) { entry ->
            val (what, words) = entry.said()
            when (there[what]) {
                null -> entry.value
                words -> ""
                else -> refuse("$name: $what is asked for with other words than before")
            }
        }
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
