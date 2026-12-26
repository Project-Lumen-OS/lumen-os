// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.models.Json
import org.lumen.models.words

/**
 * How Lumen OS Live recognises the projectors of a [maker] and works with their stock system, vendors/<vendor>/live.conf: the properties of which any one names the model code, the
 * property with the version, the way to a command as root, the property with the name of the product, and the file that only a stock for the code `{code}` has.
 */
data class StockSystem(val maker: String, val modelProperties: List<String>, val versionProperty: String, val root: Root?, val productProperty: String?, val settings: String?) {
    /** A way to run a command as root. */
    sealed interface Root {
        /** The adb of the stock itself. */
        data object Adb : Root
        /** A [service] of the stock runs what stands in the property [command]. Setting [trigger] starts it. */
        data class Service(val command: String, val service: String, val trigger: String?) : Root
    }

    /** The part of a row that says all of it for its code. */
    fun json(row: Row): Json.Table = Json.Table(buildMap {
        put("match", Json.of(modelProperties.map { Json.table("all" to listOf(Json.table("prop" to it, "equals" to row.code))) }))
        put("maker", Json.of(maker))
        put("stock_prop", Json.of(versionProperty))
        if (root != null) put("root", json(root))
        if (productProperty != null) put("product_prop", Json.of(productProperty))
        if (row.checksSettings && settings != null) put("config_file", Json.of(settings.replace("{code}", row.code)))
    })

    /** What names a projector of this maker that no row fits. */
    fun json(): Json.Table = Json.table("maker" to maker, "model_props" to modelProperties, "stock_prop" to versionProperty).let { if (root == null) it else it.with("root", json(root)) }

    private fun json(root: Root): Json = when (root) {
        Root.Adb -> Json.table("route" to "adb")
        is Root.Service -> Json.table("route" to "service", "cmd_prop" to root.command, "service" to root.service).let { if (root.trigger == null) it else it.with("trigger_prop", root.trigger) }
    }

    companion object {
        /** What the apps before 1.0.15 have in their code. A row whose stock is another one is not for them. */
        val BUILT_IN = StockSystem("XGIMI", listOf("ro.boot.xgimi.modelname", "ro.xgimi.modelname"), "ro.vendor.build.version.incremental",
            Root.Service("vendor.xgimi.system.debug.cmd", "debugserver", "vendor.xgimi.system.debugserver"), "ro.vendor.xgimi.product.name", "/mnt/vendor/xgimiconfig/{code}/system.ini")

        /** Those of the checkout [root], by the names of their vendors. */
        fun all(root: Path): Map<String, StockSystem> = Files.list(root.resolve("vendors")).use { it.toList() }.sorted().map { it to it.resolve("live.conf") }.filter { Files.isRegularFile(it.second) }
            .associate { (vendor, file) -> "${vendor.fileName}" to read(Files.readString(file), "vendors/${vendor.fileName}/live.conf") }

        fun read(text: String, name: String): StockSystem {
            val said = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.associate { it.substringBefore('=').trim() to it.substringAfter('=', "").trim() }.filterValues { it.isNotEmpty() }
            fun need(key: String) = requireNotNull(said[key]) { "$name has no $key" }
            val root = when (val way = said["root"]) {
                null -> null
                "adb" -> Root.Adb
                "service" -> Root.Service(need("root.cmd_prop"), need("root.service"), said["root.trigger_prop"])
                else -> throw IllegalArgumentException("$name: root is service or adb, not $way")
            }
            return StockSystem(need("maker"), words(need("model_props")), need("stock_prop"), root, said["product_prop"], said["config_file"])
        }
    }
}
