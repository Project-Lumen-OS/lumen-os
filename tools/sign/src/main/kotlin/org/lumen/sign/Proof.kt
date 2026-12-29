// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import org.lumen.imageplan.approval.Asked
import org.lumen.imageplan.approval.Button
import org.lumen.imageplan.approval.NotApproved
import org.lumen.imageplan.approval.PublicRun
import org.lumen.imageplan.packsign.SignOrder
import org.lumen.imageplan.items
import org.lumen.imageplan.readJson
import org.lumen.imageplan.textOrNull
import org.lumen.models.Mark
import org.lumen.models.ReleaseVersion
import org.lumen.models.TrialVersion

/** Nothing is wrong, and nothing can be said yet: the run has not hung out its questions, or GitHub does not answer. */
internal class NotYet(reason: String) : Exception(reason)

/** The answer of GitHub about [path] of the public repository as everybody gets it, null if there is no such thing. Without a token: this computer has none, and needs none. */
internal fun publicPage(path: String): JsonElement? {
    val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NEVER).build()
    val request = HttpRequest.newBuilder(URI("https://api.github.com/repos/${Button.PUBLIC}/$path")).header("Accept", "application/vnd.github+json").header("User-Agent", "lumen-signer").timeout(Duration.ofSeconds(60)).GET().build()
    val answer = try { client.send(request, BodyHandlers.ofByteArray()) } catch (broken: IOException) { throw NotYet("GitHub does not answer: $broken") }
    return when (answer.statusCode()) {
        200 -> try { readJson(answer.body()) } catch (_: IllegalArgumentException) { throw NotYet("GitHub gave an answer that nobody can read") }
        404 -> null
        // 60 questions in an hour are free, and one table needs seven.
        403, 429 -> throw NotYet("GitHub answers no more questions of this computer for a while")
        else -> throw NotYet("GitHub answers with ${answer.statusCode()}")
    }
}

/**
 * Whether the owner has pressed the button for the questions of a table [Asked]. Nothing in the folder of the questions says that, whoever wrote it. GitHub does, and everybody can read it there:
 *
 *  1. the run of the button that the table names has hung out the name of this very table, which is its digest. Only a job of that run can do that,
 *  2. it is release.yml of the public repository, started by hand on a commit of main, and its job for these images is at work,
 *  3. the owner has pressed it, and nobody else has started it again,
 *  4. the commit of the images is on main, `check` has asked it everything there, and `thorough` too unless it is a trial, which goes nowhere,
 *  5. the questions are those of this stage, about models and a kind of version that the form of the run has, and an order names the same commit.
 *
 * What it does not prove is who sat at the keyboard: whoever is logged in to GitHub as the owner can press.
 */
internal class Proof(private val ask: (String) -> JsonElement?, private val now: () -> Instant = Instant::now, private val groups: Groups = Groups.packed) {
    /** What the press was for, for [requireOwn]. [models] are null if the form names finished images by their digest. */
    class Approved(val table: Asked, val by: String, private val models: Set<String>?, private val kind: String?) {
        /** That a [question] is one of those that such a run asks. [asked] are its files. */
        fun requireOwn(question: Question, asked: Path) {
            need(table.questions[question.name] == question.sha256) { "the run does not ask it" }
            need(question.kind in KINDS.getValue(table.stage)) { "a question of the kind ${question.kind.word} does not belong to the stage ${table.stage}" }
            if (question.kind == QuestionKind.CATALOGUE) return
            need(models == null || question.model in models) { "${question.model} is no model of the form" }
            // Images that a form names by their digest are there to go out, and a trial never does.
            need(kindOf(question.version).let { if (kind == null) it != null && it != TRIAL else it == kind }) { "${question.version} is no version of a ${kind ?: "release"}" }
            if (question.kind != QuestionKind.FILES) return
            val commit = Files.readAllLines(asked.resolve(question.model).resolve(SignOrder.NAME)).map { it.split('\t') }.filter { it.first() == "commit" }
            need(commit == listOf(listOf("commit", table.commit))) { "the order is of another commit than ${table.commit}" }
        }
    }

