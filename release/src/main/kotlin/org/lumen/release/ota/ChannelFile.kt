// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import org.lumen.models.Json
import org.lumen.models.Verdict
import org.lumen.release.Channel
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.need
import org.lumen.release.publicAddress

/**
 * What a channel offers, the file that installed systems and Lumen OS Live ask for. The updater of every projector reads it, and one that has been out for a year reads the one of tomorrow, so
 * nothing here changes its name or its meaning. The signature over exactly these bytes comes from the computer with the keys.
 */
class ChannelFile(private val rules: UpdateRules, private val image: UpdateImage, /** The day of the build in seconds, as the package says it. */ private val built: Long, private val news: Json.Table, private val now: Instant = Instant.now(),
    /** The number by which an installed system finds it newer. In a release it is that of the image. */ private val offered: Int = image.code) {
    private val facts = rules.facts

    init { need(image.name == facts.name) { "the image is ${image.name}, and the release ${facts.name}" } }

    private fun head(channel: Channel, first: Int, codecs: List<String>) = Json.table(
        "schema" to 1, "device" to facts.wire, "channel" to channel.name, "published_utc" to now.epochSecond, "version" to facts.name, "version_code" to offered, "build_utc" to built, "build_id" to image.build,
        "requires" to Json.table("vendor_incremental" to rules.model.stocks, "min_version_code" to first, "blobs_set" to codecs))

    /** For the updater of an installed system: the package, which installs exactly the image. */
    fun packages(channel: Channel, whole: FinishedPackage): Json.Table {
        rules.requireOpen(channel.name)
        // The image reads its own channel. Packages for it stand in that one and in those of a beta, and those of an image for tests never in the one for everybody.
        need(channel.name == image.channel || channel in facts.channels) { "the image reads the channel ${image.channel}, and its package is no offer of ${channel.name}" }
        need(whole.from == null) { "a channel begins with a whole package" }
        whole.hold(rules, image.content)
        need("en" in news.of) { "the news of the release have no English text" }
        return Json.Table(head(channel, rules.firstCode, image.codecs).of + Json.table("changelog" to news, "packages" to listOf(whole.row(facts.tag))).of)
    }

    /**
     * For Lumen OS Live: the image itself, on the stocks that it starts on. [live] is what the channel says now, null for the first offer of the model. Whether the app may install for good is a
     * decision that stays as it is there.
     */
    internal fun image(channel: Channel, tree: ImageTree, live: Json.Table?): Json.Table {
        val codecs = UpdateRules.codecs(tree)
        need(codecs.isNotEmpty()) { "the image names no set of codec files, so the installer cannot know which it may take" }
        val code = rules.model.codes.first()
        if (live != null) {
            val said = listOf("device", "channel", "model").map { live.text(it) }
            need(said == listOf(facts.wire, channel.name, code)) { "${channel.file} is out for ${said.joinToString(" ")}" }
            need(live.number("version_code") < image.code) { "${channel.file} offers ${live.text("version")} already" }
        }
        val trial = live?.flag("trial_only") ?: rules.model.release.install.none { it.code == code && it.verdict == Verdict.LIVE }
        for (language in listOf("en", "ru")) need(language in news.of) { "the news of the release have no text in $language" }
        return Json.Table(head(channel, 0, codecs).of + Json.table("model" to code, "trial_only" to trial,
            "image" to Json.table("name" to facts.image, "size" to image.content.size, "sha256" to image.content.sha256, "url" to publicAddress(facts.tag, facts.image)),
            "changelog" to Json.table("en" to news["en"], "ru" to news["ru"]), "packages" to emptyList<Json>()).of)
    }

    companion object {
        private const val DELTAS = "incremental"

        /** What a channel says with one more package that starts from an older build. An updater takes it only if it runs exactly that build, and the whole one if anything goes wrong. */
        fun with(said: Json.Table, delta: FinishedPackage, facts: ReleaseFacts.Updates): Json.Table {
            val from = delta.from ?: throw Refused("${delta.file.fileName} is a whole package")
            need(said.text("version") == "${facts.version}" && said.number("version_code") > from.code && said.row("packages").isNotEmpty()) { "the channel offers ${said.text("version")}, which is not what ${delta.file.fileName} makes" }
            val others = (said[DELTAS] as? Json.Row)?.of.orEmpty().filter { (it as Json.Table).text("from_build_id") != from.id }
            return Json.Table(said.of + (DELTAS to Json.Row(others + delta.row(facts.tag))))
        }

        fun news(file: Path): Json.Table = Json.parse(Files.readAllBytes(file)) as? Json.Table ?: throw Refused("$file has no texts")
        fun write(said: Json.Table, file: Path) { Files.createDirectories(file.parent); Files.writeString(file, said.pretty(2) + "\n") }
    }
}
