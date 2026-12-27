// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.lumen.imageplan.line
import org.lumen.imageplan.readJson
import org.lumen.imageplan.textOrNull
import org.lumen.release.Refused
import org.lumen.release.ReleaseTags
import org.lumen.release.need

/** What of a repository stays: of each line so many stables and so many betas. */
class Shelf(val repository: String, val stables: Int, val betas: Int)

/** A release, and why it stays or goes. */
class Verdict(val shelf: Shelf, val release: HubRelease, val keep: Boolean, val why: String)

/**
 * Which releases stay on GitHub. Everything else goes, drafts too:
 *  - the release marked Latest, and each one whose tag is no version: the update channels and the lists of Lumen OS Live. Projectors and every version of the app read them by a fixed address,
 *  - each one that a live file names, that is the lists of the app and every `update-*.json`, or that a text names in the trees that somebody gives, such as the site,
 *  - of each line, a model or the app itself, the newest stables, the beta that is newer than them and the one before it: a delta begins there, and whoever is one step behind needs it. A
 *    release without a file never counts as one of them.
 *
 * No model is named here. A line is what stands before the version, and for a model every name that its tags ever had.
 */
class Retention(private val tags: ReleaseTags) {
    /** The verdict about each of [releases]. [named] has the tags that something names, with the places. */
    fun decide(shelf: Shelf, releases: List<HubRelease>, latest: String, named: Map<String, Set<String>>): List<Verdict> {
        val keep = HashMap<String, MutableList<String>>()
        fun keep(release: HubRelease, why: String) { keep.getOrPut(release.tag) { mutableListOf() } += why }
        for (release in releases) if (release.tag == latest) keep(release, "Latest")
        val (versions, others) = releases.partition { Version.of(it.tag) != null }
        for (release in others) if (!release.draft) keep(release, if (release.files.any { it.name.matches(CHANNEL) }) "update channel" else "not a version tag")
        for (line in versions.groupBy { line(it.tag) }.values) {
            val sorted = line.filter { !it.draft }.sortedByDescending { Version.of(it.tag)!! }
            val stables = sorted.filter { !it.beta }
            stables.take(shelf.stables).forEachIndexed { n, release -> keep(release, if (n == 0) "newest stable" else "stable before the newest") }
            val betas = sorted.filter { it.beta && it.files.isNotEmpty() && (stables.isEmpty() || Version.of(it.tag)!! > Version.of(stables.first().tag)!!) }
            betas.take(shelf.betas).forEachIndexed { n, release -> keep(release, if (n == 0) "current beta" else "beta before the current") }
        }
        for (release in releases) named[release.tag]?.let { places -> keep(release, "named by ${places.sorted().joinToString(", ").take(200)}") }
        return releases.map { release ->
            val why = keep[release.tag]?.joinToString("; ")
            Verdict(shelf, release, why != null, why ?: if (release.draft) "draft" else if (release.files.isEmpty()) "no files left" else "older than the kept builds")
        }
    }

    /** The line of a version tag: the model that it belongs to, else what stands before the version. */
    fun line(tag: String): String = tags.of(tag)?.let { "model ${it.model.id}" } ?: Version.of(tag)!!.line

    /** The version in a tag, of the app too: `x50-1.0.10-beta5`, `v1.0.14`, `v1.0`. The release itself comes behind its betas. */
    internal class Version private constructor(val line: String, private val numbers: List<Int>) : Comparable<Version> {
        override fun compareTo(other: Version) = numbers.zip(other.numbers).map { (a, b) -> a.compareTo(b) }.firstOrNull { it != 0 } ?: 0

        companion object {
            private val form = Regex("(?:([a-z0-9-]+?)-)?v?(\\d+)[.](\\d+)(?:[.](\\d+))?(?:-([a-z]+)(\\d+))?")
            fun of(tag: String): Version? = form.matchEntire(tag)?.destructured?.let { (line, major, minor, patch, mark, number) ->
                Version(line, listOf(major, minor, patch.ifEmpty { "0" }, if (mark.isEmpty()) "1" else "0", number.ifEmpty { "0" }).map(String::toInt))
            }
        }
    }

