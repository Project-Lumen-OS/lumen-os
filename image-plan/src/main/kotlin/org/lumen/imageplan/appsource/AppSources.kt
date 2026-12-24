// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

import java.nio.file.Files
import java.nio.file.Path
import javax.xml.parsers.DocumentBuilderFactory
import org.lumen.imageplan.AppRow
import org.lumen.imageplan.AppRows
import org.lumen.imageplan.PackageIdentity
import org.lumen.imageplan.Planner
import org.lumen.imageplan.digest

/**
 * The three steps of the task assembleApps, which AssembleApps.kt starts. The directory of the trees gets one directory for each package, by its
 * key, and nothing else. The directory of the reports gets `trees.tsv`, `lists/<tree>.tsv`, `models.tsv` and `packages.tsv`, the table of [AppRows].
 */
internal object AppSources {
    private const val TREES = "trees.tsv"
    private const val NONE = "-"
    private val head = listOf("tree", "key", "app", "versionCode", "versionName", "models", "recipe")

    /** Which trees are asked for. The checks that are about all models together are made here. */
    fun plan(checkout: Checkout, images: Map<String, List<String>>, table: String, names: Set<String>, reports: Path) {
        val folders = ModelFolders(checkout)
        val trees = AppCatalog(checkout, folders, images, table).select(names)
        if (trees.any { tree -> tree.recipe.parts.any { it is Part.Menu } }) MenuGuard(checkout, folders).problems().let { if (it.isNotEmpty()) throw SourcesRefused(it) }
        write(reports.resolve(TREES), head, trees.map { listOf(it.name, it.key ?: NONE, it.recipe.app, it.version?.code ?: NONE, it.version?.name ?: NONE, it.models.joinToString(",").ifEmpty { NONE }, it.recipe.path) })
    }

    private fun write(file: Path, head: List<String>, rows: List<List<String>>) {
        Files.createDirectories(file.parent)
        Files.writeString(file, (listOf(head) + rows).joinToString("") { it.joinToString("\t") + "\n" })
    }

    private fun trees(reports: Path): List<Map<String, String>> = Files.readAllLines(reports.resolve(TREES)).drop(1).map { head.zip(it.split('\t')).toMap() }

    /** The tree [name] of the table: its files, if it has a package, and in any case its list. Gives the notes about it. */
    fun tree(checkout: Checkout, name: String, strict: Boolean, out: Path, reports: Path): List<String> {
        val row = trees(reports).single { it["tree"] == name }
        val folders = ModelFolders(checkout)
        val model = row.getValue("models").substringBefore(',').takeIf { it != NONE }
        val made = Assembler(checkout, folders).assemble(Recipes(checkout, folders).read(row.getValue("recipe"), model), model, strict)
        if (row["key"] != NONE) {
            val root = out.resolve(row.getValue("key"))
            for ((file, taken) in made.files) root.resolve(file).let { target ->
                Files.createDirectories(target.parent)
                Files.write(target, taken.bytes)
            }
            if (row["versionCode"] != NONE) Files.writeString(root.resolve("BUILD_VERSION"), "${row["versionCode"]} ${row["versionName"]}\n")
        }
        write(list(reports, name), listOf("file", "size", "sha256", "origin"), made.files.map { (file, taken) -> listOf(file, "${taken.bytes.size}", digest(taken.bytes), taken.origin) })
        return made.notes
    }

    private fun list(reports: Path, tree: String) = reports.resolve("lists").resolve("$tree.tsv")

