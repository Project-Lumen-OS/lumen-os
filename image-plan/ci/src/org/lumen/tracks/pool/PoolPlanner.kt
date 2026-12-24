// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.pool

import org.lumen.imageplan.Beta
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Planner
import org.lumen.imageplan.Target

/** Only computes a preview. No I/O, runner contact, commands, leases, or retry decisions. */
class PoolPlanner(private val planner: Planner) {
    private class Capacity(val runner: Runner) {
        var memory = runner.freeMemoryMib
        var disk = runner.freeDiskMib
        var occupied = runner.occupiedSlots
        var deferredForOlder = false

        fun consume(job: Job) {
            check(occupied < runner.slots && memory >= job.demand.memoryMib && disk >= job.demand.diskMib)
            occupied++
            memory -= job.demand.memoryMib
            disk -= job.demand.diskMib
        }
    }

    fun preview(snapshot: Snapshot): Preview = place(snapshot, ::policyFailure)

    /** The same spreading for jobs that another plan has admitted already. Only the room of the runners is asked here. */
    internal fun place(snapshot: Snapshot, refused: (Origin, Job) -> Reason? = { _, _ -> null }): Preview {
        fun reject(issue: RequestIssue) = Preview(emptyList(), emptyList(), issue)
        val jobs = snapshot.jobs.toList()
        if (jobs.isEmpty()) return reject(RequestIssue.EMPTY_SELECTION)
        if (jobs.distinctBy(Job::id).size != jobs.size) return reject(RequestIssue.DUPLICATE_JOB_ID)
        // Identity is the exact declared pair, independent of job ID or requested review mode.
        if (jobs.distinctBy(Job::pair).size != jobs.size) return reject(RequestIssue.OVERLAPPING_PAIR)
        if (jobs.any { it.queuedAt > snapshot.observedAt }) return reject(RequestIssue.INVALID_QUEUE_TIME)
        val trust = when (snapshot.origin) {
            Origin.INTERNAL -> TrustPool.INTERNAL_ONLY
            Origin.EXTERNAL_PR -> TrustPool.PR_ISOLATED
        }
        val inventory = snapshot.inventory.scopedTo(trust).map(::Capacity)
        val assignments = mutableListOf<Assignment>()
        val blocked = mutableListOf<Blocked>()
        for (job in jobs.sortedWith(compareBy<Job> { it.queuedAt }.thenByDescending { it.priority }.thenBy { it.id })) {
            val reason = refused(snapshot.origin, job) ?: run {
                val plan = planner.plan(job.pair.model, job.pair.stock)
                allocate(job, plan.declaration.profile.capabilities.abi, inventory, assignments)
            }
            if (reason != null) blocked += Blocked(job.id, job.pair, job.mode, reason)
        }
        return Preview(assignments.toList(), blocked.toList())
    }

    private fun policyFailure(origin: Origin, job: Job): Reason? {
        if (origin == Origin.EXTERNAL_PR && job.requiresTrustedRunner) return Reason.EXTERNAL_PR_REQUIRES_TRUSTED_RUNNER
        val (model, stock) = job.pair
        val profile = planner.registry.profiles[model] ?: return Reason.UNKNOWN_MODEL
        if (stock !in profile.versions) return Reason.UNKNOWN_STOCK
        val boundary = planner.registry.plan(model, stock).boundary
        return when {
            boundary == Boundary.HOLD || profile.beta == Beta.HOLD -> Reason.MODEL_HOLD
            profile.beta == Beta.OUTSIDE_WAVE -> Reason.MODEL_OUTSIDE_WAVE
            boundary == Boundary.LIVE_ONLY && job.mode != Mode.LIVE_REVIEW -> Reason.LIVE_ONLY_MODEL
            boundary != Boundary.LIVE_ONLY && job.mode == Mode.LIVE_REVIEW -> Reason.LIVE_REVIEW_OUT_OF_SCOPE
            else -> null
        }
    }

    private fun allocate(job: Job, target: Target, inventory: List<Capacity>,
                         assignments: MutableList<Assignment>): Reason? {
        if (inventory.isEmpty()) return Reason.NO_RUNNER_IN_TRUST_POOL
        val compatible = inventory.filter { target in it.runner.targets && it.runner.features.containsAll(job.features) }
        if (compatible.isEmpty()) return Reason.NO_COMPATIBLE_RUNNER
        val ready = compatible.filter { it.runner.health == Health.READY }
        if (ready.isEmpty()) return Reason.RUNNER_UNAVAILABLE
        val demand = job.demand
        val feasible = ready.filter { it.runner.total.memoryMib >= demand.memoryMib && it.runner.total.diskMib >= demand.diskMib }
        if (feasible.isEmpty()) return Reason.EXCEEDS_TOTAL_CAPACITY
        val unguarded = feasible.filterNot { it.deferredForOlder }
        if (unguarded.isEmpty()) return Reason.DEFERRED_FOR_OLDER_JOB
        val withSlot = unguarded.filter { it.occupied < it.runner.slots }
        val withMemory = withSlot.filter { it.memory >= demand.memoryMib }
        val withDisk = withMemory.filter { it.disk >= demand.diskMib }
        if (withDisk.isEmpty()) {
            // Recompute the same preference across waves while this older job is waiting.
            // Later jobs may still use all other runners; no real reservation is created.
            unguarded.minWith(compareByDescending<Capacity> { it.runner.priority }.thenBy { it.runner.id })
                .deferredForOlder = true
            return when {
                withSlot.isEmpty() -> Reason.SLOTS_EXHAUSTED
                withMemory.isEmpty() -> Reason.INSUFFICIENT_MEMORY
                else -> Reason.INSUFFICIENT_DISK
            }
        }
        val preference = Comparator<Capacity> { a, b ->
            (a.occupied.toLong() * b.runner.slots).compareTo(b.occupied.toLong() * a.runner.slots)
        }.thenByDescending { minOf(it.memory - demand.memoryMib, it.disk - demand.diskMib) }
            .thenByDescending { it.memory }.thenByDescending { it.disk }
            .thenByDescending { it.runner.priority }.thenBy { it.runner.id }
        val best = withDisk.minWith(preference)
        best.consume(job)
        assignments += Assignment(job.id, job.pair, job.mode, target, best.runner.id)
        return null
    }
}
