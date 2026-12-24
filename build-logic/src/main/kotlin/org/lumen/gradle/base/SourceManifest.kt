// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.base

import java.io.File
import org.gradle.api.GradleException

/**
 * The manifest of the Android sources with every project at one commit. `lumen-lineage-21.xml` names some large projects of
 * Google by a tag, and it cannot be changed, because its digest is a part of the keys of the recorded bases. `tags.tsv`
 * beside it says which commit each of these tags stood for.
 */
object SourceManifest {
    const val TAGS = "lineage/manifests/tags.tsv"
    private val PROJECT = Regex("<project\\b[^>]*>")
    private val NAME = Regex("\\bname=\"([^\"]*)\"")
    private val REVISION = Regex("\\brevision=\"([^\"]*)\"")
    private val COMMIT = Regex("[0-9a-f]{40}")

    fun pinned(root: File): String = pinned(File(root, BaseRecipe.MANIFEST).readText(), File(root, TAGS).readText())

    fun pinned(manifest: String, tags: String): String {
        val rows = tags.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        if (rows.firstOrNull() != listOf("project", "tag", "commit") || rows.any { it.size != 3 }) throw GradleException("$TAGS is not a table of project, tag and commit")
        val open = rows.drop(1).associate { (project, tag, commit) -> project to (tag to commit) }.toMutableMap()
        val text = PROJECT.replace(manifest) { found ->
            val project = found.value
            val name = NAME.find(project)?.groupValues?.get(1)
            val revision = REVISION.find(project)?.groupValues?.get(1)
            if (revision != null && COMMIT.matches(revision)) return@replace project
            val (tag, commit) = open.remove(name) ?: throw GradleException("$TAGS has no commit for the project $name")
            if (tag != revision || !COMMIT.matches(commit)) throw GradleException("$TAGS has $tag at '$commit' for $name, the manifest names $revision")
            // with the tag as upstream, repo gets this one commit without the history of the project
            project.replace("revision=\"$tag\"", "revision=\"$commit\" upstream=\"$tag\"")
        }
        if (open.isNotEmpty()) throw GradleException("$TAGS has projects that the manifest does not name by a tag: ${open.keys.joinToString(", ")}")
        return text
    }
}
