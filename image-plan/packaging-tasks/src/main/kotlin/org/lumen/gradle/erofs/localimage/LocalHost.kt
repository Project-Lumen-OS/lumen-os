// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.localimage

import java.io.File
import java.nio.file.Files
import org.lumen.gradle.erofs.ToolPin
import org.lumen.imageplan.imageanswers.IMAGE_APART_MIB
import org.lumen.imageplan.imageanswers.IMAGE_DISK_MIB

/** What stands against an image on this host: programs that are missing, and those of another version than the pinned one, with the release that is wanted. Starts none of them. */
internal class ImageHost(val lacks: List<String>, val others: List<String>) {
    companion object {
        /** A library in another place than here is only one of an unknown version: the program that needs it finds it or says so itself. */
        fun of(tools: List<ToolPin>): ImageHost {
            val found = tools.associateWith { it.installed() }
            val (libraries, programs) = found.filterValues { it == null }.keys.partition { tool -> tools.any { it.library === tool } }
            return ImageHost(programs.map { "${it.name} is missing${it.wanted}" }, found.values.mapNotNull { it?.other() } + libraries.map { "${it.name} is not in its place${it.wanted}" })
        }
    }
}

/**
 * Why one image finds no room on the disk of [place], null if it does. Without it a packer would only exit with 1, minutes later. [free] takes the place of the
 * free MiB of that disk. Only a project whose files are small gives it. With [apart] the place is only for the images, and what they share lies elsewhere.
 */
internal fun imageNoRoom(place: File, free: Long? = null, apart: Boolean = false): String? {
    val there = free ?: (Files.getFileStore(place.toPath()).usableSpace shr 20)
    val need = if (apart) IMAGE_APART_MIB else IMAGE_DISK_MIB
    return if (there >= need) null else "It has $there MiB of free disk, and one image needs $need"
}
