// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.deviceorigin

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.security.Security
import org.lumen.imageplan.taken
import org.lumen.imageplan.AppProjection
import org.lumen.imageplan.Bench
import org.lumen.imageplan.PrepackTreeAudit.Entry
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.StandIns
import org.lumen.imageplan.teachingModule
import org.lumen.imageplan.createPrivateDirectory
import org.lumen.imageplan.deviceorigin.DeviceOriginIssue.*
import org.lumen.imageplan.devicejoin.DeviceJoinDeclared
import org.lumen.imageplan.devicejoin.DeviceJoinIssue.*
import org.lumen.imageplan.devicejoin.DeviceJoinReport
import org.lumen.imageplan.devicejoin.verifyRead
import org.lumen.imageplan.deviceproof.DeviceProof
import org.lumen.imageplan.deviceproof.DeviceProofBuild
import org.lumen.imageplan.deviceproof.DeviceProofIssue.*
import org.lumen.imageplan.deviceproof.DeviceProofListing
import org.lumen.imageplan.deviceproof.DeviceProofMode
import org.lumen.imageplan.deviceproof.DeviceProofMode.INSTALLED
import org.lumen.imageplan.deviceproof.DeviceProofMode.LIVE
import org.lumen.imageplan.deviceproof.DeviceProofPacking
import org.lumen.imageplan.digest
import org.lumen.imageplan.packchain.PackAdmitted
import org.lumen.imageplan.packchain.PackChainSample
import org.lumen.imageplan.packchain.PackChainTables
import org.lumen.imageplan.packmanifest.PackManifestPacked
import org.lumen.imageplan.treebind.TreeBindReceipt
import org.lumen.tracks.gateproof.GateReceipt
import org.lumen.tracks.paxreader.BLOCK
import org.lumen.tracks.paxreader.PaxReaderType
import org.lumen.tracks.paxreader.SUPER
import org.lumen.tracks.paxreader.paxReaderChecksum
import org.lumen.tracks.paxreader.xxh32Short

// The real PackRoute admits neutral trees, whose apps are the neutral producers of ProducerBindTest, and this file writes a
// small image of each by hand. No APK, real base, packer, mount or device, and no candidate: the best answer is a refusal.
private const val CONF = "etc/neutral.conf"
private const val Z9X = "g0082-v6.15.58"
private const val Z9X_NEXT = "g0082-v6.15.62"
private const val RS30 = "g0171-v1.2.11"
private val pairs = listOf(Z9X, Z9X_NEXT, RS30)

