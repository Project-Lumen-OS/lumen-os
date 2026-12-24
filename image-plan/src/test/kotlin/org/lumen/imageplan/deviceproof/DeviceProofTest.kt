// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.deviceproof

import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.ImageMetadataWriter.Kind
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
import org.lumen.imageplan.deviceproof.DeviceProofIssue.*
import org.lumen.imageplan.deviceproof.DeviceProofMode.INSTALLED
import org.lumen.imageplan.deviceproof.DeviceProofMode.LIVE
import org.lumen.imageplan.digest
import org.lumen.imageplan.packmanifest.PackManifestPacked
import org.lumen.imageplan.packread.PackReadCompare.Capability
import org.lumen.imageplan.packread.PackReadCompare.Found
import org.lumen.imageplan.packread.PackReadCompare.Readback
import org.lumen.imageplan.packread.PackReadCompare.Seen
import org.lumen.imageplan.treebind.TreeBind
import org.lumen.imageplan.treebind.TreeBindDeclared
import org.lumen.imageplan.treebind.TreeBindDigest
import org.lumen.imageplan.treebind.TreeBindInput
import org.lumen.imageplan.treebind.TreeBindKey
import org.lumen.imageplan.treebind.TreeBindReview
import org.lumen.imageplan.treebind.TreeBindRoot
import org.lumen.imageplan.treebind.TreeBindRootReview
import org.lumen.tracks.gateproof.GateReceipt

// Neutral data through the real Planner, AppLayout, TreeBind, PrepackTreeAudit, PackManifest and PackReadCompare.
// No APK, packer or image: a "candidate" is text behind the four magic bytes of a file system.
private const val SOURCE = "neutral-source"
private const val BASE = "NEUTRAL BASE, NOT AN IMAGE\n"
private const val LABEL = "u:object_r:system_file:s0"
private val z9x = "g0082" to "v6.15.58"
private val rs30 = "g0171" to "v1.2.11"

private fun marked(vararg marks: Pair<Int, List<Int>>, text: String = ""): ByteArray = ByteArray(4096).also { bytes ->
    for ((offset, mark) in marks) mark.forEachIndexed { i, value -> bytes[offset + i] = value.toByte() }
    text.encodeToByteArray().copyInto(bytes, 2048)
}
private val erofs = 1024 to listOf(0xe2, 0xe1, 0xf5, 0xe0)
private val ustar = 257 to "ustar".map { it.code }

private fun file(text: String, uid: Int = 0) =
    Node(Payload.Regular(text.length.toLong(), digest(text)), ImageAttributes("0644", uid, 0, LABEL))
private val directory = Node(Payload.Directory, ImageAttributes("0755", 0, 0, LABEL))

/** One pair whose evidence agrees everywhere. The listing is written by the test, as a review would do. */
private class Sample(planner: Planner, pair: Pair<String, String>, root: Path) {
    val model = pair.first
    val stock = pair.second
    val layout = AppLayout.resolve(planner, model, stock)
    val bytes = marked(erofs, text = "NEUTRAL CANDIDATE $model $stock")
    val candidate: Path = Files.write(root.resolve("candidate-$model-$stock"), bytes)
    val stage: Path = Files.createDirectory(root.resolve("stage-$model-$stock"))
    private val binding = Binding(layout.identity, digest(BASE), "system")
    private val apps = layout.entries.associate { it.path to "NOT AN APK $model $stock ${it.app}" }
    private val base = linkedMapOf("" to directory, "etc" to directory, "etc/neutral.conf" to file(BASE, 1000))
    val final: Map<String, Node> = buildMap {
        putAll(base)
        for ((path, text) in apps) {
            var parent = path.substringBeforeLast('/', "")
            while (parent.isNotEmpty()) { putIfAbsent(parent, directory); parent = parent.substringBeforeLast('/', "") }
            put(path, file(text))
        }
    }
    val build = DeviceProofBuild("clean", LIVE, digest("commit").take(40), digest("tree").take(40), "build-1")
    val listing = DeviceProofListing(model, stock, build, digest(bytes),
        layout.entries.associate { it.app to digest(apps.getValue(it.path)) })
    val readback = Readback(digest(bytes), "system", final.size,
        final.map { (path, node) -> Seen(path, Found.Node(node.payload), node.attributes, Capability.Absent) })
    val packing: DeviceProofPacking

