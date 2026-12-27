// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import org.lumen.imageplan.PackageIdentity
import org.lumen.imageplan.imageanswers.AnswerRow
import org.lumen.imageplan.systemlayer.LayerModel
import org.lumen.imageplan.systemlayer.LayerValues

/**
 * What is known about one image before anything of it is made. All of it follows from the registry, the tables, the [base] and the order: [layer] has the values for the texts of the
 * recipe. Only [review] is the word of a person, from reviews.tsv, and null for a model that nobody has looked at.
 */
internal class PackRecords(val base: PackBase, model: LayerModel, order: PackOrder, identities: Map<String, PackageIdentity>, val review: PackReview?) {
    val nodes get() = base.nodes
    val capabilities get() = base.capabilities
    val layer = LayerValues(model.recipe, order.version, order.buildId, statistics.mapNotNull { identities[it]?.owner }.sorted().joinToString(","), order.commit.takeUnless { order.local })
    /** The same for the review. It is about the image without its version, its minute and its commit: a row of reviews.tsv is a part of that commit and could never name it. */
    val reviewed = LayerValues(layer.recipe, AnswerRow.LOCAL, PackReview.MINUTE, layer.statsApps, null)

    private companion object {
        /** The apps that send statistics and wait for the consent to them: those whose recipe takes a module with consent=statistics (module.conf). An image names their packages in one property. */
        val statistics = listOf("LumenProjector", "LumenUpdater")
    }
}
