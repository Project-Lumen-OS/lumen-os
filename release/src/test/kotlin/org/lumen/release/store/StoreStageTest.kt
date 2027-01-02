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
import org.lumen.ci.imagerun.StoreMade
import org.lumen.imageplan.storelist.StoreLab
import org.lumen.imageplan.storelist.StoreLab.Companion.build
import org.lumen.imageplan.storelist.StoreLab.Companion.entry
import org.lumen.imageplan.storelist.StoreList
import org.lumen.imageplan.storelist.StoreSet
import org.lumen.imageplan.text
import org.lumen.release.Checkout
import org.lumen.release.Refused
import org.lumen.release.Web
import org.lumen.release.offers.State
import org.lumen.release.publish.Given
import org.lumen.release.publish.Patience
import org.lumen.release.publish.Release
import org.lumen.release.publish.Unsigned
import org.lumen.release.publish.hangOut
import org.lumen.release.hex
import org.lumen.release.sha256

/** A press for Lumen Store from what the job has built to the page for the owner, and whatever goes wrong on the way. */
class StoreStageTest {
    @TempDir lateinit var dir: Path
    private lateinit var scene: StoreScene
    private var presses = 0
    @BeforeEach fun begin() { scene = StoreScene(dir.resolve("scene")) }
    @AfterEach fun end() = scene.close()

    private val handover get() = dir.resolve("handover")
    private fun stage(place: Path, refuses: List<String> = emptyList(), patience: Patience = Patience.NONE) = StoreStage(scene.desk, place, handover, patience) { refuses }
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

    /** That page is about images, and its stage is one that a press for the Store does not have. */
    @Test fun `no page of a wave`() {
        scene.lay(dir.resolve("9.x/${StoreMade.PLACE}"))
        val given = listOf("stage" to "live-catalogue", "releases" to dir, "images" to "9.x", "handover" to handover, "commit" to "c", "report" to dir.resolve("report")).map { "${it.first}=${it.second}" }
        val token = Files.writeString(dir.resolve("token"), "t")
        refused("a press for the Store has no stage live-catalogue") { Release(Checkout.root, Given("releaseStage", given), mapOf("LUMEN_PUBLISH_TOKEN_FILE" to "$token"), {}, github = { _, _, _ -> scene.hub.hub() }).run("releaseStage") }
        assertThat(scene.hub.changes).isEmpty()
    }

