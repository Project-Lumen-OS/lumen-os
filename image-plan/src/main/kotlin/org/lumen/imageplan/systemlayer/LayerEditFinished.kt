// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.io.IOException
import java.nio.file.Path
import java.util.zip.ZipFile
import org.lumen.imageplan.imagepolicy.PropertyFile

/** What the finished tree says at its first start. The property files of the device come between those of the image, so the worst of them is assumed. */
internal object LayerEditFinished {
    private const val PRODUCT = LayerPlaces.PRODUCT_PROPS
    private const val LOCALE = "ro.product.locale"
    /** Android reads these before the ones of the device, and the product file after them. */
    private val before = PropertyFile.order - PRODUCT
    /** Zygote reads the last two only without a locale of the product. Still nothing else may set them. */
    private val legacy = listOf("$LOCALE.language", "$LOCALE.region")
    /** What the stock firmware of every model of the vendor sets. */
    private val stock = mapOf("persist.sys.language" to "zh", "persist.sys.country" to "CN", "persist.sys.timezone" to "Asia/Shanghai", LOCALE to "zh-CN")
    private val clock = Regex("\\bsettings\\s+put\\s+\\S+\\s+(auto_time|auto_time_zone|time_zone)\\b")
    private val clockDefaults = listOf(Charsets.ISO_8859_1, Charsets.UTF_16LE).map { String("def_auto_time".toByteArray(it), Charsets.ISO_8859_1) }

    /**
     * One line for everything that would change one of the first start [settings]. [texts] are the property files, the .rc files and the
     * scripts by their place below the system directory, [overlays] the overlay packages.
     */
    fun start(settings: ByteArray, texts: Map<String, ByteArray>, overlays: Map<String, Path>): List<String> {
        val block = lines(settings).dropLastWhile { it.isEmpty() }
        val wanted = mutableMapOf<String, String>().also { load(it, block) }
        layerDemand(wanted.isNotEmpty()) { "first start: no setting" }
        val keys = (wanted.keys + legacy).toList()
        val product = lines(texts[PRODUCT] ?: layerRefuse("first start: no $PRODUCT")).let { if (it.last().isEmpty()) it.dropLast(1) else it }
        return beside(product, block, keys) + inForce(texts, product, wanted, keys) + scripts(texts, wanted, keys) + clocks(overlays)
    }

    /** The [block] stands in the lines of the [product] file once, no other line there sets one of the [keys], and no import comes behind it. */
    private fun beside(product: List<String>, block: List<String>, keys: List<String>): List<String> {
        val places = (0..product.size - block.size).filter { product.subList(it, it + block.size) == block }
        val own = places.singleOrNull()?.let { it until it + block.size }
        return (if (own == null) listOf("$PRODUCT: the settings are there ${places.size} times as one block") else emptyList()) + product.withIndex().flatMap { (index, line) ->
            val said = PropertyFile.line(index + 1, line)
            listOfNotNull("$PRODUCT:${index + 1} sets ${said?.key} outside of the block".takeIf { said?.value != null && said.key in keys && (own == null || index !in own) },
                "$PRODUCT:${index + 1} imports another file after the block".takeIf { said?.import != null && index > (own?.first ?: -1) })
        }
    }

    /** What the property files leave in force between those of any device, and the locale that the system starts with then. */
    private fun inForce(texts: Map<String, ByteArray>, product: List<String>, wanted: Map<String, String>, keys: List<String>): List<String> {
        fun resolved(device: Map<String, String>): Map<String, String> = mutableMapOf<String, String>().also { all ->
            for (path in before) texts[path]?.let { load(all, lines(it)) }
            all += device
            load(all, product)
        }
        val worst = resolved(keys.associateWith { stock[it] ?: "vendor-value" })
        return wanted.filter { (key, value) -> worst[key] != value }.map { (key, value) -> "$key becomes ${worst[key]}, not $value" } +
            listOf(resolved(stock), worst).map(::locale).filter { it != wanted[LOCALE] }.map { "the system starts with the locale $it, not ${wanted[LOCALE]}" }
    }

    /** No init file and no script sets one of the [keys] or the automatic time. */
    private fun scripts(texts: Map<String, ByteArray>, wanted: Map<String, String>, keys: List<String>): List<String> {
        val setting = Regex("\\bsetprop\\s+(${keys.joinToString("|") { Regex.escape(it) }})(?=\\s|\\z)\\s*(\\S*)")
        // An empty value clears it. A ro. key of the block is set before any script runs, and nobody can set it twice.
        fun harmless(key: String, value: String) = value == "\"\"" || value == "''" || key in wanted && key.startsWith("ro.")
        return texts.toSortedMap().filterKeys { it.endsWith(".rc") || it.endsWith(".sh") }.flatMap { (path, bytes) ->
            lines(bytes).withIndex().filterNot { it.value.trim().startsWith("#") }.flatMap { (index, line) ->
                setting.findAll(line).map { it.destructured }.filterNot { (key, value) -> harmless(key, value) }.map { (key) -> "$path:${index + 1} sets $key" }.toList() +
                    listOfNotNull("$path:${index + 1} writes the automatic time settings".takeIf { clock.containsMatchIn(line) })
            }
        }
    }

    /** No overlay package changes the default of the automatic time. */
    private fun clocks(overlays: Map<String, Path>): List<String> = overlays.toSortedMap().mapNotNull { (path, file) ->
        try {
            val names = ZipFile(file.toFile()).use { zip -> zip.getEntry("resources.arsc")?.let { entry -> zip.getInputStream(entry).use { String(it.readAllBytes(), Charsets.ISO_8859_1) } } }.orEmpty()
            "$path: changes the default of the automatic time".takeIf { clockDefaults.any { it in names } }
        } catch (_: IOException) { "$path: not a readable package" }
    }

    private fun lines(file: ByteArray): List<String> = file.decodeToString().split('\n')

    private fun load(all: MutableMap<String, String>, lines: List<String>) {
        for (line in lines) PropertyFile.line(0, line)?.let { said -> said.value?.let { all[said.key] = it } }
    }

    /** As AndroidRuntime of Android 14 reads it. */
    private fun locale(all: Map<String, String>): String {
        fun known(key: String) = all[key]?.takeIf { it.isNotEmpty() }
        return known("persist.sys.locale") ?: known("persist.sys.language")?.let { listOfNotNull(it, known("persist.sys.country"), known("persist.sys.localevar")).joinToString("-") }
            ?: known(LOCALE) ?: "${known(legacy[0]) ?: "en"}-${known(legacy[1]) ?: "US"}"
    }
}
