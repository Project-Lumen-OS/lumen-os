// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import org.lumen.tracks.resume.*
import org.lumen.tracks.outcomes.Outcome
import org.lumen.tracks.outcomes.Stage
import org.lumen.tracks.outcomes.Status as Result
import org.lumen.tracks.outcomes.summarizeOutcomes
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.*
import java.time.*
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

private val fixture = RunKey("3".repeat(40), "4".repeat(64), "fixture", "stock", "offline", "demo-retry")
private val at = Instant.parse("2030-01-02T03:04:05Z")
private val ttl = Duration.ofSeconds(5)
private val later = Clock.fixed(at.plus(ttl), ZoneOffset.UTC)
private val apk = "checkpoint package".encodeToByteArray()
private val image = "checkpoint image".encodeToByteArray()
private val input = ArtifactInput(ArtifactKind.IMAGE,digest(image),digest(apk))

// A waiter issues exactly one claim, and the winner leaves its lease in the journal.
fun main(args: Array<String>) {
    val path = Path.of(args.first())
    val worker = args.last()
    require(worker in listOf("B","C"))
    val journal = ResumeJournal(path,fixture,later)
    Files.createFile(path.resolve("ready-$worker"))
    val deadline = System.nanoTime()+TimeUnit.SECONDS.toNanos(10)
    while (!Files.exists(path.resolve("start"))) { check(System.nanoTime()<deadline); Thread.sleep(10) }
    try { journal.claim(worker,ttl) } catch (e: JournalException) {
        check(e.code in listOf(JournalException.Code.BUSY,JournalException.Code.LEASE_ACTIVE))
        exitProcess(29)
    }
}
private fun compete(path: Path) {
    val workers = listOf("B","C").map { child("org.lumen.ci.FencingKt",path.toString(),it) }
    val deadline = System.nanoTime()+TimeUnit.SECONDS.toNanos(10)
    while (listOf("B","C").any { !Files.exists(path.resolve("ready-$it")) }) {
        check(System.nanoTime()<deadline);Thread.sleep(10)
    }
    Files.createFile(path.resolve("start"))
    val results = workers.map { check(it.waitFor(15,TimeUnit.SECONDS)); it.exitValue() }.sorted()
    check(results == listOf(0,29))
}
internal fun fencingChecks(root: Path) {
    val expected = mapOf("late" to JournalException.Code.LEASE_LOST, "bad-hash" to JournalException.Code.WRONG_DIGEST,
        "broken" to JournalException.Code.COPY_FAILED)
    for ((id,code) in expected) {
        val path = root.resolve(id)
        val clock = object : Clock() {
            var time = at
            override fun getZone(): ZoneId = ZoneOffset.UTC
            override fun withZone(zone: ZoneId): Clock = fixed(time,zone)
            override fun instant(): Instant = time
        }
        val a = ResumeJournal.initialize(path,fixture,clock)
        val owner = a.claim("A",ttl)
        a.copyArtifact(owner,ArtifactInput(ArtifactKind.APK,digest(apk)),apk.inputStream())
        val b = ResumeJournal(path,fixture,later)
        fun snapshot() = digest(path.resolve("journal.json").bytes())
        var taken = ""
        val stream = object : ByteArrayInputStream(if (id=="bad-hash") apk else image) {
            override fun read(bytes: ByteArray, off: Int, len: Int): Int {
                if (pos == 0) return super.read(bytes,off,1)
                if (taken.isEmpty()) {
                    check(!b.inspect().slotActive && b.inspect().next == Next.COPY_IMAGE)
                    clock.time = at.plus(ttl)
                    compete(path)
                    check(b.inspect().slotActive)
                    taken = snapshot()
                    if (id=="broken") throw IOException("fixture interruption")
                }
                return super.read(bytes,off,len)
            }
        }
        val failure = runCatching { a.copyArtifact(owner,input,stream) }.exceptionOrNull()
        check(failure is JournalException && failure.code == code && taken == snapshot())
        check(b.inspect().let { it.slotActive && it.next == Next.COPY_IMAGE && it.lastConfirmedStep == Checkpoint.APK })
        check(Files.list(path).use { files -> files.noneMatch { it.fileName.toString().startsWith(".copy-") } })
        val missing = summarizeOutcomes(mapOf("pair" to mapOf("build" to Stage(setOf("attempt-current")))),
            mapOf("pair" to mapOf("attempt-previous" to Outcome(Result.PASS))),emptyMap())
        check(missing.outcome.status == Result.BLOCKED)
        val c = ResumeJournal(path,fixture,Clock.fixed(at.plus(ttl).plus(ttl),ZoneOffset.UTC))
        val successor = c.claim("successor",ttl)
        c.copyArtifact(successor,input,image.inputStream());c.release(successor)
        check(c.inspect().let { !it.slotActive && it.next == Next.SIMULATE_SIGN })
        println("CASE $id $code race=0,29 unchanged=true missing=BLOCKED resumed=IMAGE OK")
    }
}
