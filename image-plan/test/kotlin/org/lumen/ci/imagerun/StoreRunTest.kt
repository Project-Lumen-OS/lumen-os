// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.lumen.imageplan.approval.Approver
import org.lumen.imageplan.approval.Button
import org.lumen.imageplan.approval.Pressed

/** A press for Lumen Store: it goes through the same workflows and the same gate as a beta, and makes no image. */
internal class StoreRunTest : Ground() {
    private val press = mapOf("models" to "g0111 g0100", "kind" to "store", "store" to "fan core")

    /** The button from the form to the report, with neutral files. */
    @Test fun graphStore() {
        val root = place("graph-store")
        val host = hosts(root, LocalRunner.neutralInputs(place("graph-store-inputs"), small))
        host.start(LocalRelease(press), REVISION).run {
            states(*WAY)
            said("STORE PLAN fan core for g0111 g0100")
            said("STORE CORE of g0111,g0100")
            said("STORE MADE with the Core of g0111,g0100")
            // The table of them has come to the computer that publishes, held to the digest that stands in the name of the job.
            check(Files.walk(root.resolve("releases")).use { all -> all.anyMatch { it.endsWith("store/${StoreMade.CORES}") } }) { "the stage does not know what the job core has made" }
            said("IMAGE STAGE take of the Store pressed by ${LocalRunner.OWNER.login}")
            said("STAGE take done: g0111 auto g0100 auto, images fan-1.apk")
            said("STAGE release done: ")
            // Nothing of an image: no plan of one, no channel of an update and no list of Lumen OS Live.
            check(log.none { "IMAGE PLAN" in it || "IMAGE BUILT" in it || "STAGE ota" in it || "STAGE live-catalogue" in it }) { "${log.filter { "IMAGE" in it || "STAGE" in it }}" }
            for (job in listOf("common", "report")) check(log.any { "JOB $job skipped" in it }) { "the job $job ran" }
        }
        // Somebody else presses it.
        host.start(LocalRelease(press, Approver("somebody", 9)), REVISION).run { states("ask" to "success", "build" to "failure", "report" to "success"); check(log.none { "STORE MADE" in it.substringAfterLast("JOB ask") } || log.count { "STORE MADE" in it } == 1) }
    }

    /** One computer that publishes, with a press that is made already. */
    private inner class Desk(name: String) {
        val root: Path = place(name)
        private fun folder(name: String): Path = Files.createDirectories(root.resolve(name))
        val releases = folder("releases")
        private val hand = folder("handover")
        private val own = checkoutEnv(root, emptyList())
        val store = ImageStore(folder("store"), 100)
        val plan: Path
        val accepted: Path
        var token: Path? = null
        val said = mutableListOf<String>()

        init {
            plan = StorePlan(Run("77", 1, 1, REVISION), 101, "auto", listOf("fan", "core"), listOf("g0111", "g0100"), listOf("fan" to listOf("g0111", "g0100")), sha(1), there = listOf("fan-1.apk", "v4-110.json")).table.write(hand.resolve("plan/plan.tsv"))
            for (name in listOf("draft/v4.json", "apk/fan-1.apk")) Files.writeString(folder("made").resolve(name).also { Files.createDirectories(it.parent) }, "neutral $name\n")
            accepted = StoreMade.keep(root.resolve("made"), look(plan).sha256, store).table.write(hand.resolve("accepted/accepted.tsv"))
        }
        val word get() = Approval.word("77", accepted)

        /** Lays the table of the Lumen Cores where the workflow does, and gives its digest. */
        fun cores(): String = look(StoreMade(look(plan).sha256, mapOf("core-host-6-g0111.apk" to Seen(sha(6), 5))).table.write(hand.resolve("cores/${StoreMade.CORES}"))).sha256

        fun stage(stage: String, job: String? = null, by: Approver = LocalRunner.OWNER, more: Map<String, String> = emptyMap(), command: String = "imageStage", approval: Int = 200, title: String = "release store fan core for g0111 g0100, version auto, from main") {
            val answers = LocalRunner.answers(folder("approval"), LocalStage(1, stage, approval.toLong(), by = by, job = job, title = title), REVISION, word)
            val env = own + mapOf("LUMEN_IMAGE_STORE" to "${root.resolve("store")}", "LUMEN_IMAGE_STATE" to "${folder("state")}", "LUMEN_IMAGE_RUNNER" to "r_1", "LUMEN_IMAGE_HANDOVER" to "$hand", "LUMEN_IMAGE_PLAN" to look(plan).sha256, "GITHUB_RUN_ID" to "77", "GITHUB_RUN_NUMBER" to "1",
                "GITHUB_RUN_ATTEMPT" to "1", "LUMEN_REVISION" to REVISION, "LUMEN_STAGE" to stage, "LUMEN_HANDOVER" to "${folder("questions")}", "LUMEN_APPROVAL" to "$approval", "LUMEN_APPROVAL_PLACE" to "$answers", "LUMEN_RELEASES" to "$releases", "LUMEN_PUBLISH_TOKEN_FILE" to "${token ?: ""}") + more
            ImageJob(module, root.resolve("work"), emptyMap(), env, { said += it }, host = { NEUTRAL_HOST }).run(command)
        }
        fun laid(): Map<String, String> = filesOf(releases.resolve(word)).mapValues { Files.readString(it.value) }
    }

