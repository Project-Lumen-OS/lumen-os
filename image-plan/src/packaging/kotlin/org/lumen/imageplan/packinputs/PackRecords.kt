// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.PackageIdentity
import org.lumen.imageplan.dirpolicy.DirPolicyRule
import org.lumen.imageplan.inputreceipt.InputSubject
import org.lumen.imageplan.systemlayer.LayerModel
import org.lumen.imageplan.systemlayer.LayerValues
import org.lumen.tracks.imageanswers.AnswerRow

/**
 * What is known about one image before anything of it is made. All of it follows from the registry, the tables, the [base] and the order: [subject] names the pair and its base, [layer]
 * has the values for the texts of the recipe, [rules] every directory that the packages add. Only [review] is the word of a person, from reviews.tsv, and null for a pair that nobody
 * has looked at.
 */
internal class PackRecords(val base: PackBase, layout: AppLayout, model: LayerModel, order: PackOrder, identities: Map<String, PackageIdentity>, val review: PackReview?) {
    val subject = base.ground.let { ground -> InputSubject(layout.declaration.profile.id, layout.declaration.stock, ground.source, ground.file) }
    val root get() = PackBase.ROOT
    val nodes get() = base.nodes
    val capabilities get() = base.capabilities
    val layer = LayerValues(model.recipe, order.version, order.buildId, statistics.mapNotNull { identities[it]?.owner }.sorted().joinToString(","), order.commit.takeUnless { order.local })
    /** The same for the review. It is about the image without its version, its minute and its commit: a row of reviews.tsv is a part of that commit and could never name it. */
    val reviewed = LayerValues(layer.recipe, AnswerRow.LOCAL, PackReview.MINUTE, layer.statsApps, null)

    /** Every directory that the packages add to the base, below the system directory. Whether it is like the ones beside it is asked with the finished description, see PackInputs.ground. */
    val rules: List<DirPolicyRule> = run {
        fun above(path: String) = path.substringBeforeLast('/', "")
        val known = nodes.map { it.path }.toSet()
        val added = root.place(layout).flatMap { entry -> generateSequence(above(entry.path), ::above).takeWhile { it.isNotEmpty() } }.toSortedSet() - known
        added.map { path -> PackDirectories.attributes.run { DirPolicyRule(path.removePrefix("${root.prefix}/"), mode, uid!!, gid!!, label!!, "the directory of every package") } }
    }

    companion object {
        /** The apps that send statistics and wait for the consent to them: those whose recipe takes a module with consent=statistics (module.conf). An image names their packages in one property. */
        private val statistics = listOf("LumenProjector", "LumenUpdater")
    }
}
