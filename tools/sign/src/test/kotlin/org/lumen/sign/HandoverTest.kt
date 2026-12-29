// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermissions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.sign.Lab.refused

/** A question from the build computer that asks to the answer that it takes. */
internal class HandoverTest {
    @TempDir lateinit var t: Path
    private lateinit var place: Path
    private val handover by lazy { Handover(place) }

    @BeforeEach fun folder() { place = Files.createDirectory(t.resolve("handover")) }

    private fun ask(text: String, name: String = "SHA256SUMS") = Files.createTempDirectory(t, "source").let { source -> Lab.write(source.resolve(name), text); handover.ask(QuestionKind.SUMS, "g0111", "1.0.10-beta5", "a".repeat(64), source, listOf(name)) }
    private fun answered(question: Question) = question.also { handover.answer(it, Files.createDirectory(t.resolve("made${System.nanoTime()}")).also { made -> Lab.write(made.resolve("SHA256SUMS"), "signed") }) }

    /** The other side of this text is an archive of the signer that somebody has installed, and a build that is older than this checkout. */
    @Test fun `the two tables are written word for word`() {
        val question = ask("a kit\n")
        val file = "file\tSHA256SUMS\t${question.files.values.single().sha256}\t6\nEND\t1\n"
        assertThat(Files.readString(handover.folder(question).resolve("job.tsv"))).isEqualTo("lumen-sign-job\t1\nkind\tsums\nmodel\tg0111\nversion\t1.0.10-beta5\ncertificate\t${"a".repeat(64)}\n$file")
        assertThat(question.name).isEqualTo("sums-g0111-${question.sha256.take(16)}")
        answered(question)
        assertThat(Files.readString(handover.folder(question).resolve("answer.tsv"))).isEqualTo("lumen-sign-answer\t1\njob\t${question.sha256}\nfile\tSHA256SUMS\t${FileFact.of(handover.folder(question).resolve("answer/SHA256SUMS")).sha256}\t6\nEND\t1\n")
    }

    @Test fun `the same question is asked once, and another file is another question`() {
        val first = ask("a kit\n")
        assertThat(ask("a kit\n").name).isEqualTo(first.name)
        assertThat(place.entries()).containsExactly(first.name)
        assertThat(ask("another kit\n").name).isNotEqualTo(first.name)
        assertThat(place.names().filter { it.startsWith(".") }).isEmpty()
    }

    /** The jobs of a runner write with umask 077, and the person who carries the questions is somebody else. */
    @Test fun `another account can read all of a question and lay the answer beside it`() {
        val folder = handover.folder(ask("a kit\n", "channel/update-x50.json"))
        val modes = Files.walk(folder).use { all -> all.toList() }.associate { "${folder.relativize(it)}" to PosixFilePermissions.toString(Files.getPosixFilePermissions(it)) }
        val (open, read) = "rwxrwxr-x" to "rw-r--r--"
        assertThat(modes).containsExactly("", open, "ask", open, "ask/channel", open, "ask/channel/update-x50.json", read, "job.tsv", read)
    }

    @Test fun `an old question that another account has laid there holds nobody`() {
        val old = handover.folder(ask("old"))
        Files.setLastModifiedTime(old.resolve("job.tsv"), FileTime.fromMillis(1000))
        Lab.mode(old, "r-xr-xr-x")
        val new = try { ask("new") } finally { Lab.mode(old, "rwxr-xr-x") }
        assertThat(place.entries()).contains(new.name)
    }

    @Test fun `an old question goes when a new one comes, and nothing else does`() {
        val (old, new) = ask("old") to ask("new")
        val kept = Lab.write(place.resolve("notes/job.tsv"), "of somebody else")
        for (file in listOf(handover.folder(old).resolve("job.tsv"), kept)) Files.setLastModifiedTime(file, FileTime.fromMillis(1000))
        ask("new")
        assertThat(place.entries()).containsExactly(old.name, new.name, "notes")
        val newest = ask("newest")
        assertThat(place.entries()).containsExactly(new.name, newest.name, "notes")
    }

    @Test fun `an answer is taken when it is whole and about this question`() {
        val question = ask("a kit\n")
        assertThat(handover.answered(question)).isFalse()
        answered(question)
        assertThat(handover.answered(question)).isTrue()
        handover.take(question, t.resolve("taken"))
        assertThat(Files.readString(t.resolve("taken/SHA256SUMS"))).isEqualTo("signed")
        refused("is there already") { handover.take(question, t.resolve("taken")) }

        val other = answered(ask("another kit\n"))
        Files.copy(handover.folder(question).resolve("answer.tsv"), handover.folder(other).resolve("answer.tsv"), REPLACE_EXISTING)
        refused("answers another question") { handover.take(other, t.resolve("other")) }
        Lab.write(handover.folder(question).resolve("answer/SHA256SUMS"), "forged")
        refused("is not the file of its table") { handover.take(question, t.resolve("forged")) }
        assertThat(t.names().filter { "taken" !in it && ".answer-" in it || it.startsWith("forged") }).isEmpty()
    }

    @Test fun `a question that is not what its name says is refused`() {
        fun spoiled(words: String, change: (Path) -> Unit) { val question = ask(words); change(handover.folder(question)); refused(words) { handover.read(question.name); handover.requireAsked(question) } }
        spoiled("is not the file of its table") { Lab.write(it.resolve("ask/SHA256SUMS"), "CHANGED") }
        spoiled("has other files than its table") { Lab.write(it.resolve("ask/more"), "x") }
        spoiled("is cut off") { Files.writeString(it.resolve("job.tsv"), Files.readString(it.resolve("job.tsv")).dropLast(1)) }
        spoiled("is not a whole") { Files.writeString(it.resolve("job.tsv"), Files.readString(it.resolve("job.tsv")).replace("END\t1", "END\t2")) }
        spoiled("says something else than") { Files.writeString(it.resolve("job.tsv"), Files.readString(it.resolve("job.tsv")).replace("model\t", "colour\t")) }
        spoiled("has a damaged line") { Files.writeString(it.resolve("job.tsv"), Files.readString(it.resolve("job.tsv")).replace("\tSHA256SUMS", "\t../SHA256SUMS")) }
        spoiled("names no file, or not in their order") { folder -> folder.resolve("job.tsv").let { table -> Files.writeString(table, Files.readString(table).replace("END\t1", "file\tA\t${"a".repeat(64)}\t1\nEND\t2")) } }
        spoiled("is missing or no table") { Files.delete(it.resolve("job.tsv")) }
        val named = ask("named")
        Files.move(handover.folder(named), place.resolve("sums-g0100-${named.sha256.take(16)}"))
        refused("has another name than its question") { handover.read("sums-g0100-${named.sha256.take(16)}") }
    }

    @Test fun `what is no question is not asked`() {
        fun ask(kind: QuestionKind, certificate: String?, vararg names: String) { handover.ask(kind, "g0111", "1", certificate, Files.createDirectories(t.resolve("source")).also { for (name in names) if (!name.startsWith("/")) Lab.write(it.resolve(name), "x") }, names.toList()) }
        refused("names no certificate") { ask(QuestionKind.FILES, "a".repeat(64), "objects") }
        refused("names its certificate") { ask(QuestionKind.SUMS, null, "SHA256SUMS") }
        refused("without a file") { ask(QuestionKind.SUMS, "a".repeat(64)) }
        refused("no model with a version") { handover.ask(QuestionKind.SUMS, "g 1", "1", "a".repeat(64), t, emptyList()) }
        assertThat(place.names()).isEmpty()
    }
}
