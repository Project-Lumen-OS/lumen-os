// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.treebind

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Content
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.ImageMetadataWriter.Declaration
import org.lumen.imageplan.ImageMetadataWriter.Declarations
import org.lumen.imageplan.ImageMetadataWriter.Kind
import org.lumen.imageplan.ImageMetadataWriter.VerifiedInventory
import org.lumen.imageplan.ImageMetadataWriter.VerifiedNode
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
import org.lumen.imageplan.apkdelta.ApkDelta
import org.lumen.imageplan.apkdelta.ApkDeltaIssue
import org.lumen.imageplan.apkdelta.ApkDeltaReceipt
import org.lumen.imageplan.apkdelta.ApkDeltaRejected
import org.lumen.imageplan.baseproof.ReviewedSystemBase
import org.lumen.imageplan.digest
import org.lumen.imageplan.dirbind49.DirBind
import org.lumen.imageplan.dirpolicy.DirPolicyExceptions
import org.lumen.imageplan.dirpolicy.DirPolicyRule
import org.lumen.imageplan.dirpolicy.dirPolicyDirectories
import org.lumen.imageplan.dirpolicy.dirPolicyRegister
import org.lumen.imageplan.packwire.PackWireLayout
import org.lumen.imageplan.treebind.TreeBindIssue.*
import org.lumen.imageplan.treebind.TreeBindPart.*
import org.lumen.imageplan.treebind.TreeBindRootIssue.*
import org.lumen.tracks.gateproof.GateReceipt

// Layouts of the teaching tables over neutral text files, under both roots. No image, app or observed base is read. Which root
// a real base has is not known here: every root below is stated by the test, as a reviewer would state it.
private const val LABEL = "u:object_r:system_file:s0"
private const val BASE = "NEUTRAL BASE, NOT AN IMAGE\n"
private const val SOURCE = "neutral-source"
private const val HOME = "priv-app/LumenHome/LumenHome.apk"
private val owners = listOf("g0082" to "v6.15.58", "g0171" to "v1.2.11")
private val folder = Node(Payload.Directory, ImageAttributes("0755", 0, 0, LABEL))

/** A neutral tree before and after the change. A case may alter it; it is then described and reviewed as it is. */
private class AppRootDraft(val layout: AppLayout, root: TreeBindRoot) {
    val texts = mutableMapOf<String, String>()
    // Spelled out instead of asking TreeBindRoot, or a mistake there would confirm itself.
    private val prefix = if (root == TreeBindRoot.BELOW) "system/" else ""

    fun at(path: String) = prefix + path
    fun file(text: String): Node {
        texts[digest(text)] = text
        return Node(Payload.Regular(text.length.toLong(), digest(text)), ImageAttributes("0644", 0, 0, LABEL))
    }

    // Files of the partition itself carry the same names as those of a system directory inside it.
    val base: MutableMap<String, Node> = linkedMapOf("" to folder, "init.conf" to file("init")).apply {
        for (dir in setOf("", prefix)) {
            if (dir.isNotEmpty()) put(dir.removeSuffix("/"), folder)
            put("${dir}etc", folder)
            for (name in listOf("keep", "edit")) put("${dir}etc/$name", file("$dir$name before"))
        }
        put(at("app"), folder)
        put(at("priv-app"), folder)
    }
    val other = mutableSetOf(at("etc/edit"))
    val final: MutableMap<String, Node> = LinkedHashMap(base).apply { put(at("etc/edit"), file("edit after")) }

    init {
        for ((app, path) in layout.entries) put(at(path), file(text(app)))
    }

    fun text(app: String) = "NOT AN APK ${layout.declaration.profile.id} ${layout.declaration.stock} $app"
    fun put(path: String, node: Node) {
        for (i in path.indices) if (path[i] == '/') final.putIfAbsent(path.substring(0, i), folder)
        final[path] = node
    }
}