    /** What lies on the computer that publishes is what the owner has pressed the button for, by the digests of its table. */
    @Test fun gate() {
        val desk = Desk("gate")
        refused("it was started by somebody, who may not release") { desk.stage("take", by = Approver("somebody", 9)) }
        refused("so it was pressed for something else") { desk.stage("take", job = "build ${sha(2).take(40)}") }
        for (stage in listOf("ota", "live-catalogue")) refused("a press for the Store ends with the stage release") { desk.stage(stage) }
        // Another press of the owner is no approval of this one: with other words, for other projectors, the way back or a beta.
        for (title in listOf("store fan for g0111 g0100, version auto", "store fan core for g0111, version auto", "store fan core for g0111 g0100, version back", "beta g0111 g0100, delivery as_allowed, version auto"))
            refused("these images were made for \"store fan core for g0111 g0100, version auto\"") { desk.stage("take", title = "release $title, from main") }
        check(Files.list(desk.releases).use { it.count() } == 0L)
        // The run that has made it is known by its commit, and any other one has to name it.
        refused("so it was pressed for something else") { desk.stage("take", job = "build $REVISION") }
        desk.stage("take", job = "build $REVISION", approval = 101)
        same(desk.laid().keys, setOf("models.tsv", "press", "store/files/apk/fan-1.apk", "store/files/draft/v4.json", "store/plan.tsv"))
        same(desk.laid()["models.tsv"], "g0111\tauto\ng0100\tauto\n")
        // Whatever somebody has changed there since is put right.
        val file = desk.releases.resolve("${desk.word}/store/files/apk/fan-1.apk")
        Files.writeString(file, "another one\n")
        desk.stage("take")
        same(desk.laid()["store/files/apk/fan-1.apk"], "neutral apk/fan-1.apk\n")
        // What the Lumen Cores are comes with a digest that GitHub has said.
        val cores = desk.cores()
        refused("the table of the Lumen Cores is not the one of the job core") { desk.stage("take", more = mapOf("LUMEN_STORE_CORES" to sha(7))) }
        desk.stage("take", more = mapOf("LUMEN_STORE_CORES" to cores))
        check("core-host-6-g0111.apk\t${sha(6)}" in desk.laid().getValue("store/cores.tsv")) { "the stage has no table of the Lumen Cores" }
        desk.stage("take")
        check("store/cores.tsv" !in desk.laid()) { "a table that nobody has said the digest of stays" }
        refused("publication is not connected") { desk.stage("release") }
        desk.token = Files.writeString(desk.root.resolve("token"), "neutral\n")
        desk.stage("release")
        // A question is asked for this very press.
        val question = org.lumen.imageplan.digest("neutral").let { "store-modules-${it.take(16)}\t$it" }
        Files.writeString(desk.root.resolve("work/stage.waits"), "$question\n")
        desk.stage("take", command = "imageStageAsk")
        val asked = Files.list(desk.root.resolve("questions")).use { it.toList() }.single().let { org.lumen.imageplan.approval.Asked.read("${it.fileName}", Files.readString(it)) }
        same(listOf(asked.commit, asked.images, asked.stage, asked.questions.size), listOf(REVISION, desk.word, Button.TAKE, 1))
        // In the store other people write too.
        val stored = desk.store.file(look(desk.root.resolve("made/apk/fan-1.apk")).sha256)
        Files.writeString(stored, "neutral apk/fan-2.apk\n")
        Files.delete(file)
        refused("has another SHA-256 than the accepted one") { desk.stage("take") }
        refused("the plan is not the one of the plan job") { desk.stage("take", more = mapOf("LUMEN_IMAGE_PLAN" to sha(3))) }
    }

    @Test fun tables() {
        val desk = Desk("tables")
        val plan = StorePlan.read(desk.plan, look(desk.plan).sha256)
        same(Pressed.read("release store fan core for g0111, g0100, version auto, from main"), plan.form)
        same(listOf(plan.words, plan.models, plan.entries, plan.version, plan.approval), listOf(listOf("fan", "core"), listOf("g0111", "g0100"), listOf("fan" to listOf("g0111", "g0100")), "auto", 101L))
        same(plan.there, listOf("fan-1.apk", "v4-110.json"))
        same(StorePlan.isOne(desk.plan) to StorePlan.isOne(desk.accepted), true to false)
        refused("what was made belongs to another plan") { StoreMade.read(desk.accepted, sha(4)) }
        val text = Files.readString(desk.accepted)
        for (name in listOf("../evil", "/etc/passwd", "apk/../../x", ".hidden")) refused("damaged row") { StoreMade.read(Files.writeString(work.resolve("made.tsv"), text.replace("apk/fan-1.apk", name)), look(desk.plan).sha256) }
        // stage.yml reads these rows with a line of its own, for both kinds of a plan.
        for (name in listOf("revision", "run", "number")) check(plan.table.one(name).isNotEmpty())
        check("grep -x ${StorePlan.KIND}" in stageText) { "stage.yml does not know a press for the Store by its plan" }
    }
}
