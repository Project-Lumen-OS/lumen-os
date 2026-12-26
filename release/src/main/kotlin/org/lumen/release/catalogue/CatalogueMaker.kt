// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.models.Json
import org.lumen.models.Model
import org.lumen.models.Models
import org.lumen.models.ReleaseVersion
import org.lumen.models.Slots
import org.lumen.models.Verdict
import org.lumen.models.words
import org.lumen.release.Certificate
import org.lumen.release.ReleaseTags
import org.lumen.release.SUMS
import org.lumen.release.need
import org.lumen.release.publish.HubRelease
import org.lumen.release.sha256

/** What Lumen OS Live has to know about an image: whether the installer for good is inside, whether a trial finds the sound path, the codecs and the secure video of the stock, and the [models] that it is for. */
data class ImageFacts(val installer: Boolean, val readsStock: Boolean, val models: List<String>)

/** What is out, as everybody sees it. */
interface Published {
    fun releases(): List<HubRelease>
    /** Null if there is no such file. */
    fun file(tag: String, name: String): ByteArray?
    /** Null if nobody can read the image. */
    fun look(tag: String, image: String, size: Long, sha256: String): ImageFacts?
}

/**
 * Makes the lists of Lumen OS Live of what is really [published] and of nothing else. The files of the models say where their releases are, which certificates sign them and on which stocks
 * the owner has opened them.
 *
 * A model is offered its newest beta and its newest stable. A release counts only with its image and the signed sums, and the update channel has to name the same version: else a
 * projector would hear two things, and all of this stops. A trial starts from the newest beta, because the apps 1.0.3 to 1.0.5 take the stable one unless their user chooses Beta. So a
 * stable is offered for a trial only on stocks that no beta takes.
 *
 * What a model says for this in its table `[catalog]`:
 *  - `tag`, and `tags_before` for the names that its releases had once, see [Model.slugs],
 *  - `image`, and `images_before` for the name in its releases of Lumen OS Live alone. Nobody is offered an installation out of such a release,
 *  - `beta_manifest` and `stable_manifest`: the files of the two update channels,
 *  - `leftovers_cleared_from`: the first version whose installer takes away what a finished update of the maker has left,
 *  - `restore_file`, `restore_files` and `restore_stock`, see [WayBack], and `note.<language>`: words that the app shows with the model, always in English too.
 *
 * And in `[installer]`:
 *  - `status`: supported, or not_yet for a model onto which no way is open,
 *  - `certs`: the certificates that sign its releases, the one in use first. A model without this table has them in `[catalog]`,
 *  - `config_check`: yes if the stock has a folder of settings for each code, and the app has to look for that of the projector,
 *  - `refused_<CODE>_<stock>_en` and `_ru`: what a user reads on a stock that the owner has refused,
 *  - `profile`, `layout` and `blobs_set` are for the installer in the trial.
 */
class CatalogueMaker(private val root: Path, private val models: Models, private val published: Published, private val say: (String) -> Unit) {
    private val systems = StockSystem.all(root)

    /** A release and the only stocks that its channel names, null for all. [alone] is one of Lumen OS Live alone. */
    private class Offer(val build: Build, val stocks: List<String>?, val alone: Boolean)

    fun make(serial: Long): Catalogue {
        val releases = published.releases().filter { !it.draft }
        val tags = ReleaseTags(models.built)
        // The order of the lists that are out: that of the names which the folders had once.
        return Catalogue(serial, models.built.filter { it[Model.CATALOG, "tag"] != null }.sortedBy { it.knownAs }.flatMap { model -> rows(model, releases.mapNotNull { release -> tags.of(release.tag)?.takeIf { it.model == model }?.let { it.version to release } }) },
            systems.values.toList())
    }

