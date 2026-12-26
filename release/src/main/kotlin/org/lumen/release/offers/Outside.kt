// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.offers

import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.nio.file.Path
import java.time.Duration
import java.util.Optional
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import org.lumen.release.catalogue.ImageFacts
import org.lumen.release.catalogue.LiveLists
import org.lumen.release.catalogue.PublicReleases
import org.lumen.release.catalogue.Published
import org.lumen.release.publish.GitHub
import org.lumen.release.publish.HubFailed
import org.lumen.release.publish.HubRelease

/** Everything that the programs of a user ask, as everybody sees it at one moment. */
interface Outside : Published {
    /** Every tag, also one without a release. */
    fun tags(): List<String>
    /** The release that is marked Latest. */
    fun latest(): String
    /** The same as [file], asked at the address that the repository had under its former owner. The systems of the first months have that one inside, and GitHub leads from there to here. */
    fun former(tag: String, name: String): ByteArray?
    /** A file beside the lists of Lumen OS Live, null if there is none. */
    fun list(name: String): ByteArray?
    /** The page of the site with the releases, null if it does not answer. */
    fun site(): String?
    /** Why nobody gets the file [name] of the release [tag] now, null if everybody does. */
    fun stops(tag: String, name: String): String?
    /** Asks for many files at once, because each answer comes from far away. What is wrong is said when somebody needs the file. */
    fun ahead(files: Collection<Pair<String, String>>, ends: Collection<Pair<String, String>> = emptyList()) {}
}

/** The real one. Each thing is asked once, so all answers are of one moment. What the images say about themselves stays in [memory], see [PublicReleases]. */
class PublicOutside(private val hub: GitHub, private val lists: GitHub, memory: Path, private val page: String = PAGE) : Outside {
    private val images = PublicReleases(hub, memory)
    private val out by lazy { hub.releases() }
    private val files = ConcurrentHashMap<Pair<String, String>, Optional<ByteArray>>()
    private val ends = ConcurrentHashMap<Pair<String, String>, Optional<String>>()

    override fun releases(): List<HubRelease> = out
    override fun tags(): List<String> = hub.tags()
    override fun latest(): String = hub.latest().tag
    override fun former(tag: String, name: String): ByteArray? = GitHub(FORMER).file(tag, name)
    override fun list(name: String): ByteArray? = lists.file(LiveLists.TAG, name)
    override fun file(tag: String, name: String): ByteArray? = (tag to name).let { key -> files[key] ?: Optional.ofNullable(hub.file(tag, name)).also { files[key] = it } }.orElse(null)
    override fun source(tag: String, path: String): ByteArray? = hub.source(tag, path)
    override fun look(tag: String, image: String, size: Long, sha256: String): ImageFacts? = images.look(tag, image, size, sha256)

    /** The first byte is enough: GitHub gives it out of its store, behind every redirect that a projector follows too. */
    override fun stops(tag: String, name: String): String? = (tag to name).let { key ->
        ends[key] ?: Optional.ofNullable(try { hub.part(tag, name, 0, 1); null } catch (failed: HubFailed) { failed.message }).also { ends[key] = it }
    }.orElse(null)

    override fun ahead(files: Collection<Pair<String, String>>, ends: Collection<Pair<String, String>>) {
        val asked = files.map { (tag, name) -> Callable<Unit> { runCatching { file(tag, name) } } } + ends.map { (tag, name) -> Callable<Unit> { runCatching { stops(tag, name) } } }
        if (asked.isNotEmpty()) Executors.newFixedThreadPool(AT_ONCE).use { pool -> pool.invokeAll(asked) }
    }

    override fun site(): String? {
        val client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(30)).build()
        for (n in 0..2) {
            Thread.sleep(3000L * n)
            try {
                val answer = client.send(HttpRequest.newBuilder(URI(page)).header("Cache-Control", "no-cache").timeout(Duration.ofMinutes(1)).build(), BodyHandlers.ofString())
                if (answer.statusCode() == 200) return answer.body()
            } catch (_: IOException) { }
        }
        return null
    }

    companion object {
        const val PAGE = "https://lumen-os.net/releases/"
        const val FORMER = "kmuradoff/lumen-os"
        private const val AT_ONCE = 8
    }
}
