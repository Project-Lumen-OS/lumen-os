// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.pool

import java.nio.file.Path
import java.time.Instant
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Decision
import org.lumen.imageplan.Planner
import org.lumen.imageplan.Profile
import org.lumen.imageplan.Target

private val start = Instant.parse("2026-01-01T00:00:00Z")
private const val x64 = "g0082"
private const val x64b = "g0111"
private const val x64c = "g0063"
private const val x32 = "g0153"
private const val jmgo = "kd11cn"

private fun job(n: Int, model: String = x64, mode: Mode = Mode.DECLARATION_REVIEW,
                seconds: Long = 0, priority: Int = 0, memory: Long = 10, disk: Long = 10) =
    Job("j_$n", model, mode, start.plusSeconds(seconds), priority, Demand(memory, disk))

private fun runner(n: Int, targets: Set<Target> = setOf(Target.ARM64),
                   trust: TrustPool = TrustPool.INTERNAL_ONLY, health: Health = Health.READY,
                   memory: Long = 100, disk: Long = 100, slots: Int = 1, occupied: Int = 0,
                   total: Demand = Demand(100, 100), priority: Int = 0) =
    Runner("r_$n", trust, health, priority, total, memory, disk, slots, occupied, targets)

private fun PoolPlanner.preview(jobs: List<Job>, runners: List<Runner>,
                                origin: Origin = Origin.INTERNAL, seconds: Long = 20) =
    preview(Snapshot(origin, start.plusSeconds(seconds), jobs, PoolInventory.validated(runners)))

private fun Preview.placements() = assignments.associate { it.jobId to it.runnerId }
private fun Preview.reasons() = blocked.associate { it.jobId to it.reason }

private fun matrix(planner: Planner, pool: PoolPlanner, teaching: Planner) {
    val rows = planner.registry.profiles.values.toList()
    check(rows.none { it.id == "g0092" })
    val layouts = planner.registry.planned().map { AppLayout.resolve(planner, it.id) }
    check(layouts.map { it.identity }.toSet().size == layouts.size)
    val live = rows.filter { it.boundary == Boundary.LIVE_ONLY }
    check(live.map { it.id }.containsAll(listOf("g0153", jmgo)) && live.none { it.id == "g0171" })
    val sister = planner.registry.model("g0171")
    val dangbei = planner.registry.model("g0153")
    check(sister.capabilities.abi == Target.ARM32 && dangbei.capabilities.abi == Target.ARM32)
    check(sister.routes.engine == "update_engine" && dangbei.routes.engine == "none")
    check(planner.registry.profiles.getValue("g0082").capabilities.abi == Target.ARM64)
    val jobs = rows.mapIndexed { i, row ->
        job(i, row.id,
            if (row.boundary == Boundary.LIVE_ONLY) Mode.LIVE_REVIEW else Mode.DECLARATION_REVIEW)
    }
    val budget = Demand(1000, 1000)
    val plan = pool.preview(jobs, listOf(runner(32, setOf(Target.ARM32), memory = 1000, disk = 1000, slots = rows.size, total = budget),
        runner(64, memory = 1000, disk = 1000, slots = rows.size, total = budget)))
    check(plan.issue == null && plan.assignments.size + plan.blocked.size == rows.size)
    check(plan.assignments.all { it.runnerId == if (it.target == Target.ARM32) "r_32" else "r_64" })
    check(plan.assignments.filter { it.mode == Mode.LIVE_REVIEW }.map { it.model } == live.map { it.id })
    check(plan.assignments.single { it.model == jmgo }.mode == Mode.LIVE_REVIEW)
    // Everybody who is left out has a decision for it, and nobody with one is taken.
    val out = mapOf(Decision.HOLD to Reason.MODEL_HOLD, Decision.OUTSIDE_WAVE to Reason.MODEL_OUTSIDE_WAVE)
    fun Preview.leavesOut(rows: List<Profile>, vararg models: String) = check(blocked.map { it.model }.toSet().containsAll(models.toSet()) &&
        blocked.map { it.model to it.reason }.toSet() == rows.mapNotNull { row -> out[row.decision]?.let { row.id to it } }.toSet())
    plan.leavesOut(rows, "g0058")
    // No real model is on hold today, and the teaching tables have one.
    val others = teaching.registry.profiles.values.toList()
    PoolPlanner(teaching).preview(others.mapIndexed { i, row -> job(i, row.id, if (row.boundary == Boundary.LIVE_ONLY) Mode.LIVE_REVIEW else Mode.DECLARATION_REVIEW) },
        listOf(runner(32, setOf(Target.ARM32), memory = 1000, disk = 1000, slots = others.size, total = budget), runner(64, memory = 1000, disk = 1000, slots = others.size, total = budget))).leavesOut(others, "held000", "ext4000")
    println("scope: ${rows.size} registry models, ${layouts.size} checked app layouts, ${plan.assignments.size} provisional review assignments; " +
        "left out=${plan.blocked.groupingBy { it.reason }.eachCount()} live_only=${live.size}")
}

