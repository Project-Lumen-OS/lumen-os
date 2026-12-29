// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.number
import org.lumen.imageplan.readJson
import org.lumen.imageplan.table
import org.lumen.imageplan.text
import org.lumen.imageplan.texts
import org.lumen.models.Model
import org.lumen.models.Models
import org.lumen.models.ReleaseVersion
import org.lumen.models.Slots
import org.lumen.models.Verdict
import org.lumen.release.Certificate
import org.lumen.release.Refused
import org.lumen.release.SUMS
import org.lumen.release.hex
import org.lumen.release.need
import org.lumen.release.offers.Released
import org.lumen.release.offers.Whole
import org.lumen.release.publish.HubRelease
import org.lumen.release.sha256

/** What Lumen OS Live has to know about an image: whether the installer for good is inside, whether a trial finds the sound path, the codecs and the secure video of the stock, and the [models] that it is for. */
data class ImageFacts(val installer: Boolean, val readsStock: Boolean, val models: List<String>)

/** What is out, as everybody sees it. */
interface Published {
    fun releases(): List<HubRelease>
    /** Null if there is no such file. */
    fun file(tag: String, name: String): ByteArray?
    /** A file of the sources that the release [tag] was made of. Null if there was none. */
    fun source(tag: String, path: String): ByteArray? = null
    /** Null if nobody can read the image. */
    fun look(tag: String, image: String, size: Long, sha256: String): ImageFacts?

    /** The file of an update channel at its [address], signed by one of [keys]. Null if there is no such file. */
    fun channel(address: String, keys: List<Certificate>): JsonObject? {
        val (tag, name) = address.split('/').takeLast(2)
        val file = file(tag, name) ?: return null
        val signature = file(tag, "$name.sig")
        need(signature != null && keys.any { it.signed(sha256(file), signature) }) { "$tag/$name has no signature of its model" }
        return readJson(file) as? JsonObject ?: throw Refused("$tag/$name is no table")
    }
}

/**
 * Makes the lists of Lumen OS Live of what is really [published] and of nothing else. The files of the models say where their releases are, which certificates sign them and on which stocks
 * the owner has opened them.
 *
 * A model is offered its stable and a newer beta, see [Released.offered]: the versions that its update channels name, so that a projector never hears two things. A trial starts from the beta,
 * because the apps 1.0.3 to 1.0.5 take the stable one unless their user chooses Beta. So a stable is offered for a trial only on stocks that no beta takes.
 *
 * What a model says for this in its table `[catalog]`:
 *  - `tag`, and `tags_before` for the names that its releases had once, see [Model.slugs],
 *  - `image`, and `images_before` for the name in its releases of Lumen OS Live alone. Nobody is offered an installation out of such a release,
 *  - `beta_manifest` and `stable_manifest`: the files of the two update channels, and `channels_before`: the tags of the releases where older systems still ask for the same files. `latest` is
 *    the one that is marked Latest,
 *  - `updates_from`: the first version that has a channel. The releases before it are offered by themselves,
 *  - `leftovers_cleared_from`: the first version whose installer takes away what a finished update of the maker has left,
 *  - `unread`: the stocks that users have and nobody here has read, see [UnreadStocks],
 *  - `restore_files`, `restore_names` and `restore_stock`, see [WayBack], and `note.<language>`: words that the app shows with the model, always in English too. A list has those of the
 *    sources that its build was made of.
 *
 * And in `[installer]`:
 *  - `status`: supported, or not_yet for a model onto which no way is open,
 *  - `certs`: the certificates that sign its releases, the one in use first. A model without this table has them in `[catalog]`,
 *  - `config_check`: yes if the stock has a folder of settings for each code, and the app has to look for that of the projector,
 *  - `refused_<CODE>_<stock>_en` and `_ru`: what a user reads on a stock that the owner has refused,
 *  - `profile`, `layout` and `blobs_set` are for the installer in the trial.
 *
 * And in `[start]` how a trial is started where the stock cannot do it, see [Jump]. Its module has to be out, with the size and the digest that stand there.
 */
class CatalogueMaker(private val root: Path, private val models: Models, private val published: Published, private val say: (String) -> Unit) {
    private val systems = StockSystem.all(root)

