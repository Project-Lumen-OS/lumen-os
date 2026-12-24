// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.resume

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.HexFormat
import kotlin.system.exitProcess

private val epoch = Instant.parse("2030-01-02T03:04:05Z")
private val ttl = Duration.ofSeconds(5)
private val key = RunKey("1".repeat(40), "2".repeat(64), "fixture", "stock", "offline", "demo-tag")
private val apk = "synthetic APK checkpoint".toByteArray()
private val image = "synthetic image checkpoint".toByteArray()
private val apkInput = ArtifactInput(ArtifactKind.APK, digest(apk))
private val imageInput = ArtifactInput(ArtifactKind.IMAGE, digest(image), apkInput.sha256)
private const val EFFECT = "publication simulated once\n"

private class ProbeClock(var time: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = Clock.fixed(time, zone)
    override fun instant(): Instant = time
}

private fun digest(bytes: ByteArray) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
private fun expect(code: JournalException.Code, op: () -> Unit) {
    val failure = runCatching(op).exceptionOrNull()
    check(failure is JournalException && failure.code == code) { "Expected $code; got $failure" }
}
private fun snapshot(path: Path) = Files.readString(path.resolve("journal.json"))
private fun state(path: Path) = JournalCodec.decode(snapshot(path))
private fun ResumeJournal.seedArtifacts(lease: Lease) {
    apk.inputStream().use { copyArtifact(lease, apkInput, it) }
    image.inputStream().use { copyArtifact(lease, imageInput, it) }
}
private fun ResumeJournal.advanceToPublish(lease: Lease) {
    confirmSimulation(lease, reserveSimulation(lease, Simulation.SIGN))
    check(inspect().let { it.next == Next.SIMULATE_TAG && it.lastConfirmedStep == Checkpoint.LOCAL_SIGN_CONFIRMED })
    confirmSimulation(lease, reserveSimulation(lease, Simulation.TAG))
    check(inspect().let { it.next == Next.SIMULATE_PUBLISH && it.lastConfirmedStep == Checkpoint.LOCAL_TAG_CONFIRMED })
}

private fun interruptedTransfer(root: Path): Nothing {
    val journal = ResumeJournal.initialize(root, key, ProbeClock(epoch))
    val lease = journal.claim("first-worker", ttl)
    apk.inputStream().use { journal.copyArtifact(lease, apkInput, it) }
    object : InputStream() {
        var first = true
        override fun read(): Int = error("buffered reads only")
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (!first) {
                check(Files.list(root).use { paths -> paths.anyMatch { it.fileName.toString().startsWith(".copy-") && Files.size(it) == 7L } })
                println("interrupted transfer: exactly 7 image bytes staged; APK checkpoint durable")
                exitProcess(42) // The call stack is not unwound; copyArtifact's finally does not run.
            }
            first = false
            image.copyInto(b, off, 0, 7)
            return 7
        }
    }.use { journal.copyArtifact(lease, imageInput, it) }
    error("partial transfer continued")
}

private fun recoverTransfer(root: Path) {
    val clock = ProbeClock(epoch.plusSeconds(4))
    val journal = ResumeJournal(root, key, clock)
    val before = state(root)
    val old = requireNotNull(before.lease)
    val savedApk = requireNotNull(before.apk)
    check(before.image == null && Files.readAllBytes(root.resolve(savedApk.filename)).contentEquals(apk))
    check(journal.inspect().let { it.next == Next.COPY_IMAGE && it.slotActive })
    expect(JournalException.Code.LEASE_ACTIVE) { journal.claim("next-worker", ttl) }
    clock.time = old.expiresAt
    check(journal.inspect().let { it.next == Next.COPY_IMAGE && !it.slotActive })
    val lease = journal.claim("next-worker", ttl)
    check(lease != old)
    val claimed = snapshot(root)
    expect(JournalException.Code.LEASE_LOST) { journal.release(old) }
    expect(JournalException.Code.LEASE_LOST) { image.inputStream().use { journal.copyArtifact(old, imageInput, it) } }
    val noRead = object : InputStream() { override fun read(): Int = error("rejected input consumed") }
    expect(JournalException.Code.WRONG_LINEAGE) {
        journal.copyArtifact(lease, imageInput.copy(inputApkSha256 = "f".repeat(64)), noRead)
    }
    check(snapshot(root) == claimed)
    expect(JournalException.Code.WRONG_DIGEST) {
        image.copyOf(7).inputStream().use { journal.copyArtifact(lease, imageInput, it) }
    }
    check(journal.inspect().let { it.status == Status.FAIL && it.next == Next.COPY_IMAGE })
    image.inputStream().use { journal.copyArtifact(lease, imageInput, it) }
    check(state(root).let { it.apk == savedApk && it.image?.apkSha == savedApk.sha })
    journal.advanceToPublish(lease)
    journal.release(lease)
    println("saved APK reused; stale/early claim, wrong lineage and short EOF denied; image repaired")
}

