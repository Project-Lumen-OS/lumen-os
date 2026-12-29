// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermissions
import kotlin.random.Random
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.packsign.SignOrderRow

/** The questions of another computer, over the real rsync and a stand-in for ssh: what comes over the line, what does not come twice, and that nobody sees half an answer. */
internal class FarPlaceTest {
    @TempDir lateinit var t: Path
    private val place by lazy { Files.createDirectory(t.resolve("handover")) }
    private val handover by lazy { Handover(place) }
    private val asked = mutableListOf<String>()
    private val fetched = mutableListOf<String>()
    private var cut = false

    private fun ask(model: String, vararg files: ByteArray): Question {
        val source = Files.createTempDirectory(t, "source")
        val names = files.map { bytes -> Lab.write(source.resolve("draft"), bytes).let { draft -> "objects/${FileFact.of(draft).sha256}".also { Files.createDirectories(source.resolve("objects")); Files.move(draft, source.resolve(it)) } } }
        Lab.write(source.resolve("$model/order.tsv"), model)
        return handover.ask(QuestionKind.FILES, model, "1.0.10-beta5", null, source, names + "$model/order.tsv")
    }

    /** The folder through the real rsync, which tells [each] what it is asked first. */
    private fun far(each: (List<String>, String?) -> Unit = { _, _ -> }): FarPlace {
        val ssh = Lab.write(t.resolve("ssh"), "#!/bin/sh\n[ \"\$1\" = far ] || exit 9\nshift\nexec \"\$@\"\n").also { Lab.mode(it, "rwx------") }
        return FarPlace("far:$place", t.resolve("work")) { words, input -> each(words, input); run(listOf("rsync") + words, mapOf("RSYNC_RSH" to "$ssh"), input) }
    }

    /** Signs with a few bytes behind each file. */
    private fun answer(vararg names: String, check: Boolean = false): Pair<Boolean, String> {
        fetched.clear()
        val out = ByteArrayOutputStream()
        val far = far { words, input ->
            input?.lines()?.filter { it.isNotEmpty() }?.let(fetched::addAll)
            if (cut && words.first() == "-t") throw LineBroken("the line is gone")
        }
        val good = Answers(Handover(far.here), far.here, Lab.closed(t.resolve("keys")), { folder, model, only ->
            asked += model
            if (only) null else folder.names().filter { it.startsWith("objects/") }.associate { name ->
                val made = Lab.write(t.resolve("made/draft"), Files.readAllBytes(folder.resolve(name)) + " signed".encodeToByteArray())
                SignOrderRow("system/${name.takeLast(8)}.apk", "apk", "platform", name.removePrefix("objects/"), 1, emptyMap()) to Files.move(made, made.resolveSibling(FileFact.of(made).sha256), REPLACE_EXISTING)
            } to "the table"
        }, PrintStream(out)).answer(names.toList(), check, far)
        return good to out.toString()
    }

    @Test fun `a file that two questions have comes once, and never again`() {
        val big = Random(1).nextBytes(1 shl 20)
        val (one, two) = ask("g0111", big, "one".encodeToByteArray()) to ask("g0063", big, "two".encodeToByteArray())
        // Somebody is still at work on it, or was killed there: nobody else can read it, and that ends no look.
        Lab.closed(place.resolve(".ask-half/ask")).also { Lab.mode(it.parent, "---------") }
        assertThat(answer().second).contains("5 files taken")
        assertThat(asked).containsExactly("g0063", "g0111")
        for (question in listOf(one, two)) {
            handover.take(question, t.resolve(question.model))
            for (name in question.files.keys.filter { it.startsWith("objects/") }) assertThat(Files.readAllBytes(t.resolve(question.model).resolve(name))).isEqualTo(Files.readAllBytes(place.resolve(question.name).resolve("ask").resolve(name)) + " signed".encodeToByteArray())
        }
        answer()
        assertThat(fetched to asked.size).isEqualTo(emptyList<String>() to 2)
        ask("g0100", big, "three".encodeToByteArray())
        answer()
        assertThat(fetched.size to asked.size).isEqualTo(2 to 3)
        Lab.mode(place.resolve(".ask-half"), "rwx------")
    }

    @Test fun `only the named question is answered, and a look answers none`() {
        val (one, two) = ask("g0111", "one".encodeToByteArray()) to ask("g0063", "two".encodeToByteArray())
        val (good, said) = answer(one.name, check = true)
        assertThat(good).isTrue()
        assertThat(said).contains("CHECKED  ${one.name}")
        assertThat(said).doesNotContain(two.name)
        assertThat(handover.answered(one)).isFalse()
        assertThat(answer(one.name).first).isTrue()
        assertThat(handover.answered(one) to handover.answered(two)).isEqualTo(true to false)
        Lab.refused("there is no question files-g0111-nothing") { answer("files-g0111-nothing") }
    }

