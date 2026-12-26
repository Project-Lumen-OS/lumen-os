// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import org.lumen.imageplan.appsource.ExactPatch

/** A layer that does not fit the files of its base stops here, before anything is staged. */
internal class LayerEditRefused(message: String) : IllegalArgumentException(message)

internal fun layerRefuse(message: String): Nothing = throw LayerEditRefused(message)

internal inline fun layerDemand(ok: Boolean, message: () -> String) {
    if (!ok) layerRefuse(message())
}

/**
 * What the two build.prop files of a base get. [edits] and [more] are edit files, [model] the property lines of the stock
 * model under the comment line [mark], [vendorRows] the rows of the vendor. [words] fill @WORD@ in the edit files.
 */
internal class LayerPropInputs(val edits: ByteArray, val model: ByteArray, val vendorRows: ByteArray, val more: List<ByteArray>,
    val words: Map<String, String>, val mark: String, val version: String, val buildId: String)

/**
 * The small changes of a system layer that are computed from the files of the base and not placed as they are. Every function gets
 * the content and gives the new one back. A base without the expected lines is refused. The bigger ones have files of their own.
 */
internal object LayerEdits {
    /** A zip without an entry in the place of [zip]: only its end record, which is what a reader needs to find nothing. */
    fun emptyZip(zip: ByteArray): ByteArray {
        val end = byteArrayOf(0x50, 0x4b, 5, 6) + ByteArray(18)
        layerDemand(zip.take(2) == end.take(2)) { "empty zip: the file is no zip" }
        layerDemand(!zip.contentEquals(end)) { "empty zip: it has no entry already" }
        return end
    }

    /** A file that is for several models, with what one of them has in other words: a unified diff that has to fit exactly. */
    fun patched(file: ByteArray, diff: ByteArray): ByteArray = try {
        ExactPatch.apply(layerText("file", file), layerText("diff", diff)).encodeToByteArray()
    } catch (wrong: IllegalArgumentException) { layerRefuse("diff: ${wrong.message}") }
}
