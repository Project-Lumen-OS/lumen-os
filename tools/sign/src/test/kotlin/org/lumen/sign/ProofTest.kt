// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.google.gson.JsonElement
import java.nio.file.Path
import java.time.Instant
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.approval.APPROVERS
import org.lumen.imageplan.approval.Asked
import org.lumen.imageplan.approval.Pressed
import org.lumen.imageplan.digest
import org.lumen.imageplan.jsonObject
import org.lumen.sign.Lab.refused

/** GitHub as everybody sees it while a run of the button waits for signatures, with one thing after the other that is not as it has to be. */
internal class Pages(private val table: Asked, private val title: String, private val job: String) {
    val asked = mutableListOf<String>()
    /** Another answer for the addresses that begin so. Null is a page that is not there. */
    val other = linkedMapOf<String, JsonElement?>()

    private fun run() = mapOf("id" to table.approval, "repository" to PUBLIC, "head_repository" to PUBLIC, "path" to ".github/workflows/release.yml", "event" to "workflow_dispatch", "head_branch" to "main", "head_sha" to MAIN, "run_attempt" to 1,
        "status" to "in_progress", "conclusion" to null, "display_title" to title, "actor" to person(), "triggering_actor" to person())
    private fun way(sha: String) = jsonObject("status" to "ahead", "merge_base_commit" to jsonObject("sha" to sha))
    fun jobs(name: String = job, status: String = "in_progress", began: Instant = NOW.minusSeconds(600), attempt: Int = 1) =
        jsonObject("jobs" to listOf(jsonObject("name" to "ask", "status" to "completed", "run_attempt" to attempt), jsonObject("name" to name, "status" to status, "started_at" to "$began", "run_attempt" to attempt)))
    fun person(login: String = APPROVERS[0].login, id: Long = APPROVERS[0].id) = jsonObject("login" to login, "id" to id)
    fun artifact(name: String = table.name, expired: Boolean = false, run: Long = table.approval) = jsonObject("artifacts" to listOf(jsonObject("name" to name, "expired" to expired, "workflow_run" to jsonObject("id" to run))))
    fun check(vararg more: Pair<String, Any?>) = jsonObject("workflow_runs" to listOf(mapOf("head_sha" to table.commit, "event" to "push", "head_branch" to "main", "path" to ".github/workflows/check.yml", "status" to "completed", "conclusion" to "success", "head_repository" to PUBLIC) + more))
    fun thorough(vararg more: Pair<String, Any?>) = jsonObject("workflow_runs" to listOf(mapOf("head_sha" to MAIN, "event" to "push", "head_branch" to "main", "path" to ".github/workflows/thorough.yml", "status" to "completed", "conclusion" to "success",
        "display_title" to "thorough ${table.commit}", "head_repository" to PUBLIC) + more))
    fun changed(vararg more: Pair<String, Any?>) = jsonObject(run() + more)

    fun ask(path: String): JsonElement? {
        asked += path
        val run = "actions/runs/${table.approval}"
        other.entries.firstOrNull { if (it.key == run) path == run else path.startsWith(it.key) }?.let { return it.value }
        return when {
            path.startsWith("$run/artifacts?name=${table.name}&") -> artifact()
            path == run -> changed()
            path.startsWith("$run/jobs?") -> jobs()
            path.startsWith("compare/") && path.endsWith("...refs/heads/main?per_page=1") -> way(path.removePrefix("compare/").substringBefore("..."))
            path.startsWith("actions/workflows/check.yml/runs?head_sha=${table.commit}&") -> check()
            path.startsWith("actions/workflows/thorough.yml/runs?status=success&") -> thorough()
            else -> error("nobody asks $path")
        }
    }

    companion object {
        val NOW: Instant = Instant.parse("2026-12-26T12:00:00Z")
        val PUBLIC = jsonObject("full_name" to "Project-Lumen-OS/lumen-os")
        val MAIN = "a".repeat(40)
        val COMMIT = "c".repeat(40)
        val WORD = "9001.${"d".repeat(40)}"
        const val FORM = "release beta g0111, family-titan, delivery as_allowed, version auto, from main"
        /** The same press with the word of images that are there already. */
        val AGAIN = FORM.replace("from main", "from $WORD")
    }
}