/** An uncompressed EROFS image of [entries]: compact inodes with one label each, then the data of every node in blocks of its own. */
private fun write(entries: List<Entry>, stage: Path, uuid: String, epoch: Long): ByteArray {
    val nodes = entries.sortedBy { it.path } // the root first
    fun parent(path: String) = path.substringBeforeLast('/', "")
    val children = nodes.filter { it.path.isNotEmpty() }.groupBy { parent(it.path) }
    val types = nodes.associate { it.path to if (it.node.payload == Payload.Directory) PaxReaderType.DIRECTORY else PaxReaderType.FILE }
    val labels = nodes.map { "selinux${it.node.attributes.label}\u0000".encodeToByteArray() }
    var next = SUPER + 128
    val inode = nodes.zip(labels) { (path), label -> path to next.also { next = it + 48 + label.size + 31 and 31.inv() } }.toMap()

    val data = nodes.map { (path) ->
        if (types[path] == PaxReaderType.FILE) return@map Files.readAllBytes(stage.resolve(path))
        val rows = listOf("." to path, ".." to parent(path)) + children[path].orEmpty().map { it.path.substringAfterLast('/') to it.path }
        val listing = ByteBuffer.allocate(rows.sumOf { (name) -> 12 + name.length }).order(ByteOrder.LITTLE_ENDIAN)
        var text = rows.size * 12
        for ((slot, row) in rows.withIndex()) {
            val (name, target) = row
            listing.putLong(slot * 12, inode.getValue(target) / 32L).putShort(slot * 12 + 8, text.toShort())
            listing.put(slot * 12 + 10, types.getValue(target).code.toByte()).put(text, name.encodeToByteArray())
            text += name.length
        }
        listing.array()
    }
    var block = (next + BLOCK - 1) / BLOCK
    val raw = ByteArray((block + data.sumOf { (it.size + BLOCK - 1) / BLOCK }) * BLOCK)
    val le = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
    le.putInt(SUPER, 0xE0F5E1E2.toInt()).putInt(SUPER + 0x08, 7).put(SUPER + 0x0c, 12).putShort(SUPER + 0x0e, (inode.getValue("") / 32).toShort())
    le.putLong(SUPER + 0x10, nodes.size.toLong()).putLong(SUPER + 0x18, epoch).putInt(SUPER + 0x24, raw.size / BLOCK)
    val id = java.util.UUID.fromString(uuid)
    ByteBuffer.wrap(raw).putLong(SUPER + 0x30, id.mostSignificantBits).putLong(SUPER + 0x38, id.leastSignificantBits)
    val filter = (1 shl (xxh32Short("selinux".toByteArray(), 0x25BBE08F + 6) and 31)).inv()
    for ((index, entry) in nodes.withIndex()) {
        val at = inode.getValue(entry.path)
        val type = types.getValue(entry.path)
        val label = labels[index]
        val bytes = data[index]
        val attributes = entry.node.attributes
        val links = if (type == PaxReaderType.FILE) 1 else 2 + children[entry.path].orEmpty().count { types[it.path] == type }
        le.putShort(at + 2, ((label.size + 7) / 4 + 1).toShort()).putShort(at + 4, (type.bits or attributes.mode.toInt(8)).toShort())
        le.putShort(at + 6, links.toShort()).putInt(at + 8, bytes.size).putInt(at + 16, if (bytes.isEmpty()) 0 else block).putInt(at + 20, index + 1)
        le.putShort(at + 24, attributes.uid!!.toShort()).putShort(at + 26, attributes.gid!!.toShort())
        le.putInt(at + 32, filter).put(at + 44, 7).put(at + 45, 6).putShort(at + 46, (label.size - 7).toShort()).put(at + 48, label)
        bytes.copyInto(raw, block * BLOCK)
        block += (bytes.size + BLOCK - 1) / BLOCK
    }
    return raw.also { le.putInt(SUPER + 4, paxReaderChecksum(it).toInt()) }
}

/** What an owner writes down before anything is packed. The UUID and time belong to the order, not to the pair. */
private class Order(val pair: String, name: String, uuid: String, epoch: Long, mode: DeviceProofMode) {
    val build = DeviceProofBuild("clean", mode, digest("commit $name").take(40), digest("tree $name").take(40), "neutral-$pair-$name")
    val declared = DeviceJoinDeclared(pair, build.buildId, uuid, epoch)
}

private fun first(pair: String, mode: DeviceProofMode = LIVE) = Order(pair, "1", "0b7c1d2e-3f40-4a5b-8c6d-7e8f9a0b1c2d", 946684800L, mode)
private fun second(pair: String) = Order(pair, "2", "5d0c2b1a-9f8e-4d7c-8b6a-1f2e3d4c5b6a", 946684801L, LIVE)

/** One question to the check. The records of afterwards are objects of their own, never those of [before]. */
private data class Request(
    val pair: String, val mode: DeviceProofMode, val before: DeviceOriginBefore,
    val candidate: Path?, val listing: DeviceProofListing?, val packing: DeviceProofPacking?,
) {
    val model get() = pair.substringBefore('-')
    val stock get() = pair.substringAfter('-')
}

private val nothing = DeviceOriginBefore(null, null, null, null)

private class Lab(module: Path, private val scratch: Path) {
    private val tables = PackChainTables(module.resolve("registry.toml"))
    private val published: AppProjection =
        Bench(module, scratch).projection().also { createPrivateDirectory(it.root); it.prepare(); it.verify() }
    private val trees = mutableMapOf<String, Tree>()
    private var serial = 0
    var refusals = 0
        private set

    private fun sample(pair: String, set: AppProjection?, change: (String, Node) -> Node = { _, node -> node }) =
        PackChainSample(tables, pair.substringBefore('-'), pair.substringAfter('-'), change = change, projection = set)

    fun tree(pair: String) = trees.getOrPut(pair) { Tree(pair) }

