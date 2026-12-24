// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Path
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.PackageIdentity
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.Profile
import org.lumen.imageplan.PublishedCodes
import org.lumen.imageplan.dirpolicy.dirPolicyKey
import org.lumen.imageplan.packinputs.PackInputsIssue.*
import org.lumen.imageplan.systemlayer.LayerPlan
import org.lumen.tracks.imageanswers.RecordVersion

/**
 * Everything that the version of a release asks more than a checking build. A checking build has the version 0.0.0, says what is otherwise than the reviewed state and goes on. An
 * image with any other version is only made if
 *
 *  1. it stands on a recorded base, and the checkout is one commit without a changed file, which the image names,
 *  2. the version can be one of this model, and `candidates` of the model in registry.toml has it with a decision ([requireOrder]),
 *  3. no package has a lower version code than the one that went out, not even one that published/codes.tsv lets wait ([requirePackages]),
 *  4. no package of the base lacks a fix of layer/base-fixes.tsv ([requireFixes]),
 *  5. every path of the image is as reviews.tsv has it for this pair ([requireReview]).
 *
 * The image is as local and unsigned as any other one, and nothing here is a permission to publish it.
 */
internal class PackRelease private constructor(private val module: Path, private val pair: String, /** The decision that allows this version. */ val decision: String) {
    fun requirePackages(layout: AppLayout, found: Map<String, PackageIdentity>) {
        val published = PublishedCodes.load(module)
        for ((app, identity) in found) published.against(layout.declaration.profile, app, identity)?.let { throw PackInputsRefused(PACKAGE_VERSION, "${PublishedCodes.TABLE}: $it") }
    }

    /** [final] is the finished partition with its system directory [prefix]. */
    fun requireFixes(plan: LayerPlan, prefix: String, final: Map<String, Node>) {
        for (one in plan.unfixed) dirPolicyKey(prefix, one.path).let { path -> demand((final[path]?.payload as? Payload.Regular)?.sha256 != one.sha256, BASE_FIXES, "base-fixes.tsv: ${one.path} is without ${one.fixes}", path) }
    }

    fun requireReview(difference: PackDifference) = difference.requireSame(pair)

    companion object {
        /** Null for a checking build. */
        fun of(order: PackOrder, model: Profile, stock: String): PackRelease? = if (order.local) null else PackRelease(order.module, "${model.id}-$stock", requireOrder(order, model, stock))

        private fun requireOrder(order: PackOrder, model: Profile, stock: String): String {
            fun refuse(why: String): Nothing = throw PackInputsRefused(RELEASE, "${order.version} for ${model.id}-$stock: $why")
            if (order.own != null) refuse("an image on a base of your own has the version 0.0.0")
            if (order.commit == null) refuse("the checkout has to be one commit without a changed file")
            RecordVersion.uncounted(order.version, model.id, model.parts.versionCode)?.let(::refuse)
            return model.candidates.singleOrNull { it.stock == stock && it.version == order.version }?.decision ?: refuse("candidates of the model in registry.toml has no entry for this stock and version")
        }
    }
}
