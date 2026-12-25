// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.charset.CharacterCodingException
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.lumen.imageplan.imagepolicy.PropertyFile

/** Text of the layer or of its base: UTF-8 with plain line feeds. */
internal fun layerText(name: String, bytes: ByteArray): String {
    val text = try {
        bytes.decodeToString(throwOnInvalidSequence = true)
    } catch (_: CharacterCodingException) {
        layerRefuse("$name: not UTF-8")
    }
    layerDemand('\r' !in text) { "$name: a carriage return" }
    return text
}

/** The lines that say something, with their numbers. A comment starts at the first character of its line. */
internal fun layerRows(name: String, bytes: ByteArray): List<Pair<Int, String>> =
    layerText(name, bytes).split('\n').mapIndexed { at, line -> at + 1 to line }.filter { (_, line) -> line.isNotBlank() && !line.startsWith("#") }

internal object LayerEditProps {
    private const val ABOUT = LayerPlaces.ABOUT
    private const val VERSION = LayerPlaces.VERSION
    private const val BUILD_ID = "ro.lumen.build_id"
    private const val SOURCE_COMMIT = "ro.lumen.source_commit"
    private const val SYSTEM = "[system]"
    private const val PRODUCT = "[product]"
    private val sections = mapOf(SYSTEM to LayerPlaces.SYSTEM_PROPS, PRODUCT to LayerPlaces.PRODUCT_PROPS)
    private val keyShape = Regex("[A-Za-z0-9_.-]+")
    private val nameShape = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")

    /** The terms that every edit can name. The last two are filled behind the words of a row. */
    val recorded = listOf(LayerTerm.VERSION_CODE, LayerTerm.VERSION, LayerTerm.BUILD, LayerTerm.SECONDS, LayerTerm.DATE)

    private enum class Verb { SET, ADD, DROP }
    private data class Edit(val verb: Verb, val key: String, val value: String)

    fun build(system: ByteArray, product: ByteArray, inputs: LayerPropInputs): Pair<ByteArray, ByteArray> {
        val main = edits("edits", inputs.edits, inputs)
        val all = main.values.flatten()
        // Both follow from others: the row of the settings app from the release name, the commit from a release build.
        for (key in listOf(ABOUT, SOURCE_COMMIT)) layerDemand(all.none { it.key == key }) { "edits: $key is not set by hand" }
        val name = all.singleOrNull { it.key == VERSION && it.verb != Verb.DROP }?.value ?: layerRefuse("edits: not exactly one $VERSION")
        layerDemand(nameShape.matches(name)) { "edits: $name is no release name" }
        val more = inputs.more.mapIndexed { at, file ->
            edits("more edits ${at + 1}", file, inputs).also { own ->
                for (key in listOf(ABOUT, VERSION, SOURCE_COMMIT, BUILD_ID))
                    layerDemand(own.values.flatten().none { it.key == key }) { "more edits ${at + 1}: $key belongs to the model" }
            }
        }
        fun of(section: String) = main.getValue(section) + (if (section == SYSTEM) listOf(Edit(Verb.SET, ABOUT, shown(name))) else emptyList()) +
            more.flatMap { it.getValue(section) }
        val vendor = pairs("vendor rows", inputs.vendorRows)
        layerDemand(vendor.isNotEmpty()) { "vendor rows: none" }
        layerDemand(inputs.mark.startsWith("#") && '\n' !in inputs.mark) { "mark: not one comment line" }
        val systemLines = lines("system build.prop", system).also { change("system build.prop", it, of(SYSTEM)) }
        val productLines = lines("product build.prop", product).also {
            change("product build.prop", it, of(PRODUCT) + vendor)
            it += inputs.mark
            change("product build.prop", it, pairs("model", inputs.model))
        }
        return bytes(systemLines) to bytes(productLines)
    }

    /** The property files into which an edit file writes [key]. No word is filled in, so it is known without a row. */
    fun places(name: String, file: ByteArray, key: String): Set<String> {
        val found = mutableSetOf<String>()
        var place: String? = null
        for ((_, line) in layerRows(name, file)) if (line in sections) place = sections[line] else if (!line.startsWith("-") && line.removePrefix("+").substringBefore('=') == key) place?.let(found::add)
        return found
    }

    /** The line with the version that the settings app shows. */
    fun about(version: String): String {
        layerDemand(nameShape.matches(version)) { "$version is no release name" }
        return "$ABOUT=${shown(version)}"
    }

    private fun shown(version: String) = "$version (kmuradoff)"

    /** The property file [name] with the public [commit] of a release behind its build id. Nobody else may have written one. */
    fun sourceCommit(name: String, file: ByteArray, commit: String): ByteArray {
        val before = lines(name, file)
        layerDemand(before.none { keyOf(it) == SOURCE_COMMIT }) { "$name: $SOURCE_COMMIT is already there" }
        val at = before.indices.filter { keyOf(before[it]) == BUILD_ID }
        layerDemand(at.size == 1) { "$name: $BUILD_ID is there ${at.size} times, not once" }
        return bytes(before.apply { add(at.single() + 1, "$SOURCE_COMMIT=$commit") })
    }