/** What the watch believes: nothing of the folder, and of GitHub only a run of the button that the owner has pressed, for these very questions. */
internal class ProofTest {
    @TempDir lateinit var t: Path

    private fun question(kind: QuestionKind, model: String = "g0111", version: String = "1.0.10-beta5", commit: String = Pages.COMMIT): Question {
        val name = if (kind == QuestionKind.FILES) "$model/order.tsv" else "SHA256SUMS"
        val file = Lab.write(t.resolve("asked/$name"), "lumen-sign-order\t1\nmodel\t$model\ncommit\t$commit\n")
        return Question(kind, model, version, if (kind == QuestionKind.FILES) null else "a".repeat(64), mapOf(name to FileFact.of(file)))
    }
    private fun table(stage: String, vararg questions: Question, images: String? = if (stage == "images") null else Pages.WORD) = Asked(77, Pages.COMMIT, images, stage, questions.associate { it.name to it.sha256 })
    private fun proof(pages: Pages) = Proof(pages::ask, { Pages.NOW })
    private fun approve(pages: Pages, table: Asked, question: Question) = proof(pages).of(table).also { it.requireOwn(question, t.resolve("asked")) }

    @Test fun `the owner has pressed the button for exactly these questions`() {
        val files = question(QuestionKind.FILES)
        val first = table("images", files)
        assertThat(approve(Pages(first, Pages.FORM, "build ${Pages.COMMIT}"), first, files).by).isEqualTo(APPROVERS[0].login)
        // The update packages of the images that this run has made, and of images that were made before and are named by their digest.
        val sums = question(QuestionKind.SUMS, "h0061")
        val take = table("take", sums)
        approve(Pages(take, Pages.FORM, "build ${Pages.COMMIT}"), take, sums)
        approve(Pages(take, Pages.AGAIN, "build ${Pages.WORD}"), take, sums)
        val lists = Question(QuestionKind.CATALOGUE, "live", "1798300000", "a".repeat(64), mapOf("catalog.json" to FileFact(digest("x"), 1)))
        val live = table("live-catalogue", lists)
        approve(Pages(live, Pages.FORM, "publish ${Pages.WORD}"), live, lists)
        // A trial has a version of its own.
        val trial = question(QuestionKind.FILES, version = "1.0.10-beta5-trial2")
        val own = table("images", trial)
        val tried = Pages(own, "release trial g0111, delivery as_allowed, version trial2, from main", "build ${Pages.COMMIT}")
        approve(tried, own, trial)
        // It goes nowhere, so it does not wait for thorough. Whatever goes out is asked for it, and one table stays at seven questions of the sixty that everybody has in an hour.
        assertThat(tried.asked.filter { "thorough" in it }).isEmpty()
        val pages = Pages(first, Pages.FORM, "build ${Pages.COMMIT}").also { approve(it, first, files) }
        // The watch asks each of them once, see Signer.kt.
        assertThat(pages.asked.count { "thorough" in it } to pages.asked.toSet().size).isEqualTo(1 to 7)
        // The owner has started his own run again.
        approve(Pages(first, Pages.FORM, "build ${Pages.COMMIT}").also { it.other["actions/runs/77"] = it.changed("run_attempt" to 2); it.other["actions/runs/77/jobs"] = it.jobs(attempt = 2) }, first, files)
    }

    @Test fun `a run that says nothing yet is asked again later`() {
        val table = table("images", question(QuestionKind.FILES))
        fun pages() = Pages(table, Pages.FORM, "build ${Pages.COMMIT}")
        for (answer in listOf(null, jsonObject("artifacts" to emptyList<Any>()), pages().artifact(name = "asked-${"0".repeat(64)}"), pages().artifact(expired = true), pages().artifact(run = 78))) {
            val pages = pages().also { it.other["actions/runs/77/artifacts"] = answer }
            assertThat(assertThrows<NotYet> { proof(pages).of(table) }).hasMessageThat().contains("does not say that it asks this")
            assertThat(pages.asked).hasSize(1) // the other six questions would be for nothing
        }
        assertThrows<NotYet> { Proof({ throw NotYet("GitHub answers no more questions") }, { Pages.NOW }).of(table) }
    }

