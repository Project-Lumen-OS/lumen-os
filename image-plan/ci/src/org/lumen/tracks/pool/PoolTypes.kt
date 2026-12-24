// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.pool

import java.time.Instant
import org.lumen.imageplan.ModelId
import org.lumen.imageplan.Stock
import org.lumen.imageplan.Target

private val jobId = Regex("j_[a-z0-9_]{1,48}")
private val runnerId = Regex("r_[0-9]{1,12}")
private val capability = Regex("[a-z][a-z0-9_-]{0,31}")

private fun validFeatures(features: Set<String>) =
    features.all { capability.matches(it) && it !in setOf("arm32", "arm64") }

enum class Origin { INTERNAL, EXTERNAL_PR }
enum class TrustPool { INTERNAL_ONLY, PR_ISOLATED }
enum class Health { READY, FAILED, OFFLINE }
// No mode authorizes beta, installation, catalog updates, or deployment. LOCAL_IMAGE only names a job that image.yml has planned.
enum class Mode { DECLARATION_REVIEW, LIVE_REVIEW, LOCAL_IMAGE }

data class ModelStock(val model: String, val stock: String) {
    init { require(ModelId.read(model) != null && Stock.read(stock) != null) }
}

data class Demand(val memoryMib: Long, val diskMib: Long) {
    init { require(memoryMib > 0 && diskMib > 0) }
}

data class Job(
    val id: String,
    val pair: ModelStock,
    val mode: Mode,
    val queuedAt: Instant,
    val priority: Int,
    val demand: Demand,
    val features: Set<String> = emptySet(),
    val requiresTrustedRunner: Boolean = false
) {
    init { require(jobId.matches(id) && validFeatures(features)) }
}

data class Runner(
    val id: String,
    val trust: TrustPool,
    val health: Health,
    val priority: Int,
    val total: Demand,
    val freeMemoryMib: Long,
    val freeDiskMib: Long,
    val slots: Int,
    val occupiedSlots: Int,
    val targets: Set<Target>,
    val features: Set<String> = emptySet()
) {
    init {
        require(runnerId.matches(id) && slots > 0 && occupiedSlots in 0..slots)
        require(freeMemoryMib in 0..total.memoryMib && freeDiskMib in 0..total.diskMib)
        require(validFeatures(features))
    }
}

/** Build in the trusted inventory producer, before letting any caller see a scoped result. */
class PoolInventory private constructor(private val runners: List<Runner>) {
    internal fun scopedTo(trust: TrustPool) = runners.filter { it.trust == trust }

    companion object {
        fun validated(runners: Collection<Runner>): PoolInventory {
            val copy = runners.map { it.copy(targets = it.targets.toSet(), features = it.features.toSet()) }
            require(copy.distinctBy(Runner::id).size == copy.size) { "runner identity overlaps inventory entries" }
            return PoolInventory(copy)
        }
    }
}

data class Snapshot(val origin: Origin, val observedAt: Instant, val jobs: List<Job>, val inventory: PoolInventory)

enum class RequestIssue { EMPTY_SELECTION, DUPLICATE_JOB_ID, OVERLAPPING_PAIR, INVALID_QUEUE_TIME }
enum class Reason {
    EXTERNAL_PR_REQUIRES_TRUSTED_RUNNER, UNKNOWN_MODEL, UNKNOWN_STOCK, MODEL_HOLD, MODEL_OUTSIDE_WAVE,
    LIVE_ONLY_MODEL, LIVE_REVIEW_OUT_OF_SCOPE, NO_RUNNER_IN_TRUST_POOL, NO_COMPATIBLE_RUNNER,
    RUNNER_UNAVAILABLE, EXCEEDS_TOTAL_CAPACITY, SLOTS_EXHAUSTED, INSUFFICIENT_MEMORY, INSUFFICIENT_DISK,
    DEFERRED_FOR_OLDER_JOB
}

data class Assignment(val jobId: String, val pair: ModelStock, val mode: Mode, val target: Target, val runnerId: String)
data class Blocked(val jobId: String, val pair: ModelStock, val mode: Mode, val reason: Reason)
/** Always provisional; no result describes a lease or grants authority. */
@ConsistentCopyVisibility
data class Preview internal constructor(
    val assignments: List<Assignment>, val blocked: List<Blocked>, val issue: RequestIssue? = null
)
