// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import org.lumen.imageplan.approval.Asked

/**
 * The questions of another computer, [far] as `HOST:FOLDER`, over ssh with rsync, and the part of them that was taken into [work]. Only files that were never taken go over the line, and of a signed
 * package only what is different from the unsigned one. [work] may be deleted at any time. What is over there no more goes here too.
 */
internal class FarPlace(far: String, private val work: Path, private val rsync: (List<String>, String?) -> String = ::rsync) {
    private val far = far.trimEnd('/') + "/"
    private val path = this.far.substringAfter(':')
    /** The questions as folders of this computer, for [Handover]. */
    val here: Path = Files.createDirectories(work.resolve("taken"))
    private val kept: Path = Files.createDirectories(work.resolve("files"))
    private val place = Handover(here)

    /** What is asked there now, without what somebody is still at work on: its name begins with a dot, and nobody else may read it. Whether it is answered is said over there too. */
    fun questions(): List<String> {
        for (name in here.entries()) if (Files.isDirectory(here.resolve(name))) for (said in SAID) Files.deleteIfExists(here.resolve(name).resolve(said))
        val there = rsync(listOf("--list-only", far), null).lines().filter { it.isNotBlank() }.map { it.split(Regex("\\s+"), 5).last() }.toSet()
        for (name in here.entries()) if (name !in there) here.resolve(name).wipe()
        for (name in kept.entries()) if (Files.getAttribute(kept.resolve(name), "unix:nlink") == 1) Files.delete(kept.resolve(name))
        rsync(listOf("-rt", "--prune-empty-dirs", "--exclude=.*", "--include=/*/") + (SAID + Handover.JOB).map { "--include=/*/$it" } + listOf("--include=/asked-*${Asked.ENDING}", "--exclude=*", far, "$here"), null)
        return place.questions().filter { it in there }
    }

    /** Says over there that this computer has looked. */
    fun seen() = send(Files.writeString(work.resolve(Handover.SEEN), ""), Handover.SEEN)
    /** Takes the reason over there why [name] gets no answer. */
    fun refuse(name: String) = send(here.resolve(name).resolve(Handover.REFUSED), "$name/${Handover.REFUSED}")

    /** Brings the files of [question] and gives their number. One that is here already, whichever question had it, does not come again. */
    fun fetch(question: Question): Int {
        val wanted = question.files.map { (name, fact) -> fact.sha256 to "${question.name}/ask/$name" }.distinctBy { it.first }.filter { (sha256, _) -> !Files.isRegularFile(kept.resolve(sha256)) }
        if (wanted.isNotEmpty()) kept.scratch { new ->
            rsync(listOf("-tz", "--files-from=-", far, "$new"), wanted.joinToString("") { "${it.second}\n" })
            for ((sha256, path) in wanted) {
                need(FileFact.of(new.resolve(path)).sha256 == sha256) { "$path is not the file of its table" }
                Files.move(new.resolve(path), kept.resolve(sha256), ATOMIC_MOVE)
            }
        }
        val asked = place.folder(question).resolve("ask").also { it.wipe() }
        for ((name, fact) in question.files) Files.createLink(asked.resolve(name).also { Files.createDirectories(it.parent) }, kept.resolve(fact.sha256))
        return wanted.size
    }

    /** The files, and then the table that closes the answer. An unsigned file that lies there already is what a signed one is made of. */
    fun bring(question: Question) {
        val folder = place.folder(question)
        // rrsync, which may stand in front of the folder over there, takes no path with two dots.
        val asked = if (path.startsWith("/")) "$path${question.name}/ask" else "../ask"
        rsync(listOf("-rz") + OPEN + listOf("--copy-dest=$asked", "${folder.resolve("answer")}/", "$far${question.name}/answer/"), null)
        send(folder.resolve(Handover.ANSWER), "${question.name}/${Handover.ANSWER}")
    }

    private fun send(file: Path, name: String) { rsync(listOf("-t") + OPEN + listOf("$file", "$far$name"), null) }

    private companion object {
        val SAID = listOf(Handover.ANSWER, Handover.REFUSED)
        /** Here everything is for the owner of the keys alone. Over there another account has asked: it reads the answer, and later takes it away with its question. */
        val OPEN = listOf("--perms", "--chmod=D777,F644")
    }
}

private fun rsync(words: List<String>, input: String?): String = run(listOf("rsync") + words, input = input).let { (code, said) -> if (code != 0) throw LineBroken("rsync: ${said.trim().takeLast(400)}"); said }
