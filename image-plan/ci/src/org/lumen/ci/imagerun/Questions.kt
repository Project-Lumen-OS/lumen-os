// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration
import java.time.Instant
import org.lumen.imageplan.approval.Asked

/**
 * The folder LUMEN_HANDOVER from the side of the workflows. Whoever needs a signature has laid a question there and left its name and digest in a file `waits`. Here all questions of one run become
 * the table [Asked], and the report says its name: the run of the public button hangs it out, and the computer with the keys finds there that the owner has pressed the button for exactly these questions.
 */
internal class Questions(env: Map<String, String>, private val now: () -> Instant = Instant::now) {
    private val place = env["LUMEN_HANDOVER"]?.takeIf { it.isNotBlank() }?.let(Path::of)?.takeIf { Files.isDirectory(it, NOFOLLOW_LINKS) } ?: refuse("this runner names no LUMEN_HANDOVER, where the computer with the keys finds what it has to sign, see docs/CI.md")

    /**
     * Lays [asked] down and says it in one sentence, which has the name for the public run. What the same run has asked already is no new question: when some of the answers are there, the table of all of them
     * stands for those that are left.
     */
    fun lay(asked: Asked): String {
        val there = earlier(asked)
        if (there == null) {
            val file = place.resolve(asked.name + Asked.ENDING)
            val draft = Files.createTempFile(place, ".asked-", "")
            try {
                Files.writeString(draft, asked.text)
                Files.setPosixFilePermissions(draft, PosixFilePermissions.fromString("rw-r--r--"))
                Files.move(draft, file, ATOMIC_MOVE, REPLACE_EXISTING)
            } finally { Files.deleteIfExists(draft) }
        }
        return "The computer with the keys is asked for it as `${(there ?: asked).name}`, and this goes on by itself when it has answered. ${seen()}"
    }

    /** The table of this run that has every question of [asked]. */
    private fun earlier(asked: Asked): Asked? = Files.list(place).use { all -> all.filter { Asked.FILE.matches("${it.fileName}") && Files.isRegularFile(it, NOFOLLOW_LINKS) }.toList() }.sorted()
        .mapNotNull { file -> try { Asked.read("${file.fileName}", Files.readString(file)) } catch (_: IllegalArgumentException) { null } }
        .firstOrNull { it.approval == asked.approval && it.commit == asked.commit && it.images == asked.images && it.stage == asked.stage && it.questions.entries.containsAll(asked.questions.entries) }

    /** When that computer has looked into the folder. It writes that down each time, so nobody waits for one that is off without knowing it. */
    private fun seen(): String {
        val last = try { Files.getLastModifiedTime(place.resolve(SEEN), NOFOLLOW_LINKS).toInstant() } catch (_: java.io.IOException) { return "It has never looked here by itself: turn its watch on, or start `signer.jar` there, see docs/CI.md." }
        val minutes = Duration.between(last, now()).toMinutes()
        return if (minutes < 10) "It is at work and looks every minute." else "It has not looked here for ${if (minutes < 120) "$minutes minutes" else "${minutes / 60} hours"}: is it on?"
    }

    companion object {
        /** Written by the watch of tools/sign, see Watch.kt there. */
        const val SEEN = "signer-seen"

        /** The questions in the [files] `waits`, each line with a name and a digest. */
        fun read(files: Collection<Path>): Map<String, String> = files.flatMap { file ->
            Files.readAllLines(file).filter { it.isNotEmpty() }.map { line -> line.split('\t').let { cells -> need(cells.size == 2 && SHA.matches(cells[1]), "a file about the questions is damaged"); cells[0] to cells[1] } }
        }.toMap()
    }
}
