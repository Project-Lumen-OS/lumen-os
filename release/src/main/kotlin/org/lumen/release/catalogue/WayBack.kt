// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import org.lumen.models.Json
import org.lumen.models.Model
import org.lumen.models.words
import org.lumen.release.stockOrder

/** The official [version] that the [stock] of a projector goes back with. */
data class OfficialFile(val stock: String, val version: String, val size: Long, val url: String)

/**
 * The way back to the system of XGIMI: the name [stick] that the recovery wants of the file on a USB stick, and the file for each stock. It is in the table `[catalog]` of the model:
 *
 *  - `restore_file` is `NAME CODE:NAME ...`: the first name is that of every code without one of its own, because XGIMI builds some codes on a line of their own,
 *  - `restore_files` are `VERSION:SIZE:ADDRESS` on the server of XGIMI, which ends in one of these names,
 *  - `restore_stock` is `CODE:STOCK>VERSION,STOCK>VERSION ...`.
 *
 * The stick may refuse a file that is older than the firmware of the projector, because it compares the times of the two builds. So a stock goes back with its own version, or with a newer
 * one if its own has no file, and the address has to name the version and the time, which have to grow together: else the number says nothing about what the stick takes.
 */
data class WayBack(val stick: String, val files: List<OfficialFile>) {
    fun json(): Json.Table = Json.table("file" to stick, "files" to files.map { Json.table("stock" to it.stock, "version" to it.version, "size" to it.size, "url" to it.url) })

    private class Built(val version: String, val size: Long, val url: String, val stick: String, val time: String)

    companion object {
        const val SERVER = "https://product-library.static.xgimi.com/firmware/"
        /** No file of XGIMI is larger. */
        const val LARGEST = 8L shl 30
        val stickName = Regex("XGIMI_[A-Z0-9_]{1,48}[.]bin")
        val version = Regex("[vV][0-9]{1,4}(?:[.][0-9]{1,4}){1,4}")
        private val address = Regex("[A-Za-z0-9._~/:-]{1,300}")
        private const val NAME = "restore_file"
        private const val FILES = "restore_files"
        private const val STOCKS = "restore_stock"

        /** An address on the server of XGIMI that ends in [stick]. The projector takes no other one. */
        fun isOfficial(url: String, stick: String) = url.startsWith(SERVER) && url.endsWith("/$stick") && ".." !in url && address.matches(url)

        /** That of each code of [model] that has one. */
        fun of(model: Model): Map<String, WayBack> {
            val said = listOf(NAME, FILES, STOCKS).associateWith { words(model[Model.CATALOG, it].orEmpty()) }
            if (said.values.all { it.isEmpty() }) return emptyMap()
            said.entries.firstOrNull { it.value.isEmpty() }?.let { model.refuse(Model.CATALOG, it.key, "is missing. The way back needs ${said.keys.joinToString(", ")}") }
            val sticks = sticks(model, said.getValue(NAME))
            val files = files(model, said.getValue(FILES), sticks.values.toSet())
            val rows = said.getValue(STOCKS).map { it.substringBefore(':') to it.substringAfter(':', "") }
            rows.groupBy { it.first }.entries.firstOrNull { it.key !in model.codes || it.value.size > 1 }?.let { model.refuse(Model.CATALOG, STOCKS, "has ${it.key}, which is no code of this model or is there twice") }
            return rows.associate { (code, pairs) -> code to WayBack(sticks.getValue(code), stocks(model, code, pairs, files.filterValues { it.stick == sticks[code] })) }
        }

        private fun sticks(model: Model, said: List<String>): Map<String, String> {
            fun wrong(word: String): Nothing = model.refuse(Model.CATALOG, NAME, "has $word, and it is the name for the stick, and CODE:NAME for a code with another one")
            val first = said.first().also { if (!stickName.matches(it)) wrong(it) }
            val own = HashMap<String, String>()
            for (word in said.drop(1)) {
                val (code, name) = word.split(':').takeIf { it.size == 2 } ?: wrong(word)
                if (code !in model.codes || !stickName.matches(name) || name == first || own.put(code, name) != null) wrong(word)
            }
            return model.codes.associateWith { own[it] ?: first }
        }

        private fun files(model: Model, said: List<String>, sticks: Set<String>): Map<String, Built> {
            val files = said.map { item ->
                fun wrong(why: String): Nothing = model.refuse(Model.CATALOG, FILES, "$why: $item")
                val (named, size, url) = item.split(':', limit = 3).takeIf { it.size == 3 && version.matches(it[0]) } ?: wrong("has VERSION:SIZE:ADDRESS")
                val stick = url.substringAfterLast('/')
                val bytes = size.toLongOrNull()?.takeIf { it in 1..LARGEST } ?: wrong("needs the size")
                if (stick !in sticks || !isOfficial(url, stick)) wrong("has ${sticks.joinToString(" or ")} on the server of XGIMI")
                val number = named.lowercase()
                Built(number, bytes, url, stick, Regex("_${Regex.escape(number.drop(1))}_([0-9]{8}-[0-9]{6})/[^/]+$").find(url)?.groupValues?.get(1) ?: wrong("has an address that does not name this version and its time"))
            }
            files.groupBy { it.version }.values.firstOrNull { it.size > 1 }?.let { model.refuse(Model.CATALOG, FILES, "has ${it[0].version} twice") }
            for (line in files.groupBy { it.stick }.values) if (line.sortedWith(compareBy(stockOrder) { it.version }).zipWithNext().any { (a, b) -> a.time > b.time }) model.refuse(Model.CATALOG, FILES, "has a higher version that was built earlier, so its number says nothing about the stick")
            return files.associateBy { it.version }
        }

        private fun stocks(model: Model, code: String, pairs: String, files: Map<String, Built>): List<OfficialFile> = pairs.split(',').map { pair ->
            fun wrong(why: String): Nothing = model.refuse(Model.CATALOG, STOCKS, "$code $pair: $why")
            val (stock, version) = pair.lowercase().split('>').takeIf { it.size == 2 } ?: wrong("it is STOCK>VERSION")
            val file = files[version] ?: wrong("there is no file of this version with its name")
            if (stock !in model.stocks) wrong("the model has no such stock")
            if (stockOrder.compare(version, stock) < 0) wrong("the file is older than the stock, and the stick may refuse it")
            if (version != stock && stock in files) wrong("the stock has its own file")
            OfficialFile(stock, version, file.size, file.url)
        }.also { all -> if (all.distinctBy { it.stock }.size != all.size) model.refuse(Model.CATALOG, STOCKS, "$code has a stock twice") }
    }
}