    private fun rows(model: Model, releases: List<Pair<ReleaseVersion, HubRelease>>): List<Row> {
        for (key in model.keys(Model.CATALOG)) if (key !in keys && !note.matches(key)) model.refuse(Model.CATALOG, key, "is no key")
        val ways = WayBack.of(model)
        val offers = offers(model, releases)
        return model.codes.mapNotNull { code ->
            val row = row(model, code, ways[code]) ?: return@mapNotNull null.also { say("$code: the owner has opened no stock of it") }
            // Nobody could install any of these for good.
            val stocks = if (offers.isNotEmpty() && offers.all { it.alone }) row.stocks.map { it.copy(install = false) } else row.stocks
            val builds = offers.map { offer -> offer.build.copy(stocks = stocks.map { it.version }.filter { offer.stocks == null || it in offer.stocks }) }
                .filter { build -> build.stocks.isNotEmpty().also { if (!it) say("$code: ${build.tag} fits none of its stocks") } }
            row.copy(stocks = stocks, builds = trials(code, builds)).takeIf { it.builds.isNotEmpty() } ?: null.also { say("$code: there is no build, so it is not in the lists") }
        }
    }

    /** What the files of the model say about one of its codes. Null if the owner has opened no stock of it. */
    private fun row(model: Model, code: String, wayBack: WayBack?): Row? {
        val installs = when (val status = model[Model.INSTALLER, "status"]) {
            "supported" -> model.release.install.filter { it.code == code }
            "not_yet", null -> null
            else -> model.refuse(Model.INSTALLER, "status", "is supported or not_yet, not $status")
        }
        if (installs != null && installs.all { it.verdict == Verdict.REFUSE }) return null
        val refused = installs.orEmpty().filter { it.verdict == Verdict.REFUSE }.map { line ->
            val (en, ru) = listOf("en", "ru").map { language ->
                val key = "refused_${code}_${line.stock}_$language"
                model.need(Model.INSTALLER, key).also { if (dash.containsMatchIn(it)) model.refuse(Model.INSTALLER, key, "has a long dash or a semicolon") }
            }
            RefusedStock(line.stock, en, ru)
        }
        val checks = model[Model.INSTALLER, "config_check"].also { if (it != null && it != "yes") model.refuse(Model.INSTALLER, "config_check", "is yes or left out, not $it") } != null
        val notes = model.keys(Model.CATALOG).mapNotNull { key -> note.matchEntire(key)?.let { it.groupValues[1] to model.need(Model.CATALOG, key) } }.sortedBy { it.first != "en" }
        return Row(code, model.nameOf(code), model.device("hardware"), model.device("platform"),
            if (installs == null) null else model.product(code) ?: model.refuse(Model.DEVICE, "model_products", "has no name for the stock of $code"), checks,
            installs?.filter { it.verdict != Verdict.REFUSE }?.map { Stock(it.stock, it.verdict == Verdict.LIVE) } ?: model.stocks.map { Stock(it, false) }, refused,
            model.certificates.map { Files.readString(root.resolve(it)) }, model[Model.DEVICE, "dlp_controller"], wayBack,
            systems[model.vendor] ?: throw IllegalArgumentException("vendors/${model.vendor} has no live.conf, and Lumen OS Live has to know the stock of $code"), notes.toMap(), emptyList())
    }

    private fun offers(model: Model, releases: List<Pair<ReleaseVersion, HubRelease>>): List<Offer> {
        val pattern = model.need(Model.CATALOG, "image")
        val keys = model.certificates.map { Certificate(root.resolve(it)) }
        val whole = releases.mapNotNull { (version, release) ->
            fun named(name: String) = name.replace("{version}", "$version")
            // A release from before its model had updates has the image under an older name.
            val image = (listOf(pattern) + words(model[Model.CATALOG, "images_before"].orEmpty())).map(::named).firstOrNull { release.file(it) != null }
            if (image == null || release.file(SUMS) == null || release.file("$SUMS.sig") == null) null.also { say("${model.id}: ${release.tag} has no ${named(pattern)} with its signed sums, so it is no build") }
            else Triple(version, release, image)
        }
        val (betas, stables) = whole.partition { it.second.beta }.toList().map { all -> all.maxByOrNull { it.first } }
        return listOfNotNull(stables, betas?.takeIf { stables == null || it.first > stables.first }).map { (version, release, image) -> offer(model, version, release, image, image != pattern.replace("{version}", "$version"), keys) }
    }

