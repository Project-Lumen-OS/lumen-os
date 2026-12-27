// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import com.google.gson.JsonElement
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import org.lumen.imageplan.approval.APPROVERS
import org.lumen.imageplan.approval.Approver
import org.lumen.imageplan.approval.Button
import org.lumen.imageplan.approval.NotApproved
import org.lumen.imageplan.approval.PublicRun
import org.lumen.imageplan.readJson

/**
 * Whether the owner has let one stage of a release go. He does it in the public repository, in the run of its button, see [Button]. Here nobody is believed: approval.sh has asked GitHub about the
 * run LUMEN_APPROVAL, and [PublicRun] judges the answers. The name of the approved job says which images they are, by their digest or by the commit from which that run has made them itself.
 *
 * One approval is good for each stage once, until that is done.
 */
internal class Approval(private val env: Map<String, String>, private val people: List<Approver> = APPROVERS, private val now: () -> Instant = Instant::now) {
    private val number by lazy { env["LUMEN_APPROVAL"].orEmpty().trim().also { need(it.matches(Regex("[0-9]{1,18}")), "LUMEN_APPROVAL is the number of a run") } }
    private val place by lazy { Path.of(env["LUMEN_APPROVAL_PLACE"]?.takeIf { it.isNotBlank() } ?: refuse("nobody has asked GitHub about the approval")) }
    private fun answer(name: String): JsonElement = place.resolve(name).let { file -> try { readJson(Files.readAllBytes(file)) } catch (_: Exception) { refuse("the answer of GitHub about the approval cannot be read: $name") } }
    private fun <T> judged(judge: () -> T): T = try { judge() } catch (refused: NotApproved) { refuse("the approval opens nothing: ${refused.message}") }
    private val run by lazy { judged { PublicRun(number.toLong(), answer("run.json"), answer("reviews.json"), answer("jobs.json"), answer("main.json"), now(), people) } }

    /** Who has let [stage] go for the images of [plan] that [accepted] names. */
    fun by(stage: String, plan: ImagePlan, accepted: Path): String = judged {
        // The run that has made the images is known by them, so the commit is enough for it. Any other one has to name them.
        run.approved(Button.environment(stage), Button.jobs(stage, plan.run.revision.takeIf { plan.approval == number.toLong() }, word(plan.run.id, accepted)))
    }

    private fun mark(place: Path, stage: String) = place.resolve("$number.${run.attempt}.$stage.tsv")

    /** Marks this approval of [stage] as used, before anything is done with it. */
    fun use(stage: String, state: HostState) = state.locked("approvals") { place ->
        val mark = mark(place, stage)
        need(Files.notExists(mark), "this approval of ${Button.environment(stage)} was used already for the stage $stage: run its failed job again, and GitHub asks for a new one")
        Table("approval-v1", listOf(listOf("stage", stage), listOf("used", "${now()}"))).write(mark)
    }

    /** The stage has come to no end, or only waits for a signature. It goes on with the same approval: its programs know what they have done and do nothing twice. */
    fun back(stage: String, state: HostState) = state.locked("approvals") { place -> need(Files.deleteIfExists(mark(place, stage)), "this approval of ${Button.environment(stage)} was not in use for the stage $stage") }

    companion object {
        /** So many signs of the digest are in the word, 160 bits: with all of them GitHub might cut a title. */
        private const val SIGNS = 40

        /** The stages that have to be done before [stage]. */
        fun before(stage: String): List<String> = when (stage) { Button.TAKE -> emptyList(); "release" -> listOf(Button.TAKE); else -> listOf(Button.TAKE, "release") }

        /** How a person names the images of one run: its number and the digest of the plan and of every accepted image with its SHA-256. */
        fun word(images: String, accepted: Path): String = "$images.${look(accepted).sha256.take(SIGNS)}"
    }
}