/** One pair with its descriptions, stage and evidence, all taken from one draft. [stated] is what the review says. */
private class AppRootSample(
    private val planner: Planner, scratch: Path, val model: String, val stock: String, val root: TreeBindRoot,
    stated: TreeBindRoot? = root, alter: AppRootDraft.() -> Unit = {},
) {
    val layout = AppLayout.resolve(planner, model, stock)
    val draft = AppRootDraft(layout, root).apply(alter)
    val dir: Path = Files.createTempDirectory(scratch, "root")
    val key = TreeBindKey(model, stock, SOURCE, Binding(layout.identity, digest(BASE), "system"))
    val base = ReviewedSystemBase(model, stock, SOURCE, digest(BASE))
    private val edits = (draft.base.keys + draft.final.keys).filter { draft.base[it] != draft.final[it] }
        .map { Edit(it, draft.base[it], draft.final[it]) }
    val input = TreeBindInput(Files.writeString(dir.resolve("base"), BASE, CREATE_NEW),
        TreeBindDeclared(key, BaseInventory(key.binding, draft.base.map { Entry(it.key, it.value) })),
        TreeBindDeclared(key, ApprovedDelta(key.binding, edits)),
        TreeBindDeclared(key, EffectivePolicy(key.binding, draft.final.map { AttributeEntry(it.key, it.value.attributes) })))
    val review = TreeBindReview(key, TreeBindDigest.inventory(input.inventory), TreeBindDigest.delta(input.delta),
        TreeBindDigest.policy(input.policy), draft.other.toSet())
    val rows = listOfNotNull(stated).map { TreeBindRootReview(model, stock, review.inventorySha256, it) }
    val contents = layout.required.map { app ->
        val text = draft.text(app)
        Content(app, layout.identity, text.length.toLong(), digest(text), null) { text.byteInputStream() }
    }
    private val binding = key.binding.run { ImageMetadataWriter.Binding(layoutId, baseArtifactSha256, partition) }
    val evidence = VerifiedInventory(binding, draft.final.map { (path, node) ->
        VerifiedNode(path, when (node.payload) {
            Payload.Directory -> Kind.DIRECTORY
            is Payload.Regular -> Kind.REGULAR
            is Payload.Symlink -> Kind.SYMLINK
        }, 0uL)
    }, setOf("system_file"))
    private val declarations = Declarations(binding, draft.final.map { Declaration(it.key, it.value.attributes) })
    /** A complete recipe for every application directory, so that only the root can still be wrong. */
    val rules = dirPolicyDirectories(layout).map { DirPolicyRule(it.path, "0755", 0, 0, LABEL, "neutral:1") }

    val stage: Path by lazy {
        val top = dir.resolve("stage")
        for ((path, node) in draft.final.toSortedMap()) when (val payload = node.payload) {
            Payload.Directory -> Files.createDirectory(top.resolve(path))
            is Payload.Regular -> Files.writeString(top.resolve(path), draft.texts.getValue(payload.sha256), CREATE_NEW)
            is Payload.Symlink -> Files.createSymbolicLink(top.resolve(path), Path.of(payload.target))
        }
        top
    }

    fun bind(review: TreeBindReview = this.review, input: TreeBindInput = this.input, rows: List<TreeBindRootReview> = this.rows) =
        TreeBind(planner, listOf(base), listOf(review), rows).bind(model, stock, input)
    fun apps(): ApkDeltaReceipt = ApkDelta.audit(bind(), stage, layout, contents, input.delta)
    fun directories(receipt: TreeBindReceipt) =
        DirBind.check(layout, receipt, input.inventory, evidence, rules, DirPolicyExceptions.of(planner, dirPolicyRegister))

    fun export(name: String, receipt: TreeBindReceipt) = written(name) { PackWireLayout.export(layout, evidence, declarations, it, receipt) }
    /** The call that names no root. */
    fun plain(name: String) = written(name) { PackWireLayout.export(layout, evidence, declarations, it) }

    private fun written(name: String, write: (Path) -> Unit): Map<String, String> {
        val out = dir.resolve(name)
        val failure = runCatching { write(out) }.exceptionOrNull()
        check(failure == null || Files.notExists(out)) { "a refused layout was written" }
        if (failure != null) throw failure
        return listOf("fs_config", "file_contexts", "layout.txt").associateWith { Files.readString(out.resolve(it)) }
    }
}