    @Test fun `whatever is not as the button leaves it is refused`() {
        val table = table("images", question(QuestionKind.FILES))
        val run = "actions/runs/77"
        fun refusedWith(words: String, address: String, answer: (Pages) -> JsonElement?) = refused(words) { proof(Pages(table, Pages.FORM, "build ${Pages.COMMIT}").also { it.other[address] = answer(it) }).of(table) }
        refusedWith("another workflow", run) { it.changed("path" to ".github/workflows/image.yml") }
        refusedWith("another repository", run) { it.changed("head_repository" to jsonObject("full_name" to "somebody/lumen-os")) }
        refusedWith("not started by hand on main", run) { it.changed("head_branch" to "other") }
        refusedWith("has ended with success", run) { it.changed("conclusion" to "success") }
        refusedWith("is no form of the button", run) { it.changed("display_title" to "release everything") }
        // Another person has pressed, or has started the run of the owner again. A login that was given up and taken by somebody else has another number, and a workflow presses under a name of its own.
        for ((key, what) in listOf("actor" to "started", "triggering_actor" to "started again")) {
            refusedWith("it was $what by somebody, who may not release", run) { it.changed(key to it.person("somebody", 9)) }
            refusedWith("it was $what by ${APPROVERS[0].login}, who may not release", run) { it.changed(key to it.person(id = 9)) }
            refusedWith("it was $what by somebody, who may not release", run) { it.changed(key to it.person("somebody")) }
            refusedWith("it was $what by github-actions[bot], who may not release", run) { it.changed(key to it.person("github-actions[bot]", 41898282)) }
            refusedWith("it was $what by nobody that GitHub names", run) { it.changed(key to null) }
        }
        // GitHub names the owner as whoever has started a nightly run and the run of a merge too, but nobody has pressed there.
        for (event in listOf("schedule", "push", "pull_request")) refusedWith("not started by hand on main", run) { it.changed("event" to event) }
        refusedWith("is of another attempt than the run, which is at 2", run) { it.changed("run_attempt" to 2) }
        refusedWith("is of another attempt than the run, which is at 1", "$run/jobs") { it.jobs(attempt = 2) }
        refusedWith("is not at work: completed", "$run/jobs") { it.jobs(status = "completed") }
        refusedWith("is not at work: waiting", "$run/jobs") { it.jobs(status = "waiting") }
        refusedWith("for something else", "$run/jobs") { it.jobs(name = "build ${Pages.MAIN}") }
        refusedWith("more than 24 hours ago", "$run/jobs") { it.jobs(began = Pages.NOW.minusSeconds(90_000)) }
        for (other in listOf("conclusion" to "failure", "event" to "pull_request", "head_sha" to Pages.MAIN, "path" to "x")) refusedWith("check has not ended well for ${Pages.COMMIT}", "actions/workflows/check.yml") { it.check(other) }
        for (other in listOf("conclusion" to "failure", "status" to "in_progress", "event" to "pull_request", "head_branch" to "other", "path" to ".github/workflows/check.yml", "display_title" to "thorough ${Pages.MAIN}", "display_title" to Pages.COMMIT,
            "head_repository" to jsonObject("full_name" to "somebody/lumen-os"))) refusedWith("thorough has not ended well for ${Pages.COMMIT}", "actions/workflows/thorough.yml") { it.thorough(other) }
        refusedWith("thorough has not ended well for ${Pages.COMMIT}", "actions/workflows/thorough.yml") { null }
        // A run on a tag of the name main has its workflow from whoever has pushed the tag, and GitHub calls it main too.
        val beside = "b".repeat(40)
        refusedWith("thorough has not ended well for ${Pages.COMMIT}", "actions/workflows/thorough.yml") { pages -> pages.other["compare/$beside"] = jsonObject("status" to "diverged", "merge_base_commit" to jsonObject("sha" to Pages.MAIN)); pages.thorough("head_sha" to beside) }
        for (none in listOf(null, "main")) refusedWith("thorough has not ended well for ${Pages.COMMIT}", "actions/workflows/thorough.yml") { it.thorough("head_sha" to none) }
        refusedWith("${Pages.COMMIT} is not on main", "compare/${Pages.COMMIT}") { jsonObject("status" to "diverged") }
        refusedWith("its commit is not on main", "compare/${Pages.MAIN}") { null }
    }

