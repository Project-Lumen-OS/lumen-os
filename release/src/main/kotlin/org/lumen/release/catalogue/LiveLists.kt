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
import org.lumen.release.hex
import org.lumen.release.need
import org.lumen.release.publish.GitHub
import org.lumen.release.sha256

/**
 * Brings the three lists of Lumen OS Live, on the release [TAG] of its repository, to what is out now.
 *
 * All of them have one serial, which never goes back, because an app keeps the list with the highest one that it has seen. Lists that say nothing new are neither signed nor written. New
 * ones stay in the folder of their [press] in [place] as long as they say what the releases say, so a signature that somebody has given is still good in the next run. Each press has a folder of its own: on
 * 1 January 2027 two of them waited at the same time, each wrote its lists over those of the other one, and neither ever got the signature that it had asked for. [sign] puts the signatures beside the files
 * that it is given, or waits for the computer with the keys.
 */
class LiveLists(private val place: Path, press: String, private val hub: GitHub, private val certificate: Certificate, private val sign: (Path, Long, List<String>) -> Unit, private val say: (String) -> Unit) {
    private val folder: Path = place.resolve(press)
    private val lists = LiveList.entries.reversed()
    private fun file(list: LiveList): Path = folder.resolve(list.file)
    private fun signature(list: LiveList): Path = folder.resolve("${list.file}.sig")

    /**
     * False if what is out says all of it already. Without [really] nothing goes up. [now] is the serial if no higher one is out. [opened] has for each projector the stocks that the owner has opened for Lumen
     * OS Live: what people can start today and is open still does not go out of the lists, whatever the releases say, unless a person names the projector in [gone].
     */
    fun run(now: Long, really: Boolean, opened: Map<String, List<String>>, gone: Collection<String> = emptyList(), make: (Long) -> Catalogue): Boolean {
        val live = lists.associateWith(::live)
        val out = live.mapValues { readJsonObject(it.value) }
        val catalogue = make(maxOf(now, out.values.maxOf { it.number(SERIAL) } + 1))
        val new = lists.associateWith { list -> AppRules.demand(catalogue, list, out[list]); catalogue.text(list, out[list]) }
        if (lists.all { said(new.getValue(it).encodeToByteArray()) == said(live.getValue(it)) }) return false
        val lost = lost(out.getValue(lists.first()), readJsonObject(new.getValue(lists.first()).encodeToByteArray()), opened) - gone.toSet()
        need(lost.isEmpty()) { "people can start Lumen OS Live there today, `starts` of the model still opens it, and the new list has it no more: ${lost.entries.joinToString("; ") { (code, stocks) -> "$code ${stocks.joinToString(" ")}" }}. Nothing was signed or written. If they have to go: -Pgone=${lost.keys.joinToString(",")}" }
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

    /** The [opened] stocks of each projector that can be started out of the list [was] and not out of [now]. It is asked of the list of the newest apps, because the older ones never knew every way of a start. */
    private fun lost(was: JsonObject, now: JsonObject, opened: Map<String, List<String>>): Map<String, List<String>> {
        val (before, after) = listOf(was, now).map { list -> ListChanges.rows(list).mapValues { (_, row) -> RowOffer.of(row).flatMap { it.starts }.distinct() } }
        return before.mapValues { (code, stocks) -> stocks.filter { it in opened[code].orEmpty() && it !in after[code].orEmpty() } }.filterValues { it.isNotEmpty() }
    }

    /** The list as everybody gets it now. After a run that broke off, of this press or of another one, the signature can be ours already, and the list is still the old one. */
    private fun live(list: LiveList): ByteArray {
        val (bytes, signature) = listOf(list.file, "${list.file}.sig").map { name -> hub.file(TAG, name).also { need(it != null) { "$TAG/$name is not out" } }!! }
        need(certificate.signed(sha256(bytes), signature) || given(list).any { it.contentEquals(signature) }) { "the live ${list.file} has no right signature" }
        return bytes
    }

    /** The signatures that the computer with the keys has given for [list], in the folders of all presses. */
    private fun given(list: LiveList): List<ByteArray> = place.toFile().listFiles().orEmpty().map { it.toPath().resolve("${list.file}.sig") }.filter(Files::isRegularFile).map(Files::readAllBytes)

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

        /** Does it for the models of the checkout [root], with [work] for the new lists and for what was read out of the images. A [token] that may write releases is only needed for [really]. [only]: see [CatalogueMaker.make], [gone]: see [run]. */
        fun renew(root: Path, work: Path, token: String?, really: Boolean, only: Collection<String>?, gone: Collection<String>, sign: (Certificate, Path, Long, List<String>) -> Unit, say: (String) -> Unit): Boolean {
            val certificate = Certificate(root.resolve(CERTIFICATE))
            val models = Models.of(root)
            val opened = models.built.flatMap { it.release.starts }.groupBy({ it.code }, { it.stock })
            val published = PublicReleases(GitHub(org.lumen.release.REPOSITORY, token), work.resolve("images.json"))
            // The same press asks for the same models when it is started again.
            val press = only?.let { sha256(it.sorted().joinToString(" ").encodeToByteArray()).hex().take(12) } ?: "all"
            return LiveLists(work.resolve("new"), press, GitHub(REPOSITORY, token), certificate, { folder, serial, names -> sign(certificate, folder, serial, names) }, say)
                .run(Instant.now().epochSecond, really, opened, gone) { serial -> CatalogueMaker(root, models, published, say).make(serial, others = true, only = only) }
        }
    }
}
