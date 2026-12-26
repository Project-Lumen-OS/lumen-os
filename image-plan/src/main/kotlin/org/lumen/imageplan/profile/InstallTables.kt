// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import org.lumen.imageplan.Verdict

/**
 * What the installer in a trial of Lumen OS knows about the projectors: the rules for the partitions of each one, and the decision of the owner about each of its stock
 * versions, [ReleasePolicy.install]. The installer refuses every version that has no row, so an unknown one is not written down anywhere. [policies] are those of all models.
 */
internal class InstallTables(policies: Map<TreeModel, ReleasePolicy>) {
    private val open = policies.filterValues { it.profile != null }

    /** How the partitions of a model lie and what may be done with them. Profile.java has a function of the same name for each one, and FwModel.java a row. */
    private enum class Layout { HB, Z9X, X50, RS20, RS30; val word = name.lowercase() }

    private fun layout(model: TreeModel): Layout = model.need(TreeModel.INSTALLER, LAYOUT).let { said ->
        Layout.entries.singleOrNull { it.word == said } ?: throw TreeRefused(checkNotNull(model.origin(TreeModel.INSTALLER, LAYOUT)), "[${TreeModel.INSTALLER}] $LAYOUT is one of ${Layout.entries.joinToString { it.word }}, not $said")
    }

    /** The name that the stock of [code] has for itself. The installer takes a projector that says another one for a unit with the firmware of a sister, so each open stock needs it. */
    private fun product(model: TreeModel, code: String): String = model.byCode(PRODUCTS)[code]
        ?: model[TreeModel.DEVICE, "product"].takeIf { code == model.codes.first() }
        ?: throw TreeRefused(model.own.file, "[${TreeModel.DEVICE}] has no product name of the stock of $code, which is open for an installation")

    private fun name(model: TreeModel, code: String): String = model.byCode(AppTables.NAMES)[code] ?: model.need(TreeModel.DEVICE, "name")

    private fun profiles(): List<String> = open.map { (model, policy) ->
        val code = model.codes.first()
        "Profile.${layout(model).word}(${literals(policy.profile, code, name(model, code))})"
    }

    private fun rows(): List<String> = open.flatMap { (model, policy) -> policy.install.map { line ->
        val refused = line.verdict == Verdict.REFUSE
        val told = literals(policy.profile, line.code, name(model, line.code), line.stock.removePrefix("v"))
        val asked = literals(if (refused) null else product(model, line.code), if (refused) null else model[TreeModel.INSTALLER, BLOBS], line.why)
        "new Revisions.Row($told, RevisionVerdict.${line.verdict}, $asked)"
    } }

    fun java(): String = javaSource("""
        package org.lumen.dsuinstall;

        import java.util.Arrays;
        import java.util.List;

        /** The projectors that this installer knows, and what was decided about their stock versions. */
        final class InstallModels {
            private InstallModels() {}

            /** One for each image. */
            static List<Profile> profiles() {
                return Arrays.asList(
        #
                );
            }

            /** One for each model code and stock version. A version without one is refused ({@link Revisions#lookup}). */
            static List<Revisions.Row> rows() {
                return Arrays.asList(
        #
                );
            }
        }
    """, javaItems(profiles()), javaItems(rows()))

    /** Which partitions belong to the firmware of a projector follows from the same word as what may be done with them, for the installer and for the updates. */
    fun codes(): String = javaSource("""
        package org.lumen.fwcopy;

        /** Which {@link FwModel} each model code has, layout in the table [installer] of its model. */
        final class FwCodes {
            private FwCodes() {}

            /** Its family, null for a model that Lumen OS is not installed on. */
            static String family(String xgimiModel) {
                switch (xgimiModel == null ? "" : xgimiModel) {
        #
                    default: return null;
                }
            }
        }
    """, open.keys.flatMap { model -> model.codes.map { it to layout(model) } }.sortedBy { it.first }.map { (code, layout) -> "case \"$code\": return \"${layout.word}\";" })

    fun all(): Map<String, String> = linkedMapOf(FILE to java(), CODES to codes())

    private fun literals(vararg texts: String?) = texts.joinToString { text -> if (text == null) "null" else "\"${text.replace("\\", "\\\\").replace("\"", "\\\"")}\"" }

    companion object {
        const val FILE = "vendors/xgimi/apps/live-installer/src/org/lumen/dsuinstall/InstallModels.java"
        const val CODES = "vendors/xgimi/modules/lumen-fwcopy/src/org/lumen/fwcopy/FwCodes.java"
        private const val LAYOUT = "layout"
        private const val BLOBS = "blobs_set"
        private const val PRODUCTS = "model_products"
    }
}
