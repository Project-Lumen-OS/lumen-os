// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.resume

import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.HexFormat
import java.util.UUID

class JournalException(val code: Code) : IOException(code.name) {
    enum class Code {
        IO_OR_CORRUPT, BUSY, WRONG_RUN, CLOCK_REGRESSED, LEASE_ACTIVE, LEASE_LOST, WRONG_STEP,
        RECONCILIATION_REQUIRED, WRONG_DIGEST, WRONG_LINEAGE, COPY_FAILED,
    }
}

/** An offline, dry-run journal in one private, durable directory on a local Linux filesystem. */
class ResumeJournal(root: Path, private val key: RunKey, private val clock: Clock = Clock.systemUTC()) {
    private val dir = root.toAbsolutePath().normalize()
    private val journal = dir.resolve("journal.json")
    private val lock = dir.resolve("journal.lock")

    companion object {
        // On POSIX, closing a second descriptor for an inode can drop this JVM's file lock.
        // Reserve the canonical lock path before opening any descriptor; different journals stay independent.
        private val openLocks = mutableSetOf<Path>()

        /**
         * Explicit first use. Never recreates a missing journal in an existing directory. The directory gets its name together
         * with the first state. A process that is lost before leaves a draft beside it that nobody reads, and nothing has been
         * done yet, so the next one starts anew instead of finding a journal without a state for ever. A call that is refused
         * takes its own draft away and touches nothing else.
         */
        fun initialize(root: Path, key: RunKey, clock: Clock = Clock.systemUTC()): ResumeJournal {
            val result = ResumeJournal(root, key, clock)
            result.disk {
                val parent = requireNotNull(result.dir.parent)
                if (parent.toRealPath() != parent || Files.exists(result.dir, NOFOLLOW_LINKS)) fail(JournalException.Code.IO_OR_CORRUPT)
                val draft = ResumeJournal(Files.createTempDirectory(parent, ".${result.dir.fileName}-",
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))), key, clock)
                var named = false
                try {
                    Files.createFile(draft.lock, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
                    draft.withLock { draft.store(JournalState(key, clock.instant())) }
                    // Of two first uses at a time one gets the name: a directory with a journal in it is never replaced. An empty
                    // one would be, so look again. Between this look and the move only the lock of the caller keeps others out.
                    if (Files.exists(result.dir, NOFOLLOW_LINKS)) fail(JournalException.Code.IO_OR_CORRUPT)
                    Files.move(draft.dir, result.dir, ATOMIC_MOVE)
                    named = true
                } finally {
                    if (!named) draft.discardDraft()
                }
                syncDirectory(parent)
            }
            return result
        }