private class AppRootCases(private val planner: Planner, private val scratch: Path) {
    var refused = 0
    private val pairs = planner.registry.matrix().filter { it.boundary != Boundary.HOLD }.map { it.profile.id to it.stock }

    private fun sample(pair: Pair<String, String>, root: TreeBindRoot, stated: TreeBindRoot? = root, alter: AppRootDraft.() -> Unit = {}) =
        AppRootSample(planner, scratch, pair.first, pair.second, root, stated, alter)
    private fun both(block: (Pair<String, String>, TreeBindRoot) -> Unit) {
        for (pair in owners) for (root in TreeBindRoot.entries) block(pair, root)
    }

    private inline fun <reified T : Throwable> refuse(action: () -> Any?): T {
        val e = runCatching(action).exceptionOrNull()
        check(e is T) { "expected ${T::class.simpleName}, got $e" }
        refused++
        return e
    }
    private fun refuse(issue: TreeBindIssue, part: TreeBindPart, path: String? = null, action: () -> Any?) {
        val e = refuse<TreeBindRejected>(action)
        check(e.issue == issue && e.part == part && e.relativePath == path) { "expected $issue $part $path, got $e ${e.relativePath}" }
        check(path == null || path !in e.message.orEmpty()) { "a path in the default text" }
    }
    private fun refuse(issue: TreeBindRootIssue, action: () -> Any?) =
        refuse<TreeBindRootRejected>(action).let { check(it.issue == issue) { "expected $issue, got $it" } }
    private fun refuse(reason: String, action: () -> Any?) =
        refuse<IllegalArgumentException>(action).let { check(it.message == reason) { "expected '$reason', got $it" } }

