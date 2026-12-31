// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.Registry
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.line
import org.lumen.imageplan.storelist.StoreLab
import org.lumen.imageplan.storelist.StoreLab.Companion.entry
import org.lumen.imageplan.storelist.StoreList.Companion.models
import org.lumen.imageplan.storelist.StoreSet
import org.lumen.release.Checkout
import org.lumen.release.Git
import org.lumen.release.publish.PlayedGitHub

/** The form of a press for Lumen Store, and everything that is said about it before anything is built. */
class StoreAskTest {
    @TempDir lateinit var dir: Path
    private val registry by lazy { Registry.load(Checkout.root.resolve("image-plan")) }
    private fun form(vararg fields: Pair<String, Any?>) = StoreForm.read(jsonObject(mapOf("target" to "choose", "models" to "g0111 family-titan", "kind" to "store", "store" to "fan core", "delivery" to "as_allowed", "version" to "auto", "revision" to "main", "images" to "") + fields).line(), registry)
    private fun refused(words: String, act: () -> Unit) = assertThat(assertThrows<Exception>(act)).hasMessageThat().contains(words)

    @Test fun `the form says what goes out and for whom`() {
        val good = form()
        assertThat(listOf(good.words, good.models, good.back, good.approval)).isEqualTo(listOf(listOf("fan", "core"), listOf("g0111", "h0061", "h0062", "h0063"), false, null))
        assertThat(form("target" to "family-titan", "models" to "", "store" to "core", "version" to "back", "approval" to "77").run { Triple(models.size, back, approval) }).isEqualTo(Triple(3, true, 77L))
        // What the button hands on means the same there, whatever main is by then.
        val handed = StoreForm.read(good.handOn("c".repeat(40)), registry)
        assertThat(handed.words to handed.models).isEqualTo(good.words to good.models)
        // The plan has the words of the title, or the gate of a stage would take it for another press.
        assertThat(handed.asked).containsExactly("g0111", "family-titan")
        assertThat(good.handOn("c".repeat(40))).contains("\"revision\": \"${"c".repeat(40)}\"")
    }

    @Test fun `what the form refuses`() {
        refused("core goes out only for models that somebody names, never for all of them") { form("target" to "all", "models" to "") }
        refused("never for all of them") { form("models" to "g0111 all") }
        assertThat(form("target" to "all", "models" to "", "version" to "back").models.size).isAtLeast(30)
        refused("version is auto, or back") { form("version" to "1.0") }
        refused("keep delivery on as_allowed") { form("delivery" to "live") }
        refused("leave the field images empty") { form("images" to "9001.${"0".repeat(40)}") }
        refused("the field store names what goes out") { form("store" to " ") }
        refused("this is no form for the Store") { form("kind" to "beta") }
        refused("unknown model or family") { form("models" to "g9999") }
        refused("choose a model") { form("models" to "") }
    }

    // ---- with releases that are out, and lists that are live

    private fun git(root: Path, vararg words: String) { ProcessBuilder(listOf("git", "-C", "$root", "-c", "user.name=n", "-c", "user.email=n@n") + words).redirectErrorStream(true).start().let { git -> String(git.inputStream.readAllBytes()).also { check(git.waitFor() == 0) { it } } } }
    /** The releases of the X50 up to beta37 and of the TITAN up to beta28, and the commit of today with the Core [code]. */
    private fun released(scene: StoreScene, code: Int = 6): String {
        fun put(name: String, text: String) { Files.writeString(scene.root.resolve(name).also { Files.createDirectories(it.parent) }, text) }
        fun head() = Git(scene.root).run("rev-parse", "HEAD").decodeToString().trim()
        fun tree(level: Int, core: Int, needs: String = "") {
            put("apps/core/lumen-module-api/src/org/lumen/moduleapi/CoreProtocol.java", "int API = $level;")
            put("apps/store/core_needs.tsv", needs)
            put("vendors/xgimi/platforms/mt9681/app/LumenProjector.layers", "app LumenProjector\nbase vendors/x/hal\n")
            put("vendors/x/hal/AndroidManifest.xml", "<manifest android:versionCode=\"$core\" android:versionName=\"0.$core\">")
            git(scene.root, "add", "--all"); git(scene.root, "commit", "-q", "--allow-empty", "-m", "x")
        }
        tree(13, 4)
        for (tag in listOf("x50-1.0.10-beta36", "x50max-1.0.10-beta36", "titannoir-1.0.10-beta27", "titanpro-1.0.10-beta27", "titanmax-1.0.10-beta27")) git(scene.root, "tag", tag)
        tree(16, 5)
        for (tag in listOf("x50-1.0.10-beta37", "x50max-1.0.10-beta37", "titannoir-1.0.10-beta28", "titanpro-1.0.10-beta28", "titanmax-1.0.10-beta28")) git(scene.root, "tag", tag)
        // The Core of today needs something that the images of the last releases were the first to have.
        tree(17, code, "host\t${head()}\tthe cover of the eye protection\n")
        return head()
    }
    private fun ask(scene: StoreScene, commit: String, words: String, vararg models: String = StoreLab.MODELS, back: Boolean = false) = StoreAsk(scene.desk).asked(StoreForm(words.split(' '), models.toList(), back, null), commit).lines

    @Test fun `the first press`() = StoreScene(dir.resolve("scene")).use { scene ->
        val commit = released(scene)
        val said = ask(scene, commit, "fan core").joinToString("\n")
        assertThat(said).contains("fan 1.0 (1), new in the Store")
        assertThat(said).contains("Lumen Core 0.6 (6) for g0100 g0111, from Lumen OS 1.0.10-beta37 on, after 4")
        assertThat(said).contains("from Lumen OS 1.0.10-beta28 on, after 4")
        assertThat(said).contains("the lists that are out: v4 106, v3 13")
        refused("fan needs Lumen Core 17, and no image of g0100 that is out has it or gets it from the Store. Put the word core into the field store too") { ask(scene, commit, "fan") }
        refused("there is no signed list from before 106") { ask(scene, commit, "fan core", back = true) }
        refused("store.toml has no airplay") { ask(scene, commit, "airplay") }
    }

