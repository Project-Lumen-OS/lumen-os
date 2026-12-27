// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.apprules

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.lumen.imageplan.appsource.AppManifest
import org.lumen.imageplan.profile.Capability
import org.lumen.models.Model
import org.lumen.models.Models

/**
 * What has to hold for the sources of the apps before a package is made of them. Each question has a class of its own:
 *
 * * [HalCalls]: an app sends a vendor HAL only what the tables of its models allow,
 * * [GlobalKeys] and [RemoteKeys]: no button of a remote gets lost on its way,
 * * [Components]: what a manifest declares is in its app, and no two apps of an image want the same name,
 * * [ModuleTables]: the table that a module gets from the model names only what the module knows,
 * * [PowerMenu]: Android has one power menu on every model,
 * * [CecDefaults]: HDMI-CEC starts on every projector of XGIMI as its stock does,
 * * [ImageHelpers]: the scripts of the image that work for an app know the app and the model.
 *
 * What a module needs of the manifest of its app is asked while the sources are put together (AppModule), and which rows a menu may name by MenuGuard. A question that cannot be
 * asked is a problem and no note.
 */
internal class AppRules(private val root: Path, private val trees: List<AppTree>, private val every: Boolean) {
    private val texts = HashMap<String, String?>()
    private fun text(name: String): String? = texts.getOrPut(name) { Models.reader(root)(name) }
    private fun table(name: String) = Table(name, text(name) ?: throw RuleRefused("$name: no such file"))
    private fun folder(name: String): List<String> = root.resolve(name).let { folder -> if (Files.isDirectory(folder, NOFOLLOW_LINKS)) Files.list(folder).use { all -> all.map { "$name/${it.fileName}" }.toList() }.sorted() else emptyList() }

    private val models = Models(Models.folders(root), ::text)
    private fun model(id: String) = models.model(id)

    /** Everything that is wrong, one line for each problem. */
    fun faults(): List<String> = listOf<() -> List<String>>({ HalCalls(trees, ::model, ::text).faults() }, ::keys, { Components(trees).faults() }, { trees.flatMap { ModuleTables(it).faults() } }, { PowerMenu(trees).faults(every) }, { CecDefaults(trees) { text("vendors/${model(it).vendor}/cec_defaults.tsv") != null }.faults(every) }, { ImageHelpers(trees, ::model, ::text).faults() }).flatMap { question ->
        try { question() } catch (wrong: IllegalArgumentException) { listOf(wrong.message ?: "$wrong") }
    }.distinct()

