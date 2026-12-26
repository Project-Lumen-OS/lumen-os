// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.lumen.release.Refused

/** A channel never goes back, and nobody writes over what he has not seen. */
class ChannelGuardTest {
    @TempDir lateinit var dir: Path
    private val played = PlayedGitHub()
    private val channel = played.release("x50")

    @AfterEach fun close() = played.close()

    private fun offer(code: Int, more: String = "") = """{"version":"x","version_code":$code$more}"""
    private fun live(code: Int, more: String = "") { channel.files[NAME] = offer(code, more).encodeToByteArray(); channel.files["$NAME.sig"] = "old".encodeToByteArray() }
    private fun files(text: String = offer(16)) = listOf(Files.writeString(dir.resolve(NAME), text), Files.writeString(dir.resolve("$NAME.sig"), "new"))
    private fun guard(text: String = offer(16)) = ChannelGuard(played.hub(), "x50", files(text))
    private fun put(text: String = offer(16)) = guard(text).let { it.put(it.live()) {} }
    private fun refused(reason: String, action: () -> Unit) = assertThat(assertThrows<Refused>(action)).hasMessageThat().contains(reason)

    @Test fun `a set has every channel file with its signature and nothing else`() {
        val (json, signature) = files()
        val other = Files.writeString(dir.resolve("notes.txt"), "")
        for ((files, reason) in listOf(listOf(signature) to "has no channel file beside it", listOf(json) to "has no signature beside it", listOf(json, signature, other) to "notes.txt is neither", emptyList<Path>() to "there is no channel file"))
            refused(reason) { ChannelGuard(played.hub(), "x50", files) }
    }

    @ParameterizedTest @CsvSource(delimiter = '|', nullValues = ["-"], value = [
        "15 |                     | 16 |                     | -",
        "17 |                     | 16 |                     | is below the live 17",
        "16 | ,\"other\":1        | 16 |                     | the same version_code 16 as the live file with other bytes",
        "15 | ,\"trial_only\":true  | 16 | ,\"trial_only\":true  | -",
        "15 | ,\"trial_only\":true  | 16 | ,\"trial_only\":false | trial_only false differs from the live true",
        "15 | ,\"trial_only\":true  | 16 |                     | trial_only absent differs",
        "15 |                     | 16 | ,\"trial_only\":false | from the live absent",
        "15 | ,\"trial_only\":true  | 16 | ,\"trial_only\":1     | trial_only is no true or false",
        "15 | ,\"trial_only\":1     | 16 | ,\"trial_only\":1     | trial_only is no true or false",
        "15 | ,\"trial_only\":null  | 16 | ,\"trial_only\":null  | trial_only is no true or false",
    ])
    fun `what is out decides`(live: Int, said: String?, new: Int, says: String?, reason: String?) {
        live(live, said.orEmpty())
        val before = played.text("x50", NAME)
        if (reason == null) put(offer(new, says.orEmpty())) else refused(reason) { put(offer(new, says.orEmpty())) }
        assertThat(played.text("x50", NAME)).isEqualTo(if (reason == null) offer(new, says.orEmpty()) else before)
        if (reason != null) assertThat(played.changes).isEmpty()
    }

    @Test fun `what cannot be read is no first file`() {
        channel.files[NAME] = "<html>rate limited</html>".encodeToByteArray()
        refused("the live $NAME cannot be read") { put() }
        for (new in listOf("[]", """{"version_code":"16"}""", """{"version_code":true}""", """{"version_code":16,"trial_only":"no"}""")) { channel.files.clear(); refused("cannot be read") { put(new) } }
        live(15)
        for (name in listOf(NAME, "$NAME.sig")) {
            played.fault = { if (it == "GET web releases/download/x50/$name") 500 else null }
            assertThrows<HubFailed> { put() }
        }
        assertThat(played.changes).isEmpty()
    }

    @Test fun `a first file is only created, and a live one replaced`() {
        put()
        assertThat(played.changes).containsExactly("upload x50/$NAME", "upload x50/$NAME.sig").inOrder()
        played.changes.clear()
        put() // the very same files again
        assertThat(played.changes).isEmpty()
        put(offer(17))
        assertThat(played.changes).containsExactly("remove x50/$NAME", "upload x50/$NAME").inOrder()
        // A run that stopped between the two has left the signature out.
        channel.files -= "$NAME.sig"
        played.changes.clear()
        put(offer(17))
        assertThat(played.changes).containsExactly("upload x50/$NAME.sig")
    }

    @Test fun `a file that comes meanwhile is of somebody else`() {
        played.meanwhile = { if (it == "upload x50/$NAME") channel.files.putIfAbsent(NAME, offer(1).encodeToByteArray()) }
        refused("has come meanwhile and is not ours") { put() }
        assertThat(played.text("x50", NAME)).isEqualTo(offer(1))
        channel.files.clear()
        played.meanwhile = { if (it == "upload x50/$NAME") channel.files["$NAME.sig"] = "of somebody else".encodeToByteArray() }
        refused("$NAME.sig has come meanwhile") { put() }
        assertThat(played.text("x50", "$NAME.sig")).isEqualTo("of somebody else")
    }

    /** The first upload fails, and [change] happens at the same moment. */
    private fun broken(change: () -> Unit) {
        var once = true
        played.changes.clear()
        played.fault = { if (it.startsWith("POST uploads") && once) { once = false; change(); 502 } else null }
    }

    @Test fun `every try looks again`() {
        live(15)
        broken {}
        put()
        assertThat(played.text("x50", NAME)).isEqualTo(offer(16))
        for ((change, reason) in listOf(offer(99) to "is below the live 99", offer(15, ""","trial_only":true""") to "trial_only absent differs from the live true")) {
            live(15)
            broken { channel.files[NAME] = change.encodeToByteArray() } // the old one was removed already, and somebody else was faster
            refused(reason) { put() }
            assertThat(played.text("x50", NAME)).isEqualTo(change)
            assertThat(played.text("x50", "$NAME.sig")).isEqualTo("old")
        }
    }

    @Test fun `a file that a broken replacement has left away is only created`() {
        live(15)
        var tries = 0
        // The first try removes the old file and breaks off. Before the second one ends somebody else has put a file there, an older one that could be replaced.
        played.fault = { if (it.startsWith("POST uploads") && ++tries <= 2) { if (tries == 2) channel.files[NAME] = offer(1).encodeToByteArray(); 502 } else null }
        refused("has come meanwhile and is not ours") { put() }
        assertThat(played.text("x50", NAME)).isEqualTo(offer(1))
        assertThat(played.changes).containsExactly("remove x50/$NAME")
        assertThat(played.text("x50", "$NAME.sig")).isEqualTo("old")
    }

    @Test fun `a signature goes up only beside its file`() {
        for (change in listOf<() -> Unit>({ channel.files -= NAME }, { channel.files[NAME] = offer(15).encodeToByteArray() }, { channel.files[NAME] = offer(99).encodeToByteArray() })) {
            channel.files.clear()
            live(14)
            var up = false
            played.fault = { if (it.startsWith("POST uploads")) up = true else if (up && it.startsWith("GET web")) { up = false; change() }; null }
            assertThrows<Refused> { put() }
            assertThat(played.text("x50", "$NAME.sig")).isEqualTo("old")
        }
    }

    private companion object { const val NAME = "update-x50-beta.json" }
}
