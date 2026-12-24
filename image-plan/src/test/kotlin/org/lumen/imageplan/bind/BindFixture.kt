// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.bind

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import org.lumen.imageplan.AppLabels
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Content
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.ImageMetadataWriter.Kind
import org.lumen.imageplan.ImageMetadataWriter.VerifiedInventory
import org.lumen.imageplan.ImageMetadataWriter.VerifiedNode
import org.lumen.imageplan.Placement
import org.lumen.imageplan.Planner
import org.lumen.imageplan.PrepackTreeAudit
import org.lumen.imageplan.PrepackTreeAudit.ApprovedDelta
import org.lumen.imageplan.PrepackTreeAudit.AttributeEntry
import org.lumen.imageplan.PrepackTreeAudit.BaseInventory
import org.lumen.imageplan.PrepackTreeAudit.Binding
import org.lumen.imageplan.PrepackTreeAudit.Edit
import org.lumen.imageplan.PrepackTreeAudit.EffectivePolicy
import org.lumen.imageplan.PrepackTreeAudit.Entry
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.Registry
import org.lumen.imageplan.apkdelta.ApkDelta
import org.lumen.imageplan.baseproof.ReviewedSystemBase
import org.lumen.imageplan.digest
import org.lumen.imageplan.inputreceipt.InputReceipt
import org.lumen.imageplan.inputreceipt.InputRevision
import org.lumen.imageplan.inputreceipt.InputSubject
import org.lumen.imageplan.inputreceipt.InputUse
import org.lumen.imageplan.inputreceipt.InventoryOrigin
import org.lumen.imageplan.inputreceipt.InventoryRecord
import org.lumen.imageplan.inputreceipt.RestoredBase
import org.lumen.imageplan.inputreceipt.RevisionRecord
import org.lumen.imageplan.inputreceipt.SourceInput
import org.lumen.imageplan.inputreceipt.UseRecord
import org.lumen.imageplan.treebind.TreeBind
import org.lumen.imageplan.treebind.TreeBindDeclared
import org.lumen.imageplan.treebind.TreeBindDigest
import org.lumen.imageplan.treebind.TreeBindInput
import org.lumen.imageplan.treebind.TreeBindKey
import org.lumen.imageplan.treebind.TreeBindReceipt
import org.lumen.imageplan.treebind.TreeBindReview
import org.lumen.imageplan.treebind.TreeBindRoot
import org.lumen.imageplan.treebind.TreeBindRootReview

// What bindTest, appLabelsTest and dirBindTest stand on: the pairs, places and attributes of the teaching tables over neutral text. No real table, image, APK or inventory
// of a real base is read. Whatever a person would review, record or decide is made up here and is evidence of nothing.
internal const val NEUTRAL_SOURCE = "neutral-source"
internal const val SYSTEM_FILE = "u:object_r:system_file:s0"

/** The nodes of a tree by their path in the partition. */
internal typealias Nodes = Map<String, Node>

/** What each neutral file holds, by its digest. */
private val texts = mutableMapOf<String, String>()

internal fun folder(attributes: ImageAttributes = ImageAttributes("0755", 0, 0, SYSTEM_FILE)) = Node(Payload.Directory, attributes)
internal fun link(target: String) = Node(Payload.Symlink(target), ImageAttributes("0777", 0, 0, SYSTEM_FILE))
internal fun file(text: String, attributes: ImageAttributes = ImageAttributes("0644", 0, 0, SYSTEM_FILE)): Node {
    val sha = digest(text)
    texts[sha] = text
    return Node(Payload.Regular(text.length.toLong(), sha), attributes)
}

/** These nodes and [more], and [folder] for every directory above them that is not there yet. */
internal fun Nodes.adding(more: Nodes, folder: Node = folder()): Nodes = toMutableMap().apply {
    for ((path, node) in more) {
        for (at in path.indices) if (path[at] == '/') putIfAbsent(path.substring(0, at), folder)
        put(path, node)
    }
}
internal fun tree(files: Nodes): Nodes = mapOf("" to folder()).adding(files)

/** Every app of [layout] at its place. */
internal fun apps(layout: AppLayout, tag: String = "a", root: TreeBindRoot = TreeBindRoot.PARTITION,
    attributes: (Placement) -> ImageAttributes = { ImageAttributes("0644", 0, 0, SYSTEM_FILE) }): Nodes =
    layout.entries.associate { root.path(it) to file("NOT AN APK ${it.app} $tag", attributes(it)) }

