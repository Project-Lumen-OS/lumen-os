// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import java.nio.file.Path
import java.time.Instant
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.approval.APPROVERS
import org.lumen.imageplan.approval.Asked
import org.lumen.imageplan.digest
import org.lumen.imageplan.jsonObject
import org.lumen.sign.Lab.refused

/** GitHub as everybody sees it while a run of the button waits for signatures, with one thing after the other that is not as it has to be. */
internal class Pages(private val table: Asked, private val title: String, private val job: String, private val environment: String = "lumen-build") {
    val asked = mutableListOf<String>()
    /** Another answer for the addresses that begin so. Null is a page that is not there. */
    val other = linkedMapOf<String, JsonElement?>()

    private fun run() = mapOf("id" to table.approval, "repository" to PUBLIC, "head_repository" to PUBLIC, "path" to ".github/workflows/release.yml", "event" to "workflow_dispatch", "head_branch" to "main", "head_sha" to MAIN, "run_attempt" to 1,
        "status" to "in_progress", "conclusion" to null, "display_title" to title)
    private fun way(sha: String) = jsonObject("status" to "ahead", "merge_base_commit" to jsonObject("sha" to sha))
    fun jobs(name: String = job, status: String = "in_progress", began: Instant = NOW.minusSeconds(600)) = jsonObject("jobs" to listOf(jsonObject("name" to "ask", "status" to "completed"), jsonObject("name" to name, "status" to status, "started_at" to "$began")))
    fun review(login: String = APPROVERS[0].login, id: Long = APPROVERS[0].id, state: String = "approved", place: String = environment) = JsonArray().apply { add(jsonObject("state" to state, "environments" to listOf(mapOf("name" to place)), "user" to mapOf("login" to login, "id" to id))) }
    fun artifact(name: String = table.name, expired: Boolean = false, run: Long = table.approval) = jsonObject("artifacts" to listOf(jsonObject("name" to name, "expired" to expired, "workflow_run" to jsonObject("id" to run))))
    fun check(vararg more: Pair<String, Any?>) = jsonObject("workflow_runs" to listOf(mapOf("head_sha" to table.commit, "event" to "push", "head_branch" to "main", "path" to ".github/workflows/check.yml", "status" to "completed", "conclusion" to "success", "head_repository" to PUBLIC) + more))
    fun changed(vararg more: Pair<String, Any?>) = jsonObject(run() + more)

    fun ask(path: String): JsonElement? {
        asked += path
        val run = "actions/runs/${table.approval}"
        other.entries.firstOrNull { if (it.key == run) path == run else path.startsWith(it.key) }?.let { return it.value }
        return when {
            path.startsWith("$run/artifacts?name=${table.name}&") -> artifact()
            path == run -> changed()
            path == "$run/approvals" -> review()
            path.startsWith("$run/jobs?") -> jobs()
            path.startsWith("compare/") -> way(path.removePrefix("compare/").substringBefore("..."))
            path.startsWith("actions/workflows/check.yml/runs?head_sha=${table.commit}&") -> check()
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
    }
}

/** What the watch believes: nothing of the folder, and of GitHub only a run that the owner has let go for these very questions. */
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