private fun capacity(pool: PoolPlanner) {
    val jobs = listOf(job(1, priority = 1, memory = 60, disk = 20), job(2, x64b, memory = 60, disk = 20),
        job(3, x32, Mode.LIVE_REVIEW, memory = 10, disk = 30))
    val machines = listOf(runner(1, memory = 65, disk = 65, slots = 2, priority = 100),
        runner(2, memory = 100, disk = 90, slots = 2), runner(3, setOf(Target.ARM32), disk = 29))
    val plan = pool.preview(jobs, machines)
    check(plan.placements() == mapOf("j_1" to "r_2", "j_2" to "r_1"))
    check(plan.reasons() == mapOf("j_3" to Reason.INSUFFICIENT_DISK))
    check(plan == pool.preview(jobs.reversed(), machines.reversed()))
    val exact = pool.preview(listOf(job(1, memory = 100, disk = 100), job(2, x64b, seconds = 1)), listOf(runner(1, slots = 2)))
    check(exact.placements() == mapOf("j_1" to "r_1") && exact.reasons() == mapOf("j_2" to Reason.INSUFFICIENT_MEMORY))
    val cpuIndependent = pool.preview(listOf(job(1, x32, Mode.LIVE_REVIEW)), listOf(runner(64)))
    check(cpuIndependent.reasons() == mapOf("j_1" to Reason.NO_COMPATIBLE_RUNNER))
    val featureJob = job(1).copy(features = setOf("fixture_tool"))
    val ready = runner(2).copy(features = setOf("fixture_tool"))
    check(pool.preview(listOf(featureJob), listOf(runner(1), ready)).placements() == mapOf("j_1" to "r_2"))
    check(pool.preview(listOf(featureJob), listOf(runner(1))).reasons() == mapOf("j_1" to Reason.NO_COMPATIBLE_RUNNER))
}

private fun aging(pool: PoolPlanner) {
    val old = job(1, memory = 80, disk = 80, priority = Int.MIN_VALUE)
    val disjoint = job(2, x32, Mode.LIVE_REVIEW, seconds = 1)
    val other = runner(32, setOf(Target.ARM32))
    // As earlier work drains, would-be backfill can use another runner, but cannot take the only feasible slot.
    for (tick in 2L..6L) {
        val recent = job(3, x64b, seconds = tick, priority = Int.MAX_VALUE)
        val small = runner(2, slots = 2, memory = 50, disk = 100, total = Demand(50, 100))
        val state = runner(1, slots = 2, occupied = 1, memory = 10 * tick, disk = 90)
        val result = pool.preview(listOf(recent, old, disjoint), listOf(state, other, small), seconds = tick)
        check(result.reasons() == mapOf("j_1" to Reason.INSUFFICIENT_MEMORY))
        check(result.placements() == mapOf("j_2" to "r_32", "j_3" to "r_2"))
        val wouldBlock = pool.preview(listOf(recent, old, disjoint), listOf(state, other), seconds = tick)
        check(wouldBlock.reasons() == mapOf("j_1" to Reason.INSUFFICIENT_MEMORY, "j_3" to Reason.DEFERRED_FOR_OLDER_JOB))
        check(wouldBlock.placements() == mapOf("j_2" to "r_32"))
    }
    val released = pool.preview(listOf(job(4, x64c, seconds = 7, priority = Int.MAX_VALUE), old), listOf(runner(1)))
    check(released.placements() == mapOf("j_1" to "r_1") && released.reasons() == mapOf("j_4" to Reason.SLOTS_EXHAUSTED))
    val impossible = pool.preview(listOf(old.copy(demand = Demand(101, 100)), job(2, x64b, seconds = 1)), listOf(runner(1)))
    check(impossible.reasons() == mapOf("j_1" to Reason.EXCEEDS_TOTAL_CAPACITY) && impossible.placements() == mapOf("j_2" to "r_1"))
}