    /** A neutral tree that went through the whole PackRoute. */
    inner class Tree(private val pair: String, change: (String, Node) -> Node = { _, node -> node }) {
        private val root = Files.createTempDirectory(scratch, "tree-")
        private val sample = sample(pair, published, change)
        init {
            Files.writeString(root.resolve("base.bin"), "NEUTRAL BASE, NOT AN IMAGE\n")
            sample.stage(root.resolve("tree"))
        }
        val admitted = admit()

        /** Possible at any time, also when the image exists already. */
        fun admit(): PackAdmitted =
            sample.request(root.resolve("base.bin")).let { (route, request) -> route.admit(request, root.resolve("tree"), published.taken(pair)) }

        fun before(order: Order) = DeviceOriginBefore(admitted, order.build, order.declared, admitted.apps.input.revisionId)

        /** Sound in every respect: ordered, admitted, packed from this tree as ordered, then listed by a reviewer. */
        fun request(order: Order) = after(sample, admitted.checked.tree, root, order).copy(before = before(order))
    }

    /** The same pair with neutral text instead of the published producers. Its records agree with each other and with its image. */
    fun unproduced(order: Order): Request {
        val root = Files.createTempDirectory(scratch, "text-")
        val sample = sample(order.pair, null)
        return after(sample, sample.deliver(root), root, order)
    }

    private fun after(sample: PackChainSample, audit: TreeBindReceipt, root: Path, order: Order): Request {
        val image = write(audit.checked.tree!!.entries, root.resolve("tree"), order.declared.uuid, order.declared.epochSeconds)
        val sha = digest(image)
        val (model, stock) = order.pair.split('-')
        return Request(order.pair, order.build.mode, nothing, Files.write(scratch.resolve("image${serial++}"), image),
            DeviceProofListing(model, stock, order.build.copy(), sha, sample.contents.associate { it.app to it.sha256 }),
            DeviceProofPacking(PackManifestPacked(model, stock, audit.review.key.binding, sha), order.build.copy(), audit, sample.evidence, null))
    }

    /** The check that this one adds to, with no record from before other than the declaration. */
    fun read(request: Request): DeviceJoinReport = request.run {
        DeviceProof(tables.planner, listOfNotNull(listing)).verifyRead(model, stock, mode, candidate, packing, before.declared)
    }

    fun satisfied(report: DeviceJoinReport) = report.evidence.isEmpty() && report.findings.map { it.issue } == listOf(ORIGIN)

    /** Exactly these reasons in this order, and then always ORIGIN. */
    fun expect(request: Request, vararg reasons: Enum<*>): String {
        val report = request.run {
            DeviceProof(tables.planner, listOfNotNull(listing)).verifyOrigin(model, stock, mode, candidate, packing, before)
        }
        val text = report.summary()
        val actual = report.join.evidence.map { it.issue } + report.findings + report.join.findings.map { it.issue }
        check(actual == reasons.toList() + ORIGIN) { "expected ${reasons.toList()}, got $text" }
        check(text.startsWith("DEVICEORIGIN BLOCKED pair=${request.pair} ") && " candidate=NOT_ISSUED " in text && "READY" !in text &&
            text.substringAfter(" candidate=NOT_ISSUED ").split(' ').count { it.startsWith("ORIGIN(") } == 1) { text }
        refusals++
        println("  NEUTRAL $text")
        return text
    }
}

