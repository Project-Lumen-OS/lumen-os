// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.dirpolicy

import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter

/** The proposed rule for application directories this build creates. A proposal, not an observation of any image. */
internal val dirPolicyNorm = ImageAttributes("0755", 0, 0, "u:object_r:system_file:s0")

/** OWN: app/<App> or priv-app/<App> of the assigned application. OTHER_NAME: a directory of one assigned
 * package under a different name (LeanbackIME). The norm never covers the latter. */
internal enum class DirPolicyPlace { OWN, OTHER_NAME }

/** [path] is relative to the system directory; [origin] is the assignment that puts [app] there. */
internal data class DirPolicyDirectory(val path: String, val app: String, val origin: String, val place: DirPolicyPlace)

/** Compare whole assigned paths. Directories shared by packages (product/overlay) and parents are not included. */
internal fun dirPolicyDirectories(layout: AppLayout): List<DirPolicyDirectory> = layout.entries.mapNotNull { entry ->
    val dir = entry.path.substringBeforeLast('/')
    val place = when {
        entry.path != "$dir/${dir.substringAfterLast('/')}.apk" -> return@mapNotNull null
        dir == "app/${entry.app}" || dir == "priv-app/${entry.app}" -> DirPolicyPlace.OWN
        else -> DirPolicyPlace.OTHER_NAME
    }
    DirPolicyDirectory(dir, entry.app, entry.origin, place)
}.sortedBy { it.path }

/** What the verified base image says about one path. No fact at all means unknown, never absent. */
internal sealed interface DirPolicyBaseFact {
    data object Absent : DirPolicyBaseFact
    data class Present(val kind: ImageMetadataWriter.Kind, val attributes: ImageAttributes) : DirPolicyBaseFact
}

/** [facts] use the same keys as the writer inventory. The caller attests them for exactly this binding. */
internal data class DirPolicyBase(val binding: ImageMetadataWriter.Binding, val facts: Map<String, DirPolicyBaseFact>)

/** One explicit recipe instruction; null means the recipe is silent about the field.
 * [open] lists recipe conditions without an established value. */
internal data class DirPolicyRule(
    val path: String, val mode: String?, val uid: Int?, val gid: Int?, val label: String?,
    val source: String, val open: Set<String> = emptySet(),
)

internal enum class DirPolicyField { MODE, UID, GID, LABEL }

/** [proposed] are the fields taken from [dirPolicyNorm] rather than from evidence or an explicit decision. */
internal sealed interface DirPolicyReason {
    val proposed: Set<DirPolicyField>

    data class Inherited(val baseArtifactSha256: String) : DirPolicyReason {
        override val proposed get() = emptySet<DirPolicyField>()
    }
    data class Exception(val justification: String, val evidenceSha256: String) : DirPolicyReason {
        override val proposed get() = emptySet<DirPolicyField>()
    }
    data class Recipe(val sources: List<String>, override val proposed: Set<DirPolicyField>) : DirPolicyReason
    data object Norm : DirPolicyReason {
        override val proposed get() = DirPolicyField.entries.toSet()
    }
}

internal enum class DirPolicyIssue {
    NOT_IN_IMAGE, NOT_DIRECTORY, ORIGIN_UNKNOWN, BASE_NOT_DIRECTORY, BASE_INCOMPLETE,
    OPEN_CONDITION, SYMBOLIC_LABEL, CONFLICT, NEEDS_DECISION, TYPE_NOT_ALLOWED,
}

internal sealed interface DirPolicyOutcome { val directory: DirPolicyDirectory }
internal data class DirPolicyEntry(
    override val directory: DirPolicyDirectory, val attributes: ImageAttributes, val reason: DirPolicyReason,
) : DirPolicyOutcome
internal data class DirPolicyStop(override val directory: DirPolicyDirectory, val issue: DirPolicyIssue) : DirPolicyOutcome

/** [outside] are layout directories this rule does not touch; the writer still demands their declarations. */
internal class DirPolicyResult(
    val layout: AppLayout, val prefix: String, val outcomes: List<DirPolicyOutcome>, val outside: List<String>,
) {
    val stops get() = outcomes.filterIsInstance<DirPolicyStop>()

    /** Never a partial answer: one undecided directory withholds all of them. */
    fun declarations(): List<ImageMetadataWriter.Declaration> {
        require(stops.isEmpty()) { "directory attributes need a decision" }
        return outcomes.filterIsInstance<DirPolicyEntry>()
            .map { ImageMetadataWriter.Declaration(dirPolicyKey(prefix, it.directory.path), it.attributes) }
    }
}

internal fun dirPolicyKey(prefix: String, path: String) = if (prefix.isEmpty()) path else "$prefix/$path"

/**
 * Decide the attributes of every application directory of [layout], or say why it cannot be decided.
 * [inventory] is the final image census that later goes to the writer unchanged, with the SELinux types
 * resolved for this target. [prefix] is the system directory inside the partition: "" or "system".
 */
