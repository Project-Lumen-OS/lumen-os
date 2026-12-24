// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import com.google.gson.JsonParser
import java.nio.file.*
import org.lumen.tracks.live.*

internal val variants = CatalogName.entries.toSet()
internal val clients = mapOf("1.0.14" to CatalogName.V1, "1.0.16" to CatalogName.V2, "fixture-v3" to CatalogName.V3)
internal data class Observation(val tag: String, val model: String, val status: String, val reason: String,
    val selected: String?, val sha256: String?, val versions: Map<String, String>, val serials: Map<String, Long>,
    val hashes: Map<String, String>, val elapsedMs: Long, val attempts: Int, val changed: Int, val announce: Boolean = false)

internal fun parseDocument(bytes: ByteArray): CatalogDocument {
    val obj = JsonParser.parseString(bytes.decodeToString()).asJsonObject
    val entries = obj.getAsJsonArray("beta").map { elem ->
        val v = elem.asJsonObject
        BetaTarget(v["model"].asString,v["stock"].asString) to LiveBeta(v["version"].asInt,v["image"].asString)
    }
    val doc = CatalogDocument.fixture(obj["serial"].asLong,entries.toMap())
    require(doc.fixtureJson().contentEquals(bytes)) { "unknown schema or duplicate" }
    return doc
}
internal fun CatalogHead.id() = digest(variants.joinToString("|") { version.getValue(it).jsonSha256 }.encodeToByteArray())
internal class Index(val lab: Lab) {
    val dir = lab.root.sub("index")
    private val current = dir.resolve("current")
    fun init() {
        val empty = CatalogHead.fixture(variants.associateWith { CatalogDocument.fixture(0,emptyMap()) })
        val root = dir.sub(empty.id())
        for (c in variants) lab.record(c.jsonFile, empty.documents.getValue(c).fixtureJson(), root.resolve(c.jsonFile))
        current.persist(empty.id().encodeToByteArray())
    }
    fun read(id: String = current.bytes().decodeToString()): CatalogHead {
        require(id.matches(Regex("[0-9a-f]{64}")))
        val head = CatalogHead.fixture(variants.associateWith { c ->
            parseDocument(lab.read(c.jsonFile,dir.resolve(id).resolve(c.jsonFile))) })
        check(head.id() == id)
        return head
    }
    fun update(base: CatalogHead, target: BetaTarget, desired: LiveBeta, fault: String): Pair<CatalogHead,Int> {
        val writer = LocalLiveCatalog(base)
        val before = base.documents.mapValues { it.value.slots[target] }
        require(before.values.none { it != null && (it.number > desired.number || (it.number == desired.number && it != desired)) }) { "rollback or collision" }
        val plan = writer.prepare(ReconciledEdit(base.version,target,before,desired))
        if (plan is PrepareResult.Unchanged) return base to 0
        check(plan is PrepareResult.Staged)
        val tx = plan.pending
        val next = tx.candidate.id()
        val work = dir.sub(next)
        val checkpoint = lab.root.sub("events").resolve(next)
        val intent = (base.id()+":"+next+":"+tx.expectedPairs.keys.joinToString(",") { it.jsonFile }).encodeToByteArray()
        check(read().version == base.version)
        checkpoint.persist(intent)
        for (name in variants) {
            val file = name.jsonFile
            val jsonFile = work.resolve(file)
            val bytes = tx.stagedJson(name)
            if (bytes == null) {
                for (suffix in listOf("", ".sig")) work.resolve(file+suffix).persist(dir.resolve(base.id()).resolve(file+suffix).bytes())
            } else {
                val sig = lab.seal(file,bytes)
                jsonFile.persist(bytes)
                if (fault == "split") throw IllegalStateException("interrupted pair")
                work.resolve("$file.sig").persist(sig)
            }
        }
        val checked = read(next)
        val evidence = checked.version.filterKeys { it in tx.expectedPairs }.mapValues { PairEvidence(it.value,EvidenceVerdict.VERIFIED) }
        check(writer.finish(tx,evidence) is CommitResult.Committed)
        check(read().version == base.version)
        current.persist(next.encodeToByteArray(),replace=true)
        checkpoint.resolveSibling("$next.done").persist(intent)
        return checked to tx.expectedPairs.size
    }
}
