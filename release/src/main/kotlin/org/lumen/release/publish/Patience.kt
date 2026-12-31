// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.approval.Asked
import org.lumen.sign.Handover

/**
 * How long a run of a workflow stays for the computer with the keys. That one answers within a minute or two, and to end this run and to begin another one takes longer.
 *
 * It stays only for a question that a run before this one has asked for the same press of the button, [approval]: the table [Asked] of that run has it. That table is written at the end of a run, and the next
 * one begins when its name hangs on the public page, see lumen.sh. A new question is in none, and nobody can answer it before this run has ended, so nobody waits for it.
 *
 * A runner that waits is busy. So the [seconds] are there once for all questions of a run, beginning with the first one that has no answer, and several models may wait at the same time. Without them, as in
 * everything that a person starts by hand, nobody waits at all. [now] and [rest] are the clock, in seconds.
 */
class Patience(private val approval: Long?, private val seconds: Long, private val now: () -> Long = { System.nanoTime() / 1_000_000_000 }, private val rest: (Long) -> Unit = { Thread.sleep(it * 1000) }, private val say: (String) -> Unit = {}) {
    private val end by lazy { now() + seconds }

    /**
     * Does [action], which asks in [place]. If it ends without an answer that is worth a wait, this waits for it and then does all of it once more. So what it asks others before a change is asked behind the
     * wait: in these minutes a person may take a release back, or his word. It has to hold no lock around this, or others would wait for the same answer.
     */
    fun <T> through(place: Path, action: () -> T): T {
        while (true) {
            try { return action() } catch (unsigned: Unsigned) { if (!came(place, unsigned.questions)) throw unsigned }
        }
    }

    /** Whether each of the [questions] gets an answer or a refusal in the time that is left. */
    private fun came(place: Path, questions: Map<String, String>): Boolean {
        if (approval == null || seconds <= 0 || questions.isEmpty() || !asked(place, questions)) return false
        val handover = Handover(place)
        if (now() < end) say("The computer with the keys has been asked for ${questions.keys.joinToString(" ")}, and this waits for it")
        while (now() < end) {
            rest(minOf(LOOK, end - now()))
            if (questions.keys.all(handover::settled)) return true
        }
        return false
    }

    private fun asked(place: Path, questions: Map<String, String>): Boolean = Files.list(place).use { all -> all.filter { Asked.FILE.matches("${it.fileName}") }.toList() }.any { file ->
        // One that is damaged or has gone meanwhile says nothing.
        val table = try { Asked.read("${file.fileName}", Files.readString(file)) } catch (_: IllegalArgumentException) { null } catch (_: IOException) { null }
        table?.approval == approval && questions.all { (name, sha256) -> table?.questions?.get(name) == sha256 }
    }

    companion object {
        val NONE = Patience(null, 0)
        /** Between two looks. */
        private const val LOOK = 5L
    }
}
