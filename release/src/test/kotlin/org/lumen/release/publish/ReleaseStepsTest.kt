// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.release.Certificate
import org.lumen.release.Checkout
import org.lumen.release.Refused
import org.lumen.release.catalogue.Catalogue
import org.lumen.release.catalogue.LiveList
import org.lumen.release.catalogue.LiveLists
import org.lumen.release.catalogue.Recorded

/** The steps with their properties, on the real models, as far as these go without an image and without the network. */
class ReleaseStepsTest {
    @TempDir lateinit var dir: Path
    private val said = mutableListOf<String>()

    private fun run(task: String, vararg given: Pair<String, Any>, env: Map<String, String> = emptyMap()) { said.clear(); Release(Checkout.root, Given(task, given.map { "${it.first}=${it.second}" }), env, said::add).run(task) }
    private fun refused(reason: String, task: String, vararg given: Pair<String, Any>, env: Map<String, String> = emptyMap()) = assertThat(assertThrows<Refused> { run(task, *given, env = env) }).hasMessageThat().contains(reason)

    @Test fun `a step says which properties it lacks`() {
        refused("releaseGo needs -Ptag=... -Pcommit=... (docs/RELEASE.md)", "releaseGo", "work" to dir, "model" to "g0111")
        refused("releaseRun needs -Pimages=...", "releaseRun", "work" to dir, "images" to " ")
        refused("releaseStable needs -Pwork=... -Phandover=...", "releaseStable", "model" to "g0111", "imageVersion" to "1.0.10-beta5")
        refused("there is no step nothing", "releaseRun", "work" to dir, "images" to dir, "until" to "nothing")
        assertThat(ReleaseSteps().apply(Checkout.root.toFile(), listOf("releaseStatus"))).containsExactly("releaseStatus needs -Pwork=... (docs/RELEASE.md)")
    }

