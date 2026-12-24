// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.devicejoin

import java.lang.management.ManagementFactory
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.channels.SeekableByteChannel
import java.nio.file.AccessMode
import java.nio.file.CopyOption
import java.nio.file.DirectoryStream
import java.nio.file.FileSystem
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.OpenOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileAttribute
import java.nio.file.attribute.FileAttributeView
import java.nio.file.spi.FileSystemProvider
import org.lumen.gradle.erofs.PackagingTarget
import org.lumen.gradle.erofs.PreparedErofsIdentity
import org.lumen.gradle.erofs.identityread.ErofsIdentitySeen
import org.lumen.gradle.erofs.identityread.readbackIssues
import org.lumen.imageplan.PrepackTreeAudit.Entry
import org.lumen.imageplan.PrepackTreeAudit.Payload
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
import org.lumen.imageplan.packchain.PackChainSample
import org.lumen.imageplan.packchain.PackChainTables
import org.lumen.imageplan.packchain.PackHandoff
import org.lumen.imageplan.packmanifest.PackManifestPacked
import org.lumen.imageplan.packread.PackReadCompare.Readback
import org.lumen.imageplan.packread.PackReadCompare.Seen
import org.lumen.imageplan.treebind.TreeBindRoot
import org.lumen.tracks.gateproof.GateReceipt
import org.lumen.tracks.largeio.LargeFile
import org.lumen.tracks.largeio.LargeFileReason
import org.lumen.tracks.paxreader.BLOCK
import org.lumen.tracks.paxreader.NeutralBytes
import org.lumen.tracks.paxreader.NeutralImage
import org.lumen.tracks.paxreader.NeutralNode
import org.lumen.tracks.paxreader.PaxReaderLimits
import org.lumen.tracks.paxreader.PaxReaderReason
import org.lumen.tracks.paxreader.PaxReaderType
import org.lumen.tracks.paxreader.SUPER
import org.lumen.tracks.paxreader.paxReaderChecksum
import org.lumen.tracks.paxreader.xxh32Short

// Reads small neutral images that this file writes by hand from an audited neutral tree. No packer, mount or device,
// and no candidate: the best answer in this file is still a refusal. It lives beside the link gates because only this
// module sees both PreparedErofsIdentity and DeviceProof.
private const val EPOCH = 946684800L
private const val DECLARED = "00000000-0000-4000-8000-000000000001"
private const val OTHER = "0b7c1d2e-3f40-4a5b-8c6d-7e8f9a0b1c2d"
private const val NEXT = "00000000-0000-4000-8000-000000000002" // one digit away from DECLARED
private const val CONF = "etc/neutral.conf"
private const val GROWN = "etc/added.conf" // empty in the neutral tree
private val z9x = "g0082" to "v6.15.58"
private val rs30 = "g0171" to "v1.2.11"

