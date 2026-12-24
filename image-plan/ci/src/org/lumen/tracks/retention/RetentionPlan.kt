// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.retention

/** Evidence from the completed directory and its tree, not policy or an authorization. */
data class RetentionDirectory(
    val path: String,
    val runId: String?,
    val completed: Boolean,
    val tree: RetentionTree,
    val allocatedBytes: Long?,
)

enum class RetentionTree { VERIFIED_PLAIN, SYMBOLIC_LINK, HARD_LINK, OTHER_UNSAFE, UNKNOWN }

/** Each non-null collection must be authoritative and complete for the same snapshot. */
data class RetentionPolicy(
    val managedRoot: String,
    val ownedRuns: Map<String, String>?, // independently verified directory path -> creating run ID
    val activeLeases: Set<String>?,
    val requiredArtifacts: Set<String>?,
    val protectedPaths: Set<String>?,
)

enum class RetentionRefusal {
    INVALID_MANAGED_ROOT, OWNERSHIP_UNVERIFIED, LEASES_UNVERIFIED, ARTIFACTS_UNVERIFIED,
    PROTECTED_PATHS_UNVERIFIED, INVALID_POLICY, INVALID_PATH, INVENTORY_PATH_UNVERIFIED,
    OUTSIDE_MANAGED_ROOT, OVERLAPPING_ENTRIES, NOT_COMPLETED, OWNERSHIP_MISSING, OWNERSHIP_MISMATCH,
    ACTIVE_LEASE, REQUIRED_ARTIFACT, PROTECTED_PATH, SYMBOLIC_LINK, HARD_LINK, UNSAFE_TREE,
    TREE_UNVERIFIED, SIZE_UNVERIFIED, SIZE_OVERFLOW,
}

/** In input order. A non-null estimate (including zero) marks a dry-run candidate only. */
data class RetentionDecision(val path: String?, val refusals: Set<RetentionRefusal>, val estimatedBytes: Long?)
data class RetentionPlan(
    val decisions: List<RetentionDecision>, val estimatedBytes: Long?, val refusals: Set<RetentionRefusal>,
)

private val posixSegment = Regex("[A-Za-z0-9._-]+")

private fun canonical(path: String): Boolean = path == "/" || path.startsWith('/') &&
    path.drop(1).split('/').all { it != "." && it != ".." && posixSegment.matches(it) }

private fun within(path: String, root: String): Boolean =
    path == root || root == "/" || path.startsWith("$root/")

private fun intersects(a: String, b: String): Boolean = within(a, b) || within(b, a)

/** Pure, fail-closed planning for an explicit Linux snapshot. Never consults the host. */
fun planRetention(inventory: List<RetentionDirectory>, policy: RetentionPolicy): RetentionPlan {
    val paths = inventory.map { it.path.takeIf(::canonical) }
    val owned = policy.ownedRuns
    val leases = policy.activeLeases
    val artifacts = policy.requiredArtifacts
    val protectedPaths = policy.protectedPaths
    val root = policy.managedRoot
    val global = buildSet {
        if (!canonical(root) || root == "/") add(RetentionRefusal.INVALID_MANAGED_ROOT)
        if (owned == null) add(RetentionRefusal.OWNERSHIP_UNVERIFIED)
        if (leases == null) add(RetentionRefusal.LEASES_UNVERIFIED)
        if (artifacts == null) add(RetentionRefusal.ARTIFACTS_UNVERIFIED)
        if (protectedPaths == null) add(RetentionRefusal.PROTECTED_PATHS_UNVERIFIED)
        if (owned?.any { (path, run) -> !canonical(path) || path == root || !within(path, root) || run.isBlank() } == true ||
            listOfNotNull(leases, artifacts, protectedPaths).any { set -> set.any { !canonical(it) } }
        ) add(RetentionRefusal.INVALID_POLICY)
        // A noncanonical row could alias another candidate, so do not estimate space for any row.
        if (paths.any { it == null }) add(RetentionRefusal.INVENTORY_PATH_UNVERIFIED)
    }
    val counts = paths.filterNotNull().groupingBy { it }.eachCount()
    val overlaps = counts.filterValues { it > 1 }.keys.toMutableSet()
    val knownPaths = counts.keys + owned.orEmpty().keys.filter(::canonical)
    for (path in knownPaths) {
        var slash = path.lastIndexOf('/')
        while (slash >= 0 && path != "/") {
            val parent = if (slash == 0) "/" else path.substring(0, slash)
            if (parent in knownPaths) {
                overlaps += path
                overlaps += parent
            }
            slash = path.lastIndexOf('/', slash - 1)
        }
    }
    val decisions = inventory.mapIndexed { index, directory ->
        val path = paths[index]
        val reasons = buildSet {
            addAll(global)
            if (path == null) add(RetentionRefusal.INVALID_PATH) else {
                if (path == root || !within(path, root)) add(RetentionRefusal.OUTSIDE_MANAGED_ROOT)
                if (path in overlaps) add(RetentionRefusal.OVERLAPPING_ENTRIES)
                val expectedRun = owned?.get(path)
                if (expectedRun == null || directory.runId.isNullOrBlank()) add(RetentionRefusal.OWNERSHIP_MISSING)
                else if (expectedRun != directory.runId) add(RetentionRefusal.OWNERSHIP_MISMATCH)
                if (leases?.any { intersects(path, it) } == true) add(RetentionRefusal.ACTIVE_LEASE)
                if (artifacts?.any { intersects(path, it) } == true) add(RetentionRefusal.REQUIRED_ARTIFACT)
                if (protectedPaths?.any { intersects(path, it) } == true) add(RetentionRefusal.PROTECTED_PATH)
            }
            if (!directory.completed) add(RetentionRefusal.NOT_COMPLETED)
            when (directory.tree) {
                RetentionTree.VERIFIED_PLAIN -> Unit
                RetentionTree.SYMBOLIC_LINK -> add(RetentionRefusal.SYMBOLIC_LINK)
                RetentionTree.HARD_LINK -> add(RetentionRefusal.HARD_LINK)
                RetentionTree.OTHER_UNSAFE -> add(RetentionRefusal.UNSAFE_TREE)
                RetentionTree.UNKNOWN -> add(RetentionRefusal.TREE_UNVERIFIED)
            }
            if (directory.allocatedBytes == null || directory.allocatedBytes < 0) add(RetentionRefusal.SIZE_UNVERIFIED)
        }
        RetentionDecision(path, reasons, directory.allocatedBytes.takeIf { reasons.isEmpty() })
    }
    if (global.isNotEmpty()) return RetentionPlan(decisions, null, global)
    var total = 0L
    for (decision in decisions) {
        val bytes = decision.estimatedBytes ?: continue
        if (Long.MAX_VALUE - total < bytes) return RetentionPlan(decisions.map {
            if (it.estimatedBytes == null) it else it.copy(
                refusals = it.refusals + RetentionRefusal.SIZE_OVERFLOW, estimatedBytes = null,
            )
        }, null, setOf(RetentionRefusal.SIZE_OVERFLOW))
        total += bytes
    }
    return RetentionPlan(decisions, total, emptySet())
}
