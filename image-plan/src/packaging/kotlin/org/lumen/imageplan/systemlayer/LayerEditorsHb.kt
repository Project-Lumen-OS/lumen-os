// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.digest

/** The rows of the HB family: each function joins one edit or one question with the tree, the inputs and the words of a plan. */
internal object LayerEditorsHb {
    const val BLUETOOTH = "apex/com.android.btservices.apex"
    private const val LIBRARY = "lib/libbluetooth_jni.so"
    /** The value of the row names the other words of the recipe. */
    val blockHands = LayerHands(LayerText.BLOCK, setOf(LayerTerm.PROPF, LayerTerm.LPROPF, LayerTerm.VERSION_CODE, LayerTerm.STATS_APPS), own = LayerHands.pairs(LayerText.BLOCK, ' '))

    fun block(call: LayerCall, given: LayerGiven): Map<String, LayerMade> {
        val files = call.names.zip(call.sources).drop(1).toMap()
        val inputs = LayerBlockInputs(call.sources.first(), files, given)
        return LayerEditBlock.apply(inputs, mapOf(call.path to call.bytes()), call.path).mapValues { LayerMade.File(it.value) }
    }

    fun bluetooth(call: LayerCall, build: LayerEditScripts.Build = LayerEditScripts.bluetooth) = call.only(LayerEditScripts.feeding(LayerPayload.file(call.file(BLUETOOTH), LIBRARY), build))

    /** The stock library of the media codecs covers this one, so it has to be the known build. The stock one itself is no part of the image. */
    fun module(call: LayerCall): Map<String, LayerMade> {
        val (name, sha256) = call.value!!.split(' ').also { layerDemand(it.size == 2) { "module file: not a name and a digest" } }
        layerDemand(digest(LayerPayload.file(call.file(call.path), name)) == sha256) { "module file: $name is another build" }
        return emptyMap()
    }

    /** A line of an input that no image of the plan has to have. It is asked for every image all the same. */
    fun line(call: LayerCall): Map<String, LayerMade> {
        layerDemand(call.value!! in call.source.decodeToString().split('\n')) { "${call.names.single()} lacks the line ${call.value}" }
        return emptyMap()
    }

    /** The value of the row is a fact of the model and a pattern, and the input has to say the same as the model. */
    fun word(call: LayerCall): Map<String, LayerMade> {
        val (fact, pattern) = call.value!!.split(' ', limit = 2).also { layerDemand(it.size == 2) { "input word: not a fact and a pattern" } }
        val found = Regex(pattern).find(call.source.decodeToString())?.groupValues?.getOrNull(1)
        layerDemand(found == fact) { "${call.names.single()} says $found, and the model $fact" }
        return emptyMap()
    }

    /** The check of this family knows an image by its tag. The name of the model is for the list of the kept packages, which has no row for these models. */
    val imageHands = LayerHands(LayerText.CHECK, setOf(LayerTerm.BASE, LayerTerm.IMAGE, LayerTerm.INPUTS, LayerTerm.FLAGS, LayerTerm.CODENAME), own = LayerHands.pairs(LayerText.CHECK, '|'))
    /** Every node has the label that the file contexts of this tree give. The rows say each label too, and this holds them to it. */
    fun contexts(call: LayerCall): Map<String, LayerMade> {
        val rules = LayerContexts.read(call.value!!.split(' ').map { it to call.bytes(it) })
        val other = call.whole.filter { (path, node) ->
            val kind = when (node.payload) { Payload.Directory -> LayerNodeKind.DIRECTORY; is Payload.Symlink -> LayerNodeKind.LINK; is Payload.Regular -> LayerNodeKind.FILE }
            rules.label("/$path", kind) != node.attributes.label
        }
        layerDemand(other.isEmpty()) { "file contexts: ${other.size} nodes with another label" }
        return emptyMap()
    }
}