/** An uncompressed EROFS image of [tree]: compact inodes, one inline label each, data behind the inode. */
private fun write(tree: List<Entry>, stage: Path, uuid: String, epoch: Long): ByteArray {
    val nodes = tree.sortedBy { it.path } // the root first
    val children = nodes.filter { it.path.isNotEmpty() }.groupBy { it.path.substringBeforeLast('/', "") }
    fun type(node: Entry) = when (node.node.payload) {
        Payload.Directory -> PaxReaderType.DIRECTORY
        is Payload.Regular -> PaxReaderType.FILE
        is Payload.Symlink -> PaxReaderType.SYMLINK
    }
    fun names(node: Entry) = listOf(".", "..") + children[node.path].orEmpty().map { it.path.substringAfterLast('/') }
    val data = nodes.associate { it.path to when (val payload = it.node.payload) {
        Payload.Directory -> ByteArray(names(it).sumOf { name -> 12 + name.length })
        is Payload.Regular -> Files.readAllBytes(stage.resolve(it.path))
        is Payload.Symlink -> payload.target.encodeToByteArray()
    } }
    val labels = nodes.associate { it.path to "selinux${it.node.attributes.label}\u0000".encodeToByteArray() }
    fun head(path: String) = 32 + 12 + (4 + labels.getValue(path).size + 3 and 3.inv())

    val inode = mutableMapOf<String, Int>()
    var next = SUPER + 128
    for ((path) in nodes) {
        val size = data.getValue(path).size
        next = next + 31 and 31.inv()
        val tail = next + head(path)
        // Data behind an inode may not cross a block: move the inode until its data starts in the next one.
        if (size > 0 && tail / BLOCK != (tail + size - 1) / BLOCK) next = (tail / BLOCK + 1) * BLOCK - head(path) + 31 and 31.inv()
        inode[path] = next
        next += head(path) + size
    }
    val raw = ByteArray((next + BLOCK - 1) / BLOCK * BLOCK)
    val le = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
    fun nid(path: String) = inode.getValue(path) / 32
    le.putInt(SUPER, 0xE0F5E1E2.toInt()).putInt(SUPER + 0x08, 7).put(SUPER + 0x0c, 12).putShort(SUPER + 0x0e, nid("").toShort())
    le.putLong(SUPER + 0x10, nodes.size.toLong()).putLong(SUPER + 0x18, epoch).putInt(SUPER + 0x24, raw.size / BLOCK)
    val id = java.util.UUID.fromString(uuid)
    ByteBuffer.wrap(raw).putLong(SUPER + 0x30, id.mostSignificantBits).putLong(SUPER + 0x38, id.leastSignificantBits)
    val filter = (1 shl (xxh32Short("selinux".toByteArray(), 0x25BBE08F + 6) and 31)).inv()
    for ((index, entry) in nodes.withIndex()) {
        val at = inode.getValue(entry.path)
        val bytes = data.getValue(entry.path)
        val label = labels.getValue(entry.path)
        val attributes = entry.node.attributes
        val links = if (type(entry) == PaxReaderType.DIRECTORY) 2 + children[entry.path].orEmpty().count { type(it) == PaxReaderType.DIRECTORY } else 1
        le.putShort(at, if (bytes.isEmpty()) 0 else 4).putShort(at + 2, ((head(entry.path) - 44) / 4 + 1).toShort())
        le.putShort(at + 4, (type(entry).bits or attributes.mode.toInt(8)).toShort()).putShort(at + 6, links.toShort())
        le.putInt(at + 8, bytes.size).putInt(at + 16, if (bytes.isEmpty()) 0 else -1).putInt(at + 20, index + 1)
        le.putShort(at + 24, attributes.uid!!.toShort()).putShort(at + 26, attributes.gid!!.toShort())
        le.putInt(at + 32, filter).put(at + 44, 7).put(at + 45, 6).putShort(at + 46, (label.size - 7).toShort()).put(at + 48, label)
        val start = at + head(entry.path)
        if (type(entry) != PaxReaderType.DIRECTORY) { le.put(start, bytes); continue }
        val parent = entry.path.substringBeforeLast('/', "")
        val targets = listOf(entry.path to PaxReaderType.DIRECTORY, parent to PaxReaderType.DIRECTORY) +
            children[entry.path].orEmpty().map { it.path to type(it) }
        var name = targets.size * 12
        for ((slot, target) in targets.withIndex()) {
            val row = start + slot * 12
            le.putLong(row, nid(target.first).toLong()).putShort(row + 8, name.toShort()).put(row + 10, target.second.code.toByte())
            val text = names(entry)[slot].encodeToByteArray()
            le.put(start + name, text)
            name += text.size
        }
    }
    return raw.also { le.putInt(SUPER + 4, paxReaderChecksum(it).toInt()) }
}

/** One question to the check. [identity] is the real declaration type of the packaging tasks. */
private data class Request(
    val model: String, val stock: String, val mode: DeviceProofMode, val candidate: Path?,
    val listings: List<DeviceProofListing>, val packing: DeviceProofPacking?, val identity: PreparedErofsIdentity?,
)

private fun identity(pair: String, uuid: String = DECLARED, epoch: Long = EPOCH, build: String = "neutral-$pair") =
    PreparedErofsIdentity(PackagingTarget("neutral", pair, "neutral"), epoch, uuid, build, "1.9.1", "1.9.1")

