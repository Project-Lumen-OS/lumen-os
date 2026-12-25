// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermissions
import java.security.Security
import java.util.HexFormat
import java.util.UUID
import org.lumen.imageplan.AppLabels
import org.lumen.imageplan.AppBundle
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.AppProjection
import org.lumen.imageplan.Bench
import org.lumen.imageplan.FileCapabilities
import org.lumen.imageplan.FileCapability
import org.lumen.imageplan.FileCapabilityRow
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.PACKAGES
import org.lumen.imageplan.PackageIdentity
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
import org.lumen.imageplan.PublishedCodes
import org.lumen.imageplan.Reviewed
import org.lumen.imageplan.StandIns
import org.lumen.imageplan.allowing
import org.lumen.imageplan.applabelbind.AppLabelVerdict
import org.lumen.imageplan.baseproof.BaseProofReason
import org.lumen.imageplan.createPrivateDirectory
import org.lumen.imageplan.digest
import org.lumen.imageplan.inputreceipt.InputReceiptIssue
import org.lumen.imageplan.inputreceipt.InputReceiptPart
import org.lumen.imageplan.inputreceipt.InputReceiptProblem.*
import org.lumen.imageplan.inputreceipt.InventoryOrigin.RESTORED_STAGE
import org.lumen.imageplan.matrix.matrixStage
import org.lumen.imageplan.packchain.PackAdmitted
import org.lumen.imageplan.packchain.PackHandoff
import org.lumen.imageplan.packchain.archive
import org.lumen.imageplan.packinputs.PackInputsIssue.*
import org.lumen.imageplan.packread.PackReadCompare.Capability
import org.lumen.imageplan.receiptbind.ReceiptBindRefused
import org.lumen.imageplan.systemlayer.LayerDesk
import org.lumen.imageplan.systemlayer.LayerGround
import org.lumen.imageplan.systemlayer.LayerIssue
import org.lumen.imageplan.systemlayer.LayerRefused
import org.lumen.imageplan.systemlayer.LayerTools
import org.lumen.imageplan.systemlayer.LayerValues
import org.lumen.imageplan.teachingModule
import org.lumen.imageplan.treebind.TreeBindDeclared
import org.lumen.imageplan.treebind.TreeBindDigest
import org.lumen.imageplan.treebind.TreeBindKey
import org.lumen.imageplan.treebind.TreeBindReceipt
import org.lumen.tracks.ext4reader.Ext4Census
import org.lumen.tracks.ext4reader.Ext4Node
import org.lumen.tracks.gateproof.GateReceipt
import org.lumen.tracks.imageanswers.AnswerRow
import org.lumen.tracks.paxreader.NeutralBytes
import org.lumen.tracks.paxreader.NeutralImage
import org.lumen.tracks.paxreader.NeutralNode
import org.lumen.tracks.paxreader.PackedLab
import org.lumen.tracks.paxreader.PaxReaderProfile
import org.lumen.tracks.paxreader.PaxReaderReason
import org.lumen.tracks.paxreader.PaxReaderRefusal
import org.lumen.tracks.paxreader.readPaxReaderImage

// From the records of a neutral base, neutral packages and the neutral layer of LayerDesk to a delivery, and every refusal on the way. The base is a text and not an image, its tree
// and census are written here in the form of BaseTree. The packages are those of ProducerBindTest, whose SHA-256 only this JVM answers with the reviewed pin. No APK, no real base,
// and no record here is about one.
private const val TITAN = "eye000-v1.0.1"
/** A public commit that nobody made. */
private const val COMMIT = "0123456789abcdef0123456789abcdef01234567"
private val SOURCE = digest("neutral-source")
private const val SYSTEM = "u:object_r:system_file:s0"
private const val NEUTRAL = "u:object_r:neutral_file:s0"
private const val TOOL = "bin/neutral-tool"
private const val CONF = "etc/neutral.conf"
private const val KEYBOARD = "product/app/LeanbackIME"
private const val BASE = "neutral"
private const val RELEASED = "1.0.10-beta4"
private val documents = listOf("sources.tsv", "inventory.tsv", "origin.tsv", "capabilities.tsv")
/** Two values of security.capability as they are stored, with the permitted sets 0x400 and 0xc0. */
private const val NET = "0100000200040000000000000000000000000000"
private const val IDS = "01000002c0000000000000000000000000000000"

private fun attributes(mode: String, uid: Int = 0, gid: Int = 0, label: String = NEUTRAL) = ImageAttributes(mode, uid, gid, label)
private fun folder(mode: String = "0755", uid: Int = 0, gid: Int = 0, label: String = NEUTRAL) = Node(Payload.Directory, attributes(mode, uid, gid, label))
private fun file(text: String, mode: String = "0644", uid: Int = 0, gid: Int = 0, label: String = NEUTRAL) =
    Node(Payload.Regular(text.length.toLong(), digest(text)), attributes(mode, uid, gid, label))
private fun listSum(node: Node) = node.payload.let { if (it is Payload.Symlink) digest(it.target) else (it as Payload.Regular).sha256 }
private fun listSize(node: Node) = node.payload.let { if (it is Payload.Symlink) it.target.length.toLong() else (it as Payload.Regular).length }
private fun listRow(name: String, sum: String, size: Any) = "  {\n    \"SHA256\": \"$sum\",\n    \"Name\": \"$name\",\n    \"Size\": $size\n  }"
private fun link(target: String) = Node(Payload.Symlink(target), attributes("0777", 0, 2000, "u:object_r:neutral_link:s0"))

/** The inputs of one build as they lie on the disk. A case changes one of them and nothing else. */
internal class Desk(val root: Path, val pair: String, val module: Path, val bundle: Path) {
    /** The records of the base in the module. */
    var records: Path = module.resolve("bases/$BASE")
    val image: Path = root.resolve("base.bin")
    val buildList: Path = root.resolve("installed-files.json")
    val trees: Path = root.resolve("trees")
    var baseTree: Path = trees.resolve(BASE)
    val tree: Path get() = baseTree.resolve("tree")
    val out: Path = Files.createDirectories(root.resolve("out"))
    var apps = bundle
    var destination: Path = out.resolve("delivery")
    var version = LayerDesk.values.version
    var buildId = LayerDesk.values.buildId
    var commit: String? = null
    /** Only for an image on a base of one's own: its directory. */
    var own: Path? = null
    /** What came back from the signing computer, see SignTest. */
    var signed: Path? = null
    val inputs = mutableMapOf("base-$BASE" to image, "base-$BASE-files" to buildList)
    /** What the base has, and what the layer makes of it. */
    var base = emptyMap<String, Pair<Node, String?>>()
    var layered = emptyMap<String, Pair<Node, String?>?>()
    /** The same with the version, the build id and the commit that a review has in their places. */
    var reviewable = emptyMap<String, Pair<Node, String?>?>()

    val order get() = PackOrder(module, version, buildId, commit, apps, trees, own, emptyList(), inputs, signed)
    fun document(name: String): Path = if (name == PackReviews.TABLE) module.resolve(name) else records.resolve(name)
    fun lines(name: String) = Files.readAllLines(document(name))
    fun edit(name: String, change: (MutableList<String>) -> Unit) {
        Files.write(document(name), lines(name).toMutableList().also(change))
    }

    /** Another text of the build list, and origin.tsv names it. So a refusal is about what the list says. */
    fun list(change: (String) -> String) {
        val before = Files.readString(buildList)
        val after = change(before)
        check(after != before) { "no change" }
        Files.writeString(buildList, after)
        cell("origin.tsv", "build-list", "sha256", digest(after))
    }

    /** The rows of origin.tsv behind the origin itself, in any order. */
    fun proofs(change: (MutableList<String>) -> Unit) = edit("origin.tsv") { all ->
        val rows = all.drop(2).toMutableList().also(change).sorted()
        while (all.size > 2) all.removeLast()
        all.addAll(rows)
    }

    /** What a row of restored-bases.tsv has to say about origin.tsv: `grep -v '^inventory<tab>' origin.tsv | sha256sum`. */
    fun proofsSum() = digest(lines("origin.tsv").filterNot { it.startsWith("inventory\t") }.joinToString("") { "$it\n" })

    /** Another text of a document, and origin.tsv names it. So a refusal is about what the document says. */
    fun named(name: String, change: (MutableList<String>) -> Unit) {
        edit(name, change)
        cell("origin.tsv", name.removeSuffix(".tsv").takeIf { it == "inventory" } ?: name, "sha256", digest(Files.readAllBytes(document(name))))
    }

    /** Replaces one cell in the row that starts with [key], or in the only one. */
    fun cell(name: String, key: String?, column: String, value: String) = edit(name) { all ->
        val index = if (key == null) 1.also { check(all.size == 2) } else all.indexOfFirst { it.startsWith("$key\t") }
        val cells = all[index].split('\t').toMutableList()
        val at = all[0].split('\t').indexOf(column)
        check(cells[at] != value) { "no change" }
        cells[at] = value
        all[index] = cells.joinToString("\t")
    }

    /** One cell of the review of this pair. */
    fun review(column: String, value: String) = cell(PackReviews.TABLE, null, column, value)
    val reviewed get() = lines(PackReviews.TABLE)[1].split('\t')
}

/** [module] has the tables, those of the teaching set or of a real module, and [images] is the directory of the golden images for the cases that need one. */
internal class InputsLab(val module: Path, private val scratch: Path, private val images: Path? = null, packages: Path = module.resolve(PACKAGES)) {
    val golden get() = PackedLab(checkNotNull(images), fresh())
    private val planner = Planner.load(module.resolve("registry.toml"))
    /** What `apps` leaves, with neutral archives. */
    val bundle: Path = Bench(module, scratch, packages).bundle()
    private val finished by lazy { AppProjection(planner, bundle, scratch.resolve("unused")) }
    fun layout(pair: String) = AppLayout.resolve(planner, pair.substringBefore('-'), pair.substringAfter('-'))
    fun apks(pair: String) = finished.packages(pair)
    var refused = 0

    fun discard(root: Path) = PackStage.discard(root)

    fun fresh(): Path = Files.createTempDirectory(scratch, "inputs-")
    fun copyOfBundle(): Path = Files.createDirectory(fresh().resolve("bundle")).also { to -> Files.list(bundle).use { it.toList() }.forEach { Files.copy(it, to.resolve(it.fileName)) } }
    /** Another content of the package [key] in [bundle], with its line in apps.tsv. */
    fun repack(bundle: Path, key: String) {
        val file = bundle.resolve("$key.apk")
        val old = digest(Files.readAllBytes(file))
        Files.write(file, Files.readAllBytes(file).also { bytes -> bytes[45] = (bytes[45].toInt() xor 1).toByte() })
        val table = bundle.resolve(AppBundle.INDEX)
        Files.write(table, Files.readAllLines(table).map { if (it.startsWith("$key\t")) it.replace(old, digest(Files.readAllBytes(file))) else it })
    }
    /** The lines of apps.tsv in [bundle] after [change]. */
    fun table(bundle: Path, change: (List<String>) -> List<String>) = bundle.resolve(AppBundle.INDEX).let { Files.write(it, change(Files.readAllLines(it))) }
    /** The recorded facts of the base of [desk], which its tables name. */
    fun ground(desk: Desk) = LayerGround(BASE, digest(Files.readAllBytes(desk.image)), SOURCE, BASE)

    /** Everything that a system image has around the apps. Owners, modes and labels differ from node to node. */
    private fun base(): Map<String, Pair<Node, String?>> {
        fun text(it: String, mode: String = "0644", uid: Int = 0, gid: Int = 0, label: String = NEUTRAL) = file(it, mode, uid, gid, label) to it
        val system = linkedMapOf("" to (folder(label = SYSTEM) to null), "app" to (folder(label = SYSTEM) to null), "app/Neutral" to (folder(label = SYSTEM) to null),
            "app/Neutral/Neutral.apk" to text("NOT AN APK\n"), TOOL to text("tool\n", "0755", 0, 2000, "u:object_r:neutral_tool_exec:s0"), "bin/neutral-link" to (link("neutral-tool") to null),
            "etc/empty" to (folder("0700", 1000, 1000, "u:object_r:neutral_data:s0") to null), CONF to text("kept\n", "0640", 1000, 1001),
            "etc/dangling" to (link("/vendor/etc/none.conf") to null), "etc/loop" to (link("../etc") to null), "etc/no-text" to text(""))
        val top = linkedMapOf("" to (folder("0755", 0, 2000) to null), "etc" to (link("/system/etc") to null), "init" to (link("/system/bin/init") to null), "lost+found" to (folder("0700") to null))
        return top + (system + LayerDesk.base).mapKeys { (path, _) -> if (path.isEmpty()) "system" else "system/$path" }
    }

    /** The apps whose packages the image names as those that send statistics. */
    private fun values(desk: Desk) = LayerValues(BASE, desk.version, desk.buildId, listOf("Projector", "Updater").filter { "Lumen$it" in layout(desk.pair).required }.map { app -> finished.identity(apks(desk.pair).single { it.app == "Lumen$app" }.recipe).owner }.sorted().joinToString(","), desk.commit.takeIf { desk.version == RELEASED })

    /** A node in words, as a review shows it. */
    fun shown(node: Node?) = node?.run {
        val (kind, content) = when (val payload = payload) { Payload.Directory -> "d" to "-"; is Payload.Regular -> "f" to "${payload.length} ${payload.sha256}"; is Payload.Symlink -> "l" to payload.target }
        attributes.run { "$kind $mode $uid $gid $label $content" }
    } ?: "-"