    @Test fun `the queue on the real table`() {
        run("releaseStatus", "work" to dir, "models" to "g0111, g0063")
        assertThat(said.map { it.substringBefore(' ') }).containsExactly("g0111", "g0063")
        run("releaseRun", "work" to dir, "images" to dir, "models" to "g0111", "freeGib" to 1)
        assertThat(said.first()).startsWith("WAITS    g0111 at image")
        // Which models are decided is another answer with each wave.
        val table = Files.readAllLines(Checkout.root.resolve("tools/release/wave.tsv")).filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split("\t") }
        for ((open, rows) in table.groupBy { it.last() == "open" })
            refused(if (open) "is held back with the word open in tools/release/wave.tsv" else "no dry run yet", "releaseGo", "work" to dir, "model" to rows.first().first(), "tag" to "a-tag", "commit" to "0".repeat(40))
        run("releaseAgain", "work" to dir, "model" to "g0111", "step" to "kit")
        run("releaseCheck")
        refused("the newest release is none", "releaseCheck", "tags" to Files.writeString(dir.resolve("tags"), "\n"))
    }

    @Test fun `nothing is published without the token and the tag of this release`() {
        refused("GH_TOKEN is not set", "releasePublish", "work" to dir, "models" to "g0111")
        val stable = arrayOf<Pair<String, Any>>("model" to "g0111", "imageVersion" to "1.0.10-beta5", "work" to dir.resolve("stable"), "handover" to dir)
        refused("-Preally=another-tag, and this is x50-1.0.10-beta5", "releaseStable", *stable, "really" to "another-tag", env = mapOf("GH_TOKEN" to "t"))
        refused("GH_TOKEN is not set", "releaseStable", *stable, "really" to "x50-1.0.10-beta5")
        refused("-Preally=x50, and this is x50-1.0.10-beta5", "releaseWithdraw", "model" to "g0111", "imageVersion" to "1.0.10-beta5", "before" to dir, "really" to "x50", env = mapOf("GH_TOKEN" to "t"))
        assertThat(ReleaseSteps().apply(Checkout.root.toFile(), listOf("releaseWithdraw", "model=g0092", "imageVersion=1.0.10-beta1", "before=-")).single()).contains("there is nothing to release")
    }

    @Test fun `a stage that publishes needs the token of this computer`() {
        fun stage(word: String) = arrayOf<Pair<String, Any>>("stage" to word, "releases" to dir, "images" to "9.x", "handover" to dir, "commit" to Neutral.COMMIT, "report" to dir.resolve("report"))
        for (word in listOf("release", "ota", "live-catalogue")) refused("has no LUMEN_PUBLISH_TOKEN_FILE", "releaseStage", *stage(word), env = mapOf("GH_TOKEN" to "t", "LUMEN_PUBLISH_TOKEN_FILE" to "$dir/none"))
        refused("there is no stage sign", "releaseStage", *stage("sign"))
        // An image that the table does not give out, and the page for everybody has no reason.
        Files.writeString(Files.createDirectory(dir.resolve("9.x")).resolve("models.tsv"), "g0111\t0.0.1\n")
        refused("the image of g0111 is 0.0.1", "releaseStage", *stage("take"))
        assertThat(Files.readString(dir.resolve("report"))).isEqualTo("* take stopped, the reason is in the log\n")
    }

    /** 30 December 2026: the press for the Dangbei S9 took the beta of a JMGO along that the owner had not opened, and only a rule of the app kept it out of the lists. */
    @Test fun `a press changes the rows of its own models in the lists and of no other one`() {
        Files.writeString(Files.createDirectory(dir.resolve("9.x")).resolve("models.tsv"), "g0153\t1.0.10-beta6\ng0111\t1.0.10-beta40\n")
        val asked = mutableListOf<Collection<String>?>()
        val given = listOf("stage" to "live-catalogue", "releases" to dir, "images" to "9.x", "handover" to dir, "commit" to Neutral.COMMIT, "report" to dir.resolve("report"))
        val token = Files.writeString(dir.resolve("token"), "t\n")
        Release(Checkout.root, Given("releaseStage", given.map { "${it.first}=${it.second}" }), mapOf("LUMEN_PUBLISH_TOKEN_FILE" to "$token"), said::add, { _, _, _, really, only, _, _, _ -> asked += only; really }).run("releaseStage")
        assertThat(asked).containsExactly(listOf("g0153", "g0111"))
        assertThat(Files.readString(dir.resolve("report"))).isEqualTo("* the lists of Lumen OS Live are out\n")
    }

    /** What release.sh says to the task: the press, and how long its runner may wait. */
    @Test fun `a stage waits in its place for what its press has asked before`() {
        Files.writeString(Files.createDirectory(dir.resolve("9.x")).resolve("models.tsv"), "g0111\t1.0.10-beta40\n")
        val handover = Files.createDirectory(dir.resolve("handover"))
        val token = Files.writeString(dir.resolve("token"), "t\n")
        var rests = 0
        fun stage(vararg more: Pair<String, Any>) {
            val given = listOf("stage" to "live-catalogue", "releases" to dir, "images" to "9.x", "handover" to handover, "commit" to Neutral.COMMIT, "report" to dir.resolve("report")) + more
            Release(Checkout.root, Given("releaseStage", given.map { "${it.first}=${it.second}" }), mapOf("LUMEN_PUBLISH_TOKEN_FILE" to "$token"), said::add, { _, work, _, _, _, _, sign, _ ->
                Files.writeString(work.resolve("catalog.json"), "{}")
                sign(Certificate(Neutral.certificate), work, 1, listOf("catalog.json"))
                true
            }, { rests++; answerAll(handover) }).run("releaseStage")
        }
        assertThrows<Unsigned> { stage("approval" to 7, "patience" to 360) }
        hangOut(handover)
        assertThrows<Unsigned> { stage() }
        assertThrows<Unsigned> { stage("approval" to 7) }
        assertThrows<Unsigned> { stage("patience" to 360) }
        assertThat(Files.readString(dir.resolve("report"))).isEqualTo("* the lists of Lumen OS Live wait for their signature\n")
        assertThat(rests).isEqualTo(0)
        stage("approval" to 7, "patience" to 360)
        assertThat(rests).isEqualTo(1)
        assertThat(said.single()).startsWith("The computer with the keys has been asked for catalogue-live-")
        assertThat(Files.readString(dir.resolve("report"))).isEqualTo("* the lists of Lumen OS Live are out\n")
    }

    /** Somebody takes the release back while the stage waits for the signature of the lists that name it, and makes the lists right himself: these say what is out, and nobody would look at them again. */
    @Test fun `lists that waited for their signature say what is out behind the wait`() {
        val all = Recorded().make()
        val names = LiveList.entries.flatMap { listOf(it.file, "${it.file}.sig") }
        val token = Files.writeString(dir.resolve("token"), "t\n")
        for (back in listOf(false, true)) PlayedGitHub().use { played ->
            val place = Files.createDirectory(dir.resolve("back-$back"))
            val handover = Files.createDirectory(place.resolve("handover"))
            Files.writeString(Files.createDirectory(place.resolve("9.x")).resolve("models.tsv"), "g0111\t1.0.10-beta40\n")
            val index = played.release("index", beta = false)
            for (list in LiveList.entries) Catalogue(100, all.rows.take(3), all.makers).text(list).encodeToByteArray().let { index.files += mapOf(list.file to it, "${list.file}.sig" to Neutral.signature(it)) }
            val before = index.files.toMap()
            var (rows, rests) = all.rows to 0
            fun stage() = Release(Checkout.root, Given("releaseStage", listOf("stage" to "live-catalogue", "releases" to place, "images" to "9.x", "handover" to handover, "commit" to Neutral.COMMIT, "report" to place.resolve("report"), "approval" to 7, "patience" to 360).map { "${it.first}=${it.second}" }),
                mapOf("LUMEN_PUBLISH_TOKEN_FILE" to "$token"), said::add, { _, work, _, really, _, _, sign, say ->
                    val certificate = Certificate(Neutral.certificate)
                    LiveLists(work.resolve("new"), "one", played.hub(), certificate, { folder, serial, files -> sign(certificate, folder, serial, files) }, say).run(1000, really, emptyMap()) { serial -> Catalogue(serial, rows, all.makers) }
                }, { rests++; if (back) rows = all.rows.take(3); answerAll(handover) }).run("releaseStage")
            assertThrows<Unsigned> { stage() }
            hangOut(handover)
            stage()
            assertThat(rests).isEqualTo(1)
            assertThat(Files.readString(place.resolve("report"))).isEqualTo("* the lists of Lumen OS Live are ${if (back) "right already" else "out"}\n")
            assertThat(played.changes.filter { it.startsWith("upload ") }.map { it.removePrefix("upload index/") }).let { if (back) it.isEmpty() else it.containsExactlyElementsIn(names) }
            assertThat(names.all { index.files.getValue(it).contentEquals(before.getValue(it)) }).isEqualTo(back)
        }
    }

    @Test fun `a signature that is missing leaves its mark for the workflow`() {
        Files.writeString(Files.createDirectories(dir.resolve("order/objects")).resolve("a".repeat(64)), "x")
        Files.writeString(Files.createDirectory(dir.resolve("order/g0111")).resolve("order.tsv"), "x\t${"a".repeat(64)}\n")
        Files.createDirectory(dir.resolve("handover"))
        fun ask(version: String) = ReleaseSteps().apply(Checkout.root.toFile(), listOf("signedFiles", "model=g0111", "imageVersion=$version", "order=$dir/order", "handover=$dir/handover", "to=$dir/signed", "waiting=$dir/waiting")).single()
        assertThat(ask("1.0.10-beta5")).contains("Start signer.jar on the computer with the keys")
        assertThat(Files.readString(dir.resolve("waiting/g0111"))).matches("files-g0111-[^\t]+\t[0-9a-f]{64}\n")
        assertThat(ask("a version")).contains("is no model with a version")
    }
}
