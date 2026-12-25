// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.imagerun

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant

/** A person as GitHub knows him. A login can be given up and taken by somebody else, the number cannot. */
internal data class Approver(val login: String, val id: Long)

/**
 * Whether the owner has let one stage of a release go. He does it in the public repository: the workflow release.yml has an environment with a required reviewer for
 * each stage, and the title of its run names the images by their digest, so he approves these images and no other ones. Here nobody is believed. The answers of
 * GitHub about that run are judged, which approval.sh has asked for: that it is this workflow, started by hand on main from a commit of main, for exactly these
 * images, not older than a day, and with a review of this stage by one of [APPROVERS].
 *
 * What the environments do not give and stays here: [APPROVERS] is a part of the commit that the form of the private repository names, so a reviewer who is
 * added in the settings opens nothing, the day, and that an approval is good once.
 */
internal class Approval(private val env: Map<String, String>, private val people: List<Approver> = APPROVERS, private val now: () -> Instant = Instant::now) {
    private val place by lazy { Path.of(given("LUMEN_APPROVAL_PLACE").ifEmpty { refuse("nobody has asked GitHub about the approval") }) }
    private fun given(name: String) = env[name].orEmpty().trim()

    private fun answer(name: String): JsonElement = place.resolve(name).let { file -> try { JsonParser.parseString(Files.readString(file)) } catch (_: Exception) { refuse("the answer of GitHub about the approval cannot be read: $name") } }
    private fun JsonObject.text(name: String): String = get(name)?.takeIf { it.isJsonPrimitive }?.asString ?: ""
    private fun JsonObject.under(name: String): JsonObject = get(name)?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()

    /** Who has approved [stage] for the images of [accepted], which the run [images] has made. */
    fun by(stage: String, images: String, accepted: Path): String {
        val run = answer("run.json").takeIf { it.isJsonObject }?.asJsonObject ?: refuse("the answer of GitHub about the approval cannot be read: run.json")
        need(run.text("id") == given("LUMEN_APPROVAL"), "GitHub has answered about another run than the approval")
        need(listOf("repository", "head_repository").all { run.under(it).text("full_name") == ImageCaller.PUBLIC }, "the approval is from another repository than ${ImageCaller.PUBLIC}")
        need(run.text("path") == RELEASE, "the approval is a run of another workflow than $RELEASE")
        need(run.text("event") == "workflow_dispatch" && run.text("head_branch") == "main", "the approval is no start of release by hand on main")
        need(run.text("run_attempt") == "1", "the approval is a repeated run: start release again")
        need(run.text("conclusion").let { it.isEmpty() || it == "failure" }, "the run of the approval has ended with ${run.text("conclusion")}")
        val began = runCatching { Instant.parse(run.text("run_started_at")) }.getOrElse { refuse("GitHub does not say when the approval began") }
        need(Duration.between(began, now()).let { it > SKEW.negated() && it < VALID }, "the approval is older than ${VALID.toHours()} hours: start release again")
        val main = answer("main.json").takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
        need(main.text("status") in setOf("ahead", "identical") && main.under("merge_base_commit").text("sha") == run.text("head_sha"), "the commit of the approval is not on main")
        need(run.text("display_title") == "release ${word(images, accepted)}", "the approval is for other images")
        val reviews = answer("reviews.json").takeIf { it.isJsonArray }?.asJsonArray?.map { it.asJsonObject }.orEmpty()
            .filter { review -> review.get("environments")?.takeIf { it.isJsonArray }?.asJsonArray?.any { it.asJsonObject.text("name") == environment(stage) } == true }
        need(reviews.isNotEmpty(), "nobody has approved ${environment(stage)}")
        need(reviews.all { it.text("state") == "approved" }, "${environment(stage)} was refused")
        val users = reviews.map { it.under("user") }
        return people.firstOrNull { one -> users.any { it.text("id") == "${one.id}" && it.text("login").equals(one.login, ignoreCase = true) } }?.login ?: refuse("${environment(stage)} was approved by nobody who may do that")
    }

    private fun mark(place: Path, stage: String) = place.resolve("${given("LUMEN_APPROVAL").also { need(it.matches(Regex("[0-9]{1,19}")), "LUMEN_APPROVAL is the number of a run") }}.$stage.tsv")

    /** Marks this approval of [stage] as used, before anything is done with it. */
    fun use(stage: String, state: HostState) = state.locked("approvals") { place ->
        val mark = mark(place, stage)
        need(Files.notExists(mark), "this approval of ${environment(stage)} was used already: start release again")
        Table("approval-v1", listOf(listOf("stage", stage), listOf("used", "${now()}"))).write(mark)
    }

    /** The stage waits for a signature and goes on later with the same approval, for the rest of its day. Its programs know what they have done and do nothing twice. */
    fun back(stage: String, state: HostState) = state.locked("approvals") { place -> need(Files.deleteIfExists(mark(place, stage)), "this approval of ${environment(stage)} was not in use") }

    companion object {
        /** Who may let a release go. Whoever changes this changes a file of main, and the form of the private repository goes on with the commit that it names. */
        val APPROVERS = listOf(Approver("kmuradoff", 33734321))
        val STAGES = listOf("take", "release", "ota", "live-catalogue")
        /** The one stage that leaves everything on its computer. */
        const val TAKE = "take"
        val VALID: Duration = Duration.ofHours(24)
        /** The clock of this computer may be a little behind that of GitHub. */
        private val SKEW: Duration = Duration.ofMinutes(10)
        /** So many signs of the digest are in the title, 160 bits: with all of them GitHub might cut the title. */
        private const val SIGNS = 40

        fun environment(stage: String) = "lumen-$stage"
        /** The stages that have to be done before [stage]. */
        fun before(stage: String): List<String> = when (stage) { TAKE -> emptyList(); "release" -> listOf(TAKE); else -> listOf(TAKE, "release") }

        /** How a person names the images of one run: its number and the digest of the plan and of every accepted image with its SHA-256. */
        fun word(images: String, accepted: Path): String = "$images.${look(accepted).sha256.take(SIGNS)}"
    }
}
