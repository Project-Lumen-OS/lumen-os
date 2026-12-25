// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.apprules

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.lumen.imageplan.appsource.AppManifest
import org.lumen.imageplan.profile.ModelTree
import org.lumen.imageplan.profile.TreeModel

/**
 * What has to hold for the sources of the apps before a package is made of them. Each question has a class of its own:
 *
 * * [HalCalls]: an app sends a vendor HAL only what the tables of its models allow,
 * * [GlobalKeys] and [RemoteKeys]: no button of a remote gets lost on its way,
 * * [Components]: what a manifest declares is in its app, and no two apps of an image want the same name,
 * * [ModuleTables]: the table that a module gets from the model names only what the module knows,
 * * [PowerMenu]: Android has one power menu on every model,
 * * [ImageHelpers]: the scripts of the image that work for an app know the app and the model.
 *
 * What a module needs of the manifest of its app is asked while the sources are put together (AppModule), and which rows a menu may name by MenuGuard. A question that cannot be
 * asked is a problem and no note.
 */
internal class AppRules(private val root: Path, private val trees: List<AppTree>, private val every: Boolean) {
    private val texts = HashMap<String, String?>()
    private fun text(name: String): String? = texts.getOrPut(name) { ModelTree.reader(root)(name) }
    private fun table(name: String) = Table(name, text(name) ?: throw RuleRefused("$name: no such file"))
    private fun folder(name: String): List<String> = root.resolve(name).let { folder -> if (Files.isDirectory(folder, NOFOLLOW_LINKS)) Files.list(folder).use { all -> all.map { "$name/${it.fileName}" }.toList() }.sorted() else emptyList() }

    private val models = ModelTree(::text)
    private val known = HashMap<String, TreeModel>()
    private fun model(id: String) = known.getOrPut(id) { models.model(id) }

    /** Everything that is wrong, one line for each problem. */
    fun faults(): List<String> = listOf<() -> List<String>>({ HalCalls(trees, ::model, ::table).faults(every) }, ::keys, { Components(trees).faults() }, { trees.flatMap { ModuleTables(it).faults() } }, { PowerMenu(trees).faults(every) }, { ImageHelpers(trees, ::model, ::text).faults() }).flatMap { question ->
        try { question() } catch (wrong: IllegalArgumentException) { listOf(wrong.message ?: "$wrong") }
    }.distinct()

    private fun keys(): List<String> {
        val problems = mutableListOf<String>()
        val lists = trees.filter { it.has(GlobalKeys.FILE) }.associateWith { GlobalKeys("${it.key}: ${it.origins[GlobalKeys.FILE]}", it.text(GlobalKeys.FILE)) }
        for (list in lists.values) problems += list.faults()
        val projectors = trees.filter { it.app == PROJECTOR }
        for (vendor in folder("vendors").map { it.substringAfterLast('/') }.filter { text("vendors/$it/remotes/keys.tsv") != null }) {
            val remotes = RemoteKeys(vendor) { name -> text(name)?.let { Table(name, it) } }
            fun ours(id: String) = model(id)[TreeModel.DEVICE, "vendor"] == vendor
            problems += remotes.layouts()
            val shared = folder("vendors/$vendor/image/keylayout")
            for ((tree, list) in lists) for (id in tree.models.filter(::ours)) {
                val projector = projectors.firstOrNull { id in it.models } ?: continue
                val owner = Xml.read(projector.key, projector.manifest).getAttribute("package")
                problems += remotes.routes("${tree.key}: ${tree.origins[GlobalKeys.FILE]}", list, owner, (shared + folder("devices/$id/image/keylayout")).filter { RemoteKeys.low(it) != null })
            }
            for (tree in projectors.filter { tree -> tree.models.any(::ours) }) problems += remotes.intents(tree.key, tree.menu, tree.manifest)
        }
        return problems
    }

    private companion object { const val PROJECTOR = "LumenProjector" }
}