    /**
     * A sound desk. The review is worked out here from the base, the layout, the pins and what LayerDesk says about its recipe, not taken from PackInputs. [recipe] changes the recipe or
     * its inputs, and [after] says what that makes of the base. [change] alters the base itself, so that its image, census, records and review agree in it. [capability] is what
     * the census found, byte by byte, and [stated] the masks that the inventory, the reviewed rows and the review agree on. [blanked] has zeros in the published image. [order] comes first.
     */
    fun desk(pair: String = TITAN, capability: Map<String, String> = emptyMap(), stated: Map<String, String> = capability.mapValues { mask(it.value) }, blanked: Set<String> = emptySet(),
             after: (MutableMap<String, Pair<Node, String?>?>) -> Unit = {}, recipe: LayerDesk.() -> Unit = {}, order: Desk.() -> Unit = {}, change: (MutableMap<String, Pair<Node, String?>>) -> Unit = {}): Desk {
        val layout = layout(pair)
        val root = fresh()
        val layer = LayerDesk(root, layout)
        val desk = Desk(root, pair, layer.module, bundle).apply(order)
        val recorded = base().toMutableMap().also(change).toSortedMap()
        val base = recorded.mapValues { (path, entry) -> if (path !in blanked) entry else "\u0000".repeat(entry.second!!.length).let { zeros -> entry.first.copy(payload = Payload.Regular(zeros.length.toLong(), digest(zeros))) to zeros } }.toSortedMap()
        fun text(nodes: Map<String, Pair<Node, String?>>) = "NEUTRAL TEXT, NOT AN IMAGE ${digest(nodes.toString() + capability)}\n"
        Files.writeString(desk.image, text(base))
        val image = digest(text(base))
        layer.base = digest(text(recorded)) to SOURCE
        if (blanked.isNotEmpty()) layer.published = image
        layer.apply(recipe).write()
        tables(desk.module)

        Files.createDirectories(desk.tree)
        for ((path, entry) in base) when (val payload = entry.first.payload) {
            Payload.Directory -> if (path.isNotEmpty()) Files.createDirectory(desk.tree.resolve(path))
            // Each letter is one byte, so a base can have a file that is no text.
            is Payload.Regular -> Files.write(desk.tree.resolve(path), entry.second!!.toByteArray(Charsets.ISO_8859_1))
            is Payload.Symlink -> Files.createSymbolicLink(desk.tree.resolve(path), Path.of(payload.target))
        }
        // The neutral host modes that BaseTree gives, whatever the umask of this JVM is.
        for ((path, entry) in base) if (entry.first.payload !is Payload.Symlink)
            Files.setPosixFilePermissions(desk.tree.resolve(path), PosixFilePermissions.fromString(if (entry.second == null) "rwxr-xr-x" else "rw-r--r--"))
        Files.write(desk.baseTree.resolve("census.tsv"), Ext4Census(image, text(base).length.toLong(), UUID(0, 1), text(base).length.toLong(),
            base.entries.mapIndexed { i, (path, entry) ->
                Ext4Node(path, entry.first, capability[path]?.let { Capability.Raw(it) } ?: Capability.Absent, 11L + i, 1)
            }).encode())

        // The review: every app in its place, every directory above it that the base lacks, what the layer does, and nothing else.
        val pins = apks(pair).associateBy { it.app }
        val apps = layout.entries.associate { entry -> pins.getValue(entry.app).let { apk -> "system/${entry.path}" to Node(Payload.Regular(Files.size(apk.file), apk.pin), attributes("0644", label = SYSTEM)) } }
        val added = sortedMapOf<String, Node>()
        for (path in apps.keys) {
            val parts = path.split('/')
            for (length in 1 until parts.size) parts.take(length).joinToString("/").let { if (it !in base) added[it] = Node(Payload.Directory, attributes("0755", label = SYSTEM)) }
        }
        val before = base.mapValues { it.value.first }
        desk.base = base
        fun layered(values: LayerValues) = LayerDesk.after(layout, values).toMutableMap().also(after).mapKeys { "system/${it.key}" }
        desk.layered = layered(values(desk))
        desk.reviewable = layered(values(desk).run { LayerValues(this.recipe, "0.0.0", "200001010000", statsApps, null) })
        val layered = desk.reviewable.mapValues { it.value?.first }
        val final = (before + layered + added + apps).mapNotNull { (path, node) -> node?.let { path to it } }.toMap()
        val binding = Binding(layout.identity, digest(text(recorded)), "system")
        // A review is about the base as it was built, whatever is blanked in the published image.
        val key = TreeBindKey(pair.substringBefore('-'), pair.substringAfter('-'), SOURCE, binding)
        val built = recorded.mapValues { it.value.first }
        val edits = (layered + added + apps).map { Edit(it.key, built[it.key], it.value) }
        val capabilities = if (stated.isEmpty()) "-" else TreeBindDigest.capabilities(ImageMetadataWriter.Binding(layout.identity, binding.baseArtifactSha256, "system"), FileCapabilities(stated.toSortedMap().map { FileCapabilityRow(it.key, it.value.removePrefix("0x").toULong(16)) }))
        val review = listOf(key.model, key.stock, "checking", TreeBindDigest.inventory(TreeBindDeclared(key, BaseInventory(binding, built.map { Entry(it.key, it.value) }))), TreeBindDigest.delta(TreeBindDeclared(key, ApprovedDelta(binding, edits))),
            TreeBindDigest.policy(TreeBindDeclared(key, EffectivePolicy(binding, final.map { AttributeEntry(it.key, it.value.attributes) }))), capabilities,
            digest(layered.keys.sorted().joinToString("") { "$it\n" }), edits.map { digest("${it.path}\n${shown(it.after)}").take(6) }.toSet().sorted().joinToString(""))
        Files.writeString(desk.document(PackReviews.TABLE), "model stock state inventory delta policy capabilities other_changes marks".replace(' ', '\t') + "\n" + review.joinToString("\t", postfix = "\n"))

        Files.createDirectories(desk.records)
        fun write(name: String, header: String, rows: List<List<Any?>>) {
            Files.writeString(desk.document(name), (listOf(header.split(' ')) + rows).joinToString("") { it.joinToString("\t", postfix = "\n") })
        }
        val sources = listOf("neutral/base" to digest("neutral base").take(40), "neutral/tools" to digest("neutral tools"))
        write("sources.tsv", "name revision", sources.map { it.toList() })
        write("inventory.tsv", "path type mode uid gid label capability size sha256 target", recorded.map { (path, entry) ->
            val payload = entry.first.payload
            listOf(path.ifEmpty { "." }, when (payload) { Payload.Directory -> "d"; is Payload.Regular -> "f"; is Payload.Symlink -> "l" }) + entry.first.attributes.run { listOf(mode, uid, gid, label) } +
                (stated[path] ?: "0x0") +
                listOf((payload as? Payload.Regular)?.length ?: "-", (payload as? Payload.Regular)?.sha256 ?: "-", (payload as? Payload.Symlink)?.target ?: "-")
        })
        // The list of the build names every file and link of the system directory by its place on the device, the longest first. It is a neutral text in the form of that tool.
        // What lies beside the system directory has a row of its own.
        val (listed, alone) = recorded.mapValues { it.value.first }.filterValues { it.payload != Payload.Directory }.entries.partition { it.key.startsWith("system/") }
        val installed = listed.map { (path, node) -> Triple(path.removePrefix("system/"), listSum(node), listSize(node)) }.sortedByDescending { it.third }
        Files.writeString(desk.buildList, installed.joinToString(",\n", "[\n", "\n]") { (name, sum, size) -> listRow("/system/$name", sum, size) })
        write("origin.tsv", "name sha256 proves", listOf(listOf("BUILD_STAGE", "-", "-")) +
            (alone.filter { it.value.payload is Payload.Regular }.map { listOf("file/${it.key}", listSum(it.value), "where this neutral file comes from") } + listOf(
                listOf("build-list", digest(Files.readAllBytes(desk.buildList)), "a neutral list, not of a build"), listOf("inventory", digest(Files.readAllBytes(desk.document("inventory.tsv"))), "what this origin is about"),
                listOf("neutral-log", digest("neutral log"), "nothing, it is a neutral text"), listOf("sources", digest(sources.joinToString("") { "${it.first}\t${it.second}\n" }), "what this origin is about"))).sortedBy { it.first() })
        write("capabilities.tsv", "path permitted source", stated.toSortedMap().map { listOf(it.key, it.value, "neutral:2") })
        if (blanked.isNotEmpty()) write("blanked.tsv", "path reason", blanked.sorted().map { listOf(it, "a neutral reason") })
        return desk
    }

    /**
     * A desk with the version of a release, from one commit without a changed file, and a module of its own whose registry has [entry] as the only candidate of eye000. For the reviewed
     * registry somebody pins a new digest with that. Here only this JVM answers its SHA-256 with the pin, as for the packages. No package went out before but [published], a row of codes.tsv.
     */
    fun released(entry: String = "v1.0.1 $RELEASED 10-NEUTRAL", published: String = "Miracast\t*\torg.lumen.miracast\t112\t1.0.12\tneutral-1\timage\t-", recipe: LayerDesk.() -> Unit = {}, change: (MutableMap<String, Pair<Node, String?>>) -> Unit = {}): Desk {
        val desk = desk(recipe = recipe, order = { version = RELEASED; commit = COMMIT }, change = change)
        val registry = desk.module.resolve("registry.toml")
        Files.writeString(registry, Files.readString(registry).allowing("eye000", entry))
        StandIns.pins[HexFormat.of().formatHex(StandIns.real().digest(Files.readAllBytes(registry)))] = Reviewed.digests.getValue(registry.fileName.toString())
        codes(desk, published)
        return desk
    }

    /** [published] in published/codes.tsv, and every other app of the image as one that never went out. */
    fun codes(desk: Desk, published: String) = layout(desk.pair).required.map { it.removePrefix("Lumen") }.filterNot { published.startsWith("$it\t") }.map { "$it\t*\torg.lumen.neutral\t-\t-\t-\t-\t-" }.let { rows ->
        Files.writeString(Files.createDirectories(desk.module.resolve("published")).resolve("codes.tsv"), (listOf(PublishedCodes.header.joinToString("\t")) + rows + published).joinToString("") { "$it\n" })
    }

    /** The pairs with a tree and the rows of problems.tsv that matrixStage leaves for [desk]. */
    fun matrixAnswer(desk: Desk): Pair<List<String>, List<String>> {
        val out = fresh().resolve("out")
        matrixStage(desk.module, desk.order, out, 1, desk.pair, LayerDesk.Tools) {}
        fun rows(name: String) = Files.readAllLines(out.resolve(name)).drop(1)
        return rows("trees.tsv").map { it.substringBefore('\t') } to rows("problems.tsv")
    }

    private fun tables(to: Path) {
        for (name in listOf("registry.toml", "app-operations.tsv", "revisions.tsv", "app-labels.tsv", "restored-bases.tsv")) {
            Files.createDirectories(to.resolve(name).parent)
            Files.copy(module.resolve(name), to.resolve(name))
        }
    }

    /**
     * The same base after the list of its build was lost: its records have a restored stage, and restored-bases.tsv of its
     * module accepts it with the neutral decision 10-NEUTRAL. The grounds and the names are written here from the inventory, no code of
     * the module makes them. [row] changes the only row of that table.
     */
    fun restored(capability: Map<String, String> = emptyMap(), row: (MutableList<String>) -> Unit = {}): Desk {
        val desk = desk(capability = capability)
        val nodes = desk.lines("inventory.tsv").drop(1).map { it.split('\t') }
        val special = mapOf("lost+found" to "packer", "system/$TOOL" to "rewritten", "system/bin/neutral-link" to "rewritten", "system/$CONF" to "made-again", "system/etc/no-text" to "run-unread")
        val grounds = nodes.map { it[0] to (special[it[0]] ?: if (it[1] == "d") "directory" else "run") }
        Files.writeString(desk.document("grounds.tsv"), "path\tground\n" + grounds.joinToString("") { "${it.first}\t${it.second}\n" })
        // In no order, as the program of the run leaves them.
        val names = nodes.filter { it[1] != "d" && it[0].startsWith("system/") }.map { it[0].removePrefix("system/") }.reversed()
        Files.writeString(desk.document("run-names.txt"), names.joinToString("") { "$it\n" })
        desk.edit("origin.tsv") { all -> all[1] = "RESTORED_STAGE\t-\t10-NEUTRAL" }
        val list = digest(Files.readAllBytes(desk.buildList))
        desk.proofs { all ->
            all.removeAll { it.startsWith("build-list\t") }
            all += listOf("restored-list\t$list\ta neutral list", "grounds.tsv\t${digest(Files.readAllBytes(desk.document("grounds.tsv")))}\ta neutral ground of every node",
                "run-names.txt\t${digest(Files.readAllBytes(desk.document("run-names.txt")))}\tneutral names", "second-packing\t${digest("second packing")}\ta neutral text",
                "second-packing-compared\t${digest("compared")}\ta neutral text", "again/neutral.conf\t${digest("again")}\ta neutral text", "missing/installed-files.json\t-\twritten over by a neutral text",
                "missing/orders.txt\t-\tlost as well", "again/orders.txt\t${digest("orders")}\ta neutral text")
        }
        val image = ground(desk).image
        val counts = listOf("directory", "run", "run-unread", "rewritten", "made-again", "packer").map { word -> "${grounds.count { it.second == word }}" }
        val table = desk.module.resolve("restored-bases.tsv")
        val cells = (listOf("neutral", image, SOURCE, "10-NEUTRAL", list, "installed-files.json,orders.txt") + counts + desk.proofsSum()).toMutableList().also(row)
        Files.writeString(table, Files.readAllLines(table)[0] + "\n" + if (cells.isEmpty()) "" else cells.joinToString("\t", postfix = "\n"))
        return desk
    }

    /** The low word of the permitted set, written by hand in the only form that a mask can repeat. */
    private fun mask(hex: String) = "0x" + Integer.toHexString(Integer.reverseBytes(Integer.parseUnsignedInt(hex.substring(8, 16), 16)))

    val sources: Path = module.resolve("registry.toml")

    fun sources(desk: Desk, tools: LayerTools = LayerDesk.Tools) = PackSources(desk.module, desk.order, desk.pair, tools)

    /** One later process as the build starts it, in this JVM: only here the neutral packages have the reviewed pins. */
    fun audit(action: String, desk: Desk, vararg more: Any) = PackAudit.run(listOf(action, "${desk.module}", "${fresh().resolve("order.tsv").also(desk.order::write)}", desk.pair) + more.map { "$it" }, LayerDesk.Tools)

    fun stage(desk: Desk, tools: LayerTools = LayerDesk.Tools): PackAdmitted = PackStage.stage(sources(desk, tools), desk.destination)
    fun said(desk: Desk): List<List<String>> = Files.readAllLines(desk.destination.resolve("stage.tsv")).map { it.split('\t') }

    /** The sound inputs, then [change], and a refusal that leaves neither a delivery nor a scratch directory. */
    inline fun <reified T : Throwable> refuse(desk: Desk = desk(), change: (Desk) -> Unit = {}, ok: (T) -> Boolean) {
        change(desk)
        val before = listing(desk.out)
        val e = runCatching { stage(desk) }.exceptionOrNull()
        check(e is T && ok(e)) { "got ${e ?: "a delivery"} ${(e as? PackInputsRefused)?.relativePath.orEmpty()}" }
        check(listing(desk.out) == before) { "a refused stage left something behind" }
        refused++
    }

    fun refuse(issue: PackInputsIssue, path: String?, desk: Desk = desk(), change: (Desk) -> Unit) =
        refuse<PackInputsRefused>(desk, change) { it.issue == issue && it.relativePath == path && (path.isNullOrEmpty() || path !in it.message!!) }

    /** Names and times. The time of [root] itself is left out: a scratch directory comes and goes in it. */
    fun listing(root: Path): List<String> = Files.walk(root).use { all ->
        all.map { if (it == root) "" else "${root.relativize(it)} ${Files.getLastModifiedTime(it, NOFOLLOW_LINKS)}" }.sorted().toList()
    }

    /** The loader alone. [where] is the document and, if there is one, the line that the refusal has to name. */
    fun unread(issue: PackInputsIssue, where: String, change: (Desk) -> Unit) {
        val root = fresh()
        val desk = Desk(root, TITAN, root.resolve("module"), bundle)
        Files.createDirectories(desk.records)
        for (name in documents) Files.copy(sound.document(name), desk.document(name))
        PackBase.load(desk.records, ground(sound))
        change(desk)
        val e = runCatching { PackBase.load(desk.records, ground(sound)) }.exceptionOrNull()
        check(e is PackInputsRefused && e.issue == issue && (e.where == where || e.where.startsWith("$where ") || e.where.startsWith("$where:"))) { "expected $issue $where, got ${e ?: "accepted records"}" }
        refused++
    }
    /** With two capabilities, so that every document has more than one row or may have only one. */
    val sound by lazy { desk(capability = mapOf("system/$TOOL" to NET, "system/$CONF" to IDS)) }
}

private fun tree(root: Path): Map<String, String> = Files.walk(root).use { all ->
    all.toList().associate { path ->
        val mode = (Files.getAttribute(path, "unix:mode", NOFOLLOW_LINKS) as Int).toString(8)
        root.relativize(path).toString() to when {
            Files.isSymbolicLink(path) -> "link ${Files.readSymbolicLink(path)}"
            Files.isDirectory(path, NOFOLLOW_LINKS) -> "directory $mode"
            else -> "file $mode ${Files.getAttribute(path, "unix:nlink", NOFOLLOW_LINKS)} ${digest(Files.readAllBytes(path))}"
        }
    }
}

/**
 * An LZ4 image of the delivered tree [root], laid out node by node. The attributes of these nodes have less than 100 bytes, so every
 * target lies in the block of its inode, and without [near] the one of etc/loop does not. [capable] are the files with the capability NET.
 */
private fun laid(from: PackAdmitted, root: Path, capable: Set<String> = emptySet(), packed: Boolean = true, near: Boolean = true, change: (NeutralNode) -> NeutralNode = { it }) = NeutralImage(
    checkNotNull(from.checked.tree.checked.tree).entries.map { (path, node) ->
        val data = when (val payload = node.payload) {
            Payload.Directory -> null
            is Payload.Regular -> NeutralBytes(Files.readAllBytes(root.resolve(path)))
            is Payload.Symlink -> NeutralBytes(payload.target.toByteArray())
        }
        change(NeutralNode("/$path", data, node.payload !is Payload.Regular, label = node.attributes.label!!, mode = node.attributes.mode.toInt(8), uid = node.attributes.uid!!,
            gid = node.attributes.gid!!, link = node.payload is Payload.Symlink, capability = if (path in capable) FileCapability.encode(0x400uL) else null))
    }, packed = packed, fits = { path, tail, size -> tail % 4096 + size <= 4096 && if (near || path != "/system/etc/loop") tail % 4096 >= 128 else tail % 4096 < 64 }).bytes

private fun receipt(vararg issues: Pair<InputReceiptPart, org.lumen.imageplan.inputreceipt.InputReceiptProblem>): (ReceiptBindRefused) -> Boolean =
    { e -> e.refusal.issues == issues.map { InputReceiptIssue(it.first, it.second) }.toSet() && e.refusal.proof == null }

