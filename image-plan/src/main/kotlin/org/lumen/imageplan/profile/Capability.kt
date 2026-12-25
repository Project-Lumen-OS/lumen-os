// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import org.lumen.imageplan.systemlayer.LayerFact
import org.lumen.imageplan.systemlayer.LayerTerm

private val yesOrNo = setOf("yes", "no")
private val models = Regex("(?m)^MODELS=\" ([A-Z0-9 ]+) \"$")

/**
 * What a program of an image has to know about the projector and cannot see there. Every model has one of the [words] for it in its table [capabilities], mostly
 * from its family. Each capability has a reader: a [script] that several recipes share and that does its work for the codes of its [list] alone. Those are the ones of
 * the models with the word [listed]. A model that is missing there gets a function that always refuses, and nothing else would say so.
 */
internal enum class Capability(val words: Set<String>, val listed: String, val script: String, val list: Regex) {
    /** The kernel tells the format of the HDMI signal in a file. */
    HDMI_RECEIVER(yesOrNo, "yes", "apps/core/lumen-signal/image/lumen_hdmirx.sh", models),
    /** Who draws the picture that covers the light when somebody looks into it: Lumen, a program of the vendor, or nobody. */
    EYE_CARD(setOf("lumen", "vendor", "none"), "lumen", "vendors/xgimi/image/nui_fifo.sh", Regex("(?m)^ *([A-Z0-9|]+)\\) OWN=1 ;;$")),
    /** The inputs of the projector can offer other sound formats and another Dolby Vision than those of the stock. */
    EDID_BRIDGE(yesOrNo, "yes", "vendors/xgimi/image/lumen_edid.sh", models);

    val key = name.lowercase()

    /** The word of [model]. Nothing follows from a model that says nothing. */
    fun of(model: TreeModel): String {
        val word = model.need(TABLE, key)
        if (word !in words) throw TreeRefused(checkNotNull(model.origin(TABLE, key)), "[$TABLE] $key is one of ${words.joinToString(", ")}, not $word")
        return word
    }

    /** Where the list of the script differs from what [all] models say. [read] gives a file of the checkout. */
    private fun differences(all: List<TreeModel>, read: (String) -> String?): List<String> {
        val text = read(script) ?: return listOf("$script is not there, and $name in Capability.kt reads its list of model codes")
        val found = list.findAll(text).singleOrNull() ?: return listOf("$script has no list of model codes, or two. $name in Capability.kt reads it: what has taken its place?")
        val there = found.groupValues[1].split(' ', '|').toSet()
        val wanted = all.filter { of(it) == listed }.flatMap { model -> model.codes - setOfNotNull(model.image(ownCode)) }.toSet()
        return all.flatMap { model -> model.codes.filter { (it in there) != (it in wanted) }.map { code ->
            "$script ${if (code in there) "names $code" else "does not name $code"}, and [$TABLE] $key of ${model.id} is '${of(model)}' (${model.origin(TABLE, key)})"
        } } + (there - all.flatMap { it.codes }.toSet()).map { "$script names $it, which is no model with an image" }
    }

    companion object {
        const val TABLE = "capabilities"
        /** The image of such a model puts the code into the scripts itself. */
        private val ownCode = LayerFact.WORD + LayerTerm.ADD_CODE.table

        fun problems(all: List<TreeModel>, read: (String) -> String?): List<String> {
            val known = entries.map { it.key }.toSet()
            val strange = all.flatMap { model -> (model.keys(TABLE) - known).map { "${model.origin(TABLE, it)}: [$TABLE] $it, which no program asks for" } }.distinct()
            return strange + entries.flatMap { it.differences(all, read) }
        }
    }
}