/** One pair. With [grown] one file of its audited tree has these bytes instead of none, so its image can have any length. */
private class Sample(tables: PackChainTables, private val root: Path, val model: String, val stock: String, private val grown: NeutralBytes? = null,
                     system: TreeBindRoot = TreeBindRoot.PARTITION) {
    val pair = "$model-$stock"
    private val chain = PackChainSample(tables, model, stock, links = true, system = system, change = { path, node ->
        if (path == GROWN && grown != null) node.copy(payload = Payload.Regular(grown.size, grown.sha256())) else node
    })
    private val audit = if (grown == null) chain.deliver(root) else {
        // The sample stages short texts only. The large file takes the place of one before the audit that counts.
        PackChainSample(tables, model, stock, links = true).deliver(root)
        val file = root.resolve("tree/$GROWN")
        val mode = Files.getPosixFilePermissions(file)
        Files.delete(file)
        Files.setPosixFilePermissions(grown.write(file), mode)
        chain.audit(root)
    }
    private val entries = checkNotNull(audit.checked.tree).entries
    private var serial = 0

    fun image(uuid: String = DECLARED, epoch: Long = EPOCH, change: (Entry) -> Entry = { it }) =
        write(entries.map(change), root.resolve("tree"), uuid, epoch)

    /** The same tree by the generator of the file parser: data of whole blocks, zeros that take no space, and always [EPOCH]. */
    fun long(uuid: String = DECLARED, change: (NeutralBytes) -> NeutralBytes = { it }) = NeutralImage(entries.map { (path, node) ->
        val data = when (val payload = node.payload) {
            Payload.Directory -> null
            is Payload.Regular -> if (path == GROWN) change(checkNotNull(grown)) else NeutralBytes(Files.readAllBytes(root.resolve("tree/$path")))
            is Payload.Symlink -> NeutralBytes(payload.target.encodeToByteArray())
        }
        node.attributes.run {
            NeutralNode("/$path", data, data == null || data.size > 0, true, label!!, mode.toInt(8), uid!!, gid!!, node.payload is Payload.Symlink)
        }
    }, uuid = java.util.UUID.fromString(uuid)).bytes

    fun file(bytes: ByteArray): Path = Files.write(root.resolve("image${serial++}"), bytes)
    fun file(bytes: NeutralBytes): Path = bytes.write(root.resolve("image${serial++}"))

    fun request(image: ByteArray = image(), report: Readback? = null) = request(file(image), digest(image), report)
    fun request(image: NeutralBytes) = request(file(image), image.sha256(), null)

    /** Every record names [sha]: what is wrong with the image can only be found by reading it. */
    private fun request(candidate: Path, sha: String, report: Readback?): Request {
        val build = DeviceProofBuild("clean", LIVE, digest("commit").take(40), digest("tree").take(40), "neutral-$pair")
        return Request(model, stock, LIVE, candidate,
            listOf(DeviceProofListing(model, stock, build, sha, chain.contents.associate { it.app to it.sha256 })),
            DeviceProofPacking(PackManifestPacked(model, stock, audit.review.key.binding, sha), build, audit, chain.evidence, report),
            identity(pair))
    }
}

private fun report(image: ByteArray) = PackHandoff.readback(image, "system")

/** The nodes of a sound report. Comparing them is the one step of the check between its reading and the digest. */
private class SwapOnCompare(private val nodes: List<Seen>, private val swap: () -> Unit) : List<Seen> by nodes {
    override fun equals(other: Any?): Boolean { swap(); return nodes == other }
    override fun hashCode() = nodes.hashCode()
}

/** [image] with other bytes at [at] and the checksum repaired, so that only the check of this field can refuse it. */
private fun patched(image: ByteArray, at: Int, vararg bytes: Byte) = image.clone().also {
    bytes.copyInto(it, at)
    ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(SUPER + 4, paxReaderChecksum(it).toInt())
}

/** Writes until the time of the change differs: a kernel with a coarse clock gives two changes in a row the same one. */
private fun rewrite(file: Path, bytes: ByteArray) {
    val before = Files.getAttribute(file, "unix:ctime")
    do Files.write(file, bytes) while (Files.getAttribute(file, "unix:ctime") == before)
}

private fun allocated(block: () -> Unit): Long {
    val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    val before = threads.currentThreadAllocatedBytes
    block()
    return threads.currentThreadAllocatedBytes - before
}

private fun unused(): Nothing = throw UnsupportedOperationException()

/**
 * Another name for [real], which counts how often the file is opened as a channel and calls [after] with the number of
 * every look at its attributes. Each step of LargeFile ends with such a look, so a change can be put between any two.
 */
