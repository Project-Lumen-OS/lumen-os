// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import org.lumen.imageplan.approval.Asked

/**
 * One look into the folder of the questions without a person, `signer.jar watch`. A timer starts it every minute (tools/sign/watch). It opens every connection itself, and nobody can call it.
 *
 * It signs only what [Proof] finds on GitHub: a run of the button that the owner has pressed. A question that is wrong gets its reason instead of an answer, so whoever asked does not wait for ever. One that no such run asks is left
 * alone: it may be of a run that has not said so yet, or of a person, who starts signer.jar without this word. [notes] keeps what was said before, so a minute without news writes nothing.
 */
internal class Watch(private val place: Handover, private val proof: Proof, private val notes: Path, private val out: PrintStream = System.out, private val now: () -> Instant = Instant::now) {
    /** [answer] signs the questions of these names, holds each one to the second word before that, and tells the third one what it refuses. */
    fun look(far: FarPlace?, answer: (List<String>, (Question, Path) -> Unit, (String, String) -> Unit) -> Boolean): Boolean {
        val there = far?.questions() ?: place.questions()
        far?.seen() ?: place.seen()
        val open = there.filterNot { place.answered(it) || place.refused(it) }
        val unread = far?.unread.orEmpty()
        tidy(open + unread.keys)
        for ((name, why) in unread) once(name, "UNREAD   $name: $why")
        if (open.isEmpty()) return true
        fun refuse(name: String, why: String) {
            place.refuse(name, why)
            far?.refuse(name)
        }
        var good = true
        val left = open.toMutableSet()
        val refusals = linkedMapOf<String, String>()
        /** What a run asks that has not said so yet. Another table of the same run may say it, but no older run is asked for it. */
        val later = HashMap<String, Long>()
        // The same files may have been asked by a run that has ended since. The newest one counts, and an older one only if that says no.
        for (table in place.asked().sortedByDescending { it.approval }) {
            val names = open.filter { it in left && it in table.questions && later.getOrDefault(it, table.approval) == table.approval }
            if (names.isEmpty()) continue
            val approved = if (!due(table.name)) null else try { proof.of(table) } catch (later: NotYet) {
                null.also { once(table.name, "LATER    ${table.name}, ${names.size} questions: ${later.message}") }
            } catch (wrong: Refused) {
                for (name in names) refusals.putIfAbsent(name, "${wrong.message}")
                continue
            }
            if (approved == null) { for (name in names) later[name] = table.approval; continue }
            left -= names.toSet()
            out.println("PRESSED  ${table.stage} of ${table.images ?: table.commit} by ${approved.by} in run ${table.approval}")
            if (!answer(names, approved::requireOwn, ::refuse)) good = false
        }
        for (name in left - later.keys) refusals[name]?.let { why -> out.println("REFUSED  $name: $why"); refuse(name, why); good = false } ?: once(name, "WAITS    $name: no run of the button asks it yet. A person can answer it without the word watch")
        return good
    }

    /** Says a line only when it is another one than before about [name], and counts how often it was looked for: the next looks come later and later, up to one in half an hour. */
    private fun once(name: String, line: String) {
        val before = note(name)
        if (before?.second != line) out.println(line)
        Files.createDirectories(notes).resolve(name).writeWhole("${(before?.first ?: 0) + 1}\t${now().epochSecond}\n$line\n")
    }
    private fun note(name: String): Pair<Int, String>? = notes.resolve(name).takeIf { Files.isRegularFile(it) }?.let { file -> Files.readAllLines(file).let { it[0].substringBefore('\t').toInt() to it[1] } }

    private fun due(name: String): Boolean {
        val said = notes.resolve(name).takeIf { Files.isRegularFile(it) }?.let { Files.readAllLines(it)[0].split('\t') } ?: return true
        val pause = PAUSES[minOf(said[0].toInt(), PAUSES.size) - 1]
        return Duration.between(Instant.ofEpochSecond(said[1].toLong()), now()) >= pause
    }

    private fun tidy(there: List<String>) {
        if (!Files.isDirectory(notes)) return
        val known = there + place.asked().map { it.name }
        for (name in notes.entries()) if (name !in known) Files.delete(notes.resolve(name))
    }

    private companion object {
        val PAUSES = listOf(0L, 0, 0, 1, 1, 2, 5, 10, 30).map(Duration::ofMinutes)
    }
}
