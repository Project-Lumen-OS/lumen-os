// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.generate

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** What a guard says and what a writer does, with a subject that makes one file and wants another one gone. */
class GenerateTest {
    @TempDir lateinit var root: File
    private val generate = Generate(mapOf("words" to Subject { tree -> mapOf("made/words.txt" to tree.text("words.tsv").uppercase(), "made/old.txt" to null) }))

    private fun file(name: String, text: String? = null) = File(root, name).also { if (text != null) { it.parentFile.mkdirs(); it.writeText(text) } }

    @Test fun `the guard names every file that is not what its program makes, and changes none`() {
        file("words.tsv", "one\n")
        file("made/old.txt", "left behind")
        assertThat(generate.apply(root, listOf("check"))).containsExactly("made/words.txt is not what ./gradlew generateWords makes", "made/old.txt is not what ./gradlew generateWords makes")
        assertThat(file("made/words.txt").exists()).isFalse()
        assertThat(file("made/old.txt").exists()).isTrue()
    }

    @Test fun `the writer makes them, and then the guard is content`() {
        file("words.tsv", "one\n")
        file("made/old.txt", "left behind")
        assertThat(generate.apply(root, listOf("write", "words"))).isEmpty()
        assertThat(file("made/words.txt").readText()).isEqualTo("ONE\n")
        assertThat(file("made/old.txt").exists()).isFalse()
        assertThat(generate.apply(root, listOf("check"))).isEmpty()
        file("words.tsv", "two\n")
        assertThat(generate.apply(root, listOf("check"))).hasSize(1)
    }

    @Test fun `a table that cannot be read is an answer with the name of its subject`() {
        assertThat(generate.apply(root, listOf("check"))).containsExactly("words: there is no words.tsv")
    }

    @Test fun `so is a table that somebody has written wrong`() {
        file("words.tsv", "one\ttwo\n1\n")
        val reads = Generate(mapOf("words" to Subject { tree -> mapOf("made/words.txt" to tree.table("words.tsv", "one", "two").joinToString { it["one"] }) }))
        assertThat(reads.apply(root, listOf("check")).single()).startsWith("words: words.tsv:2: 1 cells")
    }
}