private class Watched(private val real: Path, private val after: (Int) -> Unit = {}) : FileSystemProvider() {
    var opened = 0
        private set
    var looks = 0
        private set
    val path: Path = object : Path by real {
        override fun getFileSystem(): FileSystem = system
        override fun toRealPath(vararg options: LinkOption): Path = real.toRealPath(*options).let { if (it == real) this else it }
    }
    private val system = object : FileSystem() {
        override fun provider() = this@Watched
        override fun close() = unused()
        override fun isOpen() = true
        override fun isReadOnly() = false
        override fun getSeparator() = "/"
        override fun getRootDirectories() = unused()
        override fun getFileStores() = unused()
        override fun supportedFileAttributeViews() = unused()
        override fun getPath(first: String, vararg more: String) = unused()
        override fun getPathMatcher(pattern: String) = unused()
        override fun getUserPrincipalLookupService() = unused()
        override fun newWatchService() = unused()
    }

    override fun newFileChannel(path: Path, options: Set<OpenOption>, vararg attributes: FileAttribute<*>): FileChannel =
        FileChannel.open(real, options, *attributes).also { opened++ }
    override fun newByteChannel(path: Path, options: Set<OpenOption>, vararg attributes: FileAttribute<*>): SeekableByteChannel =
        Files.newByteChannel(real, options, *attributes)
    override fun <A : BasicFileAttributes> readAttributes(path: Path, type: Class<A>, vararg options: LinkOption): A =
        Files.readAttributes(real, type, *options)
    override fun readAttributes(path: Path, attributes: String, vararg options: LinkOption): Map<String, Any?> =
        Files.readAttributes(real, attributes, *options).also { after(++looks) }

    override fun getScheme() = "watched"
    override fun newFileSystem(uri: URI, environment: Map<String, *>) = unused()
    override fun getFileSystem(uri: URI) = unused()
    override fun getPath(uri: URI) = unused()
    override fun newDirectoryStream(directory: Path, filter: DirectoryStream.Filter<in Path>) = unused()
    override fun createDirectory(directory: Path, vararg attributes: FileAttribute<*>) = unused()
    override fun delete(path: Path) = unused()
    override fun copy(source: Path, target: Path, vararg options: CopyOption) = unused()
    override fun move(source: Path, target: Path, vararg options: CopyOption) = unused()
    override fun isSameFile(path: Path, other: Path) = unused()
    override fun isHidden(path: Path) = unused()
    override fun getFileStore(path: Path) = unused()
    override fun checkAccess(path: Path, vararg modes: AccessMode) = unused()
    override fun <V : FileAttributeView> getFileAttributeView(path: Path, type: Class<V>, vararg options: LinkOption) = unused()
    override fun setAttribute(path: Path, attribute: String, value: Any?, vararg options: LinkOption) = unused()
}

private class Lab(private val tables: PackChainTables, private val scratch: Path) {
    var refusals = 0
        private set

    fun sample(pair: Pair<String, String> = rs30, grown: NeutralBytes? = null, system: TreeBindRoot = TreeBindRoot.PARTITION) =
        Sample(tables, Files.createTempDirectory(scratch, "case"), pair.first, pair.second, grown, system)

    /** What the hand-over accepts without a reading of its own. */
    fun alone(request: Request) = request.run { DeviceProof(tables.planner, listings).verify(model, stock, mode, candidate, packing).ready }

    /** Exactly these reasons in this order, and then always ORIGIN. */
    fun expect(request: Request, vararg reasons: Enum<*>, detail: String? = null, quiet: Boolean = false): DeviceJoinReport {
        val identity = request.identity
        val report = DeviceProof(tables.planner, request.listings).verifyRead(request.model, request.stock, request.mode, request.candidate,
            request.packing, identity?.run { DeviceJoinDeclared(target.pairId, buildId, uuid, epochSeconds) })
        val text = report.summary()
        check(report.evidence.map { it.issue } + report.findings.map { it.issue } == reasons.toList() + ORIGIN) { "expected ${reasons.toList()}, got $text" }
        if (detail != null) check((report.evidence.map { it.detail } + report.findings.map { it.detail }).any { it == detail }) { "expected '$detail', got $text" }
        check("DEVICEJOIN BLOCKED " in text && " candidate=NOT_ISSUED " in text && "READY" !in text) { text }
        // The same header judged by the contract of the packaging tasks.
        if (identity != null && report.uuid != null) {
            val wanted = identity.readbackIssues(ErofsIdentitySeen(report.uuid, report.epochSeconds)).map { it.field.name }
            check(report.findings.map { it.issue }.filter { it == UUID || it == EPOCH_SECONDS }.map { it.name } == wanted) { "$wanted, got $text" }
        }
        refusals++
        if (!quiet) println("  NEUTRAL $text")
        return report
    }
}

