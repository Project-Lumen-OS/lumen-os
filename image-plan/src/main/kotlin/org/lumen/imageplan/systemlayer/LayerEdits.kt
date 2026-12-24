// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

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
    /**
     * The boot logger of the family watches the service that its vendor starts, xgimi_middle, and not gmpf_main, which is
     * defined there and never runs. One more tag that fills the log is silent.
     */
    fun bootLogger(script: ByteArray): ByteArray {
        val name = "boot logger"
        val text = layerText(name, script)
        layerDemand(text.startsWith("#!/system/bin/sh\n")) { "$name: another first line" }
        val process = "pidof gmpf_main"
        val silent = "'Motion_det_ctl:S' 'XGIMI_PERCEPTION_DEBUG:S'"
        val expected = mapOf(process to 1, silent to 1, "init.svc.gmpf_main" to 2, "init.svc_debug_pid.gmpf_main" to 3, "ro.boottime.gmpf_main" to 3)
        for ((part, count) in expected) {
            val found = text.split(part).size - 1
            layerDemand(found == count) { "$name: $part is there $found times, not $count" }
        }
        layerDemand("xgimi_middle" !in text && "FaceCutoutBin" !in text) { "$name: already edited" }
        return text.replace(process, "pidof xgimi.hardware.gmpf-service").replace(silent, "$silent 'FaceCutoutBin:S'")
            .replace("gmpf_main", "xgimi_middle").encodeToByteArray()
    }

    /** A zip without an entry in the place of [zip]: only its end record, which is what a reader needs to find nothing. */
    fun emptyZip(zip: ByteArray): ByteArray {
        val end = byteArrayOf(0x50, 0x4b, 5, 6) + ByteArray(18)
        layerDemand(zip.take(2) == end.take(2)) { "empty zip: the file is no zip" }
        layerDemand(!zip.contentEquals(end)) { "empty zip: it has no entry already" }
        return end
    }

    /**
     * The paths that a removal [list] takes out of all [paths] of a partition, with everything below them. An entry is one path,
     * or a pattern in which * stands for any part of a name.
     */
    fun debloat(list: ByteArray, paths: Set<String>): Set<String> {
        val name = "removal list"
        val listed = layerRows(name, list).flatMap { (number, line) ->
            val entry = line.substringBefore('\t').trim()
            layerDemand(entry.isNotEmpty() && !entry.startsWith("/") && ".." !in entry.split('/')) { "$name line $number: bad path" }
            val pattern = Regex(entry.split('*').joinToString("[^/]*") { Regex.escape(it) })
            val found = if ('*' in entry) paths.filter(pattern::matches) else listOf(entry).filter(paths::contains)
            layerDemand(found.isNotEmpty()) { "$name line $number: not in the base: $entry" }
            found
        }
        val roots = listed.toSet()
        fun below(path: String) = path.indices.any { path[it] == '/' && path.substring(0, it) in roots }
        val twice = roots.filter { root -> listed.count { it == root } > 1 || below(root) }
        layerDemand(twice.isEmpty()) { "$name: twice or inside another entry: ${twice.sorted()}" }
        return paths.filterTo(sortedSetOf()) { it in roots || below(it) }
    }
}
