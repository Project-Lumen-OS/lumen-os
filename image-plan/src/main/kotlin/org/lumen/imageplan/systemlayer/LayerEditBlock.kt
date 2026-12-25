// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import org.lumen.imageplan.imagepolicy.PropertyFile

/** The block of properties that a recipe of its own puts behind the lines of a property file. What adb may do is no matter of a recipe: the policy writes it, see ImagePolicy. */
internal object LayerEditBlock {
    private const val NAME = "block recipe"
    private const val SOURCE_COMMIT = "ro.lumen.source_commit"

    /** The property file [before], which is called [target], with the block of the [recipe]. [files] are the ones that its rows name, [given] has the words and the flags. */
    fun apply(recipe: ByteArray, files: Map<String, ByteArray>, given: LayerGiven, target: String, before: ByteArray): ByteArray {
        val block = mutableListOf<String>()
        for (row in LayerTexts.rows(LayerText.BLOCK, NAME, recipe)) {
            if (!layerHolds(row.condition, given.flags)) continue
            fun filled(text: String) = layerPut(text) { given.names[it] ?: layerRefuse("${row.at}: nobody fills {$it}") }
            fun file() = filled(row.arguments[0]).let { it to (files[it] ?: layerRefuse("${row.at}: no file $it")) }
            val lines = when (LayerBlockStep.of(row.operation)) {
                null -> layerRefuse("${row.at}: unknown operation ${row.operation}")
                LayerBlockStep.LINE -> listOf(filled(row.arguments.firstOrNull().orEmpty()))
                LayerBlockStep.ABOUT -> listOf(LayerEditProps.about(filled(row.arguments[0])))
                LayerBlockStep.ROWS -> file().let { (name, bytes) -> layerRows(name, bytes).map { it.second } }
                LayerBlockStep.OTA -> LayerEditUpdate.channel(file().second, filled(row.arguments[1]))
            }
            for (line in lines) layerDemand('\n' !in line && !line.startsWith("$SOURCE_COMMIT=")) { "${row.at}: a line break, or $SOURCE_COMMIT set by hand" }
            block += lines
        }
        // init takes the last line of a key, so a second one would switch the first one off, and nobody would hear of it.
        val keys = block.mapNotNull { PropertyFile.line(0, it) }.filter { it.value != null }.map { it.key }
        layerDemand(keys.isNotEmpty()) { "$NAME: no property" }
        keys.groupBy { it }.values.firstOrNull { it.size > 1 }?.let { layerRefuse("$NAME: ${it.first()} is there ${it.size} times") }
        val text = layerText(target, before)
        layerDemand(text.endsWith("\n")) { "$target has no last line end" }
        return (text + block.joinToString("") { "$it\n" }).encodeToByteArray()
    }
}