private val cases = linkedMapOf<String, InputsLab.() -> String>(
    // From the order to the compared archive. Every node of the tree is looked at from outside.
    "sound" to {
        val archives = mutableListOf<String>()
        for (pair in listOf(TITAN, "g0082-v6.15.58", TITAN)) {
            val desk = desk(pair)
            val inputs = listOf(desk.module.parent, desk.baseTree, bundle).map(::listing)
            val admitted = stage(desk)
            check(listOf(desk.module.parent, desk.baseTree, bundle).map(::listing) == inputs) { "an input was changed" }
            check(Files.list(desk.out).use { it.toList() } == listOf(desk.destination)) { "scratch left behind" }
            val files = listOf("stage.tsv", "files.tsv", "differences.tsv")
            check(tree(desk.destination).filterKeys { '/' !in it } == mapOf("" to "directory 40700", "tree" to "directory 40755", "documents" to tree(desk.destination).getValue("documents")) +
                files.associateWith { "file 100600 1 ${digest(Files.readAllBytes(desk.destination.resolve(it)))}" })
            val pins = apks(pair).associate { it.app to it.pin }
            val apps = admitted.layout.entries.associate { "system/${it.path}" to "file 100644 1 ${pins.getValue(it.app)}" }
            val parents = apps.keys.flatMap { path -> generateSequence(path.substringBeforeLast('/', "")) { it.substringBeforeLast('/', "") }.takeWhile { it.isNotEmpty() } }
            // What the layer does was written by hand in LayerDesk.
            val layered = desk.layered.mapNotNull { (path, entry) -> entry?.let { path to if (it.second == null) "directory 40755" else "file 100644 1 ${digest(it.second!!)}" } }
            val wanted = (tree(desk.tree) - desk.layered.keys) + layered + parents.associateWith { "directory 40755" } + apps
            val found = tree(desk.destination.resolve("tree"))
            check(found == wanted) { "another tree ${(found.entries - wanted.entries).take(3)} ${(wanted.entries - found.entries).take(3)}" }
            check(admitted.checked.tree.checked.tree!!.entries.associate { it.path to it.node }.let { nodes -> desk.layered.all { (path, entry) -> nodes[path] == entry?.first } })
            val rows = said(desk)
            check(listOf(listOf("origin", "BUILD_STAGE"), listOf("commit", "none"), listOf("review", "same", "0", "none", "checking"), listOf("authorization", "NOT_GRANTED"), listOf("build-list", digest(Files.readAllBytes(desk.buildList))),
                listOf("unsigned", "A neutral package is not signed.")).all { it in rows } && documents.all { listOf("record", it, digest(Files.readAllBytes(desk.document(it)))) in rows }) { "$rows" }
            // Which packages went in: the app, the build that made it, its bytes and the version code that is declared for it.
            check(rows.filter { it[0] == "package" }.map { it.subList(1, 4) } == apks(pair).map { listOf(it.app, it.recipe, it.pin) } && rows.filter { it[0] == "package" }.all { it[4].toInt() > 0 }) { "$rows" }
            // Every file that decided the tree, as a later build finds it again.
            val decided = Files.readAllLines(desk.destination.resolve("files.tsv")).associate { it.split('\t').let { (file, sha256) -> file to sha256 } }
            check(decided.size == pins.size + 12 && decided.all { (file, sha256) -> digest(Files.readAllBytes(Path.of(file))) == sha256 }) { "$decided" }
            check(Files.readString(desk.destination.resolve("differences.tsv")) == "path\tin the base\tin the image\n")
            // Most new directories have some of the base beside them. Nothing is beside what lies in a new one.
            val (above, alone) = (parents.toSet() - desk.base.keys).partition { it.substringBeforeLast('/') in desk.base }
            val payloads = desk.base.filterKeys { it.startsWith("system/") }.values.map { it.first.payload }
            if (pair == TITAN) check(rows.filter { "listed" in it[0] || "own" in it[0] || it[0].startsWith("rules-") || "recorded" in it[0] } == listOf(listOf("listed-files", "${payloads.count { it is Payload.Regular }}"), listOf("listed-links", "${payloads.count { it is Payload.Symlink }}"),
                listOf("files-with-own-evidence", "0"), listOf("as-recorded", "modes, owners, labels, capabilities and the other links were not compared with a document of the build"),
                listOf("rules-like-all-beside", "${above.size}"), listOf("rules-like-one-kind-beside", "0"), listOf("rules-with-nothing-beside", "${alone.size}"))) { "$rows" }
            val report = PackHandoff.check(admitted.layout, admitted.checked.tree, admitted.evidence, archive(desk.destination))
            report.requireExact()
            archives += report.subject.imageSha256
        }
        check(archives.toSet().size == 2 && archives.first() == archives.last()) { "$archives" }
        "exact=${archives.size}"
    },
    // What the Gradle script writes for every process of an image, and what is asked of it before anything is read.
    "order" to {
        val sound = desk { it["system/etc/neutral.conf"] = file("kept\n") to "kept\n" }
        fun text(change: (List<String>) -> List<String> = { it }) = fresh().resolve("order.tsv").also { file -> sound.order.write(file); Files.write(file, change(Files.readAllLines(file))) }
        val read = PackOrder.read(sound.module, text())
        check(read.run { version == LayerDesk.values.version && buildId == LayerDesk.values.buildId && commit == null && packages == bundle && own == null && signed == null && local && places(ground(sound)).run { image == sound.image && list == sound.buildList && records == sound.records && tree == sound.baseTree } })
        PackOrder.read(sound.module, text { all -> all + "made\t${fresh()}" + "input.neutral-1\t${sound.image}" })
        fun bad(issue: PackInputsIssue, word: String, change: (List<String>) -> List<String>) = runCatching { PackOrder.read(sound.module, text(change)) }.exceptionOrNull().let { check(it is PackInputsRefused && it.issue == issue && word in it.where) { "$issue $word: $it" }; refused++ }
        fun value(key: String, vararg values: String) { for (value in values) bad(VALUE, value) { all -> all.map { if (it.startsWith("$key\t")) "$key\t$value" else it } } }
        value("version", "1.0", "01.0.10-beta", "1.0.10-r2", "0.0.0 beta", "v0.0.0", "-")
        value("build-id", "20261222", "202612220000-1", "202613220000", "202602300000", "202612222400", "202612220060", "-")
        value("commit", "main", COMMIT.take(12), COMMIT.uppercase())
        for (key in listOf("packages", "trees", "own", "signed")) value(key, "packages", "/tmp/../tmp")
        for (key in listOf("version", "build-id", "commit", "packages", "trees", "own", "signed")) bad(ROWS, "row $key") { all -> all.filterNot { it.startsWith("$key\t") } }
        bad(ROWS, "row version") { it + it.first() }
        bad(VALUE, "the row word") { it + "word\tneutral" }
        bad(CELLS, "word") { it + "word" }
        val linked = fresh().resolve("order.tsv").also { Files.createSymbolicLink(it, text()) }
        for (file in listOf(linked, linked.resolveSibling("none"))) check((runCatching { PackOrder.read(sound.module, file) }.exceptionOrNull() as? PackInputsRefused)?.issue == NOT_A_FILE)
        // An input that nobody has fetched is named with the way to get it.
        for (name in listOf("base-$BASE", "base-$BASE-files")) refuse<PackInputsRefused>(change = { it.inputs -= name }) { it.issue == MISSING && name in it.where && "fetchInputs" in it.where }
        "refused"
    },
    // Everything that the version of a release asks more. None of it stops a checking build.
    "release" to {
        val decided = released()
        stage(decided)
        val rows = said(decided)
        check(rows.containsAll(listOf(listOf("release-candidate", "10-NEUTRAL"), listOf("authorization", "NOT_GRANTED"), listOf("layer-version", RELEASED, LayerDesk.values.buildId), listOf("layer-source-commit", COMMIT), listOf("commit", COMMIT)))) { "$rows" }
        // A checking build of the same commit names it beside the image and not in it.
        val checking = desk(order = { commit = COMMIT }).also(::stage).let(::said)
        check(listOf("commit", COMMIT) in checking && checking.none { it[0] in listOf("release-candidate", "layer-source-commit") }) { "$checking" }
        fun refused(issue: PackInputsIssue, word: String, desk: Desk, change: (Desk) -> Unit = {}) = refuse<PackInputsRefused>(desk, change) { it.issue == issue && word in it.where }
        refused(RELEASE, "one commit without a changed file", released()) { it.commit = null }
        refused(RELEASE, "a base of your own", released()) { it.own = it.root }
        for (entry in listOf("v1.0.2 $RELEASED 10-NEUTRAL", "v1.0.1 1.0.10-beta5 10-NEUTRAL")) refused(RELEASE, "candidates of the model in registry.toml has no entry for this stock and version", released(entry))
        // Whether a version has a number is the rule of the model.
        refused(RELEASE, "1.0.10-beta50 for $TITAN", released()) { it.version = "1.0.10-beta50" }
        for (pair in listOf(TITAN, "other000-1.0.0.1", "g0171-v1.2.11", "ext4000-v1.0.2")) refused(RELEASE, "1.0.12 for $pair: candidates", desk(pair)) { it.version = "1.0.12"; it.commit = COMMIT }
        // The review of this pair, whole and unchanged.
        refused(REVIEW, "$TITAN: reviews.tsv has another delta", released()) { it.review("delta", digest("another")) }
        refused(REVIEW, "$TITAN: nobody has reviewed this pair", released()) { it.edit(PackReviews.TABLE) { all -> all.removeLast() } }
        // One row stands for every version, every build id and every commit, because the row itself is a part of the commit. So a checking build of the same files is the reviewed image too.
        val rowOf = { desk: Desk -> desk.lines(PackReviews.TABLE)[1] }
        val same = listOf(released(), desk(order = { version = "0.0.0" }), desk(order = { buildId = "202701010000" }))
        check(same.map(rowOf).distinct().size == 1)
        for (one in same) { stage(one); check(listOf("review", "same", "0", "none", "checking") in said(one)) }
        check(same.map { digest(Files.readAllBytes(it.destination.resolve("tree/system/product/etc/build.prop"))) }.distinct().size == 3)
        // A package of the base without a fix that it needs. Once it has another content the row speaks about nothing.
        fun Desk.unfixed(text: String) = also { Files.writeString(it.module.resolve("layer/base-fixes.tsv"), "layer-base-fixes\t2\npath\tsha256\tfixes\netc/again.rc\t${digest(text)}\tneutral_fix\n") }
        refuse(BASE_FIXES, "system/etc/again.rc", released().unfixed("again\n")) {}
        stage(released().unfixed("repaired\n"))
        stage(desk().unfixed("again\n"))
        // The version code in the finished package itself: every image takes only the one of apps.tsv, and a release none below the one that went out. A row that waits for the owner opens nothing here.
        fun coded(desk: Desk, code: Int) = stage(desk, object : LayerTools by LayerDesk.Tools { override fun identity(apk: Path) = if (apk.fileName.toString() == "Miracast.apk") PackageIdentity("org.lumen.miracast", code, "1.0.12") else null })
        fun refusedCode(word: String, block: () -> Any) = runCatching(block).exceptionOrNull().let { check(it is PackInputsRefused && it.issue == PACKAGE_VERSION && word in it.where) { "$word: $it" }; this.refused++ }
        val higher = "Miracast\t*\torg.lumen.miracast\t113\t1.0.13\tneutral-1\timage\t112"
        coded(released(), 112)
        coded(desk().also { codes(it, higher) }, 112)
        refusedCode("113 went out with neutral-1") { coded(released(published = higher), 112) }
        refusedCode("apps.tsv has Miracast as org.lumen.miracast with the version code 112") { coded(desk(), 1) }
        // matrixStage works out the same tree, or refuses it with the same words. It brings a registry that it has read before.
        check(matrixAnswer(released()) == listOf(TITAN) to emptyList<String>())
        matrixAnswer(released("v1.0.2 $RELEASED 10-NEUTRAL")).let { (made, problems) -> check(made.isEmpty() && problems.single().startsWith("RELEASE\t$TITAN\t") && "has no entry for this stock and version" in problems.single()) { "$made $problems" } }
        "10-NEUTRAL"
    },
    // The finished packages in one directory. Each of them has to be the one of its line in apps.tsv. No digest of a package is kept anywhere else, so another one is another image and not a refusal, and the answer names it.
    "packages" to {
        val packages = apks(TITAN)
        fun moved(change: (Path) -> Unit) = desk().also { it.apps = copyOfBundle().also(change) }
        for (apk in packages) refuse<PackInputsRefused>(moved { Files.delete(it.resolve("${apk.recipe}.apk")) }) { it.issue == MISSING && it.where == "the package ${apk.recipe}.apk of ${apk.app}, which apps.tsv has" }
        val name = packages.single { it.app == "LumenHome" }.recipe + ".apk"
        refuse(MISSING, null, moved { Files.move(it.resolve(name), it.resolveSibling("elsewhere.apk")); Files.createSymbolicLink(it.resolve(name), it.resolveSibling("elsewhere.apk")) }) {}
        refuse(MISSING, null, moved { Files.delete(it.resolve(name)); Files.createDirectory(it.resolve(name)) }) {}
        val linked = fresh().resolve("linked").also { Files.createSymbolicLink(it, bundle) }
        for (path in listOf(linked, Path.of("packages"), bundle.resolve(name), fresh().resolve("none"))) refuse(DIRECTORY, null) { it.apps = path }
        fun refusedPackages(issue: PackInputsIssue, word: String, change: (Path) -> Unit) = refuse<PackInputsRefused>(moved(change)) { it.issue == issue && word in it.where }
        refusedPackages(VALUE, "$name is not the package of apps.tsv. ./gradlew apps makes both") { Files.write(it.resolve(name), Files.readAllBytes(it.resolve(name)) + 0) }
        refusedPackages(MISSING, "the packages of $TITAN are not complete: there is no package of LumenHome for eye000") { table(it) { all -> all.map { line -> if (line.startsWith("Home\t")) line.replace("eye000,", "") else line } } }
        refusedPackages(VALUE, "apps.tsv has packages for g9999, which this registry does not have") { table(it) { all -> all.map { line -> line.replace("eye000,", "eye000,g9999,") } } }
        refuse<IllegalArgumentException>(moved { Files.delete(it.resolve(AppBundle.INDEX)) }) { it.message == "missing or unsafe file" }
        // What this pair does not take may be missing, or anything.
        val others = Files.list(bundle).use { all -> all.map { "${it.fileName}" }.toList() } - packages.map { "${it.recipe}.apk" } - AppBundle.INDEX
        stage(moved { for (other in others) Files.delete(it.resolve(other)) })
        // One byte of the package is another one. It is still a package, and the image has it.
        val other = moved { repack(it, name.removeSuffix(".apk")) }
        val admitted = stage(other)
        val sum = digest(Files.readAllBytes(other.apps.resolve(name)))
        val rows = said(other)
        val place = "system/" + admitted.layout.entries.single { it.app == "LumenHome" }.path
        check(rows.single { it.take(2) == listOf("package", "LumenHome") }[3] == sum && listOf("review", "other", "1", "delta", "checking") in rows) { "$rows" }
        val change = Files.readAllLines(other.destination.resolve("differences.tsv")).drop(1).single().split('\t')
        check(change[0] == place && change[1] == "-" && change[2] == "f 0644 0 0 $SYSTEM ${Files.size(other.apps.resolve(name))} $sum") { "$change" }
        "packages=${packages.size} others=${others.size}"
    },
    "files" to {
        for (name in documents) {
            unread(MISSING, "$name of the base neutral") { Files.delete(it.document(name)) }
            unread(NOT_A_FILE, name) { Files.move(it.document(name), it.root.resolve("elsewhere")); Files.createSymbolicLink(it.document(name), it.root.resolve("elsewhere")) }
            unread(NOT_A_FILE, name) { Files.createLink(it.root.resolve("second"), it.document(name)) }
            unread(NOT_A_FILE, name) { Files.delete(it.document(name)); Files.createDirectory(it.document(name)) }
        }
        unread(UNKNOWN_FILE, "the records of the base neutral") { Files.writeString(it.document("notes.tsv"), "neutral\n") }
        val linked = fresh().resolve("records").also { Files.createSymbolicLink(it, sound.records) }
        for (path in listOf(linked, Path.of("records"), sound.document("origin.tsv"), sound.records.resolve("../records"), fresh().resolve("none"))) {
            val e = runCatching { PackBase.load(path, ground(sound)) }.exceptionOrNull()
            check(e is PackInputsRefused && e.issue == DIRECTORY) { "$path: $e" }
            refused++
        }
        "documents=${documents.size}"
    },
    "form" to {
        for (name in documents) {
            fun bytes(it: Desk, change: (ByteArray) -> ByteArray) { Files.write(it.document(name), change(Files.readAllBytes(it.document(name)))) }
            unread(TEXT, name) { bytes(it) { all -> all.dropLast(1).toByteArray() } }
            unread(TEXT, name) { bytes(it) { all -> String(all).replace("\n", "\r\n").toByteArray() } }
            unread(TEXT, name) { bytes(it) { all -> all + 0xff.toByte() + '\n'.code.toByte() } }
            unread(TEXT, "$name line ${sound.lines(name).size + 1}") { bytes(it) { all -> all + '\n'.code.toByte() } }
            unread(TEXT, "$name line 2") { it.edit(name) { all -> all.add(1, "a\u0000b") } }
            unread(UNKNOWN_COLUMN, name) { it.edit(name) { all -> for (i in all.indices) all[i] += if (i == 0) "\tnote" else "\tneutral" } }
            unread(HEADER, name) { it.edit(name) { all -> all[0] = all[0].split('\t').reversed().joinToString("\t") } }
            unread(HEADER, name) { it.edit(name) { all -> all[0] = all[0].substringBeforeLast('\t') } }
            unread(CELLS, "$name line 2") { it.edit(name) { all -> all[1] = all[1].substringBeforeLast('\t') } }
            unread(CELLS, "$name line 2") { it.edit(name) { all -> all[1] = all[1].substringBeforeLast('\t') + "\t" } }
            unread(LIMIT, "$name line 2") { it.edit(name) { all -> all[1] = all[1].substringBeforeLast('\t') + "\t" + "n".repeat(PackTable.MAX_CELL + 1) } }
            unread(DUPLICATE, "$name line 3") { it.edit(name) { all -> all.add(2, all[1]) } }
            if (name != "capabilities.tsv") unread(ROWS, name) { it.edit(name) { all -> while (all.size > 1) all.removeLast() } }
        }
        // Each one twice in another order, then the same key with other facts.
        for ((name, first) in mapOf("sources.tsv" to 1, "inventory.tsv" to 3, "origin.tsv" to 2, "capabilities.tsv" to 1)) {
            unread(ORDER, "$name line ${first + 2}") { it.edit(name) { all -> all.add(first, all.removeAt(first + 1)) } }
        }
        unread(DUPLICATE, "sources.tsv line 3") { it.edit("sources.tsv") { all -> all.add(2, "neutral/base\t${digest("other").take(40)}") } }
        unread(DUPLICATE, "capabilities.tsv line 3") { it.edit("capabilities.tsv") { all -> all.add(2, all[1].replace("0x400", "0x401")) } }
        unread(DUPLICATE, "origin.tsv line 5") { it.edit("origin.tsv") { all -> all.add(4, "inventory\t${digest("other")}\tneutral") } }
        unread(DUPLICATE, "inventory.tsv line 4") { it.edit("inventory.tsv") { all -> all.add(3, all[2].replace("0777", "0755")) } }
        unread(LIMIT, "inventory.tsv") { it.edit("inventory.tsv") { all ->
            for (i in 0..PackBase.MAX_NODES) all += "zz$i\td\t0755\t0\t0\t$NEUTRAL\t0x0\t-\t-\t-"
        } }
        unread(LIMIT, "sources.tsv") { Files.write(it.document("sources.tsv"), ByteArray(PackTable.MAX_BYTES + 1) { 'n'.code.toByte() }) }
        // Within the bytes, but as a list of lines or cells no document of this kind fits into the memory of this JVM.
        fun many(name: String, first: String, cell: String, last: String = "") = { it: Desk -> Files.write(it.document(name), (first + cell.repeat(1 shl 23) + last).toByteArray()); Unit }
        for (name in listOf("sources.tsv")) {
            val header = sound.lines(name).first() + "\n"
            unread(LIMIT, name, many(name, header, "a\n"))
            unread(CELLS, "$name line 2", many(name, header, "a\t", "a\n"))
            unread(UNKNOWN_COLUMN, name, many(name, "", "a\t", "a\n"))
        }
        "refused"
    },
    "values" to {
        val conf = "system/$CONF"
        fun bad(name: String, key: String?, column: String, vararg values: String) {
            for (value in values) {
                val line = if (key == null) 2 else sound.lines(name).indexOfFirst { it.startsWith("$key\t") } + 1
                unread(VALUE, "$name line $line $column") { it.cell(name, key, column, value) }
            }
        }
        bad("sources.tsv", "neutral/base", "revision", "-", "main", digest("n").take(39))
        bad("inventory.tsv", conf, "type", "-", "x", "F", "file")
        // With a size and a digest it can be nothing but a file.
        for ((type, column) in listOf("d" to "size", "l" to "target")) {
            unread(VALUE, "inventory.tsv line ${sound.lines("inventory.tsv").indexOfFirst { it.startsWith("$conf\t") } + 1} $column") { it.cell("inventory.tsv", conf, "type", type) }
        }
        bad("inventory.tsv", conf, "mode", "-", "644", "00644", "0648", "rw-r--r--")
        for (column in listOf("uid", "gid")) bad("inventory.tsv", conf, column, "-", "-1", "007", "+1", "2147483648", "99999999999999999999", "root")
        bad("inventory.tsv", conf, "label", "-", "system_file", "u:object_r:s0", "u:object_r:a b:s0")
        bad("inventory.tsv", conf, "capability", "-", "0", "none", "0x", "0X0", "0x00", "0xG", "0x10000000000000000")
        bad("inventory.tsv", conf, "size", "-", "-1", "05", "9999999999999999999")
        bad("inventory.tsv", conf, "sha256", "-", digest("n").uppercase())
        bad("inventory.tsv", conf, "target", "neutral")
        bad("inventory.tsv", "system/etc", "size", "0")
        bad("inventory.tsv", "system/etc", "sha256", digest(""))
        bad("inventory.tsv", "system/etc", "target", "neutral")
        bad("inventory.tsv", "system/bin/neutral-link", "target", "-", " ")
        bad("inventory.tsv", "system/bin/neutral-link", "size", "12")
        // What the documents of the archive cannot carry: a space, another character and one more than the longest target.
        bad("inventory.tsv", "system/bin/neutral-link", "target", "a b  c", "ziel-\u00e4\u4e16", "n".repeat(4096))
        stage(desk { it["system/etc/longest"] = link("n".repeat(4095)) to null })
        unread(VALUE, "inventory.tsv line 2 type") { it.edit("inventory.tsv") { all -> all[1] = ".\tf\t0644\t0\t0\t$NEUTRAL\t0x0\t0\t${digest("")}\t-" } }
        bad("inventory.tsv", ".", "path", "system", "-", "/", "..")
        bad("inventory.tsv", conf, "path", ".", "/system/etc/a", "system/etc/", "system//etc/a", "system/etc/../a", "system/etc/./a", "system/etc/a b", "system/etc/a#b", "system/etc/a\\b",
            "system/etc/ä", "system/etc/" + "n".repeat(PackBase.MAX_PATH))
        bad("origin.tsv", "BUILD_STAGE", "name", "build_stage", "SIGNED")
        unread(ORIGIN, "origin.tsv") { it.cell("origin.tsv", "BUILD_STAGE", "name", "SELF_BUILD") }
        bad("origin.tsv", "BUILD_STAGE", "sha256", digest("n"))
        bad("origin.tsv", "BUILD_STAGE", "proves", "neutral")
        bad("origin.tsv", "inventory", "sha256", "-")
        bad("origin.tsv", "inventory", "proves", "-")
        // No bit at all, one that Linux does not have, and another spelling.
        bad("capabilities.tsv", conf, "permitted", "-", "0x0", "0x20000000000", "c0", "0xC0")
        bad("capabilities.tsv", conf, "source", "-", " ")
        bad("capabilities.tsv", conf, "path", ".", "/$conf", "system/../$conf")
        // A node below nothing, below a file and below a link that leads to a directory.
        unread(PARENT, "inventory.tsv line") { it.edit("inventory.tsv") { all -> all.removeAll { row -> row.startsWith("system/etc\t") } } }
        for (parent in listOf(conf, "system/bin/neutral-link")) unread(PARENT, "inventory.tsv line") {
            it.edit("inventory.tsv") { all -> all.add(all.indexOfFirst { row -> row.startsWith("$parent\t") } + 1, "$parent/a\td\t0755\t0\t0\t$NEUTRAL\t0x0\t-\t-\t-") }
        }
        // The origin has to name what it is about, and a build stage needs the list of the build. Another document does not stand in for it.
        for (name in listOf("inventory", "sources")) unread(ROWS, "origin.tsv") { it.edit("origin.tsv") { all -> all.removeAll { row -> row.startsWith("$name\t") } } }
        unread(ROWS, "origin.tsv") { it.edit("origin.tsv") { all -> all.removeAll { row -> row.startsWith("build-list\t") } } }
        PackBase.load(sound.records, ground(sound)).let { check(it.evidence.map { row -> row.name } == listOf("build-list", "inventory", "neutral-log", "sources")) }
        "refused"
    },
    // The origin has to be about these very documents, and an inventory that was only read from its image is none.
    "documents" to {
        refuse<ReceiptBindRefused>(change = { it.cell("origin.tsv", "BUILD_STAGE", "name", "READ_FROM_IMAGE") }, ok = receipt(InputReceiptPart.INVENTORY to NOT_INDEPENDENT))
        // Another source set or inventory than the one that the origin was written for. The refusal has the digest that it would have to name.
        for (change in listOf<(Desk) -> Unit>({ it.cell("sources.tsv", "neutral/base", "revision", digest("foreign").take(40)) }, { it.edit("sources.tsv") { all -> all.removeLast() } }))
            refuse<PackInputsRefused>(change = change) { it.issue == EVIDENCE_DOCUMENT && "another sources.tsv" in it.where }
        val other = desk().also { it.cell("inventory.tsv", "system/$CONF", "mode", "0600") }
        refuse<PackInputsRefused>(other) { it.issue == EVIDENCE_DOCUMENT && it.where.endsWith("another inventory.tsv, the digest of this one is ${digest(Files.readAllBytes(other.document("inventory.tsv")))}") }
        // The tables name the image of the base, and the pair has to be one of theirs.
        for ((pair, word) in listOf("g0082-v6.15.58" to "layer/models.tsv has no g0082", "eye000" to "no model with a stock")) desk().let { desk ->
            check((runCatching { PackSources(desk.module, desk.order, pair, LayerDesk.Tools) }.exceptionOrNull() as? PackInputsRefused)?.run { issue == PackInputsIssue.PAIR && word in where } == true) { word }
            refused++
        }
        "refused"
    },
    // What a person has looked at. A checking build says path by path what is otherwise and goes on.
    "reviews" to {
        fun differs(desk: Desk): Pair<List<String>, List<List<String>>> { stage(desk); return said(desk).single { it[0] == "review" } to Files.readAllLines(desk.destination.resolve("differences.tsv")).drop(1).map { it.split('\t') } }
        for (column in listOf("inventory", "delta", "policy", "capabilities", "other_changes")) differs(desk().also { it.review(column, digest("changed")) }).let { (row, paths) -> check(row == listOf("review", "other", "0", column, "checking") && paths.isEmpty()) { "$column $row $paths" } }
        differs(desk().also { it.edit(PackReviews.TABLE) { all -> all.removeLast() } }).let { (row, paths) -> check(row == listOf("review", "none", "0", "none", "none") && paths.isEmpty()) { "$row $paths" } }
        // Another content, another mode, one more file and one less, each with its node before and after.
        val scale = "system/etc/scale.rc"
        val before = "f 0644 0 0 $SYSTEM 6 ${digest("scale\n")}"
        fun changed(columns: String, wanted: List<List<String>>, desk: Desk) = differs(desk).let { (row, paths) -> check(row == listOf("review", "other", "${wanted.size}", columns, "checking") && paths == wanted) { "$row $paths" } }
        changed("delta", listOf(listOf(scale, before, "f 0644 0 0 $SYSTEM 7 ${digest("SCALED\n")}")), desk(after = { it["etc/scale.rc"] = LayerDesk.file("scaled\n") }, recipe = { files["scale.rc"] = "SCALED\n" }))
        changed("delta,policy", listOf(listOf(scale, before, "f 0600 0 0 $SYSTEM 7 ${digest("scaled\n")}")), desk(recipe = { replace(row("scale"), "0644", "0600") }))
        changed("delta,policy,other_changes", listOf(listOf("system/etc/later", "-", "f 0644 0 0 $SYSTEM 6 ${digest("again\n")}")), desk(recipe = { rows.add(20, "logger|file|-|etc/later|again.rc|0644|0|0|$SYSTEM") }))
        val fewer = desk(recipe = { files["remove.txt"] = "system/app/Old\n" })
        changed("delta,policy,other_changes", emptyList(), fewer)
        PackDifference(PackReviews.load(fewer.module).of(TITAN), sources(fewer).complete().first.draft, sources(fewer).complete().first.edits).let { check(it.gone == 1 && !it.same && "1 reviewed ones are gone" in it.text) { it.text } }
        // The table: one row for each pair, sorted, and no other form.
        val table = desk()
        fun bad(issue: PackInputsIssue, change: (MutableList<String>) -> Unit) = desk().let { it.edit(PackReviews.TABLE, change); refuse<PackInputsRefused>(it) { e -> e.issue == issue && PackReviews.TABLE in e.where } }
        for (column in 0..8) for (value in listOf("-", " ", "A".repeat(64))) if (value != "-" || column !in listOf(6, 8)) bad(VALUE) { all -> all[1] = all[1].split('\t').toMutableList().also { it[column] = value }.joinToString("\t") }
        bad(VALUE) { all -> all[1] = all[1].dropLast(1) }
        val another = table.lines(PackReviews.TABLE)[1].replaceFirst("eye000", "g0082")
        bad(ORDER) { all -> all.add(1, another) }
        bad(DUPLICATE) { all -> all += all[1].dropLast(6) }
        bad(HEADER) { all -> all[0] = all[0].substringBeforeLast('\t') }
        refuse(MISSING, null) { Files.delete(it.document(PackReviews.TABLE)) }
        // A draft puts its rows into the table and leaves the others as they are.
        val text = PackReviews.text(table.module, mapOf("g0082-v6.15.58" to checkNotNull(PackReviews.load(table.module).of(TITAN))))
        check(text == table.lines(PackReviews.TABLE).let { (header, row) -> "$header\n$row\n${another.replaceFirst("v1.0.1", "v6.15.58")}\n" }) { text }
        // That somebody has tried the image is written by hand. It holds as long as the image is the same one, and no draft says it.
        val tried = desk().also { it.review("state", "tried") }
        val draft = sources(tried).complete().first.draft
        check(differs(tried).first == listOf("review", "same", "0", "none", "tried") && !draft.tried && PackReviews.text(tried.module, mapOf(TITAN to draft)) == Files.readString(tried.document(PackReviews.TABLE)))
        check(PackReviews.text(tried.module, mapOf(TITAN to draft.copy(delta = digest("another")))).lines()[1].split('\t')[2] == "checking")
        "refused"
    },
    "image" to {
        fun proof(reason: BaseProofReason): (ReceiptBindRefused) -> Boolean =
            { it.refusal.issues == setOf(InputReceiptIssue(InputReceiptPart.IMAGE, BASE_PROOF)) && it.refusal.proof?.reason == reason }
        refuse<ReceiptBindRefused>(change = { Files.writeString(it.image, Files.readString(it.image).replace("NEUTRAL", "neutral")) }, ok = proof(BaseProofReason.FULL_SHA256_MISMATCH))
        refuse<ReceiptBindRefused>(change = { Files.delete(it.image) }, ok = proof(BaseProofReason.PATH_NOT_FOUND))
        refuse<ReceiptBindRefused>(change = {
            Files.move(it.image, it.root.resolve("elsewhere"))
            Files.createSymbolicLink(it.image, it.root.resolve("elsewhere"))
        }, ok = proof(BaseProofReason.NOT_REGULAR_FILE))
        "refused"
    },
    // Records that agree with each other, but not with what the image says about itself.
    "census" to {
        val other = desk { it["system/etc/other"] = file("other\n") to "other\n" }
        fun census(it: Desk): Path = it.baseTree.resolve("census.tsv")
        refuse(CENSUS_IMAGE, null) { Files.copy(census(other), census(it), java.nio.file.StandardCopyOption.REPLACE_EXISTING) }
        refuse(CENSUS, null) { Files.delete(census(it)) }
        refuse(CENSUS, null) { Files.writeString(census(it), Files.readString(census(it)).replace("READ_FROM_IMAGE", "BUILD_STAGE")) }
        fun swap(path: String, vararg pairs: Pair<String, String>) {
            for ((from, to) in pairs) refuse(CENSUS_NODE, path) {
                val rows = Files.readAllLines(census(it))
                val index = rows.indexOfFirst { row -> row.startsWith("node\t$path\t") }
                check(rows[index].split(from).size == 2) { "$from in ${rows[index]}" }
                Files.write(census(it), rows.toMutableList().also { all -> all[index] = all[index].replace(from, to) })
            }
        }
        swap("system/$CONF", "\t0640\t" to "\t0644\t", "\t1000\t" to "\t0\t", "\t1001\t" to "\t0\t", "neutral_file" to "system_file", "\tnone\t" to "\t0x400:0100000200040000000000000000000000000000\t",
            digest("kept\n") to digest("KEPT\n"))
        swap("system/bin/neutral-link", "->neutral-tool" to "->neutral-t00l")
        refuse(CENSUS_NODE, "system/etc/empty") {
            val rows = Files.readAllLines(census(it)).filterNot { row -> row.startsWith("node\tsystem/etc/empty\t") }
            Files.write(census(it), rows.dropLast(1) + "end\t${rows.size - 5}")
        }
        refuse(CENSUS_NODE, "system/etc/more") {
            val rows = Files.readAllLines(census(it)).toMutableList()
            val index = rows.indexOfFirst { row -> row.startsWith("node\tsystem/$CONF\t") }
            rows.add(index, rows[index].replace("neutral.conf", "more"))
            Files.write(census(it), rows.dropLast(1) + "end\t${rows.size - 5}")
        }
        "refused"
    },
    // The list of the build against the inventory. All of it comes before the base tree is looked at, so there is none here.
    "build-list" to {
        val conf = "system/$CONF"
        val tool = "system/$TOOL"
        val bound = "system/bin/neutral-link"
        val alone = "init.neutral.rc"
        // One file lies beside the system directory. No list of that directory names it.
        fun rooted() = desk { it[alone] = file("rooted\n") to "rooted\n" }
        val desk = rooted()
        check(desk.lines("origin.tsv")[3].startsWith("file/$alone\t${digest("rooted\n")}\t"))
        stage(desk)
        val (listed, links) = desk.base.filterKeys { it.startsWith("system/") }.values.map { it.first.payload }.let { all -> all.count { it is Payload.Regular } to all.count { it is Payload.Symlink } }
        val rows = Files.readAllLines(desk.destination.resolve("stage.tsv"))
        check(listOf("build-list\t${digest(Files.readAllBytes(desk.buildList))}", "listed-files\t$listed", "listed-links\t$links", "files-with-own-evidence\t1").all { it in rows }) { "$rows" }

        fun differs(issue: PackInputsIssue, path: String?, change: (Desk) -> Unit) = refuse(issue, path, rooted()) { Files.delete(it.baseTree.resolve("census.tsv")); change(it) }
        fun Desk.row(name: String) = Regex(" {2}\\{\n.*\n {4}\"Name\": \"${Regex.escape("/$name")}\",\n.*\n {2}}").find(Files.readString(buildList))!!.value
        fun Desk.drop(name: String) = list { it.replace(",\n" + row(name), "").replace(row(name) + ",\n", "") }
        fun Desk.add(name: String, sum: String, size: Any) = list { it.removeSuffix("\n]") + ",\n" + listRow(name, sum, size) + "\n]" }
        // Another list than the one that the records name. It is not looked into, whatever is wrong with it.
        differs(LIST_DIGEST, null) { Files.writeString(it.buildList, Files.readString(it.buildList) + "\n") }
        differs(LIST_DIGEST, null) { Files.writeString(it.buildList, "") }
        differs(LIST_DIGEST, null) { it.cell("origin.tsv", "build-list", "sha256", digest("another list")) }
        differs(MISSING, null) { Files.delete(it.buildList) }
        differs(NOT_A_FILE, null) { Files.move(it.buildList, it.root.resolve("elsewhere")); Files.createSymbolicLink(it.buildList, it.root.resolve("elsewhere")) }
        differs(NOT_A_FILE, null) { Files.delete(it.buildList); Files.createDirectory(it.buildList) }

        // The inventory and its digests agree with each other and with the image, but not with what the build installed.
        differs(LIST_FILE_DIFFERENT, conf) { it.list { all -> all.replace(digest("kept\n"), digest("KEPT\n")) } }
        for (size in listOf(4, 6)) differs(LIST_FILE_DIFFERENT, conf) { it.drop(conf); it.add("/$conf", digest("kept\n"), size) }
        differs(LIST_LINK_DIFFERENT, bound) { it.list { all -> all.replace(digest("neutral-tool"), digest("neutral-t00l")) } }
        // The digest of the file that a link leads to is not the one of its text.
        differs(LIST_LINK_DIFFERENT, bound) { it.list { all -> all.replace(digest("neutral-tool"), digest("tool\n")) } }
        differs(LIST_NODE_KIND, "system/etc/empty") { it.add("/system/etc/empty", digest(""), 0) }
        for (name in listOf("/system/etc/none", "/etc/neutral.conf", "/vendor/system/$CONF", "/$conf/below")) differs(LIST_NODE_MISSING, name) { it.add(name, digest("kept\n"), 5) }
        differs(LIST_FILE_MISSING, conf) { it.drop(conf) }
        differs(LIST_FILE_MISSING, tool) { it.drop(tool) }

        // A file with evidence of its own: only for one that the list does not have, and with its own digest.
        fun evidence(it: Desk, change: (MutableList<String>) -> Unit) = it.edit("origin.tsv") { all -> val rows = all.drop(2).toMutableList().also(change).sorted(); while (all.size > 2) all.removeLast(); all.addAll(rows) }
        differs(LIST_FILE_MISSING, alone) { evidence(it) { all -> all.removeAll { row -> row.startsWith("file/") } } }
        differs(EVIDENCE_FILE_DIFFERENT, alone) { it.cell("origin.tsv", "file/$alone", "sha256", digest("ROOTED\n")) }
        differs(EVIDENCE_FILE_LISTED, conf) { evidence(it) { all -> all += "file/$conf\t${digest("kept\n")}\tneutral" } }
        for (name in listOf("none.rc", "", "/$alone", "system/etc", bound, "etc")) differs(EVIDENCE_FILE_MISSING, name) { evidence(it) { all -> all += "file/$name\t${digest("rooted\n")}\tneutral" } }
        // It can stand in for a row of the list, and the answer counts it apart. A link needs neither.
        rooted().let {
            it.drop(conf)
            it.drop(bound)
            evidence(it) { all -> all += "file/$conf\t${digest("kept\n")}\tneutral" }
            stage(it)
            val other = Files.readAllLines(it.destination.resolve("stage.tsv"))
            check(listOf("listed-files\t${listed - 1}", "listed-links\t${links - 1}", "files-with-own-evidence\t2").all { row -> row in other }) { "$other" }
        }
        // The later words of the build stage do not help an inventory that says of itself where it was read.
        refuse<ReceiptBindRefused>(change = { it.cell("origin.tsv", "BUILD_STAGE", "name", "READ_FROM_IMAGE"); Files.delete(it.buildList) }, ok = receipt(InputReceiptPart.INVENTORY to NOT_INDEPENDENT))
        "files and links"
    },
    // The published image of a base has zeros in the place of a file that may not be published. The records and the list of the build know its content, and no image may have it.
    "blanked" to {
        val old = "system/app/Old/Old.apk" // the recipe takes it away
        val desk = desk(blanked = setOf(old))
        val whole = desk()
        val admitted = stage(desk)
        stage(whole)
        check(tree(desk.destination.resolve("tree")) == tree(whole.destination.resolve("tree")))
        check(desk.lines(PackReviews.TABLE) == whole.lines(PackReviews.TABLE)) { "another review only because of the published image" }
        PackHandoff.check(admitted.layout, admitted.checked.tree, admitted.evidence, archive(desk.destination)).requireExact()
        val rows = said(desk)
        check(listOf("image", digest(Files.readAllBytes(desk.image))) in rows && listOf("record", "blanked.tsv", digest(Files.readAllBytes(desk.document("blanked.tsv")))) in rows && listOf("review", "same", "0", "none", "checking") in rows) { "$rows" }
        val nodes = PackBase.load(desk.records, LayerGround(BASE, digest("recorded"), SOURCE, BASE, digest("published"))).run { recorded.single { it.path == old }.node to nodes.single { it.path == old }.node }
        check(nodes.first == whole.base.getValue(old).first && nodes.second.payload == Payload.Regular(11, digest("\u0000".repeat(11))) && nodes.second.attributes == nodes.first.attributes)
        // One that the recipe leaves, and one that is replaced by a layer.
        refuse(BLANKED, "system/etc/no-more", desk(blanked = setOf("system/etc/no-more")) { it["system/etc/no-more"] = LayerDesk.file("more\n") }) {}
        stage(desk(blanked = setOf("system/etc/scale.rc")))
        // The table and bases.tsv have to agree on whether there is another image.
        refuse(BLANKED, null, desk(blanked = setOf(old))) { Files.delete(it.document("blanked.tsv")) }
        refuse(BLANKED, null) { Files.writeString(it.document("blanked.tsv"), "path\treason\n$old\tneutral\n") }
        for (path in listOf("system/etc/none", "system/etc", "system/etc/loop")) refuse(BLANKED, path, desk(blanked = setOf(old))) { it.edit("blanked.tsv") { all -> all[1] = "$path\tneutral" } }
        // The list of the build is about the content, and the census and the tree are about the zeros.
        refuse(LIST_FILE_DIFFERENT, old, desk(blanked = setOf(old))) { it.list { all -> all.replace(listRow("/$old", digest("NOT AN APK\n"), 11), listRow("/$old", digest("\u0000".repeat(11)), 11)) } }
        refuse(CENSUS_NODE, old, desk(blanked = setOf(old))) { it.edit("blanked.tsv") { all -> all[1] = "system/etc/old.conf\tneutral" } }
        refuse(TREE_CONTENT, old, desk(blanked = setOf(old))) { Files.writeString(it.tree.resolve(old), "NOT AN APK\n") }
        "zeros=11"
    },
    // An image whose build list is lost. A decision accepts it with a restored list, and every answer says so.
    "restored" to {
        val desk = restored(capability = mapOf("system/$TOOL" to NET))
        val admitted = stage(desk)
        check(admitted.apps.input.origin == RESTORED_STAGE)
        val grounds = desk.lines("grounds.tsv").drop(1).groupingBy { it.substringAfter('\t') }.eachCount()
        val (files, links) = desk.base.filterKeys { it.startsWith("system/") }.values.map { it.first.payload }.let { all -> all.count { it is Payload.Regular } to all.count { it is Payload.Symlink } }
        val list = digest(Files.readAllBytes(desk.buildList))
        val rows = Files.readAllLines(desk.destination.resolve("stage.tsv"))
        check(rows.filter { it.startsWith("origin") || it.startsWith("restored") || "listed" in it || "own-evidence" in it || it.startsWith("as-recorded") } == listOf("origin\tRESTORED_STAGE", "restored-list\t$list",
            "listed-files\t$files", "listed-links\t$links", "files-with-own-evidence\t0", "as-recorded\tthe list was made again after the build and is no record of it, " +
                "modes, owners, labels, capabilities and the other links were not compared with a document of the build", "restored-by-decision\t10-NEUTRAL", "restored-names-of-the-run\t${files + links}",
            "restored-ground\tdirectory\t${grounds["directory"]}", "restored-ground\trun\t${grounds["run"]}", "restored-ground\trun-unread\t1", "restored-ground\trewritten\t2", "restored-ground\tmade-again\t1", "restored-ground\tpacker\t1",
            "restored-without\tinstalled-files.json\twritten over by a neutral text", "restored-without\torders.txt\tlost as well")) { "$rows" }
        check(rows.none { "build-list" in it || "BUILD_STAGE" in it } && listOf("grounds.tsv", "run-names.txt").all { "record\t$it\t${digest(Files.readAllBytes(desk.document(it)))}" in rows }) { "$rows" }
        // The tree is the one that the same base gives with a build stage. Only what is said about it differs.
        val built = desk(capability = mapOf("system/$TOOL" to NET))
        stage(built)
        check(tree(desk.destination.resolve("tree")) == tree(built.destination.resolve("tree")) && tree(desk.destination.resolve("documents")) == tree(built.destination.resolve("documents")))
        val plan = desk.out.resolve("plan.txt")
        audit("plan", desk, plan)
        audit("plan", built, built.out.resolve("plan.txt"))
        check(Files.readString(plan) == Files.readString(built.out.resolve("plan.txt")) + "baseOrigin=RESTORED_STAGE\n") { Files.readString(plan) }
        audit("verify", desk, desk.destination, archive(desk.destination), desk.out.resolve("report.tsv"))
        val image = laid(admitted, desk.destination.resolve("tree"), setOf("system/$TOOL"))
        audit("image", desk, desk.destination, image.write(fresh().resolve("image.erofs")), image.sha256(), desk.out.resolve("nodes.tsv"), desk.out.resolve("header.tsv"))
        check(Files.readAllLines(desk.out.resolve("header.tsv")).last() == "origin\tRESTORED_STAGE")
        // Only the table of the module can accept one. The real one is about another image.
        val accepted = RestoredBases.load(module).names
        check(accepted.keys == setOf("g0155") && accepted.getValue("g0155").decision == "BASE-G0155") { "$accepted" }
        refuse(RESTORED_BASE, null, restored()) { Files.copy(module.resolve("restored-bases.tsv"), it.module.resolve("restored-bases.tsv"), REPLACE_EXISTING) }
        for ((column, value) in listOf(0 to null, 1 to digest("another image"), 2 to "another-source", 3 to "11-NEUTRAL")) refuse(RESTORED_BASE, null, restored { if (value == null) it.clear() else it[column] = value }) {}
        refuse(RESTORED_LIST, null, restored { it[4] = digest("another list") }) {}
        for (column in 6..11) for (step in listOf(-1, 1)) refuse(GROUND_COUNT, null, restored { it[column] = "${it[column].toInt() + step}" }) {}
        // A second lost document that the decision does not know, and one that the records do not say.
        for (lost in listOf("installed-files.json", "installed-files.json,orders.txt,another.txt", "installed-files.json,another.txt")) refuse(RESTORED_LOST, null, restored { it[5] = lost }) {}
        fun differs(issue: PackInputsIssue, path: String?, change: (Desk) -> Unit) = refuse(issue, path, restored()) { Files.delete(it.baseTree.resolve("census.tsv")); change(it) }
        differs(RESTORED_BASE, null) { it.cell("origin.tsv", "RESTORED_STAGE", "proves", "10-ANOTHER") }
        for (decision in listOf("-", "neutral text", "10-neutral")) differs(VALUE, null) { it.cell("origin.tsv", "RESTORED_STAGE", "proves", decision) }
        differs(VALUE, null) { it.cell("origin.tsv", "RESTORED_STAGE", "sha256", digest("n")) }
        refuse<ReceiptBindRefused>(restored(), {
            it.cell("origin.tsv", "RESTORED_STAGE", "proves", "-")
            it.cell("origin.tsv", "RESTORED_STAGE", "name", "READ_FROM_IMAGE")
            it.proofs { all -> all.removeAll { row -> row.startsWith("missing/") } }
            for (name in listOf("grounds.tsv", "run-names.txt")) Files.delete(it.document(name))
        }, receipt(InputReceiptPart.INVENTORY to NOT_INDEPENDENT))

        // The words of a build stage and of a restored one never stand side by side, and neither origin takes the list of the other.
        fun Desk.built() { edit("origin.tsv") { all -> all[1] = "BUILD_STAGE\t-\t-" }; proofs { all -> all.removeAll { it.startsWith("missing/") } }; for (name in listOf("grounds.tsv", "run-names.txt")) Files.delete(document(name)) }
        fun Desk.called(from: String, to: String) = proofs { all -> all.replaceAll { if (it.startsWith("$from\t")) to + it.removePrefix(from) else it } }
        differs(ROWS, null) { it.built() }
        differs(RESTORED_LIST, null) { it.built(); it.proofs { all -> all += "build-list\t$list\tneutral" } }
        differs(RESTORED_BASE, null) { it.built(); it.called("restored-list", "build-list") }
        differs(ROWS, null) { it.called("restored-list", "build-list") }
        differs(RESTORED_LIST, null) { it.proofs { all -> all += "build-list\t${digest("another list")}\tneutral" } }
        // The restored list of one image as the build list of another one.
        refuse(RESTORED_LIST, null, restored { it[1] = digest("another image") }) { it.built(); it.called("restored-list", "build-list") }
        for (name in listOf("grounds.tsv", "run-names.txt")) {
            refuse(UNKNOWN_FILE, name) { Files.writeString(it.document(name), "neutral\n") }
            differs(MISSING, null) { Files.delete(it.document(name)) }
            differs(EVIDENCE_DOCUMENT, null) { it.cell("origin.tsv", name, "sha256", digest("another text")) }
        }
        // Every proof has to be there, and what is lost has no digest.
        for (name in listOf("grounds.tsv", "run-names.txt", "restored-list", "second-packing", "second-packing-compared", "again/orders.txt", "again/neutral.conf", "missing/installed-files.json"))
            differs(ROWS, null) { it.proofs { all -> check(all.removeAll { row -> row.startsWith("$name\t") }) } }
        differs(ROWS, null) { it.called("missing/installed-files.json", "missing/another.json") }
        differs(ROWS, null) { it.called("again/orders.txt", "again/another.txt") }
        differs(RESTORED_LOST, null) { it.proofs { all -> check(all.removeAll { row -> row.startsWith("missing/orders.txt\t") }) } }
        differs(VALUE, null) { it.cell("origin.tsv", "missing/installed-files.json", "sha256", list) }
        differs(VALUE, null) { it.cell("origin.tsv", "second-packing", "sha256", "-") }
        differs(RESTORED_PACKING, null) { it.cell("origin.tsv", "second-packing", "sha256", ground(it).image) }

        // One node without a ground, one more than there are, and a ground that this kind of node cannot have.
        val conf = "system/$CONF"
        for (path in listOf(conf, "system/etc/empty", "system/etc/loop", "lost+found", "init")) differs(GROUND_MISSING, path) { it.named("grounds.tsv") { all -> check(all.removeAll { row -> row.startsWith("$path\t") }) } }
        differs(GROUND_EXTRA, "system/etc/none") { it.named("grounds.tsv") { all -> all.add(all.indexOfFirst { row -> row.startsWith("system/etc/no-text\t") } + 1, "system/etc/none\trun") } }
        fun ground(it: Desk, path: String, word: String) = it.named("grounds.tsv") { all -> all[all.indexOfFirst { row -> row.startsWith("$path\t") }] = "$path\t$word" }
        for ((path, word) in listOf(conf to "directory", conf to "packer", "system/etc" to "run", "system/etc" to "packer", "lost+found" to "directory", "init" to "made-again", "init" to "run-unread")) differs(GROUND_KIND, path) { ground(it, path, word) }
        for (word in listOf("-", "RUN", "read-from-image", "unknown")) differs(VALUE, null) { ground(it, conf, word) }
        // Grounds that fit their nodes, only not as many of each as the decision accepts.
        differs(GROUND_COUNT, null) { ground(it, conf, "run") }
        // As many of each as before, but two of them on each other's node.
        differs(RESTORED_PROOFS, null) { ground(it, conf, "rewritten"); ground(it, "system/$TOOL", "made-again") }
        differs(RESTORED_PROOFS, null) { ground(it, "system/bin/neutral-link", "run"); ground(it, "system/etc/loop", "rewritten") }
        // Nobody can look into the other proofs here, so each of them has to be the one of the decision, in digest and in words.
        for (name in listOf("second-packing", "second-packing-compared", "again/neutral.conf", "again/orders.txt")) for ((column, value) in listOf("sha256" to digest("nobody knows this file"), "proves" to "another text"))
            differs(RESTORED_PROOFS, null) { it.cell("origin.tsv", name, column, value) }
        for (name in listOf("restored-list", "grounds.tsv", "missing/orders.txt")) differs(RESTORED_PROOFS, null) { it.cell("origin.tsv", name, "proves", "another text") }
        differs(RESTORED_PROOFS, null) { it.proofs { all -> all += "run/neutral.txt\t${digest("neutral")}\tone more" } }
        refuse(RESTORED_PROOFS, null, restored { it[12] = digest("other proofs") }) {}
        // The names of the run against the inventory and against the list.
        differs(RUN_NAME, conf) { it.named("run-names.txt") { all -> check(all.remove(CONF)) } }
        for (name in listOf("etc/none", "etc/empty")) differs(RUN_NAME, "system/$name") { it.named("run-names.txt") { all -> all += name } }
        differs(DUPLICATE, CONF) { it.named("run-names.txt") { all -> all += CONF } }
        for (name in listOf("/$CONF", "../etc", "etc/a b")) differs(VALUE, null) { it.named("run-names.txt") { all -> all += name } }
        fun listed(issue: PackInputsIssue, path: String?, change: (String) -> String) {
            val made = restored()
            val before = made.proofsSum()
            val text = change(Files.readString(made.buildList))
            Files.writeString(made.buildList, text)
            made.cell("origin.tsv", "restored-list", "sha256", digest(text))
            Files.writeString(made.module.resolve("restored-bases.tsv"), Files.readString(made.module.resolve("restored-bases.tsv")).also { check(list in it && before in it) }.replace(list, digest(text)).replace(before, made.proofsSum()))
            refuse(issue, path, made) {}
        }
        listed(LIST_FILE_DIFFERENT, conf) { it.replace(digest("kept\n"), digest("KEPT\n")) }
        // A link that this list does not have is no longer only recorded, because the run itself wrote its name.
        listed(LIST_NAME_MISSING, "system/bin/neutral-link") { it.replace(listRow("/system/bin/neutral-link", digest("neutral-tool"), 12) + ",\n", "") }
        differs(LIST_DIGEST, null) { Files.writeString(it.buildList, Files.readString(it.buildList) + "\n") }
        "10-NEUTRAL"
    },
    // The table itself: one row for each image, and no other form.
    "restored-table" to {
        val sound = Files.readAllLines(module.resolve("restored-bases.tsv"))
        fun read(rows: List<String>) = fresh().let { Files.write(it.resolve("restored-bases.tsv"), rows); RestoredBases.load(it) }
        check(read(sound).names.size == 1 && read(sound.take(1)).names.isEmpty())
        // Every cell of the accepted row, a second time. Who changes what a decision accepts has to say so here as well.
        val reviewed = mapOf("g0155" to "eee3a66245c85e722b53f246f436f958ebfdcb43c6a01f028a6afca7ce8c9d61")
        check(sound.drop(1).associate { it.substringBefore('\t') to digest(it) } == reviewed) { "restored-bases.tsv has other rows than the reviewed ones" }
        fun bad(issue: PackInputsIssue, rows: List<String>) {
            val e = runCatching { read(rows) }.exceptionOrNull()
            check(e is PackInputsRefused && e.issue == issue) { "expected $issue, got ${e ?: "a table"}" }
            refused++
        }
        val cells = sound[1].split('\t')
        fun row(vararg change: Pair<Int, String>) = cells.toMutableList().also { for ((at, value) in change) it[at] = value }.joinToString("\t")
        val (image, list) = digest("image") to digest("list")
        read(sound + row(0 to "neutral", 1 to image, 4 to list))
        bad(DUPLICATE, sound + row(1 to image, 4 to list))
        bad(DUPLICATE, sound + row(0 to "neutral", 4 to list))
        bad(DUPLICATE, sound + row(0 to "neutral", 1 to image))
        bad(ORDER, sound + row(0 to "a", 1 to image, 4 to list))
        for (change in listOf(0 to "G0155", 0 to "-", 1 to "-", 1 to image.take(12), 2 to "-", 3 to "-", 3 to "BASE", 4 to "-", 5 to "-", 5 to "a,,b", 6 to "-", 7 to "-1", 8 to "many", 12 to "-", 12 to image.take(12))) bad(VALUE, listOf(sound[0], row(change)))
        bad(HEADER, listOf(sound[0].substringBeforeLast('\t')))
        val none = runCatching { RestoredBases.load(fresh()) }.exceptionOrNull()
        check(none is PackInputsRefused && none.issue == MISSING) { "$none" }
        "rows=${sound.size - 1}"
    },
    // The text of the list alone. Every change is a valid list for somebody else, or none at all.
    "build-list-form" to {
        val file = fresh().resolve("list")
        val sum = digest("neutral")
        fun read(text: String) = Files.writeString(file, text).let { PackBuildList.read(it, digest(text)) }
        val one = listRow("/system/a", sum, 7)
        val text = "[\n$one,\n${listRow("/system/b+c,d@e[1]", digest(""), 0)}\n]"
        for (whole in listOf(text, text + "\n")) read(whole).let { list ->
            check(list.sha256 == digest(whole) && list.rows.map { listOf(it.name, it.size, it.sha256, it.line) } ==
                listOf(listOf("/system/a", 7L, sum, 4), listOf("/system/b+c,d@e[1]", 0L, digest(""), 9))) { "${list.rows.map { it.name to it.line }}" }
        }
        fun bad(issue: PackInputsIssue, where: String, whole: String) {
            check(whole != text) { "no change" }
            val e = runCatching { read(whole) }.exceptionOrNull()
            check(e is PackInputsRefused && e.issue == issue && (e.where == "build list$where" || e.where.startsWith("build list$where "))) { "expected $issue $where, got ${e ?: "a list"}" }
            refused++
        }
        fun change(issue: PackInputsIssue, where: String, vararg pairs: Pair<String, String>) {
            for ((from, to) in pairs) bad(issue, where, text.replaceFirst(from, to).also { check(from in text) })
        }
        for (other in listOf("[]", "null", "{\n}", " $text", "\uFEFF$text", text.replace("\n", ""), text.replace("\n", "\r\n"))) bad(LIST_FORM, " line 1", other)
        bad(LIST_FORM, " line 2", text.replace("\n  {", "\n{").replace("\n  }", "\n}"))
        bad(LIST_FORM, " line 2", text.replace("  ", "\t"))
        bad(LIST_FORM, " line 2", "[\n]")
        change(LIST_FORM, " line 7", "\n  },\n  {" to "\n  }\n  {", "\n  },\n  {" to "\n  },\n  {},\n  {", "\n  },\n  {" to "\n  },\n\n  {")
        bad(LIST_FORM, " line 12", text.removeSuffix("\n]") + ",\n]")
        // Another field, another order, one field more or less, twice the same one, and other spaces.
        change(LIST_FIELD, " line 3", "SHA256" to "SHA1", "SHA256" to "Sha256", "\"SHA256\": " to "\"SHA256\":", "    \"SHA256" to "  \"SHA256", "    \"SHA256\": \"$sum\",\n" to "",
            "\"$sum\"," to "\"$sum\"", "    \"SHA256\": \"$sum\",\n    \"Name\": \"/system/a\",\n" to "    \"Name\": \"/system/a\",\n    \"SHA256\": \"$sum\",\n")
        change(LIST_FIELD, " line 4", "\"Name\"" to "\"Path\"", "    \"Name\"" to "    \"SHA256\": \"$sum\",\n    \"Name\"", "    \"Name\": \"/system/a\",\n" to "")
        change(LIST_FIELD, " line 5", "\"Size\": 7" to "\"Mode\": 7", "\"Size\": 7" to "\"Size\": 7,\n    \"Mode\": 0", "    \"Size\": 7\n" to "")
        change(VALUE, " line 3 SHA256", sum to sum.uppercase(), sum to sum.drop(1), sum to "", "\"$sum\"" to sum, sum to "$sum ")
        change(VALUE, " line 4 Name", *listOf("system/a", "/", "", "/system//a", "/system/a/", "/system/./a", "/system/../a", "/system/a b", "/system/a\\u0026b", "/system/a\"b", "/system/a\t", "/system/\u00e4", "/system/a#b")
            .map { "/system/a" to it }.toTypedArray(), "\"/system/a\"" to "/system/a", "\"/system/a\"" to "\"/system/a\" ")
        change(VALUE, " line 5 Size", *listOf("-1", "07", "7.0", "7e1", "\"7\"", " 7", "7 ", "", "null", "9223372036854775808", "99999999999999999999").map { "\"Size\": 7" to "\"Size\": $it" }.toTypedArray())
        bad(DUPLICATE, " line 9", "[\n$one,\n${listRow("/system/a", digest(""), 0)}\n]")
        // The end: nothing after the last row, a list that was cut off, and something behind the bracket.
        for (cut in listOf("", "\n")) bad(LIST_END, " ends", text.removeSuffix("\n]") + cut)
        for (cut in listOf("", "[", "[\n", "[\n  {", text.substringBefore("    \"Size\""), "[\n$one,", "[\n$one,\n")) bad(LIST_END, " ends", cut)
        for (more in listOf("\n\n", " ", "\n]", "\n$text")) bad(if (more == " ") LIST_FORM else LIST_END, if (more == " ") " line 12" else " goes on", text + more)
        // The limits. The longest name that an inventory can have is still read.
        val longest = "/system/" + "n".repeat(PackBase.MAX_PATH)
        check(read("[\n${listRow(longest, sum, Long.MAX_VALUE)}\n]").rows.single().run { name == longest && size == Long.MAX_VALUE })
        bad(LIMIT, " line 4", "[\n${listRow(longest + "n", sum, 7)}\n]")
        bad(LIMIT, " line 1", "[" + " ".repeat(1 shl 20))
        fun many(count: Int) = (0 until count).joinToString(",\n", "[\n", "\n]") { listRow("/$it", sum, 7) }
        check(read(many(PackBuildList.MAX_ROWS)).rows.size == PackBuildList.MAX_ROWS)
        bad(LIMIT, " has more than ${PackBuildList.MAX_ROWS} rows", many(PackBuildList.MAX_ROWS + 1))
        bad(LIMIT, " has more than ${PackBuildList.MAX_BYTES} bytes", text + "\n".repeat(PackBuildList.MAX_BYTES + 1 - text.length))
        "refused"
    },
    "tree" to {
        val conf = "system/$CONF"
        refuse(TREE_MISSING, conf) { Files.delete(it.tree.resolve(conf)) }
        refuse(TREE_MISSING, "system/etc/empty") { Files.delete(it.tree.resolve("system/etc/empty")) }
        refuse(TREE_CONTENT, conf) { Files.writeString(it.tree.resolve(conf), "KEPT\n") }
        refuse(TREE_CONTENT, conf) { Files.writeString(it.tree.resolve(conf), "kept") }
        refuse(TREE_EXTRA, "system/etc/late.conf") { Files.writeString(it.tree.resolve("system/etc/late.conf"), "late\n") }
        refuse(TREE_EXTRA, "system/app/LumenHome") { Files.createDirectory(it.tree.resolve("system/app/LumenHome")) }
        refuse(TREE_KIND, conf) { Files.delete(it.tree.resolve(conf)); Files.createDirectory(it.tree.resolve(conf)) }
        // The same bytes behind a link, and a directory that is one.
        refuse(TREE_KIND, conf) { Files.move(it.tree.resolve(conf), it.root.resolve("elsewhere")); Files.createSymbolicLink(it.tree.resolve(conf), it.root.resolve("elsewhere")) }
        refuse(TREE_KIND, "system/bin") { Files.move(it.tree.resolve("system/bin"), it.root.resolve("elsewhere")); Files.createSymbolicLink(it.tree.resolve("system/bin"), it.root.resolve("elsewhere")) }
        refuse(TREE_HARD_LINK, conf) { Files.createLink(it.root.resolve("second"), it.tree.resolve(conf)) }
        refuse(TREE_TARGET, "system/bin/neutral-link") {
            Files.delete(it.tree.resolve("system/bin/neutral-link"))
            Files.createSymbolicLink(it.tree.resolve("system/bin/neutral-link"), Path.of("../bin/neutral-tool"))
        }
        refuse(TREE_MISSING, null) { Files.move(it.tree, it.root.resolve("elsewhere")); Files.createSymbolicLink(it.tree, it.root.resolve("elsewhere")) }
        "refused"
    },
    // A new directory has the mode, owner and label of every package directory, and it has to be like those that the base already has beside it.
    "beside" to {
        val layout = layout(TITAN)
        val beside = listOf("system/app/Neutral", "system/app/Old")
        val first = layout.entries.map { it.path }.filter { it.startsWith("app/") }.minOf { "system/" + it.substringBeforeLast('/') }
        for (other in listOf(attributes("0777", label = SYSTEM), attributes("0700", label = SYSTEM), attributes("0755", label = "u:object_r:neutral_data:s0"), attributes("0755"), attributes("0755", 1000, label = SYSTEM), attributes("0755", 0, 2000, SYSTEM)))
            refuse(RULE_DIFFERENT, first, desk { for (path in beside) it[path] = Node(Payload.Directory, other) to null }) {}
        // Two kinds of directories stand there. It has to be like one of them, and not like parts of two.
        fun counted(desk: Desk) = stage(desk).let { said(desk).filter { row -> row[0].startsWith("rules-") }.map { it[1].toInt() } }
        val (same, mixed, none) = counted(desk())
        val apps = layout.entries.count { it.path.startsWith("app/") }
        val weak = desk { it[beside[0]] = folder("0751", 0, 2000) to null }
        check(counted(weak) == listOf(same - apps, mixed + apps, none)) { "${counted(weak)} $same $mixed $none" }
        // Such a rule has only a weak ground, so the answer says which directories it is about and what they get.
        check(said(weak).filter { it[0] == "rule-like-one-kind-beside" }.map { it.drop(1) }.containsAll(layout.entries.filter { it.path.startsWith("app/") }.map { listOf("system/" + it.path.substringBeforeLast('/'), "0755", "0", "0", SYSTEM) }))
        refuse(RULE_DIFFERENT, first, desk { it[beside[0]] = folder("0751", label = SYSTEM) to null; it[beside[1]] = folder("0755", 0, 2000, SYSTEM) to null }) {}
        // One that is shared by many packages is held to those beside it as well.
        val overlay = "system/product/overlay"
        for (path in listOf("etc", "priv-app", "usr")) check("system/product/$path" in desk().base)
        refuse(RULE_DIFFERENT, overlay, desk { for (path in listOf("app", "etc", "priv-app", "usr")) it["system/product/$path"] = folder("0711", label = SYSTEM) to null }) {}
        // The directory that a package has for itself is the same in every image, whether the packages bring it or the base has it.
        val eye = "system/app/LumenEyeGuard"
        refuse(LAYER_RULE, eye, desk { it[eye] = folder("0711", label = SYSTEM) to null }) {}
        // A file or a link beside it is no directory to be compared with.
        val alone = desk(recipe = { files["remove.txt"] = "system/etc/old.conf\n" }, after = { all -> all.keys.removeAll { it.startsWith("app/Old") } }) { base -> base.keys.removeAll { it.startsWith("system/app/") }; base["system/app/neutral"] = file("n\n", "0600") to "n\n"; base["system/app/link"] = link("..") to null }
        check(counted(alone) == listOf(same - apps, mixed, none + apps))
        "apps=$apps"
    },
    // The base already has the directory and the file of one app, as with the keyboard of the system. The file is replaced.
    "replaced" to {
        fun MutableMap<String, Pair<Node, String?>>.keyboard(last: Pair<Node, String?>) {
            for (path in listOf("product/app", KEYBOARD)) put("system/$path", folder(label = SYSTEM) to null)
            put("system/$KEYBOARD/LeanbackIME.apk", last)
        }
        val old = file("NOT AN APK EITHER\n", label = SYSTEM) to "NOT AN APK EITHER\n"
        val desk = desk { it.keyboard(old) }
        val admitted = stage(desk)
        PackHandoff.check(admitted.layout, admitted.checked.tree, admitted.evidence, archive(desk.destination)).requireExact()
        val pin = apks(TITAN).single { it.app == "LumenKeyboard" }.pin
        check(digest(Files.readAllBytes(desk.destination.resolve("tree/system/$KEYBOARD/LeanbackIME.apk"))) == pin)
        // Replaced or not, it is a part of the recorded base.
        refuse(TREE_CONTENT, "system/$KEYBOARD/LeanbackIME.apk", desk { it.keyboard(old) }) { Files.writeString(it.tree.resolve("system/$KEYBOARD/LeanbackIME.apk"), "not an apk either\n") }
        refuse(APP_PLACE, "system/$KEYBOARD/LeanbackIME.apk", desk { it.keyboard(link("/vendor/none.apk") to null) }) {}
        // The very file that the app would bring. There is nothing to approve in it, and it is not left out silently either.
        val apk = apks(TITAN).single { it.app == "LumenKeyboard" }.file
        fun same(mode: String) = desk { it.keyboard(Node(Payload.Regular(Files.size(apk), pin), attributes(mode, label = SYSTEM)) to "") }
            .also { Files.write(it.tree.resolve("system/$KEYBOARD/LeanbackIME.apk"), Files.readAllBytes(apk)) }
        refuse(APP_UNCHANGED, "system/$KEYBOARD/LeanbackIME.apk", same("0644")) {}
        // The same content with another mode is a change.
        val moded = same("0600")
        stage(moded).let { PackHandoff.check(it.layout, it.checked.tree, it.evidence, archive(moded.destination)).requireExact() }
        refuse(NOT_A_DIRECTORY, "system/app", desk { base -> base.keys.removeAll { it.startsWith("system/app") }; base["system/app"] = link("etc") to null }) {}
        "one app"
    },
    // An image of the system partition has its system directory below the root, and the apps lie in there.
    "system-root" to {
        refuse(SYSTEM_ROOT, null) { it.named("inventory.tsv") { all -> all.removeAll { row -> row.startsWith("system") } } }
        "never concluded"
    },
    // A pair whose apps have no declared owner and label is not completed from the records.
    "undeclared" to {
        for (pair in listOf("hb000-v1.0.1", "ext4000-v1.0.1")) {
            val desk = desk(pair)
            val sources = sources(desk)
            fun inputs(table: String) = PackInputs(sources.planner, AppLabels.parse(sources.planner.registry, table), sources.layout, sources.records, sources.packages.contents())
            val table = Files.readString(module.resolve("app-labels.tsv"))
            check(inputs(table).apps.values.all { it.attributes == ImageAttributes("0644", 0, 0, SYSTEM) } && inputs(table).apps.size == sources.layout.entries.size)
            // A neutral open row in the place of the declared one.
            val row = pair.replace('-', '\t') + '\t'
            val e = runCatching { inputs(table.replace("$row$SYSTEM\n", "$row-\n").also { check(it != table) }) }.exceptionOrNull()
            check(e is IllegalArgumentException && e.message == "application row without owner or open label") { "$pair ${e ?: "accepted"}" }
            refused++
            // The ext4 pair is staged in paxExt4Test.
            if (pair != "ext4000-v1.0.1") check(stage(desk).checked.labels.verdict == AppLabelVerdict.MATCHES_DECLARATION)
        }
        "refused"
    },
    // The mask is read, the row is reviewed, and the digest of the review says that it was exactly these rows. None of them stands in for another.
    "capability" to {
        val tool = "system/$TOOL"
        val conf = "system/$CONF"
        val both = mapOf(tool to NET, conf to IDS)
        val desk = desk(capability = both)
        check(PackBase.load(desk.records, ground(desk)).nodes.filter { it.capability != 0uL }.map { it.path to it.capability } == listOf(tool to 0x400uL, conf to 0xc0uL))
        val admitted = stage(desk)
        val lines = Files.readAllLines(desk.destination.resolve("documents/fs_config")).filter { !it.endsWith(" capabilities=0x0") }
        check(lines == listOf("system/$tool 0 2000 0755 capabilities=0x400", "system/$conf 1000 1001 0640 capabilities=0xc0")) { "$lines" }
        PackHandoff.check(admitted.layout, admitted.checked.tree, admitted.evidence, archive(desk.destination)).requireExact()

        // In the loader, by the line of the document that is wrong.
        val line = sound.lines("inventory.tsv").indexOfFirst { it.startsWith("$conf\t") } + 1
        fun rows(it: Desk, change: (MutableList<String>) -> Unit) = it.edit("capabilities.tsv", change)
        fun mask(it: Desk, path: String, value: String) = it.named("inventory.tsv") { all -> val at = all.indexOfFirst { row -> row.startsWith("$path\t") }; all[at] = all[at].split('\t').toMutableList().also { cells -> cells[6] = value }.joinToString("\t") }
        unread(CAPABILITY_ROW_MISSING, "inventory.tsv line $line") { rows(it) { all -> all.removeLast() } }
        unread(CAPABILITY_ROW_MISSING, "inventory.tsv line") { rows(it) { all -> while (all.size > 1) all.removeLast() } }
        unread(CAPABILITY_ROW_MISSING, "inventory.tsv line") { mask(it, "system/bin", "0x1") }
        unread(CAPABILITY_NODE_MISSING, "capabilities.tsv line 4") { rows(it) { all -> all += "system/etc/none.conf\t0xc0\tneutral:2" } }
        unread(CAPABILITY_NODE_KIND, "capabilities.tsv line 3") { rows(it) { all -> all.add(2, "system/etc/empty\t0xc0\tneutral:2") }; mask(it, "system/etc/empty", "0xc0") }
        unread(CAPABILITY_NODE_KIND, "capabilities.tsv line 2") { rows(it) { all -> all.add(1, "system/bin/neutral-link\t0xc0\tneutral:2") } }
        for (other in listOf("0xc1", "0x80", "0xc000000000")) unread(CAPABILITY_DIFFERENT, "capabilities.tsv line 3") { it.cell("capabilities.tsv", conf, "permitted", other) }
        for (other in listOf("0xc1", "0x0")) unread(CAPABILITY_DIFFERENT, "capabilities.tsv line 3") { mask(it, conf, other) }
        // An app comes without a capability, and nobody decided that the one of the file before it may go.
        val keyboard = "system/$KEYBOARD/LeanbackIME.apk"
        refuse(CAPABILITY_REPLACED, keyboard, desk(capability = mapOf(keyboard to IDS)) { base ->
            for (path in listOf("product/app", KEYBOARD)) base["system/$path"] = folder(label = SYSTEM) to null
            base[keyboard] = file("NOT AN APK EITHER\n", label = SYSTEM) to "NOT AN APK EITHER\n"
        }) {}
        // Rows and masks that agree with each other in something that the image does not have.
        refuse(CENSUS_NODE, conf, desk(capability = both)) { it.cell("capabilities.tsv", conf, "permitted", "0xc1"); mask(it, conf, "0xc1") }
        refuse(CENSUS_NODE, tool, desk(stated = mapOf(tool to "0x400"))) {}
        refuse(CENSUS_NODE, tool, desk(capability = mapOf(tool to NET), stated = emptyMap())) {}
        refuse(CENSUS_NODE, tool, desk(capability = mapOf(tool to NET), stated = mapOf(tool to "0x401"))) {}
        // Bytes that say more than a mask: no effective bit, an inheritable set in its low and in its high word.
        for (other in listOf("0000000200040000000000000000000000000000", "0100000200040000000400000000000000000000", "0100000200040000000000000000000001000000")) {
            check(HexFormat.of().parseHex(other).size == 20)
            refuse(CENSUS_NODE, tool, desk(capability = mapOf(tool to other))) {}
        }
        "rows=2"
    },
    // A build ends at the first refusal. Whoever looks at many pairs hears every one that does not rest on another, and what nobody asked because of it.
    "all-at-once" to {
        val wrong = desk().also { Files.delete(it.baseTree.resolve("census.tsv")); Files.writeString(it.buildList, "[]"); }
        val (failures, skipped) = mutableListOf<Exception>() to mutableListOf<String>()
        val asked = sources(wrong).ask(first = true, refused = failures::add, skipped = skipped::add) { }
        check(asked == null && skipped.isEmpty() && failures.map { (it as? PackInputsRefused)?.issue } == listOf(LIST_DIGEST, CENSUS)) { "$failures $skipped" }
        failures.clear()
        val layer = desk().also { it.tree.resolve("system/build.prop").let { file -> Files.writeString(file, "S=1\n") }; it.edit(PackReviews.TABLE) { all -> all.removeLast() } }
        check(sources(layer).ask(first = true, refused = failures::add, skipped = skipped::add) { } == null && failures.single() is LayerRefused && skipped == listOf("its review and the attributes of its new directories")) { "$failures $skipped" }
        "refusals=3"
    },
    // The later processes of the chain. Each one reads the records again and audits the delivery as it is then.
    "again" to {
        val desk = desk(capability = mapOf("system/$TOOL" to NET))
        stage(desk)
        val archives = archive(desk.destination)
        val plan = desk.out.resolve("plan.txt")
        audit("plan", desk, plan)
        val layout = AppLayout.resolve(Planner.load(sources), "eye000", "v1.0.1").identity
        check(Files.readString(plan) == "schema=packwire-plan-v1\npairId=$TITAN\nlayoutId=$layout\nbaseArtifactSha256=${digest(Files.readAllBytes(desk.image))}\n" +
            "partition=system\ncapabilitiesSha256=${desk.reviewed[6]}\n") { Files.readString(plan) }
        val none = desk()
        audit("plan", none, none.out.resolve("plan.txt"))
        check(Files.readAllLines(none.out.resolve("plan.txt")).size == 5) { "a plan without capabilities names some" }

        val report = desk.out.resolve("report.tsv")
        fun verify(it: Desk = desk, from: Path = archives) = audit("verify", it, desk.destination, from, report)
        verify()
        val sum = digest(Files.readAllBytes(archives.resolve("image.tar")))
        check(Regex("PACKREAD EXACT pair=$TITAN partition=system image=$sum read=$sum nodes=[0-9]+ inodes=NOT_TESTED -\n").matches(Files.readString(report))) { Files.readString(report) }
        Files.delete(report)
        val names = desk.out.toFile().list()!!.toSet()
        fun refused(ok: (Throwable) -> Boolean, block: () -> Unit) {
            val e = runCatching(block).exceptionOrNull()
            check(e != null && ok(e)) { "got ${e ?: "an answer"}" }
            check(Files.notExists(report) || !Files.readString(report).startsWith("PACKREAD EXACT")) { "an answer beside $e" }
            Files.deleteIfExists(report)
            check(desk.out.toFile().list()!!.toSet() == names) { "a refused audit left something behind" }
            refused++
        }
        fun <T> changed(path: Path, use: () -> T): T {
            val before = Files.readAllBytes(path)
            Files.write(path, before.clone().also { it[0] = (it[0].toInt() xor 1).toByte() })
            return try { use() } finally { Files.write(path, before) }
        }
        // The delivered tree changes after its stage: in a file of the base, in an app and by one more file.
        val tree = desk.destination.resolve("tree")
        refused({ it is PrepackTreeAudit.Mismatch && it.issue == PrepackTreeAudit.Issue.DIGEST }) { changed(tree.resolve("system/$CONF")) { verify() } }
        refused({ it is IllegalStateException || it is IllegalArgumentException }) { changed(tree.resolve("system/$KEYBOARD/LeanbackIME.apk")) { verify() } }
        refused({ it is PrepackTreeAudit.Mismatch && it.issue == PrepackTreeAudit.Issue.EXTRA }) {
            val late = Files.writeString(tree.resolve("system/etc/late.conf"), "late\n")
            try { verify() } finally { Files.delete(late) }
        }
        // The complete archive of another delivery of the same pair, whose receipt agrees with it.
        val other = desk(capability = mapOf("system/$TOOL" to IDS))
        stage(other)
        refused({ "PACKREAD DIFFERENT " in it.message.orEmpty() && it.message!!.endsWith(" CAPABILITY:1") }) { verify(from = archive(other.destination)) }
        // The records, the packages and the base are asked again and not remembered.
        refused({ "PACKREAD DIFFERENT " in it.message.orEmpty() && it.message!!.endsWith(" CAPABILITY:1") }) { verify(other) }
        val refusals = mapOf<(Desk) -> Unit, (Throwable) -> Boolean>(
            { it: Desk -> it.cell("origin.tsv", "BUILD_STAGE", "name", "READ_FROM_IMAGE") } to { it is ReceiptBindRefused },
            { it: Desk -> it.cell("inventory.tsv", "system/$CONF", "mode", "0600") } to { it is PackInputsRefused && it.issue == EVIDENCE_DOCUMENT },
            { it: Desk -> Files.delete(it.image) } to { it is ReceiptBindRefused },
            { it: Desk -> Files.writeString(it.module.parent.resolve("old/scale.rc"), "SCALED\n"); Unit } to { it is PrepackTreeAudit.Mismatch },
            { it: Desk -> it.buildId = "202612220001" } to { it is PrepackTreeAudit.Mismatch },
            { it: Desk -> it.apps = copyOfBundle().also { all -> Files.delete(all.resolve("SYSTEM.apk")) }; Unit } to { it is PackInputsRefused && it.issue == MISSING })
        for ((change, ok) in refusals) refused(ok) { verify(desk(capability = mapOf("system/$TOOL" to NET)).also(change)) }
        refused({ it.message!!.startsWith("BLOCKED: one of the actions") }) { audit("verify", desk, report) }
        "plan and archive"
    },
    // The two joints around the archive. The documents belong to one audit of one pair and to the evidence about the same tree, and the
    // digest of an archive is the one that its writer reported, never one that was made of the bytes that lie there.
    "handover" to {
        val desk = desk()
        val admitted = stage(desk)
        val (checked, evidence) = admitted.checked.tree to admitted.evidence
        val again = fresh().resolve("documents")
        fun export(text: String, evidence: ImageMetadataWriter.VerifiedInventory = admitted.evidence, receipt: TreeBindReceipt = checked, layout: AppLayout = admitted.layout) {
            val e = runCatching { PackHandoff.export(layout, receipt, evidence, again) }.exceptionOrNull()
            check(e is IllegalArgumentException && e.message == text) { "expected $text, got ${e ?: "documents"}" }
            check(Files.notExists(again)) { "documents beside $e" }
            refused++
        }
        export("evidence of another census", evidence.copy(nodes = evidence.nodes.drop(1)))
        export("evidence of another census", evidence.copy(nodes = evidence.nodes.map { if (it.relativePath == "system/$CONF") it.copy(kind = ImageMetadataWriter.Kind.DIRECTORY) else it }))
        export("evidence of another tree", evidence.copy(binding = evidence.binding.copy(partition = "vendor")))
        export("an audit without its tree", receipt = checked.copy(checked = checked.checked.copy()))
        export("audit of another pair", layout = AppLayout.resolve(Planner.load(sources), "eye000", "v1.0.2"))

        val archives = archive(desk.destination)
        val report = desk.out.resolve("report.tsv")
        fun verify() = runCatching { audit("verify", desk, desk.destination, archives, report) }.exceptionOrNull()?.message
        check(verify() == null && Files.readString(report).startsWith("PACKREAD EXACT "))
        // An earlier archive in the place of this one. Its nodes are other ones too, but the receipt alone already does not name it.
        val before = desk(capability = mapOf("system/$TOOL" to NET))
        stage(before)
        Files.copy(archive(before.destination).resolve("image.tar"), archives.resolve("image.tar"), REPLACE_EXISTING)
        val stale = verify().orEmpty()
        check(stale.startsWith("PACKREAD REJECTED ") && stale.endsWith(" READBACK.IMAGE:1")) { stale }
        Files.delete(archives.resolve("receipt.tsv"))
        verify().let { check(it == "archive without a receipt") { "$it" } }
        refused += 2
        "documents and archive"
    },
    // An LZ4 image of the delivery, laid out here node by node. No packer is involved, so no file of it is compressed.
    "image-again" to {
        val desk = desk(capability = mapOf("system/$TOOL" to NET))
        val admitted = stage(desk)
        val tree = desk.destination.resolve("tree")
        fun lay(packed: Boolean = true, from: PackAdmitted = admitted, root: Path = tree, near: Boolean = true, change: (NeutralNode) -> NeutralNode = { it }) =
            laid(from, root, setOf("system/$TOOL"), packed, near, change)
        val report = desk.out.resolve("nodes.tsv")
        val header = desk.out.resolve("header.tsv")
        fun image(bytes: NeutralBytes, recorded: String = bytes.sha256(), it: Desk = desk) {
            val path = bytes.write(fresh().resolve("image.erofs"))
            audit("image", it, it.destination, path, recorded, report, header)
        }
        val sound = lay()
        image(sound)
        val sum = sound.sha256()
        val count = checkNotNull(admitted.checked.tree.checked.tree).entries.size
        check(Files.readString(report) == "PACKREAD EXACT pair=$TITAN partition=system image=$sum read=$sum nodes=$count inodes=NOT_TESTED -\n") { Files.readString(report) }
        val files = checkNotNull(admitted.checked.tree.checked.tree).entries.count { it.node.payload is Payload.Regular }
        check(Files.readString(header) == "image\t$sum\nuuid\t01020304-0506-0708-090a-0b0c0d0e0f10\nepoch\t946684800\nfiles\t$files\ncompressed\t0\ncapabilities\t1\n") { Files.readString(header) }
        fun refused(ok: (Throwable) -> Boolean, block: () -> Unit) {
            for (path in listOf(report, header)) Files.deleteIfExists(path)
            val e = runCatching(block).exceptionOrNull()
            check(e != null && ok(e)) { "got ${e ?: "an answer"}" }
            check(Files.notExists(header)) { "a header beside $e" }
            refused++
        }
        fun verdict(verdict: String, field: String): (Throwable) -> Boolean = { it.message.orEmpty().startsWith("PACKREAD $verdict ") && it.message!!.endsWith(" $field:1") }
        refused(verdict("REJECTED", "READBACK.IMAGE")) { image(sound, digest("another image")) }
        fun only(path: String, change: (NeutralNode) -> NeutralNode) = lay { if (it.path == path) change(it) else it }
        fun NeutralNode.with(data: NeutralBytes? = this.data, uid: Int = this.uid, capability: ByteArray? = this.capability) =
            NeutralNode(path, data, inline, shared, label, mode, uid, gid, link, capability)
        val conf = "/system/$CONF"
        refused(verdict("DIFFERENT", "UID")) { image(only(conf) { it.with(uid = 0) }) }
        refused(verdict("DIFFERENT", "SHA256")) { image(only(conf) { it.with(data = NeutralBytes("KEPT\n".toByteArray())) }) }
        refused(verdict("DIFFERENT", "CAPABILITY")) { image(only("/system/$TOOL") { it.with(capability = null) }) }
        refused(verdict("DIFFERENT", "CAPABILITY")) { image(only(conf) { it.with(capability = FileCapability.encode(0x400uL)) }) }
        // The neutral kind of image is not the one that was declared, whatever its nodes are.
        refused({ it is PaxReaderRefusal && it.reason == PaxReaderReason.SUPERBLOCK }) { image(lay(packed = false)) }
        // Every node is right, and Linux 5.15 would not find the target of this link.
        refused({ it is PaxReaderRefusal && it.message == "OUT_OF_BOUNDS: /system/etc/loop target is not in the block of its inode" }) { image(lay(near = false)) }
        // Every node is right, and a packer that compresses would have made this file shorter.
        val text = "long ".repeat(1000)
        val longer = desk(capability = mapOf("system/$TOOL" to NET)) { it["system/etc/long"] = file(text) to text }
        val long = stage(longer)
        refused({ it is PackInputsRefused && it.issue == IMAGE_NOT_COMPRESSED && it.where == "none of ${files + 1} files is compressed, and 1 are longer than a block" }) {
            image(lay(from = long, root = longer.destination.resolve("tree")), it = longer)
        }
        val packed = golden
        fun facts(name: String) = PackImageFacts(readPaxReaderImage(packed.raw(packed.golden(name)), PaxReaderProfile.LZ4_NOINLINE))
        // No command of this build writes this kind of image, so it is refused before a node is compared.
        refused({ it is PaxReaderRefusal && it.message == "SUPERBLOCK: unsupported clusters of more than one block" }) { image(NeutralBytes(packed.raw(packed.golden("large")))) }
        facts("tiny").requireProfile()
        check(facts("tiny").let { listOf(it.files, it.compressed, it.capabilities) } == listOf(3, 2, 1))
        refused({ it is PackInputsRefused && it.issue == IMAGE_TIMES && it.where == "2 nodes have a time of their own" }) { facts("tiny-own-time").requireProfile() }
        "nodes=$count"
    },
    // The rows of stage.tsv about the layer.
    "layer" to {
        val desk = desk()
        stage(desk)
        val rows = said(desk).filter { it[0].startsWith("layer") }.map { it.joinToString("\t") }
        val sum = sources(desk).layer.inputs.sha256
        check(rows == listOf("layer\tneutral\t$sum", "layer-version\t0.0.0-neutral\t202612220000", "layer-added-files\t6",
            "layer-removed-files\t4", "layer-edited-files\t5", "layer-added-directories\t2", "layer-removed-directories\t3", "layer-edited-directories\t0", "layer-unchanged-rows\t1",
            "layer-changes\t${desk.reviewed[7]}", "layer-key-rows\t1", "layer-stock-data-rows\t1", "layer-input-missing-rows\t1", "layer-in-part-rows\t0", "layer-open-rows\t1")) { "$rows" }
        // Another content of one file is another digest, and nothing in the module has to change for it.
        check(sources(desk { it["system/etc/more"] = LayerDesk.file("n\n") }).layer.inputs.sha256 != sum) // the plan names the base
        val other = desk.also { Files.writeString(it.module.parent.resolve("old/scale.rc"), "SCALED\n") }
        check(sources(other).layer.inputs.sha256 != sum)
        "changed=${desk.layered.size}"
    },
    // A layer that does not fit the base, the apps or what somebody reviewed. The copy has not begun when the first of them speak.
    "layer-refused" to {
        fun layer(issue: LayerIssue, path: String?, desk: Desk, change: (Desk) -> Unit = {}) = refuse<LayerRefused>(desk, change) { it.issue == issue && it.relativePath == path }
        layer(LayerIssue.ALREADY_THERE, "system/lib/absent.so", desk { it["system/lib/absent.so"] = LayerDesk.file("there\n") })
        layer(LayerIssue.NOT_A_FILE, "system/etc/scale.rc", desk { it["system/etc/scale.rc"] = LayerDesk.folder() })
        layer(LayerIssue.NODE_MISSING, "system/etc/stale", desk { base -> base.keys.removeAll { "etc/stale" in it } })
        layer(LayerIssue.CAPABILITY, "system/etc/old.conf", desk(capability = mapOf("system/etc/old.conf" to IDS)))
        layer(LayerIssue.PRIVILEGED, null, desk { it["system/etc/permissions/base.xml"] = LayerDesk.file("nothing\n") })
        // The file that is edited has to be the recorded one, and so does one that is only taken away.
        layer(LayerIssue.BASE_FILE, "system/build.prop", desk()) { Files.writeString(it.tree.resolve("system/build.prop"), "S=1\n") }
        for (path in listOf("system/etc/old.conf", "system/etc/scale.rc", "system/etc/stale/a")) refuse(TREE_CONTENT, path, desk()) { it.tree.resolve(path).let { file -> Files.writeString(file, Files.readString(file).uppercase()) } }
        refuse(TREE_TARGET, "system/app/Old/lib/link", desk()) { it.tree.resolve("system/app/Old/lib/link").let { link -> Files.delete(link); Files.createSymbolicLink(link, Path.of("../New.apk")) } }
        refuse(TREE_MISSING, null, desk()) { it.baseTree.resolve("tree").let { tree -> Files.move(tree, it.root.resolve("elsewhere")); Files.createSymbolicLink(tree, it.root.resolve("elsewhere")) } }
        // The base has to be accepted by its census before anything is worked out from it.
        refuse(CENSUS, null, desk { it["system/lib/absent.so"] = LayerDesk.file("there\n") }) { Files.delete(it.baseTree.resolve("census.tsv")) }
        // What the tables and the files have to say about each other comes before anything of the base is looked at.
        fun early(issue: LayerIssue, change: (Desk) -> Unit) = refuse<LayerRefused>(desk(), { change(it); Files.delete(it.baseTree.resolve("census.tsv")) }) { it.issue == issue }
        fun table(desk: Desk, name: String, from: String, to: String) = desk.module.resolve("layer/$name").let { check(from in Files.readString(it)); Files.writeString(it, Files.readString(it).replace(from, to)) }
        early(LayerIssue.INPUT_UNKNOWN) { Files.delete(it.module.parent.resolve("old/scale.rc")) }
        early(LayerIssue.REVIEWED) { table(it, "parts/more.tsv", "\t0644\t", "\t0600\t") }
        early(LayerIssue.REVIEWED) { table(it, "plans/eye000.tsv", "\tetc/stale\t", "\tetc/fresh\t") }
        early(LayerIssue.VALUE) { table(it, "left.tsv", "\topen\t", "\tdone\t") }
        early(LayerIssue.CONTRACT) { table(it, "questions.tsv", "times\n", "times\nabout-asked\tneutral\t*\t1\n") }
        refuse(DESTINATION, null) { it.destination = it.records.resolve("delivery") }
        "refused"
    },
    // The later processes work the layer out again. A delivery cannot vouch for itself, and neither can the inputs of the stage.
    "layer-again" to {
        val desk = desk()
        stage(desk)
        val archives = archive(desk.destination)
        val report = desk.out.resolve("report.tsv")
        val plan = desk.out.resolve("plan.txt")
        audit("plan", desk, plan)
        check(Files.readAllLines(plan).size == 5)
        fun verify(it: Desk = desk) = audit("verify", it, desk.destination, archives, report)
        verify()
        check(Files.readString(report).startsWith("PACKREAD EXACT pair=$TITAN "))
        val names = desk.out.toFile().list()!!.toSet() - "report.tsv"
        fun refused(ok: (Throwable) -> Boolean, block: () -> Unit) {
            Files.deleteIfExists(report)
            val e = runCatching(block).exceptionOrNull()
            check(e != null && ok(e)) { "got ${e ?: "an answer"}" }
            check(Files.notExists(report) && desk.out.toFile().list()!!.toSet() == names) { "left behind beside $e" }
            refused++
        }
        fun changed(path: Path, text: String, use: () -> Unit) { val before = Files.readAllBytes(path); Files.writeString(path, text); try { use() } finally { Files.write(path, before) } }
        val tree = desk.destination.resolve("tree/system")
        // Of the same length each time: an edited file, one of the layer, and the list that was made from the apps.
        for ((path, text) in listOf("etc/policy.cil" to "(base)\n(MORE)\n", "etc/scale.rc" to "SCALED\n", "product/usr/keylayout/Base.kl" to "key Power\n"))
            refused({ it is PrepackTreeAudit.Mismatch && it.issue == PrepackTreeAudit.Issue.DIGEST }) { changed(tree.resolve(path), text) { verify() } }
        refused({ it is PrepackTreeAudit.Mismatch && it.issue == PrepackTreeAudit.Issue.EXTRA }) { Files.writeString(tree.resolve("etc/old.conf"), "old\n"); try { verify() } finally { Files.delete(tree.resolve("etc/old.conf")) } }
        refused({ it is PrepackTreeAudit.Mismatch && it.issue == PrepackTreeAudit.Issue.MISSING }) {
            Files.move(tree.resolve("etc/neutral/conf.txt"), desk.root.resolve("elsewhere")); try { verify() } finally { Files.move(desk.root.resolve("elsewhere"), tree.resolve("etc/neutral/conf.txt")) }
        }
        refused({ it is LayerRefused && it.issue == LayerIssue.BASE_FILE }) { changed(desk.tree.resolve("system/build.prop"), "S=1\n") { verify() } }
        refused({ it is PrepackTreeAudit.Mismatch }) { changed(desk.module.parent.resolve("old/scale.rc"), "SCALED\n") { verify() } }
        refused({ it is PrepackTreeAudit.Mismatch }) { verify(desk(order = { buildId = "202612220001" })) }
        refused({ it is LayerRefused && it.issue == LayerIssue.INPUT_UNKNOWN }) { verify(desk().also { Files.delete(it.module.parent.resolve("old/scale.rc")) }) }
        "verify"
    },
    // The same for an image: the process that compares its nodes works the layer out from the base tree and the files of the checkout.
    "layer-image" to {
        val desk = desk()
        val admitted = stage(desk)
        val tree = desk.destination.resolve("tree")
        val (report, header) = listOf("nodes.tsv", "header.tsv").map(desk.out::resolve)
        val sound = laid(admitted, tree)
        fun image(bytes: NeutralBytes = sound, it: Desk = desk) =
            audit("image", it, desk.destination, bytes.write(fresh().resolve("image.erofs")), bytes.sha256(), report, header)
        image()
        val entries = checkNotNull(admitted.checked.tree.checked.tree).entries
        check(Files.readString(report) == "PACKREAD EXACT pair=$TITAN partition=system image=${sound.sha256()} read=${sound.sha256()} nodes=${entries.size} inodes=NOT_TESTED -\n") { Files.readString(report) }
        check(Files.readAllLines(header).let { it[0] == "image\t${sound.sha256()}" && it[3] == "files\t${entries.count { entry -> entry.node.payload is Payload.Regular }}" })
        fun refused(ok: (Throwable) -> Boolean, block: () -> Unit) {
            for (path in listOf(report, header)) Files.deleteIfExists(path)
            val e = runCatching(block).exceptionOrNull()
            check(e != null && ok(e)) { "got ${e ?: "an answer"}" }
            check(Files.notExists(header)) { "a header beside $e" }
            refused++
        }
        // A file that the layer wrote anew with its text from before, and one of its own with other text, of the same length both times.
        for ((path, text) in listOf("etc/policy.cil" to "(base)\n(MORE)\n", "etc/scale.rc" to "SCALED\n")) refused({ "PACKREAD DIFFERENT " in it.message.orEmpty() && it.message!!.endsWith(" SHA256:1") }) {
            image(laid(admitted, tree) { if (it.path == "/system/$path") NeutralNode(it.path, NeutralBytes(text.toByteArray()), it.inline, it.shared, it.label, it.mode, it.uid, it.gid, it.link, it.capability) else it })
        }
        refused({ "PACKREAD DIFFERENT " in it.message.orEmpty() || it is PrepackTreeAudit.Mismatch }) { image(it = desk(order = { buildId = "202612220001" })) }
        refused({ it is LayerRefused && it.issue == LayerIssue.BASE_FILE }) { image(it = desk().also { Files.writeString(it.tree.resolve("system/build.prop"), "S=1\n") }) }
        refused({ "PACKREAD DIFFERENT " in it.message.orEmpty() || it is PrepackTreeAudit.Mismatch }) { image(it = desk().also { Files.writeString(it.module.parent.resolve("old/scale.rc"), "SCALED\n") }) }
        "nodes=${entries.size}"
    },
    // A model whose application plan names neither owner nor label of a package, on a base whose file contexts are asked too.
    // The declaration of app-labels.tsv stands for both, and every later process takes it from there again.
    "layer-install" to {
        val pair = "hb000-v1.0.1"
        val name = "etc/selinux/neutral_contexts"
        val own = desk(pair).run { base + layered.mapNotNull { (path, entry) -> entry?.let { path to it } } } + mapOf(name to LayerDesk.file(""), name.substringBeforeLast('/') to LayerDesk.folder()).mapKeys { "system/${it.key}" }
        /** A rule for every node that is no package, so that the labels of the neutral base stay as different as they are, and one for the packages. */
        val rules = "/(.*)?\t$SYSTEM\n" + own.entries.joinToString("") { (path, entry) ->
            val mark = when (entry.first.payload) { Payload.Directory -> "-d"; is Payload.Symlink -> "-l"; is Payload.Regular -> "--" }
            "/${path.replace(Regex("[.+]")) { "\\${it.value}" }}\t$mark\t${entry.first.attributes.label}\n"
        }
        val sound = desk(pair, recipe = {
            facts += "labels" to "contexts"
            rows += "contexts|check|contexts|.|-|-|-|-|-|$name"
        }) { base -> base["system/etc/selinux"] = LayerDesk.folder(); base["system/$name"] = LayerDesk.file(rules) }
        val admitted = stage(sound)
        check(admitted.checked.labels.run { verdict == AppLabelVerdict.MATCHES_DECLARATION && rows.size == admitted.layout.entries.size && rows.all { it.actual == ImageAttributes("0644", 0, 0, SYSTEM) } })
        audit("verify", sound, sound.destination, archive(sound.destination), sound.out.resolve("report.tsv"))
        check(Files.readString(sound.out.resolve("report.tsv")).startsWith("PACKREAD EXACT pair=$pair "))
        "labels"
    },
    "destination" to {
        refuse(DESTINATION, null) { Files.writeString(Files.createDirectory(it.destination).resolve("kept"), "kept\n") }
        refuse(DESTINATION, null) { Files.createDirectory(it.destination) }
        // The first answer of all, not the one after everything was copied.
        refuse(DESTINATION, null) { Files.createDirectory(it.destination); Files.delete(it.image) }
        refuse(DESTINATION, null) { Files.createSymbolicLink(it.destination, it.root.resolve("none")) }
        refuse(DESTINATION, null) { it.destination = Path.of("delivery") }
        refuse(DESTINATION, null) { it.destination = it.out.resolve("none/delivery") }
        refuse(DESTINATION, null) { it.destination = it.out.resolve("../out/delivery") }
        for (input in listOf<(Desk) -> Path>({ it.records }, { it.baseTree })) refuse(DESTINATION, null) { it.destination = input(it).resolve("delivery") }
        // A copy of the packages, because a check that is missing would let something be written among them.
        refuse(DESTINATION, null) { it.apps = copyOfBundle(); it.destination = it.apps.resolve("delivery") }
        // A link as the parent, and a real parent behind a link.
        for (parent in listOf("linked", "linked/real")) refuse(DESTINATION, null) {
            Files.createDirectory(it.out.resolve("real"))
            Files.createSymbolicLink(it.root.resolve("linked"), it.out)
            it.destination = it.root.resolve("$parent/delivery")
        }
        // A second stage in the place of the first one.
        val desk = desk()
        stage(desk)
        refuse(DESTINATION, null, desk) {}
        "refused"
    },
    // The row that a person puts into reviews.tsv is the one that the lab has worked out for itself, whatever the table has so far.
    "draft" to {
        val desks = listOf(desk(), desk(capability = mapOf("system/$TOOL" to NET)), restored(), desk("g0082-v6.15.58"), desk(blanked = setOf("system/app/Old/Old.apk")))
        for (desk in desks) {
            val sound = desk.reviewed
            for (change in listOf<(Desk) -> Unit>({ }, { it.review("delta", digest("of another pair")) }, { it.edit(PackReviews.TABLE) { all -> all.removeLast() } })) {
                change(desk)
                val module = tree(desk.module)
                val draft = PackReviewDraft.of(sources(desk))
                check(draft.review.cells == sound.drop(2) && PackReviews.text(desk.module, mapOf(desk.pair to draft.review)).lines()[1].split('\t') == sound) { "${draft.review.cells}" }
                check(tree(desk.module) == module) { "a draft was written into the module" }
            }
        }
        // Behind the digest of the changes stand all paths, each with everything that a person has to judge: before as the inventory has it, after as the lab and the layout describe it.
        val desk = desk()
        val rows = PackReviewDraft.of(sources(desk)).delta.lines().drop(1).filter { it.isNotEmpty() }.associate { row -> row.split('\t').let { it[0] to it.drop(1) } }
        check(rows.keys.toList() == rows.keys.sorted() && rows.values.all { it.size == 2 && it[0] != it[1] })
        for ((path, nodes) in rows) check(nodes[0] == shown(desk.base[path]?.first)) { "$path $nodes" }
        for ((path, entry) in desk.reviewable) if (desk.base[path]?.first != entry?.first) check(rows.getValue(path)[1] == shown(entry?.first)) { "$path ${rows[path]}" }
        val pins = apks(TITAN).associateBy { it.app }
        for (entry in layout(TITAN).entries) check(rows.getValue("system/${entry.path}")[1].endsWith(" ${pins.getValue(entry.app).pin}"))
        check(rows.values.any { it[0] == "-" } && rows.values.any { it[1] == "-" } && rows.values.any { "-" !in it })
        "desks=${desks.size}"
    },
)

