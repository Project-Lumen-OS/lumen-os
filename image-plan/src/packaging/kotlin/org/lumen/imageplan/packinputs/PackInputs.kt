// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Edit
import org.lumen.imageplan.FileCapability
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ModelPackages
import org.lumen.imageplan.Node
import org.lumen.imageplan.Payload
import org.lumen.imageplan.SYSTEM
import org.lumen.imageplan.above
import org.lumen.imageplan.inSystem
import org.lumen.imageplan.packinputs.PackInputsIssue.*
import org.lumen.imageplan.systemlayer.LayerChange

/** One node of an image as its reader or its description has it. [capability] are the stored bytes in hex, null without any. */
internal data class ImageNode(val node: Node, val capability: String?) {
    val text get() = PackReview.text(node) + capability?.let { " capability $it" }.orEmpty()
}

/**
 * How many new directories are like all directories beside them, how many have none beside them that could confirm their rule,
 * and which ones are only like one of several kinds beside them, with what they get.
 */
internal class PackGround(val same: Int, val mixed: Map<String, ImageAttributes>, val none: Int)

/**
 * What the partition of one model has to be: the recorded base, the [change] of the system layer, and the finished packages with the directories above them. A package that the base already
 * has unchanged is a refusal, because an edit has to change something. The layer never touches a path of a package, see LayerWork.
 * Nothing here is an approval. What a person has reviewed is only compared, see [difference].
 */
internal class PackInputs(
    private val layout: AppLayout, private val records: PackRecords, packages: ModelPackages, private val change: LayerChange? = null, /** The same change with the values of a review, see PackReview. */ reviewed: LayerChange? = change,
) {
    private val base = records.nodes.associate { it.path to it.node }

    /** App files and the directories above them that the base does not have, as they are in the partition. */
    val apps: Map<String, Node> = layout.entries.zip(packages.apks).associate { (entry, apk) ->
        val path = inSystem(entry.path)
        val before = base[path]
        demand(before == null || before.payload is Payload.Regular, APP_PLACE, "inventory.tsv has no file in the place of ${entry.app}", path)
        val after = Node(Payload.Regular(apk.size, apk.pin), entry.attributes)
        demand(before != after, APP_UNCHANGED, "inventory.tsv already has the file of ${entry.app} unchanged", path)
        path to after
    }
    val directories: Map<String, Node>

    init {
        demand(base[SYSTEM]?.payload == Payload.Directory, SYSTEM_ROOT, "inventory.tsv has no directory $SYSTEM")
        val replaced = apps.keys + change?.after?.keys.orEmpty()
        records.capabilities.keys.firstOrNull { it in replaced }?.let { throw PackInputsRefused(CAPABILITY_REPLACED, "capabilities.tsv has a row for a file that the image does not take from the base", it) }
        val all = apps.keys.flatMap(::above).toSortedSet()
        for (path in all) base[path]?.let { demand(it.payload == Payload.Directory, NOT_A_DIRECTORY, "inventory.tsv has something else in the place of a directory", path) }
        directories = (all - base.keys).associateWith { Node(Payload.Directory, PackDirectories.attributes) }
    }

    private fun changed(change: LayerChange?): Map<String, Node?> = change?.after.orEmpty() + directories + apps

    /** What the packed partition has to be: every path with its node, and the permitted set of those files that have one. */
    val final: Map<String, Node> = changed(change).let { new -> base - new.keys + new.mapNotNull { (path, node) -> node?.let { path to it } } }
    val capabilities: Map<String, ULong> get() = records.capabilities

    /** The same in the words of a reader of images. */
    fun wanted(): Map<String, ImageNode> = final.mapValues { (path, node) -> ImageNode(node, capabilities[path]?.let(FileCapability::hex)) }

    /** No image has a file whose content was blanked in the published base. */
    fun requireWhole() = records.base.blanked.firstOrNull { path -> final[path]?.payload == base.getValue(path).payload }.let { demand(it == null, BLANKED, "the image would have a file of the base whose content was blanked for the publication", it) }

    /** Every app lies in its place, and its bytes must not lie anywhere else. */
    fun requireOnce() {
        val sums = apps.values.map { (it.payload as Payload.Regular).sha256 }.toSet()
        final.entries.firstOrNull { (path, node) -> path !in apps && (node.payload as? Payload.Regular)?.sha256 in sums }?.let { throw PackInputsRefused(APP_TWICE, "the image has the package of an app in a second place", it.key) }
    }

    /**
     * A new directory has to have the mode, owner and label of the directories that the base already has beside it, in the same
     * parent. If those differ from each other, it has to be like one of them, and the answer names it.
     */
    fun ground(): PackGround {
        fun parent(path: String) = path.substringBeforeLast('/', "")
        val beside = base.filter { (path, node) -> path.isNotEmpty() && node.payload == Payload.Directory }.entries
            .groupBy({ parent(it.key) }) { it.value.attributes }.mapValues { it.value.toSet() }
        val kinds = directories.map { (path, node) ->
            val known = beside[parent(path)].orEmpty()
            demand(known.isEmpty() || node.attributes in known, RULE_DIFFERENT, "a directory that the packages add has other attributes than the directories beside it", path)
            path to known.size
        }
        return PackGround(kinds.count { it.second == 1 }, kinds.filter { it.second > 1 }.associate { (path, _) -> path to directories.getValue(path).attributes }, kinds.count { it.second == 0 })
    }

    /** Every directory that a package has for itself is as [PackDirectories] says, also one that the base has already. Asked before anything is copied. */
    fun requireDirectories() {
        for (path in PackDirectories.own(layout).map(::inSystem))
            demand(final[path]?.attributes == PackDirectories.attributes, LAYER_RULE, "the directory of an app has another mode, owner or label than ${PackDirectories.attributes.run { "$mode $uid $gid $label" }}", path)
    }

    /**
     * What is behind the digest of the reviewed delta: every path that differs from the base, with its node before and after. The property files have the values of a review in them. A review is
     * about the base as its Android build made it, so it stays good if other files of it are blanked in the published image.
     */
    val edits: List<Edit> by lazy { changed(reviewed).map { (path, node) -> Edit(path, recorded[path], node) } }
    private val recorded by lazy { records.base.recorded.associate { it.path to it.node } }

    /** These inputs in the form of a review, for the person who looks at them and for [difference]. Nobody has looked, and no check takes it for one. */
    val draft: PackReview by lazy {
        val digests = ReviewDigests(layout, records.base.ground)
        PackReview(digests.inventory(recorded), digests.delta(edits), digests.policy(final), digests.capabilities(capabilities), change?.pathsSha256 ?: LayerChange.NONE, edits.map(PackReview::mark).toSet())
    }

    /** What is otherwise than the reviewed state of this model. */
    val difference by lazy { PackDifference(records.review, draft, edits) }
}
