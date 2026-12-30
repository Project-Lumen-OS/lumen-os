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
import java.security.cert.X509Certificate
import java.time.Duration
import java.time.Instant
import org.lumen.imageplan.approval.Asked
import org.lumen.imageplan.approval.Button
import org.lumen.imageplan.approval.NotApproved
import org.lumen.imageplan.approval.Pressed
import org.lumen.imageplan.approval.PublicRun
import org.lumen.imageplan.approval.StorePress
import org.lumen.imageplan.packsign.SignOrder
import org.lumen.imageplan.items
import org.lumen.imageplan.readJson
import org.lumen.imageplan.storelist.StoreSets
import org.lumen.imageplan.storelist.StoreUnread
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
        // 60 questions in an hour are free, and one table needs seven or eight.
        403, 429 -> throw NotYet("GitHub answers no more questions of this computer for a while")
        else -> throw NotYet("GitHub answers with ${answer.statusCode()}")
    }
}

/** The bytes at an [address] as everybody gets them, behind every redirect. Null if there is nothing. */
internal fun publicBytes(address: String): ByteArray? {
    val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NORMAL).build()
    val request = HttpRequest.newBuilder(URI(address)).header("User-Agent", "lumen-signer").header("Cache-Control", "no-cache").timeout(Duration.ofSeconds(60)).GET().build()
    val place = URI(address).host
    val answer = try { client.send(request, BodyHandlers.ofByteArray()) } catch (broken: IOException) { throw NotYet("$place does not answer: $broken") }
    return when (answer.statusCode()) { 200 -> answer.body(); 404 -> null; else -> throw NotYet("$place answers with ${answer.statusCode()}") }
}

/**
 * Whether the owner has pressed the button for the questions of a table [Asked]. Nothing in the folder of the questions says that, whoever wrote it. GitHub does, and everybody can read it there:
 *
 *  1. the run of the button that the table names has hung out the name of this very table, which is its digest. Only a job of that run can do that,
 *  2. it is release.yml of the public repository, started by hand on a commit of main, and its job for these images is at work,
 *  3. the owner has pressed it, and nobody else has started it again,
 *  4. the commit of the images is on main, `check` has asked it everything there, and `thorough` too unless it is a trial, which goes nowhere,
 *  5. the questions are those of this stage, about models and a kind of version that the form of the run has, and an order names the same commit. Those of a press for Lumen Store are asked by [StoreProof].
 *
 * Two things it does not prove. Who sat at the keyboard: whoever is logged in to GitHub as the owner can press. And that the files are what this commit gives: the build computer says so, and only another
 * one that makes the same could deny it. So a build computer that somebody has broken into gets what it likes signed, for the models of a press and as long as that is at work.
 */
