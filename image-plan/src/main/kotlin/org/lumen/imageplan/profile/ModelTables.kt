// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.imageplan.ModelId
import org.lumen.imageplan.systemlayer.LAYER_FORMAT
import org.lumen.imageplan.systemlayer.LayerFact
import org.lumen.imageplan.systemlayer.LayerFacts
import org.lumen.imageplan.systemlayer.LayerModelProps
import org.lumen.imageplan.systemlayer.LayerTerm
import org.lumen.models.Decision
import org.lumen.models.InstallFlow
import org.lumen.models.Model
import org.lumen.models.ModelRefused
import org.lumen.models.Models
import org.lumen.models.Release
import org.lumen.models.Verdict
import org.lumen.models.words

/**
 * The tables about every model that the planner, the packers, the scripts of a runner and the apps read, made of the files of the models. They are committed, because a changed model is read there line by line,
 * and nobody writes them by hand. What a table may say is asked by whoever reads it. Here only what no reader would notice is refused: a word that nothing takes.
 */
internal class ModelTables(private val all: Models, private val read: (String) -> String?) {
    private val described = all.all
    private val models = all.built
    private val menus = ModelMenus(read)
    /** Those that get an image now. The registry alone knows one on hold. */
    private val built = models.filter { it.release.decision != Decision.HOLD }

    /** The words that no table takes. What is wrong with the descriptions themselves is said by [Models.problems]. */
    fun problems(): List<String> = Capability.problems(models, read) { menus.of(it)?.on } +
        models.flatMap { model -> (model.keys(Model.IMAGE) - RegistryWord.entries.map { it.key }.toSet()).filter { it != FLAGS && fact(it) == null }.map { "${model.origin(Model.IMAGE, it)}: [${Model.IMAGE}] has an unknown key $it" } }.distinct() +
        ModelGaps(all, read) { emptyList() }.wrong() +
        (described - models.toSet()).filter { it.own.has(Release.TABLE) }.map { "${it.own.file}: [${Release.TABLE}] of a model without an image" } +
        described.filter { ModelId.read(it.id) == null }.map { "${it.own.file}: ${it.id} is no name of a model" }

    /** The words of [Model.IMAGE] that are none of the layer. */
    private enum class RegistryWord { RECIPE, PROJECTOR, TEST_APPS, VERSION_CODE; val key = name.lowercase() }

    /** The fact of layer/models.tsv that has this name in [Model.IMAGE] too, null if there is none. */
    private fun fact(key: String): String? = key.takeIf { (it.startsWith(LayerFact.WORD) && LayerTerm.fact(it.removePrefix(LayerFact.WORD)) != null) || LayerFact.entries.any { fact -> fact.key == it && fact != LayerFact.FLAG } }

    fun registry(): String = NOTE + (listOfNotNull((described - models.toSet()).takeIf { it.isNotEmpty() }?.let { "[excluded]\nmembers = '${it.joinToString(" ", transform = Model::id)}'\n" }) + models.map { model ->
        val policy = model.release
        fun device(key: String) = model.device(key)
        fun image(key: RegistryWord) = model.image(key.key)
        val rows = listOf("brand" to model.brand, "vendor" to model.vendor, "platform" to device("platform"), "line" to line(model), "family" to model[Model.DEVICE, "family"],
            "abi" to device("abi"), "fs" to device("image_fs"), "hal" to device("hal_family"), "transport" to device("hal_transport"), "slots" to device("slots"), "flow" to device("install_flow"), "engine" to device("ota_engine"),
            "stock" to device("vendor_firmware"), "buildApps" to device("apps"), "testApps" to image(RegistryWord.TEST_APPS), "members" to model.codes.joinToString(" ") { it.lowercase() }, "recipe" to image(RegistryWord.RECIPE),
            "revision" to (policy.profile ?: if (model.flow == InstallFlow.LIVE) "unmapped" else "refused"), "decision" to policy.decision.name, "image" to "none".takeIf { policy.decision == Decision.HOLD }, "projector" to image(RegistryWord.PROJECTOR), "versionCode" to image(RegistryWord.VERSION_CODE))
        val candidates = policy.candidates.takeIf { it.isNotEmpty() }?.let { all -> "candidates = [${all.joinToString { "'$it'" }}]\n" }.orEmpty()
        "[model_${model.id}]\n" + rows.filter { it.second != null }.joinToString("") { (key, value) -> "$key = '$value'\n" } + candidates
    }).joinToString("\n")

    /** The line that a model belongs to, by the name of its folder. */
    private fun line(model: Model): String? = model.families.firstNotNullOfOrNull { family -> family.path.split('/').takeIf { it.size == 4 && it[2] == "lines" }?.get(3) }