/** Arguments: teaching tables, the real restored-bases.tsv, the golden images, private scratch directory, "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 5)
    val names = if (args[4] == "all") cases.keys.toList() else args[4].split(',')
    require(names.distinct().size == names.size && names.all { it in cases }) { "BLOCKED: no matching packinputs cases" }
    check(Security.insertProviderAt(StandIns, 1) == 1)
    val scratch = Path.of(args[3]).toRealPath()
    val module = teachingModule(Path.of(args[0]), scratch)
    Files.copy(Path.of(args[1]), module.resolve("restored-bases.tsv"))
    val lab = InputsLab(module, scratch, Path.of(args[2]))
    // One failed case must not hide what the others found.
    val (failed, passed) = names.partition { name ->
        val result = runCatching { cases.getValue(name)(lab) }
        println("PACK INPUTS ${if (result.isSuccess) "PASS" else "FAIL"} $name ${result.getOrElse { e -> "$e at ${e.stackTrace.filter { "PackInputsTest" in it.className }.take(3).map { it.lineNumber }}" }}")
        result.isFailure
    }
    check(failed.isEmpty()) { "PACK INPUTS failed=$failed" }
    println("PACK INPUTS cases=${names.size} refused=${lab.refused} neutral records, no APK, base or image, NOT_GRANTED")
    GateReceipt.asked()?.write(cases.keys, passed)
}