    /** Whether the property file has a build id. */
    fun hasBuildId(name: String, file: ByteArray) = lines(name, file).any { keyOf(it) == BUILD_ID }

    fun firstStart(product: ByteArray, settings: ByteArray): ByteArray {
        val rows = pairs("first start", settings)
        layerDemand(rows.isNotEmpty()) { "first start: no setting" }
        layerDemand(rows.distinctBy { it.key }.size == rows.size) { "first start: a key is there twice" }
        val block = lines("first start", settings).dropLastWhile { it.isEmpty() }
        val before = lines("product build.prop", product)
        layerDemand(block.first() !in before) { "product build.prop: the first start block is already there" }
        // Zygote reads the last two only without a locale of the product. Still nothing else may set them.
        val keys = rows.map { it.key } + listOf("ro.product.locale.language", "ro.product.locale.region")
        return bytes(before.filter { keyOf(it) !in keys }.dropLastWhile { it.isEmpty() } + block)
    }

    /** KEY=VALUE replaces the one line of the key, +KEY=VALUE adds a new one, -KEY takes the one line away. */
    private fun edits(name: String, file: ByteArray, inputs: LayerPropInputs): Map<String, List<Edit>> {
        val all = sections.mapValues { mutableListOf<Edit>() }
        var section: MutableList<Edit>? = null
        for ((number, raw) in layerRows(name, file)) {
            if (raw in all) {
                section = all[raw]
                continue
            }
            val line = filled("$name line $number", raw, inputs)
            val verb = when (line.first()) { '+' -> Verb.ADD; '-' -> Verb.DROP; else -> Verb.SET }
            val body = if (verb == Verb.SET) line else line.drop(1)
            val key = body.substringBefore('=')
            layerDemand(keyShape.matches(key) && ('=' in body) == (verb != Verb.DROP)) { "$name line $number: bad edit" }
            (section ?: layerRefuse("$name line $number: before $SYSTEM or $PRODUCT")) += Edit(verb, key, body.substringAfter('=', ""))
        }
        return all
    }

    private fun filled(where: String, raw: String, inputs: LayerPropInputs): String {
        var line = raw
        fun fill(word: String, value: () -> String) {
            if ("@$word@" in line) line = line.replace("@$word@", value())
        }
        /** What the edits know without a row. The statistics are a word of the row that starts them. */
        fun stated(term: LayerTerm) = fill(term.spelled(LayerText.EDITS)!!) { LayerWords.recorded(term, inputs.version, inputs.buildId, null) ?: layerRefuse("$where: nobody says what $term is") }
        recorded.take(3).forEach(::stated)
        for ((word, value) in inputs.words) fill(word) { value }
        recorded.drop(3).forEach(::stated)
        layerDemand('@' !in line) { "$where: unknown placeholder" }
        layerDemand('\n' !in line) { "$where: a line break in a value" }
        return line
    }

    private val dateShape = DateTimeFormatter.ofPattern("EEE MMM ppd HH:mm:ss 'UTC' uuuu", Locale.US)
    fun date(buildId: String): String = minute(buildId).format(dateShape)

    /** A build id begins with its minute in UTC. */
    fun minute(buildId: String): LocalDateTime {
        val digits = Regex("[0-9]{12}").matchAt(buildId, 0)?.value ?: layerRefuse("build id $buildId: no minute in front")
        return try {
            layerMinute(digits)
        } catch (_: DateTimeException) {
            layerRefuse("build id $buildId: no such minute")
        }
    }

    private fun pairs(name: String, file: ByteArray): List<Edit> = layerRows(name, file).map { (number, line) ->
        val key = line.substringBefore('=')
        layerDemand('=' in line && keyShape.matches(key)) { "$name line $number: not KEY=VALUE" }
        Edit(Verb.ADD, key, line.substringAfter('='))
    }

    private fun change(name: String, lines: MutableList<String>, edits: List<Edit>) {
        for ((verb, key, value) in edits) {
            val at = lines.indices.filter { keyOf(lines[it]) == key }
            if (verb == Verb.ADD) layerDemand(at.isEmpty()) { "$name: $key is already there" }
            else layerDemand(at.size == 1) { "$name: $key is there ${at.size} times, not once" }
            when (verb) {
                Verb.SET -> lines[at.single()] = "$key=$value"
                Verb.ADD -> lines += "$key=$value"
                Verb.DROP -> lines.removeAt(at.single())
            }
        }
    }

    /** The key of a line that gives one a value. */
    private fun keyOf(line: String): String? = PropertyFile.line(0, line)?.takeIf { it.value != null }?.key

    private fun lines(name: String, file: ByteArray): MutableList<String> =
        layerText(name, file).split('\n').toMutableList().apply { if (last().isEmpty()) removeLast() }

    private fun bytes(lines: List<String>): ByteArray = lines.joinToString("\n").let { if (it.endsWith("\n")) it else it + "\n" }.encodeToByteArray()
}
