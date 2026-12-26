// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.notes

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.function.BiFunction
import org.lumen.release.Wave

/** The tasks of release/build.gradle.kts about the words of a release: `guardNotes`, `releaseNotes` with a model, and `foldChanges`. */
class NoteSteps : BiFunction<File, List<String>, List<String>> {
    override fun apply(root: File, words: List<String>): List<String> = try { step(root.toPath(), words.first(), words.drop(1)) } catch (wrong: IllegalArgumentException) { listOf("${wrong.message}") }

    private fun step(root: Path, task: String, models: List<String>): List<String> {
        val changes = Changes(root)
        if (task == "foldChanges") return emptyList<String>().also { println("${changes.fold()} files of ${Changes.FOLDER} are in ${Changes.NEXT} now. Take their notes out of ${Notes.FILE}") }
        val wave = Wave.read(Files.readString(root.resolve(Wave.FILE)))
        val notes = Notes.of(root, wave = wave)
        if (task == "guardNotes") return changes.problems() + notes.problems(changes.names.toSet())
        for (model in models) {
            val release = wave[model] ?: return listOf("$model has no row in ${Wave.FILE}. -Pmodel names one that has")
            println(notes.page(release))
            notes.updater(release).values.forEach(::println)
        }
        return if (models.isEmpty()) listOf("$task needs -Pmodel=...") else emptyList()
    }
}
