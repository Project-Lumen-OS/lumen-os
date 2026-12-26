// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.imageplan.Decision
import org.lumen.imageplan.ModelId
import org.lumen.imageplan.PyText
import org.lumen.imageplan.Verdict
import org.lumen.imageplan.systemlayer.LAYER_FORMAT
import org.lumen.imageplan.systemlayer.LayerFact
import org.lumen.imageplan.systemlayer.LayerFacts
import org.lumen.imageplan.systemlayer.LayerTerm

/**
 * The tables about every model that the planner, the packers, the scripts of a runner and the apps read, made of the [tree]. They are committed, because a changed model is read there line by line,
 * and nobody writes them by hand. What a table may say is asked by whoever reads it. Here only what no reader would notice is refused: a word that nothing takes.
 */
internal class ModelTables(private val tree: ModelTree, folders: List<String>, private val read: (String) -> String?) {
    private val described = tree.models(folders)
    /** Those that the project does not take: they are described, and there is no image. */
    private val excluded = described.filter { it[TreeModel.DEVICE, "image"] == "none" }
    val models: List<TreeModel> = described - excluded.toSet()
    private val policies = models.associateWith(ReleasePolicy::of)
    private val menus = ModelMenus(read)
    /** Those that get an image. The registry alone knows one on hold. */
    private val built = models.filter { policies.getValue(it).decision != Decision.HOLD }

    /** What is wrong with the descriptions themselves. */
    fun problems(): List<String> = Capability.problems(models, read) { menus.of(it)?.on } +
        models.flatMap { model -> (model.keys(TreeModel.IMAGE) - RegistryWord.entries.map { it.key }.toSet()).filter { it != FLAGS && fact(it) == null }.map { "${model.origin(TreeModel.IMAGE, it)}: [${TreeModel.IMAGE}] has an unknown key $it" } }.distinct() +
        excluded.filter { it.own.has(ReleasePolicy.TABLE) }.map { "${it.own.file}: [${ReleasePolicy.TABLE}] of a model without an image" } +
        described.filter { ModelId.read(it.id) == null || it.id != it.codes.first().lowercase() }.map { "${it.own.file}: the folder of a model has the name of its first code in small letters" } +
        described.flatMap { model -> TreeModel.facts.filter { model.own[TreeModel.FACTS, it].isNullOrEmpty() }.map { "${model.own.file}: [${TreeModel.FACTS}] has no $it" } } +
        described.filter { model -> model.codes.first() != model.own[TreeModel.FACTS, "code"] }.map { "${it.own.file}: [${TreeModel.FACTS}] code is the first one of [${TreeModel.DEVICE}] models" } +
        described.flatMap { it.families }.filter { it.has(TreeModel.FACTS) }.map { "${it.file}: [${TreeModel.FACTS}] in a family. It says who one model is" }.distinct() + copies()

    /** The tables whose words come from the nearest folder. */
    private val inherited = TreeModel.shared + TreeModel.IMAGE

    /** Words that are written twice: a folder says what a wider one says already, or all models of a family say the same. A copy stays behind when the other one changes. */
    private fun copies(): List<String> {
        val repeated = described.flatMap { model -> inherited.flatMap { table ->
            val about = model.about(table)
            about.withIndex().flatMap { (at, folder) -> folder.keys(table).mapNotNull { key ->
                val wider = about.drop(at + 1).firstOrNull { key in it.keys(table) } ?: return@mapNotNull null
                // The folder of the model can say with a text of its own what the family says with a name in braces.
                val same = if (at == 0) model.said(folder, table, key) == model.said(wider, table, key) else folder[table, key] == wider[table, key]
                "${folder.file}: [$table] $key says what ${wider.file} says".takeIf { same }
            } }
        } }.distinct()
        val shared = described.flatMap { model -> model.families.map { it to model } }.groupBy({ it.first.path }, { it.second }).filterValues { it.size > 1 }.flatMap { (family, members) -> inherited.flatMap { table ->
            members.map { it.own.keys(table).toSet() }.reduce(Set<String>::intersect).filter { key -> members.map { it.own[table, key]?.replace(it.id, "{codename}") }.distinct().size == 1 }
                .map { key -> "$family: every model of it says [$table] $key with the same text, so the family says it" }
        } }
        return repeated + shared
    }

