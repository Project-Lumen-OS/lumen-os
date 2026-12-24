// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import org.lumen.imageplan.*
import org.lumen.tracks.gateproof.GateReceipt
import org.lumen.tracks.live.*
import org.lumen.tracks.releasepick.PublicationState
import java.nio.file.*
import java.util.concurrent.TimeUnit

private fun List<Observation>.pass(n: Int = 1) = also { rows ->
    check(rows.size == n && rows.all { it.status == "PASS" && !it.announce && it.serials.size == 3 && it.versions.keys == clients.keys })
}
private fun List<Observation>.blocked(reason: String = "") {
    check(single().let { it.status == "BLOCKED" && it.reason.startsWith(reason) && !it.announce })
}
private fun Source.snap(): Map<String,Pair<Long,String>> = listOf("source","objects","index","journal","events").flatMap { d ->
    Files.walk(lab.root.resolve(d)).use { entries -> entries.filter { Files.isRegularFile(it) }.map {
        it.toString() to (Files.getLastModifiedTime(it).toMillis() to digest(Files.readAllBytes(it))) }.toList() }
}.toMap()
private fun Path.fresh(planner: Planner): Source {
    val lab = Lab(Files.createTempDirectory(this,"lumen-test-"),true)
    lab.exclusive { Index(lab).init() }
    return Source(lab,planner)
}
/** Do all of them wait for this lock file? The kernel says so, not a delay. */
private fun List<Process>.waitFor(lock: Path): Boolean {
    val file = Files.getAttribute(lock,"unix:ino").toString()
    val waiting = Files.readAllLines(Path.of("/proc/locks")).map { it.trim().split(Regex("\\s+")) }
        .filter { it[1] == "->" && it[6].substringAfterLast(":") == file }.map { it[5].toLong() }
    return all { it.pid() in waiting }
}
/** Two real publish processes of one new tag and a recover, started while this process has the lock and a state is half written. */
private fun Path.sharedLock(planner: Planner, commit: String) {
    val api = fresh(planner)
    val root = api.lab.root
    val tag = "h0063-beta26"
    api.publish("h0063","v1.3.38",25,commit).pass()
    check(api.publish("g0063","v1.6.52",1,commit,state=PublicationState.DRAFT).isEmpty())
    val draft = api.tags().first()
    check(draft == "g0063-beta1") // recover comes to it first
    fun journals() = Files.list(root.resolve("journal")).use { paths -> paths.map { it.fileName.toString() }.sorted().toList() }
    val known = journals()
    fun start(vararg args: String) = child("org.lumen.ci.WorkerKt",args[0],root.toString(),*args.drop(1).toTypedArray())
    val workers = mutableListOf<Process>()
    try {
        api.lab.exclusive {
            val half = api.source.resolve(draft).resolve("state.sig")
            val aside = root.resolve("state.aside")
            Files.move(half,aside)
            val before = api.snap()
            repeat(2) { workers += start("publish",tag,"v1.3.38",commit) }
            workers += start("recover","","","")
            val deadline = System.nanoTime()+TimeUnit.SECONDS.toNanos(20)
            while (!workers.waitFor(root.resolve("writer.lock"))) {
                check(workers.all { it.isAlive } && System.nanoTime() < deadline) { "a worker does not wait for the lock of the lab" }
                Thread.sleep(25)
            }
            check(api.snap() == before && journals() == known) { "changed without the lock of the lab" }
            Files.move(aside,half)
        }
        workers.forEach { it.expect(0) }
    } finally { workers.forEach { it.destroyForcibly() } }
    check(journals() == (known + tag).sorted()) { "journals ${journals()}" }
    check(api.verify(tag).state == PublicationState.PUBLISHED && api.liveCatalogSync(tag).pass().single().changed == 0)
}
private val groups = listOf("split-write", "excluded-states", "notification-order", "shared-and-live-only", "shared-lock", "two-writers", "damaged-and-delayed")