internal fun dirPolicy(
    layout: AppLayout, prefix: String, inventory: ImageMetadataWriter.VerifiedInventory, base: DirPolicyBase,
    rules: List<DirPolicyRule>, exceptions: DirPolicyExceptions,
): DirPolicyResult {
    val binding = inventory.binding
    require(binding.layoutId == layout.identity) { "foreign directory layout" }
    require(base.binding == binding) { "foreign base evidence" }
    require(binding.partition == "system") { "not the system image" }
    require(prefix == "" || prefix == "system") { "unknown system prefix" }
    val nodes = inventory.nodes.associateBy { it.relativePath }
    require(nodes.size == inventory.nodes.size) { "duplicate image node" }
    val directories = dirPolicyDirectories(layout)
    val paths = directories.map { it.path }.toSet()
    // A rule we do not apply must stay visible to its owner instead of disappearing here.
    require(rules.all { it.path in paths }) { "rule outside application directories" }
    val stated = rules.groupBy { it.path }

    val outcomes = directories.map { directory ->
        val key = dirPolicyKey(prefix, directory.path)
        decide(directory, nodes[key]?.kind, base.facts[key], binding.baseArtifactSha256, stated[directory.path].orEmpty(),
            exceptions.find(layout.declaration.profile.id, directory.path), inventory.resolvedSelinuxTypes)
    }
    val all = layout.entries.flatMap { entry ->
        generateSequence(entry.path.substringBeforeLast('/')) { it.substringBeforeLast('/', "") }.takeWhile { it.isNotEmpty() }
    }
    return DirPolicyResult(layout, prefix, outcomes, (all - paths).distinct().sorted())
}

private fun decide(
    directory: DirPolicyDirectory, kind: ImageMetadataWriter.Kind?, fact: DirPolicyBaseFact?, baseSha256: String,
    rules: List<DirPolicyRule>, exception: DirPolicyException?, types: Set<String>,
): DirPolicyOutcome {
    fun stop(issue: DirPolicyIssue) = DirPolicyStop(directory, issue)
    if (kind == null) return stop(DirPolicyIssue.NOT_IN_IMAGE)
    if (kind != ImageMetadataWriter.Kind.DIRECTORY) return stop(DirPolicyIssue.NOT_DIRECTORY)
    if (rules.any { it.open.isNotEmpty() }) return stop(DirPolicyIssue.OPEN_CONDITION)
    // {LABEL} is an explicit value we cannot read. Replacing it with the norm would hide the rule.
    if (rules.any { it.label != null && '{' in it.label }) return stop(DirPolicyIssue.SYMBOLIC_LABEL)
    val values = rules.flatMap { fields(it.mode, it.uid, it.gid, it.label).entries }.groupBy({ it.key }, { it.value })
    if (values.values.any { it.distinct().size > 1 }) return stop(DirPolicyIssue.CONFLICT)
    val recipe = values.mapValues { it.value.first() }

    val entry = when (fact) {
        null -> return stop(DirPolicyIssue.ORIGIN_UNKNOWN)
        is DirPolicyBaseFact.Present -> {
            val found = fact.attributes.fields()
            if (fact.kind != ImageMetadataWriter.Kind.DIRECTORY) return stop(DirPolicyIssue.BASE_NOT_DIRECTORY)
            if (found.size != DirPolicyField.entries.size) return stop(DirPolicyIssue.BASE_INCOMPLETE)
            // Exceptions are for new directories only; a rule may confirm the base but not silently change it.
            if (exception != null || !found.agrees(recipe)) return stop(DirPolicyIssue.CONFLICT)
            DirPolicyEntry(directory, fact.attributes, DirPolicyReason.Inherited(baseSha256))
        }
        DirPolicyBaseFact.Absent -> if (exception != null) {
            if (!exception.attributes.fields().agrees(recipe)) return stop(DirPolicyIssue.CONFLICT)
            DirPolicyEntry(directory, exception.attributes,
                DirPolicyReason.Exception(exception.justification, exception.evidenceSha256))
        } else {
            val proposed = DirPolicyField.entries.toSet() - recipe.keys
            if (directory.place != DirPolicyPlace.OWN && proposed.isNotEmpty()) return stop(DirPolicyIssue.NEEDS_DECISION)
            val reason = if (rules.isEmpty()) DirPolicyReason.Norm else DirPolicyReason.Recipe(rules.map { it.source }, proposed)
            DirPolicyEntry(directory, attributes(dirPolicyNorm.fields() + recipe), reason)
        }
    }
    // The writer repeats this together with its syntax checks. Here it decides whether the norm may be proposed at all.
    if (entry.attributes.label?.split(':', limit = 4)?.getOrNull(2) !in types) return stop(DirPolicyIssue.TYPE_NOT_ALLOWED)
    return entry
}

private fun fields(mode: String?, uid: Int?, gid: Int?, label: String?): Map<DirPolicyField, String> = buildMap {
    if (mode != null) put(DirPolicyField.MODE, mode)
    if (uid != null) put(DirPolicyField.UID, uid.toString())
    if (gid != null) put(DirPolicyField.GID, gid.toString())
    if (label != null) put(DirPolicyField.LABEL, label)
}

internal fun ImageAttributes.fields() = fields(mode, uid, gid, label)

private fun Map<DirPolicyField, String>.agrees(stated: Map<DirPolicyField, String>) = stated.all { (field, value) -> this[field] == value }

private fun attributes(fields: Map<DirPolicyField, String>) = ImageAttributes(
    fields.getValue(DirPolicyField.MODE), fields.getValue(DirPolicyField.UID).toInt(),
    fields.getValue(DirPolicyField.GID).toInt(), fields.getValue(DirPolicyField.LABEL),
)
