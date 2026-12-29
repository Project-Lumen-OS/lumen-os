// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import com.google.gson.JsonObject
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.pretty
import org.lumen.models.Model
import org.lumen.models.ReleaseVersion
import org.lumen.models.words
import org.lumen.release.REPOSITORY
import org.lumen.release.SUMS
import org.lumen.release.publicAddress

/**
 * What the app Lumen OS Live offers. A projector can take Lumen OS from the app when, and only when, there is a [Row] with a build for its model code. [makers] name a projector
 * that no row fits yet, and [reports] are the addresses of the server that takes the report of a stock system. About the codes in [stay] nobody can say anything now, so their rows stay as
 * they are in the list that is out.
 */
class Catalogue(val serial: Long, val rows: List<Row>, val makers: List<StockSystem>, val reports: List<String> = listOf("https://stats.lumen-os.net/lumen/v1/report"), val stay: Set<String> = emptySet()) {
    /** The rows that the apps of [list] can take. */
    fun rows(list: LiveList): List<Row> = rows.filter(list::takes)

    /** [out] is the list that everybody gets now. */
    fun json(list: LiveList, out: JsonObject? = null): JsonObject = jsonObject(mapOf("schema" to 1, "kind" to "lumen-installer-catalog", "serial" to serial, "releases" to "https://github.com/$REPOSITORY/releases",
        "guide" to "https://github.com/$REPOSITORY/blob/main/docs/install/en.md", "models" to models(list, out), "reports" to reports) +
        if (list == LiveList.THIRD) mapOf("makers" to makers.map { it.json() }) else emptyMap())

    /** The rows of [list], and those that [stay] at the place that they have in [out]. */
    private fun models(list: LiveList, out: JsonObject?): List<JsonObject> {
        val made = rows(list).associate { it.code to it.json(list) }
        val before = staying(out)
        if (before.isEmpty()) return made.values.toList()
        val order = ListChanges.rows(out!!).keys
        return order.mapNotNull { made[it] ?: before[it] } + made.filterKeys { it !in order }.values
    }

    /** What [out] says about the codes that [stay]. */
    fun staying(out: JsonObject?): Map<String, JsonObject> = out?.let(ListChanges::rows).orEmpty().filterKeys { it in stay }

    /** The file, byte for byte as it is signed. */
    fun text(list: LiveList, out: JsonObject? = null): String = json(list, out).pretty(1) + "\n"
}

/**
 * The files of the release `index` of Lumen OS Live, all made at once. An old app refuses its whole file for one row that it does not understand, so each file has only the rows that all
 * of its apps can take. [code] and [stock] are what they accept.
 */
enum class LiveList(val file: String, /** The versions of the app that read it. */ val apps: String, val code: Regex, val stock: Regex) {
    FIRST("catalog.json", "1.0.3", Regex("G[0-9]{4}"), Regex("[vV][0-9]{1,4}([.][0-9]{1,4}){1,4}")),
    SECOND("catalog-v2.json", "1.0.4 to 1.0.14", Regex("[A-Z][0-9]{4}"), FIRST.stock),
    /** These apps know no model and no maker, so each row says how to recognise its projector and how to work with its stock. */
    THIRD("catalog-v3.json", "1.0.15 and later", Regex("[A-Z][A-Z0-9]{3,11}"), Regex("[vV]?[0-9]{1,4}([.][0-9]{1,4}){1,4}"));

    /** The older apps have the stock system of XGIMI in their code, no note, and only the start that every other stock can do. */
    fun takes(row: Row): Boolean = code.matches(row.code) && row.stocks.all { stock.matches(it.version) } && (this == THIRD || row.system == StockSystem.BUILT_IN && row.note.isEmpty() && row.start == null)
}

/** A version of the stock on which Lumen OS Live may start Lumen OS, and whether it may be installed for good from there. */
data class Stock(val version: String, val install: Boolean)
/** A version of the stock on which nothing may be done, and what a user reads about it. */
data class RefusedStock(val version: String, val en: String, val ru: String)

/**
 * What the lists say about one model code. [product] is what the stock calls itself, and another one is a projector with the firmware of a sister. With [checksSettings] the app asks
 * whether the stock has the settings of this code. [certificates] sign its releases, and [controller] is the part that drives its DLP chip.
 */