fun main(args: Array<String>) {
    val done = scratch(tmpRoot()) { it.exercise(args.single()) }
    check(done == groups) { "groups of ciLiveTests: $done" }
    GateReceipt.asked()?.write(groups, done)
}
private fun Path.exercise(commit: String): List<String> {
    val done = mutableListOf<String>()
    val planner = Planner.load(registryFile)
    val api = fresh(planner)
    val index = Index(api.lab)
    val tit = "h0063-beta26"
    val old = "h0063-beta25"
    api.publish("h0063","v1.3.38",25,commit).pass()
    val cached = index.read()
    val before = cached.version
    val split = api.publish("h0063","v1.3.38",26,commit,fault="split")
    split.blocked("PAIR_PENDING")
    check(index.read().version == before)
    val sourceBefore = api.snap().filterKeys { "/source/" in it || "/journal/" in it }
    val restored = Source(Lab(api.lab.root),planner).liveCatalogSync(tit).pass().single()
    check(restored.changed == 3 && restored.versions.values.all { it == "26" } && restored.serials.values.all { it == 2L })
    check(sourceBefore.all { (k,v) -> api.snap()[k] == v })
    val snapshot = api.snap()
    check(api.liveCatalogSync(old).pass().single().selected == tit)
    check(api.publish("h0063","v1.3.38",26,commit).pass().single().changed == 0)
    check(runCatching { api.publish("h0063","v1.3.44",26,commit) }.isFailure)
    check(api.snap() == snapshot)
    println("CASE split-restore repeat delayed conflict no-requeue OK")
    done += "split-write"
    for ((i,state) in listOf(PublicationState.HOLD, PublicationState.DRAFT, PublicationState.STAGED, PublicationState.REVOKED).withIndex()) {
        check(api.publish("h0063","v1.3.38",27+i,commit,state=state).isEmpty())
        api.liveCatalogSync("h0063-beta${27+i}").blocked()
    }
    check(api.liveCatalogSync(old).pass().single().selected == tit)
    val nonEligible = api.snap()
    for ((id,stock) in listOf("g0153" to "v6.9.26", "g0058" to "v1.7.116", "kd11cn" to "1.1.52.6",
            "g0092" to "v1.0.0", "g0171" to "v1.2.11", "g0082" to "v6.15.19", "g0070" to "v1.6.4")) {
        check(runCatching { api.publish(id,stock,1,commit) }.isFailure)
    }
    check(nonEligible == api.snap())
    println("CASE excluded draft staged hold revoked dry wrong-stock live-only-ota no-effects OK")
    done += "excluded-states"
    api.publish("g0171","v1.2.11",1,commit,ota=false).pass()
    check(!Files.exists(api.source.resolve("g0171-beta1/ota.json")))
    val group = api.publish("g0130","v6.17.12",1,commit).pass(3)
    check(group.map { it.sha256 }.distinct().size == 1 && group.map { it.model }.toSet()==setOf("g0130","g0148","g0118"))
    // Re-read the same index with the genuinely stale H0063 snapshot after unrelated writes.
    val hslot = BetaTarget("h0063", "v1.3.38")
    val staleBase = index.read().documents.keys.associateWith { name -> before.getValue(name).jsonSha256 }
    check(!staleBase.isEmpty())
    val t10 = api.publish("g0070","v1.6.3",1,commit).pass().single()
    check(t10.changed == 3 && api.liveCatalogSync(t10.tag).pass().single().changed == 0)
    val current = index.read()
    for ((name,doc) in current.documents) {
        check(doc.slots.getValue(hslot).imageId == restored.sha256 && doc.slots.getValue(hslot).number == 26)
        check(doc.slots.getValue(BetaTarget("g0070","v1.6.3")).imageId == t10.sha256)
        check(doc.slots.getValue(BetaTarget("g0171","v1.2.11")).number == 1)
        check(group.all { doc.slots.getValue(BetaTarget(it.model,"v6.17.12")).imageId == it.sha256 })
        check(doc.slots.size == 6 && current.version.getValue(name).jsonSha256 != staleBase.getValue(name))
    }
    val oldHead = index.read(cached.id())
    val still = api.snap()
    check(api.observe(tit,api.verify(tit),hslot,oldHead,current,System.nanoTime(),1,0,"none").let {
        it.status == "PASS" && it.versions.values.all { v -> v == "26" } })
    check(api.liveCatalogSync(old).pass().single().changed == 0 && api.snap() == still)
    val other = fresh(planner)
    other.publish("h0063","v1.3.38",25,commit).pass()
    check(other.publish("h0063","v1.3.38",26,commit,missed=true).isEmpty())
    val firstNotice = other.liveCatalogSync(old).pass().single()
    check(firstNotice.selected == tit && firstNotice.versions.values.all { it == "26" })
    val afterNotice = other.snap()
    check(other.liveCatalogSync(tit).pass().single().changed == 0 && other.snap() == afterNotice)
    println("CASE both notification orders old-cache x T10 x shared x Live-only OK")
    println("CASE live-only shared-image OK")
    done += listOf("notification-order", "shared-and-live-only")
    sharedLock(planner,commit)
    println("CASE two publishes and a recover wait for the lock of the lab OK")
    done += "shared-lock"
    val race = fresh(planner)
    val root = race.lab.root
    root.sub("barrier")
    fun concurrent(tag: String, stock: String) = child("org.lumen.ci.WorkerKt", "barrier",root.toString(),tag,stock,commit)
    val x50 = concurrent("g0111-beta35","v1.3.38")
    val rs20 = concurrent("g0087-beta16","v1.6.55")
    x50.expect(0); rs20.expect(0)
    val parallel = Files.list(root.resolve("reports")).use { stream -> stream.map { json.fromJson(it.bytes().decodeToString(),Observation::class.java) }.toList() }
    check(parallel.map { it.attempts }.sorted() == listOf(1,2))
    check(Index(race.lab).read().documents.values.all { it.serial == 2L && it.slots.size == 2 })
    check(race.publish("g0070","v1.6.3",1,commit,missed=true).isEmpty())
    check(race.recover().pass(3).single { it.model == "g0070" }.changed == 3)
    println("CASE two-jvms X50 RS20 rebase T10 first-entry missed-event OK")
    done += "two-writers"
    val broken = fresh(planner)
    broken.publish("h0063","v1.3.38",25,commit).pass()
    val stale = broken.publish("h0063","v1.3.38",26,commit,fault="stale")
    stale.blocked("STALE_OR_WRONG_CLIENT_RESULT")
    check(stale.single().versions.values.all { it=="25" })
    broken.publish("g0070","v1.6.3",1,commit,fault="cdn").blocked("CDN_UNAVAILABLE")
    broken.publish("g0087","v1.6.55",1,commit).pass()
    broken.liveCatalogSync(tit).pass()
    broken.liveCatalogSync("g0070-beta1").pass()
    val corrupt = broken.source.resolve(tit)
    val image = "$tit.erofs"
    for (n in listOf("release.json.sig","ota.json.sig",image+".sig",image,"confirmed.sig")) {
        val file = corrupt.resolve(n);val saved = file.bytes()
        if (n == image) file.persist(broken.source.resolve("$old/$old.erofs").bytes(),true)
        else Files.delete(file)
        broken.liveCatalogSync(tit).blocked()
        file.persist(saved, replace = n == image)
    }
    val head = Index(broken.lab).read()
    val file = Index(broken.lab).dir.resolve(head.id()).resolve("catalog-v2.json.sig")
    val sig = file.bytes()
    file.persist(ByteArray(sig.size),true);broken.liveCatalogSync(tit).blocked();file.persist(sig,true)
    broken.liveCatalogSync(tit).pass()
    check(runCatching { broken.publish("g0111","v1.3.38",1,commit,fault="transfer") }.isFailure)
    broken.publish("g0111","v1.3.38",1,commit).pass()
    broken.publish("g0063","v1.6.52",1,commit,fault="vendor").blocked()
    broken.publish("g0067","v1.6.52",1,commit,fault="loader").blocked()
    println("CASE stale CDN independent foreign-image signatures transfer vendor loader OK")
    done += "damaged-and-delayed"
    println("CI40 LIVE CHAIN PASS local-fixtures-only")
    return done
}
