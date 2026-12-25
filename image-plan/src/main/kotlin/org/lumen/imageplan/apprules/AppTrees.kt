// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.apprules

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.Json

/** What is wrong, with the file to look at. */
internal class RuleRefused(problem: String) : IllegalArgumentException(problem)

/** One file of an app: its size, its SHA-256, and where it is from in the checkout. */
internal class AppFile(val size: Long, val sha256: String, val origin: String)

/** The assembled sources of one package, with the models whose images have it and the recipe that it was made by. */
internal class AppTree(val key: String, val app: String, val models: List<String>, val recipe: String, val files: Map<String, AppFile>, private val root: Path) {
    /** Where each file is from. */
    val origins: Map<String, String> = files.mapValues { it.value.origin }
    fun has(name: String): Boolean = name in files
    fun text(name: String): String = Files.readString(root.resolve(name))
    fun source(name: String): JavaSource = JavaSource(name, text(name))
    val java: List<String> get() = origins.keys.filter { it.startsWith("src/") && it.endsWith(".java") }
    /** The one source with this last word of its name. */
    fun named(file: String): String? = java.filter { it.substringAfterLast('/') == file }.let { found -> if (found.size > 1) throw RuleRefused("$key: ${found.joinToString(" and ")}, one is allowed") else found.firstOrNull() }
    val manifest: String get() = text("AndroidManifest.xml")
    /** The rows of its menu, none if it has no menu. */
    val menu: Set<String> by lazy { if (has(MENU)) (((Json.parse(text(MENU).encodeToByteArray()) as? Json.Table)?.of?.get("features") as? Json.Table)?.of?.keys).orEmpty() else emptySet() }

    companion object {
        private const val MENU = "assets/lumen_menu/menu.json"

        /** All that assembleApps has left in [sources], or those of [keys]. */
        fun read(sources: Path, keys: Set<String>): List<AppTree> {
            val reports = sources.resolve("reports")
            val trees = table(reports.resolve("trees.tsv")).filter { it["key"] != "-" }
            val unknown = keys - trees.map { it.getValue("key") }.toSet()
            if (unknown.isNotEmpty()) throw RuleRefused("no sources of ${unknown.sorted().joinToString(", ")} in $sources")
            val models = table(reports.resolve("models.tsv")).groupBy({ it.getValue("key") }) { it.getValue("model") }
            return trees.filter { keys.isEmpty() || it["key"] in keys }.map { row ->
                val key = row.getValue("key")
                AppTree(key, row.getValue("app"), models[key].orEmpty().sorted(), row["recipe"].orEmpty(), table(reports.resolve("lists/${row["tree"]}.tsv")).associate { it.getValue("file") to AppFile(it.getValue("size").toLong(), it.getValue("sha256"), it.getValue("origin")) }, sources.resolve("trees").resolve(key))
            }.sortedBy { it.key }
        }

        private fun table(file: Path): List<Map<String, String>> = Files.readAllLines(file).map { it.split('\t') }.let { rows -> rows.drop(1).map { rows.first().zip(it).toMap() } }
    }
}

/** The rows of a table of the checkout without comments, blank lines and, if it has one, the line of the names. */
internal class Table(val name: String, text: String, head: String? = null) {
    class Row(val cells: List<String>, val at: String) {
        operator fun get(index: Int): String = cells.getOrElse(index) { "" }
    }

    val notes: List<String> = text.lines().takeWhile { it.startsWith("#") || it.isBlank() }
    val rows: List<Row> = text.lines().withIndex().filter { (_, line) -> line.isNotBlank() && !line.startsWith("#") && line.substringBefore('\t') != head }.map { (index, line) -> Row(line.split('\t'), "$name:${index + 1}") }
}
