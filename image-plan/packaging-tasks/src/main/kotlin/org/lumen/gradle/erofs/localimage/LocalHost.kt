// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.localimage

import java.io.File
import java.nio.file.Files
import org.lumen.gradle.erofs.LIBLZ4
import org.lumen.gradle.erofs.ToolPin
import org.lumen.gradle.erofs.paxext4.Ext4Programs
import org.lumen.gradle.erofs.paxpack.PaxErofsPrograms
import org.lumen.imageplan.imageanswers.IMAGE_APART_MIB
import org.lumen.imageplan.imageanswers.IMAGE_DISK_MIB

/** The programs that the task for an image of each container starts, and the library that does their work. */
internal val imagePackers: Map<String, Pair<List<ToolPin>, ToolPin>> =
    mapOf("erofs" to PaxErofsPrograms().run { listOf(mkfs, fsck) to LIBLZ4 }, "ext4" to Ext4Programs().run { all to library })

/** What stands against an image on this host: programs that are missing, and those of another version than the pinned one, with the release that is wanted. Starts none of them. */
class ImageHost internal constructor(val lacks: List<String>, val others: List<String>)

fun imageHost(container: String): ImageHost = hostSays(imagePackers.getValue(container))

/** A library in another place than here is only one of an unknown version: the program that needs it finds it or says so itself. */
internal fun hostSays(packer: Pair<List<ToolPin>, ToolPin>): ImageHost = packer.let { (programs, library) ->
    val found = programs.associateWith { it.installed() }
    ImageHost(found.filterValues { it == null }.keys.map { "${it.name} is missing${it.wanted}" }, found.values.mapNotNull { it?.other() } + listOfNotNull(library.installed().let { if (it == null) "${library.name} is not in its place${library.wanted}" else it.other() }))
}

/**
 * Why one image finds no room on the disk of [place], null if it does. Without it a packer would only exit with 1, minutes later. [free] takes the place of the
 * free MiB of that disk. Only a project whose files are small gives it. With [apart] the place is only for the images, and what they share lies elsewhere.
 */
fun imageNoRoom(place: File, free: Long? = null, apart: Boolean = false): String? {
    val there = free ?: (Files.getFileStore(place.toPath()).usableSpace shr 20)
    val need = if (apart) IMAGE_APART_MIB else IMAGE_DISK_MIB
    return if (there >= need) null else "It has $there MiB of free disk, and one image needs $need"
}

/** The table host.tsv for a computer that makes releases: what it lacks for each container, and nothing where all is there and is the pinned one. */
fun imageHostTable(): String = hostTable(imagePackers)

internal fun hostTable(packers: Map<String, Pair<List<ToolPin>, ToolPin>>): String = packers.entries.joinToString("", "container\tlacks\n") { (container, packer) -> "$container\t${hostSays(packer).run { lacks + others }.joinToString("; ")}\n" }