    /** A release and the only stocks that its channel names, null for all. [alone] is one of Lumen OS Live alone. */
    private class Offer(val build: Build, val stocks: List<String>?, val alone: Boolean)

    /** A model whose releases do not fit together stops all of this, or with [others] only itself: its rows stay as they are, and every other model gets what is out for it. [only] names the models that are asked for, null for all: the rows of
     * the others stay too, whatever is out for them. */
    fun make(serial: Long, others: Boolean = false, only: Collection<String>? = null): Catalogue {
        val released = Released.of(models, published.releases())
        val stay = mutableSetOf<String>()
        // The order of the lists that are out: that of the names which the folders had once.
        val rows = models.built.sortedBy { it.knownAs }.mapNotNull { released[it.id] }.flatMap { one ->
            if (only != null && one.model.id !in only) {
                stay += one.model.codes
                return@flatMap emptyList()
            }
            try { rows(one) } catch (refused: Refused) {
                if (!others) throw refused
                say("STAYS ${one.model.codes.joinToString(" ")}: ${refused.message}")
                stay += one.model.codes
                emptyList()
            }
        }
        return Catalogue(serial, rows, systems.values.toList(), stay = stay)
    }

    /** The rows for the codes of one model. */
    internal fun rows(released: Released): List<Row> {
        val model = released.model
        for (key in model.keys(Model.CATALOG)) if (key !in keys && !note.matches(key)) model.refuse(Model.CATALOG, key, "is no key")
        val ways = WayBack.of(model)
        val offers = offers(released)
        val words = notes(model, offers.lastOrNull()?.build?.tag)
        return model.codes.mapNotNull { code ->
            val row = row(model, code, ways[code]) ?: return@mapNotNull null.also { say("$code: the owner has opened no stock of it") }
            // Nobody could install any of these for good.
            val stocks = if (offers.isNotEmpty() && offers.all { it.alone }) row.stocks.map { it.copy(install = false) } else row.stocks
            // The installers that a computer started knew the first code of their model and no other one.
            val builds = offers.filter { it.build.delivery == Delivery.TRIAL || code == model.codes.first() }.map { offer -> offer.build.copy(stocks = stocks.map { it.version }.filter { offer.stocks == null || it in offer.stocks }) }
                .filter { build -> build.stocks.isNotEmpty().also { if (!it) say("$code: ${build.tag} fits none of its stocks") } }
            val offered = trials(code, builds, ownFiles = model.slots != Slots.SINGLE)
            // A stock that the owner has opened after the build is named with the next one. The site shows this list too, and nobody may read that Lumen OS runs where it cannot be started yet.
            val named = stocks.filter { stock -> offered.any { stock.version in it.stocks }.also { if (!it && offered.isNotEmpty()) say("$code: no build is for ${stock.version} yet") } }
            if (named.isEmpty()) return@mapNotNull null.also { say("$code: there is no build, so it is not in the lists") }
            row.copy(stocks = named, refused = row.refused + UnreadStocks.of(model, row.system.maker, named.map { it.version }), note = words, builds = offered, start = row.start.takeIf { offered.any { it.delivery == Delivery.TRIAL } })
        }.also { rows -> rows.firstNotNullOfOrNull { it.start }?.let(::answers) }
    }

    /** The app gets the module of a start from its address and refuses any other bytes. So nobody is offered a start whose module is not out, or is another one. */
    private fun answers(start: Jump) {
        val (tag, name) = start.module.split('/').takeLast(2)
        val module = published.file(tag, name)
        need(module != null) { "$tag/$name is not there, and a trial starts with it" }
        need(module!!.size.toLong() == start.size && sha256(module).hex() == start.sha256) { "$tag/$name has ${module.size} bytes with the digest ${sha256(module).hex()}, and [${Model.START}] names ${start.size} and ${start.sha256}" }
    }

