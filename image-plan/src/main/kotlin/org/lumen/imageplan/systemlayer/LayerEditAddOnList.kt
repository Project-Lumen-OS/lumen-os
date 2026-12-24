// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

/**
 * The form of the list of a separate add-on for 32-bit ARM. A line zip= names one archive, the lines after it its files with SHA-256,
 * length and place. The program of the image reads the list on the device, so a wrong line would only be seen there.
 */
internal object LayerEditAddOnList {
    private val archive = Regex("zip=[0-9a-f]{64} MindTheGapps-[0-9.]+-arm-ATV-[A-Za-z0-9_.-]+\\.zip size=[0-9]+ part=[0-9]+ " +
        "gmsversion=[0-9A-Za-z_.-]{1,32} url=https://github\\.com/MindTheGapps/[A-Za-z0-9_./-]+\\.zip")
    private val file = Regex("[0-9a-f]{64} [0-9]+ ([A-Za-z0-9_@+.-]+(?:/[A-Za-z0-9_@+.-]+)+)")
    private val trees = listOf("product/", "system_ext/priv-app/", "system_ext/etc/permissions/", "system/app/", "system/etc/permissions/")

    /** Gives the numbers of archives and of files. */
    fun shape(list: ByteArray): Pair<Int, Int> {
        val name = "add-on list"
        var archives = 0
        var files = 0
        for ((number, line) in layerRows(name, list)) {
            if (line.startsWith("zip=")) {
                layerDemand(archive.matches(line)) { "$name line $number: no archive for this system" }
                archives++
                continue
            }
            val path = file.matchEntire(line)?.run { groupValues[1] }
            layerDemand(archives > 0 && path != null && trees.any(path::startsWith) && ".." !in path.split('/')) { "$name line $number: no file of an archive" }
            files++
        }
        layerDemand(archives > 0 && files > 0) { "$name: no archive with files" }
        return archives to files
    }
}