    companion object {
        const val OWNER = "Project-Lumen-OS"
        val shelves = listOf(Shelf("lumen-os", 1, 2), Shelf("lumen-installer", 2, 2))
        private val CHANNEL = Regex("update-.*[.]json")
    }
}

/** What names a release: the live files of both repositories, and the texts of some trees. */
class Named {
    private val places = HashMap<Pair<String, String>, MutableSet<String>>()

    /** The tags of [repository], each with the places that name it. */
    fun of(repository: String): Map<String, Set<String>> = places.filterKeys { it.first == repository }.mapKeys { it.key.second }

    fun read(text: String, place: String) {
        for (found in ADDRESS.findAll(text)) found.destructured.let { (repository, tag) -> if ('{' !in tag) places.getOrPut(repository to tag.trimEnd('.')) { sortedSetOf() } += place }
    }

    /**
     * The live [files] by their addresses. A list of the app names a release as `...{version}...` beside the channel file that has the version, so that one is asked. Without it nobody
     * knows which release is meant, and this stops.
     */
    fun read(files: Map<String, JsonElement>) {
        val versions = files.mapNotNull { (address, said) -> (said as? JsonObject)?.takeIf { it.has("version_code") }?.get("version").textOrNull()?.let { address to it } }.toMap()
        for ((address, said) in files) "live ${address.substringAfter("/releases/download/")}".let { place -> read(said.line(), place); templates(said, versions, place) }
    }

    private fun templates(said: JsonElement, versions: Map<String, String>, place: String) {
        if (said is JsonArray) said.forEach { templates(it, versions, place) }
        if (said !is JsonObject) return
        val (release, channel) = listOf("release", "manifest").map { said[it].textOrNull().orEmpty() }
        if ("{version}" in release && channel.isNotEmpty()) {
            val version = versions[channel.substringBefore('?')] ?: throw Refused("$place names $channel, which is no live channel file")
            read(release.replace("{version}", version), "$place ($version)")
        }
        said.asMap().values.forEach { templates(it, versions, place) }
    }

    /** The texts below [tops], without those that one of [but] fits: a copy of the list of all releases names every one of them and must keep none. */
    fun read(tops: List<Path>, but: List<String>) {
        val left = but.map { glob -> Regex(glob.split('*').joinToString(".*") { Regex.escape(it) }) }
        for (top in tops) top.toFile().walkTopDown().onEnter { it.name !in setOf(".git", "node_modules", "__pycache__") }.filter { it.isFile && it.extension in TEXTS && left.none { glob -> glob.matches(it.path) } }.forEach { read(it.readText(), it.path) }
    }

    private companion object {
        val ADDRESS = Regex("(?:Project-Lumen-OS|kmuradoff)/([A-Za-z0-9._-]+)/releases/(?:download|tag)/([A-Za-z0-9._{}-]+)")
        val TEXTS = "md json html txt py sh xml yml yaml toml conf js kt kts java".split(' ').toSet()
    }
}

/** What was saved before releases are deleted: `INDEX.tsv` with repository, tag, file, size and SHA-256 in each line. */
class Archive(text: String) {
    private val rows: Set<List<String>>

    init {
        val lines = text.lines().filter { it.isNotBlank() }.map { it.split('\t') }
        need(lines.firstOrNull() == listOf("repo", "tag", "asset", "size", "sha256") && lines.all { it.size == 5 }) { "the archive has no table with repo, tag, asset, size and sha256" }
        rows = lines.drop(1).toSet()
    }

    /** What is not proven to be saved, null if all of it is: what GitHub says about the release, and every file by its size and its digest. */
    fun lacks(repository: String, release: HubRelease): String? {
        if (rows.none { it[0] == repository && it[1] == release.tag && it[2] == "release.json" }) return "release.json is not saved"
        return release.files.firstNotNullOfOrNull { file ->
            if (file.sha256 == null) "GitHub gives no SHA-256 of ${file.name}" else if (listOf(repository, release.tag, file.name, "${file.size}", file.sha256) !in rows) "${file.name} is not saved with ${file.size} bytes and ${file.sha256.take(12)}" else null
        }
    }
}

