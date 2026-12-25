// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.lumen.imageplan.digest
import org.lumen.imageplan.dirpolicy.dirPolicyKey
import org.lumen.imageplan.treebind.TreeBindRoot
import org.lumen.tracks.ext4reader.Ext4Limits
import org.lumen.tracks.ext4reader.Ext4Reader
import org.lumen.tracks.ext4reader.Ext4Type
import org.lumen.tracks.largeio.LargeFile
import org.lumen.tracks.paxreader.PaxReaderFile

/**
 * The packages of base-fixes.tsv out of the image of a base, for the task that makes their classes with the fixes. Nothing is mounted, and nothing else is written.
 */
internal object LayerBasePackages {
    private const val MAX = 64L shl 20

    /**
     * Writes each of [unfixed] below [destination] by the path that tools/base_patch knows it by. In a [recorded] base every one is that of the table. A base that somebody has built for himself
     * can have other bytes, and then the fixes themselves say whether they are written for its classes.
     */
    fun read(image: Path, unfixed: List<LayerUnfixed>, recorded: Boolean, destination: Path) = LargeFile.open(image).use { file ->
        layerDemand(Files.notExists(destination, NOFOLLOW_LINKS)) { "$destination is there already" }
        val reader = Ext4Reader(PaxReaderFile(file), Ext4Limits())
        val names = reader.read().names.associate { it.path to it.inode }
        for (one in unfixed) {
            val inode = TreeBindRoot.entries.mapNotNull { names[dirPolicyKey(it.prefix, one.path)] }.singleOrNull() ?: layerRefuse("the base has no ${one.path}")
            layerDemand(inode.type == Ext4Type.REGULAR && inode.size in 1..MAX) { "${one.path} is no package of the base" }
            val bytes = java.io.ByteArrayOutputStream(inode.size.toInt()).also { out -> reader.stream(inode) { bytes, count -> out.write(bytes, 0, count) } }.toByteArray()
            layerDemand(!recorded || digest(bytes) == one.sha256) { "${one.path} is another one than in ${LayerTables.UNFIXED}" }
            Files.write(destination.resolve("system/${one.path}").also { Files.createDirectories(it.parent) }, bytes)
        }
    }
}

/** Arguments: the module, the image of a base, "recorded" or "own", and the new directory. */
fun main(args: Array<String>) {
    require(args.size == 4 && args[2] in listOf("recorded", "own")) { "BLOCKED: the module, a base, its kind and a new directory required" }
    LayerBasePackages.read(Path.of(args[1]), LayerTables.load(Path.of(args[0]).resolve("layer")).unfixed, args[2] == "recorded", Path.of(args[3]))
}
