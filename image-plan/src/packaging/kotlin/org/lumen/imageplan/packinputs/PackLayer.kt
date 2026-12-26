// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.imageanswers.AnswerRow as Row
import org.lumen.imageplan.imagepolicy.ImagePolicy
import org.lumen.imageplan.packinputs.PackInputsIssue.*
import org.lumen.imageplan.systemlayer.LayerBase
import org.lumen.imageplan.systemlayer.LayerChange
import org.lumen.imageplan.systemlayer.LayerContract
import org.lumen.imageplan.systemlayer.LayerFiles
import org.lumen.imageplan.systemlayer.LayerInputs
import org.lumen.imageplan.systemlayer.LayerPlan
import org.lumen.imageplan.systemlayer.LayerState
import org.lumen.imageplan.systemlayer.LayerTools
import org.lumen.imageplan.systemlayer.LayerValues
import org.lumen.imageplan.systemlayer.LayerWork

/** The directory that a package brings along. It has one owner, mode and label in every image, and because no row of a layer makes it, this is the only place that says so. */
internal object PackDirectories {
    val attributes = ImageAttributes("0755", 0, 0, "u:object_r:system_file:s0")

    /**
     * Those that a package of [layout] has for itself, below the system directory: they have the name of the package. Any other one is shared by many, as product/overlay, or it is the one of
     * a package of the base whose place ours takes, and has what the base gives it.
     */
    fun own(layout: AppLayout): Set<String> = layout.entries.map { it.path.substringBeforeLast('/') to it.app }.filter { (path, app) -> path.substringAfterLast('/') == app }.map { it.first }.toSet()
}

/** The system layer of one model: the rows of its [plan] and the [files] that they name. All of them are read and compared with each other here, before anything of the base is looked at. */
internal class PackLayer(val plan: LayerPlan, files: LayerFiles, private val records: PackRecords, private val tools: LayerTools) {
    val inputs: LayerInputs = plan.also(LayerContract::require).let { LayerInputs.load(files, it) }
    private val policy: ImagePolicy = tools.policy(files)
    /** Every file of the checkout that decides the change, with its SHA-256: the inputs of the rows and the tables of the policy. */
    val sources: List<Pair<String, String>> = inputs.files(files) + policy.sources.map { (file, sha256) -> "${files.path(file)}" to sha256 }

    /**
     * The change of the recorded base. [apps] are the package files by their place, [tree] has the files of the base. Whoever looks for more
     * than the first refusal gives the plan again as [asked], without a question that was refused. The [values] are
     * those of the image, or those of its review.
     */
    fun change(apps: Map<String, Path>, tree: Path, asked: LayerPlan = plan, values: LayerValues = records.layer): LayerChange {
        demand(tree.isAbsolute && Files.isDirectory(tree, NOFOLLOW_LINKS) && tree.toRealPath() == tree, TREE_MISSING, "the base tree is not a directory")
        val base = LayerBase(records.root.prefix, records.nodes.associate { it.path to it.node }, records.nodes.filter { it.capability != 0uL }.map { it.path }.toSet(), apps, tree)
        return LayerWork(asked, inputs, values, base, tools, policy).run()
    }

    /** What stage.tsv says about it. Files are counted with links. The last rows count what is left for the images of the model, see layer/left.tsv. */
    fun summary(change: LayerChange): List<List<String>> = listOf(Row.LAYER.row(plan.recipe, inputs.sha256), Row.LAYER_VERSION.row(records.layer.version, records.layer.buildId)) + listOfNotNull(records.layer.sourceCommit?.let { Row.LAYER_SOURCE_COMMIT.row(it) }) + listOf(
        Row.LAYER_ADDED_FILES.row(change.added.files), Row.LAYER_REMOVED_FILES.row(change.removed.files), Row.LAYER_EDITED_FILES.row(change.edited.files),
        Row.LAYER_ADDED_DIRECTORIES.row(change.added.directories), Row.LAYER_REMOVED_DIRECTORIES.row(change.removed.directories), Row.LAYER_EDITED_DIRECTORIES.row(change.edited.directories),
        Row.LAYER_UNCHANGED_ROWS.row(change.unchanged), Row.LAYER_CHANGES.row(change.pathsSha256)) + LayerState.entries.map { state -> row(state).row(plan.left.count { it.state == state }) }

    /** The row that counts the facts in this state. A state that has none here does not compile. */
    private fun row(state: LayerState): Row = when (state) {
        LayerState.KEY -> Row.LAYER_KEY_ROWS
        LayerState.STOCK_DATA -> Row.LAYER_STOCK_DATA_ROWS
        LayerState.INPUT_MISSING -> Row.LAYER_INPUT_MISSING_ROWS
        LayerState.IN_PART -> Row.LAYER_IN_PART_ROWS
        LayerState.OPEN -> Row.LAYER_OPEN_ROWS
    }
}
