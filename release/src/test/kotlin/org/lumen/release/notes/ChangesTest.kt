// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.notes

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.release.Checkout

/** In a small repository of its own, because the order of the files is that of Git. */
class ChangesTest {
    @TempDir lateinit var root: Path

    private fun git(day: Int, vararg words: String) = ProcessBuilder(listOf("git", "-c", "user.name=a", "-c", "user.email=a@b.c") + words).directory(root.toFile()).redirectErrorStream(true)
        .apply { environment() += mapOf("GIT_COMMITTER_DATE" to "2026-12-0${day}T00:00:00Z", "GIT_AUTHOR_DATE" to "2026-12-0${day}T00:00:00Z") }.start().run { val said = inputReader().readText(); check(waitFor() == 0) { said } }
    private fun put(name: String, text: String) { root.resolve(name).let { Files.createDirectories(it.parent); Files.writeString(it, text) } }
    private fun commit(day: Int, name: String, text: String) { put(name, text); git(day, "add", "-A"); git(day, "commit", "-qm", name) }

    @BeforeEach fun repository() {
        git(1, "init", "-q")
        put("changes/README.md", "how\n")
        commit(1, Changes.NEXT, "# Next\n\nWords.\n\n## Everybody\n\n- old one\n- old two\n\n## Others\n\n- other\n")
    }

    @Test fun `folding puts the newest change on top of the first list and leaves no file`() {
        commit(2, "changes/b.md", "- first\n  goes on\n")
        commit(3, "changes/a.md", "- second\n\n- third\n")
        put("changes/z.md", "- not in Git yet")
        assertThat(Changes(root).problems()).isEmpty()
        assertThat(Changes(root).fold()).isEqualTo(3)
        assertThat(Files.readString(root.resolve(Changes.NEXT))).isEqualTo("# Next\n\nWords.\n\n## Everybody\n\n- not in Git yet\n- second\n- third\n- first\n  goes on\n- old one\n- old two\n\n## Others\n\n- other\n")
        assertThat(Files.list(root.resolve("changes")).use { all -> all.map { "${it.fileName}" }.toList() }).containsExactly("README.md")
    }

    @Test fun `a file that is no list is found`() {
        put("changes/a.md", "Words\n- an item\n")
        put("changes/b.md", "\n")
        assertThat(Changes(root).problems()).containsExactly("changes/a.md has a line that is no item of a list: Words", "changes/b.md is empty")
    }

    @Test fun `the files of the checkout are lists`() {
        assertThat(Changes(Checkout.root).problems()).isEmpty()
    }
}