    init {
        for ((path, node) in final.toSortedMap()) if (path.isNotEmpty()) {
            if (node == directory) Files.createDirectory(stage.resolve(path)) else Files.writeString(stage.resolve(path), apps[path] ?: BASE)
        }
        val key = TreeBindKey(model, stock, SOURCE, binding)
        val inventory = TreeBindDeclared(key, BaseInventory(binding, base.map { Entry(it.key, it.value) }))
        val delta = TreeBindDeclared(key, ApprovedDelta(binding, (final - base.keys).map { Edit(it.key, null, it.value) }))
        val policy = TreeBindDeclared(key, EffectivePolicy(binding, final.map { AttributeEntry(it.key, it.value.attributes) }))
        val review = TreeBindReview(key, TreeBindDigest.inventory(inventory), TreeBindDigest.delta(delta), TreeBindDigest.policy(policy), emptySet())
        val audit = TreeBind(planner, listOf(ReviewedSystemBase(model, stock, SOURCE, digest(BASE))), listOf(review), listOf(review).map { TreeBindRootReview(it.key.model, it.key.stock, it.inventorySha256, TreeBindRoot.PARTITION) })
            .bind(model, stock, TreeBindInput(Files.writeString(root.resolve("base-$model-$stock"), BASE), inventory, delta, policy))
            .audit(stage)
        val evidence = ImageMetadataWriter.VerifiedInventory(
            ImageMetadataWriter.Binding(binding.layoutId, binding.baseArtifactSha256, binding.partition),
            final.map { VerifiedNode(it.key, if (it.value == directory) Kind.DIRECTORY else Kind.REGULAR, 0uL) }, setOf("system_file"))
        packing = DeviceProofPacking(PackManifestPacked(model, stock, binding, digest(bytes)), build, audit, evidence, readback)
    }
}

private class Lab(val planner: Planner, private val scratch: Path) {
    fun fresh(): Path = Files.createTempDirectory(scratch, "case")
    fun sample(pair: Pair<String, String> = rs30) = Sample(planner, pair, fresh())

    /** Exactly these reasons in this order: neither a missing nor an additional one. */
    fun Sample.expect(
        vararg issues: DeviceProofIssue, candidate: Path? = this.candidate, listings: List<DeviceProofListing> = listOf(listing),
        packing: DeviceProofPacking? = this.packing, mode: DeviceProofMode = LIVE, pair: Pair<String, String> = model to stock,
        detail: String? = null,
    ): DeviceProofReport {
        val report = DeviceProof(planner, listings).verify(pair.first, pair.second, mode, candidate, packing)
        check(report.reasons.map { it.issue } == issues.toList()) { "expected ${issues.toList()}, got ${report.summary()}" }
        if (detail != null) check(report.reasons.any { it.detail == detail }) { "expected '$detail', got ${report.summary()}" }
        val refused = runCatching { report.requireReady() }.isFailure
        check(report.ready == issues.isEmpty() && refused == issues.isNotEmpty() && "NOT_GRANTED" in report.summary())
        // Never let a line of this log pass for the state of a real candidate.
        println("  NEUTRAL ${report.summary()}")
        return report
    }
}

