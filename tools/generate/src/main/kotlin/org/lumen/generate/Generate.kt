// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.generate

import java.io.File
import java.util.function.BiFunction
import org.lumen.generate.cec.Cec
import org.lumen.generate.hal.HalCodes
import org.lumen.generate.keyboard.Keyboard
import org.lumen.generate.remotes.Remotes
import org.lumen.generate.theme.Theme

/** What is wrong with a table, and the line to look at. */
class Refused(message: String) : IllegalArgumentException(message)

/** Files of the checkout that a program makes of others. */
fun interface Subject {
    /** What it makes now, by the names in the checkout. Null stands for a file that must not be there any more. */
    fun make(tree: Tree): Map<String, String?>
}

/**
 * The step of the tasks of tools/generate: `write SUBJECT` writes the files of one subject, `check` answers with each file of any subject that is not what its program makes.
 * The names of the subjects are those of build.gradle.kts.
 */
class Generate(private val subjects: Map<String, Subject> = SUBJECTS) : BiFunction<File, List<String>, List<String>> {
    constructor() : this(SUBJECTS)

    override fun apply(root: File, words: List<String>): List<String> {
        val tree = Tree(root)
        val (word, named) = words.first() to words.drop(1)
        return (if (word == "check") subjects else named.associateWith(subjects::getValue)).flatMap { (name, subject) ->
            val made = try { subject.make(tree) } catch (wrong: IllegalArgumentException) { return@flatMap listOf("$name: ${wrong.message}") }
            val other = made.filter { (file, text) -> tree.find(file) != text }
            if (word == "check") other.keys.map { "$it is not what ./gradlew generate${name.replaceFirstChar(Char::uppercase)} makes" }
            else emptyList<String>().also { for ((file, text) in other) tree.put(file, text).also { println(if (text == null) "removed $file" else "wrote $file") } }
        }
    }

    companion object {
        val SUBJECTS: Map<String, Subject> = mapOf("cec" to Cec, "halCodes" to HalCodes, "keyboard" to Keyboard(), "remotes" to Remotes, "theme" to Theme)
    }
}