    /** Every word that the scripts read too, for a comparison with `layered.py --dump`. */
    fun words(): String = described.joinToString("") { model ->
        val lines = model.own.items(ReleasePolicy.TABLE, ReleasePolicy.INSTALL).map { Triple(ReleasePolicy.TABLE, ReleasePolicy.INSTALL, it) }
        (TreeModel.shared.flatMap { table -> model.table(table).map { (key, word) -> Triple(table, key, word) } } + lines).joinToString("") { (table, key, word) -> "${model.id}\t$table\t$key\t$word\n" }
    }

    /** The words of [TreeModel.IMAGE] that are none of the layer. */
    private enum class RegistryWord { RECIPE, PROJECTOR, TEST_APPS, VERSION_CODE; val key = name.lowercase() }

    /** The fact of layer/models.tsv that has this name in [TreeModel.IMAGE] too, null if there is none. */
    private fun fact(key: String): String? = key.takeIf { (it.startsWith(LayerFact.WORD) && LayerTerm.fact(it.removePrefix(LayerFact.WORD)) != null) || LayerFact.entries.any { fact -> fact.key == it && fact != LayerFact.FLAG } }

    fun registry(): String = NOTE + (listOfNotNull(excluded.takeIf { it.isNotEmpty() }?.let { "[excluded]\nmembers = '${it.joinToString(" ", transform = TreeModel::id)}'\n" }) + models.map { model ->
        val policy = policies.getValue(model)
        fun device(key: String) = model.need(TreeModel.DEVICE, key)
        fun image(key: RegistryWord) = model.image(key.key)
        val rows = listOf("brand" to (model[TreeModel.DEVICE, "brand"] ?: device("vendor")), "vendor" to device("vendor"), "platform" to device("platform"), "line" to line(model), "family" to model[TreeModel.DEVICE, "family"],
            "abi" to device("abi"), "fs" to device("image_fs"), "hal" to device("hal_family"), "transport" to device("hal_transport"), "slots" to device("slots"), "flow" to device("install_flow"), "engine" to device("ota_engine"),
            "stock" to device("vendor_firmware"), "buildApps" to device("apps"), "testApps" to image(RegistryWord.TEST_APPS), "members" to model.codes.joinToString(" ") { it.lowercase() }, "recipe" to image(RegistryWord.RECIPE),
            "revision" to policy.revision, "decision" to policy.decision.name, "image" to "none".takeIf { policy.decision == Decision.HOLD }, "projector" to image(RegistryWord.PROJECTOR), "versionCode" to image(RegistryWord.VERSION_CODE))
        val candidates = policy.candidates.takeIf { it.isNotEmpty() }?.let { all -> "candidates = [${all.joinToString { "'$it'" }}]\n" }.orEmpty()
        "[model_${model.id}]\n" + rows.filter { it.second != null }.joinToString("") { (key, value) -> "$key = '$value'\n" } + candidates
    }).joinToString("\n")

    /** The line that a model belongs to, by the name of its folder. */
    private fun line(model: TreeModel): String? = model.families.firstNotNullOfOrNull { family -> family.path.split('/').takeIf { it.size == 4 && it[2] == "lines" }?.get(3) }

    /** Which stock may be installed for good, by the profile of the installer. A model without a profile has no row, and a stock without one is refused. */
    fun revisions(): String = NOTE + table(listOf("profile", "model", "version", "verdict"), models.flatMap { model ->
        val policy = policies.getValue(model)
        if (policy.profile == null) emptyList() else policy.install.map { listOf(policy.profile, it.code.lowercase(), it.stock.removePrefix("v"), it.verdict.name) }
    })

    fun starts(): String = NOTE + table(listOf("model", "stock", "source"), policies.values.flatMap { it.starts }.sortedBy { it.code }.map { listOf(it.code.lowercase(), it.stock, it.word) })

