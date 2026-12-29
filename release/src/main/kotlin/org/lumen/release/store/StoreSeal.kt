// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.line
import org.lumen.imageplan.number
import org.lumen.imageplan.storelist.StoreList
import org.lumen.imageplan.text
import org.lumen.release.hex
import org.lumen.release.sha256

/** What the signature changes in the lists: the digest and the size of each package, and not a sign more. So nobody has to make the lists again behind it, and no program of lumen-modules runs where something goes out. */
internal object StoreSeal {
    fun name(of: JsonObject) = of.text("url").substringAfterLast('/')
    private fun builds(list: StoreList) = list.entries.values.flatMap(StoreList::builds)
    /** The builds of the draft that the lists before it do not have. */
    fun fresh(files: StoreFiles): List<JsonObject> {
        val (base, draft) = files.base() to files.draft()
        fun bare(build: JsonObject) = build.deepCopy().apply { remove("models") }.line()
        val known = listOf(base.v3, base.v4).flatMap(::builds).map(::bare).toSet()
        return listOf(draft.v3, draft.v4).flatMap(::builds).filter { bare(it) !in known }
    }

    /** That each package and picture of a press is what the draft says of it, and that there is none too few or too many. */
    fun records(files: StoreFiles): List<String> {
        val fresh = fresh(files)
        val pictures = fresh.mapNotNull { it["art"] as? JsonObject }
        fun there(folder: Path) = if (Files.isDirectory(folder)) Files.list(folder).use { it.toList() }.associateBy { "${it.fileName}" } else emptyMap()
        fun ask(there: Map<String, Path>, said: List<JsonObject>) = there.keys.filter { name -> said.none { name(it) == name } }.map { "$it is in no list" } + said.mapNotNull { one ->
            val file = there[name(one)]
            if (file == null) "${name(one)} is not there" else if (sha256(file).hex() != one.text("sha256") || Files.size(file) != one.number("size")) "${name(one)} is another file than the lists say" else null
        }
        // A picture that the Store has already keeps its address, and does not come again.
        val old = files.base().let { base -> listOf(base.v3, base.v4) }.flatMap(::builds).mapNotNull { (it["art"] as? JsonObject)?.line() }.toSet()
        return (ask(there(files.apk), fresh) + ask(there(files.art), pictures.filter { it.line() !in old })).distinct()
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