    @Test fun `a run signs only what it was pressed for`() {
        fun refusedWith(words: String, stage: String, question: Question, title: String = Pages.FORM, other: Question = question, job: String = "build ${Pages.COMMIT}") {
            val table = table(stage, question)
            val approved = proof(Pages(table, title, job)).of(table)
            refused(words) { approved.requireOwn(other, t.resolve("asked")) }
        }
        refusedWith("the run does not ask it", "images", question(QuestionKind.FILES), other = question(QuestionKind.FILES, "h0061"))
        refusedWith("does not belong to the stage images", "images", question(QuestionKind.SUMS))
        refusedWith("does not belong to the stage take", "take", question(QuestionKind.FILES))
        refusedWith("does not belong to the stage release", "release", question(QuestionKind.SUMS), job = "publish ${Pages.WORD}")
        refusedWith("g0063 is no model of the form", "images", question(QuestionKind.FILES, "g0063"))
        for (version in listOf("1.0.10", "1.0.10-beta5-trial1", "1.0.10-rc1", "nothing")) refusedWith("$version is no version of a beta", "images", question(QuestionKind.FILES, version = version))
        refusedWith("is no version of a stable", "images", question(QuestionKind.FILES), "release stable g0111, delivery ota, version 1.0.10, from main")
        // Whoever goes on with images that are there already says for which models and which kind, and gets no signature for another one.
        fun again(words: String, question: Question) = refusedWith(words, "take", question, Pages.AGAIN, job = "build ${Pages.WORD}")
        again("g0063 is no model of the form", question(QuestionKind.SUMS, "g0063"))
        again("1.0.10 is no version of a beta", question(QuestionKind.SUMS, version = "1.0.10"))
        again("1.0.10-beta5-trial1 is no version of a beta", question(QuestionKind.SUMS, version = "1.0.10-beta5-trial1"))
        // A title with the word alone does not say it. And a trial goes nowhere, so no stage of a release asks for it.
        val sums = table("take", question(QuestionKind.SUMS, version = "1.0.10-beta5-trial1"))
        for ((title, reason) in listOf("release ${Pages.WORD}" to "is no form of the button", "release trial g0111, delivery as_allowed, version auto, from main" to "is a trial, which goes nowhere and has no stage take"))
            for (job in listOf(Pages.COMMIT, Pages.WORD)) refused(reason) { proof(Pages(sums, title, "build $job")).of(sums) }
        refusedWith("the order is of another commit", "images", question(QuestionKind.FILES, commit = Pages.MAIN))
    }

    @Test fun `the words of the form mean the models of the registry`() {
        assertThat(Groups.packed.of(Pressed.words("g0111, family-titan"))).containsExactly("g0111", "h0061", "h0062", "h0063")
        assertThat(Groups.packed.of(setOf("all"))).containsAtLeast("g0111", "g0082", "kd11cn")
        assertThat(Groups.packed.of(setOf("brand-jmgo"))).containsExactly("kd11cn", "kd21cn")
        for (word in listOf("g9999", "family-none", "choose")) refused("does not know $word") { Groups.packed.of(setOf("g0111", word)) }
    }

    /** One list for both sides: whoever may press the button for the computer that publishes may do it here. */
    @Test fun `nobody else is asked`() = assertWithMessage("a second approver is a decision of the owner, and an installed signer knows only its own list").that(APPROVERS.map { it.login to it.id }).containsExactly("kmuradoff" to 33734321L)
}
