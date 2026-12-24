// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import org.lumen.imageplan.ReleaseVersion
import org.lumen.imageplan.VersionCode
import org.lumen.imageplan.systemlayer.LayerIssue.WORD

/** The values that a recipe takes from outside. */
internal data class LayerValues(val recipe: String, val version: String, val buildId: String, val statsApps: String, /** The public commit of a release, null for a local image. */ val sourceCommit: String? = null)

/**
 * What every term stands for in one build: the facts of the [model] and the [records] of the pair. It is made once, and whoever fills a text of the layer
 * takes the values from here. Without records only the facts have one, which is enough to ask whether a row can run.
 */
internal class LayerWords(private val model: LayerModel, private val records: LayerValues?) {
    val flags get() = model.flags

    /** Null if this model or these records say nothing. A term that names an input stands for the name of the file, as in the old texts. */
    fun value(term: LayerTerm): String? = when (term.origin) {
        LayerOrigin.FACT -> model.words[term.table]?.let { fill(model.expand(it, null)) }?.let { if (term.file) it.substringAfterLast('/') else it }
        // Each by its name: a new one that says nothing here has no value, and the contract refuses whoever hands it on.
        LayerOrigin.MODEL -> when (term) { LayerTerm.CODENAME -> model.id; LayerTerm.FLAGS -> flags.joinToString(","); else -> null }
        LayerOrigin.RECORDS, LayerOrigin.DERIVED -> records?.let { recorded(term, it.version, it.buildId, it.statsApps) }
        // The staged tree and the image are one here, and every path in a text is below them.
        LayerOrigin.PLACE -> "."
    }

    /** The cell of a row, in which only the values of the records are still open. */
    fun fill(cell: String): String = if (records == null) cell else LayerTerm.open.fold(cell) { text, term -> text.replace(term.cell, value(term)!!) }

    /** [terms] with their values, for a [text] that can name each of them. */
    fun given(text: LayerText, terms: Set<LayerTerm>): Map<LayerTerm, String> = terms.associateWith { term ->
        val name = term.spelled(text) ?: throw LayerRefused(WORD, "${text.word}: nothing names $term there")
        value(term) ?: throw LayerRefused(WORD, "${text.word}: nobody says what $name is for ${model.id}")
    }

    companion object {
        /** The rules by which a term counts the versions, from the one place that the queue of the releases asks too. */
        val codes = mapOf(LayerTerm.VERSION_CODE to VersionCode.ORDERED, LayerTerm.RELEASE_NUMBER to VersionCode.UNMARKED)

        private fun code(term: LayerTerm, version: String) = ReleaseVersion.read(version)?.let(codes.getValue(term)::inside)?.toString() ?: layerRefuse("version $version: no release version, or its mark is not beta 1 to 49 or rc 1 to 48")

        /** What follows from the records alone, null for what does not. There is no "else": a new term says here which of the two it is, or it does not compile. */
        fun recorded(term: LayerTerm, version: String, buildId: String, statsApps: String?): String? = when (term) {
            LayerTerm.VERSION -> version
            LayerTerm.BUILD -> buildId
            LayerTerm.STATS_APPS -> statsApps
            LayerTerm.VERSION_CODE -> code(term, version)
            // The mark does not count, and a local image can have any word there.
            LayerTerm.RELEASE_NUMBER -> code(term, version.substringBefore('-'))
            LayerTerm.SECONDS -> "${layerSeconds(LayerEditProps.minute(buildId))}"
            LayerTerm.DATE -> LayerEditProps.date(buildId)
            // The UUID of an image can rest on it, and no text of a layer.
            LayerTerm.BASE_SHA256 -> null
            // The model says what they are.
            LayerTerm.AB_OTA, LayerTerm.ADD_CODE, LayerTerm.ALLOWF, LayerTerm.BC_SHA, LayerTerm.BLOBS_CONF, LayerTerm.BUILD_ID, LayerTerm.GAPPS_ALLOW, LayerTerm.HASH_SEED, LayerTerm.INCREMENTAL, LayerTerm.LPROPF, LayerTerm.MANIFEST,
            LayerTerm.MANIFEST_BASE, LayerTerm.MODEL, LayerTerm.MODEL_PROPS, LayerTerm.MPROPF, LayerTerm.NAME, LayerTerm.OTA_CHANNEL, LayerTerm.OTADEV, LayerTerm.OTA_GATE, LayerTerm.PCERT, LayerTerm.PREFIX, LayerTerm.PRODUCT, LayerTerm.PROPF,
            LayerTerm.RESERVE, LayerTerm.SF_GSI_SHA, LayerTerm.TAG, LayerTerm.TAGP, LayerTerm.VNAME, LayerTerm.VPROPF, LayerTerm.CODENAME, LayerTerm.FLAGS,
            // They are the same in every build.
            LayerTerm.INPUTS, LayerTerm.SYSTEM, LayerTerm.IMAGE, LayerTerm.BASE -> null
        }
    }
}

/** What one row gives: the [names] for its text, as that spells them, the [flags] of the model for its conditions, and what the function behind the editor [wanted] for itself. */
internal class LayerGiven(val names: Map<String, String>, val flags: Set<String>, val wanted: String)

/**
 * What an editor hands on to a [text] among its inputs, the first one of its row: always the [terms], and beside them what the row names in its value,
 * which [own] reads. A check asks it without a build whether the text gets every word that it uses. The function behind the editor cannot ask for a word. What it needs
 * for itself is [wanted], a text with words like the one among the inputs, and the check asks every row for them too.
 */
internal class LayerHands(val text: LayerText, val terms: Set<LayerTerm>, /** The ones that the function behind the editor fills by itself. */ private val known: List<LayerTerm> = emptyList(), private val wanted: String = "", private val own: (String) -> Map<LayerTerm, String> = { emptyMap() }) {
    /** What the value of a row names. */
    private fun named(value: String?): Map<LayerTerm, String> = value?.let(own).orEmpty().also { all -> (all.keys intersect (terms + known)).firstOrNull()?.let { throw LayerRefused(WORD, "${text.word}: a row names $it, which nobody may choose") } }
    fun all(value: String?): Set<LayerTerm> = terms + known + named(value).keys
    /** The names in [wanted] that a row with this [value] does not hand on. */
    fun missing(value: String?): List<String> = layerNames(wanted) - (terms + named(value).keys).mapNotNull { it.spelled(text) }.toSet()
    /** What [name] stands for in this text, null if nobody hands it on or it has no value yet. */
    fun value(words: LayerWords, value: String?, name: String): String? = named(value).entries.firstOrNull { it.key.spelled(text) == name }?.value ?: (terms + known).firstOrNull { it.spelled(text) == name }?.let(words::value)
    fun given(words: LayerWords, value: String?): LayerGiven {
        val names = (words.given(text, terms) + named(value)).mapKeys { it.key.spelled(text)!! }
        return LayerGiven(names, words.flags, layerPut(wanted) { names[it] ?: layerRefuse("no word $it") })
    }

    companion object {
        /** NAME=value for each term, with [between] between them. */
        fun pairs(text: LayerText, between: Char): (String) -> Map<LayerTerm, String> = { value ->
            value.split(between).associate { pair ->
                val name = pair.substringBefore('=')
                (LayerTerm.named(text, name) ?: throw LayerRefused(WORD, "${text.word}: a row names $name, which is no word there")) to pair.substringAfter('=', "")
            }
        }
    }
}