    @Test fun `a stage waits for what its press has asked and not for what comes behind that`() {
        val place = place().also { scene.lay(it) }
        var rests = 0
        val patience = Patience(7, 360, { rests * 5L }, { rests++; scene.answer(handover) })
        assertThrows<Unsigned> { stage(place, patience = patience).take() }
        assertThat(rests).isEqualTo(0)
        hangOut(handover)
        // The packages come while it waits. The question about the lists is new, and its answer needs another run.
        assertThat(assertThrows<Unsigned> { stage(place, patience = patience).take() }.questions.keys.single()).startsWith("store-modules-")
        assertThat(rests).isEqualTo(1)
        hangOut(handover)
        assertThat(stage(place, patience = patience).take().first()).isEqualTo("the lists go from 106 to 110, v3 stays at 13")
        assertThat(rests).isEqualTo(2)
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
        // What was there before is asked for its first byte alone.
        val old = builds.map { it.text("url").substringAfter("/store/") }.first { "clipguard" in it }
        val bytes = scene.server.getValue(old)
        scene.server["v3/apk/fan/fan-1.apk"] = scene.hub.of("store").files.getValue("fan-1.apk")
        scene.server[old] = bytes + 7
        assertThat(wrong()).containsExactly("${old.substringAfterLast('/')} has another size than the lists say")
        scene.server -= old
        assertThat(wrong()).containsExactly("${old.substringAfterLast('/')} answers with 404")
        scene.server[old] = bytes
        assertThat(wrong()).isEmpty()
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

    /** Lumen HDR 1.3 and 1.4 went out like that: the build had nobody who brought the file, and every digest was right. */
    @Test fun `an add-on without the kernel module that its table names`() {
        val (rows, file) = "assets/lumen_kmod/kmod.rows" to "assets/lumen_kmod/curve_k1.ko"
        val code = "a curve".encodeToByteArray()
        val table = "# the curve\nko curve k1 lumen_kmod/curve_k1.ko ${sha256(code).hex()} api=1 params=mode\n".encodeToByteArray()
        refused("fan-1.apk names the kernel module curve and does not have lumen_kmod/curve_k1.ko") { stage(place().also { scene.lay(it, fan = mapOf(rows to table)) }).take() }
        refused("fan-1.apk has another lumen_kmod/curve_k1.ko than its table names") { stage(place().also { scene.lay(it, fan = mapOf(rows to table, file to byteArrayOf(1))) }).take() }
        assertThat(scene.hub.changes).isEmpty()
        take(place().also { scene.lay(it, fan = mapOf(rows to table, file to code)) })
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

    /** The first press and one behind it, whose lists have dropped the packages of the first: nobody needs those beside the new ones. The usual update, and the one that has to go back when it is bad. */
    @Test fun `the way back to a version that the lists have dropped`() {
        val first = place().also { scene.lay(it) }
        take(first)
        stage(first).release()
        val one = scene.desk.sets.released(110)
        val two = scene.signed(StoreSet(one.v3, scene.lab.list(one.v4, 111) { said -> for (build in listOf("fan", "core-host").flatMap { id -> StoreList.builds(said.entry(id)) }) if (build.text("version_name") in listOf("1.0", "0.6")) {
            val name = StoreSeal.name(build)
            val next = if (name == "fan-1.apk") "fan-2.apk" else name.replace("-6-", "-7-")
            build.addProperty("version_code", if (name == "fan-1.apk") 2 else 7)
            build.addProperty("url", build.text("url").replace(name, next))
        } }))
        scene.release(111, two)
        val place = place()
        scene.lay(place, base = two, back = true, draft = StoreSet(one.v3, scene.lab.list(one.v4, 112)))
        assertThat(take(place).first()).isEqualTo("the lists go from 111 to 112, v3 stays at 13")
        stage(place).release()
        assertThat(scene.desk.sets.newest(scene.desk.names).v4.entries).isEqualTo(one.v4.entries)
        // What no signed list has had is no way back.
        refused("no signed list has had these builds") { stage(place().also { scene.lay(it, base = scene.desk.sets.released(112), back = true, draft = StoreSet(one.v3, scene.lab.list(one.v4, 113) { said -> said.build("fan", "g0111").addProperty("size", 7) })) }).take() }
    }

    /** The build of lumen-modules may hand on whatever it likes, with lists that say the same. Only what the job before it has made gets the platform key. */
    @Test fun `another package in the place of a Lumen Core gets no question`() {
        fun other(spoil: (Path) -> Unit) = place().also { place ->
            val files = scene.lay(place)
            val bytes = scene.packed("org.lumen.x50.projector", 6) + 7
            Files.write(files.apk.resolve("core-host-6-g0111.apk"), bytes)
            val draft = files.draft()
            files.write(StoreFiles.DRAFT, StoreSet(draft.v3, scene.lab.list(draft.v4, 110) { said -> said.build("core-host", "g0111").run { addProperty("sha256", java.util.HexFormat.of().formatHex(sha256(bytes))); addProperty("size", bytes.size) } }))
            spoil(place)
        }
        refused("core-host-6-g0111.apk is not a Lumen Core that the job core has made, and it gets no platform key") { stage(other {}).take() }
        refused("is not a Lumen Core that the job core has made") { stage(other { Files.delete(it.resolve("cores.tsv")) }).take() }
        // A table of another press is none.
        refused("what was made belongs to another plan") { try { stage(place().also { place -> scene.lay(place); place.resolve("cores.tsv").let { Files.writeString(it, Files.readString(it).replace(Regex("plan\t[0-9a-f]"), "plan\tx")) } }).take() } catch (wrong: IllegalArgumentException) { throw Refused("${wrong.message}") } }
        assertThat(Files.exists(handover)).isFalse()
    }

    /** A press that broke off, or was taken back, has left its packages. The next one with the same version and other bytes hears it before its lists are signed, and what to do. */
    @Test fun `a package that lies on the release with other bytes`() {
        scene.hub.release("store", "fan-1.apk" to "another build")
        val place = place().also { scene.lay(it) }
        assertThrows<Unsigned> { stage(place).take() }
        scene.answer(handover)
        refused("fan-1.apk is on the release store already with other bytes, from a press that did not end, was taken back or was for other models, and nothing there is replaced. Raise the version by a pull request") { stage(place).take() }
        // The same file is no obstacle, and one whose upload broke off is none.
        scene.hub.of("store").files["fan-1.apk"] = Files.readAllBytes(place.resolve("signed/fan-1.apk"))
        assertThrows<Unsigned> { stage(place).take() }.let { assertThat(it.questions.keys.single()).startsWith("store-modules-") }
        scene.hub.of("store").files["fan-1.apk"] = byteArrayOf(1)
        scene.hub.of("store").broken += "fan-1.apk"
        assertThrows<Unsigned> { stage(place).take() }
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
