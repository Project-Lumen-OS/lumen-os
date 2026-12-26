// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.time.Duration
import java.time.Instant
import org.lumen.ci.pool.Demand
import org.lumen.ci.pool.Job
import org.lumen.ci.pool.Mode
import org.lumen.ci.pool.Origin
import org.lumen.ci.pool.PoolInventory
import org.lumen.ci.pool.PoolPlanner
import org.lumen.ci.pool.Reason
import org.lumen.ci.pool.Runner
import org.lumen.ci.pool.Snapshot

/** The state that the jobs of one host share, outside of every checkout. The lock is held by one process at a time. */
internal class HostState(val root: Path, inputs: ImageInputs) {
    init {
        need(root.isAbsolute && Files.isDirectory(root, NOFOLLOW_LINKS) && root.toRealPath() == root, "the state of this runner is missing or linked")
        // Neutral results must never meet the queue or the catalog of real ones, in either direction.
        need(Files.exists(root.resolve(NeutralInputs.MARK), NOFOLLOW_LINKS) == inputs.rehearsal, "inputs and state of this runner are not both for a rehearsal or both real")
    }

    fun <T> locked(name: String, action: (Path) -> T): T {
        val place = Files.createDirectories(root.resolve(name))
        return FileChannel.open(place.resolve(".lock"), CREATE, WRITE, NOFOLLOW_LINKS).use { channel -> channel.lock().use { action(place) } }
    }

    companion object {
        fun of(env: Map<String, String>, inputs: ImageInputs) =
            HostState(Path.of(env["LUMEN_IMAGE_STATE"]?.takeIf { it.isNotBlank() } ?: refuse("LUMEN_IMAGE_STATE of this runner is not set")), inputs)
    }
}

/** Free memory and disk of a host in MiB, and what it has in all. [tmpfs] is a directory in its memory with that much room, null if there is none. */
internal data class HostNow(val total: Demand, val memoryMib: Long, val diskMib: Long, val tmpfs: Path? = null, val tmpfsMib: Long = 0)

internal fun hostNow(place: Path): HostNow {
    val memory = Files.readAllLines(Path.of("/proc/meminfo")).associate { it.substringBefore(':') to it.substringAfter(':').trim().substringBefore(' ').toLong() / 1024 }
    val store = Files.getFileStore(place)
    val total = memory.getValue("MemTotal")
    // A service has a limit of its own, and what lies in a tmpfs counts there.
    val free = minOf(memory.getValue("MemAvailable"), memoryLimit() ?: total, total)
    val shared = Path.of("/tmp").takeIf { Files.isDirectory(it) && Files.isWritable(it) }?.let { it to Files.getFileStore(it) }?.takeIf { (_, there) -> there.type() == "tmpfs" }
    // systemd gives each user 80 % of a tmpfs. Nobody can ask for that number, and the free space says nothing of it: a program that comes there is killed.
    val inShared = shared?.second?.run { totalSpace / 10 * 8 - (totalSpace - usableSpace) }?.coerceAtLeast(0) ?: 0
    return HostNow(Demand(total, store.totalSpace shr 20), free, minOf(store.usableSpace, store.totalSpace) shr 20, shared?.first, inShared shr 20)
}

/** The least memory.max of the control group of this process and of those above it in MiB, null without one. */
private fun memoryLimit(): Long? {
    val root = Path.of("/sys/fs/cgroup")
    val own = runCatching { Files.readAllLines(Path.of("/proc/self/cgroup")) }.getOrNull()?.firstOrNull { it.startsWith("0::/") }?.removePrefix("0::/") ?: return null
    return generateSequence(root.resolve(own).normalize()) { it.parent }.takeWhile { it.startsWith(root) }
        .mapNotNull { group -> runCatching { Files.readString(group.resolve("memory.max")).trim().toLong() shr 20 }.getOrNull() }.minOrNull()
}

/**
 * Whether this host can take one more image now, or the trees of a whole plan. GitHub gives a job to any free runner of the pool, so the slots are its part. It
 * does not know the disk, the memory or a second runner on the same host. That is asked here, by the rule of [PoolPlanner], before
 * anything large is written. A place is held by a small file with its [Demand] until the job gives it back or its time is over. The space of a running
 * image counts in full although a part of it is written already: that errs on the safe side.
 */
internal class HostRoom(private val pool: PoolPlanner, private val state: HostState, private val runner: Runner) {
    fun take(holder: String, model: String, now: Instant, host: HostNow, demand: Demand = IMAGE_DEMAND): Reason? = state.locked("room") { place ->
        val held = leases(place, now).filterKeys { it != holder }.values
        val seen = runner.copy(total = host.total, freeMemoryMib = (host.memoryMib - held.sumOf { it.memoryMib }).coerceIn(0, host.total.memoryMib),
            freeDiskMib = (host.diskMib - held.sumOf { it.diskMib }).coerceIn(0, host.total.diskMib), occupiedSlots = minOf(held.size, runner.slots))
        val job = Job("j_0", model, Mode.LOCAL_IMAGE, now, 0, demand, requiresTrustedRunner = true)
        val answer = pool.place(Snapshot(Origin.INTERNAL, now, listOf(job), PoolInventory.validated(listOf(seen))))
        if (answer.assignments.isNotEmpty()) Table(KIND, listOf(listOf("until", "${now.plus(HOLD).epochSecond}"), listOf("memory", "${demand.memoryMib}"), listOf("disk", "${demand.diskMib}"))).write(place.resolve(file(holder)))
        answer.blocked.singleOrNull()?.reason
    }

    fun giveBack(holder: String): Boolean = state.locked("room") { place -> Files.deleteIfExists(place.resolve(file(holder))) }

    private fun file(holder: String) = "$holder.tsv".also { need(it.matches(Regex("[a-z0-9.-]{1,80}")), "not a name of a job") }
    private fun leases(place: Path, now: Instant): Map<String, Demand> = Files.list(place).use { it.toList() }.filter { "${it.fileName}".endsWith(".tsv") && !"${it.fileName}".startsWith(".") }
        .associate { "${it.fileName}".removeSuffix(".tsv") to Table.read(KIND, it) }
        .filterValues { it.one("until").toLong() > now.epochSecond }.mapValues { (_, held) -> Demand(held.one("memory").toLong(), held.one("disk").toLong()) }

    companion object {
        private const val KIND = "hostroom-v2"
        /** Longer than the time limit of every job in image.yml that takes room. A host that went down gives its place back this way. */
        val HOLD: Duration = Duration.ofMinutes(100)
    }
}
