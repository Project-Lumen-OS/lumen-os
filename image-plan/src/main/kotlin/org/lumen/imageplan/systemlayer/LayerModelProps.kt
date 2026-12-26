// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

/**
 * The init file that sets properties of the stock model at early-init. The init of the stock firmware reads them from a file of
 * the vendor, the one of the base does not. One image serves several models and stock versions, so there is one block for each,
 * and it runs only on that model with that version.
 *
 * A row of the table has the model, the stock version, a file with the lines, the SHA-256 of the stock file that they come from,
 * the name of a dump and one of two words: rule for all lines that an image may take over, read for a choice of them, each one
 * under a comment that names its reader. A line of the table that begins with ## is a note for the head of the init file.
 */
internal object LayerModelProps {
    private const val READER = "# read by "
    private val tableName = Regex("[a-z0-9]+_model_props\\.tsv")
    private val fileName = Regex("[a-z0-9]+_model_prop_[a-z0-9]+\\.txt")
    private val shapes = listOf(Regex("[A-Z][0-9A-Z]{4}"), Regex("v[0-9]+\\.[0-9]+\\.[0-9]+"), fileName, Regex("[0-9a-f]{64}"), Regex("[A-Z][A-Z0-9]*"), Regex("rule|read"))
    private val keyShape = Regex("[A-Za-z0-9_.-]+")
    /** What init takes as one word: no blank, quote, backslash, dollar or comment sign. */
    private val valueShape = Regex("[A-Za-z0-9_.:/+,@=\\[\\]-]+")
    /** Who the device is stays the matter of the image, and so do the settings of the first start. */
    private val own = setOf("ro.product.device", "ro.product.model", "ro.product.brand", "ro.product.manufacturer", "ro.product.board", "ro.product.name", "ro.build.product")
    private val ownPrefixes = listOf("persist.sys.", "ro.product.locale", "ro.localization.")

    /** The init file of [table], which is called [name], with the [files] that its rows name and no other. */
    fun rc(name: String, table: ByteArray, files: Map<String, ByteArray>): ByteArray {
        layerDemand(tableName.matches(name)) { "$name: no name of a table of model properties" }
        val rows = layerRows(name, table).map { (number, line) ->
            line.split("\t").also { cells -> layerDemand(cells.size == shapes.size && shapes.indices.all { shapes[it].matches(cells[it]) }) { "$name line $number: bad row" } }
        }
        layerDemand(rows.isNotEmpty()) { "$name: no row" }
        layerDemand(rows.distinctBy { it.take(2) }.size == rows.size) { "$name: a model and stock version twice" }
        val named = rows.map { it[2] }.toSet()
        layerDemand(named == files.keys) { "$name: other files than its rows name: ${((named - files.keys) + (files.keys - named)).sorted()}" }
        val notes = layerText(name, table).split("\n").filter { it.startsWith("## ") }.map { "# " + it.drop(3) }
        val blocks = rows.map { (model, stock, file, sha256, _, kind) ->
            // The comment and the condition are part of the image, so they stay as they were.
            listOf("\n# $model on $stock: $file (stock sha256 $sha256)",
                "on early-init && property:ro.boot.xgimi.modelname=$model && property:ro.vendor.build.version.incremental=$stock") +
                lines(file, files.getValue(file), kind == "read").map { (key, value) -> "    setprop $key $value" }
        }
        return ((head(name) + notes + blocks.flatten()).joinToString("\n") + "\n").encodeToByteArray()
    }

    /** Refuses an init file that is not the one of its table. [files] begins with the table, ends with the init file and has the property files between them. */
    fun check(files: Map<String, ByteArray>) {
        val table = files.keys.first()
        val init = files.keys.last()
        layerDemand(init == table.removeSuffix(".tsv") + ".rc") { "$init: not the name of the init file of $table" }
        layerDemand(files.getValue(init).contentEquals(rc(table, files.getValue(table), files - table - init))) { "$init: not the one that $table makes" }
    }

    private operator fun <T> List<T>.component6(): T = this[5]

    /** The properties of one file in its order. With [read] the reader stands right above each of them. */
    private fun lines(name: String, file: ByteArray, read: Boolean): List<Pair<String, String>> {
        var reader = false
        val found = mutableListOf<Pair<String, String>>()
        for ((index, line) in layerText(name, file).split("\n").withIndex()) {
            if (line.isBlank()) reader = false
            else if (line.startsWith("#")) reader = reader || line.startsWith(READER) && line.length > READER.length
            else {
                val where = "$name line ${index + 1}"
                val key = line.substringBefore("=")
                layerDemand("=" in line && keyShape.matches(key) && valueShape.matches(line.substringAfter("="))) { "$where: nothing that init can set" }
                layerDemand(key !in own && ownPrefixes.none(key::startsWith)) { "$where: $key is not taken over from a stock model" }
                layerDemand(!read || reader) { "$where: no reader above $key" }
                reader = false
                found += key to line.substringAfter("=")
            }
        }
        layerDemand(found.isNotEmpty()) { "$name: no property" }
        return found
    }

    private fun head(name: String) = listOf(
        "# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0",
        "# Made of $name by ./gradlew :image-plan:modelTables -PmodelTablesWrite=true. Do not edit it.",
        "# The stock model properties. The stock XGIMI init loads /vendor/etc/xgimimodelname/<model>/build.prop at every boot,",
        "# LineageOS init does not. Each block below sets the lines of one stock file at early-init, before the vendor HWC and",
        "# every other service starts, only on the model and vendor firmware whose file it is. Init builtins only; the vendor",
        "# is not changed.",
    )
}