    private fun keys(): List<String> {
        val problems = mutableListOf<String>()
        val lists = trees.filter { it.has(GlobalKeys.FILE) }.associateWith { GlobalKeys("${it.key}: ${it.origins[GlobalKeys.FILE]}", it.text(GlobalKeys.FILE)) }
        for (list in lists.values) problems += list.faults()
        val projectors = trees.filter { it.app == PROJECTOR }
        for (vendor in folder("vendors").map { it.substringAfterLast('/') }.filter { text("vendors/$it/remotes/keys.tsv") != null }) {
            val remotes = RemoteKeys(vendor) { name -> text(name)?.let { Table(name, it) } }
            fun ours(id: String) = model(id)[Model.DEVICE, "vendor"] == vendor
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

/** Two services of the image do for the projector app what only root may do. One has a list of the apps that it serves, the other asks for a property of the model, and they say nothing to anybody else. */
internal class ImageHelpers(private val trees: List<AppTree>, private val model: (String) -> Model, private val text: (String) -> String?) {
    fun faults(): List<String> = reports() + receiver()

    /** The logs of the system for a problem report. */
    private fun reports(): List<String> {
        val apps = trees.filter { it.has("src/org/lumen/report/ReportActivity.java") }.ifEmpty { return emptyList() }
        val served = hosts.find(text(LOGS) ?: throw RuleRefused("$LOGS: no such file"))?.groupValues?.get(1)?.split(' ')?.toSet() ?: throw RuleRefused("$LOGS: no line HOSTS=")
        return apps.map { AppManifest(it.key, it.manifest.encodeToByteArray()).owner to it }.filter { it.first !in served }.map { (owner, tree) -> "${tree.key}: $LOGS does not serve $owner, so its reports would come without the logs" }
    }

    /** What the HDMI receiver says about a signal, for the signal panel. */
    private fun receiver(): List<String> {
        val panels = trees.filter { it.has(ITEMS) }.ifEmpty { return emptyList() }
        return panels.flatMap { tree ->
            val rows = listOf(ITEMS, OWN).filter(tree::has).flatMap { Table(it, tree.text(it)).rows }
            val row = rows.lastOrNull { it[0].removePrefix("-") == "hdmi_format" }?.takeUnless { it[0].startsWith("-") }
            tree.models.flatMap { id ->
                val plan = "image-plan/layer/plans/$id.tsv"
                val said = (text(plan) ?: return@flatMap listOf("$id: no $plan")).lines().map { it.split('\t') }
                val placed = said.any { it[0] == "file" && it.getOrNull(3) == RECEIVER }
                when {
                    (row != null) != placed -> listOf("${tree.key} of $id: the signal panel ${if (row == null) "has no" else "has the"} row hdmi_format, and the image ${if (placed) "has" else "does not have"} $RECEIVER")
                    row == null -> emptyList()
                    !ports.containsMatchIn(row[1]) -> listOf("${tree.key} of $id: hdmi_format does not say which port of the receiver each HDMI input is")
                    !Capability.HDMI_RECEIVER.has(model(id)) -> listOf("$id: [${Model.CAPABILITIES}] ${Capability.HDMI_RECEIVER.key} is '${Capability.HDMI_RECEIVER.of(model(id))}', so $RECEIVER refuses, and the signal panel would never show the format")
                    else -> emptyList()
                }
            }
        }
    }

    private companion object {
        const val LOGS = "apps/core/lumen-report/image/lumen_scrub.sh"
        val RECEIVER = Capability.HDMI_RECEIVER.reader
        const val ITEMS = "assets/lumen_signal/items.tsv"
        const val OWN = "assets/lumen_signal/model.tsv"
        val hosts = Regex("(?m)^HOSTS=\"([^\"]*)\"")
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

/** What HDMI-CEC does before the user says something: one file of resources for all projectors of a maker, and the table behind it for the page of the projector app. ./gradlew generateCec makes the one of the other. */
internal class CecDefaults(private val trees: List<AppTree>, private val written: (String) -> Boolean) {
    fun faults(every: Boolean): List<String> {
        val with = trees.associateWith { tree -> tree.origins.keys.filter { it.startsWith("res/values") && "\"config_cec" in tree.text(it) } }.filterValues { it.isNotEmpty() }
        val problems = with.flatMap { (tree, files) -> files.map(tree.origins::getValue).filterNot(made::matches).map { "${tree.key}: $it says something about HDMI-CEC, and that belongs into $TABLE of its maker" } } +
            trees.filter { it.has(PAGE) && it.origins[ASSET]?.let(table::matches) != true }.map { "${it.key}: it has the page of HDMI-CEC, and $ASSET is ${it.origins[ASSET] ?: "missing"} in place of $TABLE of its maker" }
        if (!every) return problems
        return problems + trees.flatMap { it.models }.distinct().sorted().filter(written).associateWith { model -> with.keys.count { model in it.models } }.filterValues { it != 1 }.map { (model, count) -> "$model: $count packages have $MADE of its maker, and it has to be one" }
    }

    private companion object {
        const val TABLE = "cec_defaults.tsv"
        const val MADE = "overlays/framework/res/values/lumen_cec.xml"
        val table = Regex("vendors/[^/]+/$TABLE")
        val made = Regex("vendors/[^/]+/$MADE")
        const val ASSET = "assets/lumen_cec/defaults.tsv"
        const val PAGE = "src/org/lumen/projector/cec/CecStockDefaults.java"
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
