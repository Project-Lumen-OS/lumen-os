// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import com.google.gson.JsonObject
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import org.lumen.imageplan.line
import org.lumen.imageplan.number
import org.lumen.imageplan.storelist.StoreList
import org.lumen.imageplan.storelist.StoreList.Companion.isFor
import org.lumen.imageplan.storelist.StoreSets
import org.lumen.imageplan.storelist.StoreUnread
import org.lumen.imageplan.text
import org.lumen.release.Refused
import org.lumen.release.Web
import org.lumen.release.hex
import org.lumen.release.offers.Answer
import org.lumen.release.offers.OffersCheck
import org.lumen.release.offers.Source
import org.lumen.release.offers.State
import org.lumen.release.sha256

/** What Lumen Store on a projector gets now: the newest lists of the release, and behind every address in them for the asked models a file of the right size. What the last press has brought is loaded whole. */
internal class StoreOffers(private val desk: StoreDesk, private val web: Web = Web()) {
    fun answers(only: Set<String>): List<Answer> {
        fun answer(code: String, name: String, choice: String, gets: String, should: String, good: Boolean, why: String = "") = Answer(Source.STORE, code, name, "Lumen Store", choice, gets, should, if (good) State.RIGHT else State.WRONG, why)
        val serials = StoreSets.serials(desk.names)
        val newest = serials.firstOrNull() ?: return listOf(answer("*", "every projector", "lists", OffersCheck.NOTHING, OffersCheck.NOTHING, true, "no press has brought anything into the Store yet"))
        val set = desk.sets.released(newest)
        val live = try { desk.sets.live() } catch (unread: StoreUnread) { return listOf(answer("*", "every projector", "lists", OffersCheck.UNKNOWN, "$newest", false, "${unread.message}")) }
        if (live.serial < newest || live.serial == newest && !live.same(set)) return listOf(answer("*", "every projector", "lists", "${live.serial}", "$newest", false, if (live.serial < newest) "the server has not taken the lists of the release yet. Its program asks every few minutes" else "the server has other bytes under this serial"))
        val before = serials.getOrNull(1)?.let { desk.sets.released(it) }
        fun bare(build: JsonObject) = build.deepCopy().apply { remove("models") }.line()
        val known = before?.let { listOf(it.v3, it.v4) }.orEmpty().flatMap { it.entries.values }.flatMap(StoreList::builds).map(::bare).toSet()
        val seen = HashMap<String, String?>()
        return listOf(answer("*", "every projector", "lists", "${live.serial}", "$newest", true)) + desk.models.all.filter { it.id in only }.map { model ->
            val builds = live.v4.entries.values.flatMap { entry -> StoreList.builds(entry).filter { it.isFor(setOf(model.id)) } }
            val wrong = builds.mapNotNull { build -> seen.getOrPut(build.text("url")) { fault(build, whole = bare(build) !in known) } }
            answer(model.codes.joinToString(" "), model.name, "packages", "${builds.size - wrong.size}", "${builds.size}", wrong.isEmpty(), wrong.joinToString(". "))
        }
    }

    /** What is wrong with the file of [build] on the server, null for the right one. */
    private fun fault(build: JsonObject, whole: Boolean): String? {
        web.rest(1) // the server counts the questions of a client
        val (url, size) = build.text("url") to build.number("size")
        val name = url.substringAfterLast('/')
        if (whole) return desk.bytes(desk.place(url)).let { bytes -> if (bytes == null) "$name is not on the server" else if (bytes.size.toLong() != size || sha256(bytes).hex() != build.text("sha256")) "$name is another file than the lists say" else null }
        // The server refuses HEAD. The first byte comes with the size of the whole file.
        val answer = web.again(4, { 3 * it }, { Refused("$url does not answer: $it") }) { web.send(HttpRequest.newBuilder(URI(desk.place(url))).header("Range", "bytes=0-0"), BodyHandlers.discarding()) }
        val total = answer.headers().firstValue("Content-Range").orElse("").substringAfterLast('/').toLongOrNull()
        return if (answer.statusCode() != 206) "$name answers with ${answer.statusCode()}" else if (total != size) "$name has another size than the lists say" else null
    }
}
