// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir

class GitHubTest {
    @TempDir lateinit var dir: Path
    private val played = PlayedGitHub()
    private val hub = played.hub()

    @AfterEach fun close() = played.close()

    @Test fun `a file is not there only after a plain 404`() {
        played.release("one", "x.json" to "bytes")
        assertThat(hub.file("one", "x.json")!!.decodeToString()).isEqualTo("bytes")
        assertThat(hub.file("one", "y.json")).isNull()
        // The page redirects as for a file that is there, and the store has none: nobody knows what that means.
        played.fault = { if (it.startsWith("GET store")) 404 else null }
        assertThat(assertThrows<HubFailed> { hub.file("one", "x.json") }).hasMessageThat().contains("a redirect and then with 404")
        played.fault = { if (it.startsWith("GET web")) 500 else null }
        assertThat(assertThrows<HubFailed> { hub.file("one", "y.json") }).hasMessageThat().contains("cannot be read (it says 500")
        played.close()
        assertThrows<HubFailed> { hub.file("one", "y.json") }
    }

    @Test fun `a fault that passes is asked again, and no error is an answer`() {
        played.release("one")
        var times = 2
        played.fault = { if (times-- > 0) 502 else null }
        assertThat(hub.release("one")!!.tag).isEqualTo("one")
        assertThat(hub.release("two")).isNull()
        played.fault = { 403 }
        assertThat(assertThrows<HubFailed> { hub.release("two") }).hasMessageThat().contains("it says 403, played fault")
    }

    @Test fun `a list has every page`() {
        repeat(207) { played.tags["t$it"] = "c" }
        assertThat(hub.tags()).hasSize(207)
        assertThat(played.asked).containsExactly("GET tags", "GET tags", "GET tags")
    }

    @Test fun `a release that the list leaves out is there too`() {
        for (tag in listOf("one", "two", "three")) played.release(tag, "SHA256SUMS" to "x")
        played.unlisted += "two"
        played.tags["bare"] = "c"
        assertThat(hub.releases().map { it.tag }).containsExactly("one", "three", "two")
        assertThat(played.asked.filter { "releases/tags" in it }).containsExactly("GET releases/tags/two")
        // The page of a wave has no file by which it could be found.
        played.release("wave-7").text = "words"
        played.unlisted += "wave-7"
        assertThat(hub.releases().single { it.tag == "wave-7" }.text).isEqualTo("words")
    }

    @Test fun `everybody reads, and a draft is seen by those who may write`() {
        played.release("one", draft = true)
        assertThat(played.hub(null).releases()).isEmpty()
        assertThat(hub.releases().single().draft).isTrue()
        assertThrows<HubFailed> { played.hub(null).makeDraft(hub.releases().single()) }
        // The token of a job asks under its name, and no step takes it for one that may write.
        played.hub(asksOnly = true).let { asking -> assertThat(asking.releases()).hasSize(1); assertThat(asking.mayWrite).isFalse() }
        assertThat(listOf(hub, played.hub(null)).map { it.mayWrite }).containsExactly(true, false).inOrder()
        assertThat(played.changes).isEmpty()
    }

    @Test fun `a file is replaced only if somebody says so`() {
        played.release("one", "x" to "before")
        val file = Files.writeString(dir.resolve("other name"), "after")
        assertThat(assertThrows<HubFailed> { hub.upload("one", "x", file, replace = false) }).hasMessageThat().contains("has a x already")
        hub.upload("one", "x", file, replace = true)
        assertThat(played.changes).containsExactly("remove one/x", "upload one/x").inOrder()
        assertThat(played.text("one", "x")).isEqualTo("after")
        hub.download("one", "x", dir.resolve("back"))
        assertThat(Files.readString(dir.resolve("back"))).isEqualTo("after")
    }

    @Test fun `other words for a page leave it a pre-release that is never the latest`() {
        played.release("one", "x" to "y", beta = false).text = "before"
        hub.rewrite(hub.release("one")!!, "after")
        assertThat(played.changes).containsExactly("""change one body prerelease=true make_latest="false"""")
        hub.release("one")!!.let { assertThat(listOf(it.text, it.beta, it.files.size)).containsExactly("after", true, 1).inOrder() }
    }

    @Test fun `a commit of main and any other one`() {
        played.main += "c1"
        assertThat(hub.mainHas("c1")).isTrue()
        assertThat(hub.mainHas("c2")).isFalse()
    }
}