    @Test fun `the owner has let exactly these questions go`() {
        val files = question(QuestionKind.FILES)
        val first = table("images", files)
        assertThat(approve(Pages(first, Pages.FORM, "build ${Pages.COMMIT}"), first, files).by).isEqualTo(APPROVERS[0].login)
        // The update packages of the images that this run has made, and of images that were made before and are named by their digest.
        val sums = question(QuestionKind.SUMS, "h0061")
        val take = table("take", sums)
        approve(Pages(take, Pages.FORM, "build ${Pages.COMMIT}"), take, sums)
        approve(Pages(take, "release ${Pages.WORD}", "build ${Pages.WORD}"), take, sums)
        val lists = Question(QuestionKind.CATALOGUE, "live", "1798300000", "a".repeat(64), mapOf("catalog.json" to FileFact(digest("x"), 1)))
        val live = table("live-catalogue", lists)
        approve(Pages(live, Pages.FORM, "publish ${Pages.WORD}", "lumen-release"), live, lists)
        // A trial has a version of its own.
        val trial = question(QuestionKind.FILES, version = "1.0.10-beta5-trial2")
        val own = table("images", trial)
        approve(Pages(own, "release trial g0111, delivery as_allowed, version trial2, from main", "build ${Pages.COMMIT}"), own, trial)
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
        refusedWith("nobody has approved lumen-build", "$run/approvals") { it.review(place = "lumen-release") }
        refusedWith("lumen-build was refused", "$run/approvals") { it.review(state = "rejected") }
        refusedWith("by nobody who may do that", "$run/approvals") { it.review("somebody", 9) }
        refusedWith("by nobody who may do that", "$run/approvals") { it.review(id = 9) }
        refusedWith("is not at work: completed", "$run/jobs") { it.jobs(status = "completed") }
        refusedWith("is not at work: waiting", "$run/jobs") { it.jobs(status = "waiting") }
        refusedWith("for something else", "$run/jobs") { it.jobs(name = "build ${Pages.MAIN}") }
        refusedWith("more than 24 hours ago", "$run/jobs") { it.jobs(began = Pages.NOW.minusSeconds(90_000)) }
        for (other in listOf("conclusion" to "failure", "event" to "pull_request", "head_sha" to Pages.MAIN, "path" to "x")) refusedWith("check has not ended well for ${Pages.COMMIT}", "actions/workflows/check.yml") { it.check(other) }
        refusedWith("${Pages.COMMIT} is not on main", "compare/${Pages.COMMIT}") { jsonObject("status" to "diverged") }
        refusedWith("its commit is not on main", "compare/${Pages.MAIN}") { null }
    }

    @Test fun `an approved run signs only what it is about`() {
        fun refusedWith(words: String, stage: String, question: Question, title: String = Pages.FORM, other: Question = question, environment: String = "lumen-build") {
            val table = table(stage, question)
            val approved = proof(Pages(table, title, if (environment == "lumen-build") "build ${Pages.COMMIT}" else "publish ${Pages.WORD}", environment)).of(table)
            refused(words) { approved.requireOwn(other, t.resolve("asked")) }
        }
        refusedWith("the approved run does not ask it", "images", question(QuestionKind.FILES), other = question(QuestionKind.FILES, "h0061"))
        refusedWith("does not belong to the stage images", "images", question(QuestionKind.SUMS))
        refusedWith("does not belong to the stage take", "take", question(QuestionKind.FILES))
        refusedWith("does not belong to the stage release", "release", question(QuestionKind.SUMS), environment = "lumen-release")
        refusedWith("g0063 is no model of the approved form", "images", question(QuestionKind.FILES, "g0063"))
        for (version in listOf("1.0.10", "1.0.10-beta5-trial1", "1.0.10-rc1", "nothing")) refusedWith("$version is no version of a beta", "images", question(QuestionKind.FILES, version = version))
        refusedWith("is no version of a stable", "images", question(QuestionKind.FILES), "release stable g0111, delivery ota, version 1.0.10, from main")
        refusedWith("the order is of another commit", "images", question(QuestionKind.FILES, commit = Pages.MAIN))
    }

    @Test fun `the words of the form mean the models of the registry`() {
        assertThat(Groups.packed.of("g0111, family-titan")).containsExactly("g0111", "h0061", "h0062", "h0063")
        assertThat(Groups.packed.of("all")).containsAtLeast("g0111", "g0082", "kd11cn")
        assertThat(Groups.packed.of("brand-jmgo")).containsExactly("kd11cn", "kd21cn")
        for (word in listOf("g9999", "family-none", "choose")) refused("does not know $word") { Groups.packed.of("g0111 $word") }
    }

    /** One list for both sides: whoever may let a release go on the computer that publishes may do it here. */
    @Test fun `nobody else is asked`() = assertWithMessage("a second approver is a decision of the owner, and an installed signer knows only its own list").that(APPROVERS.map { it.login to it.id }).containsExactly("kmuradoff" to 33734321L)
}
