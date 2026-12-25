// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import org.lumen.imageplan.PyText

/** [text] of a class in Java with each one of [blocks] in the place of a line `#`. */
internal fun javaSource(text: String, vararg blocks: List<String>): String = "// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0\n// ${AppTables.NOTE}\n" +
    blocks.fold(text.trimIndent()) { made, rows -> made.replaceFirst("\n#\n", rows.joinToString("") { "\n            $it" } + "\n") } + "\n"

/** [items] as the last lines of a call with a comma behind each but the last one. */
internal fun javaItems(items: List<String>): List<String> = items.mapIndexed { index, item -> "    $item" + if (index == items.lastIndex) "" else "," }

/**
 * What the apps and the two programs of the statistics have to know about every model, because they meet a projector that tells them its model code alone. They have no
 * checkout to look into, so each one carries its table. [read] gives a file of the checkout.
 */
internal class AppTables(private val models: List<TreeModel>, private val menus: ModelMenus, private val read: (String) -> String?) {
    /** The names that units and servers have used since before a folder had the name of its model code. They are never changed. */
    private val oldNames: Map<String, String> = read(ALIASES).orEmpty().lines().filter { it.isNotBlank() && !it.startsWith("#") }.associate { line -> line.split('\t').let { it[1] to it[0] } }
    private fun known(model: TreeModel): String = oldNames[model.id] ?: model.id
    /** Each code with its model. A code that two models had would get the wrong name from one of them. */
    private val codes: List<Pair<String, TreeModel>> = models.flatMap { model -> model.codes.map { it to model } }.sortedBy { it.first }.also { all ->
        all.groupBy { it.first }.values.firstOrNull { it.size > 1 }?.let { (first, second) -> throw TreeRefused(second.second.own.file, "the code ${first.first} belongs to ${first.second.id} too") }
    }

    private fun name(model: TreeModel) = model.need(TreeModel.DEVICE, "name")
    /** What the stock says as Build.DEVICE. Several models of one build say the same. */
    private fun device(model: TreeModel) = model[TreeModel.DEVICE, "family"] ?: model.id

    /** `XGIMI Z9X HB (G0130, G0148), XGIMI Z9X Flagship (G0118)`, with [of] for some codes of the model alone. */
    private fun label(model: TreeModel, of: List<String> = model.codes): String {
        val own = model.byCode(NAMES)
        return of.groupBy { own[it] ?: name(model) }.entries.joinToString(", ") { (name, codes) -> "$name (${codes.joinToString(", ")})" }
    }

    /** The name of a projector in the statistics. */
    fun statistics(): String = javaSource("""
        package org.lumen.stats;

        /** The model of a projector: ro.boot.xgimi.modelname -> the name in the statistics. */
        final class Models {
            private Models() {}

            /** The name of an XGIMI model, "" for one that Lumen does not know. */
            static String codename(String xgimiModel) {
                switch (xgimiModel == null ? "" : xgimiModel.trim()) {
        #
                    default: return "";
                }
            }
        }
    """, codes.map { (code, model) -> "case \"$code\": return \"${known(model)}\";" })

    /** What the stock phone remote of a model told the phone, `phone_remote` in [TreeModel.DEVICE]. */
    fun phoneRemotes(): String = javaSource("""
        package org.lumen.xgimi.phone;

        /** What the stock phone remote (com.xgimi.vcontrol) of one XGIMI model told the phone. */
        public final class VcontrolModels {
            /** Stock Build.DEVICE, sent as "device". */
            public final String device;
            /** Stock vcontrol versionCode, sent as "versioncode" in the connect reply. */
            public final int versionCode;
            public final String versionName;
            /** The model has autofocus (its menu profile has focus.af_now). */
            public final boolean autofocus;

            VcontrolModels(String device, int versionCode, String versionName, boolean autofocus) {
                this.device = device;
                this.versionCode = versionCode;
                this.versionName = versionName;
                this.autofocus = autofocus;
            }

            /** The row of an XGIMI model code; null when its stock has no phone remote or Lumen does not know it. */
            public static VcontrolModels of(String xgimiModel) {
                switch (xgimiModel == null ? "" : xgimiModel.trim()) {
        #
                    default: return null;
                }
            }
        }
    """, codes.mapNotNull { (code, model) -> remote(model, code)?.let { (version, name) -> "case \"$code\": return new VcontrolModels(\"${device(model)}\", $version, \"$name\", ${autofocus(model)});" } })