    @Test fun `an answer counts when it is whole`() {
        val question = ask("g0111", "one".encodeToByteArray())
        cut = true
        assertThat(answer().first).isFalse()
        assertThat(handover.answered(question)).isFalse()
        cut = false
        assertThat(answer().first).isTrue()
        assertThat(handover.answered(question)).isTrue()
    }

    @Test fun `a file that is not the one of its table ends it`() {
        val question = ask("g0111", "one".encodeToByteArray())
        Lab.write(place.resolve(question.name).resolve("ask").resolve(question.files.keys.first { it.startsWith("objects/") }), "two")
        val good = ask("g0063", "three".encodeToByteArray())
        val (fine, said) = answer()
        assertThat(fine).isFalse()
        assertThat(said).contains("REFUSED  ${question.name}: ")
        assertThat(said).contains("is not the file of its table")
        assertThat(asked).containsExactly("g0063")
        assertThat(handover.answered(good)).isTrue()
    }

    /** An older commit writes for itself alone: the folder of its question is closed, or only the table in it. */
    @Test fun `a question that cannot be read over there stops itself and none of the others`() {
        val (closed, table, good) = listOf(ask("g0111", "one".encodeToByteArray()), ask("g0130", "two".encodeToByteArray()), ask("g0063", "three".encodeToByteArray()))
        Lab.mode(place.resolve(closed.name), "---------")
        Lab.mode(place.resolve(table.name).resolve(Handover.JOB), "---------")
        val out = ByteArrayOutputStream()
        val far = far()
        // A minute without news writes nothing, also when the same questions are still closed.
        fun look() = Watch(Handover(far.here), Proof({ null }), t.resolve("notes"), PrintStream(out)).look(far) { _, _, _ -> error("nobody has approved it") }.let { fine -> fine to out.toString().also { out.reset() } }
        val (fine, said) = look()
        assertThat(fine).isTrue()
        for (question in listOf(closed, table)) assertThat(said).containsMatch("(?m)^UNREAD   ${question.name}: .*Permission denied")
        assertThat(said).contains("WAITS    ${good.name}")
        assertThat(look()).isEqualTo(true to "")
        assertThat(Files.exists(place.resolve(Handover.SEEN))).isTrue()

        val (signed, told) = answer()
        assertThat(signed).isTrue()
        assertThat(told).contains("UNREAD   ${closed.name}: ")
        assertThat(asked).containsExactly("g0063")
        assertThat(handover.answered(good)).isTrue()
        // Whoever opens them gets the answer at the next look.
        Lab.mode(place.resolve(closed.name), "rwxrwxr-x")
        Lab.mode(place.resolve(table.name).resolve(Handover.JOB), "rw-r--r--")
        assertThat(answer().second).doesNotContain("UNREAD")
        assertThat(handover.answered(closed) && handover.answered(table)).isTrue()
    }

    @Test fun `a line that is broken is no closed question`() {
        ask("g0111", "one".encodeToByteArray())
        val far = FarPlace("far:$place", t.resolve("work")) { _, _ -> 255 to "no way there" }
        assertThat(assertThrows<LineBroken> { far.questions() }).hasMessageThat().contains("no way there")
    }

    /** As the watch does it: no two dots in a path, because rrsync over there takes none, and what is gone there goes here. */
    @Test fun `the folder over there is all that a restricted key needs`() {
        val question = ask("g0111", "one".encodeToByteArray())
        val words = mutableListOf<String>()
        val far = far { all, _ -> words += all }
        Lab.write(place.resolve("asked-${"0".repeat(64)}.tsv"), "a table\n")
        assertThat(far.questions()).containsExactly(question.name)
        assertThat(Files.readString(far.here.resolve("asked-${"0".repeat(64)}.tsv"))).isEqualTo("a table\n")
        far.fetch(question)
        far.seen()
        assertThat(Files.exists(place.resolve(Handover.SEEN))).isTrue()
        Handover(far.here).refuse(question.name, "a\nreason")
        far.refuse(question.name)
        assertThat(handover.refusal(question)).isEqualTo("a reason")
        Lab.write(far.here.resolve(question.name).resolve("answer/g0111/order.tsv"), "signed")
        Lab.write(far.here.resolve(question.name).resolve("answer.tsv"), "the answer")
        far.bring(question)
        assertThat(Files.readString(place.resolve(question.name).resolve("answer/g0111/order.tsv"))).isEqualTo("signed")
        assertThat(words.none { ".." in it }).isTrue()
        // The account that has asked reads the answer and takes it away one day. It is another one than the one that brings it.
        val answer = place.resolve(question.name).resolve("answer")
        for ((file, mode) in listOf(answer to "rwxrwxrwx", answer.resolve("g0111") to "rwxrwxrwx", answer.resolve("g0111/order.tsv") to "rw-r--r--", answer.resolveSibling("answer.tsv") to "rw-r--r--"))
            assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo(mode)
        place.resolve(question.name).wipe()
        assertThat(far.questions()).isEmpty()
        far.questions()
        assertThat(t.resolve("work/files").entries()).isEmpty()
    }
}
