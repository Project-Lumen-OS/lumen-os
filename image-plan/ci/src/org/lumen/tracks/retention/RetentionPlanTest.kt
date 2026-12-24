// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.retention

private const val root = "/owned/runs"
private fun run(path: String = "$root/old", bytes: Long? = 10) =
    RetentionDirectory(path, "run-01", true, RetentionTree.VERIFIED_PLAIN, bytes)
private fun policy(vararg entries: RetentionDirectory) = RetentionPolicy(
    root, entries.associate { it.path to "run-01" }, emptySet(), emptySet(), emptySet(),
)

internal val retentionCases: Map<String, () -> Unit> = linkedMapOf(
    "retention-estimate" to {
        val first = run()
        val second = run("$root/old2", 20)
        val zero = run("$root/zero", 0)
        val input = listOf(second, first, zero)
        val rules = policy(first, second, zero).copy(protectedPaths = setOf("$root/old22"))
        val plan = planRetention(input, rules)
        check(plan.estimatedBytes == 30L && plan.refusals.isEmpty())
        check(plan.decisions.map { it.path } == input.map { it.path })
        check(plan.decisions.map { it.estimatedBytes } == listOf(20L, 10L, 0L))
        check(plan.decisions.all { it.refusals.isEmpty() })
        check(planRetention(input, rules) == plan)
        check(planRetention(emptyList(), rules) == RetentionPlan(emptyList(), 0, emptySet()))
    },
    "retention-refusals" to {
        val old = run()
        fun refused(entry: RetentionDirectory, rules: RetentionPolicy, vararg reasons: RetentionRefusal) {
            val plan = planRetention(listOf(entry), rules)
            check(plan.estimatedBytes == 0L && plan.refusals.isEmpty())
            check(plan.decisions.single() == RetentionDecision(entry.path, reasons.toSet(), null))
        }
        val trusted = policy(old)
        refused(old, policy(), RetentionRefusal.OWNERSHIP_MISSING)
        refused(old.copy(runId = null), trusted, RetentionRefusal.OWNERSHIP_MISSING)
        refused(old.copy(runId = "other-run", completed = false), trusted,
            RetentionRefusal.OWNERSHIP_MISMATCH, RetentionRefusal.NOT_COMPLETED)
        refused(old.copy(completed = false), trusted, RetentionRefusal.NOT_COMPLETED)
        val similar = run("${root}-other/old")
        refused(similar, trusted, RetentionRefusal.OUTSIDE_MANAGED_ROOT, RetentionRefusal.OWNERSHIP_MISSING)
        // The root also contains a known run, even though that run is not in this inventory.
        refused(run(root), trusted, RetentionRefusal.OUTSIDE_MANAGED_ROOT,
            RetentionRefusal.OWNERSHIP_MISSING, RetentionRefusal.OVERLAPPING_ENTRIES)
        for (blocked in listOf(root, old.path, "${old.path}/pinned")) {
            refused(old, trusted.copy(activeLeases = setOf(blocked), requiredArtifacts = setOf(blocked),
                protectedPaths = setOf(blocked)), RetentionRefusal.ACTIVE_LEASE,
                RetentionRefusal.REQUIRED_ARTIFACT, RetentionRefusal.PROTECTED_PATH)
        }
        refused(old, trusted.copy(protectedPaths = setOf("/")), RetentionRefusal.PROTECTED_PATH)
        refused(old.copy(tree = RetentionTree.SYMBOLIC_LINK), trusted, RetentionRefusal.SYMBOLIC_LINK)
        refused(old.copy(tree = RetentionTree.HARD_LINK), trusted, RetentionRefusal.HARD_LINK)
        refused(old.copy(tree = RetentionTree.OTHER_UNSAFE), trusted, RetentionRefusal.UNSAFE_TREE)
        refused(old.copy(tree = RetentionTree.UNKNOWN), trusted, RetentionRefusal.TREE_UNVERIFIED)
        refused(old.copy(allocatedBytes = -1), trusted, RetentionRefusal.SIZE_UNVERIFIED)
        refused(old.copy(allocatedBytes = null), trusted, RetentionRefusal.SIZE_UNVERIFIED)
    },
    "retention-overlap" to {
        val parent = run()
        val child = run("${parent.path}/child")
        val independent = run("$root/old2")
        val rules = policy(parent, child, independent)
        for (input in listOf(listOf(parent, child, independent), listOf(parent, parent, independent),
                listOf(parent, independent))) {
            val plan = planRetention(input, rules)
            check(plan.estimatedBytes == independent.allocatedBytes)
            check(plan.decisions.last().refusals.isEmpty())
            check(plan.decisions.dropLast(1).all { it.estimatedBytes == null &&
                it.refusals == setOf(RetentionRefusal.OVERLAPPING_ENTRIES) })
        }
        // An inventoried descendant with no ownership proof still blocks its parent.
        val plan = planRetention(listOf(parent, child.copy(completed = false)), policy(parent))
        check(plan.estimatedBytes == 0L && plan.decisions.all { RetentionRefusal.OVERLAPPING_ENTRIES in it.refusals })
        val dup = planRetention(listOf(independent, independent), policy(independent))
        check(dup.decisions.all { it.refusals == setOf(RetentionRefusal.OVERLAPPING_ENTRIES) })
    },
    "retention-input" to {
        val old = run()
        val rules = policy(old)
        for (malformed in listOf("relative", "$root//old", "$root/./old", "$root/other/../old",
                "$root/old/", "$root\\old", "$root/ol\nd", "$root/ol\u0000d", "$root/олd")) {
            val plan = planRetention(listOf(old, run(malformed)), rules)
            check(plan.estimatedBytes == null)
            check(plan.refusals == setOf(RetentionRefusal.INVENTORY_PATH_UNVERIFIED))
            check(plan.decisions.first().estimatedBytes == null)
            check(plan.decisions.last().path == null && RetentionRefusal.INVALID_PATH in plan.decisions.last().refusals)
        }
        val missing = planRetention(listOf(old), RetentionPolicy(root, null, null, null, null))
        check(missing.estimatedBytes == null && missing.decisions.single().estimatedBytes == null)
        check(missing.refusals == setOf(RetentionRefusal.OWNERSHIP_UNVERIFIED, RetentionRefusal.LEASES_UNVERIFIED,
            RetentionRefusal.ARTIFACTS_UNVERIFIED, RetentionRefusal.PROTECTED_PATHS_UNVERIFIED))
        for (invalidRules in listOf(rules.copy(activeLeases = setOf("relative")),
                rules.copy(requiredArtifacts = setOf("$root/../keep")), rules.copy(protectedPaths = setOf("//keep")),
                rules.copy(ownedRuns = mapOf(old.path to "  ")), rules.copy(ownedRuns = mapOf("/elsewhere" to "run-01")))) {
            val plan = planRetention(listOf(old), invalidRules)
            check(plan.estimatedBytes == null && plan.decisions.single().estimatedBytes == null)
            check(plan.refusals == setOf(RetentionRefusal.INVALID_POLICY))
        }
        val invalidRoot = planRetention(emptyList(), policy().copy(managedRoot = "/"))
        check(invalidRoot == RetentionPlan(emptyList(), null, setOf(RetentionRefusal.INVALID_MANAGED_ROOT)))
    },
    "retention-overflow" to {
        val max = run(bytes = Long.MAX_VALUE)
        val one = run("$root/one", 1)
        val rules = policy(max, one)
        check(planRetention(listOf(max), rules).estimatedBytes == Long.MAX_VALUE)
        val plan = planRetention(listOf(max, one), rules)
        check(plan.estimatedBytes == null && plan.refusals == setOf(RetentionRefusal.SIZE_OVERFLOW))
        check(plan.decisions.all { it.estimatedBytes == null && it.refusals == setOf(RetentionRefusal.SIZE_OVERFLOW) })
    },
)