    /** With [alone] the release has no channel. A projector on which somebody installed it for good would never see an update, so nobody is offered that, whatever the image has inside. */
    private fun offer(model: Model, version: ReleaseVersion, release: HubRelease, image: String, alone: Boolean, keys: List<Certificate>): Offer {
        val channel = if (alone) null else model[Model.CATALOG, if (release.beta) "beta_manifest" else "stable_manifest"]?.let { channel(model, it, keys) }
        if (channel != null) need(channel.text("version") == "$version") { "${model.id}: the channel names ${channel.text("version")}, and the newest release is ${release.tag}. The channel comes first" }
        val sums = signed(release.tag, SUMS, keys)
        val sha256 = sums.decodeToString().lines().mapNotNull(line::matchEntire).filter { it.groupValues[2] == image }.map { it.groupValues[1] }.singleOrNull()
        need(sha256 != null) { "${release.tag}: $SUMS does not name $image once" }
        val size = release.file(image)!!.size
        need(size in 1..LARGEST && size % BLOCK == 0L) { "${release.tag}: $image has $size bytes, and an image has whole blocks and at most $LARGEST" }
        (channel?.get("image") as? Json.Table)?.let { need(it.text("name") == image && it.number("size") == size && it.text("sha256") == sha256) { "${model.id}: the image of the channel is not the $image of ${release.tag}" } }

        val delivery = if (model.slots == Slots.SINGLE) Delivery.COMPUTER else Delivery.TRIAL
        val install = delivery == Delivery.TRIAL && !alone && published.look(release.tag, image, size, sha256!!)?.installer == true
        val since = model[Model.CATALOG, "leftovers_cleared_from"]?.let { ReleaseVersion.read(it) ?: model.refuse(Model.CATALOG, "leftovers_cleared_from", "is a version, not $it") }
        return Offer(Build(version, release.beta, delivery, release.tag, image, size, sha256!!, install, install && since != null && version >= since, emptyList()),
            channel?.table("requires")?.row("vendor_incremental")?.map { (it as Json.Text).of }, alone)
    }

    private fun channel(model: Model, address: String, keys: List<Certificate>): Json.Table {
        val (tag, name) = address.split('/').takeLast(2)
        return Json.parse(signed(tag, name, keys)) as? Json.Table ?: model.refuse(Model.CATALOG, "tag", "has the channel $address, which is no table")
    }

    /** The file [name] of the release [tag], signed by one of [keys]. */
    private fun signed(tag: String, name: String, keys: List<Certificate>): ByteArray {
        val (file, signature) = listOf(name, "$name.sig").map { published.file(tag, it) }
        need(file != null && signature != null && keys.any { it.signed(sha256(file), signature) }) { "$tag/$name is not there or has no signature of its model" }
        return file!!
    }

    /** The [builds] that the app gets for [code]. */
    internal fun trials(code: String, builds: List<Build>): List<Build> {
        val taken = builds.filter { it.beta && it.delivery == Delivery.TRIAL }.flatMap { it.stocks }.toSet()
        return builds.map { build -> if (build.beta) build else build.copy(stocks = build.stocks - taken).also { if (it.stocks != build.stocks) say("$code: a trial starts from the beta, and ${build.tag} is ${if (it.stocks.isEmpty()) "for no stock" else "only for ${it.stocks.joinToString(" ")}"}") } }
            .filter { it.stocks.isNotEmpty() && (it.delivery == Delivery.COMPUTER || isFor(code, it)) }
    }

    /** In a trial the image finds the files of the stock only if it is made for this code. So a code that is written down before its first image gets no row of an older one. */
    private fun isFor(code: String, build: Build): Boolean {
        val facts = published.look(build.tag, build.image, build.size, build.sha256)
        need(facts != null) { "${build.tag}/${build.image} cannot be read, so nobody can tell what its trial gets" }
        need(facts!!.readsStock) { "$code: a trial of ${build.tag} does not read the files of the stock. It would run without the sound path, the codecs and the secure video" }
        return (code in facts.models).also { if (!it) say("$code: ${build.tag} is an image for ${facts.models.joinToString(" ").ifEmpty { "no model" }}") }
    }

    companion object {
        const val BLOCK = 4096
        const val LARGEST = 4L shl 30
        private val note = Regex("note[.]([a-z]{2}(?:-r[A-Z]{2})?)")
        private val keys = setOf("tag", "tags_before", "image", "images_before", "certs", "stable_manifest", "beta_manifest", "leftovers_cleared_from", "restore_file", "restore_files", "restore_stock")
        private val dash = Regex("[\u2014\u2013;]")
        private val line = Regex("([0-9a-f]{64}) [ *](\\S+)")
    }
}