private val cases: Map<String, Lab.() -> Unit> = linkedMapOf(
    // The control for everything below: with every record in agreement nothing but the unproven origin is left.
    "sound" to {
        for (pair in pairs) expect(tree(pair).request(first(pair)))
    },
    // Why ORIGIN stays. Here every record "from before" is made after the image and from its results. The report is the same.
    "copied" to {
        for (pair in pairs) {
            val honest = tree(pair).request(first(pair))
            val seen = read(honest)
            val build = honest.listing!!.build.copy()
            val late = tree(pair).admit()
            val copied = DeviceOriginBefore(late, build, DeviceJoinDeclared(pair, build.buildId, seen.uuid!!, seen.epochSeconds!!), late.apps.input.revisionId)
            check(late !== honest.before.admitted && expect(honest) == expect(honest.copy(before = copied)))
        }
    },
    // The complete record of another build of the same pair, whichever of the two is on the table.
    "other-build" to {
        for (pair in pairs) for ((mine, theirs) in listOf(first(pair) to second(pair), second(pair) to first(pair))) {
            expect(tree(pair).run { request(mine).copy(before = before(theirs)) },
                ORDERED_COMMIT, ORDERED_TREE, ORDERED_BUILD, DECLARED_BUILD, UUID, EPOCH_SECONDS)
        }
    },
    // No image names its sources, and the declaration does not either: only the order can contradict the packing run here.
    "sources" to {
        for (pair in pairs) {
            val sound = tree(pair).request(first(pair))
            val order = first(pair).build
            val other = digest("other").take(40)
            for ((issue, wrong) in listOf(ORDERED_VARIANT to order.copy(variant = "other"), ORDERED_COMMIT to order.copy(commit = other),
                ORDERED_TREE to order.copy(tree = other))) {
                val request = sound.copy(before = sound.before.copy(ordered = wrong))
                check(satisfied(read(request)))
                expect(request, issue)
            }
        }
    },
    "other-version" to {
        for ((mine, theirs) in listOf(Z9X to Z9X_NEXT, Z9X_NEXT to Z9X, RS30 to Z9X, Z9X to RS30)) {
            val here = tree(mine).request(first(mine))
            expect(here.copy(before = tree(theirs).before(first(theirs))), ADMITTED_PAIR, ADMITTED_TREE, ORDERED_BUILD, DECLARED_PAIR, DECLARED_BUILD)
            // The same with the hand-written parts relabelled. Nobody can relabel the admission.
            expect(here.copy(before = tree(theirs).before(first(mine))), ADMITTED_PAIR, ADMITTED_TREE)
            // Everything from afterwards belongs to the other version.
            expect(tree(theirs).request(first(theirs)).copy(pair = mine, before = here.before),
                NO_LISTING, PACKING_REJECTED, ADMITTED_TREE, ORDERED_BUILD, DECLARED_BUILD)
        }
        // A sibling model with the very same stock string.
        expect(tree(RS30).request(first(RS30)).copy(pair = "twin000-v1.2.11"), TARGET, ADMITTED_PAIR, DECLARED_PAIR)
        // Ordered with one UUID and time, both versions of G0082 even give the same bytes. An image does not tell its version.
        val (one, next) = listOf(Z9X, Z9X_NEXT).map { Files.readAllBytes(tree(it).request(first(it)).candidate!!) }
        check(one.contentEquals(next))
    },
    // Every record is sound where it comes from, and only one of them comes from somewhere else.
    "mixed" to {
        for (pair in pairs) {
            val a = tree(pair).request(first(pair))
            val b = tree(pair).request(second(pair))
            fun before(change: DeviceOriginBefore.() -> DeviceOriginBefore) = a.copy(before = a.before.change())
            expect(before { copy(admitted = tree(if (pair == Z9X) Z9X_NEXT else Z9X).admitted) }, ADMITTED_PAIR, ADMITTED_TREE)
            expect(before { copy(ordered = b.before.ordered) }, ORDERED_COMMIT, ORDERED_TREE, ORDERED_BUILD)
            expect(before { copy(declared = b.before.declared) }, ORDERED_BUILD, DECLARED_BUILD, UUID, EPOCH_SECONDS)
            expect(before { copy(revisionId = digest("other revision")) }, REVISION)
            expect(a.copy(listing = b.listing), IMAGE_SHA, SOURCE_COMMIT, SOURCE_TREE, BUILD_ID)
            expect(a.copy(packing = b.packing), SOURCE_COMMIT, SOURCE_TREE, BUILD_ID, IMAGE_SHA, READBACK_DIFFERS,
                ORDERED_COMMIT, ORDERED_TREE, ORDERED_BUILD, DECLARED_BUILD)
            expect(a.copy(candidate = b.candidate), IMAGE_SHA, IMAGE_SHA, READBACK_DIFFERS, UUID, EPOCH_SECONDS)
        }
    },
    // Another tree of the same pair, packed under the same order. Its run, listing and image agree with each other.
    "tree" to {
        for (pair in pairs) {
            val order = first(pair)
            val own = tree(pair).request(order)
            val other = Tree(pair) { path, node -> if (path == CONF) node.copy(attributes = node.attributes.copy(gid = 7)) else node }
            val result = other.request(order).copy(before = own.before)
            check(satisfied(read(result)))
            expect(result, ADMITTED_TREE)
            // Its receipt under the review of the admitted tree. Then the admitted tree under another review and under other evidence.
            val (_, _, audit, evidence) = own.packing!!
            val review = audit.review
            expect(result.copy(packing = result.packing!!.copy(audit = result.packing.audit.copy(review = review))), ADMITTED_TREE)
            expect(own.copy(packing = own.packing.copy(audit = audit.copy(review = review.copy(deltaSha256 = digest("other"))))), ADMITTED_TREE)
            expect(own.copy(packing = own.packing.copy(evidence = evidence.copy(resolvedSelinuxTypes = evidence.resolvedSelinuxTypes + "neutral_other"))),
                ADMITTED_TREE)
        }
    },
    // Apps that no producer stands behind. Listing, run and image agree on their SHA-256.
    "producers" to {
        for (pair in pairs) {
            val before = tree(pair).before(first(pair))
            val result = unproduced(first(pair)).copy(before = before)
            check(satisfied(read(result)))
            expect(result, ADMITTED_TREE)
            expect(result.copy(before = before.copy(admitted = null)), NO_ADMISSION)
            // The same listing beside the image with the published ones names every app.
            val sound = tree(pair).request(first(pair))
            expect(sound.copy(listing = sound.listing!!.copy(packages = result.listing!!.packages)), *Array(result.listing.packages.size) { PACKAGE_SHA })
        }
    },
    "mode" to {
        for (pair in pairs) {
            // Even if every record from before and after says so.
            expect(tree(pair).request(first(pair, INSTALLED)), MODE)
            val live = tree(pair).request(first(pair))
            expect(live.copy(before = tree(pair).before(first(pair, INSTALLED))), ORDERED_MODE)
            expect(live.copy(mode = INSTALLED), MODE, BUILD_MODE, BUILD_MODE, ORDERED_MODE)
        }
        // Declared stocks without a confirmed Live rule.
        for (pair in listOf("g0082-v6.15.19", "g0171-v1.1.78", "g0171-v1.1.66")) expect(tree(pair).request(first(pair)), MODE)
    },
    // A missing part is named and never taken from the result, although the result has a value for each of them.
    "missing" to {
        for (pair in pairs) {
            val all = tree(pair).request(first(pair))
            expect(all.copy(before = all.before.copy(admitted = null)), NO_ADMISSION)
            expect(all.copy(before = all.before.copy(ordered = null)), NO_ORDER)
            expect(all.copy(before = all.before.copy(declared = null)), NO_DECLARATION)
            expect(all.copy(before = all.before.copy(revisionId = null)), NO_REVISION)
            expect(all.copy(before = nothing), NO_ADMISSION, NO_REVISION, NO_ORDER, NO_DECLARATION)
            expect(all.copy(packing = null), NO_PACKING)
            // Without a run the parts from before still have to belong together.
            expect(all.copy(packing = null, before = all.before.copy(ordered = second(pair).build)), NO_PACKING, ORDERED_BUILD)
            expect(all.copy(candidate = null, listing = null, packing = null), NO_CANDIDATE, NO_LISTING, NO_PACKING)
            // What exists for every pair today.
            expect(Request(pair, LIVE, nothing, null, null, null), NO_CANDIDATE, NO_LISTING, NO_PACKING, NO_ADMISSION, NO_REVISION, NO_ORDER, NO_DECLARATION)
        }
    },
)

/** Arguments: teaching tables, private scratch directory, "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 3) { "tables, scratch directory and selection required" }
    val names = if (args[2] == "all") cases.keys.toList() else args[2].split(',')
    require(names.all { it in cases } && names.distinct().size == names.size) { "unknown or repeated case" }
    check(Security.insertProviderAt(StandIns, 1) == 1)
    val scratch = Path.of(args[1]).toRealPath()
    val lab = Lab(teachingModule(Path.of(args[0]), scratch), scratch)
    val passed = mutableListOf<String>()
    for (name in names) {
        println("RUN $name")
        cases.getValue(name)(lab)
        passed += name
    }
    println("DEVICEORIGIN ${names.size}/${cases.size} refusals=${lab.refusals} neutral trees and producers, no candidate")
    GateReceipt.asked()?.write(cases.keys, passed)
}