private fun loss(pool: PoolPlanner) {
    val jobs = listOf(job(1), job(2, x32, Mode.LIVE_REVIEW))
    val a = runner(1, setOf(Target.ARM64, Target.ARM32), priority = 10, slots = 2)
    val b = runner(2)
    check(pool.preview(jobs, listOf(a, b)).placements() == mapOf("j_1" to "r_1", "j_2" to "r_1"))
    val failed = a.copy(health = Health.FAILED)
    val result = pool.preview(jobs, listOf(failed, b))
    check(result.placements() == mapOf("j_1" to "r_2") && result.reasons() == mapOf("j_2" to Reason.RUNNER_UNAVAILABLE))
    check(pool.preview(jobs, listOf(b)).reasons() == mapOf("j_2" to Reason.NO_COMPATIBLE_RUNNER))
}

private fun scope(pool: PoolPlanner) {
    val jobs = listOf(job(1), job(2, x64b).copy(requiresTrustedRunner = true))
    val inside = runner(1, priority = Int.MAX_VALUE, slots = 2)
    val outside = runner(2, trust = TrustPool.PR_ISOLATED, slots = 2)
    val pr = pool.preview(jobs, listOf(inside, outside), Origin.EXTERNAL_PR)
    check(pr.placements() == mapOf("j_1" to "r_2") && pr.reasons() == mapOf("j_2" to Reason.EXTERNAL_PR_REQUIRES_TRUSTED_RUNNER))
    check(pr == pool.preview(jobs, listOf(inside.copy(health = Health.FAILED, freeMemoryMib = 0), outside), Origin.EXTERNAL_PR))
    check(pr == pool.preview(jobs, listOf(outside), Origin.EXTERNAL_PR))
    check(pool.preview(jobs, listOf(inside, outside)).placements() == mapOf("j_1" to "r_1", "j_2" to "r_1"))
    check(pool.preview(jobs, listOf(outside)).blocked.all { it.reason == Reason.NO_RUNNER_IN_TRUST_POOL })
    check(runCatching { PoolInventory.validated(listOf(inside, outside.copy(id = inside.id))) }.exceptionOrNull() is IllegalArgumentException)
    val denied = listOf(job(1, x32), job(2, x64, Mode.LIVE_REVIEW), job(3, "g0092"), job(5, jmgo))
    check(pool.preview(denied, listOf(inside, outside)).reasons() == mapOf("j_1" to Reason.LIVE_ONLY_MODEL,
        "j_2" to Reason.LIVE_REVIEW_OUT_OF_SCOPE, "j_3" to Reason.UNKNOWN_MODEL,
        "j_5" to Reason.LIVE_ONLY_MODEL))
    check(pool.preview(emptyList(), listOf(inside)).issue == RequestIssue.EMPTY_SELECTION)
    check(pool.preview(listOf(job(1), job(1, x64b)), listOf(inside)).issue == RequestIssue.DUPLICATE_JOB_ID)
    check(pool.preview(listOf(job(1, seconds = 21)), listOf(inside)).issue == RequestIssue.INVALID_QUEUE_TIME)
}

/** Standalone targeted checks; no Gradle task or pool job. The negative selector deliberately returns 3. */
fun main(args: Array<String>) {
    require(args.size == 2)
    val module = Path.of(args[0])
    val planner = Planner.load(module.resolve("registry.toml"))
    val pool = PoolPlanner(planner)
    val selector = args[1]
    when (selector) {
        "matrix-plan-assignment" -> matrix(planner, pool, Planner.unreviewed(module.resolve("src/test/fixtures/registry/registry.toml")))
        "free-capacity" -> capacity(pool)
        "aging-after-pressure" -> aging(pool)
        "runner-loss" -> loss(pool)
        "trust-scope-and-models" -> scope(pool)
        "negative-overlap" -> {
            val denied = pool.preview(listOf(job(1, x32), job(2, x32, Mode.LIVE_REVIEW), job(3)),
                listOf(runner(1, Target.entries.toSet(), slots = 3)))
            check(denied.issue == RequestIssue.OVERLAPPING_MODEL && denied.assignments.isEmpty() && denied.blocked.isEmpty())
            println("checked $selector: OVERLAPPING_MODEL; zero assignments")
            kotlin.system.exitProcess(3)
        }
        else -> error("unknown selector")
    }
    println("checked $selector")
}
