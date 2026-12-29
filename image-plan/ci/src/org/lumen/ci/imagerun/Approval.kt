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
import org.lumen.imageplan.approval.Pressed
import org.lumen.imageplan.approval.PublicRun
import org.lumen.imageplan.readJson

/**
 * Whether the owner has pressed the button of the public repository for one stage of a release, see [Button]. Here nobody is believed: approval.sh has asked GitHub about the run LUMEN_APPROVAL, and
 * [PublicRun] judges the answers. The name of its job says which images they are, by their digest or by the commit from which that run has made them itself, and its title says what he has pressed for.
 * The images were asked for in the private repository, by whoever has the token for it, so the form that stands in their plan has to be the same one.
 *
 * Nobody writes down that a stage was started. A run that has ended opens nothing any more, one computer does one stage at a time, and a stage that is started again finds what is done already.
 */
internal class Approval(private val env: Map<String, String>, private val people: List<Approver> = APPROVERS, private val now: () -> Instant = Instant::now) {
    private val number by lazy { env["LUMEN_APPROVAL"].orEmpty().trim().also { need(it.matches(Regex("[0-9]{1,18}")), "LUMEN_APPROVAL is the number of a run") }.toLong() }
    private val place by lazy { Path.of(env["LUMEN_APPROVAL_PLACE"]?.takeIf { it.isNotBlank() } ?: refuse("nobody has asked GitHub about the run of the button")) }
    private fun answer(name: String): JsonElement = place.resolve(name).let { file -> try { readJson(Files.readAllBytes(file)) } catch (_: Exception) { refuse("the answer of GitHub about the run of the button cannot be read: $name") } }

    /** Who has pressed the button for [stage] of the images of [plan] that [accepted] names. */
    fun by(stage: String, plan: ImagePlan, accepted: Path): String = by(stage, plan.run, plan.approval, plan.form, accepted)

    /** The same for whatever the [run] has made that the button with the number [approval] has started, and the [form] that stands in its plan. */
    fun by(stage: String, run: Run, approval: Long?, form: Pressed, accepted: Path): String = try {
        val public = PublicRun(number, answer("run.json"), answer("jobs.json"), answer("main.json"), now(), people)
        // The run that has made the images is known by them, so the commit is enough for it. Any other one has to name them.
        val who = public.pressed(Button.jobs(stage, run.revision.takeIf { approval == number }, word(run.id, accepted)))
        need(public.form == form, "these images were made for \"$form\", and run $number of the button was pressed for \"${public.form}\"")
        who
    } catch (refused: NotApproved) { refuse("run $number of the button opens nothing: ${refused.message}") }

    companion object {
        /** So many signs of the digest are in the word, 160 bits: with all of them GitHub might cut a title. */
        private const val SIGNS = 40

        /** The stages that have to be done before [stage]. */
        fun before(stage: String): List<String> = when (stage) { Button.TAKE -> emptyList(); "release" -> listOf(Button.TAKE); else -> listOf(Button.TAKE, "release") }

        /** How a person names the images of one run: its number and the digest of the plan and of every accepted image with its SHA-256. */
        fun word(images: String, accepted: Path): String = "$images.${look(accepted).sha256.take(SIGNS)}"
    }
}
