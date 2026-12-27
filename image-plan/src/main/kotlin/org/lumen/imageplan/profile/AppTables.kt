// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import org.lumen.models.Model
import org.lumen.models.ModelRefused
import org.lumen.models.words

/** [text] of a class in Java with each one of [blocks] in the place of a line `#`. */
internal fun javaSource(text: String, vararg blocks: List<String>): String = "// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0\n// ${AppTables.NOTE}\n" +
    blocks.fold(text.trimIndent()) { made, rows -> made.replaceFirst("\n#\n", rows.joinToString("") { "\n            $it" } + "\n") } + "\n"

/** [items] as the last lines of a call with a comma behind each but the last one. */
internal fun javaItems(items: List<String>): List<String> = items.mapIndexed { index, item -> "    $item" + if (index == items.lastIndex) "" else "," }

/**
 * What the apps have to know about every model, because they meet a projector that tells them its model code alone. They have no checkout to look into, so each one carries
 * its table. [published] is the one for programs that are not in this repository.
 */
internal class AppTables(private val models: List<Model>, private val menus: ModelMenus) {
    /** Each code with its model. A code that two models had would get the wrong name from one of them. */
    private val codes: List<Pair<String, Model>> = models.flatMap { model -> model.codes.map { it to model } }.sortedBy { it.first }.also { all ->
        all.groupBy { it.first }.values.firstOrNull { it.size > 1 }?.let { (first, second) -> throw ModelRefused(second.second.own.file, "the code ${first.first} belongs to ${first.second.id} too") }
    }

    /** The name of a projector in the statistics. */
    fun statistics(): String = javaSource("""
        package org.lumen.stats;

        /** The model code of a projector -> its name in the statistics. */
        final class Models {
            private Models() {}

            /** "" for a code that Lumen does not know. */
            static String codename(String code) {
                switch (code == null ? "" : code.trim()) {
        #
                    default: return "";
                }
            }
        }
    """, codes.map { (code, model) -> "case \"$code\": return \"${model.knownAs}\";" })

    /** What the stock phone remote of a model told the phone, `phone_remote` in [Model.DEVICE]. */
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
    """, codes.mapNotNull { (code, model) -> remote(model, code)?.let { (version, name) -> "case \"$code\": return new VcontrolModels(\"${model.deviceName}\", $version, \"$name\", ${autofocus(model)});" } })

    /** The version code and the version name for [code]: the first two words, or `CODE:code:name` behind them. */
    private fun remote(model: Model, code: String): Pair<String, String>? {
        val all = words(model[Model.DEVICE, REMOTE] ?: return null)
        val rows = listOf(all.take(2)) + all.drop(2).map { it.split(':') }.onEach { row -> if (row.size != 3 || row[0] !in model.codes) wrongRemote(model, row.joinToString(":")) }.map { it.drop(1) }
        for (row in rows) if (row.size != 2 || row[0].toUIntOrNull() == null || !row[1].startsWith("v")) wrongRemote(model, row.joinToString(" "))
        val own = all.drop(2).indexOfFirst { it.startsWith("$code:") }
        return rows[own + 1].let { it[0] to it[1] }
    }

    private fun wrongRemote(model: Model, what: String): Nothing = model.refuse(Model.DEVICE, REMOTE, "has \"$what\", which is no version code and version name")

    private fun autofocus(model: Model): Boolean = "focus.af_now" in menus.of(model)?.on.orEmpty()

    /** Which quality of screen mirroring the casting screen offers. */
    fun casting(): String = "# model\tcodename\tabi\tmirror_4k. $NOTE\n" + codes.mapNotNull { (code, model) ->
        model[Model.CAST, "mirror_4k"]?.let { listOf(code, model.knownAs, model.device("abi"), it).joinToString("\t") + "\n" }
    }.joinToString("")

    /**
     * The DLP controller of a model. No projector can name it: `DlpType` of dlp.ini is the driver of the vendor, one for several chips, and nobody sends the command of the
     * chip that reads its part number. So it comes from a published fact, which stands beside the key in the file of the model.
     */
    fun controllers(): String = "# The DLP controller of each model code, read by DlpParts of lumen-about.\n# $NOTE\n" + codes.mapNotNull { (code, model) ->
        model[Model.DEVICE, "dlp_controller"]?.let { "$code\t$it\n" }
    }.joinToString("")

    /**
     * The models whose apps ask for the firmware before they send something to the stable AIDL interface of XGIMI, each with the answers that the interface may give on its firmwares: that of the main one
     * everywhere, and every other one on its own firmware alone.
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
    """, codes.filter { (_, model) -> asksFirmware(model) }.map { (code, model) ->
        val firmwares = checkNotNull(model.hal).firmwares
        val rule = listOf(firmwares.first().answer) + firmwares.drop(1).filter { it.answer != firmwares.first().answer }.flatMap { listOf(it.version, it.answer) }
        "new GmpfModel(\"${model.id}\", \"$code\", new HashRule(${rule.joinToString(", ") { "\"$it\"" }}), \"${model[Model.DEVICE, DETECTOR].orEmpty()}\")"
    }.let(::javaItems))

    /**
     * The one table for whoever meets a projector from outside of this repository: a model code with the name that the statistics have always had for its model, the
     * device name of the stock, what users see, and what the tags of its releases begin with or began with. The main code of a model comes before its other ones.
     */
    fun published(): String = "# Every model code of a projector, for programs outside of this repository. The server of the statistics has a copy of this table.\n# $NOTE\n" +
        "code\tknown\tdevice\tname\ttags\n" + models.joinToString("") { model ->
            val tags = model.slugs.joinToString(" ").ifEmpty { "-" }
            model.codes.joinToString("") { code -> listOf(code, model.knownAs, model.deviceName, model.editionName(code), tags).joinToString("\t") + "\n" }
        }

    /** Every table by its name in the checkout. */
    fun all(): Map<String, String> = linkedMapOf(
        "apps/core/lumen-stats/src/org/lumen/stats/Models.java" to statistics(),
        "vendors/xgimi/modules/xgimi-phone-remote/src/org/lumen/xgimi/phone/VcontrolModels.java" to phoneRemotes(),
        "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfModels.java" to interfaces(),
        "apps/airplay/assets/cast/models.tsv" to casting(),
        "vendors/xgimi/modules/lumen-about/assets/lumen_about/dlp_parts.tsv" to controllers(),
        PUBLISHED to published())

    companion object {
        private const val REMOTE = "phone_remote"
        /** The adapter whose app has rows that only some firmwares of a model have, see GmpfFirmware. */
        private const val BY_FIRMWARE = "mt9681-aidl"
        /** The service of the vendor that looks for a person in front of the projector, if it has one of its own. */
        private const val DETECTOR = "person_detector"
        /** Whether the firmware of a projector of [model] decides what its menu shows. */
        fun asksFirmware(model: Model): Boolean = model[Model.DEVICE, "hal_family"] == BY_FIRMWARE
        const val PUBLISHED = "devices/models.tsv"
        const val NOTE = "Made of the files model.toml by ${ModelTables.WRITER}. Do not edit it."
    }
}
