// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import java.nio.file.*
import java.util.UUID
import java.util.concurrent.TimeUnit
import org.lumen.tracks.live.*
import org.lumen.tracks.readback.*
import org.lumen.tracks.releasepick.*

// A fresh fixture client uses signed prior bytes, not a reference to the writer object.
private fun cold(old: ByteArray, fresh: ByteArray, name: CatalogName, target: BetaTarget, fault: String): ColdStartObservation {
    val cached = parseDocument(old)
    val fetched = parseDocument(fresh)
    val chosen = if (fault == "stale" || cached.serial > fetched.serial) cached else fetched
    return ColdStartObservation(target,chosen.revision(name),chosen.slots[target],EvidenceVerdict.VERIFIED)
}

internal fun Source.observe(event: String, picked: Verified, target: BetaTarget, base: CatalogHead, head: CatalogHead,
                           start: Long, retry: Int, changed: Int, fault: String): Observation {
    val meta = picked.meta
    val wanted = LiveBeta(meta.number,meta.sha)
    check(fault != "cdn") { "download failed" }
    val index = Index(lab)
    val received = index.read()
    check(received.version == head.version)
    val observed = clients.mapValues { (_,name) ->
        val old = lab.read(name.jsonFile,index.dir.resolve(base.id()).resolve(name.jsonFile))
        val bytes = lab.read(name.jsonFile,index.dir.resolve(head.id()).resolve(name.jsonFile))
        check(bytes.contentEquals(head.documents.getValue(name).fixtureJson()))
        cold(old,bytes,name,target,fault)
    }
    val evidence = received.version.mapValues { PairEvidence(it.value,EvidenceVerdict.VERIFIED) }
    val decision = LocalLiveCatalog(head).assess(ReadinessRequest(head.version,target,wanted,variants,clients),
        ReadinessObservations(evidence,observed))
    check(verify(meta.tag) == picked)
    val decl = planner.registry.plan(meta.model,meta.stock)
    val image = source.resolve(meta.tag).resolve(meta.name).bytes()
    val expected = meta.entry(target.model)
    val actual = ImageIdentity(meta.name,image.size.toLong(),digest(image))
    val sig = SignatureCheck.VERIFIED
    for (doc in received.documents.values) {
        val slot = doc.slots.getValue(target)
        val facts = ReadbackFacts(LiveEntry(target.model,"beta${slot.number}",actual.copy(sha256=slot.imageId)),actual,
            "erofs",StockCompatibility(target.model,target.stock,meta.target(target.model) in picked.eligible),sig,sig,
            if (meta.ota) OtaReadback.Present(sig) else OtaReadback.Absent)
        check(compareLiveReadback(decl,expected,meta.ota,facts).isEmpty())
    }
    val pass = decision == ReadinessDecision.ObservationsMatch
    return Observation(event,target.model,if (pass) "PASS" else "BLOCKED",
        if (pass) "fixture-readback" else (decision as ReadinessDecision.Waiting).reason.name,
        meta.tag,meta.sha,observed.mapValues { it.value.selected?.number?.toString() ?: "absent" },
        head.version.mapKeys { it.key.jsonFile }.mapValues { it.value.serial },
        head.version.mapKeys { it.key.jsonFile }.mapValues { it.value.jsonSha256 },
        TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start), retry, changed)
}

internal fun Source.liveCatalogSync(event: String, fault: String = "none"): List<Observation> {
    require(tagPattern.matches(event))
    val start = System.nanoTime()
    var attempts = 0
    fun waiting(reason: String) = Observation(event,event.substringBefore("-"),"BLOCKED",reason,null,null,
        emptyMap(),emptyMap(),emptyMap(),TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start),attempts,0)
    val result = try {
        val index = Index(lab)
        var observed = index.read()
        if (fault == "barrier") {
            val barrier = lab.root.resolve("barrier")
            barrier.resolve(event).persist(byteArrayOf(1))
            val deadline = System.nanoTime()+TimeUnit.SECONDS.toNanos(8)
            while (Files.list(barrier).use { it.count() } != 2L) { check(System.nanoTime() < deadline); Thread.sleep(25) }
        }
        lab.exclusive {
            attempts++
            val locked = index.read()
            if (observed.version != locked.version) { observed = locked; attempts++; println("PROOF $event base-changed recalculated") }
            val trigger = verify(event)
            check(trigger.state == PublicationState.PUBLISHED)
            val releases = tags().filter { it.startsWith(trigger.meta.model + "-beta") }.mapNotNull { tag ->
                try { verify(tag) } catch (_: Exception) { null }
            }
            trigger.eligible.map { target ->
                val latest = selectLatestBeta(planner.registry,starts,target,releases.map { it.reference() })
                    ?: error("no verified release")
                val pick = releases.single { it.meta.tag == latest.tag }
                val base = observed
                val slot = BetaTarget(target.model,target.stock)
                val (head,changed) = index.update(base,slot,LiveBeta(pick.meta.number,latest.liveImage),fault)
                observed = head
                observe(event,pick,slot,base,head,start,attempts,changed,fault)
            }
        }
    } catch (e: Exception) {
        val reason = when (e.message) {
            "download failed" -> "CDN_UNAVAILABLE"
            "interrupted pair" -> "PAIR_PENDING"
            "rollback or collision" -> "ROLLBACK_OR_COLLISION"
            else -> "VERIFICATION_FAILED_${e.javaClass.simpleName}"
        }
        listOf(waiting(reason))
    }
    for (row in result) {
        val text = json.toJson(row)
        lab.root.sub("reports").resolve("$event-${UUID.randomUUID()}.json").persist(text.encodeToByteArray())
        println("LIVE $text")
    }
    return result
}
