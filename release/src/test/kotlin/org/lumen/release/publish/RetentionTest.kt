// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.jsonObject
import org.lumen.release.Checkout
import org.lumen.release.Refused
import org.lumen.release.ReleaseTags

/** Which releases stay on GitHub, and that nothing goes that is not proven to be saved. */
class RetentionTest {
    @TempDir lateinit var dir: Path
    private val retention = Retention(ReleaseTags(Checkout.models.all))
    private val played = PlayedGitHub("Project-Lumen-OS/lumen-os")
    private val shelf = Shelf("lumen-os", 1, 2)
    @AfterEach fun close() = played.close()

    private fun release(tag: String, beta: Boolean = true, draft: Boolean = false, vararg files: String = arrayOf("a.img", "b.zip")) =
        HubRelease(tag.hashCode().toLong(), tag, draft, beta, files.mapIndexed { n, name -> HubFile(n.toLong(), name, 10L + n, true, "%064x".format((tag + name).hashCode().toLong() and 0xffffffff), "") })
    private fun kept(verdicts: List<Verdict>) = verdicts.filter { it.keep }.map { it.release.tag }

    @Test fun `each line keeps its stable, its beta and the one before`() {
        val releases = listOf(release("alpha", files = arrayOf("update-alpha-beta.json", "update-alpha-beta.json.sig")),
            release("alpha-1.0.9", beta = false), release("alpha-1.0.10", beta = false), release("alpha-1.1.0-beta1"), release("alpha-1.1.0-beta2"), release("alpha-1.1.0-beta10"), release("alpha-1.1.0-beta11", draft = true),
            release("beta-1.0.10-beta7"), release("beta-1.0.10-beta8", files = emptyArray()), release("beta-1.0.10-beta9"),
            release("gamma-1.0.10-beta3"), release("gamma-1.0.10", beta = false), release("gamma-1.0.11", beta = false, draft = true), release("odd-shape", draft = true), release("play-beta1"))
        val verdicts = retention.decide(shelf, releases, "alpha-1.0.10", mapOf("alpha-1.0.9" to setOf("a live list"), "alpha-1.0.8" to setOf("a page")))
        assertThat(verdicts.associate { it.release.tag to it.why }).containsExactlyEntriesIn(mapOf("alpha" to "update channel", "alpha-1.0.9" to "named by a live list", "alpha-1.0.10" to "Latest; newest stable",
            "alpha-1.1.0-beta1" to "older than the kept builds", "alpha-1.1.0-beta2" to "beta before the current", "alpha-1.1.0-beta10" to "current beta", "alpha-1.1.0-beta11" to "draft",
            "beta-1.0.10-beta7" to "beta before the current", "beta-1.0.10-beta8" to "no files left", "beta-1.0.10-beta9" to "current beta",
            "gamma-1.0.10-beta3" to "older than the kept builds", "gamma-1.0.10" to "newest stable", "gamma-1.0.11" to "draft", "odd-shape" to "draft", "play-beta1" to "not a version tag"))
        assertThat(kept(verdicts)).containsExactly("alpha", "alpha-1.0.9", "alpha-1.0.10", "alpha-1.1.0-beta2", "alpha-1.1.0-beta10", "beta-1.0.10-beta7", "beta-1.0.10-beta9", "gamma-1.0.10", "play-beta1")
    }

    /** It has no files and a number in its tag, and it is no old build: nobody would find what came out together. */
    @Test fun `the pages of the waves stay, and are the versions of nothing`() {
        val pages = listOf(release("wave-9", files = emptyArray()), release("wave-10", files = emptyArray()))
        assertThat(retention.decide(shelf, pages + release("x50-1.0.10", beta = false), "x50-1.0.10", emptyMap()).filter { it.keep && it.why == "not a version tag" }.map { it.release }).isEqualTo(pages)
        for (page in pages) assertThat(ReleaseTags(Checkout.models.all).of(page.tag)).isNull()
    }

    @Test fun `the versions of the app are one line`() {
        val app = listOf("index", "v1.0", "v1.0.12", "v1.0.13", "v1.0.14").map { release(it, beta = false) }
        assertThat(kept(retention.decide(Shelf("lumen-installer", 2, 2), app, "v1.0.14", emptyMap()))).containsExactly("index", "v1.0.13", "v1.0.14")
    }

    @Test fun `a model is one line under every name that it had`() {
        assertThat(listOf("g0114-1.0.10-beta5", "rs30ultra-g0114-1.0.10-beta6").map(retention::line).toSet()).containsExactly("model g0114")
        assertThat(retention.line("rs30ultra-1.0.10-beta14")).isEqualTo("model g0170") // its old name, and not that of the model which has it now
    }

