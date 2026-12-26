// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE

/**
 * The questions of another computer, [far] as `HOST:FOLDER`, over ssh with rsync, and the part of them that was taken into [work]. Only files that were never taken go over the line, and of a signed
 * package only what is different from the unsigned one. [work] may be deleted at any time.
 */
internal class FarPlace(far: String, work: Path, private val rsync: (List<String>, String?) -> String = ::rsync) {
    private val far = far.trimEnd('/') + "/"
    /** The questions as folders of this computer, for [Handover]. */
    val here: Path = Files.createDirectories(work.resolve("taken"))
    private val kept: Path = Files.createDirectories(work.resolve("files"))
    private val place = Handover(here)

    /** What is asked there now. Whether it is answered is said over there too. */
    fun questions(): List<String> {
        for (name in here.entries()) Files.deleteIfExists(here.resolve(name).resolve(Handover.ANSWER))
        val there = rsync(listOf("--list-only", far), null).lines().filter { it.startsWith("d") }.map { it.split(Regex("\\s+"), 5).last() }
        rsync(listOf("-rt", "--prune-empty-dirs", "--include=/*/", "--include=/*/${Handover.JOB}", "--include=/*/${Handover.ANSWER}", "--exclude=*", far, "$here"), null)
        return place.questions().filter { it in there }
    }

    /** Brings the files of all [questions] and gives their number. One that several of them have, or that was here before, comes once. */
    fun fetch(questions: List<Question>): Int {
        val wanted = questions.flatMap { question -> question.files.map { (name, fact) -> fact.sha256 to "${question.name}/ask/$name" } }.distinctBy { it.first }.filter { (sha256, _) -> !Files.isRegularFile(kept.resolve(sha256)) }
        if (wanted.isNotEmpty()) kept.scratch { new ->
            rsync(listOf("-tz", "--files-from=-", far, "$new"), wanted.joinToString("") { "${it.second}\n" })
            for ((sha256, path) in wanted) {
                need(FileFact.of(new.resolve(path)).sha256 == sha256) { "$path is not the file of its table" }
                Files.move(new.resolve(path), kept.resolve(sha256), ATOMIC_MOVE)
            }
        }
        for (question in questions) {
            val asked = place.folder(question).resolve("ask").also { it.wipe() }
            for ((name, fact) in question.files) Files.createLink(asked.resolve(name).also { Files.createDirectories(it.parent) }, kept.resolve(fact.sha256))
        }
        return wanted.size
    }

    /** The files, and then the table that closes the answer. An unsigned file that lies there already is what a signed one is made of. */
    fun bring(question: Question) {
        val folder = place.folder(question)
        rsync(listOf("-rz", "--copy-dest=../ask", "${folder.resolve("answer")}/", "$far${question.name}/answer/"), null)
        rsync(listOf("-t", "${folder.resolve(Handover.ANSWER)}", "$far${question.name}/${Handover.ANSWER}"), null)
    }
}

private fun rsync(words: List<String>, input: String?): String = run(listOf("rsync") + words, input = input).let { (code, said) -> need(code == 0) { "rsync: ${said.trim().takeLast(400)}" }; said }