private fun publishOnce(root: Path) {
    val journal = ResumeJournal(root, key, ProbeClock(epoch.plusSeconds(6)))
    val lease = journal.claim("publisher-fixture", ttl)
    val before = snapshot(root)
    for (kind in listOf(Simulation.SIGN, Simulation.TAG)) {
        expect(JournalException.Code.WRONG_STEP) { journal.reserveSimulation(lease, kind) }
    }
    check(snapshot(root) == before)
    val reservation = journal.reserveSimulation(lease, Simulation.PUBLISH)
    Files.writeString(root.resolve("fixture-effect"), EFFECT, CREATE_NEW, WRITE)
    journal.confirmSimulation(lease, reservation)
    val after = snapshot(root)
    expect(JournalException.Code.WRONG_STEP) { journal.reserveSimulation(lease, Simulation.PUBLISH) }
    expect(JournalException.Code.WRONG_STEP) { journal.confirmSimulation(lease, reservation) }
    check(snapshot(root) == after)
    journal.release(lease)
    println("confirmed SIGN and TAG were not repeated; PUBLISH marker and receipt recorded once")
}

private fun crashPublish(root: Path): Nothing {
    val journal = ResumeJournal.initialize(root, key, ProbeClock(epoch))
    val lease = journal.claim("lost-publisher", ttl)
    journal.seedArtifacts(lease)
    journal.advanceToPublish(lease)
    journal.reserveSimulation(lease, Simulation.PUBLISH)
    Files.writeString(root.resolve("fixture-effect"), EFFECT, CREATE_NEW, WRITE)
    println("PENDING durable; local marker produced; lost acknowledgement before confirm")
    exitProcess(43)
}

private fun assertDuplicateDenied(root: Path, pending: Boolean): Int {
    val before = snapshot(root)
    val journal = ResumeJournal(root, key, ProbeClock(epoch.plusSeconds(12)))
    val plan = journal.inspect()
    check(!plan.slotActive)
    if (pending) {
        check(plan.status == Status.BLOCKED && plan.next == Next.STOP && plan.reason == Reason.PENDING_RECONCILIATION)
        check(plan.lastConfirmedStep == Checkpoint.LOCAL_TAG_CONFIRMED)
        val s = state(root)
        check(s.publish?.confirmed == false)
        val old = requireNotNull(s.lease)
        expect(JournalException.Code.RECONCILIATION_REQUIRED) { journal.claim("duplicate", ttl) }
        expect(JournalException.Code.RECONCILIATION_REQUIRED) { journal.reserveSimulation(old, Simulation.PUBLISH) }
        expect(JournalException.Code.RECONCILIATION_REQUIRED) { apk.inputStream().use { journal.copyArtifact(old, apkInput, it) } }
        expect(JournalException.Code.LEASE_LOST) { journal.confirmSimulation(old, requireNotNull(s.publish).reservation) }
    } else {
        check(plan.next == Next.COMPLETE && plan.lastConfirmedStep == Checkpoint.LOCAL_PUBLISH_CONFIRMED)
        expect(JournalException.Code.WRONG_STEP) { journal.claim("duplicate", ttl) }
    }
    check(snapshot(root) == before)
    check(Files.readString(root.resolve("fixture-effect")) == EFFECT)
    println(if (pending) "retry denied: unresolved outcome; expired slot does not unlock replay" else "retry denied: complete; no new marker or receipt")
    return if (pending) 24 else 25
}

private fun expiryDuringTransfer(root: Path): Int {
    val clock = ProbeClock(epoch)
    val journal = ResumeJournal.initialize(root, key, clock)
    val lease = journal.claim("expiring", ttl)
    val before = snapshot(root)
    val stream = object : InputStream() {
        var first = true
        override fun read(): Int = error("buffered reads only")
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (!first) {
                clock.time = lease.expiresAt
                return -1
            }
            first = false
            apk.copyInto(b, off)
            return apk.size
        }
    }
    expect(JournalException.Code.LEASE_LOST) { stream.use { journal.copyArtifact(lease, apkInput, it) } }
    check(snapshot(root) == before && state(root).apk == null)
    check(Files.list(root).use { paths -> paths.noneMatch { it.fileName.toString().endsWith(".blob") } })
    println("correct bytes staged but final lease check refused promotion")
    return 26
}

private fun recoverExpired(root: Path) {
    val journal = ResumeJournal(root, key, ProbeClock(epoch.plusSeconds(5)))
    val lease = journal.claim("recovery", ttl)
    journal.seedArtifacts(lease)
    check(journal.inspect().next == Next.SIMULATE_SIGN)
    journal.release(lease)
    println("new process acquired expired slot and committed APK and image")
}