internal class Proof(private val ask: (String) -> JsonElement?, private val now: () -> Instant = Instant::now, private val groups: Groups = Groups.packed, private val bytes: (String) -> ByteArray? = { error("nobody asks $it") },
    private val store: StoreKeys = StoreKeys.packed, private val modules: X509Certificate = StoreKeys.certificate, private val platform: (String) -> String? = { null }) {
    /** What the press was for, for [requireOwn]. */
    class Approved(val table: Asked, val by: String, private val models: Set<String>, private val kind: String, private val store: StoreProof? = null) {
        /** That a [question] is one of those that such a run asks. [asked] are its files. */
        fun requireOwn(question: Question, asked: Path) {
            need(table.questions[question.name] == question.sha256) { "the run does not ask it" }
            need(question.kind in (if (store == null) KINDS.getValue(table.stage) else StoreProof.KINDS[table.stage].orEmpty())) { "a question of the kind ${question.kind.word} does not belong to the stage ${table.stage}${if (store == null) "" else " of a press for the Store"}" }
            if (store != null) return store.requireOwn(question, asked)
            if (question.kind == QuestionKind.CATALOGUE) return
            need(question.model in models) { "${question.model} is no model of the form" }
            need(kindOf(question.version) == kind) { "${question.version} is no version of a $kind" }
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
        val (form, by) = try {
            val public = PublicRun(table.approval, said, ask("$run/jobs?filter=latest&per_page=100") ?: nothing, way(commit) ?: nothing, now())
            public.form to public.pressed(Button.jobs(table.stage, table.commit, table.images))
        } catch (refused: NotApproved) { throw Refused("run ${table.approval}: ${refused.message}") }
        if (form.kind == Pressed.STORE) {
            requireChecked(table.commit, thorough = true)
            return Approved(table, by, groups.of(form.models), form.kind, store(table, form))
        }
        need(form.kind != TRIAL || table.stage == Button.IMAGES) { "run ${table.approval} is a trial, which goes nowhere and has no stage ${table.stage}" }
        requireChecked(table.commit, thorough = form.kind != TRIAL)
        return Approved(table, by, groups.of(form.models), form.kind)
    }

    /** How [commit] stands to main, by the whole name of the branch: a tag of the name main would come before it. */
    private fun way(commit: String): JsonElement? = ask("compare/$commit...refs/heads/main?per_page=1")
    private fun onMain(commit: String): Boolean = (way(commit) as? JsonObject).let { way ->
        way?.get("status").textOrNull() in setOf("ahead", "identical") && (way?.get("merge_base_commit") as? JsonObject)?.get("sha").textOrNull() == commit
    }

    /** What the commit has under the words of the form. The lists that are out are got now, if somebody asks for the signature of new ones: without an answer the whole table waits. */
    private fun store(table: Asked, form: Pressed): StoreProof {
        fun text(repository: String, commit: String, file: String) = bytes("https://raw.githubusercontent.com/$repository/$commit/$file")?.decodeToString()
        val press = try { StorePress.of(form.store.toList(), groups.of(form.models), form.version == StorePress.BACK, { text(Button.PUBLIC, table.commit, it) }) { commit, file -> text(StoreProof.MODULES_REPOSITORY, commit, file) } } catch (wrong: IllegalArgumentException) { throw Refused("${wrong.message}") }
        val sets = StoreSets(modules) { bytes(it) }
        // An upload that broke off leaves its name there, and nothing behind it.
        val names = rows(ask("releases/tags/${StoreSets.TAG}"), "assets").filter { it["state"].textOrNull() == "uploaded" }.mapNotNull { it["name"].textOrNull() }
        val before = if (table.questions.keys.none { it.startsWith("${QuestionKind.STORE.word}-") }) null else try { sets.newest(names) } catch (unread: StoreUnread) { throw NotYet("${unread.message}") }
        return StoreProof(press, before, sets, names, store.module, platform)
    }

    /** That the commit of the images is on main, and that check.yml has ended well for it there, for whatever goes out [thorough] too, the same as checked.sh asks. */
    private fun requireChecked(commit: String, thorough: Boolean) {
        fun JsonObject.says(vararg facts: Pair<String, String>) = facts.all { (key, value) -> get(key).textOrNull() == value }
        /**
         * Whether a run of [workflow] ended well on main, among those of the [question], that [suits]. GitHub says `main` of a run on a tag with that name too, and such a run has the workflow of whoever has
         * pushed the tag, so its own commit has to be on the branch.
         */
        fun ended(workflow: String, question: String, suits: (JsonObject) -> Boolean) = rows(ask("actions/workflows/$workflow.yml/runs?$question"), "workflow_runs").any {
            it.says("head_branch" to "main", "path" to ".github/workflows/$workflow.yml", "status" to "completed", "conclusion" to "success") && (it["head_repository"] as? JsonObject)?.says("full_name" to Button.PUBLIC) == true && suits(it) &&
                it["head_sha"].textOrNull().orEmpty().let { sha -> Button.commit.matches(sha) && onMain(sha) }
        }
        need(onMain(commit)) { "$commit is not on main" }
        need(ended("check", "head_sha=$commit&event=push&branch=main&per_page=20") { it.says("head_sha" to commit, "event" to "push") }) { "check has not ended well for $commit on main" }
        // A person can start it for an older commit than the newest one, so it names the commit in its title.
        need(!thorough || ended("thorough", "status=success&branch=main&per_page=100") { it.says("display_title" to "thorough $commit") && it["event"].textOrNull() in setOf("push", "schedule", "workflow_dispatch") }) { "thorough has not ended well for $commit" }
    }

    private companion object {
        /** The tables below [key] of an answer, none if it has no such list. */
        fun rows(said: JsonElement?, key: String): List<JsonObject> = (said as? JsonObject)?.get(key).items().filterIsInstance<JsonObject>()

        const val TRIAL = "trial"
        /** What each stage may ask for. The stage release needs no signature. */
        val KINDS = mapOf(Button.IMAGES to setOf(QuestionKind.FILES), Button.TAKE to setOf(QuestionKind.DIGESTS, QuestionKind.SUMS), "release" to emptySet(), "ota" to setOf(QuestionKind.STABLE), "live-catalogue" to setOf(QuestionKind.CATALOGUE))

        fun kindOf(version: String): String? = if (TrialVersion.read(version) != null) TRIAL else ReleaseVersion.read(version)?.let { if (it.mark == Mark.BETA) "beta" else if (it.mark == null) "stable" else null }
    }
}

/** The words for models that the form of the button knows: one model, a brand, a family and all, as [SigningRules] have them. */
internal class Groups(rules: SigningRules) {
    private val models = rules.models.map { (id, own) -> Triple(id, "brand-${own.brand}", own.line?.let { "family-$it" }) }

    fun of(words: Set<String>): Set<String> = words.flatMap { word ->
        models.filter { (id, brand, family) -> word == "all" || word == id || word == brand || word == family }.map { it.first }.also { need(it.isNotEmpty()) { "this signer does not know $word: it is older than the form, install the one of today" } }
    }.toSet()

    companion object {
        val packed by lazy { Groups(SigningRules.packed) }
    }
}
