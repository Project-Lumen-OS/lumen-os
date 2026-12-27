// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.approval

import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException
import org.lumen.imageplan.items

/** A person as GitHub knows him. A login can be given up and taken by somebody else, the number cannot. */
internal data class Approver(val login: String, val id: Long)

/** Who may let a release go. Two copies of it count, and a change of main changes neither: that of the commit which the form of the private repository names, and that of the installed signer. */
internal val APPROVERS = listOf(Approver("kmuradoff", 33734321))

/** Why a run of the button opens nothing. */
internal class NotApproved(reason: String) : IllegalArgumentException(reason)

/**
 * What GitHub tells everybody about the run [number] of the button: the [run] itself, its [reviews], the [jobs] of its last attempt, and how its commit stands to [main]. Whoever has fetched these
 * answers believes nothing beside them. A run of another workflow, of another branch or repository is refused at once, and so is one that has ended: then nobody waits for anything any more.
 *
 * The environments of the public repository ask the owner. What they do not give is asked here: that a reviewer who was added in the settings opens nothing ([people]).
 */
internal class PublicRun(number: Long, run: JsonElement, private val reviews: JsonElement, private val jobs: JsonElement, main: JsonElement, private val now: Instant, private val people: List<Approver> = APPROVERS) {
    /** The button may be pressed on for a job that has failed. GitHub asks the owner again then, so each attempt has approvals of its own. */
    val attempt: Int
    val commit: String
    /** What the owner reads above the run: the fields of the form, or the word of images that were made before. */
    val title: String

    init {
        val table = run as? JsonObject ?: no("GitHub has no such run")
        need(table.said("id") == "$number") { "GitHub has answered about another run" }
        need(listOf("repository", "head_repository").all { table.under(it).said("full_name") == Button.PUBLIC }) { "it is from another repository than ${Button.PUBLIC}" }
        need(table.said("path") == Button.WORKFLOW) { "it is a run of another workflow than ${Button.WORKFLOW}" }
        need(table.said("event") == "workflow_dispatch" && table.said("head_branch") == "main") { "it was not started by hand on main" }
        need(table["conclusion"] is JsonNull) { "it has ended with ${table.said("conclusion").ifEmpty { "nothing that GitHub says" }}" }
        attempt = table.said("run_attempt").toIntOrNull()?.takeIf { it > 0 } ?: no("GitHub does not say which attempt it is")
        commit = table.said("head_sha").takeIf(Button.commit::matches) ?: no("GitHub names no commit of it")
        val way = main as? JsonObject ?: JsonObject()
        need(way.said("status") in setOf("ahead", "identical") && way.under("merge_base_commit").said("sha") == commit) { "its commit is not on main" }
        title = table.said("display_title")
    }

    /** Who has let go the job with one of these [names] behind [environment]. It has to be at work now: GitHub starts it only behind the approval, for this attempt too. */
    fun approved(environment: String, names: Set<String>): String {
        val job = (jobs as? JsonObject)?.get("jobs").rows().singleOrNull { it.said("name") in names } ?: no("it has no job ${names.joinToString(" or ") { "\"$it\"" }}, so the approval is for something else")
        need(job.said("status") == "in_progress") { "its job \"${job.said("name")}\" is not at work: ${job.said("status")}" }
        val began = try { Instant.parse(job.said("started_at")) } catch (_: DateTimeParseException) { no("GitHub does not say when its job began") }
        need(Duration.between(began, now).let { it > SKEW.negated() && it < VALID }) { "its job began more than ${VALID.toHours()} hours ago" }
        val own = reviews.rows().filter { review -> review["environments"].rows().any { it.said("name") == environment } }
        need(own.isNotEmpty()) { "nobody has approved $environment" }
        need(own.all { it.said("state") == "approved" }) { "$environment was refused" }
        val users = own.map { it.under("user") }
        return people.firstOrNull { one -> users.any { it.said("id") == "${one.id}" && it.said("login").equals(one.login, ignoreCase = true) } }?.login ?: no("$environment was approved by nobody who may do that")
    }

    private companion object {
        val VALID: Duration = Duration.ofHours(24)
        /** A clock may be a little behind that of GitHub. */
        val SKEW: Duration = Duration.ofMinutes(10)

        fun no(reason: String): Nothing = throw NotApproved(reason)
        inline fun need(good: Boolean, reason: () -> String) { if (!good) no(reason()) }
        /** A text, a number or a word, and nothing where there is none. */
        fun JsonObject.said(key: String): String = (get(key) as? JsonPrimitive)?.asString.orEmpty()
        fun JsonObject.under(key: String): JsonObject = get(key) as? JsonObject ?: JsonObject()
        fun JsonElement?.rows(): List<JsonObject> = items().filterIsInstance<JsonObject>()
    }
}