    /** What the files of the model say about one of its codes. Null if the owner has opened no stock of it. */
    internal fun row(model: Model, code: String, wayBack: WayBack? = null): Row? {
        // Two decisions of the owner, and neither follows from the other: `starts` opens a stock for Lumen OS Live, `install` says what may be written for good there.
        val opened = model.release.starts.filter { it.code == code }.map { it.stock }
        if (opened.isEmpty()) return null
        val lines = model.release.install.filter { it.code == code }
        val installs = when (val status = model[Model.INSTALLER, "status"]) {
            "supported" -> lines
            "not_yet", null -> null
            else -> model.refuse(Model.INSTALLER, "status", "is supported or not_yet, not $status")
        }
        val refused = installs.orEmpty().filter { it.verdict == Verdict.REFUSE && it.stock !in opened }.map { line ->
            val (en, ru) = listOf("en", "ru").map { language ->
                val key = "refused_${code}_${line.stock}_$language"
                model.need(Model.INSTALLER, key).also { if (dash.containsMatchIn(it)) model.refuse(Model.INSTALLER, key, "has a long dash or a semicolon") }
            }
            RefusedStock(line.stock, en, ru)
        }
        val checks = model[Model.INSTALLER, "config_check"].also { if (it != null && it != "yes") model.refuse(Model.INSTALLER, "config_check", "is yes or left out, not $it") } != null
        return Row(code, model.nameOf(code), model.device("hardware"), model.device("platform"),
            if (installs == null) null else model.product(code) ?: model.refuse(Model.DEVICE, "model_products", "has no name for the stock of $code"), checks,
            opened.map { stock -> Stock(stock, installs.orEmpty().any { it.stock == stock && it.verdict == Verdict.LIVE }) }, refused,
            model.certificates.map { Files.readString(root.resolve(it)) }, model[Model.DEVICE, "dlp_controller"], wayBack,
            systems[model.vendor] ?: throw IllegalArgumentException("vendors/${model.vendor} has no live.conf, and Lumen OS Live has to know the stock of $code"), emptyMap(), emptyList(), Jump.of(model))
    }

    /**
     * The app shows with a projector what its build cannot do yet. So these words are those that the file of the model had when the build [tag] was made, and not what is true for the next
     * one. Only the lines with the notes are read there: the rest of such a file had other forms once. Without that file the words of today stand in the lists.
     */
    private fun notes(model: Model, tag: String?): Map<String, String> {
        for (key in model.keys(Model.CATALOG)) if (note.matches(key) && model.origin(Model.CATALOG, key) != model.own.file) model.refuse(Model.CATALOG, key, "stands in the file of the model itself, because a build is described by the file that it had")
        val then = tag?.let { published.source(it, model.own.file) }
        val words = if (then == null) model.keys(Model.CATALOG).mapNotNull { key -> note.matchEntire(key)?.let { it.groupValues[1] to model.need(Model.CATALOG, key) } }
            else then.decodeToString().lines().filter { it.trimStart('\'', '"').startsWith("note.") }.map { said -> noted.matchEntire(said.trimEnd())?.destructured?.let { (language, one, other) -> language to one + other } ?: throw Refused("${model.id}: a note of $tag cannot be read: $said") }
        return words.sortedBy { it.first != "en" }.toMap()
    }

    private fun offers(released: Released): List<Offer> {
        val model = released.model
        val keys = model.certificates.map { Certificate(root.resolve(it)) }
        val channels = HashMap<String, JsonObject?>()
        val offered = released.offered { address -> published.channel(address, keys).also { channels[address] = it }?.let { ReleaseVersion.read(it.text("version")) ?: throw Refused("$address offers ${it.text("version")}, which is no version of a release") } }
        val lacks = released.broken.map { it.second }
        for (lack in lacks) say("${model.id}: $lack")
        for (left in offered.halfway - lacks.toSet()) say("${model.id}: $left, so the lists stay at what the channels offer")
        return listOf(offered.stable to Released.STABLE, offered.beta to Released.BETA).mapNotNull { (whole, key) -> whole?.let { offer(model, it, beta = key == Released.BETA, if (it.alone) null else model[Model.CATALOG, key]?.let(channels::get), keys) } }
    }

