// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.storelist.StoreLab
import org.lumen.imageplan.storelist.StoreLab.Companion.build
import org.lumen.imageplan.storelist.StoreLab.Companion.entry
import org.lumen.imageplan.storelist.StoreList
import org.lumen.imageplan.storelist.StoreSet
import org.lumen.imageplan.text
import org.lumen.release.Refused
import org.lumen.release.Web
import org.lumen.release.offers.State
import org.lumen.release.publish.Unsigned
import org.lumen.release.sha256

/** A press for Lumen Store from what the job has built to the page for the owner, and whatever goes wrong on the way. */
class StoreStageTest {
    @TempDir lateinit var dir: Path
    private lateinit var scene: StoreScene
    private var presses = 0
    @BeforeEach fun begin() { scene = StoreScene(dir.resolve("scene")) }
    @AfterEach fun end() = scene.close()

    private val handover get() = dir.resolve("handover")
    private fun stage(place: Path, refuses: List<String> = emptyList()) = StoreStage(scene.desk, place, handover) { refuses }
    private fun place(): Path = Files.createDirectories(dir.resolve("press-${presses++}"))
    /** As many rounds as the button would go, with the computer with the keys in between. */
    private fun take(place: Path): List<String> {
        for (round in 1..3) try { return stage(place).take() } catch (_: Unsigned) { scene.answer(handover) }
        error("it asks without an end")
    }
    private fun refused(words: String, act: () -> Unit) = assertThat(assertThrows<Refused>(act)).hasMessageThat().contains(words)
    private fun up() = scene.hub.changes.filter { it.startsWith("upload ") }.map { it.removePrefix("upload store/") }

    @Test fun `from the draft to the release in three rounds`() {
        val place = place().also { scene.lay(it) }
        val first = assertThrows<Unsigned> { stage(place).take() }.questions
        assertThat(first.keys.map { it.substringBeforeLast('-') }).containsExactlyElementsIn(StoreLab.MODELS.map { "packages-$it" } + "packages-modules")
        assertThrows<Unsigned> { stage(place).take() } // nobody has answered yet, and nothing is asked twice
        scene.answer(handover)
        assertThrows<Unsigned> { stage(place).take() }.let { waits ->
            assertThat(waits.questions.keys.single()).startsWith("store-modules-")
            assertThat(waits).hasMessageThat().isEqualTo("the signature: the lists") // this goes on a public page
        }
        scene.answer(handover)
        val lines = stage(place).take()
        assertThat(lines).containsExactlyElementsIn(listOf("the lists go from 106 to 110, v3 stays at 13") + StoreLab.MODELS.map { "$it 110: done" }).inOrder()
        assertThat(scene.hub.changes).isEmpty()
        stage(place).release()
        // The lists of before go first, for the way back. The signature of v4 is the last file.
        assertThat(up()).containsExactlyElementsIn(listOf("v3-106.json", "v3-106.json.sig", "v4-106.json", "v4-106.json.sig") + StoreLab.MODELS.map { "core-host-6-$it.apk" } + listOf("fan-1.apk", "published-110.tsv", "v3-110.json", "v3-110.json.sig", "v4-110.json", "v4-110.json.sig")).inOrder()
        assertThat(scene.hub.changes.first()).contains("prerelease=true")
        val out = scene.desk.sets.released(110)
        assertThat(out.v3.bytes).isEqualTo(scene.live.v3.bytes)
        for ((id, model) in listOf("fan" to "h0061", "core-host" to "g0100")) out.v4.said.build(id, model).let { build ->
            assertWithMessage(id).that(build.text("sha256")).isEqualTo(java.util.HexFormat.of().formatHex(sha256(scene.hub.of("store").files.getValue(StoreSeal.name(build)))))
        }
        // Once more: everything is found as done.
        val before = up()
        stage(place).release()
        scene.serve(out)
        stage(place).release()
        assertThat(up()).isEqualTo(before)
        offers(place)
    }

