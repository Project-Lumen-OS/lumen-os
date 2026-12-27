// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.function.BiFunction
import org.lumen.imageplan.readJsonObject
import org.lumen.models.Models
import org.lumen.release.Guides
import org.lumen.release.REPOSITORY
import org.lumen.release.publish.GitHub

/** The task `modelsTable`: writes the table of the projectors anew in the files of this repository, or in those that it is given. */
class TableStep : BiFunction<File, List<String>, List<String>> {
    override fun apply(root: File, files: List<String>): List<String> {
        val token = System.getenv("GH_TOKEN")?.ifBlank { null }
        val list = GitHub(LiveLists.REPOSITORY, token).file(LiveLists.TAG, LiveList.THIRD.file) ?: return listOf("${LiveList.THIRD.file} is not out")
        val table = ModelsTable(Models.of(root.toPath()), Guides.of(root.toPath()))
        val lines = table.lines(readJsonObject(list), GitHub(REPOSITORY, token).releases())
        for (name in files.ifEmpty { ModelsTable.files }) {
            val file: Path = root.toPath().resolve(name)
            val (old, new) = Files.readString(file).let { it to table.renew(name, it, lines) }
            if (new != old) Files.writeString(file, new)
            println(if (new == old) "$name is right already" else "wrote $name")
        }
        return emptyList()
    }
}