    /** Which stock may be installed for good, by the profile of the installer. A model without a profile has no row, and a stock without one is refused. */
    fun revisions(): String = NOTE + table(listOf("profile", "model", "version", "verdict"), models.flatMap { model ->
        val policy = model.release
        if (policy.profile == null) emptyList() else policy.install.map { listOf(policy.profile, it.code.lowercase(), it.stock.removePrefix("v"), it.verdict.name) }
    })

    fun starts(): String = NOTE + table(listOf("model", "stock", "source"), models.flatMap { it.release.starts }.sortedBy { it.code }.map { listOf(it.code.lowercase(), it.stock, it.word) })

    /** Its first line is its format, so it has no note. */
    fun layer(): String = table(listOf(LayerFacts.KIND, LAYER_FORMAT), listOf(LayerFacts.header) + built.flatMap { model ->
        val facts = model.keys(Model.IMAGE).filter { fact(it) != null }
        val (named, others) = facts.partition { it.startsWith(LayerFact.WORD) }
        LayerFact.entries.flatMap { fact ->
            if (fact == LayerFact.FLAG) words(model.image(FLAGS).orEmpty()).sorted().map { fact.key to it } + named.mapNotNull { word -> model.image(word)?.let { word to it } }
            else listOfNotNull(fact.key.takeIf { it in others }?.let(model::image)?.let { fact.key to it })
        }.map { (key, value) -> listOf(model.id, key, value) }
    })

    /**
     * apps/packages.tsv as it is [now], with one Projector for each model that has a menu. Those without one share the package of the first with the same build, because nothing of the model is in
     * it. Which other packages there are is said by its other rows.
     */
    fun packages(now: String): String {
        val rows = now.removeSuffix("\n").split('\n')
        val old = rows.indices.filter { rows[it].split('\t').getOrNull(1) == PROJECTOR }
        val at = old.firstOrNull() ?: rows.size
        val made = built.filter { PROJECTOR in it.apps }.distinctBy { if (menus.of(it) == null) "build " + it.image(RegistryWord.PROJECTOR.key) else it.id }.map { "Projector-${it.id}\t$PROJECTOR\t${it.id}" }
        return (rows.take(at) + made + rows.drop(at).filterIndexed { index, _ -> at + index !in old }).joinToString("\n", postfix = "\n")
    }

    /**
     * The table of the permissions of Core as it is [now], each row `family` with every model whose image has that Core. One vendor interface is one Core, so a row stands for the interface of the
     * models that it has, and a new model comes in by itself. An interface without a row is refused: the check of the catalog would refuse every Core of the Store for its projectors, and only on the day of its release.
     */
    fun permissions(now: String): String {
        val interfaces = built.filter { PROJECTOR in it.apps }.groupBy { it.device("hal_family") }
        val taken = HashSet<String>()
        val made = now.split('\n').map { line ->
            val cells = line.split('\t')
            if (cells[0] != FAMILY || cells.size < 3) return@map line
            val of = interfaces.filterValues { models -> models.any { it.id in cells.drop(2) } }.keys
            val one = of.singleOrNull()?.takeIf(taken::add) ?: throw ModelRefused(PERMISSIONS, "the row $FAMILY ${cells[1]} has the models of ${of.size} vendor interfaces, or of one that another row has too")
            (cells.take(2) + interfaces.getValue(one).map { it.id }.sorted()).joinToString("\t")
        }
        (interfaces.keys - taken).firstOrNull()?.let { throw ModelRefused(PERMISSIONS, "no row $FAMILY has a model with the vendor interface $it: add one with ${interfaces.getValue(it).first().id} and the permissions of its Projector") }
        return made.joinToString("\n")
    }

    /**
     * The table of the files of the manufacturers as it is [now], with a row `list` for each list that a model names in its word ALLOWF. The other lists belong to a recipe, and its part names them.
     */
    fun deviceFiles(now: String): String {
        val lists = built.mapNotNull { model -> model.image(LayerFact.WORD + LayerTerm.ALLOWF.table)?.let { it to model.name } }.groupBy({ it.first }, { it.second }).toSortedMap()
            .map { (file, names) -> "$LIST\t$file\twhat the image of ${names.joinToString(", ")} takes from the stock system of the projector" }
        val rows = now.removeSuffix("\n").split('\n').filter { row -> row.split('\t').let { it[0] != LIST || !it[1].startsWith("devices/") && lists.none { made -> made.split('\t')[1] == it[1] } } }
        val at = rows.indexOfLast { it.startsWith("$LIST\t") }.let { if (it < 0) minOf(2, rows.size) else it + 1 }
        return (rows.take(at) + lists + rows.drop(at)).joinToString("\n", postfix = "\n")
    }