/** The census that the metadata writer gets of these nodes: their kinds, no capability, and the [types] that the target knows. */
internal fun Nodes.census(binding: Binding, types: Set<String> = values.map { it.attributes.label!!.split(':')[2] }.toSet()) =
    VerifiedInventory(binding.run { ImageMetadataWriter.Binding(layoutId, baseArtifactSha256, partition) }, map { (path, node) ->
        VerifiedNode(path, when (node.payload) {
            Payload.Directory -> Kind.DIRECTORY
            is Payload.Regular -> Kind.REGULAR
            is Payload.Symlink -> Kind.SYMLINK
        }, 0uL)
    }, types)

internal val AppLayout.pair get() = declaration.profile.id to declaration.stock

/** The registry with the tables beside it, taken in here and nowhere else, and a place for the files of the cases. */
internal class BindLab(registry: Path, parent: Path) {
    val planner = Planner.unreviewed(registry)
    val table: Path = registry.resolveSibling(AppLabels.TABLE)
    val labels by lazy { AppLabels.parse(planner.registry, Files.readString(table)) }
    val layouts = planner.registry.planned().map { AppLayout.resolve(planner, it.profile.id, it.stock) }
    /** The pair of every case that needs no other one. */
    val layout = layout("g0082" to "v6.15.58")
    val held = planner.registry.matrix().first { it.boundary == Boundary.HOLD }.run { profile.id to stock }
    private val scratch = Files.createTempDirectory(parent.toRealPath(), "bind")
    private var serial = 0
    /** Counted for each case. */
    var refused = 0

    fun layout(pair: Pair<String, String>) = layouts.single { it.pair == pair }
    fun fresh(): Path = Files.createDirectory(scratch.resolve("${serial++}"))

    fun stage(nodes: Nodes): Path = fresh().also { root ->
        for ((path, node) in nodes.toSortedMap()) if (path.isNotEmpty()) when (val payload = node.payload) {
            Payload.Directory -> Files.createDirectory(root.resolve(path))
            is Payload.Regular -> Files.writeString(root.resolve(path), texts.getValue(payload.sha256), CREATE_NEW)
            is Payload.Symlink -> Files.createSymbolicLink(root.resolve(path), Path.of(payload.target))
        }
    }

    /** The usual tree of a pair: one file of the base is changed, one is taken out, one stays, and the apps are new. */
    fun pair(tag: String = "a", layout: AppLayout = this.layout): BindPair {
        val before = tree(listOf("keep", "edit", "drop").associate { "etc/$it" to file("etc/$it neutral $tag") })
        return BindPair(this, layout, before, (before - "etc/drop" + ("etc/edit" to file("etc/edit changed $tag"))).adding(apps(layout, tag)), tag = tag)
    }

    inline fun <reified T : Throwable> refusal(action: () -> Any?): T {
        val e = runCatching(action).exceptionOrNull()
        check(e is T) { "expected ${T::class.simpleName}, got $e" }
        refused++
        return e
    }

    /** Runs [chosen], all of [cases] or some of them by name. The names of what has passed. */
    fun run(cases: Map<String, () -> Unit>, chosen: String): List<String> {
        val names = if (chosen == "all") cases.keys.toList() else chosen.split(",")
        require(names.distinct().size == names.size && names.all { it in cases }) { "BLOCKED: unknown or repeated case in $chosen" }
        for (name in names) {
            refused = 0
            cases.getValue(name)()
            println("CASE $name OK refused=$refused")
        }
        println("CASES ${names.size}/${cases.size}")
        scratch.toFile().deleteRecursively()
        return names
    }
}

/** The cases of a suite from its parts. Of two with one name the first would be lost without a word. */
internal fun together(vararg parts: Map<String, () -> Unit>): Map<String, () -> Unit> = buildMap {
    for (part in parts) for ((name, case) in part) check(put(name, case) == null) { "repeated case $name" }
}

/** What an independent reviewer keeps about images: their revisions, their inventories and what they may be used for. */
internal data class Books(val revisions: List<RevisionRecord>, val inventories: List<InventoryRecord>, val uses: List<UseRecord>) {
    operator fun plus(other: Books) = Books(revisions + other.revisions, inventories + other.inventories, uses + other.uses)
    fun receipt(registry: Registry, vararg restored: RestoredBase) = InputReceipt(registry, revisions, inventories, uses, restored.toList())
}

/** The three documents of one build, issued for exactly this image. */
internal fun books(subject: InputSubject, sources: List<SourceInput>, inventory: String): Books {
    val revision = checkNotNull(InputRevision.id(sources))
    return Books(listOf(RevisionRecord(subject, sources)), listOf(InventoryRecord(subject, revision, inventory, InventoryOrigin.BUILD_STAGE)),
        listOf(UseRecord(subject, revision, inventory, InputUse.PACKAGING, "neutral-decision")))
}

