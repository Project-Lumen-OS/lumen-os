// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.number
import org.lumen.imageplan.readJsonObject
import org.lumen.models.Models
import org.lumen.release.Certificate
import org.lumen.release.need
import org.lumen.release.publish.GitHub
import org.lumen.release.sha256

/**
 * Brings the three lists of Lumen OS Live, on the release [TAG] of its repository, to what is out now.
 *
 * All of them have one serial, which never goes back, because an app keeps the list with the highest one that it has seen. Lists that say nothing new are neither signed nor written. New
 * ones stay in [folder] as long as they say what the releases say, so a signature that somebody has given is still good in the next run. [sign] puts the signatures beside the files that
 * it is given, or waits for the computer with the keys.
 */
class LiveLists(private val folder: Path, private val hub: GitHub, private val certificate: Certificate, private val sign: (Path, Long, List<String>) -> Unit, private val say: (String) -> Unit) {
    private val lists = LiveList.entries.reversed()
    private fun file(list: LiveList): Path = folder.resolve(list.file)
    private fun signature(list: LiveList): Path = folder.resolve("${list.file}.sig")

    /** False if what is out says all of it already. Without [really] nothing goes up. [now] is the serial if no higher one is out. */
    fun run(now: Long, really: Boolean, make: (Long) -> Catalogue): Boolean {
        val live = lists.associateWith(::live)
        val out = live.mapValues { readJsonObject(it.value) }
        val catalogue = make(maxOf(now, out.values.maxOf { it.number(SERIAL) } + 1))
        val new = lists.associateWith { list -> AppRules.demand(catalogue, list, out[list]); catalogue.text(list, out[list]) }
        if (lists.all { said(new.getValue(it).encodeToByteArray()) == said(live.getValue(it)) }) return false
        if (!keeps(new, live)) {
            Files.createDirectories(folder)
            for ((list, text) in new) { Files.writeString(file(list), text); Files.deleteIfExists(signature(list)) }
        }
        for ((list, was) in out) for (line in ListChanges.of(was, readJsonObject(Files.readAllBytes(file(list))))) say("${list.file}: $line")
        val serial = readJsonObject(Files.readAllBytes(file(lists.first()))).number(SERIAL)
        sign(folder, serial, lists.map { it.file })
        say("ok   the lists $serial are signed")
        for (list in lists) {
            say("${if (really) "do" else "would"} put ${list.file} with its signature on $TAG")
            if (really) put(list, live.getValue(list))
        }
        return true
    }

    /** The list as everybody gets it now. After a run that broke off the signature can be ours already, and the list is still the old one. */
    private fun live(list: LiveList): ByteArray {
        val (bytes, signature) = listOf(list.file, "${list.file}.sig").map { name -> hub.file(TAG, name).also { need(it != null) { "$TAG/$name is not out" } }!! }
        need(certificate.signed(sha256(bytes), signature) || Files.isRegularFile(signature(list)) && Files.readAllBytes(signature(list)).contentEquals(signature)) { "the live ${list.file} has no right signature" }
        return bytes
    }

    /** What a list says beside its serial, whatever the order of its projectors is. */
    private fun said(bytes: ByteArray): JsonObject = readJsonObject(bytes).let { jsonObject(it.asMap() - SERIAL + ("models" to ListChanges.rows(it))) }

    /** Whether the files of an earlier run still say what [new] says, and may go in the place of [live]. */
    private fun keeps(new: Map<LiveList, String>, live: Map<LiveList, ByteArray>): Boolean = lists.all { list ->
        val before = file(list).takeIf(Files::isRegularFile)?.let(Files::readAllBytes) ?: return false
        said(before) == said(new.getValue(list).encodeToByteArray()) && (before.contentEquals(live[list]) || readJsonObject(before).number(SERIAL) > readJsonObject(live.getValue(list)).number(SERIAL))
    }

    /** The signature goes first. Until the list follows, an app keeps the one that it has. */
    private fun put(list: LiveList, live: ByteArray) {
        val now = hub.file(TAG, list.file)
        need(now.contentEquals(live)) { "somebody has changed ${list.file} meanwhile, start again" }
        val files = listOf(signature(list), file(list))
        if (!now.contentEquals(Files.readAllBytes(file(list)))) for (file in files) hub.upload(TAG, "${file.fileName}", file, replace = true)
        for (file in files) hub.awaits(TAG, "${file.fileName}", Files.readAllBytes(file))
        say("ok   public ${list.file}")
    }

    companion object {
        const val REPOSITORY = "Project-Lumen-OS/lumen-installer"
        const val TAG = "index"
        /** The public certificate that the app asks for. */
        const val CERTIFICATE = "vendors/xgimi/modules/lumen-about/assets/lumen_about/index.x509.pem"
        private const val SERIAL = "serial"

        /** Does it for the models of the checkout [root], with [work] for the new lists and for what was read out of the images. A [token] that may write releases is only needed for [really]. [only]: see [CatalogueMaker.make]. */
        fun renew(root: Path, work: Path, token: String?, really: Boolean, only: Collection<String>?, sign: (Certificate, Path, Long, List<String>) -> Unit, say: (String) -> Unit): Boolean {
            val certificate = Certificate(root.resolve(CERTIFICATE))
            val published = PublicReleases(GitHub(org.lumen.release.REPOSITORY, token), work.resolve("images.json"))
            return LiveLists(work.resolve("new"), GitHub(REPOSITORY, token), certificate, { folder, serial, names -> sign(certificate, folder, serial, names) }, say)
                .run(Instant.now().epochSecond, really) { serial -> CatalogueMaker(root, Models.of(root), published, say).make(serial, others = true, only = only) }
        }
    }
}