    /** The init files that set what the stock of a model sets for itself, each one made of the files that its plan names before it. */
    private fun properties(): Map<String, String> = models.mapNotNull(all::plan).flatMap { plan -> plan.rows.filter { it.by == "model-props" }.map { row ->
        val files = row.sources.dropLast(1).associate { it.substringAfterLast('/') to (read(it) ?: throw ModelRefused(plan.name, "$it is not there")).encodeToByteArray() }
        val (name, table) = files.entries.first()
        row.sources.last() to LayerModelProps.rc(name, table, files - name).decodeToString()
    } }.toMap()

    /** Every table by its name in the checkout. */
    fun all(): Map<String, String> = linkedMapOf("$MODULE/registry.toml" to registry(), "$MODULE/revisions.tsv" to revisions(), "$MODULE/layer/models.tsv" to layer(), "$MODULE/ci/live-starts.tsv" to starts(),
        "$MODULE/$PACKAGES".let { it to packages(there(it)) }, PERMISSIONS to permissions(there(PERMISSIONS)), DEVICE_FILES to deviceFiles(there(DEVICE_FILES)),
    ) + InstallTables(models).all() + KeyTable(models, read).all() + AppTables(described, menus).all() + properties()

    private fun there(name: String) = read(name) ?: throw ModelRefused(name, "is not there")

    private fun table(head: List<String>, rows: List<List<String>>) = (listOf(head) + rows).joinToString("") { it.joinToString("\t") + "\n" }

    companion object {
        private const val MODULE = "image-plan"
        private const val PACKAGES = "apps/packages.tsv"
        private const val PROJECTOR = "LumenProjector"
        const val PERMISSIONS = "apps/store/core_permissions.tsv"
        private const val FAMILY = "family"
        const val DEVICE_FILES = "$MODULE/policy/device_files.tsv"
        private const val LIST = "list"
        /** One key for all flags of an image. */
        private const val FLAGS = "flags"
        const val WRITER = "./gradlew :image-plan:modelTables -PmodelTablesWrite=true"
        private const val NOTE = "# Made of the files model.toml of the models and those of their families by $WRITER. Do not edit it.\n"
    }
}

/** The first line in which [made] differs from [now], as a person looks for it. */
private fun different(name: String, now: String?, made: String): String {
    if (now == null) return "$name is not there"
    val (old, new) = now.split('\n') to made.split('\n')
    val at = old.indices.firstOrNull { it >= new.size || old[it] != new[it] } ?: old.size
    return "$name line ${at + 1} has \"${old.getOrNull(at) ?: "nothing"}\", and the models say \"${new.getOrNull(at) ?: "nothing"}\""
}

/**
 * Arguments: the checkout, and `write` or `check`. Every difference is a fault of the check, because a table that nobody wrote anew describes another model than its file does. So is a
 * description or a layer of a menu that nobody has read: a file with another name than its folder is lost without a word.
 */
fun main(args: Array<String>) {
    require(args.size == 2 && args[1] in setOf("write", "check")) { "BLOCKED: a checkout and write or check" }
    val root = Path.of(args[0]).toRealPath()
    val asked = HashSet<String>()
    val read = Models.reader(root).let { files -> { name: String -> asked += name; files(name) } }
    try {
        val models = Models(Models.folders(root), read)
        val tables = ModelTables(models, read)
        val made = tables.all()
        val problems = (models.problems() + tables.problems()).toMutableList()
        problems += listOf("devices", "vendors").flatMap { top -> Files.walk(root.resolve(top)).use { all -> all.map { "${root.relativize(it)}" }.filter { (it.endsWith(".toml") || it.endsWith(".menu.json")) && it !in asked }.sorted().toList() } }.map { "$it is read by no model" }
        for ((name, text) in made) {
            val file = root.resolve(name)
            val now = if (Files.isRegularFile(file, NOFOLLOW_LINKS)) Files.readString(file) else null
            if (now == text) continue
            if (args[1] == "check") problems += different(name, now, text) + ". ${ModelTables.WRITER} writes it"
            else if (problems.isEmpty()) { Files.writeString(file, text); println("MODEL TABLES wrote $name") }
        }
        for (problem in problems) System.err.println("MODEL TABLES $problem")
        if (problems.isNotEmpty()) exitProcess(1)
        println("MODEL TABLES models=${models.built.size}, open for an installation ${models.built.sumOf { model -> model.release.install.count { it.verdict == Verdict.LIVE } }} stocks")
    } catch (refused: IllegalArgumentException) {
        System.err.println("MODEL TABLES ${refused.message}")
        exitProcess(1)
    }
}