    /** The first Core of this kind had the number of the images that were out already: everybody would have seen the module, and nobody could have got the Core. */
    @Test fun `a Core that the images have themselves`() = StoreScene(dir.resolve("scene")).use { scene ->
        refused("its own Core has the version code 5, and the one of today 5. Raise it in vendors/x/hal/AndroidManifest.xml") { ask(scene, released(scene, code = 5), "core") }
    }

    /** The build of that commit makes the lists of every press and gets the Lumen Core to put into them, whatever goes out. */
    @Test fun `every press asks whether the commit of the modules is checked`() = StoreScene(dir.resolve("scene")).use { scene ->
        val commit = released(scene)
        fun ask(words: String, back: Boolean) = StoreAsk(scene.desk(checked = true)).asked(StoreForm(words.split(' '), StoreLab.MODELS.toList(), back, null), commit)
        for ((words, back) in listOf("fan core" to false, "core" to false, "core" to true)) refused("of lumen-modules, which is not on its main") { ask(words, back) }
        scene.hub.main += scene.built
        refused("the checks of lumen-modules have not ended well") { ask("core", false) }
        scene.hub.runs["ci.yml"] = listOf(run(scene.built))
        ask("core", false)
        Unit
    }

    @Test fun `a package that lies on the release already is named before anything is built`() = StoreScene(dir.resolve("scene")).use { scene ->
        val commit = released(scene)
        scene.hub.release("store", "fan-1.apk" to "x", "core-host-6-g0100.apk" to "x", "fan-2.apk" to "x")
        val said = ask(scene, commit, "fan core")
        assertThat(said.single { "fan 1.0" in it }).contains("new in the Store. fan-1.apk is on the release store already, and nothing there is replaced")
        assertThat(said.single { "(6) for g0100 g0111" in it }).contains("after 4. core-host-6-g0100.apk is on the release store already")
        assertThat(said.single { "(6) for h0061" in it }).doesNotContain("already")
    }

    @Test fun `a version that is out already`() = StoreScene(dir.resolve("scene")).use { scene ->
        val commit = released(scene)
        scene.serve(scene.signed(scene.own(scene.lab.next())))
        refused("fan has the version 1, and the Store has 1 already") { ask(scene, commit, "fan") }
        refused("the Store has Lumen Core 6 for g0100 already, and this one is 6") { ask(scene, commit, "core") }
    }

    /** The press of 30 December ended well and had brought Turn off light on black frames to eleven projectors of twelve: the Store had no Core for the twelfth. */
    @Test fun `a projector whose Core is not in the Store is named and not left out`() = StoreScene(dir.resolve("scene")) { source ->
        Files.writeString(source.resolve("apps/modules/fan/store/entry.json"), """{"models": ["host"]}""")
    }.use { scene ->
        val commit = released(scene)
        scene.serve(scene.signed(scene.own(StoreSet(scene.live.v3, scene.lab.list(scene.live.v4, 107) { said ->
            said.entry("core-host").getAsJsonArray("builds").removeAll { build -> "h0063" in build.asJsonObject.models() }
        }))))
        refused("fan would not reach h0063: the Store has no Lumen Core there yet. Put the word core into the field store too, or leave them out") { ask(scene, commit, "fan") }
        assertThat(ask(scene, commit, "fan core").joinToString("\n")).contains("fan 1.0 (1), new in the Store")
    }

    @Test fun `only a checked commit of main of the modules`() = PlayedGitHub(ModulesSource.REPOSITORY).use { hub ->
        val commit = "c".repeat(40)
        fun ask() = ModulesSource(hub.hub(null), null).requireChecked(commit)
        refused("which is not on its main") { ask() }
        hub.main += commit
        refused("the checks of lumen-modules have not ended well for cccccccccccc") { ask() }
        for (other in listOf("event" to "pull_request", "head_branch" to "other", "conclusion" to "failure", "status" to "in_progress", "head_sha" to "d".repeat(40))) { hub.runs["ci.yml"] = listOf(run(commit, other)); refused("have not ended well") { ask() } }
        hub.runs["ci.yml"] = listOf(run(commit))
        ask()
    }
    private fun run(commit: String, vararg more: Pair<String, String>) = mapOf("head_sha" to commit, "event" to "push", "head_branch" to "main", "status" to "completed", "conclusion" to "success") + more

    @Test fun `the version of a Core is read where its recipe has it`() {
        for (model in Checkout.models.all.filter { it.hasImage }) assertWithMessage(model.id).that(CoreVersion.of(model) { name -> Checkout.root.resolve(name).takeIf { Files.isRegularFile(it) }?.let(Files::readString) }).isNotNull()
        val layers = "app LumenProjector\nversion   4 1.3\nbase x\n"
        assertThat(CoreVersion("a", 4, "1.3").raised(layers)).isEqualTo(layers.replace("4 1.3", "5 1.4"))
        val manifest = "<manifest\n    android:versionCode=\"6\"\n    android:versionName=\"0.9\">"
        assertThat(CoreVersion("a", 6, "0.9").raised(manifest)).isEqualTo("<manifest\n    android:versionCode=\"7\"\n    android:versionName=\"0.10\">")
        assertThat(CoreVersion("a", 111, "1.0.11").raised("version   111 1.0.11")).isEqualTo("version   112 1.0.12")
        refused("has not the one") { CoreVersion("a", 7, "0.9").raised(manifest) }
    }
}
