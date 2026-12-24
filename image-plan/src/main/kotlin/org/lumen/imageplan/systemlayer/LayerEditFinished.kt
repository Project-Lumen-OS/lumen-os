// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.io.IOException
import java.nio.file.Path
import java.util.zip.ZipFile

/** What the finished tree says at its first start. The property files of the device come between those of the image, so the worst of them is assumed. */
internal object LayerEditFinished {
    private const val PRODUCT = LayerPlaces.PRODUCT_PROPS
    private const val LOCALE = "ro.product.locale"
    private const val VERSION = LayerPlaces.VERSION
    private const val ABOUT = LayerPlaces.ABOUT
    /** Android reads these before the ones of the device, and the product file after them. */
    private val before = listOf(LayerPlaces.SYSTEM_PROPS, LayerPlaces.EXTENSION_PROPS)
    /** Zygote reads the last two only without a locale of the product. Still nothing else may set them. */
    private val legacy = listOf("$LOCALE.language", "$LOCALE.region")
    /** What the stock firmware of every model of the vendor sets. */
    private val stock = mapOf("persist.sys.language" to "zh", "persist.sys.country" to "CN", "persist.sys.timezone" to "Asia/Shanghai", LOCALE to "zh-CN")
    private val releaseName = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")
    private val clock = Regex("\\bsettings\\s+put\\s+\\S+\\s+(auto_time|auto_time_zone|time_zone)\\b")
    private val clockDefaults = listOf(Charsets.ISO_8859_1, Charsets.UTF_16LE).map { String("def_auto_time".toByteArray(it), Charsets.ISO_8859_1) }

    /**
     * One line for everything that would change one of the first start [settings]. [texts] are the property files, the .rc files and the
     * scripts by their place below the system directory, [overlays] the overlay packages.
     */
    fun start(settings: ByteArray, texts: Map<String, ByteArray>, overlays: Map<String, Path>): List<String> {
        val problems = mutableListOf<String>()
        val block = lines(settings).dropLastWhile { it.isEmpty() }
        val wanted = mutableMapOf<String, String>().also { load(it, block) }
        layerDemand(wanted.isNotEmpty()) { "first start: no setting" }
        val keys = (wanted.keys + legacy).toList()
        val product = lines(texts[PRODUCT] ?: layerRefuse("first start: no $PRODUCT")).let { if (it.last().isEmpty()) it.dropLast(1) else it }
        val places = (0..product.size - block.size).filter { product.subList(it, it + block.size) == block }
        val at = places.singleOrNull()
        if (at == null) problems += "$PRODUCT: the settings are there ${places.size} times as one block"
        for ((index, line) in product.withIndex()) {
            if (key(line) in keys && (at == null || index !in at until at + block.size)) problems += "$PRODUCT:${index + 1} sets ${key(line)} outside of the block"
            if (line.trim().startsWith("import ") && index > (at ?: -1)) problems += "$PRODUCT:${index + 1} imports another file after the block"
        }

        fun resolved(device: Map<String, String>): Map<String, String> {
            val all = mutableMapOf<String, String>()
            for (path in before) texts[path]?.let { load(all, lines(it)) }
            return all.also { it += device; load(it, product) }
        }
        val worst = resolved(keys.associateWith { stock[it] ?: "vendor-value" })
        for ((key, value) in wanted) if (worst[key] != value) problems += "$key becomes ${worst[key]}, not $value"
        for (all in listOf(resolved(stock), worst)) locale(all).let { if (it != wanted[LOCALE]) problems += "the system starts with the locale $it, not ${wanted[LOCALE]}" }

        val setting = Regex("\\bsetprop\\s+(${keys.joinToString("|") { Regex.escape(it) }})(?=\\s|\\z)\\s*(\\S*)")
        for ((path, bytes) in texts.toSortedMap()) if (path.endsWith(".rc") || path.endsWith(".sh")) for ((index, raw) in lines(bytes).withIndex()) {
            val line = raw.trim()
            if (line.startsWith("#")) continue
            for (found in setting.findAll(line)) {
                val (key, value) = found.destructured
                // An empty value clears it. A ro. key of the block is set before any script runs, and nobody can set it twice.
                if (value != "\"\"" && value != "''" && !(key in wanted && key.startsWith("ro."))) problems += "$path:${index + 1} sets $key"
            }
            if (clock.containsMatchIn(line)) problems += "$path:${index + 1} writes the automatic time settings"
        }
        for ((path, file) in overlays.toSortedMap()) {
            val resources = try {
                ZipFile(file.toFile()).use { zip -> zip.getEntry("resources.arsc")?.let { entry -> zip.getInputStream(entry).use { it.readAllBytes() } } }
            } catch (_: IOException) {
                problems += "$path: not a readable package"
                continue
            }
            val names = resources?.toString(Charsets.ISO_8859_1).orEmpty()
            if (clockDefaults.any { it in names }) problems += "$path: changes the default of the automatic time"
        }
        return problems
    }

    /** The row of the settings app shows the release name and the maintainer. Later lines and the product file win. */
    fun about(system: ByteArray, product: ByteArray): List<String> {
        val all = mutableMapOf<String, String>()
        for (file in listOf(system, product)) for (line in lines(file)) line.trim().takeIf { '=' in it && !it.startsWith("#") }?.let { all[it.substringBefore('=')] = it.substringAfter('=') }
        val version = all[VERSION].orEmpty()
        return if (releaseName.matches(version) && all[ABOUT] == "$version (kmuradoff)") emptyList() else listOf("$ABOUT is ${all[ABOUT]}, the release name is $version")
    }

    private fun lines(file: ByteArray): List<String> = file.decodeToString().split('\n')

    private fun key(line: String): String? = line.trim().takeIf { !it.startsWith("#") && !it.startsWith("import ") && '=' in it }?.substringBefore('=')?.trim()

    private fun load(all: MutableMap<String, String>, lines: List<String>) {
        for (line in lines) key(line)?.let { all[it] = line.trim().substringAfter('=').trim() }
    }

    /** As AndroidRuntime of Android 14 reads it. */
    private fun locale(all: Map<String, String>): String {
        fun known(key: String) = all[key]?.takeIf { it.isNotEmpty() }
        return known("persist.sys.locale") ?: known("persist.sys.language")?.let { listOfNotNull(it, known("persist.sys.country"), known("persist.sys.localevar")).joinToString("-") }
            ?: known(LOCALE) ?: "${known(legacy[0]) ?: "en"}-${known(legacy[1]) ?: "US"}"
    }
}
