// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.localimage

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters

/** What became of each image in this build, for the tasks behind it. It ends with the build, so nothing of an earlier one is in it. */
abstract class ImageNotes : BuildService<BuildServiceParameters.None> {
    private val all = ConcurrentHashMap<String, ImageNote>()
    fun of(model: String): ImageNote = all.computeIfAbsent(model) { ImageNote() }
}

class ImageNote internal constructor() {
    /** When this build has turned to the image, in seconds. */
    @Volatile var began = 0L
        internal set
    /** For the last lines of the build: the SHA-256 and the place of an image that is there, null before. */
    @Volatile var outcome: String? = null
        internal set
}

/** The files that fetchImageInputs has brought, by their names in inputs.lock. [table] is what it leaves. */
fun fetchedInputs(table: File): Map<String, String> {
    check(table.isFile) { "BLOCKED: fetchImageInputs has left no table" }
    return fetchedInputs(table.readText())
}

fun fetchedInputs(table: String): Map<String, String> = table.lines().drop(1).filter { it.isNotEmpty() }.associate { it.substringBefore('\t') to it.substringAfter('\t') }