data class Row(val code: String, val name: String, val board: String, val platform: String, val product: String?, val checksSettings: Boolean, val stocks: List<Stock>, val refused: List<RefusedStock>,
               val certificates: List<String>, val controller: String?, val wayBack: WayBack?, val system: StockSystem, val note: Map<String, String>, val builds: List<Build>, val start: Jump? = null) {
    fun json(list: LiveList): JsonObject = jsonObject(buildMap {
        put("model", code)
        put("name", name)
        put("board", board)
        put("product", product)
        put("config_check", checksSettings)
        put("stock", stocks.map { mapOf("version" to it.version, "install" to it.install) })
        if (refused.isNotEmpty()) put("refused", refused.map { mapOf("version" to it.version, "message" to mapOf("en" to it.en, "ru" to it.ru)) })
        put("certs", certificates)
        put("platform", platform)
        if (controller != null) put("dlp_controller", controller)
        if (wayBack != null) put("restore", wayBack.json())
        if (list == LiveList.THIRD) {
            putAll(system.json(this@Row))
            if (note.isNotEmpty()) put("note", note)
            if (start != null) put("start", start.json())
        }
        put("builds", builds.map(Build::json))
    })
}

/**
 * The start of a trial on a stock that cannot do it: the app starts the [kernels] of the stock, by their digests, once more out of the running one, with a ramdisk that knows /metadata. A kernel [module] does
 * that, with these [args]. The services in [keep] stay until the end, and the partition [metadata] stands in for /metadata. All of it was tried on this projector and is never guessed.
 */
data class Jump(val module: String, val size: Long, val sha256: String, val args: List<String>, val kernels: List<String>, val keep: List<String>, val metadata: String) {
    fun json(): Map<String, Any> = mapOf("route" to ROUTE, "module" to module, "size" to size, "sha256" to sha256, "args" to args, "kernels" to kernels, "keep" to keep, "metadata" to metadata)

    companion object {
        const val ROUTE = "jump"
        /** The largest module that the app loads. */
        private const val LARGEST = 4L shl 20
        private val digest = Regex("[0-9a-f]{64}")
        private val keys = setOf("route", "module", "size", "sha256", "args", "kernels", "keep", "metadata")

        /**
         * What the table `[start]` of [model] says, null for a model whose stock starts a trial itself. The app refuses its whole list, with every other model in it, for a word that it does not
         * understand, so each one has the form here that Catalog.java of the app has for it.
         */
        fun of(model: Model): Jump? {
            if (model.table(Model.START).isEmpty()) return null
            for (key in model.keys(Model.START)) if (key !in keys) model.refuse(Model.START, key, "is no key")
            fun one(key: String, form: Regex) = model.need(Model.START, key).also { if (!form.matches(it)) model.refuse(Model.START, key, "is not $it") }
            fun all(key: String, form: Regex) = words(model.need(Model.START, key)).also { all -> if (all.isEmpty() || all.size > 16 || !all.all(form::matches)) model.refuse(Model.START, key, "is not ${all.joinToString(" ")}") }
            one("route", Regex(ROUTE))
            val size = one("size", Regex("[1-9][0-9]{0,6}")).toLong()
            if (size > LARGEST) model.refuse(Model.START, "size", "is more than $LARGEST")
            return Jump(one("module", Regex("https://github[.]com/$REPOSITORY/releases/download/(?!.*[.]{2})[A-Za-z0-9._-]{1,64}/[A-Za-z0-9._-]{1,64}[.]ko")), size, one("sha256", digest),
                all("args", Regex("[a-z][a-z0-9_]{0,23}=[A-Za-z0-9]{1,24}")), all("kernels", digest), all("keep", Regex("[a-z0-9_.-]{1,40}")), one("metadata", Regex("[a-z][a-z0-9_]{1,31}")))
        }
    }
}

/** How a build gets onto the projector: Lumen OS Live starts it, or a computer wrote it. No release is made for the second way any more, but the app still knows it, and the list keeps the last one of the Play 6. */
enum class Delivery { TRIAL, COMPUTER }

/**
 * A release that the app offers, with the versions of the [stocks] on which it does. [install] says that it can be installed for good out of a trial, and [clears] that its installer then takes
 * away what a finished update of the maker has left.
 */
data class Build(val version: ReleaseVersion, val beta: Boolean, val delivery: Delivery, val tag: String, val image: String, val size: Long, val sha256: String, val install: Boolean, val clears: Boolean, val stocks: List<String>) {
    val channel: String get() = if (beta) "beta" else "stable"
    fun json(): Map<String, Any> = mapOf("version" to "$version", "channel" to channel, "edition" to "nogms", "way" to delivery.name.lowercase(), "image" to publicAddress(tag, image), "size" to size, "sha256" to sha256,
        "sums" to publicAddress(tag, SUMS), "install" to install, "clears_leftovers" to clears, "stock" to stocks)
}