private val cases: Map<String, Lab.() -> Unit> = linkedMapOf(
    // The control for everything below: with sound evidence nothing but the unproven origin is left.
    "sound" to {
        // The listing names apps, not paths, so both places of the system directory have to give the same answer.
        for (system in TreeBindRoot.entries) for (pair in listOf(z9x, "g0082" to "v6.15.62", rs30)) sample(pair, system = system).run {
            val image = image()
            val read = expect(request(image))
            check(read.imageSha256 == digest(image) && read.uuid == DECLARED && read.epochSeconds == EPOCH)
            expect(request(image, report(image)))
        }
    },
    // DeviceProof alone answers READY_FOR_OWNER to each of these, because it believes the readback it is given.
    "hand-over" to {
        for (pair in listOf(z9x, rs30)) sample(pair).run {
            val sound = image()
            fun claimed(image: ByteArray) = request(image, report(sound).copy(imageSha256 = digest(image)))
            val hollow = ByteArray(BLOCK).also { sound.copyInto(it, SUPER, SUPER, SUPER + 4) }
            val changed = image { if (it.path == CONF) it.copy(node = it.node.copy(attributes = it.node.attributes.copy(mode = "0666"))) else it }
            val other = image(uuid = OTHER, epoch = EPOCH + 1)
            for (image in listOf(hollow, changed, other)) check(alone(claimed(image)))
            expect(claimed(hollow), NO_READBACK, UNREADABLE, REPORT_DIFFERS, detail = PaxReaderReason.CHECKSUM.name)
            expect(claimed(changed), READBACK_DIFFERS, REPORT_DIFFERS)
            expect(claimed(other), UUID, EPOCH_SECONDS, detail = "read=$OTHER")
        }
    },
    // The records are of the image that was packed, the file is another one of the same tree or of another tree.
    "image" to {
        sample().run {
            val packed = request()
            expect(packed.copy(candidate = file(image(uuid = OTHER))), IMAGE_SHA, IMAGE_SHA, READBACK_DIFFERS, UUID)
            val late = image { if (it.path == CONF) it.copy(node = it.node.copy(attributes = it.node.attributes.copy(gid = 7))) else it }
            expect(packed.copy(candidate = file(late)), IMAGE_SHA, IMAGE_SHA, READBACK_DIFFERS)
            // A report of that other image beside sound records of this one.
            expect(packed.copy(packing = packed.packing!!.copy(readback = report(late))), REPORT_DIFFERS)
            expect(packed.copy(packing = packed.packing.copy(readback = report(image()).copy(partition = "vendor"))), REPORT_DIFFERS)
        }
    },
    // Exactly between the reading and the digest of DeviceProof. The header that was read is right, the file left is not.
    "replaced" to {
        sample().run {
            val sound = image()
            val other = image(uuid = OTHER)
            fun swapped(records: ByteArray): Request {
                val request = request(records)
                Files.write(request.candidate!!, sound)
                val report = report(sound)
                val swap = SwapOnCompare(report.nodes) { Files.write(request.candidate, other) }
                return request.copy(packing = request.packing!!.copy(readback = report.copy(nodes = swap)))
            }
            check(expect(swapped(sound), IMAGE_SHA, IMAGE_SHA).run { uuid == DECLARED && imageSha256 == digest(other) })
            check(expect(swapped(other), READBACK_DIFFERS).run { uuid == DECLARED && imageSha256 == digest(other) })
        }
    },
    "header" to {
        for (pair in listOf(z9x, rs30)) sample(pair).run {
            for (uuid in listOf(OTHER, NEXT)) expect(request(image(uuid = uuid)), UUID, detail = "read=$uuid")
            for (epoch in listOf(0L, EPOCH - 1, EPOCH + 1, EPOCH + (1L shl 32))) {
                expect(request(image(epoch = epoch)), EPOCH_SECONDS, detail = "read=$epoch")
            }
            expect(request(image(uuid = OTHER, epoch = EPOCH + 1)), UUID, EPOCH_SECONDS)
            // The other side of the comparison.
            for (uuid in listOf(OTHER, NEXT)) expect(request().copy(identity = identity(this.pair, uuid = uuid)), UUID, detail = "read=$DECLARED")
            expect(request().copy(identity = identity(this.pair, epoch = EPOCH + 1)), EPOCH_SECONDS, detail = "read=$EPOCH")
            expect(request(image(uuid = OTHER)).copy(identity = identity(this.pair, uuid = OTHER)))
        }
    },
    "declaration" to {
        sample().run {
            expect(request().copy(identity = null), NO_DECLARATION)
            // The UUID and time are those of the image, but they were declared for something else.
            expect(request().copy(identity = identity("g0082-v6.15.58", build = "neutral-$pair")), DECLARED_PAIR)
            expect(request().copy(identity = identity("g0171-v1.1.78", build = "neutral-$pair")), DECLARED_PAIR)
            expect(request().copy(identity = identity(pair, build = "neutral-2")), DECLARED_BUILD)
        }
    },
    "pair" to {
        for ((mine, theirs) in listOf(rs30 to z9x, z9x to rs30, z9x to ("g0082" to "v6.15.62"))) {
            val here = sample(mine).request()
            val there = sample(theirs).request()
            expect(here.copy(candidate = there.candidate, packing = there.packing),
                IMAGE_SHA, BUILD_ID, PACKING_REJECTED, DECLARED_BUILD, detail = "LAYOUT TREE")
            // Complete and consistent, for the other one.
            expect(there.copy(model = here.model, stock = here.stock), NO_LISTING, PACKING_REJECTED, DECLARED_PAIR)
        }
        for ((model, stock) in listOf("twin000" to "v1.2.11", "held000" to "v1.0.1", "g0171" to "v6.15.58")) {
            expect(sample().request().copy(model = model, stock = stock), TARGET, DECLARED_PAIR)
        }
    },
    "mode" to {
        for (pair in listOf(z9x, rs30)) sample(pair).request().run {
            val installed = packing!!.build.copy(mode = INSTALLED)
            val listed = listings.map { it.copy(build = installed) }
            expect(copy(mode = INSTALLED, listings = listed, packing = packing.copy(build = installed)), MODE,
                detail = "requested=INSTALLED live-rule=LIVE")
            expect(copy(mode = INSTALLED), MODE, BUILD_MODE, BUILD_MODE)
            expect(copy(listings = listed), BUILD_MODE)
            expect(copy(packing = packing.copy(build = installed)), BUILD_MODE)
        }
        // Declared stocks without a confirmed Live rule, with complete evidence of their own.
        for (pair in listOf("g0082" to "v6.15.19", "g0171" to "v1.1.78", "g0171" to "v1.1.66")) {
            expect(sample(pair).request(), MODE, detail = "requested=LIVE live-rule=DRY")
        }
    },
    "missing" to {
        sample().run {
            val image = image()
            val all = request(image, report(image)) // the report is right and still does not replace the file
            expect(all.copy(candidate = null), NO_CANDIDATE, NO_READBACK, REPORT_DIFFERS)
            expect(all.copy(candidate = all.candidate!!.resolveSibling("absent")), NO_CANDIDATE, NO_READBACK, REPORT_DIFFERS)
            expect(all.copy(candidate = all.candidate.parent), WRONG_KIND, NO_READBACK, REPORT_DIFFERS)
            val link = Files.createSymbolicLink(all.candidate.resolveSibling("link"), all.candidate)
            expect(all.copy(candidate = link), CANDIDATE_UNUSABLE, NO_READBACK, REPORT_DIFFERS)
            expect(all.copy(listings = emptyList()), NO_LISTING)
            expect(all.copy(packing = null), NO_PACKING)
            // Both pairs today.
            expect(Request(model, stock, LIVE, null, emptyList(), null, null), NO_CANDIDATE, NO_LISTING, NO_PACKING, NO_DECLARATION)
        }
    },
    "unreadable" to {
        sample().run {
            val sound = image()
            check(sound.size > BLOCK)
            fun refused(reason: PaxReaderReason, image: ByteArray, vararg kind: Enum<*>) =
                expect(request(image), *kind, NO_READBACK, UNREADABLE, detail = reason.name)
            refused(PaxReaderReason.SUPERBLOCK, sound.copyOf(sound.size - BLOCK)) // more blocks declared than present
            refused(PaxReaderReason.SIZE, sound.copyOf(sound.size - 1))
            refused(PaxReaderReason.CHECKSUM, sound.clone().also { it[SUPER + 0x30] = 1 })
            refused(PaxReaderReason.MAGIC, sound.clone().also { it[SUPER] = 0 }, WRONG_KIND)
            // Longer than an array may be, which is no longer a refusal by itself: here nobody has declared the blocks behind the end.
            refused(PaxReaderReason.SIZE, sound.copyOf(PaxReaderLimits().bytes + BLOCK))
        }
    },
    // Beyond the megabyte that an array may have, first by a little and then by far. The large file is sparse on disk.
    "large" to {
        val array = PaxReaderLimits().bytes
        for (pair in listOf(z9x, rs30)) {
            val (near, far) = listOf(array + 1L, 64L * array + 5).map { size ->
                val mark = "neutral".encodeToByteArray()
                sample(pair, NeutralBytes(size, listOf(0L to mark, size - mark.size to mark))).run {
                    val image = long()
                    val sound = request(image)
                    // The expected digest is the generator's.
                    check(expect(sound).run { imageSha256 == image.sha256() && uuid == DECLARED && epochSeconds == EPOCH })
                    val claim = LargeFile.open(sound.candidate!!).use { PackHandoff.readback(it, "system") }
                    expect(sound.copy(packing = sound.packing!!.copy(readback = claim)))
                    expect(request(long(uuid = OTHER)), UUID, detail = "read=$OTHER")
                    expect(request(long { NeutralBytes(size, it.parts + (size / 2 to byteArrayOf(1))) }), READBACK_DIFFERS)
                    // One block more than declared is SIZE, one block less is SUPERBLOCK: the parser looks for too few first.
                    fun cut(size: Long) = NeutralBytes(size, image.slice(0, size))
                    expect(request(cut(image.size + BLOCK)), NO_READBACK, UNREADABLE, detail = PaxReaderReason.SIZE.name)
                    expect(request(cut(image.size - BLOCK)), NO_READBACK, UNREADABLE, detail = PaxReaderReason.SUPERBLOCK.name)
                    expect(request(cut(image.size - 1)), NO_READBACK, UNREADABLE, detail = PaxReaderReason.SIZE.name)
                    // Another image of the same length takes the name between this reading and the one of DeviceProof.
                    val other = long(uuid = OTHER)
                    val last = Watched(sound.candidate).also { expect(sound.copy(candidate = it.path)) }.looks - 2
                    fun swapped(records: Request, vararg reasons: Enum<*>) {
                        val name = file(image)
                        val swap = Watched(name) { if (it == last) Files.move(file(other), name, REPLACE_EXISTING) }
                        check(expect(records.copy(candidate = swap.path), *reasons).run { uuid == DECLARED && imageSha256 == other.sha256() })
                    }
                    swapped(sound, IMAGE_SHA, IMAGE_SHA)
                    // All records are of the image that is there in the end. Only the digest of this reading tells.
                    swapped(request(other), READBACK_DIFFERS)
                    allocated { expect(sound) } to image.size
                }
            }
            println("  allocated ${near.first} for ${near.second} bytes, ${far.first} for ${far.second}")
            // Everything that one check ever allocates is less than the image, and 63 MiB more of image add next to nothing.
            check(near.second > array && far.first < far.second / 2 && far.first - near.first < array / 4)
        }
    },
    // What the length no longer hides and the parser still refuses: more nodes than it takes, and any compression.
    "limits" to {
        sample(rs30, NeutralBytes(PaxReaderLimits().bytes + 1L, emptyList())).run {
            val image = long().array()
            val root = 32 * ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).getShort(SUPER + 0x0e)
            val nodes = PaxReaderLimits().inodes + 1
            fun refused(reason: PaxReaderReason, at: Int, vararg bytes: Byte) =
                expect(request(patched(image, at, *bytes)), NO_READBACK, UNREADABLE, detail = reason.name)
            refused(PaxReaderReason.LIMIT, SUPER + 0x10, nodes.toByte(), (nodes shr 8).toByte())
            refused(PaxReaderReason.SUPERBLOCK, SUPER + 0x50, 1) // LZ4 with the padding of every current packer
            for (layout in listOf(1, 3)) refused(PaxReaderReason.INODE_FORMAT, root, (layout shl 1).toByte()) // both compressed layouts
        }
    },
    // One change after every single look of the reader at its file. Its reading ends with the last one.
    "changed" to {
        sample().run {
            val sound = image()
            val other = image(uuid = OTHER)
            val packed = request(sound, report(sound))
            val file = packed.candidate!!
            val spare = file.resolveSibling("spare")
            val whole = Watched(file)
            expect(packed.copy(candidate = whole.path))
            check(whole.opened == 1) { "opened ${whole.opened} times" }
            val last = whole.looks - 2 // DeviceProof looks before and after a reading of its own
            fun change(look: Int, vararg reasons: Enum<*>, detail: String? = null, action: () -> Unit): DeviceJoinReport {
                Files.write(file, sound)
                val watched = Watched(file) { if (it == look) action() }
                return expect(packed.copy(candidate = watched.path), *reasons, detail = detail, quiet = look in 2 until last).also {
                    check(watched.opened == 1 && (it.uuid == null) == (UNREADABLE in reasons)) { "look $look: ${it.summary()}" }
                }
            }
            val unread = arrayOf<Enum<*>>(NO_READBACK, UNREADABLE, REPORT_DIFFERS)
            val unlike = arrayOf<Enum<*>>(IMAGE_SHA, NO_READBACK, IMAGE_SHA, UNREADABLE, REPORT_DIFFERS)
            for (look in 1 until last) {
                // The right bytes again, in place and as a new file: DeviceProof alone finds nothing wrong with either.
                change(look, *unread, detail = LargeFileReason.CHANGED.name) { rewrite(file, sound) }
                change(look, *unread, detail = LargeFileReason.CHANGED.name) { Files.move(Files.write(spare, sound), file, REPLACE_EXISTING) }
                change(look, *unlike, detail = LargeFileReason.CHANGED.name) { rewrite(file, other) }
                change(look, *unlike) { FileChannel.open(file, WRITE).use { it.truncate(BLOCK.toLong()) } }.run {
                    check(findings.first().detail in listOf(LargeFileReason.CHANGED.name, LargeFileReason.TRUNCATED.name)) { summary() }
                }
                // After the first look the file is not open yet: then it is simply missing, as in the case of that name.
                if (look > 1) change(look, NO_CANDIDATE, *unread, detail = LargeFileReason.CHANGED.name) { Files.delete(file) }
            }
            // Between the two readings, and then during the second one, where DeviceProof has to notice.
            change(last) { rewrite(file, sound) }
            change(last, IMAGE_SHA, IMAGE_SHA) { rewrite(file, other) }
            change(last + 1, CANDIDATE_UNUSABLE, detail = "changed while read") { rewrite(file, sound) }
            println("  up to 5 changes after each of ${last - 1} looks, 3 later ones")
        }
    },
    // The names that DeviceProof refuses are no longer followed here either. A second name of the file itself is.
    "names" to {
        sample().run {
            val image = image()
            val all = request(image, report(image))
            val file = all.candidate!!
            val here = Files.createSymbolicLink(file.resolveSibling("here"), file.parent)
            for (name in listOf(here.resolve(file.fileName), file.parent.resolve("tree/../${file.fileName}"), file.fileName)) {
                expect(all.copy(candidate = name), if (name.isAbsolute) CANDIDATE_UNUSABLE else NO_CANDIDATE, NO_READBACK, REPORT_DIFFERS)
            }
            expect(all.copy(candidate = Files.createLink(file.resolveSibling("second"), file)), CANDIDATE_UNUSABLE)
        }
    },
)

/** Arguments: registry.toml, an existing private directory, then "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 3) { "registry, directory and selection required" }
    val names = if (args[2] == "all") cases.keys.toList() else args[2].split(',')
    require(names.all { it in cases } && names.distinct().size == names.size) { "unknown or repeated case" }
    val lab = Lab(PackChainTables(Path.of(args[0])), Path.of(args[1]).toRealPath())
    val passed = mutableListOf<String>()
    for (name in names) {
        println("RUN $name")
        cases.getValue(name)(lab)
        passed += name
    }
    println("DEVICEJOIN ${names.size}/${cases.size} refusals=${lab.refusals} neutral images written by the test, no candidate")
    GateReceipt.asked()?.write(cases.keys, passed)
}
