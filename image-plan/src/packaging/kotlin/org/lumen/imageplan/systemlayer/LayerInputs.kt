// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import org.lumen.imageplan.digest
import org.lumen.imageplan.systemlayer.LayerIssue.OBJECT_MISSING

/** The files that the rows of a plan take from outside of the base. All of them are read at once, before anything of the base is looked at. */
internal class LayerInputs private constructor(private val contents: Map<String, ByteArray>, plan: LayerPlan) {
    operator fun get(input: LayerInput): ByteArray = contents.getValue(input.file).clone()
    val size get() = contents.size
    /** Where each of them lies, with its SHA-256. */
    fun files(places: LayerFiles): List<Pair<String, String>> = contents.toSortedMap().map { (file, bytes) -> "${places.path(file)}" to digest(bytes) }

    /** Of the rows and of the content of every file. An image names it, so two images with one digest were made from the same rows and the same files. */
    val sha256 = digest(plan.text + contents.toSortedMap().entries.joinToString("") { (file, bytes) -> "input\t$file\t${digest(bytes)}\t${bytes.size}\n" })

    companion object {
        /** Whoever lacks files hears of all of them at once. */
        fun load(files: LayerFiles, plan: LayerPlan): LayerInputs {
            val wanted = plan.inputs.values.sortedBy { it.file }
            val lacks = wanted.mapNotNull { input -> files.lacks(input) }
            layerNeed(lacks.isEmpty(), OBJECT_MISSING, lacks.joinToString(", "))
            return LayerInputs(wanted.associate { it.file to files.read(it) }, plan)
        }
    }
}

/** What the texts among the inputs of a model take from outside, read out of the files themselves: [uses] by the file, and in [wrong] why nobody can read one. */
internal class LayerReadings(rows: List<LayerRow>, private val files: LayerFiles) {
    private val found = mutableMapOf<String, LayerUses>()
    private val refused = mutableMapOf<String, String>()
    val uses: Map<String, LayerUses> get() = found
    val wrong: Map<String, String> get() = refused

    init {
        for (row in rows) LayerContract.text(row)?.let { read(it, row.inputs.first()) }
    }

    private fun read(kind: LayerText, input: LayerInput) {
        val uses = try { LayerTexts.read(kind, input.name, files.read(input)) } catch (refusal: LayerEditRefused) { refused[input.file] = "${refusal.message}"; return }
            catch (refusal: LayerRefused) { refused[input.file] = refusal.where; return }
        val before = found.put(input.file, uses)
        if (before != null && before != uses) refused[input.file] = "two rows read it in two ways, as ${before.text.word} and as ${uses.text.word}"
    }
}
