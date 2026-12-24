// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.firstrun

import java.lang.invoke.MethodHandles
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.HexFormat
import java.util.concurrent.TimeUnit
import org.lumen.tracks.resume.ArtifactInput
import org.lumen.tracks.resume.ArtifactKind
import org.lumen.tracks.resume.Checkpoint
import org.lumen.tracks.resume.JournalException
import org.lumen.tracks.resume.Next
import org.lumen.tracks.resume.Reason
import org.lumen.tracks.resume.ResumeJournal
import org.lumen.tracks.resume.ResumePlan
import org.lumen.tracks.resume.RunKey
import org.lumen.tracks.resume.Status

// Two JVMs make the first initialize of one new journal at the same moment. One of them has to win, and what it has
// confirmed has to survive whatever the other one does next. Only the public API and the two file names of a journal are
// used, so the same check runs on any implementation. Neutral data in the directory of the caller, nothing else.

private const val ROUNDS = 100
private const val WON = "WON"
private val REFUSED = JournalException.Code.IO_OR_CORRUPT.name
private val key = RunKey("1".repeat(40), "2".repeat(64), "fixture", "stock", "offline", "demo-first")
private val apk = "synthetic APK checkpoint".encodeToByteArray()
private val fresh = ResumePlan(Status.SKIPPED, Next.COPY_APK, Reason.READY, Checkpoint.NONE, slotActive = false)
private val confirmed = ResumePlan(Status.SKIPPED, Next.COPY_IMAGE, Reason.READY, Checkpoint.APK, slotActive = false)

// Each JVM has a time of its own. It tells whose journal it is when both have the same key.
private val times = Instant.parse("2030-01-02T03:04:05Z").let { listOf(it, it.plusSeconds(1)) }

private enum class Case(val id: String, val winners: Int = 1, second: RunKey = key) {
    SAME_KEY("same-key"), // one run started twice
    OTHER_KEY("other-key", second = key.copy(commitSha = "3".repeat(40))), // another commit for the same place
    EARLY_OPEN("early-open"), // the refused JVM opens the journal at once and does not wait until the winner has returned
    EMPTY_DIR("empty-dir", winners = 0); // the place is taken by an empty directory that is not ours

    val keys = listOf(key, second)
}

/** The steps of one round. Both JVMs take all of them in this order. */
private enum class Step { START, CLOCK, RETURNED, OPENED, REOPENED, CONFIRMED, FINISHED }

/** How far each JVM is, in a file that both have mapped: they leave a step within microseconds, not within a poll of the disk. */
private class Pace(file: Path, private val me: Int) {
    private val shared: ByteBuffer =
        FileChannel.open(file, READ, WRITE).use { it.map(FileChannel.MapMode.READ_WRITE, 0, SIZE) }.order(ByteOrder.nativeOrder())
    private fun read(worker: Int, field: Int) = ints.getVolatile(shared, worker * 128 + field) as Int
    private fun write(field: Int, value: Int) { ints.setVolatile(shared, me * 128 + field, value) }

    fun other(): Int = read(1 - me, 0)
    fun reach(step: Int) = write(0, step)
    fun meet(step: Int) {
        reach(step)
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (other() < step) { check(System.nanoTime() < deadline) { "the other JVM is gone" }; Thread.onSpinWait() }
    }

    /** Both came back from initialize: is there exactly one winner? */
    fun soleWinner(won: Boolean, step: Int): Boolean {
        write(4, if (won) 1 else 0)
        meet(step)
        return read(1 - me, 4) == if (won) 0 else 1
    }

    companion object {
        const val SIZE = 256L
        private val ints = MethodHandles.byteBufferViewVarHandle(IntArray::class.java, ByteOrder.nativeOrder())
    }
}

/** A fixed time. The first question for it comes from the middle of initialize and may [hold] the caller there. */
private class HeldClock(private val time: Instant, private var hold: (() -> Unit)?) : Clock() {
    val held get() = hold == null
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = fixed(time, zone)
    override fun instant(): Instant {
        hold?.also { hold = null }?.invoke()
        return time
    }
}

