// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Path
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.PackageIdentity
import org.lumen.imageplan.Profile
import org.lumen.imageplan.PublishedCodes
import org.lumen.imageplan.imageanswers.AnswerRow
import org.lumen.imageplan.imageanswers.RecordVersion
import org.lumen.imageplan.packinputs.PackInputsIssue.*
import org.lumen.models.TrialVersion

/**
 * Everything that a version asks more than a checking build. A checking build has the version 0.0.0, says what is otherwise than the reviewed state and goes on. An image with the version
 * of a release is only made if
 *
 *  1. it stands on a recorded base, and the checkout is one commit without a changed file, which the image names,
 *  2. the version can be one of this model, and `candidates` of the model in registry.toml has it with a decision ([requireOrder]),
 *  3. no package has a lower version code than the one that went out, not even one that published/codes.tsv lets wait ([requirePackages]),
 *  4. every path of the image is as reviews.tsv has it for this model ([requireReview]).
 *
 * The image is as local and unsigned as any other one, and nothing here is a permission to publish it.
 *
 * A trial, such as 1.0.12-beta3-trial1, is for our own projectors and goes nowhere. So it can differ from the reviewed state and says in what, and nobody has to decide about it. But it is installed over a
 * release, and the next one over it: it asks for a recorded base, a version that the model can have, and the version codes of 3.
 */
internal class PackRelease private constructor(private val module: Path, private val model: String, /** The decision that allows this version, null for a trial. */ val decision: String?) {
    fun requirePackages(layout: AppLayout, found: Map<String, PackageIdentity>) {
        val published = PublishedCodes.load(module)
        for ((app, identity) in found) published.against(layout.profile, app, identity)?.let { throw PackInputsRefused(PACKAGE_VERSION, "${PublishedCodes.TABLE}: $it") }
    }

    fun requireReview(difference: PackDifference) { if (decision != null) difference.requireSame(model) }

    companion object {
        /** Null for a checking build. */
        fun of(order: PackOrder, model: Profile): PackRelease? = if (AnswerRow.checkingVersion(order.version)) null else PackRelease(order.module, model.id, requireOrder(order, model))

        private fun requireOrder(order: PackOrder, model: Profile): String? {
            fun refuse(why: String): Nothing = throw PackInputsRefused(RELEASE, "${order.version} for ${model.id}: $why")
            if (order.own != null) refuse("an image on a base of your own has the version 0.0.0")
            TrialVersion.read(order.version)?.let { trial -> RecordVersion.untried(trial, model.id, model.parts.versionCode)?.let(::refuse); return null }
            if (order.commit == null) refuse("the checkout has to be one commit without a changed file")
            RecordVersion.uncounted(order.version, model.id, model.parts.versionCode)?.let(::refuse)
            return model.candidates.singleOrNull { it.version == order.version }?.decision ?: refuse("candidates of the model in registry.toml has no entry for this version")
        }
    }
}
