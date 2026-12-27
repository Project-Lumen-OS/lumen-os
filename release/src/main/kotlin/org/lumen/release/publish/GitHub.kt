// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.lumen.imageplan.flag
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.line
import org.lumen.imageplan.number
import org.lumen.imageplan.readJson
import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.table
import org.lumen.imageplan.tables
import org.lumen.imageplan.text
import org.lumen.imageplan.textOrNull
import org.lumen.release.SUMS

/** GitHub does not answer, or not to what was asked. */
class HubFailed(message: String) : Exception(message)

/** A release as GitHub knows it. A draft is seen by those alone who may write, and was not [published]. */
class HubRelease(val id: Long, val tag: String, val draft: Boolean, val beta: Boolean, val files: List<HubFile>, val published: Instant? = null) {
    fun file(name: String): HubFile? = files.singleOrNull { it.name == name }
}

/** A file of a release. One that did not come [whole] is there too, under its name. GitHub has said the [sha256] of a file since 2025. */
class HubFile(val id: Long, val name: String, val size: Long, val whole: Boolean, val sha256: String?, val address: String)

/** Where GitHub is. A test has one of its own. */
class Sites(val api: String = "https://api.github.com", val uploads: String = "https://uploads.github.com", val web: String = "https://github.com", val sources: String = "https://raw.githubusercontent.com")

/**
 * The releases of one [repository]. Everybody may read. A [token] is sent along if there is one, because GitHub answers more questions to somebody it knows, and shows drafts to
 * whoever may write.
 *
 * Reading and writing both go through the HTTP client of the JDK and not through the program gh. So there is one way and one set of errors, no program that a computer lacks or has in
 * another version, the token is in no command line, and a test plays GitHub itself and sees every request.
 */
