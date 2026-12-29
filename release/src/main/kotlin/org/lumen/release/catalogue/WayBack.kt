// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import org.lumen.models.Model
import org.lumen.models.words
import org.lumen.release.stockOrder

/** The official [version] that the [stock] of a projector goes back with. */
data class OfficialFile(val stock: String, val version: String, val size: Long, val url: String)

/**
 * The way back to the system of XGIMI: the name [stick] that the recovery wants of the file on a USB stick, and the file for each stock. It is in the table `[catalog]` of the model:
 *
 *  - `restore_files` are `VERSION:SIZE:ADDRESS` on the server of XGIMI, all of them with the name that the stick wants,
 *  - `restore_names` are `CODE:NAME,CODE:NAME` for the codes whose boot loader looks for another name on the stick. The files with that name are theirs alone,
 *  - `restore_stock` says which stock goes back with which one, where that is not its own version, see [Model.waysBack].
 *
 * The stick may refuse a file that is older than the firmware of the projector, because it compares the times of the two builds. So a stock goes back with its own version, or with a newer
 * one if its own has no file, and the address has to name the version and the time, which have to grow together: else the number says nothing about what the stick takes.
 */
data class WayBack(val stick: String, val files: List<OfficialFile>) {
    fun json(): Map<String, Any> = mapOf("file" to stick, "files" to files.map { mapOf("stock" to it.stock, "version" to it.version, "size" to it.size, "url" to it.url) })

    private class Built(val version: String, val size: Long, val url: String, val time: String)

    companion object {
        const val SERVER = "https://product-library.static.xgimi.com/firmware/"
        /** No file of XGIMI is larger. */
        const val LARGEST = 8L shl 30
        val stickName = Regex("XGIMI_[A-Z0-9_]{1,48}[.]bin")
        val version = Regex("[vV][0-9]{1,4}(?:[.][0-9]{1,4}){1,4}")
        private val address = Regex("[A-Za-z0-9._~/:-]{1,300}")
        private const val FILES = "restore_files"
        private const val STOCKS = "restore_stock"
        private const val NAMES = "restore_names"

        /** An address on the server of XGIMI that ends in [stick]. The projector takes no other one. */
        fun isOfficial(url: String, stick: String) = url.startsWith(SERVER) && url.endsWith("/$stick") && ".." !in url && address.matches(url)

        /** That of each code of [model] that has one. */
        fun of(model: Model): Map<String, WayBack> {
            val said = words(model[Model.CATALOG, FILES].orEmpty())
            if (said.isEmpty()) return emptyMap<String, WayBack>().also { if (model[Model.CATALOG, STOCKS] != null) model.refuse(Model.CATALOG, STOCKS, "has ways back, and there is no file in $FILES") }
            val own = model.byCode(Model.CATALOG, NAMES)
            val sticks = said.groupBy { it.substringAfterLast('/') }
            (own.values - sticks.keys).firstOrNull()?.let { model.refuse(Model.CATALOG, NAMES, "has $it, and no file in $FILES has that name") }
            val main = (sticks.keys - own.values.toSet()).singleOrNull() ?: model.refuse(Model.CATALOG, FILES, "has addresses that do not all end in one name for the stick")
            val files = sticks.mapValues { (stick, items) -> if (stickName.matches(stick)) files(model, items, stick) else model.refuse(Model.CATALOG, FILES, "has $stick, which is no name for the stick") }
            val rows = words(model.waysBack).map { it.substringBefore(':') to it.substringAfter(':', "") }.ifEmpty { model.refuse(Model.CATALOG, FILES, "has a file for no stock of this model") }
            rows.groupBy { it.first }.entries.firstOrNull { it.key !in model.codes || it.value.size > 1 }?.let { model.refuse(Model.CATALOG, STOCKS, "has ${it.key}, which is no code of this model or is there twice") }
            return rows.associate { (code, pairs) -> (own[code] ?: main).let { stick -> code to WayBack(stick, stocks(model, code, pairs, files.getValue(stick))) } }
        }

        private fun files(model: Model, said: List<String>, stick: String): Map<String, Built> {
            val files = said.map { item ->
                fun wrong(why: String): Nothing = model.refuse(Model.CATALOG, FILES, "$why: $item")
                val (named, size, url) = item.split(':', limit = 3).takeIf { it.size == 3 && version.matches(it[0]) } ?: wrong("has VERSION:SIZE:ADDRESS")
                val bytes = size.toLongOrNull()?.takeIf { it in 1..LARGEST } ?: wrong("needs the size")
                if (!isOfficial(url, stick)) wrong("has $stick on the server of XGIMI")
                val number = named.lowercase()
                Built(number, bytes, url, Regex("_${Regex.escape(number.drop(1))}_([0-9]{8}-[0-9]{6})/[^/]+$").find(url)?.groupValues?.get(1) ?: wrong("has an address that does not name this version and its time"))
            }
            files.groupBy { it.version }.values.firstOrNull { it.size > 1 }?.let { model.refuse(Model.CATALOG, FILES, "has ${it[0].version} twice") }
            if (files.sortedWith(compareBy(stockOrder) { it.version }).zipWithNext().any { (a, b) -> a.time > b.time }) model.refuse(Model.CATALOG, FILES, "has a higher version that was built earlier, so its number says nothing about the stick")
            return files.associateBy { it.version }
        }

        private fun stocks(model: Model, code: String, pairs: String, files: Map<String, Built>): List<OfficialFile> = pairs.split(',').map { pair ->
            fun wrong(why: String): Nothing = model.refuse(Model.CATALOG, STOCKS, "$code $pair: $why")
            val (stock, version) = pair.lowercase().split('>').takeIf { it.size == 2 } ?: wrong("it is STOCK>VERSION")
            val file = files[version] ?: wrong("there is no file of this version")
            if (stock !in model.stocks) wrong("the model has no such stock")
            if (stockOrder.compare(version, stock) < 0) wrong("the file is older than the stock, and the stick may refuse it")
            if (version != stock && stock in files) wrong("the stock has its own file")
            OfficialFile(stock, version, file.size, file.url)
        }.also { all -> if (all.distinctBy { it.stock }.size != all.size) model.refuse(Model.CATALOG, STOCKS, "$code has a stock twice") }
    }
}