    /** Which package each model gets of each app, and what each package is. A tree without a package has to be the same as one with it. */
    fun join(out: Path, reports: Path) {
        val trees = trees(reports)
        fun files(tree: String) = Files.readAllLines(list(reports, tree)).drop(1).associate { line -> line.split('\t').let { it[0] to it[2] } }
        val (made, others) = trees.partition { it["key"] != NONE }
        val problems = mutableListOf<String>()
        val keys = made.associate { it.getValue("tree") to it.getValue("key") } + others.mapNotNull { tree ->
            val name = tree.getValue("tree")
            val same = made.filter { it["app"] == tree["app"] }
            val mine = files(name)
            val found = same.firstOrNull { it["versionCode"] == tree["versionCode"] && it["versionName"] == tree["versionName"] && files(it.getValue("tree")) == mine }
            if (found == null) problems += "${tree["recipe"]}: ${tree["app"]} of ${tree["models"]} is the same as no package" + same.joinToString("") { other ->
                val theirs = files(other.getValue("tree"))
                val differs = (mine.keys + theirs.keys).filter { mine[it] != theirs[it] }.sorted()
                "; ${other["key"]} has " + if (differs.isEmpty()) "another version" else "another ${differs.take(3).joinToString(", ")}" + if (differs.size > 3) " and ${differs.size - 3} more" else ""
            } + ". Give it a key"
            found?.let { name to it.getValue("key") }
        }
        if (problems.isNotEmpty()) throw SourcesRefused(problems)
        val rows = trees.filter { it["models"] != NONE }.flatMap { tree -> tree.getValue("models").split(',').map { listOf(it, tree.getValue("app"), keys.getValue(tree.getValue("tree"))) } }
        write(reports.resolve("models.tsv"), listOf("model", "app", "key"), rows.sortedWith(compareBy({ it[0] }, { it[1] })))
        val models = rows.groupBy({ it[2] }) { it[0] }
        Files.writeString(reports.resolve("packages.tsv"), AppRows.text(made.map { tree ->
            val key = tree.getValue("key")
            val given = if (tree["versionCode"] == NONE) null else tree.getValue("versionCode") to tree.getValue("versionName")
            AppRow(key, tree.getValue("app"), PackageManifest.identity(key, out.resolve(key).resolve("AndroidManifest.xml"), given), models[key].orEmpty().toSet())
        }))
    }
}

/** The name and the version that a package will have. The one of the manifest counts, then the one of the recipe, and without both it is version 1. */
internal object PackageManifest {
    private const val ANDROID = "http://schemas.android.com/apk/res/android"

    fun identity(key: String, manifest: Path, given: Pair<String, String>?): PackageIdentity {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        val root = Files.newInputStream(manifest).use { factory.newDocumentBuilder().parse(it) }.documentElement
        val (code, name) = given ?: ("1" to "1.0")
        fun own(attribute: String) = root.getAttributeNS(ANDROID, attribute).ifEmpty { null }
        val number = own("versionCode") ?: code
        val owner = root.getAttribute("package")
        if (root.tagName != "manifest" || owner.isEmpty()) refuse("$key: its manifest names no package")
        return PackageIdentity(owner, number.toIntOrNull()?.takeIf { it > 0 } ?: refuse("$key: versionCode $number is no number"), own("versionName") ?: name)
    }
}

/** `<checkout> <places> <without> <trees> <reports>` and then `plan <registry.toml> <packages.tsv> <names>`, `tree <name> <strict>` or `join`. Lists have commas, and `-` is nothing. */
fun main(args: Array<String>) {
    fun list(text: String) = if (text == "-") emptyList() else text.split(',')
    val checkout = Checkout(Path.of(args[0]), list(args[1]), list(args[2]))
    val (out, reports) = Path.of(args[3]) to Path.of(args[4])
    when (args[5]) {
        "plan" -> {
            val images = Planner.load(Path.of(args[6])).registry.planned().map { it.profile }.distinctBy { it.id }.associate { it.id to it.apps.build }
            AppSources.plan(checkout, images, args[7], list(args[8]).toSet(), reports)
        }
        "tree" -> for (note in AppSources.tree(checkout, args[6], args[7].toBooleanStrict(), out, reports)) println("NOTE ${args[6]}: $note")
        "join" -> AppSources.join(out, reports)
        else -> throw IllegalArgumentException("unknown word ${args[5]}")
    }
}
