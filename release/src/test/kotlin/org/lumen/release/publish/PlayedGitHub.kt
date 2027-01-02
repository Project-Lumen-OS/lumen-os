// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executors
import org.lumen.imageplan.flag
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.line
import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.text
import org.lumen.release.hex
import org.lumen.release.sha256

/**
 * GitHub on this computer, as far as [GitHub] asks it: releases with files and a text, tags and one branch main. As the real one it answers for a file with a redirect to its store, shows a draft only
 * in the list, and refuses a second file of one name and a second release of one tag. [changes] has every change in its order, in short words.
 */
class PlayedGitHub(private val repository: String = "a/b") : AutoCloseable {
    class Entry(val id: Long, val tag: String, var draft: Boolean = false, var beta: Boolean = true, var published: Instant? = null, var title: String = "", var text: String = "") {
        val files = linkedMapOf<String, ByteArray>()
        /** The names of files whose upload broke off. */
        val broken = mutableSetOf<String>()
    }

    val releases = mutableListOf<Entry>()
    /** Tags with their commits, beside those of the releases. */
    val tags = linkedMapOf<String, String>()
    val main = mutableSetOf<String>()
    /** When it is, for what comes out. */
    var now: Instant = Instant.parse("2027-01-03T12:00:00Z")
    /** The runs of each workflow. */
    val runs = mutableMapOf<String, List<Map<String, String>>>()
    /** Tags of releases that the list leaves out, though everybody sees them. */
    val unlisted = mutableSetOf<String>()
    var latest = "z9x-1.0.10"
    val changes = mutableListOf<String>()
    /** Every request, as `GET releases/tags/x`. */
    val asked = mutableListOf<String>()
    /** Answers with this status in the place of the real answer, null for none. It gets the same words as [asked]. */
    var fault: (String) -> Int? = { null }
    /** Does something at the moment of a change, before it. */
    var meanwhile: (String) -> Unit = {}
    private var number = 100L

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newCachedThreadPool()
        createContext("/") { exchange -> exchange.use { synchronized(this@PlayedGitHub) { answer(it) } } }
        start()
    }
    private val place = "http://127.0.0.1:${server.address.port}"
    /** The address of the public pages of the repository. */
    val web get() = "$place/web/$repository"
    fun hub(token: String? = "t", asksOnly: Boolean = false) = GitHub(repository, token, Sites("$place/api", "$place/uploads", "$place/web", "$place/sources"), Duration.ZERO, asksOnly)
    override fun close() = server.stop(0)

    fun release(tag: String, vararg files: Pair<String, String>, draft: Boolean = false, beta: Boolean = true): Entry =
        Entry(++number, tag, draft, beta).also { entry -> releases += entry; for ((name, text) in files) entry.files[name] = text.encodeToByteArray() }
    fun of(tag: String): Entry = releases.single { it.tag == tag }
    fun text(tag: String, name: String): String? = releases.singleOrNull { it.tag == tag }?.files?.get(name)?.decodeToString()

    private fun answer(exchange: HttpExchange) {
        val path = exchange.requestURI.path.trimStart('/')
        val (what, rest) = path.substringBefore('/') to path.substringAfter('/').removePrefix("repos/").removePrefix("$repository/")
        val query = exchange.requestURI.query.orEmpty()
        val body = exchange.requestBody.readBytes()
        val words = "${exchange.requestMethod} ${if (what == "api") "" else "$what "}$rest"
        asked += words
        fault(words)?.let { return send(exchange, it, """{"message":"played fault"}""") }
        val may = exchange.requestHeaders.getFirst("Authorization") == "Bearer t"
        if (exchange.requestMethod != "GET" && !may) return send(exchange, 401, """{"message":"Bad credentials"}""")
        when {
            what == "web" -> rest.removePrefix("releases/download/").split('/').let { (tag, name) -> if (releases.none { it.tag == tag && !it.draft && name in it.files }) send(exchange, 404, "") else redirect(exchange, "$place/store/$tag/$name") }
            what == "store" -> rest.split('/').let { (tag, name) -> releases.singleOrNull { it.tag == tag }?.files?.get(name) }.let { if (it == null) send(exchange, 404, "") else send(exchange, 200, it) }
            what == "uploads" -> upload(exchange, rest, query.removePrefix("name="), body)
            exchange.requestMethod == "GET" -> read(exchange, rest, may)
            else -> change(exchange, rest, if (body.isEmpty()) null else readJsonObject(body))
        }
    }

    private fun read(exchange: HttpExchange, path: String, may: Boolean) {
        val said: JsonElement? = when {
            path == "releases/latest" -> jsonObject("id" to 1, "tag_name" to latest, "draft" to false, "prerelease" to false, "assets" to releases.singleOrNull { it.tag == latest }?.let(::filesOf).orEmpty())
            path == "releases" -> page(exchange, releases.filter { (may || !it.draft) && it.tag !in unlisted }.map(::json))
            path == "tags" -> page(exchange, (tags.keys + releases.map { it.tag }).distinct().map { jsonObject("name" to it, "commit" to jsonObject("sha" to tags[it].orEmpty())) })
            path.startsWith("releases/tags/") -> releases.singleOrNull { it.tag == path.substringAfterLast('/') && !it.draft }?.let(::json)
            path.startsWith("git/ref/tags/") -> tags[path.substringAfterLast('/')]?.let { jsonObject("object" to jsonObject("sha" to it)) }
            path.startsWith("actions/workflows/") -> jsonObject("workflow_runs" to runs[path.split('/')[2]].orEmpty())
            path.startsWith("compare/") -> path.removePrefix("compare/").substringBefore("...").takeIf { it in main }?.let { jsonObject("status" to "ahead", "merge_base_commit" to jsonObject("sha" to it)) }
            else -> null
        }
        if (said == null) send(exchange, 404, """{"message":"Not Found"}""") else send(exchange, 200, said.line())
    }

    private fun page(exchange: HttpExchange, all: List<JsonObject>): JsonElement {
        val (size, page) = Regex("per_page=(\\d+)&page=(\\d+)").matchEntire(exchange.requestURI.query)!!.destructured
        return JsonArray().apply { all.drop(size.toInt() * (page.toInt() - 1)).take(size.toInt()).forEach(::add) }
    }

    private fun change(exchange: HttpExchange, path: String, said: JsonObject?) {
        val id = path.substringAfterLast('/').toLongOrNull()
        when {
            exchange.requestMethod == "POST" && path == "releases" -> {
                val tag = said!!.text("tag_name")
                val change = "create $tag ${said.asMap().filterKeys { it !in setOf("tag_name", "body") }.entries.joinToString(" ") { "${it.key}=${it.value.line()}" }}"
                meanwhile(change)
                if (releases.any { it.tag == tag }) return send(exchange, 422, """{"message":"Validation Failed: already_exists"}""")
                changes += change
                release(tag, draft = said.flag("draft"), beta = said.flag("prerelease")).let { it.published = now; it.title = said.text("name"); it.text = said.text("body") }
                tags.getOrPut(tag) { said.text("target_commitish") }
                send(exchange, 201, json(of(tag)).line())
            }
            exchange.requestMethod == "PATCH" -> releases.single { it.id == id }.let { entry ->
                noted("change ${entry.tag} ${said!!.entrySet().joinToString(" ") { if (it.key == "body") "body" else "${it.key}=${it.value.line()}" }}")
                said["body"]?.let { entry.text = said.text("body") }
                said["draft"]?.let { entry.draft = said.flag("draft") }
                said["prerelease"]?.let { entry.beta = said.flag("prerelease") }
                send(exchange, 200, json(entry).line())
            }
            path.startsWith("releases/assets/") -> releases.first { entry -> entry.files.keys.any { fileId(entry, it) == id } }.let { entry ->
                val name = entry.files.keys.single { fileId(entry, it) == id }
                noted("remove ${entry.tag}/$name")
                entry.files -= name
                send(exchange, 204, "")
            }
            path.startsWith("releases/") -> { val entry = releases.single { it.id == id }; noted("delete ${entry.tag}"); releases -= entry; send(exchange, 204, "") }
            else -> { val tag = path.removePrefix("git/refs/tags/"); noted("delete tag $tag"); tags -= tag; send(exchange, 204, "") }
        }
    }

    private fun upload(exchange: HttpExchange, path: String, name: String, bytes: ByteArray) {
        val entry = releases.single { "${it.id}" == path.removePrefix("releases/").substringBefore('/') }
        meanwhile("upload ${entry.tag}/$name")
        if (name in entry.files) return send(exchange, 422, """{"message":"Validation Failed: already_exists"}""")
        changes += "upload ${entry.tag}/$name"
        entry.files[name] = bytes
        entry.broken -= name
        send(exchange, 201, "{}")
    }

    private fun noted(change: String) { meanwhile(change); changes += change }
    private fun fileId(entry: Entry, name: String) = entry.id * 1000 + (name.hashCode() and 0xffff) % 997
    private fun filesOf(entry: Entry) = entry.files.map { (name, bytes) -> jsonObject("id" to fileId(entry, name), "name" to name, "size" to bytes.size, "state" to if (name in entry.broken) "starter" else "uploaded", "digest" to "sha256:${sha256(bytes).hex()}",
        "browser_download_url" to "https://github.com/$repository/releases/download/${entry.tag}/$name") }
    private fun json(entry: Entry) = jsonObject("id" to entry.id, "tag_name" to entry.tag, "draft" to entry.draft, "prerelease" to entry.beta, "assets" to filesOf(entry), "published_at" to entry.published?.let { "$it" }, "body" to entry.text.ifEmpty { null })

    private fun redirect(exchange: HttpExchange, to: String) { exchange.responseHeaders.add("Location", to); exchange.sendResponseHeaders(302, -1) }
    private fun send(exchange: HttpExchange, status: Int, body: String) = send(exchange, status, body.encodeToByteArray())
    private fun send(exchange: HttpExchange, status: Int, body: ByteArray) { exchange.sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong()); if (body.isNotEmpty()) exchange.responseBody.write(body) }
}
