// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlin.random.Random
import org.junit.jupiter.api.Test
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

    /** Signs with a few bytes behind each file. */
    private fun answer(vararg names: String, check: Boolean = false): Pair<Boolean, String> {
        fetched.clear()
        val ssh = Lab.write(t.resolve("ssh"), "#!/bin/sh\n[ \"\$1\" = far ] || exit 9\nshift\nexec \"\$@\"\n").also { Lab.mode(it, "rwx------") }
        val out = ByteArrayOutputStream()
        val far = FarPlace("far:$place", t.resolve("work")) { words, input ->
            input?.lines()?.filter { it.isNotEmpty() }?.let(fetched::addAll)
            if (cut && words.first() == "-t") throw Refused("the line is gone")
            run(listOf("rsync") + words, mapOf("RSYNC_RSH" to "$ssh"), input).let { (code, said) -> need(code == 0) { said }; said }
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
        Files.createDirectory(place.resolve(".ask-half"))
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
        Lab.refused("is not the file of its table") { answer() }
        assertThat(asked).isEmpty()
    }
}
