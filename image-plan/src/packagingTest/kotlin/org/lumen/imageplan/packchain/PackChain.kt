// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packchain

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.attribute.PosixFilePermissions
import org.lumen.imageplan.taken
import org.lumen.imageplan.AppLabels
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.AppProjection
import org.lumen.imageplan.AppTree
import org.lumen.imageplan.Content
import org.lumen.imageplan.FileCapabilities
import org.lumen.imageplan.FileCapabilityRow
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
import org.lumen.imageplan.baseproof.ReviewedSystemBase
import org.lumen.imageplan.digest
import org.lumen.imageplan.dirpolicy.DirPolicyExceptions
import org.lumen.imageplan.dirpolicy.DirPolicyRule
import org.lumen.imageplan.dirpolicy.dirPolicyKey
import org.lumen.imageplan.dirpolicy.dirPolicyRegister
import org.lumen.imageplan.inputreceipt.InputReceipt
import org.lumen.imageplan.inputreceipt.InputRevision
import org.lumen.imageplan.inputreceipt.InputSubject
import org.lumen.imageplan.inputreceipt.InputUse
import org.lumen.imageplan.inputreceipt.InventoryOrigin
import org.lumen.imageplan.inputreceipt.InventoryRecord
import org.lumen.imageplan.inputreceipt.RevisionRecord
import org.lumen.imageplan.inputreceipt.SourceInput
import org.lumen.imageplan.inputreceipt.UseRecord
import org.lumen.imageplan.packwire.PackWirePlanExport
import org.lumen.imageplan.packwire.PackContainer
import org.lumen.imageplan.treebind.TreeBind
import org.lumen.imageplan.treebind.TreeBindDeclared
import org.lumen.imageplan.treebind.TreeBindDigest
import org.lumen.imageplan.treebind.TreeBindInput
import org.lumen.imageplan.treebind.TreeBindKey
import org.lumen.imageplan.treebind.TreeBindReceipt
import org.lumen.imageplan.treebind.TreeBindReview
import org.lumen.imageplan.treebind.TreeBindRoot
import org.lumen.imageplan.treebind.TreeBindRootReview
import paxstream.PaxStreamArchive
import paxstream.PaxStreamRequest

// The neutral sample of the suites around packaging: a layout of the given tables that goes through PackRoute with all its
// checks to documents, an archive, its independent reading and the comparison. The base, owners, labels and records are
// neutral, and so are the contents unless a published projection supplies the apps. No image.
private const val SOURCE = "neutral-source"
private const val BASE_TEXT = "NEUTRAL BASE, NOT AN IMAGE\n"
private const val EPOCH = 946684800L
private const val FILE = "u:object_r:system_file:s0"
private const val CONF = "etc/neutral.conf"
private const val LINK = "bin/neutral-link"

/** Two files with one mask, the shape that an Android base has. The files and their review are neutral. */
internal val NEUTRAL_CAPABILITIES = mapOf("bin/neutral-capable" to 0xc0uL, "bin/neutral-capable-twin" to 0xc0uL)

private fun directory(mode: String = "0755", gid: Int = 0, label: String = FILE) =
    Node(Payload.Directory, ImageAttributes(mode, 0, gid, label))

private fun link(target: String) = Node(Payload.Symlink(target), ImageAttributes("0777", 0, 2000, "u:object_r:neutral_link:s0"))

/** The tables beside [registry], which nobody has to have reviewed: the teaching ones, or those of a module. */
internal class PackChainTables(registry: Path) {
    val planner = Planner.unreviewed(registry)
    /** Its labels with a neutral dash for each pair whose recipe names neither owner nor label, so that the refusal of an open row is still asked. */
    val labels = registry.resolveSibling("app-labels.tsv").let { table ->
        AppLabels.parse(planner.registry, Files.readString(table).lines().joinToString("\n") { row ->
            if (row.split('\t').first() in planner.registry.profiles.values.filter { it.recipe in setOf("hb", "play6") }.map { it.id }) row.substringBeforeLast('\t') + "\t-" else row
        })
    }
}