/**
 * One pair and everything that is said about it, all of it in agreement: a text for the base image, the tree [before] and [after] the change, the three
 * descriptions with their review, and the records of the build. The reviewer approves whatever the trees hold, so a case plants its fault in them or in one
 * of the documents. [reviewed] are the changes beside the apps, if the review is not to follow the trees.
 */
internal class BindPair(
    val lab: BindLab, val layout: AppLayout, val before: Nodes, val after: Nodes, reviewed: Set<String>? = null, private val tag: String = "a",
    private val partition: String = "system", private val root: TreeBindRoot = TreeBindRoot.PARTITION,
) {
    val model = layout.pair.first
    val stock = layout.pair.second
    val dir = lab.fresh()
    val image: Path = Files.writeString(dir.resolve("base"), "neutral base $tag, not an image\n", CREATE_NEW)
    val subject = InputSubject(model, stock, NEUTRAL_SOURCE, digest(Files.readString(image)))
    val key = TreeBindKey(model, stock, NEUTRAL_SOURCE, Binding(layout.identity, subject.imageSha256, partition))
    val edits = (before.keys + after.keys).filter { before[it] != after[it] }.map { Edit(it, before[it], after[it]) }
    private val other = reviewed ?: root.place(layout).map { it.path }.toSet().let { apps ->
        edits.filter { it.path !in apps && (it.before != null || it.after?.payload != Payload.Directory) }.map { it.path }.toSet()
    }
    val input = input()
    val review = review()
    val sources = listOf(SourceInput("system/core", digest("core $tag").take(40)), SourceInput("patches/0001.patch", digest("patch")))
    val books = books(subject, sources, review.inventorySha256)

    /** What the producers of the apps say. No producer stands behind these, and none of them is ever opened. */
    val contents by lazy {
        val files = root.place(layout).associate { it.app to after.getValue(it.path).payload as Payload.Regular }
        layout.required.map { app -> Content(app, layout.identity, files.getValue(app).length, files.getValue(app).sha256, null) { error("producer output opened") } }
    }

    fun declared(nodes: Nodes) = TreeBindDeclared(key, BaseInventory(key.binding, nodes.map { Entry(it.key, it.value) }))
    fun input(edits: List<Edit> = this.edits) = TreeBindInput(image, declared(before), TreeBindDeclared(key, ApprovedDelta(key.binding, edits)),
        TreeBindDeclared(key, EffectivePolicy(key.binding, after.map { AttributeEntry(it.key, it.value.attributes) })))

    /** What a reviewer would record for exactly these descriptions. */
    fun review(input: TreeBindInput = this.input) = TreeBindReview(key, TreeBindDigest.inventory(input.inventory),
        TreeBindDigest.delta(input.delta), TreeBindDigest.policy(input.policy), other)
    fun rooted(root: TreeBindRoot = this.root) = TreeBindRootReview(model, stock, review.inventorySha256, root)
    fun base(sourceId: String = key.sourceId, sha: String = key.binding.baseArtifactSha256) = ReviewedSystemBase(model, stock, sourceId, sha)

    fun binder(reviews: List<TreeBindReview> = listOf(review), bases: List<ReviewedSystemBase> = listOf(base()), roots: List<TreeBindRootReview> = roots(reviews)) =
        TreeBind(lab.planner, bases, reviews, roots)
    fun stage() = lab.stage(after)

    /** The order of a real run, up to and with the audit. */
    fun receipt(stage: Path = stage(), roots: List<TreeBindRootReview> = listOf(rooted())): TreeBindReceipt =
        ApkDelta.audit(binder(roots = roots).bind(model, stock, input), stage, layout, contents, input.delta).tree

    /** The audit alone, as a caller without [TreeBind] would use it. It knows nothing about apps. */
    fun audited(stage: Path = stage()) = TreeBindReceipt(review,
        PrepackTreeAudit.verify(stage, key.binding, input.inventory.body, input.delta.body, input.policy.body), root)

    /** The same pair with another tree after the change, described and reviewed as it is. */
    fun altered(change: Nodes.() -> Nodes) = BindPair(lab, layout, before, after.change(), null, tag, partition, root)
}

/** The reviewed root of each of [reviews], the partition itself. */
internal fun roots(reviews: List<TreeBindReview>) =
    reviews.map { TreeBindRootReview(it.key.model, it.key.stock, it.inventorySha256, TreeBindRoot.PARTITION) }
