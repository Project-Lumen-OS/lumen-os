// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

/** What a job takes on a computer, or what a computer has. */
internal data class Demand(val memoryMib: Long, val diskMib: Long) {
    init { require(memoryMib > 0 && diskMib > 0) }
    operator fun plus(other: Demand) = Demand(memoryMib + other.memoryMib, diskMib + other.diskMib)
}

/** A computer of the pool, as it says of itself: its [slots] are the jobs that it takes at the same time. */
internal data class Runner(val id: String, val total: Demand, val freeMemoryMib: Long, val freeDiskMib: Long, val slots: Int, val occupiedSlots: Int = 0) {
    init { require(slots > 0 && occupiedSlots in 0..slots && freeMemoryMib in 0..total.memoryMib && freeDiskMib in 0..total.diskMib) }

    /** Null if a job with this [demand] can start here now. */
    fun refuses(demand: Demand): Reason? = when {
        total.memoryMib < demand.memoryMib || total.diskMib < demand.diskMib -> Reason.EXCEEDS_TOTAL_CAPACITY
        occupiedSlots >= slots -> Reason.SLOTS_EXHAUSTED
        freeMemoryMib < demand.memoryMib -> Reason.INSUFFICIENT_MEMORY
        freeDiskMib < demand.diskMib -> Reason.INSUFFICIENT_DISK
        else -> null
    }

    fun with(demand: Demand) = copy(freeMemoryMib = freeMemoryMib - demand.memoryMib, freeDiskMib = freeDiskMib - demand.diskMib, occupiedSlots = occupiedSlots + 1)
}

/** Why a job finds no place, the one that no waiting helps first. */
internal enum class Reason { EXCEEDS_TOTAL_CAPACITY, SLOTS_EXHAUSTED, INSUFFICIENT_MEMORY, INSUFFICIENT_DISK }

/** Which computer of [pool] each of [jobs] jobs with the same [demand] gets, the first job first. Each goes where the fewest of the places are taken, and then where the most is left. Those behind the last place get none. */
internal fun spread(jobs: Int, pool: List<Runner>, demand: Demand): List<String> {
    val now = pool.associateByTo(sortedMapOf()) { it.id }
    return generateSequence {
        now.values.filter { it.refuses(demand) == null }.minWithOrNull(compareBy<Runner> { it.occupiedSlots.toDouble() / it.slots }.thenByDescending { minOf(it.freeMemoryMib - demand.memoryMib, it.freeDiskMib - demand.diskMib) }
            .thenByDescending { it.freeMemoryMib }.thenByDescending { it.freeDiskMib }.thenBy { it.id })?.also { now[it.id] = it.with(demand) }?.id
    }.take(jobs).toList()
}