    fun of(table: Asked): Approved {
        val run = "actions/runs/${table.approval}"
        // The cheapest question first: the table lies there a little before its run has hung it out.
        val shown = rows(ask("$run/artifacts?name=${table.name}&per_page=10"), "artifacts")
        if (shown.none { it["name"].textOrNull() == table.name && it["expired"] == JsonPrimitive(false) && (it["workflow_run"] as? JsonObject)?.get("id") == JsonPrimitive(table.approval) }) throw NotYet("run ${table.approval} does not say that it asks this")
        val said = ask(run) ?: throw Refused("GitHub has no run ${table.approval}")
        val commit = (said as? JsonObject)?.get("head_sha").textOrNull()?.takeIf(Button.commit::matches) ?: throw Refused("run ${table.approval} has no commit")
        val nothing = JsonArray()
        val (title, by) = try {
            val public = PublicRun(table.approval, said, ask("$run/jobs?filter=latest&per_page=100") ?: nothing, ask("compare/$commit...main?per_page=1") ?: nothing, now())
            public.title to public.pressed(Button.jobs(table.stage, table.commit, table.images))
        } catch (refused: NotApproved) { throw Refused("run ${table.approval}: ${refused.message}") }
        val form = FORM.matchEntire(title)
        need(form != null || table.images != null && title == "release ${table.images}") { "the title of run ${table.approval} is no form of the button: ${title.take(120)}" }
        val (kind, models) = form?.destructured?.toList() ?: listOf(null, null)
        requireChecked(table.commit, thorough = kind != TRIAL)
        return Approved(table, by, models?.let(groups::of), kind)
    }

    /** That the commit of the images is on main, and that check.yml has ended well for it there, for whatever goes out [thorough] too, the same as checked.sh asks. */
    private fun requireChecked(commit: String, thorough: Boolean) {
        fun JsonObject.says(vararg facts: Pair<String, String>) = facts.all { (key, value) -> get(key).textOrNull() == value }
        /** Whether a run of [workflow] ended well on main, among those of the [question], that [suits]. */
        fun ended(workflow: String, question: String, suits: (JsonObject) -> Boolean) = rows(ask("actions/workflows/$workflow.yml/runs?$question"), "workflow_runs").any {
            it.says("head_branch" to "main", "path" to ".github/workflows/$workflow.yml", "status" to "completed", "conclusion" to "success") && (it["head_repository"] as? JsonObject)?.says("full_name" to Button.PUBLIC) == true && suits(it)
        }
        need(ended("check", "head_sha=$commit&event=push&branch=main&per_page=20") { it.says("head_sha" to commit, "event" to "push") }) { "check has not ended well for $commit on main" }
        // A person can start it for an older commit than the newest one, so it names the commit in its title.
        need(!thorough || ended("thorough", "status=success&branch=main&per_page=100") { it.says("display_title" to "thorough $commit") && it["event"].textOrNull() in setOf("push", "schedule", "workflow_dispatch") }) { "thorough has not ended well for $commit" }
        val way = ask("compare/$commit...main?per_page=1") as? JsonObject
        need(way?.get("status").textOrNull() in setOf("ahead", "identical") && (way?.get("merge_base_commit") as? JsonObject)?.get("sha").textOrNull() == commit) { "$commit is not on main" }
    }

    private companion object {
        /** The tables below [key] of an answer, none if it has no such list. */
        fun rows(said: JsonElement?, key: String): List<JsonObject> = (said as? JsonObject)?.get(key).items().filterIsInstance<JsonObject>()

        const val TRIAL = "trial"
        /** The title of a run of the button, see run-name in release.yml. */
        val FORM = Regex("release (beta|stable|trial) ([a-z0-9, -]{2,400}), delivery [a-z_]{2,20}, version [A-Za-z0-9.-]{1,20}, from [A-Za-z0-9._/-]{1,100}")
        /** What each stage may ask for. The stage release needs no signature. */
        val KINDS = mapOf(Button.IMAGES to setOf(QuestionKind.FILES), Button.TAKE to setOf(QuestionKind.DIGESTS, QuestionKind.SUMS), "release" to emptySet(), "ota" to setOf(QuestionKind.STABLE), "live-catalogue" to setOf(QuestionKind.CATALOGUE))

        fun kindOf(version: String): String? = if (TrialVersion.read(version) != null) TRIAL else ReleaseVersion.read(version)?.let { if (it.mark == Mark.BETA) "beta" else if (it.mark == null) "stable" else null }
    }
}

/** The words for models that the form of the button knows: one model, a brand, a family and all, as [SigningRules] have them. */
internal class Groups(rules: SigningRules) {
    private val models = rules.models.map { (id, own) -> Triple(id, "brand-${own.brand}", own.line?.let { "family-$it" }) }

    fun of(words: String): Set<String> = words.split(' ', ',').filter { it.isNotEmpty() }.flatMap { word ->
        models.filter { (id, brand, family) -> word == "all" || word == id || word == brand || word == family }.map { it.first }.also { need(it.isNotEmpty()) { "this signer does not know $word: it is older than the form, install the one of today" } }
    }.toSet()

    companion object {
        val packed by lazy { Groups(SigningRules.packed) }
    }
}