    @Test fun `what a live file or a text names stays`() {
        val channel = "https://github.com/Project-Lumen-OS/lumen-os/releases/download/x50/update-x50-beta.json"
        val list = jsonObject("models" to listOf(jsonObject("manifest" to "$channel?x=1", "release" to "https://github.com/Project-Lumen-OS/lumen-os/releases/download/x50-{version}/")))
        fun tags(vararg files: Pair<String, JsonObject>) = Named().apply { read(files.toMap()) }.of("lumen-os").keys
        assertThat(tags("a/releases/download/index/catalog.json" to list, channel to jsonObject("version" to "1.0.10-beta5", "version_code" to 1001005))).containsExactly("x50", "x50-1.0.10-beta5")
        assertThat(assertThrows<Refused> { tags("a/releases/download/index/catalog.json" to list) }).hasMessageThat().contains("which is no live channel file")

        for ((name, text) in listOf("site/content/page.md" to "see github.com/Project-Lumen-OS/lumen-os/releases/download/x50-1.0.9/a.img. And kmuradoff/lumen-os/releases/tag/x50-1.0.8.", "site/content/releases.json" to "Project-Lumen-OS/lumen-os/releases/tag/x50-1.0.1",
            "site/.git/x.md" to "Project-Lumen-OS/lumen-os/releases/tag/x50-1.0.2", "site/picture.bin" to "Project-Lumen-OS/lumen-os/releases/tag/x50-1.0.3")) dir.resolve(name).let { Files.createDirectories(it.parent); Files.writeString(it, text) }
        val named = Named().apply { read(listOf(dir.resolve("site")), listOf("*/content/releases.json")) }
        assertThat(named.of("lumen-os").keys).containsExactly("x50-1.0.9", "x50-1.0.8")
        assertThat(named.of("lumen-installer")).isEmpty()
    }

    private val head = "repo\ttag\tasset\tsize\tsha256\n"
    private fun rows(release: HubRelease) = "lumen-os\t${release.tag}\trelease.json\t5\t${"0".repeat(64)}\n" + release.files.joinToString("") { "lumen-os\t${release.tag}\t${it.name}\t${it.size}\t${it.sha256}\n" }

    @Test fun `saved is only what the archive proves`() {
        val one = release("x50-1.0.9")
        val whole = head + rows(one)
        assertThat(Archive(whole).lacks("lumen-os", one)).isNull()
        assertThat(Archive(whole).lacks("lumen-installer", one)).isEqualTo("release.json is not saved")
        assertThat(Archive(whole.replace("release.json", "other.json")).lacks("lumen-os", one)).isEqualTo("release.json is not saved")
        for (wrong in listOf(whole.replace("a.img\t10", "a.img\t11"), whole.replace(one.files[1].sha256!!, "1".repeat(64)), whole.lines().filter { "a.img" !in it }.joinToString("\n"))) assertThat(Archive(wrong).lacks("lumen-os", one)).contains("is not saved with")
        assertThat(Archive(whole).lacks("lumen-os", HubRelease(1, one.tag, false, true, listOf(HubFile(1, "a.img", 10, true, null, ""))))).contains("gives no SHA-256")
        assertThrows<Refused> { Archive("tag\tasset\n") }
    }

    @Test fun `nothing is deleted as long as one release is not saved`() {
        played.latest = "x50-1.0.10"
        played.release("x50-1.0.10", beta = false)
        for (version in listOf("1.0.8", "1.0.9")) { played.release("x50-$version", "a.img" to version, beta = false); played.tags["x50-$version"] = "c" }
        val prune = Prune(mapOf(shelf to played.hub()), retention) {}
        val plan = prune.plan(emptyList(), emptyList())
        val gone = plan.filter { !it.keep }.map { it.release }
        assertThat(gone.map { it.tag }).containsExactly("x50-1.0.8", "x50-1.0.9")
        assertThat(assertThrows<Refused> { prune.delete(plan, Archive(head + rows(gone[0]))) }).hasMessageThat().contains("1 releases are not proven to be saved")
        assertThat(played.changes).isEmpty()
        prune.delete(plan, Archive(head + gone.joinToString("") { rows(it) }))
        assertThat(played.changes).containsExactly("delete x50-1.0.8", "delete tag x50-1.0.8", "delete x50-1.0.9", "delete tag x50-1.0.9").inOrder()
    }
}