        private fun fail(code: JournalException.Code): Nothing = throw JournalException(code)
        private fun token() = UUID.randomUUID().toString().replace("-", "")
        private fun syncDirectory(path: Path) = FileChannel.open(path, READ, NOFOLLOW_LINKS).use { it.force(true) }
        private fun ByteArray.hex() = HexFormat.of().formatHex(this)
        private fun FileChannel.writeAll(bytes: ByteArray, size: Int) {
            val buffer = ByteBuffer.wrap(bytes, 0, size)
            while (buffer.hasRemaining()) write(buffer)
        }
    }

    /** Missing, malformed, mismatched and unavailable stores never offer a replay. */
    fun inspect(): ResumePlan = try {
        withState { it.plan(now(it), ::verify) }
    } catch (e: JournalException) {
        ResumePlan(Status.BLOCKED, Next.STOP,
            when (e.code) {
                JournalException.Code.WRONG_RUN -> Reason.IDENTITY_MISMATCH
                JournalException.Code.BUSY -> Reason.JOURNAL_BUSY
                JournalException.Code.CLOCK_REGRESSED -> Reason.CLOCK_REGRESSED
                else -> Reason.JOURNAL_UNAVAILABLE
            },
            lastConfirmedStep = null, slotActive = false)
    }

    fun claim(worker: String, ttl: Duration): Lease = withState { s ->
        require(ttl > Duration.ZERO && ttl <= Duration.ofHours(24))
        requireNoPending(s)
        if (s.lease?.expiresAt?.isAfter(now(s)) == true) fail(JournalException.Code.LEASE_ACTIVE)
        val plan = s.plan(now(s), ::verify)
        val now = now(s)
        if (plan.next == Next.STOP || plan.next == Next.COMPLETE) fail(JournalException.Code.WRONG_STEP)
        Lease(worker, token(), now.plus(ttl)).also { store(s.copy(lease = it, updatedAt = now)) }
    }

    fun release(lease: Lease) = withState { s ->
        // Releasing a slot never clears a pending external-action simulation.
        store(s.copy(lease = null, updatedAt = live(s, lease)))
    }

    /** The caller owns [source]. Unverified bytes go only to a private, unreferenced temp file. */
    fun copyArtifact(lease: Lease, input: ArtifactInput, source: InputStream) {
        val kind = input.kind
        val step = if (kind == ArtifactKind.APK) Next.COPY_APK else Next.COPY_IMAGE
        fun checkCopy(s: JournalState) {
            requireNoPending(s)
            val plan = s.plan(live(s, lease), ::verify)
            if (plan.next != step) fail(JournalException.Code.WRONG_STEP)
            if (kind == ArtifactKind.IMAGE && s.apk?.sha != input.inputApkSha256) fail(JournalException.Code.WRONG_LINEAGE)
            if (plan.requiredSha256 != null && plan.requiredSha256 != input.sha256) fail(JournalException.Code.WRONG_DIGEST)
            live(s, lease)
        }
        withState { checkCopy(it) }
        val tmp = disk { Files.createTempFile(dir, ".copy-", ".tmp") }
        try {
            val actualSha = try {
                writeCopy(tmp, source)
            } catch (_: IOException) {
                copyFailure(lease, step)
                fail(JournalException.Code.COPY_FAILED)
            }
            if (actualSha != input.sha256) {
                copyFailure(lease, step)
                fail(JournalException.Code.WRONG_DIGEST)
            }
            withState { s ->
                checkCopy(s)
                val artifact = Artifact(kind, token(), actualSha, input.inputApkSha256)
                val now = live(s, lease)
                val updated = when (kind) {
                    ArtifactKind.APK -> s.copy(apk = artifact, image = s.image?.takeIf { it.apkSha == artifact.sha })
                    ArtifactKind.IMAGE -> s.copy(image = artifact)
                }
                val dst = dir.resolve(artifact.filename)
                if (Files.exists(dst, NOFOLLOW_LINKS)) fail(JournalException.Code.IO_OR_CORRUPT)
                Files.move(tmp, dst, ATOMIC_MOVE)
                syncDirectory(dir)
                store(updated.copy(updatedAt = now, status = if (s.publish?.confirmed == true) Status.PASS else Status.SKIPPED))
            }
        } finally {
            // Do not turn a committed state into a reported failure because temp cleanup failed.
            discardTemp(tmp)
        }
    }

    /** Persist PENDING before returning a mock reservation. There is deliberately no side-effect callback. */
    fun reserveSimulation(lease: Lease, kind: Simulation): LocalReservation = withState { s ->
        requireNoPending(s)
        if (s.plan(live(s, lease), ::verify).next != kind.next) fail(JournalException.Code.WRONG_STEP)
        val now = live(s, lease)
        val reservation = LocalReservation(kind, token(), requireNotNull(s.image).sha)
        store(s.withReceipt(Receipt(reservation, confirmed = false), now))
        reservation
    }

    /** Confirm a simulation only with the live lease and that exact pending reservation. */
    fun confirmSimulation(lease: Lease, reservation: LocalReservation) = withState { s ->
        live(s, lease)
        val pending = s.receipt(reservation.kind)
        if (pending == null || pending.confirmed || pending.reservation != reservation) fail(JournalException.Code.WRONG_STEP)
        if (s.apk?.let(::verify) != true || s.image?.let(::verify) != true) fail(JournalException.Code.WRONG_DIGEST)
        val now = live(s, lease)
        store(s.withReceipt(pending.copy(confirmed = true), now))
    }

    private fun now(s: JournalState): Instant = clock.instant().also {
        if (it.isBefore(s.updatedAt)) fail(JournalException.Code.CLOCK_REGRESSED)
    }

    private fun live(s: JournalState, lease: Lease): Instant = now(s).also {
        if (s.lease != lease || !lease.expiresAt.isAfter(it)) fail(JournalException.Code.LEASE_LOST)
    }

    private fun requireNoPending(s: JournalState) {
        if (s.hasPending) fail(JournalException.Code.RECONCILIATION_REQUIRED)
    }

    private fun copyFailure(lease: Lease, step: Next) = withState { s ->
        // An older producer cannot replace the state written by its successor.
        val at = now(s)
        if (s.lease == lease && lease.expiresAt.isAfter(at) && s.plan(at, ::verify).next == step) {
            store(s.copy(status = Status.FAIL, updatedAt = live(s, lease)))
        }
    }

    private fun writeCopy(file: Path, source: InputStream): String = FileChannel.open(file, WRITE, NOFOLLOW_LINKS).use { ch ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var nonempty = false
        while (true) {
            val count = source.read(buffer)
            if (count < 0) break
            if (count == 0) throw IOException("non-progressing copy")
            nonempty = true
            digest.update(buffer, 0, count)
            ch.writeAll(buffer, count)
        }
        if (!nonempty) throw IOException("empty artifact")
        ch.force(true)
        digest.digest().hex()
    }

    private fun verify(artifact: Artifact): Boolean {
        val file = dir.resolve(artifact.filename)
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) return false
        return try {
            Files.newInputStream(file, READ, NOFOLLOW_LINKS).use { stream ->
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(64 * 1024)
                var nonempty = false
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    nonempty = true
                    digest.update(buffer, 0, count)
                }
                nonempty && digest.digest().hex() == artifact.sha
            }
        } catch (_: IOException) {
            false
        }
    }

    private fun <T> withState(action: (JournalState) -> T): T = withLock {
        if (!Files.isRegularFile(journal, NOFOLLOW_LINKS)) fail(JournalException.Code.IO_OR_CORRUPT)
        val bytes = Files.newInputStream(journal, READ, NOFOLLOW_LINKS).use { it.readNBytes(JournalCodec.MAX_BYTES + 1) }
        if (bytes.size > JournalCodec.MAX_BYTES) fail(JournalException.Code.IO_OR_CORRUPT)
        val state = try {
            JournalCodec.decode(bytes.toString(Charsets.UTF_8))
        } catch (_: RuntimeException) {
            fail(JournalException.Code.IO_OR_CORRUPT)
        }
        if (state.key != key) fail(JournalException.Code.WRONG_RUN)
        action(state)
    }

    private fun <T> withLock(action: () -> T): T = disk {
        if (dir.toRealPath() != dir || !Files.isRegularFile(lock, NOFOLLOW_LINKS)) fail(JournalException.Code.IO_OR_CORRUPT)
        if (!synchronized(openLocks) { openLocks.add(lock) }) fail(JournalException.Code.BUSY)
        try {
            FileChannel.open(lock, WRITE, NOFOLLOW_LINKS).use { ch ->
                val held = try { ch.tryLock() } catch (_: OverlappingFileLockException) { null }
                if (held == null) fail(JournalException.Code.BUSY)
                held.use { action() }
            }
        } finally {
            synchronized(openLocks) { openLocks.remove(lock) }
        }
    }

    private fun store(state: JournalState) {
        val tmp = Files.createTempFile(dir, ".journal-", ".tmp")
        try {
            val bytes = JournalCodec.encode(state).toByteArray(Charsets.UTF_8)
            check(bytes.size <= JournalCodec.MAX_BYTES)
            FileChannel.open(tmp, WRITE, NOFOLLOW_LINKS).use { ch ->
                ch.writeAll(bytes, bytes.size)
                ch.force(true)
            }
            Files.move(tmp, journal, ATOMIC_MOVE, REPLACE_EXISTING)
            syncDirectory(dir)
        } finally {
            discardTemp(tmp)
        }
    }

    /** Only for the draft that this very call has made. Its two files go by name, and a directory with anything else in it stays. */
    private fun discardDraft() {
        try { for (own in listOf(journal, lock, dir)) Files.deleteIfExists(own) } catch (_: IOException) { /* nobody reads a draft */ }
    }

    private fun discardTemp(tmp: Path) {
        try { Files.deleteIfExists(tmp) } catch (_: IOException) { /* unreferenced by the journal */ }
    }

    private fun <T> disk(action: () -> T): T = try {
        action()
    } catch (e: JournalException) {
        throw e
    } catch (_: IOException) {
        fail(JournalException.Code.IO_OR_CORRUPT)
    }
}