private fun refusal(action: () -> Unit): JournalException.Code? = try { action(); null } catch (e: JournalException) { e.code }
private fun open(path: Path, key: RunKey, time: Instant) = ResumeJournal(path, key, Clock.fixed(time, ZoneOffset.UTC)).inspect()

/** All that a second start could change: the directory itself, the names in it, and the inode and bytes behind each name. */
private fun snapshot(path: Path): List<String> = Files.walk(path).use { files ->
    files.sorted().map { file ->
        val bytes = if (Files.isRegularFile(file, NOFOLLOW_LINKS)) Files.readAllBytes(file) else ByteArray(0)
        "${path.relativize(file)} ${Files.readAttributes(file, "unix:ino,mode,ctime", NOFOLLOW_LINKS).toSortedMap()} " +
            HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
    }.toList()
}

/** The journal has the key and the time of the [winner], and no other key opens it. */
private fun readBack(case: Case, path: Path, winner: Int, expected: ResumePlan) {
    val (key, time) = case.keys[winner] to times[winner]
    check(open(path, key, time) == expected) { "expected $expected, got ${open(path, key, time)}" }
    check(open(path, key, time.minusNanos(1)).reason == Reason.CLOCK_REGRESSED) { "not the time of the winner" }
    for (other in case.keys.filter { it != key }) {
        check(open(path, other, time).run { reason == Reason.IDENTITY_MISMATCH && next == Next.STOP }) { "opened with another key" }
    }
}

/** The JVM that lost starts once more. */
private fun startAgain(case: Case, path: Path, me: Int, expected: ResumePlan) {
    val before = snapshot(path)
    readBack(case, path, 1 - me, expected)
    val code = refusal { ResumeJournal.initialize(path, case.keys[me], Clock.fixed(times.max(), ZoneOffset.UTC)) }
    check(code?.name == REFUSED) { "a journal in use was initialized again: $code" }
    check(snapshot(path) == before) { "a second start changed the journal:\n$before\n${snapshot(path)}" }
}

private fun confirmApk(journal: ResumeJournal) {
    check(journal.inspect() == fresh) { "the winner cannot use its journal: ${journal.inspect()}" }
    val lease = journal.claim("winner", Duration.ofSeconds(5))
    val sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(apk))
    apk.inputStream().use { journal.copyArtifact(lease, ArtifactInput(ArtifactKind.APK, sha), it) }
    journal.release(lease)
}

/** One of the two JVMs. It leaves one line per round: that it won, or why it was refused. */
private fun compete(case: Case, root: Path, me: Int) {
    val pace = Pace(root.resolve("pace"), me)
    val lines = (0 until ROUNDS).map { round ->
        fun at(step: Step) = round * Step.entries.size + step.ordinal + 1
        val path = root.resolve("$round/journal")
        // Every other round certainly overlaps: whoever comes to its clock in the middle of initialize stays there until the
        // other one is there too or was refused. The rounds between them run freely, and early-open needs all of them free.
        val clock = HeldClock(times[me], if (round % 2 == 0 && case != Case.EARLY_OPEN) ({ pace.meet(at(Step.CLOCK)) }) else null)
        lateinit var journal: ResumeJournal
        pace.meet(at(Step.START))
        val code = refusal { journal = ResumeJournal.initialize(path, case.keys[me], clock) }
        val won = code == null
        val line = code?.name ?: if (clock.held) WON else "WON WITHOUT ASKING FOR THE TIME" // then the overlap is not proven
        pace.reach(at(Step.RETURNED))
        if (case == Case.EARLY_OPEN && !won) do {
            val seen = open(path, case.keys[me], times.max())
            check(seen == fresh || seen.reason in listOf(Reason.JOURNAL_BUSY, Reason.JOURNAL_UNAVAILABLE)) { "$seen" }
        } while (seen != fresh && pace.other() < at(Step.RETURNED))

        if (pace.soleWinner(won, at(Step.OPENED))) {
            if (!won) startAgain(case, path, me, fresh)
            pace.meet(at(Step.REOPENED))
            if (won) confirmApk(journal)
            pace.meet(at(Step.CONFIRMED))
            if (!won) startAgain(case, path, me, confirmed)
            pace.meet(at(Step.FINISHED))
            if (won) check(journal.inspect() == confirmed) { "the winner lost its state: ${journal.inspect()}" }
        }
        line
    }
    Files.write(root.resolve("lines-$me"), lines)
}