private val cases: Map<String, Lab.() -> Unit> = linkedMapOf(
    "ready" to {
        for (pair in listOf(z9x, rs30)) sample(pair).run { check(expect().imageSha256 == digest(bytes)) }
    },
    // The state of both pairs today: the graph makes neither an image nor a listing.
    "nothing" to {
        for (pair in listOf(z9x, rs30)) {
            sample(pair).expect(NO_CANDIDATE, NO_LISTING, NO_PACKING, candidate = null, listings = emptyList(), packing = null)
        }
    },
    // Every record names exactly these bytes, so nothing but the content can refuse them.
    "kinds" to {
        val gzip = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(marked(erofs)) } }.toByteArray()
        val outputs = mapOf(
            "tar" to marked(ustar, erofs), "zip" to marked(0 to listOf(0x50, 0x4b, 3, 4)), "gzip" to gzip,
            "sparse" to marked(0 to listOf(0x3a, 0xff, 0x26, 0xed)), "ext4" to marked(1080 to listOf(0x53, 0xef)),
            "text" to "model\tstock\tкандидат\ng0171\tv1.2.11\tplan\n".encodeToByteArray(), "empty" to ByteArray(0), "unknown" to marked(),
        )
        val sample = sample()
        for ((kind, bytes) in outputs) sample.run {
            val sha = digest(bytes)
            // Named like the real image on purpose.
            val file = Files.write(Files.createDirectory(candidate.resolveSibling(kind)).resolve("system.erofs"), bytes)
            val report = expect(WRONG_KIND, candidate = file, listings = listOf(listing.copy(imageSha256 = sha)),
                packing = packing.copy(packed = packing.packed.copy(imageSha256 = sha), readback = readback.copy(imageSha256 = sha)),
                detail = "found=$kind expected=erofs")
            check(report.imageSha256 == null)
        }
        sample.expect(WRONG_KIND, candidate = sample.stage, detail = "found=directory expected=erofs")
    },
    "file" to {
        sample().run {
            val parent = candidate.parent
            expect(NO_CANDIDATE, candidate = parent.resolve("absent"), detail = "path not found")
            expect(CANDIDATE_UNUSABLE, candidate = Files.createSymbolicLink(parent.resolve("link"), candidate))
            val alias = Files.createSymbolicLink(parent.resolveSibling("${parent.fileName}-alias"), parent)
            expect(CANDIDATE_UNUSABLE, candidate = alias.resolve(candidate.fileName))
            val second = Files.createLink(parent.resolve("second-name"), candidate)
            expect(CANDIDATE_UNUSABLE)
            Files.delete(second)
            expect()
            // Something still writes to the file for as long as it is being read.
            val busy = Files.write(parent.resolve("busy"), bytes)
            RandomAccessFile(busy.toFile(), "rw").use { it.setLength(64L shl 20) }
            val writing = AtomicBoolean(true)
            val writer = thread {
                var time = 0L
                while (writing.get()) Files.setLastModifiedTime(busy, FileTime.fromMillis(++time))
            }
            try {
                expect(CANDIDATE_UNUSABLE, candidate = busy, detail = "changed while read")
            } finally {
                writing.set(false)
                writer.join()
            }
        }
    },
    "target" to {
        val sample = sample()
        // A sibling with the same stock, layers and Live rule, then stocks that are not literally declared.
        for (pair in listOf("twin000" to "v1.2.11", "held000" to "v1.0.1", "G0171" to "v1.2.11", "g0171" to "1.2.11", "g0171" to "v6.15.58")) {
            sample.expect(TARGET, pair = pair)
        }
    },
    "mode" to {
        for (pair in listOf(z9x, rs30)) sample(pair).run {
            val installed = build.copy(mode = INSTALLED)
            // Even when every record agrees on it.
            expect(MODE, mode = INSTALLED, listings = listOf(listing.copy(build = installed)), packing = packing.copy(build = installed),
                detail = "requested=INSTALLED live-rule=LIVE")
            expect(BUILD_MODE, listings = listOf(listing.copy(build = installed)), detail = "requested=LIVE listing=INSTALLED")
            expect(BUILD_MODE, packing = packing.copy(build = installed), detail = "requested=LIVE packing=INSTALLED")
        }
        for (pair in listOf("g0082" to "v6.15.19", "g0171" to "v1.1.78", "g0171" to "v1.1.66")) {
            sample(pair).expect(MODE, detail = "requested=LIVE live-rule=DRY")
        }
    },
    "listing" to {
        sample().run {
            expect(NO_LISTING, listings = emptyList())
            expect(NO_LISTING, listings = listOf(listing.copy(stock = "v1.1.78"), listing.copy(model = "twin000")))
            expect(AMBIGUOUS_LISTING, listings = listOf(listing, listing.copy(imageSha256 = digest("other"))))
            fun invalid(field: String, change: DeviceProofListing) = expect(INVALID_LISTING, listings = listOf(change), detail = field)
            fun named(change: DeviceProofBuild) = listing.copy(build = change)
            invalid("variant", named(build.copy(variant = "")))
            for (bad in listOf("", build.commit.take(12), build.commit.uppercase(), "0".repeat(40), digest("sha256"))) {
                invalid("commit", named(build.copy(commit = bad)))
                invalid("tree", named(build.copy(tree = bad)))
            }
            invalid("tree", named(build.copy(tree = build.commit)))
            invalid("buildId", named(build.copy(buildId = "build 1")))
            invalid("imageSha256", listing.copy(imageSha256 = listing.imageSha256.take(12)))
            val app = layout.required.first()
            invalid("packages", listing.copy(packages = listing.packages - app))
            invalid("packages", listing.copy(packages = listing.packages + ("LumenUnknown" to digest("x"))))
            invalid("packages", listing.copy(packages = listing.packages + (app to "")))
            invalid("variant,packages", listing.copy(build = build.copy(variant = " "), packages = emptyMap()))
            // A later change of the caller's map does not reach the check.
            val map = listing.packages.toMutableMap()
            val proof = DeviceProof(planner, listOf(listing.copy(packages = map)))
            map.clear()
            proof.verify(model, stock, LIVE, candidate, packing).requireReady()
        }
    },
    "build" to {
        sample().run {
            val other = digest("other").take(40)
            fun differs(issue: DeviceProofIssue, change: DeviceProofBuild, detail: String) {
                expect(issue, packing = packing.copy(build = change), detail = detail)
                expect(issue, listings = listOf(listing.copy(build = change)))
            }
            differs(VARIANT, build.copy(variant = "neutral"), "listing=clean packing=neutral")
            differs(SOURCE_COMMIT, build.copy(commit = other), "listing=${build.commit} packing=$other")
            differs(SOURCE_TREE, build.copy(tree = other), "listing=${build.tree} packing=$other")
            differs(BUILD_ID, build.copy(buildId = "build-2"), "listing=build-1 packing=build-2")
            expect(BUILD_ID, packing = packing.copy(build = build.copy(buildId = "a\nREADY")), detail = "listing=build-1 packing=invalid")
        }
    },
    "image" to {
        sample().run {
            val other = digest("other")
            expect(IMAGE_SHA, listings = listOf(listing.copy(imageSha256 = other)), detail = "listing=$other candidate=${digest(bytes)}")
            val moved = packing.copy(packed = packing.packed.copy(imageSha256 = other), readback = readback.copy(imageSha256 = other))
            expect(IMAGE_SHA, packing = moved, detail = "packing=$other candidate=${digest(bytes)}")
            // One changed byte at the end: same path, length and header.
            Files.write(candidate, bytes.copyOf().also { it[it.lastIndex] = 1 })
            expect(IMAGE_SHA, IMAGE_SHA)
        }
    },
    "packages" to {
        sample().run {
            val (first, second) = layout.required
            val sums = listing.packages
            expect(PACKAGE_SHA, listings = listOf(listing.copy(packages = sums + (second to digest("signed later")))), detail = second)
            val swapped = sums + mapOf(first to sums.getValue(second), second to sums.getValue(first))
            check(expect(PACKAGE_SHA, PACKAGE_SHA, listings = listOf(listing.copy(packages = swapped))).reasons
                .map { it.detail }.toSet() == setOf(first, second))
        }
    },
    "packing" to {
        sample().run {
            expect(NO_PACKING, packing = null)
            expect(NO_READBACK, packing = packing.copy(readback = null))
            expect(PACKING_REJECTED, packing = packing.copy(packed = packing.packed.copy(imageSha256 = null)), detail = "IMAGE_SHA PACKED")
            expect(PACKING_REJECTED, packing = packing.copy(audit = packing.audit.copy(checked = packing.audit.checked.copy())), detail = "NO_TREE RECEIPT")
            expect(PACKING_REJECTED, packing = packing.copy(evidence = packing.evidence.copy(nodes = packing.evidence.nodes.drop(1))),
                detail = "EVIDENCE CAPABILITY")
            // A reader that saw the archive made before the image, although the tree in both is the same.
            expect(READBACK_DIFFERS, packing = packing.copy(readback = readback.copy(imageSha256 = digest("image.tar"))))
            // What the neutral profile of the builder would leave: owners forced to root and no labels.
            expect(READBACK_DIFFERS, packing = packing.copy(readback = readback.copy(nodes = readback.nodes.map {
                it.copy(attributes = it.attributes?.copy(uid = 0, gid = 0, label = null))
            })))
            expect(READBACK_DIFFERS, packing = packing.copy(readback = readback.copy(enumerated = final.size - 1, nodes = readback.nodes.dropLast(1))))
        }
    },
    "other-pair" to {
        val here = sample()
        val there = sample(z9x)
        // The complete and consistent evidence of one device offered for the other one.
        here.expect(IMAGE_SHA, PACKING_REJECTED, candidate = there.candidate, packing = there.packing, detail = "LAYOUT TREE")
        here.expect(NO_LISTING, PACKING_REJECTED, candidate = there.candidate, listings = listOf(there.listing), packing = there.packing)
        // Another stock of the same device, with its records relabelled.
        val older = sample("g0171" to "v1.1.78")
        val key = older.packing.audit.review.key.copy(stock = here.stock)
        here.expect(PACKING_REJECTED, packing = older.packing.copy(packed = older.packing.packed.copy(stock = here.stock),
            audit = older.packing.audit.run { copy(review = review.copy(key = key)) }), detail = "LAYOUT TREE")
    },
    "all-reasons" to {
        sample().run {
            val text = Files.writeString(candidate.resolveSibling("plan"), "plan\n")
            expect(MODE, WRONG_KIND, INVALID_LISTING, NO_PACKING, candidate = text, mode = INSTALLED,
                listings = listOf(listing.copy(imageSha256 = "")), packing = null)
        }
    },
)

/** Arguments: registry.toml, an existing private directory, then "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 3) { "registry, directory and selection required" }
    val selected = if (args[2] == "all") cases.keys.toList() else args[2].split(',')
    require(selected.all { it in cases } && selected.distinct().size == selected.size) { "unknown or repeated case" }
    val lab = Lab(Planner.unreviewed(Path.of(args[0])), Path.of(args[1]).toRealPath())
    var failed = 0
    val passed = mutableListOf<String>()
    for (name in selected) {
        println("RUN $name")
        val error = runCatching { lab.run(cases.getValue(name)) }.exceptionOrNull()
        if (error == null) passed += name else failed++
        println("DEVICEPROOF $name ${if (error == null) "PASS" else "FAIL $error"}")
    }
    println("DEVICEPROOF run=${selected.size} failed=$failed")
    check(failed == 0) { "$failed case(s) failed" }
    if (passed.isNotEmpty()) GateReceipt.asked()?.write(cases.keys, passed)
}
