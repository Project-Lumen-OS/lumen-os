// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

/**
 * What a program of an image has to know about the projector and cannot see there. Every model has one of the [words] for it in its table [capabilities], mostly from its
 * family, and its image says the word as [property]. So a script that several recipes share has no list of models: it asks for the property, and whether the image is for the
 * projector at all (`ro.lumen.models`). [reader] is that script. The last word says that the model has no such thing. If the menu has a [row] for it, the models
 * without that thing do not show the row, and all others do. A script that works [alone] for this one thing is in no other image, see SystemParts.
 */
internal enum class Capability(val words: List<String>, val reader: String, private val row: String? = null, val alone: Boolean = true) {
    /** The kernel tells the format of the HDMI signal in a file. */
    HDMI_RECEIVER(listOf("yes", "no"), "apps/core/lumen-signal/image/lumen_hdmirx.sh"),
    /** Who draws the picture that covers the light when somebody looks into it: Lumen, a program of the vendor, or nobody. The script also answers a vendor whose card nobody draws. */
    EYE_CARD(listOf("lumen", "vendor", "none"), "vendors/xgimi/image/nui_fifo.sh", "eye", alone = false),
    /** The inputs of the projector can offer other sound formats and another Dolby Vision than those of the stock. */
    EDID_BRIDGE(listOf("yes", "no"), "vendors/xgimi/image/lumen_edid.sh");

    val key = name.lowercase()
    val property = "ro.lumen.cap.$key"

    /** The word of [model]. Nothing follows from a model that says nothing. */
    fun of(model: TreeModel): String {
        val word = model.need(TABLE, key)
        if (word !in words) throw TreeRefused(checkNotNull(model.origin(TABLE, key)), "[$TABLE] $key is one of ${words.joinToString(", ")}, not $word")
        return word
    }

    fun has(model: TreeModel): Boolean = of(model) != words.last()

    /** The row would do nothing, or nobody could find what the model can do. */
    private fun menu(model: TreeModel, shown: Set<String>): String? = if (row == null || (row in shown) == has(model)) null
        else "devices/${model.id}/menu.json ${if (row in shown) "shows" else "does not show"} the row $row, and [$TABLE] $key is '${of(model)}' (${model.origin(TABLE, key)})"

    companion object {
        const val TABLE = "capabilities"

        /** What the image of [model] says, for the end of a property file. */
        fun properties(model: TreeModel): String = "# What the projector can do, for the programs of this image: [$TABLE] in ${model.own.file} and in the files of its families\n" +
            entries.joinToString("") { "${it.property}=${it.of(model)}\n" }

        /** [read] gives a file of the checkout, and [menu] the rows that a model shows, null for a model without a menu. */
        fun problems(all: List<TreeModel>, read: (String) -> String?, menu: (TreeModel) -> Set<String>?): List<String> {
            val known = entries.map { it.key }.toSet()
            val strange = all.flatMap { model -> (model.keys(TABLE) - known).map { "${model.origin(TABLE, it)}: [$TABLE] $it, which no program asks for" } }.distinct()
            val silent = entries.filter { it.property !in read(it.reader).orEmpty() }.map { "${it.reader} does not ask for ${it.property}, so nothing follows from [$TABLE] ${it.key}" }
            // A model without a menu still has to have a word for each.
            for (model in all) entries.forEach { it.of(model) }
            return strange + silent + all.flatMap { model -> menu(model)?.let { shown -> entries.mapNotNull { it.menu(model, shown) } }.orEmpty() }
        }
    }
}
