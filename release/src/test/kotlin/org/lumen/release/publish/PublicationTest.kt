// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts

/** What goes up in which half of a publication and in which order, what stops it before anything is changed, and what a second run leaves alone. */
class PublicationTest {
    @TempDir lateinit var dir: Path
    private val played = PlayedGitHub().apply { main += Neutral.COMMIT; release("z9x-1.0.10", beta = false); release("x50", "update-x50-beta.json" to """{"version_code":1,"trial_only":false}""", "update-x50-beta.json.sig" to "of before") }
    private val scene by lazy { Scene(dir) }
    private val facts = Neutral.facts("g0111", "1.0.10-beta5") as ReleaseFacts.Updates
    private val kit by lazy { scene.kit(facts) }
    private var store = emptyList<String>()
    private val passed = mutableListOf<String>()

    @AfterEach fun close() = played.close()

    private fun publication(of: ReleaseFacts = facts, token: String? = "t") = Publication(of, kit, played.hub(token), { store }, { folder, channels -> passed += "${dir.relativize(folder)} with ${dir.relativize(channels)}" }, scene::say)
    private fun refused(reason: String, action: () -> Unit) {
        val before = played.changes.toList()
        assertThat(assertThrows<Exception>(action)).hasMessageThat().contains(reason)
        assertThat(played.changes).isEqualTo(before)
    }
    private val files = listOf("BUILD_INFO.txt") + facts.assets
    private val channels = facts.channels.flatMap { listOf(it.file, "${it.file}.sig") }