    /** What a user gets, asked on the day of that press. */
    private fun offers(place: Path) {
        fun wrong() = StoreOffers(scene.desk, Web(Duration.ZERO)).answers(setOf("g0111")).filter { it.state == State.WRONG }.map { it.why }
        // Of the entries that nobody has named the server has the files already.
        val builds = scene.desk.sets.released(110).v4.entries.values.flatMap(StoreList::builds).filter { build -> "g0111" in build.getAsJsonArray("models").map { it.asString } }
        for (build in builds) build.text("url").substringAfter("/store/").let { name -> scene.server[name] = scene.hub.of("store").files[name.substringAfterLast('/')] ?: ByteArray(build.get("size").asInt) }
        assertThat(wrong()).isEmpty()
        scene.server["v3/apk/fan/fan-1.apk"] = ByteArray(scene.server.getValue("v3/apk/fan/fan-1.apk").size)
        assertThat(wrong()).containsExactly("fan-1.apk is another file than the lists say")
        scene.server -= "v3/apk/fan/fan-1.apk"
        assertThat(wrong()).containsExactly("fan-1.apk is not on the server")
        scene.serve(scene.live)
        assertThat(wrong().single()).contains("the server has not taken the lists of the release yet")
        assertThat(place).isNotNull()
    }

    @Test fun `an upload that breaks off goes on`() {
        val place = place().also { scene.lay(it) }
        take(place)
        val all = 15
        for (n in 1..all) {
            var left = n
            scene.hub.fault = { words -> if (words.startsWith("POST uploads") && --left == 0) 500 else null }
            val stopped = runCatching { stage(place).release() }.isFailure
            assertWithMessage("$n").that(stopped).isEqualTo(up().size < all)
            // Before the last signature the server sees no whole set.
            if (stopped) assertThat(scene.desk.sets.newest(scene.desk.names).serial).isEqualTo(106)
        }
        scene.hub.fault = { null }
        stage(place).release()
        assertThat(up()).hasSize(all)
        assertThat(up().toSet()).hasSize(all)
    }

    @Test fun `of two presses with one serial the first one wins`() {
        val (one, two) = place().also { scene.lay(it) } to place().also { place -> scene.lay(place) { it.build("fan", "g0111").add("changes", StoreLab.texts("Another text.")) } }
        take(one); take(two)
        stage(one).release()
        val before = scene.hub.changes.toList()
        refused("the lists 110 are out by now, and this press began from 106") { stage(two).release() }
        refused("the lists 110 are out by now") { stage(place().also { scene.lay(it) }).take() }
        // Also when the lists of the first one are not whole yet.
        scene.hub.of("store").files.remove("v4-110.json.sig")
        refused("v4-110.json is on the release store with other bytes, and nothing there is replaced") { stage(two).release() }
        assertThat(scene.hub.changes).isEqualTo(before)
    }

    @Test fun `lists that hold more than the press`() {
        fun spoilt(words: String, edit: (JsonObject) -> Unit) = refused(words) { stage(place().also { scene.lay(it, edit = edit) }).take() }
        spoilt("nobody has named clipguard") { it.entry("clipguard").addProperty("icon", "x") }
        spoilt("has 401 signs") { it.build("fan", "g0111").add("changes", StoreLab.texts("a".repeat(401))) }
        spoilt("core-host-6-g0111.apk is another file than the lists say") { it.build("core-host", "g0111").addProperty("size", 7) }
        refused("night-1.apk is in no list") { stage(place().also { place -> Files.write(scene.lay(place).apk.resolve("night-1.apk"), scene.packed("org.lumen.module.night", 1)) }).take() }
        refused("fan-1.apk is not there") { stage(place().also { place -> Files.delete(scene.lay(place).apk.resolve("fan-1.apk")) }).take() }
        // The build computer says that something else is live.
        refused("the lists from which this press began have no right signature") { stage(place().also { scene.lay(it, base = StoreSet(scene.live.v3, scene.lab.list(scene.live.v4, 105), scene.live.signatures)) }).take() }
        assertThat(scene.hub.changes).isEmpty()
    }