    val all = linkedMapOf<String, () -> Unit>(
        // By hand from the {sys}/ destinations of 09, and then every placement of every pair.
        "paths" to {
            val known = mapOf("LumenTvInput" to "app/LumenTvInput/LumenTvInput.apk", "LumenHome" to HOME,
                "LumenKeyboard" to "product/app/LeanbackIME/LeanbackIME.apk",
                "LumenSystemUIOverlay" to "product/overlay/LumenSystemUIOverlay.apk")
            for ((model, stock) in owners) {
                val layout = AppLayout.resolve(planner, model, stock)
                val inside = TreeBindRoot.BELOW.place(layout).associate { it.app to it.path }
                val logical = layout.entries.associate { it.app to it.path }
                for ((app, path) in known) check(logical[app] == path && inside[app] == "system/$path") { "$model $app ${inside[app]}" }
            }
            for ((model, stock) in pairs) {
                val layout = AppLayout.resolve(planner, model, stock)
                val inside = TreeBindRoot.BELOW.place(layout)
                check(TreeBindRoot.PARTITION.place(layout) == layout.entries)
                check(inside.map { it.path } == layout.entries.map { "system/${it.path}" })
                check(inside.none { it.path.startsWith("system/system") })
                // The path is all that differs, and the layout itself stays logical: another placing starts from it again.
                check(inside.map { it.copy(path = "") } == layout.entries.map { it.copy(path = "") })
                check(TreeBindRoot.BELOW.place(layout) == inside && AppLayout.resolve(planner, model, stock).entries == layout.entries)
            }
        },
        "chain" to {
            both { pair, root ->
                val s = sample(pair, root)
                val bound = s.bind()
                check(bound.root == root)
                val receipt = s.apps()
                val tree = checkNotNull(receipt.tree.checked.tree)
                check(receipt.tree.root == root && tree.binding.layoutId == s.layout.identity)
                val files = tree.entries.associate { it.path to (it.node.payload as? Payload.Regular)?.sha256 }
                for ((app, path) in s.layout.entries) check(files[s.draft.at(path)] == digest(s.draft.text(app)))
                // DirBind reads the root from the base by itself. Here both answers have to be the same.
                check(s.directories(receipt.tree).directories.prefix == root.prefix)
                println("  ${s.model}-${s.stock} root='${root.prefix}' home=${s.draft.at(HOME)} nodes=${receipt.tree.checked.nodes}")
            }
        },
        "metadata" to {
            for (pair in owners) {
                val written = TreeBindRoot.entries.associateWith { root ->
                    val s = sample(pair, root)
                    val receipt = s.apps().tree
                    val out = s.export("out", receipt)
                    // The first name on a line is the partition, the rest is the path inside it.
                    for ((_, path) in s.layout.entries) {
                        check("system/${s.draft.at(path)} 0 0 0644 capabilities=0x0" in out.getValue("fs_config").lines())
                        val pattern = "/system/${s.draft.at(path)}".replace(".", "\\.")
                        check("$pattern\\z -- $LABEL" in out.getValue("file_contexts").lines()) { pattern }
                    }
                    if (root == TreeBindRoot.PARTITION) check(s.plain("plain") == out)
                    else refuse("layout file missing from the inventory") { s.plain("plain") }
                    out.getValue("layout.txt").lines()
                }
                // The document still names the logical layout and the base. The root is a fact about that base.
                val (partition, system) = TreeBindRoot.entries.map { written.getValue(it).filterNot { line -> "Contexts" in line || "Config" in line } }
                check(partition == system && partition.size == 6 && partition.first() == "schema=packwire-layout-v1") { "$partition $system" }
            }
        },
        // A tree that is right in every other respect does not tell its own root.
        "unknown" to {
            both { pair, root ->
                val s = sample(pair, root, stated = null)
                refuse(NO_PROOF) { s.bind() }
                refuse(NO_PROOF) { s.bind(input = s.input.copy(candidate = s.dir.resolve("absent"))) }
                val known = sample(pair, root)
                val receipt = known.bind().audit(known.stage)
                // The statement counts only for the inventory it was reviewed with.
                refuse(CONTENT, INVENTORY) { known.bind(known.review.copy(inventorySha256 = digest("x"))) }
                refuse(FOREIGN_PROOF) { known.bind(rows = known.rows.map { it.copy(inventorySha256 = digest("x")) }) }
                refuse(AMBIGUOUS_PROOF) { known.bind(rows = known.rows + known.rows) }
                refuse("an audit without its tree") { known.export("out", receipt.copy(checked = receipt.checked.copy())) }
                val foreign = receipt.review.key.run { copy(binding = binding.copy(baseArtifactSha256 = digest("x"))) }
                refuse("review of another tree") { known.export("out", receipt.copy(review = receipt.review.copy(key = foreign))) }
            }
        },
        // The other root is never tried instead.
        "wrong" to {
            both { pair, root ->
                val other = TreeBindRoot.entries.single { it != root }
                val s = sample(pair, root, stated = other)
                val first = s.layout.entries.first().path
                refuse(CHANGE_MISSING, DELTA, if (other == TreeBindRoot.BELOW) "system/$first" else first) { s.bind() }
                val right = sample(pair, root)
                val receipt = right.bind().audit(right.stage)
                refuse("layout file missing from the inventory") {
                    right.export("out", receipt.copy(root = other))
                }
            }
        },
        "twice" to {
            for (pair in owners) {
                val s = sample(pair, TreeBindRoot.BELOW) {
                    for ((_, path) in layout.entries) put("system/system/$path", checkNotNull(final.remove("system/$path")))
                }
                refuse(CHANGE_MISSING, DELTA, "system/${s.layout.entries.first().path}") { s.bind() }
                // No system directory in the base: the delta must not bring one along to make the statement true.
                val absent = sample(pair, TreeBindRoot.BELOW) {
                    base.keys.removeIf { it == "system" || it.startsWith("system/") }
                    final.remove("system/etc/keep") // Everything else is an app, a reviewed change or a parent of them.
                }
                refuse(CHANGE_UNDECLARED, DELTA, "system") { absent.bind() }
            }
        },
        "other-files" to {
            for (pair in owners) {
                // Two files with one name, both changed. Each stays where the review says it is.
                val s = sample(pair, TreeBindRoot.BELOW) { put("etc/edit", file("partition after")); other += "etc/edit" }
                val files = checkNotNull(s.apps().tree.checked.tree).entries.associate { it.path to it.node }
                check(files["etc/edit"] == s.draft.file("partition after") && files["system/etc/edit"] == s.draft.file("edit after"))
                for (path in listOf("init.conf", "etc/keep", "system/etc/keep")) check(files[path] == s.draft.base[path])
                check("system/init.conf" !in files && "system/system" !in files && "app" !in files && "priv-app" !in files)

                refuse(CHANGE_MISSING, DELTA, "etc/edit") {
                    sample(pair, TreeBindRoot.BELOW) { other.clear(); other += "etc/edit" }.bind()
                }
                refuse(CHANGE_UNDECLARED, DELTA, "etc/keep") {
                    sample(pair, TreeBindRoot.BELOW) { put("etc/keep", file("quiet")) }.bind()
                }
                // The directories of the applications are implied under the stated root only.
                refuse(CHANGE_UNDECLARED, DELTA, "app") { sample(pair, TreeBindRoot.BELOW) { put("app", folder) }.bind() }
                refuse(CHANGE_UNDECLARED, DELTA, "system") { sample(pair, TreeBindRoot.PARTITION) { put("system", folder) }.bind() }
            }
        },
        // A second copy is refused after the audit. Before that it already does not pass for the application.
        "decoy" to {
            both { pair, root ->
                val s = sample(pair, root) {
                    val aside = if (root == TreeBindRoot.BELOW) HOME else "system/$HOME"
                    put(aside, final.getValue(at(HOME)))
                    other += aside
                    put(at(HOME), file("x" + text("LumenHome").drop(1)))
                }
                refuse(TWO_ROOTS) { s.bind().audit(s.stage) }
                val e = refuse<ApkDeltaRejected> { s.apps() }
                check(e.issue == ApkDeltaIssue.SHA && e.app == "LumenHome") { "$e" }
            }
        },
        // The layout says product/ below the system directory. Where a base links it elsewhere, nothing is redirected.
        "linked-product" to {
            both { pair, root ->
                val s = sample(pair, root) {
                    val link = Node(Payload.Symlink("/product"), folder.attributes)
                    base[at("product")] = link
                    final[at("product")] = link
                }
                val bound = s.bind()
                val e = refuse<PrepackTreeAudit.Mismatch> { bound.audit(s.dir) }
                check(e.issue == PrepackTreeAudit.Issue.DELTA && e.relativePath.orEmpty().startsWith(s.draft.at("product/"))) { "$e ${e.relativePath}" }
            }
        },
        "all-pairs" to {
            var placed = 0
            var exported = 0
            for (pair in pairs) for (root in TreeBindRoot.entries) {
                val s = sample(pair, root)
                val receipt = s.apps().tree
                check(s.directories(receipt).directories.prefix == root.prefix)
                placed += s.layout.entries.size
                if (s.layout.declaration.profile.capabilities.fs == "erofs") { s.export("out", receipt); exported++ }
                else refuse("not an EROFS layout") { s.export("out", receipt) }
            }
            val layouts = pairs.map { (model, stock) -> AppLayout.resolve(planner, model, stock) }
            check(pairs.containsAll(owners) && placed == 2 * layouts.sumOf { it.entries.size } && exported == 2 * layouts.count { it.declaration.profile.capabilities.fs == "erofs" }) { "$placed $exported" }
        },
    )
}

fun main(args: Array<String>) {
    require(args.size == 3) { "expected registry, scratch parent and selection" }
    val scratch = Files.createTempDirectory(Path.of(args[1]).toRealPath(), "approot")
    val cases = AppRootCases(Planner.unreviewed(Path.of(args[0])), scratch)
    val names = if (args[2] == "all") cases.all.keys.toList() else args[2].split(",")
    require(names.distinct().size == names.size && names.all { it in cases.all }) { "BLOCKED: unknown approot case" }
    val passed = mutableListOf<String>()
    for (name in names) {
        cases.refused = 0
        cases.all.getValue(name).invoke()
        println("APPROOT CASE $name OK refused=${cases.refused}")
        passed += name
    }
    println("APPROOT CASES ${names.size}/${cases.all.size}")
    scratch.toFile().deleteRecursively()
    if (passed.isNotEmpty()) GateReceipt.asked()?.write(cases.all.keys, passed)
}