    /** The version code and the version name for [code]: the first two words, or `CODE:code:name` behind them. */
    private fun remote(model: TreeModel, code: String): Pair<String, String>? {
        val words = PyText.words(model[TreeModel.DEVICE, REMOTE] ?: return null)
        val rows = listOf(words.take(2)) + words.drop(2).map { it.split(':') }.onEach { row -> if (row.size != 3 || row[0] !in model.codes) wrongRemote(model, row.joinToString(":")) }.map { it.drop(1) }
        for (row in rows) if (row.size != 2 || !PyText.isDigits(row[0]) || !row[1].startsWith("v")) wrongRemote(model, row.joinToString(" "))
        val own = words.drop(2).indexOfFirst { it.startsWith("$code:") }
        return rows[own + 1].let { it[0] to it[1] }
    }

    private fun wrongRemote(model: TreeModel, what: String): Nothing = throw TreeRefused(checkNotNull(model.origin(TreeModel.DEVICE, REMOTE)), "[${TreeModel.DEVICE}] $REMOTE: \"$what\" is no version code and version name")

    private fun autofocus(model: TreeModel): Boolean = "focus.af_now" in menus.of(model)?.on.orEmpty()

    /** Which quality of screen mirroring the casting screen offers. */
    fun casting(): String = "# model\tcodename\tabi\tmirror_4k. $NOTE\n" + codes.mapNotNull { (code, model) ->
        model[CAST, "mirror_4k"]?.let { listOf(code, known(model), model.need(TreeModel.DEVICE, "abi"), it).joinToString("\t") + "\n" }
    }.joinToString("")

    /**
     * The DLP controller of a model. No projector can name it: `DlpType` of dlp.ini is the driver of the vendor, one for several chips, and nobody sends the command of the
     * chip that reads its part number. So it comes from a published fact, which stands beside the key in the file of the model.
     */
    fun controllers(): String = "# The DLP controller of each model code, read by DlpParts of lumen-about.\n# $NOTE\n" + codes.mapNotNull { (code, model) ->
        model[TreeModel.DEVICE, "dlp_controller"]?.let { "$code\t$it\n" }
    }.joinToString("")

    /**
     * The models on the stable AIDL interface of XGIMI. `gmpf_hash` names the rule for the hashes that the interface may answer with on their firmwares: `rs30-old` is
     * GmpfHash.RS30_OLD_RULE, so a word without such a rule does not compile.
     */
    fun interfaces(): String = javaSource("""
        package org.lumen.hal;

        import java.util.Arrays;
        import java.util.List;

        /** The rows of {@link GmpfModel}. */
        final class GmpfModels {
            private GmpfModels() {}

            static List<GmpfModel> rows() {
                return Arrays.asList(
        #
                );
            }
        }
    """, codes.mapNotNull { (code, model) -> model[TreeModel.DEVICE, GMPF_HASH]?.let { rule ->
        if (!ruleName.matches(rule)) throw TreeRefused(checkNotNull(model.origin(TreeModel.DEVICE, GMPF_HASH)), "[${TreeModel.DEVICE}] $GMPF_HASH: $rule is no name of a rule")
        "new GmpfModel(\"${model.id}\", \"$code\", GmpfHash.${rule.uppercase().replace('-', '_')}_RULE, \"${model[TreeModel.DEVICE, DETECTOR].orEmpty()}\")"
    } }.let(::javaItems))