    /** Its first line is its format, so it has no note. */
    fun layer(): String = table(listOf(LayerFacts.KIND, LAYER_FORMAT), listOf(LayerFacts.header) + built.flatMap { model ->
        val facts = model.keys(TreeModel.IMAGE).filter { fact(it) != null }
        val (words, others) = facts.partition { it.startsWith(LayerFact.WORD) }
        LayerFact.entries.flatMap { fact ->
            if (fact == LayerFact.FLAG) PyText.words(model.image(FLAGS).orEmpty()).sorted().map { fact.key to it } + words.mapNotNull { word -> model.image(word)?.let { word to it } }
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
        val made = built.filter { PROJECTOR in PyText.words(it.need(TreeModel.DEVICE, "apps")) }.distinctBy { if (menus.of(it) == null) "build " + it.image(RegistryWord.PROJECTOR.key) else it.id }.map { "Projector-${it.id}\t$PROJECTOR\t${it.id}" }
        return (rows.take(at) + made + rows.drop(at).filterIndexed { index, _ -> at + index !in old }).joinToString("\n", postfix = "\n")
    }

    /** Every table by its name in the checkout. */
    fun all(): Map<String, String> = linkedMapOf("$MODULE/registry.toml" to registry(), "$MODULE/revisions.tsv" to revisions(), "$MODULE/layer/models.tsv" to layer(), "$MODULE/ci/live-starts.tsv" to starts(),
        "$MODULE/$PACKAGES".let { it to packages(read(it) ?: throw TreeRefused(it, "is not there")) },
    ) + InstallTables(policies).all() + ComputerTable(models).all() + KeyTable(models, read).all() + AppTables(described, menus, read).all()

    private fun table(head: List<String>, rows: List<List<String>>) = (listOf(head) + rows).joinToString("") { it.joinToString("\t") + "\n" }

    companion object {
        private const val MODULE = "image-plan"
        private const val PACKAGES = "apps/packages.tsv"
        private const val PROJECTOR = "LumenProjector"
        /** One key for all flags of an image. */
        private const val FLAGS = "flags"
        const val WRITER = "./gradlew :image-plan:modelTables -PmodelTablesWrite=true"
        private const val NOTE = "# Made of the files model.toml of the models and those of their families by $WRITER. Do not edit it.\n"

        fun of(root: Path): ModelTables = ModelTree.reader(root).let { read -> ModelTables(ModelTree(read), ModelTree.folders(root), read) }
    }
}

/** The first line in which [made] differs from [now], as a person looks for it. */
private fun different(name: String, now: String?, made: String): String {
    if (now == null) return "$name is not there"
    val (old, new) = now.split('\n') to made.split('\n')
    val at = old.indices.firstOrNull { it >= new.size || old[it] != new[it] } ?: old.size
    return "$name line ${at + 1} has \"${old.getOrNull(at) ?: "nothing"}\", and the models say \"${new.getOrNull(at) ?: "nothing"}\""
}

/** Every word as the scripts of the checkout [root] read it. The directory of the keys stays a name, so that this computer has no say in it. */
private fun scripts(root: Path): String {
    val program = ProcessBuilder("python3", "-B", "tools/devices/layered.py", "--dump", ".").directory(root.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).apply { environment()["LUMEN_KEYS"] = "{keys}" }.start()
    val said = program.inputStream.readBytes().decodeToString()
    require(program.waitFor() == 0) { "tools/devices/layered.py cannot read the models" }
    return said
}

/** Arguments: the checkout, and `write` or `check`. Every difference is a fault of the check, because a table that nobody wrote anew describes another model than its file does. */
fun main(args: Array<String>) {
    require(args.size == 2 && args[1] in setOf("write", "check")) { "BLOCKED: a checkout and write or check" }
    val root = Path.of(args[0]).toRealPath()
    try {
        val tables = ModelTables.of(root)
        val problems = tables.problems().toMutableList()
        val (words, theirs) = tables.words() to scripts(root)
        if (words != theirs) problems += "tools/devices/layered.py reads the models in another way than ModelTree.kt. " + different("its answer", theirs, words)
        for ((name, made) in tables.all()) {
            val file = root.resolve(name)
            val now = if (Files.isRegularFile(file, NOFOLLOW_LINKS)) Files.readString(file) else null
            if (now == made) continue
            if (args[1] == "check") problems += different(name, now, made) + ". ${ModelTables.WRITER} writes it"
            else if (problems.isEmpty()) { Files.writeString(file, made); println("MODEL TABLES wrote $name") }
        }
        for (problem in problems) System.err.println("MODEL TABLES $problem")
        if (problems.isNotEmpty()) exitProcess(1)
        println("MODEL TABLES models=${tables.models.size}, open for an installation ${tables.revisions().lines().count { it.endsWith("\t${Verdict.LIVE}") }} stocks")
    } catch (refused: IllegalArgumentException) {
        System.err.println("MODEL TABLES ${refused.message}")
        exitProcess(1)
    }
}