private fun race(case: Case, root: Path) {
    Files.write(root.resolve("pace"), ByteArray(Pace.SIZE.toInt()))
    val places = (0 until ROUNDS).map { Files.createDirectory(root.resolve("$it")).resolve("journal") }
    if (case == Case.EMPTY_DIR) places.forEach { Files.createDirectory(it) }
    val occupied = if (case == Case.EMPTY_DIR) places.map(::snapshot) else emptyList()

    val java = Path.of(System.getProperty("java.home"), "bin", "java").toString()
    val workers = (0..1).map { me ->
        val command = listOf(java, "-Xmx64m", "-cp", System.getProperty("java.class.path"), "org.lumen.tracks.firstrun.FirstRunKt", case.id, "$root", "$me")
        ProcessBuilder(command).apply { environment().clear() }.inheritIO().start()
    }
    try {
        for (it in workers) {
            check(it.waitFor(120, TimeUnit.SECONDS)) { "${case.id}: one of the two JVMs did not end" }
            check(it.exitValue() == 0) { "${case.id}: one of the two JVMs failed" }
        }
    } finally { workers.forEach { it.destroyForcibly() } }

    val lines = (0..1).map { Files.readAllLines(root.resolve("lines-$it")) }
    val rounds = (0 until ROUNDS).associateWith { round -> lines.map { it[round] } }
    val wrong = rounds.filterValues { pair -> pair.count { it == WON } != case.winners || pair.count { it == REFUSED } != 2 - case.winners }
    check(wrong.isEmpty()) {
        "${case.id}: ${wrong.size} of $ROUNDS rounds without ${case.winners} winner and $REFUSED for the rest, as in ${wrong.entries.take(3)}"
    }

    // This JVM took no part in the race.
    for ((round, pair) in rounds) {
        val path = places[round]
        check(Files.list(path.parent).use { it.toList() } == listOf(path)) { "${case.id} $round: something was left beside the journal" }
        if (case == Case.EMPTY_DIR) {
            check(snapshot(path) == occupied[round]) { "${case.id} $round: the directory of somebody else was changed" }
            check(open(path, key, times.max()).reason == Reason.JOURNAL_UNAVAILABLE)
        } else {
            readBack(case, path, pair.indexOf(WON), confirmed)
            val names = Files.list(path).use { files -> files.map { it.fileName.toString() }.filter { !it.endsWith(".blob") }.sorted().toList() }
            check(names == listOf("journal.json", "journal.lock")) { "${case.id} $round: $names" }
        }
    }
    println("CASE first-run ${case.id} rounds=$ROUNDS won=${lines.map { all -> all.count { it == WON } }} OK")
}

/** [root] is an existing private directory without links in its path. */
fun firstRunChecks(root: Path, selection: String = "all") {
    val ids = if (selection == "all") Case.entries.map { it.id } else selection.split(',')
    for (id in ids) race(Case.entries.single { it.id == id }, Files.createDirectory(root.resolve(id)))
}

/** Arguments: a private directory and "all" or a comma-separated list of cases. With a third one this is one of the two JVMs. */
fun main(args: Array<String>) {
    if (args.size == 3) return compete(Case.entries.single { it.id == args[0] }, Path.of(args[1]), args[2].toInt())
    require(args.size == 2) { "directory and selection required" }
    firstRunChecks(Path.of(args[0]).toRealPath(), args[1])
}