/** The step of a person after a release: it shows what would go, and with an [Archive] deletes it. */
class Prune(private val hubs: Map<Shelf, GitHub>, private val retention: Retention, private val say: (String) -> Unit) {
    /** Every JSON file of the releases that are no version, by its address: what the app and the updaters read. */
    private fun live(all: Map<Shelf, List<HubRelease>>): Map<String, JsonElement> = all.flatMap { (shelf, releases) ->
        releases.filter { !it.draft && Retention.Version.of(it.tag) == null }.flatMap { release -> release.files.filter { it.name.endsWith(".json") }.map { file ->
            file.address to readJson(hubs.getValue(shelf).file(release.tag, file.name) ?: throw Refused("${release.tag}/${file.name} cannot be read, and the plan needs every live file"))
        } }
    }.toMap()

    /** The plan of now, with [texts] and without those of them that [but] names. */
    fun plan(texts: List<Path>, but: List<String>): List<Verdict> {
        val all = hubs.mapValues { it.value.releases() }
        val named = Named().apply { read(live(all)); read(texts, but) }
        return all.flatMap { (shelf, releases) -> retention.decide(shelf, releases, hubs.getValue(shelf).latest().tag, named.of(shelf.repository)) }.also(::show)
    }

    private fun show(plan: List<Verdict>) = plan.groupBy { it.shelf }.forEach { (shelf, verdicts) ->
        fun size(of: List<Verdict>) = of.sumOf { one -> one.release.files.sumOf { it.size } } / 1e9
        for (one in verdicts.sortedWith(compareBy({ !it.keep }, { it.release.tag }))) say("%-6s %-16s %-44s %-6s %3d files %7.2f GB  %s".format(if (one.keep) "KEEP" else "DELETE", shelf.repository, one.release.tag,
            if (one.release.draft) "draft" else if (one.release.beta) "beta" else "stable", one.release.files.size, size(listOf(one)), one.why))
        val gone = verdicts.filter { !it.keep }
        say("%s: %d releases, keep %d, delete %d (drafts %d, %.1f GB)".format(shelf.repository, verdicts.size, verdicts.size - gone.size, gone.size, gone.count { it.release.draft }, size(gone)))
    }

    /** Deletes what [plan] lets go, each release with its tag. Nothing goes as long as one of them is not proven to be saved. */
    fun delete(plan: List<Verdict>, archive: Archive) {
        val gone = plan.filter { !it.keep }
        val missing = gone.mapNotNull { one -> archive.lacks(one.shelf.repository, one.release)?.let { "${one.shelf.repository} ${one.release.tag}: $it" } }
        need(missing.isEmpty()) { "${missing.size} releases are not proven to be saved, so nothing is deleted:\n${missing.joinToString("\n")}" }
        for (one in gone) {
            hubs.getValue(one.shelf).delete(one.release)
            say("DELETED ${one.shelf.repository} ${one.release.tag}")
        }
    }

    /** Refuses when an address in a live file does not answer. */
    fun check() {
        val addresses = live(hubs.mapValues { it.value.releases() }).values.flatMap { said -> ADDRESS.findAll(said.line()).map { it.value.trimEnd('.', ',') } }.filter { '{' !in it }.toSortedSet().toList()
        val dead = Executors.newFixedThreadPool(12).use { pool -> pool.invokeAll(addresses.map { Callable { it to answer(it) } }).map { it.get() } }.filter { it.second != 200 }
        for ((address, code) in dead) say("DEAD $code $address")
        say("${addresses.size} addresses in the live files, ${dead.size} of them dead")
        need(dead.isEmpty()) { "${dead.size} addresses in the live files do not answer" }
    }

    private val client by lazy { HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(30)).build() }
    private fun answer(address: String): Int = runCatching { client.send(HttpRequest.newBuilder(URI(address)).timeout(Duration.ofMinutes(1)).HEAD().build(), BodyHandlers.discarding()).statusCode() }.getOrDefault(0)

    private companion object { val ADDRESS = Regex("https://github[.]com/[^\\s\"'<>]+") }
}