private fun clockRollback(root: Path): Int {
    val journal = ResumeJournal(root, key, ProbeClock(epoch))
    val before = snapshot(root)
    check(journal.inspect().let { it.next == Next.STOP && it.reason == Reason.CLOCK_REGRESSED })
    expect(JournalException.Code.CLOCK_REGRESSED) { journal.claim("rollback", ttl) }
    check(snapshot(root) == before)
    println("local clock older than durable transition: stopped without journal writes")
    return 28
}

private fun oldFormatDenied(root: Path): Int {
    val journal = ResumeJournal.initialize(root, key, ProbeClock(epoch))
    val oldFormat = snapshot(root).replace("\"version\": 2", "\"version\": 1")
    check(oldFormat != snapshot(root))
    Files.writeString(root.resolve("journal.json"), oldFormat)
    check(journal.inspect().let { it.next == Next.STOP && it.reason == Reason.JOURNAL_UNAVAILABLE })
    expect(JournalException.Code.IO_OR_CORRUPT) { journal.claim("legacy", ttl) }
    expect(JournalException.Code.IO_OR_CORRUPT) { ResumeJournal.initialize(root, key, ProbeClock(epoch)) }
    check(snapshot(root) == oldFormat)
    println("obsolete format not interpreted as empty; no auto-reset")
    return 27
}

/** Lost where the first state is about to be written: the directory and the lock are there, the journal is not. */
private fun loseFirstUse(root: Path): Nothing {
    ResumeJournal.initialize(root, key, object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant {
            println("lost during the first use, before any state")
            exitProcess(44)
        }
    })
    error("the first use went on")
}

private fun firstUseAgain(root: Path) {
    val parent = requireNotNull(root.parent)
    fun beside() = Files.list(parent).use { paths -> paths.map { it.fileName.toString() }.sorted().toList() }
    val lost = beside()
    check(lost.size == 1 && lost.single().startsWith(".${root.fileName}-")) { "left behind $lost" }
    val journal = ResumeJournal.initialize(root, key, ProbeClock(epoch))
    check(journal.inspect().let { it.next == Next.COPY_APK && !it.slotActive && it.lastConfirmedStep == Checkpoint.NONE })
    check(beside() == lost + "${root.fileName}")
    val before = snapshot(root)
    val empty = Files.createDirectory(root.resolveSibling("empty"))
    for (taken in listOf(root, empty)) {
        expect(JournalException.Code.IO_OR_CORRUPT) { ResumeJournal.initialize(taken, key, ProbeClock(epoch)) }
    }
    check(snapshot(root) == before && Files.list(empty).use { it.findAny().isEmpty })
    println("started anew after a lost first use; a directory that exists is no first use")

    // Taken after the first look at the place: by another first use, and by an empty directory of somebody else.
    fun contents(path: Path) = Files.list(path).use { files -> files.sorted().map { "$it ${Files.readString(it)}" }.toList() }
    for ((name, take) in listOf<Pair<String, (Path) -> Unit>>(
        "overtaken" to { ResumeJournal.initialize(it, key, ProbeClock(epoch)) }, "occupied" to { Files.createDirectory(it) })) {
        val place = root.resolveSibling(name)
        val names = beside()
        var taken: Pair<Any, List<String>>? = null
        expect(JournalException.Code.IO_OR_CORRUPT) {
            ResumeJournal.initialize(place, key, object : Clock() {
                override fun getZone(): ZoneId = ZoneOffset.UTC
                override fun withZone(zone: ZoneId): Clock = this
                override fun instant(): Instant {
                    take(place)
                    taken = Files.getAttribute(place, "unix:ino") to contents(place)
                    return epoch.plusSeconds(1)
                }
            })
        }
        check(taken == Files.getAttribute(place, "unix:ino") to contents(place)) { "$name: the place of somebody else was changed" }
        check(beside() == (names + name).sorted()) { "$name: left behind ${beside() - names - name}" }
        println("first use refused, $name: the place stays as it was and nothing is left beside it")
    }
}

fun main(args: Array<String>) {
    require(args.size == 2)
    val root = Path.of(args[1]).toAbsolutePath().normalize()
    println("selection=${args[0]} pid=${ProcessHandle.current().pid()}")
    val exit = when (args[0]) {
        "transfer-break" -> interruptedTransfer(root)
        "transfer-recover" -> { recoverTransfer(root); 0 }
        "confirm-once" -> { publishOnce(root); 0 }
        "confirmed-duplicate" -> assertDuplicateDenied(root, pending = false)
        "unknown-crash" -> crashPublish(root)
        "unknown-duplicate" -> assertDuplicateDenied(root, pending = true)
        "expiry-before-promote" -> expiryDuringTransfer(root)
        "expiry-recover" -> { recoverExpired(root); 0 }
        "clock-rollback" -> clockRollback(root)
        "old-format-denied" -> oldFormatDenied(root)
        "first-use-lost" -> loseFirstUse(root)
        "first-use-again" -> { firstUseAgain(root); 0 }
        else -> error("unknown probe selection")
    }
    exitProcess(exit)
}
