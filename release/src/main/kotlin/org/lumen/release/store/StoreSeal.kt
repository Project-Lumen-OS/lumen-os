// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile
import org.lumen.imageplan.line
import org.lumen.imageplan.number
import org.lumen.imageplan.storelist.StoreList
import org.lumen.imageplan.storelist.StoreSet
import org.lumen.imageplan.text
import org.lumen.release.hex
import org.lumen.release.sha256

/** What the signature changes in the lists: the digest and the size of each package, and not a sign more. So nobody has to make the lists again behind it, and no program of lumen-modules runs where something goes out. */
internal object StoreSeal {
    /** Where an add-on has its kernel modules and the table of them. */
    private const val KERNEL = "assets/lumen_kmod"
    fun name(of: JsonObject) = of.text("url").substringAfterLast('/')
    private fun builds(list: StoreList) = list.entries.values.flatMap(StoreList::builds)
    /** The builds of the draft that neither the lists before it have nor any of the [older] ones. */
    private fun fresh(files: StoreFiles, older: Sequence<StoreSet>): List<JsonObject> {
        fun bare(build: JsonObject) = build.deepCopy().apply { remove("models") }.line()
        fun all(set: StoreSet) = listOf(set.v3, set.v4).flatMap(::builds)
        var left = all(files.draft())
        // One set after the other, and only as long as something is missing: each of them comes over the internet.
        for (set in sequenceOf(files.base()) + older) {
            left = all(set).map(::bare).toSet().let { known -> left.filter { bare(it) !in known } }
            if (left.isEmpty()) break
        }
        return left
    }

    /**
     * That each package and picture of a press is what the draft says of it, and that there is none too few or too many. The way back brings none: it goes to a signed list of before, one of the [older] ones,
     * and the server still has every file of those.
     */
    fun records(files: StoreFiles, older: Sequence<StoreSet> = emptySequence()): List<String> {
        val fresh = fresh(files, older)
        val pictures = fresh.mapNotNull { it["art"] as? JsonObject }
        fun there(folder: Path) = if (Files.isDirectory(folder)) Files.list(folder).use { it.toList() }.associateBy { "${it.fileName}" } else emptyMap()
        fun ask(there: Map<String, Path>, said: List<JsonObject>) = there.keys.filter { name -> said.none { name(it) == name } }.map { "$it is in no list" } + said.mapNotNull { one ->
            val file = there[name(one)]
            if (file == null) "${name(one)} is not there" else if (sha256(file).hex() != one.text("sha256") || Files.size(file) != one.number("size")) "${name(one)} is another file than the lists say" else null
        }
        // A picture that the Store has already keeps its address, and does not come again.
        val old = files.base().let { base -> listOf(base.v3, base.v4) }.flatMap(::builds).mapNotNull { (it["art"] as? JsonObject)?.line() }.toSet()
        return (ask(there(files.apk), fresh) + ask(there(files.art), pictures.filter { it.line() !in old })).distinct().ifEmpty { there(files.apk).toSortedMap().values.flatMap(::lacks) }
    }

    /**
     * The kernel modules that the table of [apk] names and that are not in it with that digest. No Git holds such a file, so a build where it was missing has made a whole package without it, and Lumen Core
     * calls that one damaged on the projector.
     */
    private fun lacks(apk: Path): List<String> = ZipFile(apk.toFile()).use { zip ->
        fun bytes(name: String) = zip.getEntry(name)?.let { zip.getInputStream(it).readBytes() }
        val rows = bytes("$KERNEL/kmod.rows")?.decodeToString()?.lines().orEmpty().map { it.substringBefore('#').trim().split(Regex("\\s+")) }.filter { it.size >= 5 && it[0] == "ko" }
        rows.mapNotNull { (_, name, _, asset, digest) ->
            val there = bytes("assets/$asset")
            if (there == null) "${apk.fileName} names the kernel module $name and does not have $asset" else if (sha256(there).hex() != digest) "${apk.fileName} has another $asset than its table names" else null
        }
    }

    /** The [list] with the digest and the size of each [signed] package in the place of those that it has as a file of [unsigned]. Both are folders with the same names. */
    fun seal(list: StoreList, unsigned: Path, signed: Path): StoreList {
        val made = StoreList(list.bytes)
        for (build in builds(made)) {
            val (before, after) = listOf(unsigned, signed).map { it.resolve(name(build)) }
            if (!Files.isRegularFile(after) || sha256(before).hex() != build.text("sha256")) continue
            build.addProperty("sha256", sha256(after).hex())
            build.addProperty("size", Files.size(after))
        }
        return StoreList(StoreList.write(made.said).encodeToByteArray())
    }
}