    @Test fun `the files first, and the channels when all of them came back`() {
        refused("x50-1.0.10-beta5 is not out yet") { publication().channel() }
        publication().release()
        assertThat(played.changes).isEqualTo(listOf("""create x50-1.0.10-beta5 target_commitish="${Neutral.COMMIT}" name="${facts.title}" draft=false prerelease=true make_latest="false"""") + files.map { "upload x50-1.0.10-beta5/$it" })
        assertThat(played.text("x50", "update-x50-beta.json.sig")).isEqualTo("of before")
        assertThat(passed).containsExactly("kit with kit/channel", "kit with kit/channel", "kit/back with kit/channel").inOrder()
        assertThat(played.text(facts.tag, "BUILD_INFO.txt")).isEqualTo("tag=x50-1.0.10-beta5\nsource_commit=${Neutral.COMMIT}\n")
        played.changes.clear()

        publication().channel()
        // The first file of a channel is only created.
        assertThat(played.changes).containsExactly("remove x50/update-x50-beta.json", "upload x50/update-x50-beta.json", "remove x50/update-x50-beta.json.sig", "upload x50/update-x50-beta.json.sig", "upload x50/update-x50-test.json", "upload x50/update-x50-test.json.sig").inOrder()
        for (name in channels) assertThat(played.of("x50").files[name]).isEqualTo(Files.readAllBytes(kit.resolve("channel/$name")))
        assertThat(scene.read("kit/live_before/update-x50-beta.json.sig")).isEqualTo("of before")
        assertThat(Files.exists(kit.resolve("back"))).isFalse()
        played.changes.clear()

        // A run after that one changes nothing, and what was there before stays what a withdrawal gets.
        publication().release()
        publication().channel()
        assertThat(played.changes).isEmpty()
        assertThat(scene.read("kit/live_before/update-x50-beta.json.sig")).isEqualTo("of before")
        assertThat(Files.exists(kit.resolve("live_before/update-x50-test.json"))).isFalse()
    }

    @Test fun `a rehearsal changes nothing and needs no token`() {
        publication(token = null).rehearse()
        assertThat(played.changes).isEmpty()
        assertThat(played.asked.none { "POST" in it }).isTrue()
    }

    @Test fun `no channel before every file came back`() {
        publication().release()
        val name = facts.image
        played.of(facts.tag).files[name] = "damaged on the way.............................".encodeToByteArray()
        refused("$name came back as another file") { publication().channel() }
        played.of(facts.tag).files -= name
        refused("$name does not come down") { publication().channel() }
    }

    @Test fun `it goes on where it stopped`() {
        played.fault = { if (it.startsWith("POST uploads") && played.changes.size > 3) 502 else null }
        assertThat(assertThrows<HubFailed> { publication().release() }).hasMessageThat().contains("does not go up, the upload of")
        val done = played.changes.toList()
        played.fault = { null }
        played.changes.clear()
        publication().release()
        assertThat(played.changes).isEqualTo(files.drop(done.size - 1).map { "upload ${facts.tag}/$it" })
    }

    /** The button was pressed twice for one version, or an old failed run was started again after a newer one had published it. */
    @Test fun `what is out is never replaced`() {
        publication().release()
        publication().channel()
        val out = played.of(facts.tag).files.toMap()
        val offered = played.of("x50").files.toMap()
        // The second run has made the same version of the same commit, and its package has another time inside. It hears it in its dry run already.
        val whole = Files.readString(kit.resolve(facts.image))
        for (bytes in listOf(whole.reversed(), "$whole and more")) {
            scene.write("kit/${facts.image}", bytes)
            for (half in listOf(publication()::rehearse, publication()::release)) {
                refused("${facts.tag}/${facts.image} is out with other bytes, and what is out is never replaced") { half() }
                // Its channels offer the files of the first run by now, and that is not the reason which is given: the other models of this press go on without this one.
                assertThrows<Overtaken> { half() }
            }
        }
        // Not even the files that the first run has not brought up are taken from the second one.
        played.of(facts.tag).files -= "BUILD_INFO.txt"
        refused("is out with other bytes") { publication().release() }
        scene.write("kit/${facts.image}", whole)
        // The first one goes on, and only with what is missing.
        played.changes.clear()
        publication().release()
        assertThat(played.changes).containsExactly("upload ${facts.tag}/BUILD_INFO.txt")
        assertThat(played.of(facts.tag).files.mapValues { it.value.toList() }).isEqualTo(out.mapValues { it.value.toList() })
        assertThat(played.of("x50").files.mapValues { it.value.toList() }).isEqualTo(offered.mapValues { it.value.toList() })
        // GitHub keeps the beginning of an upload that broke off, as a file that is not whole. That one goes for the right one.
        played.of(facts.tag).run { files[facts.image] = "half".encodeToByteArray(); broken += facts.image }
        played.changes.clear()
        publication().release()
        assertThat(played.changes).containsExactly("remove ${facts.tag}/${facts.image}", "upload ${facts.tag}/${facts.image}").inOrder()
    }

    /** Two runs at the same moment: the other one has brought a file up between the questions and the upload. */
    @Test fun `a file that comes meanwhile stays`() {
        played.meanwhile = { if (it == "upload ${facts.tag}/BUILD_INFO.txt") played.of(facts.tag).files[facts.image] = "of another run".encodeToByteArray() }
        // Half of the files are ours by now, so it is a fault, and nobody goes on without a word.
        assertThat(assertThrows<Refused> { publication().release() }.let { (it is Overtaken) to it.message }).isEqualTo(false to "${facts.tag}/${facts.image} is out with other bytes, and what is out is never replaced. Another run has published this version first")
        assertThat(played.text(facts.tag, facts.image)).isEqualTo("of another run")
    }

    @Test fun `what stops it stops it before anything is changed`() {
        refused("GH_TOKEN is not set") { publication(token = null).release() }
        refused("has no update channel") { publication(Neutral.facts("g0109", "1.0.10-beta2")).channel() }
        store = listOf("store/v4: airplay has no build for g0111")
        refused("Lumen Store does not serve the apps that the image leaves out: store/v4") { publication().rehearse() }
        store = emptyList()
        for ((text, reason) in listOf("tag=x\n" to "names no full commit", "source_commit=${"f".repeat(40)}\n" to "is not on main", "source_commit=${Neutral.COMMIT}\nbid=/home" + "/somebody\n" to "bid has a path or an address", "source_commit=a\nsource_commit=b\n" to "source_commit twice")) {
            val whole = scene.read("kit/BUILD_INFO.txt")!!
            scene.write("kit/BUILD_INFO.txt", text)
            refused(reason) { publication().release() }
            scene.write("kit/BUILD_INFO.txt", whole)
        }
        played.of("x50").files["update-x50-beta.json"] = """{"version_code":1001099,"trial_only":false}""".encodeToByteArray()
        refused("is below the live 1001099") { publication().release() }
        played.of("x50").files -= "update-x50-beta.json"
        val out = played.release(facts.tag, beta = false)
        refused("is out already, as a normal release") { publication().release() }
        assertThrows<Overtaken> { publication().rehearse() } // another press of a stable
        out.beta = true
        played.tags[facts.tag] = "f".repeat(40)
        refused("is on ${"f".repeat(40)} and not on ${Neutral.COMMIT}") { publication().release() }
        played.releases -= out
        Files.delete(kit.resolve(facts.image))
        refused("the kit has no ${facts.image}") { publication().rehearse() }
    }

    @Test fun `a kit that does not pass goes nowhere`() {
        val red = Publication(facts, kit, played.hub(), { store }, { _, _ -> throw Refused("wrong sums") }, scene::say)
        for (half in listOf(red::rehearse, red::release, red::channel)) refused("wrong sums") { half() }
    }

    @Test fun `the deltas of a kit go up with it`() {
        for (name in DELTAS) scene.write("kit/$name", name)
        publication().release()
        assertThat(played.of(facts.tag).files.keys).containsExactlyElementsIn(files + DELTAS)
    }

    @Test fun `somebody marks another release as Latest meanwhile`() {
        played.meanwhile = { if (it.startsWith("upload")) played.latest = "x50-1.0.9" }
        assertThat(assertThrows<Refused> { publication().release() }).hasMessageThat().contains("was z9x-1.0.10 and is x50-1.0.9 now")
    }

    private companion object { val DELTAS = listOf("lumen-os-x50-1.0.10-beta5-nogms-from-1.0.10-beta4-ota.zip", "lumen-os-x50-1.0.10-beta5-nogms-from-1.0.10-beta4-payload_metadata.bin") }
}
