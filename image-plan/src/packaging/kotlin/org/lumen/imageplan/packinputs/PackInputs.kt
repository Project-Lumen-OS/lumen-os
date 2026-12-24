// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Path
import org.lumen.imageplan.AppLabels
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Content
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.ImageMetadataWriter.Kind
import org.lumen.imageplan.ImageMetadataWriter.VerifiedInventory
import org.lumen.imageplan.ImageMetadataWriter.VerifiedNode
import org.lumen.imageplan.Planner
import org.lumen.imageplan.PrepackTreeAudit.ApprovedDelta
import org.lumen.imageplan.PrepackTreeAudit.AttributeEntry
import org.lumen.imageplan.PrepackTreeAudit.BaseInventory
import org.lumen.imageplan.PrepackTreeAudit.Binding
import org.lumen.imageplan.PrepackTreeAudit.Edit
import org.lumen.imageplan.PrepackTreeAudit.EffectivePolicy
import org.lumen.imageplan.PrepackTreeAudit.Entry
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.baseproof.BaseProofReason
import org.lumen.imageplan.baseproof.ReviewedSystemBase
import org.lumen.imageplan.dirpolicy.DirPolicyExceptions
import org.lumen.imageplan.dirpolicy.dirPolicyKey
import org.lumen.imageplan.dirpolicy.dirPolicyRegister
import org.lumen.imageplan.inputreceipt.InputReceipt
import org.lumen.imageplan.inputreceipt.InputUse
import org.lumen.imageplan.inputreceipt.InventoryRecord
import org.lumen.imageplan.inputreceipt.PresentedInput
import org.lumen.imageplan.inputreceipt.RefusedInput
import org.lumen.imageplan.inputreceipt.RestoredBase
import org.lumen.imageplan.inputreceipt.RevisionRecord
import org.lumen.imageplan.inputreceipt.UseRecord
import org.lumen.imageplan.packchain.PackRequest
import org.lumen.imageplan.packchain.PackRoute
import org.lumen.imageplan.packinputs.PackInputsIssue.*
import org.lumen.imageplan.packwire.PackWirePlanExport
import org.lumen.imageplan.receiptbind.ReceiptBindRefused
import org.lumen.imageplan.systemlayer.LayerChange
import org.lumen.imageplan.treebind.TreeBind
import org.lumen.imageplan.treebind.TreeBindDeclared
import org.lumen.imageplan.treebind.TreeBindDigest
import org.lumen.imageplan.treebind.TreeBindInput
import org.lumen.imageplan.treebind.TreeBindKey
import org.lumen.imageplan.treebind.TreeBindReview
import org.lumen.imageplan.treebind.TreeBindRootReview

/** What the descriptions of these records are for: the layout that the registry gives this pair, on the base with this image. */
private fun PackRecords.key(layout: AppLayout, image: String = subject.imageSha256) = subject.run { TreeBindKey(model, stock, sourceId, Binding(layout.identity, image, "system")) }

/**
 * How many new directories are like all directories beside them, how many have none beside them that could confirm their rule,
 * and which ones are only like one of several kinds beside them, with what they get.
 */
internal class PackGround(val same: Int, val mixed: Map<String, ImageAttributes>, val none: Int)

/**
 * Recorded facts and finished packages put together for [PackRoute]. The change of the base follows from the layout, the rules and
 * the apps alone: every directory that they add and every app file. An app that the base already has in its place with the same
 * content and attributes is a refusal: an edit has to change something, and without its edit the delta would say nothing about that app.
 * A system layer adds its own [change], which is worked out from the files of the base. It never touches a path of an app.
 * Nothing here is an approval. What a person has reviewed is only compared, see [difference].
 */