/** The manifests of the apps of an image. What a module needs in the one of its app has been asked before, see AppModule. */
internal class Components(private val trees: List<AppTree>) {
    fun faults(): List<String> {
        val manifests = trees.associateWith { AppManifest("${it.key}: ${it.origins["AndroidManifest.xml"]}", it.manifest.encodeToByteArray()) }
        // Android would stop the app when the component is asked for the first time.
        val lost = manifests.filterKeys { it.java.isNotEmpty() }.flatMap { (tree, manifest) -> manifest.types.distinct().filterNot { tree.has("src/${it.substringBefore('$').replace('.', '/')}.java") }.map { "${tree.key}: ${tree.origins["AndroidManifest.xml"]} declares $it, and the app has no such class" } }
        // Android does not install the second app with an authority.
        val claimed = manifests.flatMap { (tree, manifest) -> manifest.components.flatMap { it.authorities }.flatMap { authority -> tree.models.map { (it to authority) to tree.key } } }.groupBy({ it.first }) { it.second }
        return lost + claimed.filterValues { it.size > 1 }.map { (where, keys) -> "${where.first}: ${keys.joinToString(" and ")} both want the authority ${where.second}" }
    }
}

/** The tables of a model that its app has as assets. A row that the module does not know would never show, and without the table its row of the menu opens an empty panel. */
internal class ModuleTables(private val tree: AppTree) {
    /** [items] gives the words that the enum of the module takes from a table, and [row] is the one of the menu that shows them. */
    private class Of(val enum: String, val row: String, val assets: List<String>, val items: (JavaSource.Constant) -> String?)

    fun faults(): List<String> = modules.filter { tree.has(it.enum) }.flatMap { module ->
        val known = tree.source(module.enum).constants(module.enum.substringAfterLast('/').removeSuffix(".java")).mapNotNull(module.items).toSet()
        val main = module.assets.first()
        (if (tree.has(main) || module.row !in tree.menu) emptyList() else listOf("${tree.key}: its menu has the row ${module.row}, and the app has no table $main")) + module.assets.filter(tree::has).flatMap { asset ->
            val rows = Table("${tree.key}: ${tree.origins[asset]}", tree.text(asset), "item").rows
            // The table of a model takes a row of its family away with a minus.
            val names = rows.map { row -> if (asset == main) row[0] else row[0].removePrefix("-") }
            rows.zip(names).filter { it.second !in known }.map { (row, name) -> "${row.at}: the module knows no $name" } + names.groupBy { it }.filterValues { it.size > 1 }.keys.map { "${tree.key}: ${tree.origins[asset]}: $it is there twice" }
        }
    }

    private companion object {
        val modules = listOf(
            Of("src/org/lumen/sensors/SensorItem.java", "sensors.panel", listOf("assets/lumen_sensors/items.tsv")) { JavaSource.quoted(it.arguments[0]) },
            // Only what the vendor or the receiver has to be asked is in a table. The rest shows everywhere.
            Of("src/org/lumen/signal/SignalItem.java", "signal.panel", listOf("assets/lumen_signal/items.tsv", "assets/lumen_signal/model.tsv")) { item -> JavaSource.quoted(item.arguments[0]).takeIf { item.arguments[1] == "true" || item.arguments.getOrNull(4) == "true" } },
        )
    }
}

/** Two services of the image do for the projector app what only root may do. Each has a list of whom it serves, and it says nothing to anybody else. */
internal class ImageHelpers(private val trees: List<AppTree>, private val model: (String) -> TreeModel, private val text: (String) -> String?) {
    fun faults(): List<String> = reports() + receiver()

    private fun list(script: String, name: String): Set<String> = Regex("(?m)^$name=\"([^\"]*)\"").find(text(script) ?: throw RuleRefused("$script: no such file"))?.groupValues?.get(1)?.split(' ')?.filter { it.isNotEmpty() }?.toSet() ?: throw RuleRefused("$script: no line $name=")

    /** The logs of the system for a problem report. */
    private fun reports(): List<String> {
        val apps = trees.filter { it.has("src/org/lumen/report/ReportActivity.java") }.ifEmpty { return emptyList() }
        val served = list(LOGS, "HOSTS")
        return apps.map { AppManifest(it.key, it.manifest.encodeToByteArray()).owner to it }.filter { it.first !in served }.map { (owner, tree) -> "${tree.key}: $LOGS does not serve $owner, so its reports would come without the logs" }
    }