/**
 * One pair, with [links] also symbolic links. [change] stands for a fault: it alters a final node, its reviewed
 * description included. With [projection] the apps are its published producers, otherwise neutral text.
 * [system] is where this neutral base has its system directory. It says nothing about any real base.
 * [capabilities] adds files with a permitted mask, each with its reviewed row. A file with the mask 0 has neither. [more] adds files with a text, [moreLinks] links with a target, those
 * with a 0 at the end of an owner that needs a long inode.
 */
internal class PackChainSample(
    private val tables: PackChainTables, model: String, stock: String, links: Boolean = false,
    private val change: (String, Node) -> Node = { _, node -> node }, private val projection: AppProjection? = null,
    private val system: TreeBindRoot = TreeBindRoot.PARTITION, private val capabilities: Map<String, ULong> = emptyMap(),
    private val more: Map<String, String> = emptyMap(), private val moreLinks: Map<String, String> = emptyMap(),
    private val moreDirectories: Set<String> = emptySet(), private val container: PackContainer = PackContainer.EROFS,
) {
    private val planner = tables.planner
    val layout = AppLayout.resolve(planner, model, stock)
    val pair = "$model-$stock"

    private val binding = Binding(layout.identity, digest(BASE_TEXT), "system")
    private val key = TreeBindKey(model, stock, SOURCE, binding)
    private val texts = mutableMapOf<String, String>()
    private val places = system.place(layout)

    /** Where a file of the system directory lies in this partition. */
    private fun at(path: String) = if (path.isEmpty()) system.prefix else dirPolicyKey(system.prefix, path)

    private fun file(path: String, text: String, mode: String = "0644", uid: Int = 0, gid: Int = 0, label: String = FILE): Node {
        texts[at(path)] = text
        return Node(Payload.Regular(text.length.toLong(), digest(text)), ImageAttributes(mode, uid, gid, label))
    }

    private fun capable() = capabilities.keys.associateWith { file(it, "$it\n", "0750", 0, 2000, "u:object_r:neutral_tool_exec:s0") }

    // Owners, modes and labels that differ from node to node, so that a lost attribute cannot look right.
    private val base: Map<String, Node> = mapOf("" to directory()) + (linkedMapOf("" to directory(), "app" to directory(), "bin" to directory("0751", 2000),
        "bin/neutral-tool" to file("bin/neutral-tool", "tool\n", "0755", 0, 2000, "u:object_r:neutral_tool_exec:s0"),
        "etc" to directory(), "etc/empty" to directory("0700", 1000, "u:object_r:neutral_data:s0"),
        CONF to file(CONF, "kept\n", "0640", 1000, 1001, "u:object_r:neutral_conf:s0"),
        "etc/changed.conf" to file("etc/changed.conf", "before\n"), "etc/dropped.conf" to file("etc/dropped.conf", "dropped\n")) + capable() + more.mapValues { (path, text) -> file(path, text) } + moreDirectories.associateWith { directory("0700") } + moreLinks.mapValues { (path, target) -> link(target).run { if (path.endsWith('0')) copy(attributes = attributes.copy(uid = 70000)) else this } } + if (!links) emptyMap() else mapOf(
        // Most absolute links of a system image dangle outside the device. Neither the audit nor the archive may follow them.
        LINK to link("neutral-tool"), "etc/neutral-dangling" to link("/vendor/etc/none.conf"))).mapKeys { at(it.key) }

    val contents: List<Content> = projection?.run { contents(layout, jobs.getValue(pair).second) } ?: layout.required.map { app ->
        val bytes = "NOT AN APK\t$pair\t$app\n".encodeToByteArray()
        Content(app, layout.identity, bytes.size.toLong(), digest(bytes), null) { bytes.inputStream() }
    }

    private val final: Map<String, Node> = buildMap {
        putAll(base - at("etc/dropped.conf"))
        put(at("etc/changed.conf"), file("etc/changed.conf", "after\n"))
        put(at("etc/added.conf"), file("etc/added.conf", ""))
        val byApp = contents.associateBy { it.app }
        for (entry in places) {
            var parent = entry.path.substringBeforeLast('/', "")
            while (parent.isNotEmpty()) { putIfAbsent(parent, directory()); parent = parent.substringBeforeLast('/', "") }
            val content = byApp.getValue(entry.app)
            put(entry.path, Node(Payload.Regular(content.size, content.sha256),
                ImageAttributes(entry.attributes.mode, entry.attributes.uid ?: 0, entry.attributes.gid ?: 0, FILE)))
        }
        for ((path, node) in entries.toList()) put(path, change(path, node))
    }
    private val edits = (base.keys + final.keys).filter { base[it] != final[it] }.map { Edit(it, base[it], final[it]) }
    val nodes: Int get() = final.size
    /** The final tree as it is written down here, before any audit of it. */
    val tree: Map<String, Node> get() = final

    /** The answer of a neutral recipe for every directory that the apps add. Its values are not read from [final]. */
    val rules = (final.keys - base.keys).filter { path -> places.any { it.path.startsWith("$path/") } }
        .map { DirPolicyRule(if (system.prefix.isEmpty()) it else it.removePrefix("${system.prefix}/"), "0755", 0, 0, FILE, "neutral:1") }

    private val masks = capabilities.mapKeys { at(it.key) }

    /** Capability evidence of a neutral tree: every node is known to have none, except the files that [capabilities] names. */
    val evidence = VerifiedInventory(binding.run { ImageMetadataWriter.Binding(layoutId, baseArtifactSha256, partition) },
        final.map { (path, node) ->
            VerifiedNode(path, when (node.payload) {
                Payload.Directory -> Kind.DIRECTORY
                is Payload.Regular -> Kind.REGULAR
                is Payload.Symlink -> Kind.SYMLINK
            }, masks[path] ?: 0uL)
        }, final.values.map { it.attributes.label!!.split(':')[2] }.toSet(),
        masks.filterValues { it != 0uL }.map { (path, mask) -> FileCapabilityRow(path, mask) }.ifEmpty { null }?.let(::FileCapabilities))

    /** The app subtree is staged by AppTree itself; the rest of the final tree is added around it. */
    fun stage(root: Path) {
        val top = root.resolve(system.prefix)
        if (top != root) Files.createDirectory(root)
        AppTree(layout, contents, EPOCH).prepare(top)
        for ((path, node) in final.entries.sortedBy { it.key }) {
            val target = root.resolve(path)
            when (val payload = node.payload) {
                Payload.Directory -> if (Files.notExists(target)) Files.createDirectory(target)
                is Payload.Regular -> if (places.none { it.path == path }) Files.writeString(target, texts.getValue(path), CREATE_NEW)
                is Payload.Symlink -> Files.createSymbolicLink(target, Path.of(payload.target))
            }
            if (node.payload !is Payload.Symlink) Files.setPosixFilePermissions(target,
                PosixFilePermissions.fromString(if (node.payload == Payload.Directory) "rwxr-xr-x" else "rw-r--r--"))
        }
    }

    private val inventory = TreeBindDeclared(key, BaseInventory(binding, base.map { Entry(it.key, it.value) }))
    private val delta = TreeBindDeclared(key, ApprovedDelta(binding, edits))
    private val policy = TreeBindDeclared(key, EffectivePolicy(binding, final.map { AttributeEntry(it.key, it.value.attributes) }))

    /** The reviewed row of the pair. It is recorded from this sample, a fault in [change] included. */
    private val review = run {
        val apps = places.map { it.path }.toSet()
        val other = edits.filter { it.path !in apps && (it.before != null || it.after?.payload != Payload.Directory) }.map { it.path }.toSet()
        TreeBindReview(key, TreeBindDigest.inventory(inventory), TreeBindDigest.delta(delta), TreeBindDigest.policy(policy), other,
            evidence.capabilities?.let { TreeBindDigest.capabilities(evidence.binding, it) })
    }
    private val bases = listOf(ReviewedSystemBase(key.model, key.stock, SOURCE, binding.baseArtifactSha256))

    /** What the reviewed row requires of the delivery. Reads nothing that [deliver] wrote. */
    fun plan(destination: Path) =
        PackWirePlanExport.export(TreeBind(planner, bases, listOf(review), emptyList()), key.model, key.stock, destination)

    /**
     * The registers and the request of one run.
     * [root] is what the reviewer states about the system directory.
     */
    fun request(candidate: Path, rules: List<DirPolicyRule> = this.rules, use: InputUse = InputUse.PACKAGING,
                root: TreeBindRoot? = system): Pair<PackRoute, PackRequest> {
        val subject = InputSubject(key.model, key.stock, SOURCE, binding.baseArtifactSha256)
        val sources = listOf(SourceInput("neutral/base", digest("neutral base").take(40)))
        val revision = checkNotNull(InputRevision.id(sources))
        val receipt = InputReceipt(planner.registry, listOf(RevisionRecord(subject, sources)),
            listOf(InventoryRecord(subject, revision, review.inventorySha256, InventoryOrigin.BUILD_STAGE)),
            listOf(UseRecord(subject, revision, review.inventorySha256, use, "neutral, not a decision")))
        val roots = listOfNotNull(root).map { TreeBindRootReview(key.model, key.stock, review.inventorySha256, it) }
        return PackRoute(planner, receipt, bases, listOf(review), roots, tables.labels, DirPolicyExceptions.of(planner, dirPolicyRegister)) to
            PackRequest(subject, sources, TreeBindInput(candidate, inventory, delta, policy), evidence, rules)
    }

    /** Everything up to the audited tree. Only the producers of a projection make it admitted for packaging. */
    fun audit(root: Path): TreeBindReceipt {
        val (route, request) = request(root.resolve("base.bin"))
        val stage = root.resolve("tree")
        return (projection?.let { route.admit(request, stage, it.taken("${key.model}-${key.stock}")).checked } ?: route.check(request, stage, contents)).tree
    }

    /** A complete delivery: base.bin, tree/ and documents/. */
    fun deliver(root: Path): TreeBindReceipt {
        Files.writeString(root.resolve("base.bin"), BASE_TEXT, CREATE_NEW)
        stage(root.resolve("tree"))
        val documents = root.resolve("documents")
        if (projection == null) return audit(root).also { PackHandoff.export(layout, it, evidence, documents, container) }
        val (route, request) = request(root.resolve("base.bin"))
        val admitted = route.admit(request, root.resolve("tree"), projection.taken("${key.model}-${key.stock}"))
        PackHandoff.export(admitted, documents, container)
        return admitted.checked.tree
    }

    fun check(receipt: TreeBindReceipt, archives: Path) = PackHandoff.check(layout, receipt, evidence, archives)
    fun checkImage(receipt: TreeBindReceipt, recorded: String?, image: ByteArray) =
        PackHandoff.checkImage(layout, receipt, evidence, recorded, image)
    fun checkImage(receipt: TreeBindReceipt, recorded: String?, image: Path) =
        PackHandoff.checkImage(layout, receipt, evidence, recorded, image)
}

/** The archive task without Gradle. */
internal fun archive(root: Path): Path {
    val documents = root.resolve("documents")
    val stage = Files.createTempDirectory(root, "work")
    val destination = root.resolve("archive")
    if (Files.notExists(destination)) Files.createDirectory(destination)
    PaxStreamArchive.prepare(PaxStreamRequest(root.resolve("tree"), documents.resolve("inventory.tsv"),
        documents.resolve("declarations.tsv"), documents.resolve("fs_config"), documents.resolve("file_contexts"),
        EPOCH, null, stage, destination))
    return destination
}