class GitHub(val repository: String, private val token: String? = null, private val sites: Sites = Sites(), private val second: Duration = Duration.ofSeconds(1)) {
    private val client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(30)).build()
    val mayWrite: Boolean get() = token != null

    /** Between two tries. In a test a second takes no time. */
    fun rest(seconds: Int) = Thread.sleep(second.multipliedBy(seconds.toLong()).toMillis())

    // ---- what the API says

    fun release(tag: String): HubRelease? = read("releases/tags/$tag")?.let(::releaseOf)
    /** The release that is marked Latest. */
    fun latest(): HubRelease = releaseOf(read("releases/latest") ?: throw HubFailed("$repository has no release that is marked Latest"))
    /**
     * Every release. The list of GitHub can leave one out for days that everybody sees and downloads, as it did with a beta of 25 December 2026. Nothing in the list says so, and
     * whoever believes it takes the beta before for the newest. So each tag without a release in the list is asked by itself, first for its sums, because GitHub counts the questions to its
     * API and not those for files. Most of these tags are of releases that were taken away.
     */
    fun releases(): List<HubRelease> = every("releases").map(::releaseOf).let { listed ->
        val there = listed.mapTo(HashSet()) { it.tag }
        listed + tags().filter { it !in there && file(it, SUMS) != null }.mapNotNull(::release)
    }
    fun tags(): List<String> = every("tags").map { it.text("name") }
    /** The commit of every tag, asked in a few questions for all of them. */
    fun commits(): Map<String, String> = every("tags").associate { it.text("name") to it.table("commit").text("sha") }
    /** The commit that a tag is on, null without such a tag. */
    fun commitOf(tag: String): String? = read("git/ref/tags/$tag")?.table("object")?.text("sha")
    /** Whether the branch main has this commit. */
    fun mainHas(commit: String): Boolean = read("compare/$commit...main?per_page=1").let { it != null && it.text("status") in setOf("ahead", "identical") && it.table("merge_base_commit").text("sha") == commit }

    /** The answer about [path] of the repository, null if there is no such thing. Any other answer says nothing about it, so it is asked again and then named. */
    private fun read(path: String): JsonObject? = json(path) as JsonObject?

    private fun json(path: String): JsonElement? {
        var why = ""
        for (n in 0 until TRIES) {
            rest(3 * n)
            why = try {
                val answer = send(asked("${sites.api}/repos/$repository/$path").GET(), BodyHandlers.ofByteArray(), 1)
                when (answer.statusCode()) {
                    200 -> return readJson(answer.body())
                    404 -> return null
                    else -> reason(answer)
                }
            } catch (broken: IOException) { "$broken" } catch (broken: IllegalArgumentException) { "${broken.message}" }
        }
        throw HubFailed("GitHub does not answer about $path ($why)")
    }

    /** Every page of a list. */
    private fun every(path: String): List<JsonObject> = buildList {
        do {
            val page = (json("$path?per_page=$PAGE&page=${size / PAGE + 1}") as? JsonArray ?: throw HubFailed("GitHub gave no list for $path")).map { it as JsonObject }
            addAll(page)
        } while (page.size == PAGE)
    }

    // ---- the files, as everybody gets them

    /**
     * The bytes of a file of a release, null if it is not there. That is one answer only: a 404 of this very address. GitHub answers for a file that exists with a redirect to its
     * store, so a redirect that ends in a 404 does not mean that there is none, and neither does another error or no answer at all. Then this stops, because nobody writes over
     * something that he has not seen.
     */
    fun file(tag: String, name: String): ByteArray? {
        var why = ""
        for (n in 1..TRIES) {
            why = try {
                val (answer, moved) = follow("$tag/$name?guard=${System.nanoTime()}", BodyHandlers.ofByteArray(), 1)
                when {
                    answer.statusCode() == 200 -> return answer.body()
                    answer.statusCode() != 404 -> reason(answer)
                    moved -> throw HubFailed("$tag/$name answers with a redirect and then with 404. That does not say that there is no such file, so nothing goes on")
                    else -> return null
                }
            } catch (broken: IOException) { "$broken" }
            rest(3 * n)
        }
        throw HubFailed("$tag/$name cannot be read ($why), and nobody writes over what he has not seen")
    }

    /** The file [path] of the repository as it was at [tag], null if there was none. */
    fun source(tag: String, path: String): ByteArray? {
        var why = ""
        for (n in 1..TRIES) {
            why = try {
                val answer = send(HttpRequest.newBuilder(URI("${sites.sources}/$repository/refs/tags/$tag/$path")).GET(), BodyHandlers.ofByteArray(), 1)
                when (answer.statusCode()) { 200 -> return answer.body(); 404 -> return null; else -> reason(answer) }
            } catch (broken: IOException) { "$broken" }
            rest(3 * n)
        }
        throw HubFailed("$path of $tag cannot be read ($why)")
    }

    /** [count] bytes from [at] on, out of a large file. */
    fun part(tag: String, name: String, at: Long, count: Int): ByteArray {
        var why = ""
        for (n in 1..TRIES) {
            why = try {
                val (answer, _) = follow("$tag/$name", BodyHandlers.ofByteArray(), 2, "Range" to "bytes=$at-${at + count - 1}")
                if (answer.statusCode() == 206 && answer.body().size == count) return answer.body()
                "it says ${answer.statusCode()} with ${answer.body().size} bytes"
            } catch (broken: IOException) { "$broken" }
            rest(3 * n)
        }
        throw HubFailed("$tag/$name does not give out its bytes from $at on ($why)")
    }

    /** Gets a large file. A new one is not there for everybody at once, so any other answer than the file is asked again. */
    fun download(tag: String, name: String, to: Path) {
        var why = ""
        repeat(10) {
            why = try {
                val (answer, _) = follow("$tag/$name", BodyHandlers.ofFile(to, CREATE, WRITE, TRUNCATE_EXISTING), 30)
                if (answer.statusCode() == 200) return
                "it says ${answer.statusCode()}"
            } catch (broken: IOException) { "$broken" }
            rest(15)
        }
        throw HubFailed("$tag/$name does not come down ($why)")
    }

    /** Waits until everybody gets these bytes, or with null a 404: GitHub shows an old copy for a while. */
    fun awaits(tag: String, name: String, bytes: ByteArray?) {
        repeat(40) {
            val there = file(tag, name)
            if (if (bytes == null) there == null else there.contentEquals(bytes)) return
            rest(10)
        }
        throw HubFailed(if (bytes == null) "the public $tag/$name is still there" else "the public $tag/$name is not the new file")
    }

    /** The answer behind every redirect, and whether there was one. The token goes to none of these addresses. */
    private fun <T> follow(path: String, take: HttpResponse.BodyHandler<T>, minutes: Long, vararg more: Pair<String, String>): Pair<HttpResponse<T>, Boolean> {
        var address = URI("${sites.web}/$repository/releases/download/$path")
        for (hop in 0..10) {
            val answer = send(HttpRequest.newBuilder(address).header("Cache-Control", "no-cache").header("Pragma", "no-cache").apply { for ((key, value) in more) header(key, value) }.GET(), take, minutes)
            if (answer.statusCode() !in REDIRECTS) return answer to (hop > 0)
            address = address.resolve(answer.headers().firstValue("Location").orElseThrow { IOException("a redirect to nowhere") })
        }
        throw IOException("too many redirects")
    }

    // ---- what changes something. Each is one request that is not repeated here

    /** A new pre-release on [commit], which is never the one marked Latest. */
    fun create(tag: String, commit: String, title: String, notes: String) {
        write("POST", "releases", jsonObject("tag_name" to tag, "target_commitish" to commit, "name" to title, "body" to notes, "draft" to false, "prerelease" to true, "make_latest" to "false"))
    }

    /** A pre-release becomes a normal one, and never the one marked Latest. */
    fun makeNormal(release: HubRelease) { write("PATCH", "releases/${release.id}", jsonObject("prerelease" to false, "make_latest" to "false")) }

    /** Its links answer with 404 from now on, and its files stay. */
    fun makeDraft(release: HubRelease) {
        val now = write("PATCH", "releases/${release.id}", jsonObject("draft" to true)) as JsonObject
        if (!releaseOf(now).draft) throw HubFailed("${release.tag} is still public")
    }

    /** Puts [file] on a release as [name]. With [replace] an earlier one goes first. Without it one that is there already is left alone, and this fails. */
    fun upload(tag: String, name: String, file: Path, replace: Boolean) {
        val release = release(tag) ?: throw HubFailed("$tag is not out")
        release.file(name)?.let { if (replace) write("DELETE", "releases/assets/${it.id}") else throw HubFailed("$tag has a $name already") }
        val answer = try {
            send(asked("${sites.uploads}/repos/$repository/releases/${release.id}/assets?name=$name").header("Content-Type", "application/octet-stream").POST(BodyPublishers.ofFile(file)), BodyHandlers.ofByteArray(), 60)
        } catch (broken: IOException) { throw HubFailed("the upload of $tag/$name broke off ($broken)") }
        if (answer.statusCode() != 201) throw HubFailed("the upload of $tag/$name failed: ${reason(answer)}")
    }

    /** Takes one file off a release. */
    fun remove(tag: String, name: String) { release(tag)?.file(name)?.let { write("DELETE", "releases/assets/${it.id}") } }

    /** Deletes a release with its files, and its tag. */
    fun delete(release: HubRelease) {
        write("DELETE", "releases/${release.id}")
        if (commitOf(release.tag) != null) write("DELETE", "git/refs/tags/${release.tag}")
    }

    private fun write(method: String, path: String, body: JsonElement? = null): JsonElement? {
        val answer = try {
            send(asked("${sites.api}/repos/$repository/$path").method(method, body?.let { BodyPublishers.ofString(it.line()) } ?: BodyPublishers.noBody()), BodyHandlers.ofByteArray(), 2)
        } catch (broken: IOException) { throw HubFailed("$method $path: $broken") }
        if (answer.statusCode() !in 200..299) throw HubFailed("$method $path: ${reason(answer)}")
        return answer.body().takeIf { it.isNotEmpty() }?.let(::readJson)
    }

    // ----

    private fun asked(address: String): HttpRequest.Builder = HttpRequest.newBuilder(URI(address)).header("Accept", "application/vnd.github+json").apply { token?.let { header("Authorization", "Bearer $it") } }

    /** The time counts until the last byte of the answer. */
    private fun <T> send(request: HttpRequest.Builder, take: HttpResponse.BodyHandler<T>, minutes: Long): HttpResponse<T> {
        val answer = client.sendAsync(request.build(), take)
        return try { answer.get(minutes, TimeUnit.MINUTES) } catch (broken: ExecutionException) { throw broken.cause as? IOException ?: IOException(broken.cause) } catch (_: TimeoutException) {
            answer.cancel(true)
            throw IOException("no answer after $minutes minutes")
        }
    }

    private fun reason(answer: HttpResponse<ByteArray>): String =
        "it says ${answer.statusCode()}" + runCatching { readJsonObject(answer.body()).text("message") }.getOrNull()?.let { ", ${it.take(300)}" }.orEmpty()

    private fun releaseOf(said: JsonObject) = HubRelease(said.number("id"), said.text("tag_name"), said.flag("draft"), said.flag("prerelease"), said.tables("assets").map { file ->
        HubFile(file.number("id"), file.text("name"), file.number("size"), file.text("state") == "uploaded", file["digest"].textOrNull()?.removePrefix("sha256:"), file.text("browser_download_url"))
    }, said["published_at"].textOrNull()?.let(Instant::parse))

    private companion object {
        const val TRIES = 4
        const val PAGE = 100
        val REDIRECTS = setOf(301, 302, 303, 307, 308)
    }
}
