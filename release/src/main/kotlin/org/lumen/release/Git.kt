// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release

import java.io.DataInputStream
import java.lang.ProcessBuilder.Redirect
import java.nio.file.Path
import kotlin.concurrent.thread

/** git in one checkout. */
internal class Git(private val root: Path) {
    private fun start(vararg words: String, errors: Redirect) = ProcessBuilder(listOf("git", "-C", "$root") + words).redirectError(errors).start()

    /** How git ended, and what it has said. */
    private fun ask(vararg words: String, errors: Redirect): Pair<Int, ByteArray> = start(*words, errors = errors).let { git ->
        git.outputStream.close()
        val said = git.inputStream.use { it.readAllBytes() }
        git.waitFor() to said
    }

    fun run(vararg words: String): ByteArray = ask(*words, errors = Redirect.INHERIT).let { (code, said) -> need(code == 0) { "git ${words.take(2).joinToString(" ")} ended with $code" }; said }

    /** The file [name] as it was at [commit], null if there was none, or if this clone does not have the commit. */
    fun file(commit: String, name: String): String? = ask("show", "$commit:$name", errors = Redirect.DISCARD).let { (code, said) -> if (code == 0) said.decodeToString() else null }

    /** Whether [commit] has the [earlier] one behind it. */
    fun has(commit: String, earlier: String): Boolean = when (val code = ask("merge-base", "--is-ancestor", earlier, commit, errors = Redirect.DISCARD).first) { 0 -> true; 1 -> false; else -> error("git cannot say whether $commit has $earlier ($code)") }

    /** Gives each of [ids] with its kind and its content to [use], all of them out of one process. */
    fun objects(ids: Collection<String>, use: (id: String, kind: String, bytes: ByteArray) -> Unit) {
        val process = start("cat-file", "--batch", errors = Redirect.INHERIT)
        val ask = thread { process.outputStream.bufferedWriter().use { out -> ids.forEach { out.write("$it\n") } } }
        DataInputStream(process.inputStream.buffered()).use { all ->
            for (id in ids) {
                val head = generateSequence { all.readByte().toInt().takeIf { it != '\n'.code } }.map(Int::toChar).joinToString("").split(' ')
                need(head.size == 3 && head[0] == id) { "git knows no object $id" }
                use(id, head[1], ByteArray(head[2].toInt()).also(all::readFully))
                all.readByte()
            }
        }
        ask.join()
        need(process.waitFor() == 0) { "git cat-file ended with ${process.exitValue()}" }
    }
}