internal class PackInputs(
    private val planner: Planner, private val labels: AppLabels, val layout: AppLayout,
    private val records: PackRecords, contents: List<Content>, private val change: LayerChange? = null, /** The same change with the values of a review, see PackReview. */ reviewed: LayerChange? = change, private val restored: Collection<RestoredBase> = emptyList(),
) {
    private val subject = records.subject
    private val layered: Map<String, Node?> = change?.after.orEmpty()
    private val key = records.key(layout)
    private val binding = key.binding
    private val base = records.nodes.associate { it.path to it.node }

    /** App files and the directories above them that the base does not have, as they are in the partition. */
    val apps: Map<String, Node>
    val directories: Map<String, Node>

    init {
        val prefix = records.root.prefix
        demand(base[prefix]?.payload == Payload.Directory, SYSTEM_ROOT, "inventory.tsv has no directory $prefix")
        val places = records.root.place(layout)
        val sizes = contents.associateBy { it.app }
        val declared = labels.attributes(layout) // refuses a pair without a declared owner and label
        apps = layout.entries.zip(places).associate { (entry, placed) ->
            val before = base[placed.path]
            demand(before == null || before.payload is Payload.Regular, APP_PLACE, "inventory.tsv has no file in the place of ${entry.app}", placed.path)
            val content = sizes.getValue(entry.app)
            val after = Node(Payload.Regular(content.size, content.sha256), declared.getValue(entry.path))
            demand(before != after, APP_UNCHANGED, "inventory.tsv already has the file of ${entry.app} unchanged", placed.path)
            placed.path to after
        }
        records.capabilities?.rows?.firstOrNull { it.relativePath in apps }?.let {
            throw PackInputsRefused(CAPABILITY_REPLACED, "capabilities.tsv has a row for a file that an app replaces", it.relativePath)
        }
        val above = apps.keys.flatMap { path ->
            generateSequence(path.substringBeforeLast('/', "")) { it.substringBeforeLast('/', "") }.takeWhile { it.isNotEmpty() }
        }.toSortedSet()
        val rules = records.rules.associateBy { dirPolicyKey(prefix, it.path) }
        for (path in above) base[path]?.let { demand(it.payload == Payload.Directory, NOT_A_DIRECTORY, "inventory.tsv has something else in the place of a directory", path) }
        directories = (above - base.keys).associateWith { path -> rules.getValue(path).let { rule -> Node(Payload.Directory, ImageAttributes(checkNotNull(rule.mode), rule.uid, rule.gid, rule.label)) } }
    }

    /** What the packed partition has to be. */
    val final: Map<String, Node> = base - layered.keys + layered.mapNotNull { (path, node) -> node?.let { path to it } } + directories + apps

    /** No image has a file whose content was blanked in the published base. */
    fun requireWhole() = records.base.blanked.firstOrNull { path -> final[path]?.payload == base.getValue(path).payload }.let { demand(it == null, BLANKED, "the image would have a file of the base whose content was blanked for the publication", it) }

    private val inventory = inventory(key, base)
    private val delta = delta(key, base, layered)
    private val policy = policy(key)
    private fun inventory(key: TreeBindKey, base: Map<String, Node>) = TreeBindDeclared(key, BaseInventory(key.binding, base.map { Entry(it.key, it.value) }))
    private fun delta(key: TreeBindKey, base: Map<String, Node>, layered: Map<String, Node?>) = TreeBindDeclared(key, ApprovedDelta(key.binding, (layered + directories + apps).map { (path, node) -> Edit(path, base[path], node) }))
    private fun policy(key: TreeBindKey) = TreeBindDeclared(key, EffectivePolicy(key.binding, final.map { AttributeEntry(it.key, it.value.attributes) }))

    /**
     * The recorded capabilities of the base with the reviewed rows that allow them. A node that is created here has none.
     * The known types are those of the labels in the base and the ones that the table of a layer names. No policy is read, so an
     * app or rule with another type is refused.
     */
    val evidence: VerifiedInventory = run {
        val masks = records.nodes.associate { it.path to it.capability } - apps.keys
        VerifiedInventory(binding.run { ImageMetadataWriter.Binding(layoutId, baseArtifactSha256, partition) },
            final.map { (path, node) ->
                VerifiedNode(path, when (node.payload) {
                    Payload.Directory -> Kind.DIRECTORY
                    is Payload.Regular -> Kind.REGULAR
                    is Payload.Symlink -> Kind.SYMLINK
                }, if (path in apps || path in directories || path in layered) 0uL else masks.getValue(path))
            }, base.values.map { it.attributes.label!!.split(':')[2] }.toSet() + change?.types.orEmpty(), records.capabilities)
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
        for (path in PackDirectories.own(layout).map { dirPolicyKey(records.root.prefix, it) })
            demand((directories[path] ?: base[path])?.attributes == PackDirectories.attributes, LAYER_RULE, "the directory of an app has another mode, owner or label than ${PackDirectories.attributes.run { "$mode $uid $gid $label" }}", path)
    }

    /** The three documents about the base. Each of them names this pair, and all of them follow from the same records. */
    private fun receipt() = records.base.run {
        val subject = records.subject
        val sha256 = TreeBindDigest.inventory(inventory)
        InputReceipt(planner.registry, listOf(RevisionRecord(subject, sources)), listOf(InventoryRecord(subject, sourcesSha256, sha256, origin, decision)),
            listOf(UseRecord(subject, sourcesSha256, sha256, InputUse.PACKAGING, "one local unsigned image")), this@PackInputs.restored)
    }

    /** The check of the documents alone, so that nothing is copied for a base that may not be packaged. No image is opened. */
    fun requireDocuments() {
        val answer = receipt().verify(subject, InputUse.PACKAGING, PresentedInput(null, records.base.sources, TreeBindDigest.inventory(inventory)))
        if (answer !is RefusedInput || answer.proof?.reason != BaseProofReason.NO_INPUT) throw ReceiptBindRefused(answer as RefusedInput)
    }

    /** A review is about the base as its Android build made it, so it stays good if other files of it are blanked in the published image. */
    private val reviewKey = records.key(layout, records.base.ground.image)
    private val reviewable = records.base.recorded.associate { it.path to it.node }.let { recorded -> inventory(reviewKey, recorded) to delta(reviewKey, recorded, reviewed?.after.orEmpty()) }

    private fun capable(binding: Binding) = records.capabilities?.let { TreeBindDigest.capabilities(binding.run { ImageMetadataWriter.Binding(layoutId, baseArtifactSha256, partition) }, it) }

    /** These inputs in the form of a review, for the person who looks at them and for [difference]. Nobody has looked, and no check takes it for one. */
    val draft: PackReview by lazy {
        PackReview(TreeBindDigest.inventory(reviewable.first), TreeBindDigest.delta(reviewable.second), TreeBindDigest.policy(policy(reviewKey)), capable(reviewKey.binding), change?.pathsSha256 ?: LayerChange.NONE, edits.map(PackReview::mark).toSet())
    }

    /** What is otherwise than the reviewed state of this pair. */
    val difference by lazy { PackDifference(records.review, draft, edits) }
    /** What is behind the digest of the reviewed delta: every path that differs from the base, with its node before and after. The property files have the values of a review in them. */
    val edits: List<Edit> get() = reviewable.second.body.edits

    /** What the finished tree is held to: the descriptions that were worked out before anything was made. Whether they are the reviewed ones is another question, see [difference]. */
    private val described by lazy { TreeBindReview(key, TreeBindDigest.inventory(inventory), TreeBindDigest.delta(delta), TreeBindDigest.policy(policy), layered.keys, capable(binding)) }
    private val reviewedBase get() = subject.run { ReviewedSystemBase(model, stock, sourceId, imageSha256) }

    /** The registers and the request of one run. [candidate] is the complete image, which the route reads and never opens as a file system. */
    fun route(candidate: Path): Pair<PackRoute, PackRequest> {
        val root = TreeBindRootReview(subject.model, subject.stock, described.inventorySha256, records.root)
        val route = PackRoute(planner, receipt(), listOf(reviewedBase), listOf(described), listOf(root), labels, DirPolicyExceptions.of(planner, dirPolicyRegister))
        return route to PackRequest(subject, records.base.sources, TreeBindInput(candidate, inventory, delta, policy), evidence, records.rules)
    }

    /** What is required of a delivery: its layout, base, partition and capabilities. No delivery, package or image is read for it. */
    fun plan(destination: Path, origin: String?) = PackWirePlanExport.export(TreeBind(planner, listOf(reviewedBase), listOf(described), emptyList()), subject.model, subject.stock, destination, origin)
}