    /** What the HDMI receiver says about a signal, for the signal panel. */
    private fun receiver(): List<String> {
        val panels = trees.filter { it.has(ITEMS) }.ifEmpty { return emptyList() }
        val served = list(RECEIVER, "MODELS")
        return panels.flatMap { tree ->
            val rows = listOf(ITEMS, OWN).filter(tree::has).flatMap { Table(it, tree.text(it)).rows }
            val row = rows.lastOrNull { it[0].removePrefix("-") == "hdmi_format" }?.takeUnless { it[0].startsWith("-") }
            tree.models.flatMap { id ->
                val plan = "image-plan/layer/plans/$id.tsv"
                val said = (text(plan) ?: return@flatMap listOf("$id: no $plan")).lines().map { it.split('\t') }
                val placed = said.any { it[0] == "file" && it.getOrNull(3) == RECEIVER }
                val codes = served + said.filter { it[0] == "edit" && it[1] == "model-code" }.map { it[4] }
                when {
                    (row != null) != placed -> listOf("${tree.key} of $id: the signal panel ${if (row == null) "has no" else "has the"} row hdmi_format, and the image ${if (placed) "has" else "does not have"} $RECEIVER")
                    row == null -> emptyList()
                    !ports.containsMatchIn(row[1]) -> listOf("${tree.key} of $id: hdmi_format does not say which port of the receiver each HDMI input is")
                    else -> model(id).codes.filter { it !in codes }.map { "$id: $RECEIVER does not serve $it, so the signal panel would never show the format" }
                }
            }
        }
    }

    private companion object {
        const val LOGS = "apps/core/lumen-report/image/lumen_report.sh"
        const val RECEIVER = "apps/core/lumen-signal/image/lumen_hdmirx.sh"
        const val ITEMS = "assets/lumen_signal/items.tsv"
        const val OWN = "assets/lumen_signal/model.tsv"
        val ports = Regex("\\bports=\\d:\\d(,\\d:\\d)*\\b")
    }
}

/** The power menu of Android and its screen come out of one folder for every model, so no projector has an entry that the others do not have. */
internal class PowerMenu(private val trees: List<AppTree>) {
    fun faults(every: Boolean): List<String> {
        val problems = mutableListOf<String>()
        val with = trees.associateWith { tree -> tree.origins.keys.filter { it.startsWith("res/values") && LIST in tree.text(it) } }.filterValues { it.isNotEmpty() }
        for ((tree, files) in with) {
            val entries = files.flatMap { file -> with(Xml) { Xml.read(file, tree.text(file)).children() }.filter { it.getAttribute("name") == LIST }.map { array -> with(Xml) { array.children() }.map { it.textContent.trim() } } }
            if (entries != listOf(wanted)) problems += "${tree.key}: $LIST is ${entries.joinToString(" and ")}, not $wanted"
            for (file in shared) if (tree.origins[file] != "$HOME/$file") problems += "${tree.key}: $file is ${tree.origins[file] ?: "missing"}, and there is one for every model, $HOME/$file"
        }
        if (every) for (model in trees.flatMap { it.models }.distinct().sorted()) with.keys.filter { model in it.models }.let { own -> if (own.size != 1) problems += "$model: ${own.size} packages say what is in the power menu (${own.joinToString(" ") { it.key }}), and it has to be one" }
        return problems
    }

    private companion object {
        const val LIST = "config_globalActionsList"
        const val HOME = "apps/overlays/framework"
        val wanted = listOf("power", "restart")
        val shared = listOf("res/values/lumen_power_menu.xml", "res/layout/shutdown_dialog.xml", "res/values/lumen_shutdown.xml")
    }
}

/** `<checkout> <sources> <keys> <answer>`, or for the finished classes `<checkout> <sources> <keys> <answer> <packages> <dexdump>`. The keys have commas, and `-` stands for all packages. */
fun main(args: Array<String>) {
    val (root, sources) = Path.of(args[0]) to Path.of(args[1])
    val keys = if (args[2] == "-") emptySet() else args[2].split(',').toSet()
    val trees = AppTree.read(sources, keys)
    val problems = if (args.size == 4) AppRules(root, trees, keys.isEmpty()).faults() else DexCalls(Path.of(args[5])).faults(trees, Path.of(args[4]))
    if (problems.isNotEmpty()) throw RuleRefused(problems.joinToString("\n"))
    Files.writeString(Path.of(args[3]), trees.joinToString("") { "${it.key}\n" })
    println("RULES ${if (args.size == 4) "the sources" else "the classes"} of ${trees.size} packages")
}
