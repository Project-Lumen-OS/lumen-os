// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import org.lumen.imageplan.*
import org.lumen.tracks.resume.*
import org.lumen.tracks.releasepick.*
import org.lumen.tracks.readback.*
import java.nio.file.*
import java.time.Duration
import java.util.UUID

internal val tagPattern = Regex("${ModelId.FORM}-beta[1-9][0-9]{0,6}")
internal data class Meta(val tag: String, val model: String, val stock: String, val number: Int, val members: List<String>,
                         val name: String, val size: Long, val sha: String, val apk: String, val commit: String, val ota: Boolean) {
    fun wire() = json.toJson(this).encodeToByteArray()
    fun key() = RunKey(commit, digest(wire()), model, stock, "local", tag)
    fun target(id: String) = ModelStock(id, stock)
    fun entry(id: String) = LiveEntry(id, "beta$number", ImageIdentity(name, size, sha))
}
internal data class Verified(val meta: Meta, val state: PublicationState, val eligible: List<ModelStock>) {
    fun reference() = BetaRelease(meta.tag, meta.number.toLong(), state, eligible.associateWith { meta.sha })
}
internal class Source(val lab: Lab, val planner: Planner) {
    val source = lab.root.sub("source")
    private val journals = lab.root.sub("journal")
    internal val starts = LiveStarts.load(registryFile,planner.registry)
    private fun allowed(model: String, stock: String, ota: Boolean): List<String> {
        require(model in planner.registry.betaCandidates(Request.LIVE_SYNC, model))
        val d = planner.plan(model,stock).declaration
        require(d.boundary != Boundary.HOLD && (d.boundary != Boundary.LIVE_ONLY || !ota))
        // Every release of the lab goes to Live. One with an update is written for good too.
        fun open(id: String) = starts.open(ModelStock(id,stock)) && (!ota || planner.policy.review(d.profile,id,stock).verdict == Verdict.LIVE)
        require(d.profile.capabilities.fs == "erofs" && open(model))
        return d.profile.members.filter(::open).sorted()
    }
    fun tags(): List<String> = Files.list(source).use { paths -> paths.map { it.fileName.toString() }.sorted().toList() }
    private fun signedState(tag: String): PublicationState {
        val file = source.resolve(tag).resolve("state")
        val state = lab.read("state", file).decodeToString()
        require(state.startsWith("$tag:"))
        val dir = file.parent
        if (Files.exists(dir.resolve("revoked"))) {
            check(lab.read("state", dir.resolve("revoked")).decodeToString() == "$tag:REVOKED")
            return PublicationState.REVOKED
        }
        return PublicationState.valueOf(state.substringAfter(":"))
    }
    fun verify(tag: String): Verified {
        require(tagPattern.matches(tag))
        val dir = source.resolve(tag)
        val body = lab.read("metadata", dir.resolve("release.json"))
        val m = json.fromJson(body.decodeToString(), Meta::class.java)
        require(m.wire().contentEquals(body) && m.tag == tag && tag == "${m.model}-beta${m.number}")
        require(m.name == "$tag.erofs" && m.members == allowed(m.model,m.stock,m.ota) && m.model in m.members)
        val state = signedState(tag)
        if (state != PublicationState.PUBLISHED) return Verified(m,state,emptyList())
        val journal = ResumeJournal(journals.resolve(tag),m.key())
        check(journal.inspect().next == Next.COMPLETE)
        check(lab.read("receipt",dir.resolve("confirmed")).contentEquals(body))
        val image = dir.resolve(m.name)
        val bytes = lab.read("image",image)
        check(bytes.size.toLong() == m.size && digest(bytes) == m.sha)
        val ota = dir.resolve("ota.json")
        if (m.ota) check(lab.read("ota",ota).contentEquals(body))
        else check(!Files.exists(ota) && !Files.exists(dir.resolve("ota.json.sig")))
        scratch(lab.root.sub("attempts")) { temp ->
            val scratch = temp.resolve("out")
            erofs("fsck.erofs", "--extract=$scratch", image.toString())
            check(scratch.resolve("live/loader").bytes().decodeToString() == "fixture-loader-v1")
            val vendor = scratch.resolve("vendor/compatible").bytes().decodeToString()
            check(vendor == "$tag:${m.stock}:${m.members.joinToString(",")}:${m.apk}")
        }
        return Verified(m,state,m.members.map(m::target))
    }
    fun publish(model: String, stock: String, number: Int, commit: String, ota: Boolean = true,
                state: PublicationState = PublicationState.PUBLISHED, missed: Boolean = false,
                fault: String = "none"): List<Observation> {
        val tag = "$model-beta$number"
        require(tagPattern.matches(tag) && commit.matches(Regex("[0-9a-f]{40}")) && commit.any { it != 48.toChar() })
        val members = allowed(model,stock,ota)
        lab.exclusive {
            val dir = source.resolve(tag)
            if (Files.exists(dir.resolve("confirmed"))) {
                val seen = verify(tag).meta
                check(seen.commit == commit && seen.stock == stock && seen.ota == ota && signedState(tag) == state)
                println("PROOF $tag already-confirmed not-queued")
                return@exclusive
            }
            val build = lab.root.sub("attempts").sub(tag)
            val apk = "synthetic-package:$tag:$commit".encodeToByteArray()
            val input = build.sub("input")
            if (fault != "loader") input.sub("live").resolve("loader").persist("fixture-loader-v1".encodeToByteArray())
            if (fault != "vendor") input.sub("vendor").resolve("compatible").persist("$tag:$stock:${members.joinToString(",")}:${digest(apk)}".encodeToByteArray())
            val name = "$tag.erofs"
            val img = build.resolve(name)
            if (!Files.exists(img)) {
                val tmp = build.resolve(UUID.randomUUID().toString())
                erofs("mkfs.erofs", "-T", "1", "-U", "00000000-0000-0000-0000-000000000001", tmp.toString(), input.toString())
                img.persist(tmp.bytes())
            }
            val bytes = img.bytes()
            val meta = Meta(tag,model,stock,number,members,name,bytes.size.toLong(),digest(bytes),digest(apk),commit,ota)
            val body = meta.wire()
            val path = journals.resolve(tag)
            val journal = if (Files.exists(path)) ResumeJournal(path,meta.key()) else {
                check(!Files.exists(dir)); ResumeJournal.initialize(path,meta.key())
            }
            val first = journal.inspect()
            check(first.next != Next.STOP && first.next != Next.COMPLETE)
            val lease = journal.claim("local",Duration.ofSeconds(30))
            try {
                if (first.next == Next.COPY_APK) journal.copyArtifact(lease,ArtifactInput(ArtifactKind.APK,meta.apk),apk.inputStream())
                if (journal.inspect().next == Next.COPY_IMAGE) {
                    val data = if (fault == "transfer") bytes.copyOf(12) else bytes
                    journal.copyArtifact(lease,ArtifactInput(ArtifactKind.IMAGE,meta.sha,meta.apk),data.inputStream())
                }
                fun step(kind: Simulation, operation: () -> Unit) {
                    if (journal.inspect().next != kind.next) return
                    val intent = journal.reserveSimulation(lease,kind)
                    operation()
                    journal.confirmSimulation(lease,intent)
                    println("PROOF $tag confirmed=$kind")
                }
                step(Simulation.SIGN) {
                    lab.record("image",bytes,img)
                    lab.record("metadata",body,build.resolve("release.json"))
                    if (ota) lab.record("ota",body,build.resolve("ota.json"))
                }
                step(Simulation.TAG) {
                    Files.createDirectory(dir);source.flushDir()
                    lab.record("state","$tag:${state.name}".encodeToByteArray(),dir.resolve("state"))
                }
                step(Simulation.PUBLISH) {
                    for (n in listOf(name,"release.json") + if (ota) listOf("ota.json") else emptyList()) {
                        for (suffix in listOf("",".sig")) dir.resolve(n+suffix).persist(build.resolve(n+suffix).bytes())
                    }
                    check(lab.read("image",dir.resolve(name)).contentEquals(bytes))
                    check(lab.read("metadata",dir.resolve("release.json")).contentEquals(body))
                    if (ota) check(lab.read("ota",dir.resolve("ota.json")).contentEquals(body))
                    lab.record("receipt", body, dir.resolve("confirmed"))
                }
                check(journal.inspect().next == Next.COMPLETE)
            } finally { journal.release(lease) }
        }
        if (missed || state != PublicationState.PUBLISHED) return emptyList()
        return liveCatalogSync(tag, fault)
    }
}