    /** A release of Lumen OS Live alone has no channel. A projector on which somebody installed it for good would never see an update, so nobody is offered that, whatever the image has inside. */
    private fun offer(model: Model, whole: Whole, beta: Boolean, channel: JsonObject?, keys: List<Certificate>): Offer {
        val (release, image) = whole.release to whole.image
        val sums = signed(release.tag, SUMS, keys)
        val sha256 = sums.decodeToString().lines().mapNotNull(line::matchEntire).filter { it.groupValues[2] == image }.map { it.groupValues[1] }.singleOrNull()
        need(sha256 != null) { "${release.tag}: $SUMS does not name $image once" }
        val size = release.file(image)!!.size
        need(size in 1..LARGEST && size % BLOCK == 0L) { "${release.tag}: $image has $size bytes, and an image has whole blocks and at most $LARGEST" }
        (channel?.get("image") as? JsonObject)?.let { need(it.text("name") == image && it.number("size") == size && it.text("sha256") == sha256) { "${model.id}: the image of the channel is not the $image of ${release.tag}" } }

        // A projector without another half got its releases from an installer on a computer once, which lies among their files. One without it is started by the app.
        val delivery = if (model.slots == Slots.SINGLE && release.files.any { it.name.endsWith("-installer.zip") }) Delivery.COMPUTER else Delivery.TRIAL
        val install = delivery == Delivery.TRIAL && !whole.alone && published.look(release.tag, image, size, sha256!!)?.installer == true
        val since = model[Model.CATALOG, "leftovers_cleared_from"]?.let { ReleaseVersion.read(it) ?: model.refuse(Model.CATALOG, "leftovers_cleared_from", "is a version, not $it") }
        return Offer(Build(whole.version, beta, delivery, release.tag, image, size, sha256!!, install, install && since != null && whole.version >= since, emptyList()),
            channel?.table("requires")?.texts("vendor_incremental"), whole.alone)
    }

    /** The file [name] of the release [tag], signed by one of [keys]. */
    private fun signed(tag: String, name: String, keys: List<Certificate>): ByteArray {
        val (file, signature) = listOf(name, "$name.sig").map { published.file(tag, it) }
        need(file != null && signature != null && keys.any { it.signed(sha256(file), signature) }) { "$tag/$name is not there or has no signature of its model" }
        return file!!
    }

    /** The [builds] that the app gets for [code]. */
    internal fun trials(code: String, builds: List<Build>, ownFiles: Boolean = true): List<Build> {
        val taken = builds.filter { it.beta && it.delivery == Delivery.TRIAL }.flatMap { it.stocks }.toSet()
        return builds.map { build -> if (build.beta) build else build.copy(stocks = build.stocks - taken).also { if (it.stocks != build.stocks) say("$code: a trial starts from the beta, and ${build.tag} is ${if (it.stocks.isEmpty()) "for no stock" else "only for ${it.stocks.joinToString(" ")}"}") } }
            .filter { it.stocks.isNotEmpty() && (it.delivery == Delivery.COMPUTER || isFor(code, it, ownFiles)) }
    }

    /** In a trial the image finds the files of the stock only if it is made for this code, and with a reader of them unless the vendor partition has all of them ([ownFiles] is false). So a code that is written down before its first image gets no row of an older one. */
    private fun isFor(code: String, build: Build, ownFiles: Boolean): Boolean {
        val facts = published.look(build.tag, build.image, build.size, build.sha256)
        need(facts != null) { "${build.tag}/${build.image} cannot be read, so nobody can tell what its trial gets" }
        need(facts!!.readsStock || !ownFiles) { "$code: a trial of ${build.tag} does not read the files of the stock. It would run without the sound path, the codecs and the secure video" }
        return (code in facts.models).also { if (!it) say("$code: ${build.tag} is an image for ${facts.models.joinToString(" ").ifEmpty { "no model" }}") }
    }

    companion object {
        const val BLOCK = 4096
        const val LARGEST = 4L shl 30
        private val note = Regex("note[.]([a-z]{2}(?:-r[A-Z]{2})?)")
        /** A note as it stands in a TOML file: a text on one line without an escape. */
        private val noted = Regex("['\"]${note.pattern}['\"] *= *(?:'([^']*)'|\"([^\"\\\\]*)\")")
        private val keys = setOf("tag", "tags_before", "image", "images_before", "certs", Released.STABLE, Released.BETA, "channels_before", Released.UPDATES_FROM, "leftovers_cleared_from", UnreadStocks.KEY, "restore_files", "restore_names", "restore_stock")
        private val dash = Regex("[\u2014\u2013;]")
        private val line = Regex("([0-9a-f]{64}) [ *](\\S+)")
    }
}
