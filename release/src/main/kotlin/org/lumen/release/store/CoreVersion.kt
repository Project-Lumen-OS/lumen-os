// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import org.lumen.models.Model

/** The version of the Lumen Core of one model in one tree, and the [file] that says it: the line `version` of its nearest LumenProjector.layers, or else the manifest of its adapter. */
internal data class CoreVersion(val file: String, val code: Int, val name: String) {
    /** The [text] of that file with the next version: one more in the code, and in the last number of the name. */
    fun raised(text: String): String {
        require(Regex("[0-9]+(\\.[0-9]+)+").matches(name)) { "$file: nobody can count on from $name" }
        val next = CoreVersion(file, code + 1, name.substringBeforeLast('.') + "." + (name.substringAfterLast('.').toInt() + 1))
        fun one(old: String, new: String) = { said: String -> require(said.split(old).size == 2) { "$file has not the one $old" }; said.replace(old, new) }
        val line = LINE.find(text)
        return if (line != null) one(line.value, line.value.removeSuffix("$code $name") + "${next.code} ${next.name}")(text)
            else one("android:versionName=\"$name\"", "android:versionName=\"${next.name}\"")(one("android:versionCode=\"$code\"", "android:versionCode=\"${next.code}\"")(text))
    }

    companion object {
        private const val APP = "app/LumenProjector.layers"
        private val LINE = Regex("(?m)^version +([0-9]+) ([0-9.]+)$")
        private val MANIFEST = Regex("(?m)^file +(\\S+) AndroidManifest\\.xml$")
        private val BASE = Regex("(?m)^base +(\\S+)$")

        /** Null if the tree that [read] gives does not say it there. An older one had the number elsewhere, and nobody guesses. */
        fun of(model: Model, read: (String) -> String?): CoreVersion? {
            val (file, layers) = (listOf("devices/${model.id}") + model.families.map { it.path }).firstNotNullOfOrNull { folder -> read("$folder/$APP")?.let { "$folder/$APP" to it } } ?: return null
            LINE.find(layers)?.destructured?.let { (code, name) -> return CoreVersion(file, code.toInt(), name) }
            return (MANIFEST.findAll(layers).map { it.groupValues[1] } + BASE.findAll(layers).map { "${it.groupValues[1]}/AndroidManifest.xml" }).firstNotNullOfOrNull { place ->
                val text = read(place) ?: return@firstNotNullOfOrNull null
                val (code, name) = listOf("versionCode=\"([0-9]+)\"", "versionName=\"([^\"]+)\"").map { Regex("android:$it").find(text)?.groupValues?.get(1) ?: return@firstNotNullOfOrNull null }
                CoreVersion(place, code.toInt(), name)
            }
        }
    }
}
