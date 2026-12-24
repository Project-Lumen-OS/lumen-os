// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.changes

import org.lumen.imageplan.Component
import org.lumen.imageplan.Declaration

/** A user-facing record already approved by the caller for this changelog. */
data class ApprovedChange(
    val id: String,
    val component: Component,
    val text: String,
    val excludedModels: Set<String> = emptySet(),
)

data class ChangelogEntry(val id: String, val text: String)

/**
 * A local projection of a resolved declaration matrix, not a release or eligibility decision.
 * Entries with the same ID must have identical text. Their model exclusions are combined.
 */
fun changelogByModel(
    matrix: List<Declaration>,
    changes: Iterable<ApprovedChange>,
): Map<String, List<ChangelogEntry>> {
    val models = matrix.groupBy { it.profile.id }.toSortedMap().mapValues { (_, rows) ->
        val component = rows.first().profile.capabilities.component
        require(rows.all { it.profile.capabilities.component == component }) { "inconsistent model component" }
        component
    }
    val records = changes.toList()
    require(records.all { it.id.isNotBlank() && it.text.isNotBlank() }) { "blank changelog ID or text" }
    val knownComponents = models.values.toSet()
    require(records.all { it.component in knownComponents }) { "unknown changelog component" }
    require(records.all { models.keys.containsAll(it.excludedModels) }) { "unknown changelog model exclusion" }

    val result = models.mapValues { mutableListOf<ChangelogEntry>() }
    for ((id, group) in records.groupBy { it.id }.toSortedMap()) {
        val text = group.first().text
        require(group.all { it.text == text }) { "conflicting changelog text for one change ID" }
        val components = group.mapTo(mutableSetOf()) { it.component }
        val exclusions = group.flatMapTo(mutableSetOf()) { it.excludedModels }
        val entry = ChangelogEntry(id, text)
        for ((model, component) in models) {
            if (component in components && model !in exclusions) result.getValue(model).add(entry)
        }
    }
    return result
}