    /** What the server of the statistics knows about the models: device names of the stock with their models, and what a page shows. */
    fun server(): String {
        val families = codes.groupBy({ device(it.second) }) { (code, model) -> code to known(model) }.mapValues { it.value.toMap() }
        val labels = models.associate { it.id to label(it) } + codes.associate { (code, model) -> code.lowercase() to label(model, listOf(code)) } + models.associate { known(it) to label(it) }
        return "FAMILIES = ${python(families)}\nNAMES = ${python(models.associate { known(it) to name(it) })}\nLABELS = ${python(labels)}\n"
    }

    /** What the tag of a release begins with, for the counter of the downloads. The longest one comes first, since one can begin like another. */
    fun downloads(): String {
        val tags = models.flatMap { model -> (listOfNotNull(model[CATALOG, "tag"]) + PyText.words(model[CATALOG, "tags_before"].orEmpty())).map { it.substringBefore("-{version}") to known(model) } }
        val all = (tags + formerTags).distinct().sortedWith(compareBy({ -it.first.length }, { it.first }, { it.second }))
        return "DEVICES = [${all.joinToString { (tag, model) -> "(\"$tag\", \"$model\")" }}]\n"
    }

    /** A dictionary as json.dumps writes it with an indent of four and sorted keys. */
    private fun python(of: Map<String, Any>, indent: String = ""): String = of.toSortedMap().entries.joinToString(",\n", "{\n", "\n$indent}") { (key, value) ->
        @Suppress("UNCHECKED_CAST") val said = if (value is Map<*, *>) python(value as Map<String, Any>, "$indent    ") else "\"$value\""
        "$indent    \"$key\": $said"
    }

    /** The file [name] with [block] between its two marks. */
    private fun within(name: String, block: String): String {
        val now = read(name) ?: throw TreeRefused(name, "is not there")
        val (from, to) = now.indexOf(BEGIN) to now.indexOf(END)
        if (from < 0 || to < from) throw TreeRefused(name, "has no lines \"${BEGIN.trim()}\" and \"${END.trim()}\"")
        return now.take(from + BEGIN.length) + block + now.drop(to)
    }

    /** Every table by its name in the checkout. */
    fun all(): Map<String, String> = linkedMapOf(
        "apps/core/lumen-stats/src/org/lumen/stats/Models.java" to statistics(),
        "vendors/xgimi/modules/xgimi-phone-remote/src/org/lumen/xgimi/phone/VcontrolModels.java" to phoneRemotes(),
        "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfModels.java" to interfaces(),
        "apps/airplay/assets/cast/models.tsv" to casting(),
        "vendors/xgimi/modules/lumen-about/assets/lumen_about/dlp_parts.tsv" to controllers(),
        SERVER to within(SERVER, server()),
        DOWNLOADS to within(DOWNLOADS, downloads()))

    companion object {
        private const val ALIASES = "devices/ALIASES.tsv"
        private const val REMOTE = "phone_remote"
        const val GMPF_HASH = "gmpf_hash"
        /** The service of the vendor that looks for a person in front of the projector, if it has one of its own. */
        private const val DETECTOR = "person_detector"
        private val ruleName = Regex("[a-z0-9]+(-[a-z0-9]+)*")
        /** The own names of some codes of a model. */
        const val NAMES = "model_names"
        private const val CAST = "cast"
        private const val CATALOG = "catalog"
        const val SERVER = "tools/stats/server/lumen_stats.py"
        const val DOWNLOADS = "tools/stats/github_downloads.py"
        const val NOTE = "Made of the files model.toml by ${ModelTables.WRITER}. Do not edit it."
        const val BEGIN = "# BEGIN GENERATED by ${ModelTables.WRITER}: do not edit\n"
        const val END = "# END GENERATED\n"
        /** Tags that no model names: Lumen OS Live, the HB before 1.0.8 and the Z9X up to 1.0.7. */
        private val formerTags = listOf("lumen-installer" to "installer", "hb" to "goat_elegant", "v" to "horse_popular")
    }
}
