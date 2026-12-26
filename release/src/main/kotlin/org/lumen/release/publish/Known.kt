// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import org.lumen.release.ReleaseTags

/**
 * Which versions of each model are out or were, as GitHub has them, the only place that knows it: the plan of the images counts by this table. A release is `out`. The tag of a version without a
 * release that everybody sees is `gone`: [Withdrawal] has made it a draft, or [Retention] has taken it away. Its number stays taken, because somebody may still run it. The tags
 * that belong to no version of a model, such as those of the update channels, are left out.
 */
fun knownReleases(hub: GitHub, tags: ReleaseTags): String {
    val out = hub.releases().filter { !it.draft }.map { it.tag }.toSet()
    val rows = (out + hub.tags()).sorted().mapNotNull(tags::of).map { listOf(it.tag, it.model.id, "${it.version}", if (it.tag in out) "out" else "gone") }
    return (listOf(listOf("tag", "model", "version", "state")) + rows).joinToString("") { it.joinToString("\t", postfix = "\n") }
}
