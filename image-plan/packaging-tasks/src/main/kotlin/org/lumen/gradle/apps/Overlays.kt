// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

/**
 * What two overlays have to be when they are finished. Their sources look right in every one of these cases: aapt2 leaves out a value that it takes for a copy of another one, and
 * Android says nothing about an overlay that changes nothing. The arguments are what aapt2 says about the package, its resources and its manifest.
 */
internal object Overlays {
    private const val INSTALLER = "LumenPackageInstallerOverlay"
    private const val SYSTEM_UI = "LumenSystemUIOverlay"
    val asked = setOf(INSTALLER, SYSTEM_UI)

    fun faults(app: String, resources: String, manifest: String): List<String> {
        val values = values(resources)
        fun target(wanted: String) = if (manifest.lines().any { ":targetPackage(" in it && "=\"$wanted\"" in it }) emptyList() else listOf("it is no overlay of $wanted")
        return when (app) {
            INSTALLER -> target("com.android.packageinstaller") +
                // On a television the dialogs have a look of their own, by day and by night.
                listOf("Theme.AlertDialogActivity", "Theme.AlertDialogActivity.NoActionBar").flatMap { style ->
                    listOf("television", "television-night").filter { kind -> values["style/$style"].orEmpty().none { it.startsWith("($kind) (style)") } }.map { "its $style has nothing for $it. aapt2 has taken it for a copy, or it is not there" }
                } +
                // The base makes an overlay of this app by itself, with the priority 1.
                (if ((priority.find(manifest)?.groupValues?.get(1)?.toInt() ?: 0) > 1) emptyList() else listOf("its priority is not above 1, so the overlay of the base wins")) +
                values.keys.filter { it.startsWith("string/") }.map { "it has the text $it, and the installer has its own in every language" }
            SYSTEM_UI -> target("com.android.systemui") +
                // The picture under the volume panel would go through the graphics processor and blink. 21 is right and in the middle. A place that names the start or the end changes sides with the direction of writing.
                mapOf("bool/config_volumeDialogUseBackgroundBlur" to "() false", "integer/volume_dialog_gravity" to "() 21").let { wanted ->
                    wanted.filter { (name, value) -> values[name] != listOf(value) }.map { (name, value) -> "its $name is ${values[name]?.joinToString(" and ") ?: "missing"}, not $value" } + (values.keys - wanted.keys).map { "it changes $it too" }
                }
            else -> emptyList()
        }
    }

    /** Each resource with its values, as `(television) (style) size=2`. */
    private fun values(resources: String): Map<String, List<String>> {
        val found = linkedMapOf<String, MutableList<String>>()
        var own: MutableList<String>? = null
        for (line in resources.lines().map(String::trim)) {
            val name = resource.matchEntire(line)?.groupValues?.get(1)
            if (name != null) own = found.getOrPut(name) { mutableListOf() } else if (line.startsWith("(")) own?.add(line)
        }
        return found
    }

    private val resource = Regex("resource 0x[0-9a-f]+ (\\S+)(?: .*)?")
    private val priority = Regex(":priority\\(0x[0-9a-f]+\\)=(\\d+)")
}