    @Test fun `a wrong answer and a Store that does not read the lists`() {
        val place = place().also { scene.lay(it) }
        assertThrows<Unsigned> { stage(place).take() }
        org.lumen.release.publish.answerAll(handover) { _, bytes -> bytes } // not signed at all
        refused("is not the one of this press") { stage(place).take() }
        handover.toFile().deleteRecursively()
        assertThrows<Unsigned> { stage(place).take() }
        scene.answer(handover)
        refused("the Store of x refuses v4") { stage(place, listOf("the Store of x refuses v4: text ru")).take() }
        assertThrows<Unsigned> { stage(place).take() }
        org.lumen.release.publish.answerAll(handover) { _, _ -> ByteArray(256) }
        refused("the signature of v4/catalog.json is not by the key of the modules") { stage(place).take() }
    }

    @Test fun `the way back has the lists of before with a higher serial`() {
        val first = place().also { scene.lay(it) }
        take(first)
        stage(first).release()
        val out = scene.desk.sets.released(110)
        val place = place()
        scene.lay(place, base = out, back = true, draft = StoreSet(out.v3, scene.lab.list(scene.live.v4, 111)))
        assertThat(take(place).first()).isEqualTo("the lists go from 110 to 111, v3 stays at 13")
        stage(place).release()
        assertThat(scene.desk.sets.newest(scene.desk.names).v4.entries).isEqualTo(scene.live.v4.entries)
        assertThat(up().takeLast(4)).containsExactly("v3-111.json", "v3-111.json.sig", "v4-111.json", "v4-111.json.sig").inOrder()
        val page = Files.createDirectories(dir.resolve("page"))
        fun report(version: String, publish: String = "success") = StoreReport(scene.desk).write("fan core", version, StoreLab.MODELS.toList(), "ask=success,build=success,publish=$publish,offers=success", page).let { Files.readString(page.resolve("summary.md")) }
        report("back").let { said -> assertThat(said).contains("Taken back in Lumen Store"); assertThat(said).contains("| Cooling fan | 1.0 | XGIMI X50 Ultra Max"); assertThat(said).doesNotContain("version `back`. Everything else") }
        assertThat(report("auto", "failure")).contains("Nothing went into Lumen Store")
        // The page of the first press is that of the first two sets.
        for (name in up().takeLast(4)) scene.hub.of("store").files -= name
        report("auto").let { said ->
            assertThat(said).contains("| Lumen Core | 0.6 | ")
            assertThat(said).contains("The lists go from 106 to 110")
            assertThat(said).contains("the same button with models `${StoreLab.MODELS.joinToString(" ")}`, kind `store`, store `fan core` and version `back`")
        }
    }

    @Test fun `a module for the first Stores too changes both lists`() {
        val place = place()
        val draft = scene.lay(place).draft()
        val fan = draft.v4.entries.getValue("fan")
        val v3 = scene.lab.list(draft.v3, 20) { said -> said.getAsJsonArray("modules").add(fan.deepCopy()) }
        StoreFiles(place.resolve("files")).write(StoreFiles.DRAFT, StoreSet(v3, draft.v4))
        assertThat(take(place).first()).isEqualTo("the lists go from 106 to 110, v3 from 13 to 20")
        stage(place).release()
        val out = scene.desk.sets.released(110)
        assertThat(out.v3.serial).isEqualTo(20)
        assertThat(out.v3.entries["fan"]).isEqualTo(out.v4.entries["fan"])
    }

    @Test fun `the seal changes the digest and the size and nothing else`() {
        val place = place()
        val files = scene.lay(place)
        val signed = Files.createDirectories(place.resolve("signed"))
        for (file in Files.list(files.apk).use { it.toList() }) Files.write(signed.resolve(file.fileName), Files.readAllBytes(file) + 7)
        val (before, after) = files.draft().v4 to StoreSeal.seal(files.draft().v4, files.apk, signed)
        val changed = before.bytes.decodeToString().lines().zip(after.bytes.decodeToString().lines()).filter { it.first != it.second }
        assertThat(changed).hasSize(2 * 6)
        assertThat(changed.map { it.second.trim().substringBefore(':') }.toSet()).containsExactly("\"sha256\"", "\"size\"")
        assertThat(StoreSeal.seal(files.draft().v3, files.apk, signed).bytes).isEqualTo(files.draft().v3.bytes)
    }
}
