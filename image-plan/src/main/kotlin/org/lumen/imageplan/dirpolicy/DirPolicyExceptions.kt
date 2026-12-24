// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.dirpolicy

import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.Planner

/** Attributes of one new directory of one profile that differ from the norm, or that the norm does not cover.
 * [path] is the exact system-relative directory; [evidenceSha256] pins the document with the decision. */
internal data class DirPolicyException(
    val model: String, val path: String, val attributes: ImageAttributes,
    val justification: String, val evidenceSha256: String,
)

/** The register of real exceptions. Empty: no directory is known to need one. An entry here is
 * not an approval, it only refers to one. */
internal val dirPolicyRegister: List<DirPolicyException> = emptyList()

internal class DirPolicyExceptions private constructor(private val entries: Map<Pair<String, String>, DirPolicyException>) {
    fun find(model: String, path: String): DirPolicyException? = entries[model to path]

    companion object {
        private val mode = Regex("[0-7]{4}")
        private val digest = Regex("[0-9a-f]{64}")

        /** Check the whole register against the resolved layouts, so an exception cannot outlive its directory. */
        fun of(planner: Planner, entries: List<DirPolicyException>): DirPolicyExceptions {
            val result = mutableMapOf<Pair<String, String>, DirPolicyException>()
            for (entry in entries) {
                val profile = requireNotNull(planner.registry.profiles[entry.model]) { "exception for an unknown profile" }
                require(profile.versions.all { stock ->
                    dirPolicyDirectories(AppLayout.resolve(planner, profile.id, stock)).any { it.path == entry.path }
                }) { "exception outside application directories" }
                val attributes = entry.attributes
                require(attributes.fields().size == DirPolicyField.entries.size && mode.matches(attributes.mode)) {
                    "incomplete exception attributes"
                }
                require(entry.justification.isNotBlank() && entry.justification.none { it.isISOControl() } &&
                    digest.matches(entry.evidenceSha256)) { "unjustified exception" }
                require(result.put(entry.model to entry.path, entry) == null) { "duplicate exception" }
            }
            return DirPolicyExceptions(result)
        }
    }
}
