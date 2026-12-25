// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.util.HexFormat
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.createPrivateDirectory
import org.lumen.imageplan.createPrivateFile
import org.lumen.imageplan.inputreceipt.InventoryOrigin
import org.lumen.imageplan.packchain.PackAdmitted
import org.lumen.imageplan.packchain.PackHandoff
import org.lumen.imageplan.packinputs.PackInputsIssue.*
import org.lumen.imageplan.packread.PackReadCompare.Capability
import org.lumen.imageplan.packwire.PackContainer
import org.lumen.imageplan.systemlayer.LayerChange
import org.lumen.imageplan.systemlayer.LayerState
import org.lumen.tracks.ext4reader.BaseTree
import org.lumen.tracks.ext4reader.Ext4Census
import org.lumen.tracks.ext4reader.Ext4Refusal
import org.lumen.tracks.imageanswers.AnswerRow as Row
import org.lumen.tracks.imageanswers.ImageAnswer

/**
 * Makes the delivery of one pair for the archive task: tree/ and documents/. The apps come from the finished packages, everything around them from the tree of the
 * base, and the records say what both have to be. The files, removals and edits of the system layer come on top of the base, after the census has accepted it.
 * A delivery is local and unsigned. It is no image and no permission to install, sign or release.
 */
internal object PackStage {
    const val TREE_NAME = "tree"
    const val DOCUMENTS_NAME = "documents"
    /** What was put together from what, for whoever reads the archive later. No permission either. */
    const val SUMMARY_NAME = "stage.tsv"
    /** What is otherwise than the reviewed state of the pair, path by path. */
    const val DIFFERENCE_NAME = "differences.tsv"
    /** Every file that decided the tree, with its SHA-256. */
    const val FILES_NAME = "files.tsv"

    /** [destination] is a new directory in a real one and appears complete or not at all. */
    fun stage(sources: PackSources, destination: Path): PackAdmitted {
        demand(destination.isAbsolute && destination.normalize() == destination && destination.parent != null &&
            Files.isDirectory(destination.parent, NOFOLLOW_LINKS) && destination.parent.toRealPath() == destination.parent && Files.notExists(destination, NOFOLLOW_LINKS), DESTINATION, "a new directory in a real one is needed")
        val places = sources.places
        demand(listOf(places.records, sources.order.packages, places.tree).none { destination.startsWith(it) }, DESTINATION, "lies in an input")
        val records = sources.records
        sources.layer // every file of it is there before anything is copied

        val staging = Files.createTempDirectory(destination.parent, ".${destination.fileName}.packstage-") // for its owner only
        try {
            val result = createPrivateDirectory(staging.resolve("result"))
            val asked = checkNotNull(sources.ask(first = true) { packed ->
                val tree = result.resolve(TREE_NAME)
                Files.setPosixFilePermissions(createPrivateDirectory(tree), DIRECTORY_MODE)
                packed.packages.tree().prepare(tree.resolve(records.root.prefix))
                copy(places.tree.resolve(BaseTree.TREE_NAME), records.nodes, tree, packed.inputs.apps.keys, packed.change)
                val (route, request) = packed.inputs.route(places.image)
                route.admit(request, tree, packed.packages)
            })
            val admitted = asked.delivered
            val exported = PackHandoff.export(admitted, result.resolve(DOCUMENTS_NAME), PackContainer.entries.single { it.fs == sources.layout.declaration.profile.capabilities.fs })
            check(exported.leftover == null) { "documents of a new directory left something behind" }
            fun put(name: String, text: String) = createPrivateFile(result.resolve(name)).use { it.write(text.encodeToByteArray()) }
            put(DIFFERENCE_NAME, asked.difference.rows.joinToString("") { "$it\n" })
            put(FILES_NAME, (sources.files() + asked.signed?.files.orEmpty()).joinToString("") { (file, sha256) -> "$file\t$sha256\n" })
            put(SUMMARY_NAME, summary(sources, asked, exported.sha256ByName))
            // Everything that can still fail comes before the result is in its place.
            demand(Files.notExists(destination, NOFOLLOW_LINKS), DESTINATION, "occupied meanwhile")
            Files.move(result, destination, ATOMIC_MOVE)
            Files.delete(staging)
            return admitted
        } catch (failure: Throwable) {
            try { discard(staging) } catch (second: Exception) { failure.addSuppressed(second) }
            throw failure
        }
    }

    /**
     * The census is what the finished image says about itself. It is no record and proves nothing about a build, but records
     * that describe another image, or this one wrongly, differ from it in a path, a content, an owner, a label or a capability.
     */
    fun census(document: Path, records: PackRecords) {
        demand(Files.isRegularFile(document, NOFOLLOW_LINKS) && Files.size(document) <= PackTable.MAX_BYTES, CENSUS, "of the base tree is missing or too long")
        val census = try {
            Ext4Census.decode(Files.newInputStream(document, NOFOLLOW_LINKS).use(InputStream::readAllBytes))
        } catch (e: Ext4Refusal) {
            throw PackInputsRefused(CENSUS, "of the base tree: ${e.message}")
        }
        demand(census.imageSha256 == records.subject.imageSha256, CENSUS_IMAGE, "of the base tree is about another image than the records")
        val seen = census.nodes.associateBy { it.path }
        for ((index, entry) in records.nodes.withIndex()) {
            val (path, node, mask) = entry
            val found = seen[path]
            demand(found != null && found.node == node && mask(found.capability) == mask, CENSUS_NODE, "inventory.tsv line ${index + 2} differs from the image", path)
        }
        demand(seen.size == records.nodes.size, CENSUS_NODE, "the image has a node that inventory.tsv does not name",
            (seen.keys - records.nodes.map { it.path }.toSet()).firstOrNull())
    }

    /** The mask that stands for these bytes, or null if a mask alone could not repeat them: another version, no effective bit or an inheritable set. */
    private fun mask(capability: Capability): ULong? = when (capability) {
        Capability.Absent -> 0uL
        is Capability.Raw -> {
            val bytes = HexFormat.of().parseHex(capability.hex)
            fun word(at: Int) = (0..3).fold(0uL) { all, i -> all or ((bytes[at + i].toULong() and 0xffuL) shl (8 * i)) }
            (word(4) or (word(12) shl 32)).takeIf { bytes.size == 20 && word(0) == 0x02000001uL && word(8) == 0uL && word(16) == 0uL && it != 0uL }
        }
    }

    /**
     * Adds the base around the apps that [tree] already has. All of [source] is compared with the names, kinds, lengths and link
     * targets of [nodes] before the first byte is written, and every content while it is read. No link is followed on either side.
     * What a layer takes away or writes anew still has to be the recorded one. Its own nodes come last, a directory before its files.
     */
    private fun copy(source: Path, nodes: List<PackNode>, tree: Path, apps: Set<String>, change: LayerChange) {
        demand(source.isAbsolute && Files.isDirectory(source, NOFOLLOW_LINKS) && source.toRealPath() == source, TREE_MISSING, "the base tree is not a directory")
        val left = nodes.associateTo(mutableMapOf()) { it.path to it.node }
        Files.walk(source).use { paths -> // does not follow links
            for (path in paths) {
                val name = source.relativize(path).toString()
                val node = left.remove(name) ?: throw PackInputsRefused(TREE_EXTRA, "the base tree has something that inventory.tsv does not name", name)
                same(path, name, node)
            }
        }
        demand(left.isEmpty(), TREE_MISSING, "the base tree lacks ${left.size} nodes of inventory.tsv", left.keys.firstOrNull())
        val after = change.after
        for ((path, node) in nodes) {
            val target = tree.resolve(path)
            val kept = path !in after || after[path]?.payload == node.payload
            when (val payload = node.payload) {
                Payload.Directory -> if (kept && Files.notExists(target, NOFOLLOW_LINKS)) {
                    createPrivateDirectory(target)
                    Files.setPosixFilePermissions(target, DIRECTORY_MODE)
                }
                // An app or a layer replaces this file or takes it away. Its content still has to be the recorded one.
                is Payload.Regular -> if (path in apps || !kept) stream(source.resolve(path), path, payload, OutputStream.nullOutputStream()) else {
                    createPrivateFile(target).use { stream(source.resolve(path), path, payload, it) }
                    Files.setPosixFilePermissions(target, FILE_MODE)
                }
                is Payload.Symlink -> if (kept) Files.createSymbolicLink(target, Path.of(payload.target))
            }
        }
        val before = nodes.associate { it.path to it.node.payload }
        for ((path, node) in after) if (node != null && node.payload != before[path]) {
            val target = tree.resolve(path)
            if (node.payload == Payload.Directory) createPrivateDirectory(target) else createPrivateFile(target).use(change.contents.getValue(path)::writeTo)
            Files.setPosixFilePermissions(target, if (node.payload == Payload.Directory) DIRECTORY_MODE else FILE_MODE)
        }
    }

    private fun same(path: Path, name: String, node: Node) {
        val seen = Files.readAttributes(path, "unix:isDirectory,isRegularFile,isSymbolicLink,nlink,size", NOFOLLOW_LINKS)
        val payload = node.payload
        demand(when (payload) {
            Payload.Directory -> seen["isDirectory"]
            is Payload.Regular -> seen["isRegularFile"]
            is Payload.Symlink -> seen["isSymbolicLink"]
        } == true, TREE_KIND, "the base tree has another kind of node than inventory.tsv", name)
        if (payload != Payload.Directory) demand(seen["nlink"] == 1, TREE_HARD_LINK, "a node of the base tree has a second name", name)
        if (payload is Payload.Regular) demand(seen["size"] == payload.length, TREE_CONTENT, "a file of the base tree has another length", name)
        // Java drops a repeated or final slash, so a target of that form could not be written unchanged.
        if (payload is Payload.Symlink) demand(Files.readSymbolicLink(path).toString() == payload.target &&
            Path.of(payload.target).toString() == payload.target, TREE_TARGET, "a link of the base tree has another target", name)
    }

    private fun stream(file: Path, name: String, payload: Payload.Regular, out: OutputStream) {
        val sha = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1 shl 16)
        var length = 0L
        Files.newInputStream(file, NOFOLLOW_LINKS).use { input ->
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                length += count
                demand(length <= payload.length, TREE_CONTENT, "a file of the base tree became longer", name)
                sha.update(buffer, 0, count)
                out.write(buffer, 0, count)
            }
        }
        demand(length == payload.length && HexFormat.of().formatHex(sha.digest()) == payload.sha256, TREE_CONTENT, "a file of the base tree has another content", name)
    }

    /** Says apart what was compared with a document of the build or with the base, and what is only recorded. */
    private fun summary(sources: PackSources, asked: PackAnswers<PackAdmitted>, documents: Map<String, String>): String {
        val records = sources.records
        val input = asked.delivered.apps.input
        val (inputs, ground) = asked.inputs to asked.ground
        val covered = checkNotNull(asked.covered)
        val restored = records.base.restored
        val difference = asked.difference
        val rows = listOf(Row.PACK_STAGE.row(1), Row.PAIR.row(input.subject.model, input.subject.stock), Row.IMAGE.row(input.subject.imageSha256),
            Row.SOURCE.row(input.subject.sourceId), Row.SOURCES.row(input.revisionId), Row.ORIGIN.row(input.origin.name), Row.COMMIT.row(sources.order.commit ?: Row.NONE),
            Row.REVIEW.row(if (difference.same) Row.SAME else if (difference.review == null) Row.NONE else Row.OTHER, difference.paths.size, difference.columns.joinToString(",").ifEmpty { Row.NONE }, difference.review?.state ?: Row.NONE),
            Row.AUTHORIZATION.row(Row.NOT_GRANTED)) + listOfNotNull(sources.release?.let { Row.RELEASE_CANDIDATE.row(it.decision) }) + listOf(
            Row.NODES.row(inputs.final.size), Row.APPS.row(inputs.apps.size), Row.DIRECTORIES.row(inputs.directories.size),
            (if (restored == null) Row.BUILD_LIST else Row.RESTORED_LIST).row(covered.sha256), Row.LISTED_FILES.row(covered.files), Row.LISTED_LINKS.row(covered.links),
            Row.FILES_WITH_OWN_EVIDENCE.row(covered.named), Row.AS_RECORDED.row(if (restored == null) RECORDED else RESTORED), Row.RULES_LIKE_ALL_BESIDE.row(ground.same),
            Row.RULES_LIKE_ONE_KIND_BESIDE.row(ground.mixed.size), Row.RULES_WITH_NOTHING_BESIDE.row(ground.none)) + asked.layer + sources.rows() +
            (asked.signed?.let(::signed) ?: sources.layer.plan.left.filter { it.state == LayerState.KEY }.map { Row.UNSIGNED.row(it.what) }) +
            restored?.run { listOf(Row.RESTORED_BY_DECISION.row(decision), Row.RESTORED_NAMES_OF_THE_RUN.row(names.size)) + counts.map { Row.RESTORED_GROUND.row(it.key.word, it.value) } +
                missing.toSortedMap().map { Row.RESTORED_WITHOUT.row(it.key, it.value) } }.orEmpty() +
            ground.mixed.toSortedMap().map { (path, it) -> Row.RULE_LIKE_ONE_KIND_BESIDE.row(path, it.mode, "${it.uid}", "${it.gid}", it.label!!) } +
            records.base.sha256ByName.toSortedMap().map { Row.RECORD.row(it.key, it.value) } +
            documents.toSortedMap().map { Row.DOCUMENT.row(it.key, it.value) }
        return ImageAnswer(rows).text()
    }

    /** The receipt of the signature: which order was answered, whose certificates came out, and every path with its file before and after. */
    private fun signed(signed: PackSigned) = listOf(Row.SIGNED.row(signed.table, signed.order.sha256)) + signed.order.certificates.map { Row.SIGNED_BY.row(it.key, it.value.sha256) } + signed.paths.map { (path, before, after) -> Row.SIGNED_FILE.row(path, before, after) }

    internal fun discard(root: Path) = Files.walk(root).use { paths -> paths.toList().asReversed().forEach(Files::delete) }

    private const val RECORDED = "modes, owners, labels, capabilities and the other links were not compared with a document of the build"
    private const val RESTORED = "the list was made again after the build and is no record of it, modes, owners, labels, capabilities and the other links were not compared with a document of the build"
    private val DIRECTORY_MODE = PosixFilePermissions.fromString("rwxr-xr-x")
    private val FILE_MODE = PosixFilePermissions.fromString("rw-r--r--")
}

/** Arguments: module directory, order, pair and the directory to create. */
fun main(args: Array<String>) {
    require(args.size == 4) { "BLOCKED: module, order, pair and destination required" }
    val start = System.nanoTime()
    val (module, pair) = Path.of(args[0]) to args[2]
    val sources = PackSources(module, PackOrder.read(module, Path.of(args[1])), pair)
    demand(sources.release == null || sources.order.signed != null, RELEASE, "an image with the version ${sources.order.version} is only finished with its signed files. ./gradlew signOrder makes the order for them, and -PsignedFiles=<directory> names what came back")
    val admitted = PackStage.stage(sources, Path.of(args[3]))
    val nodes = checkNotNull(admitted.checked.tree.checked.tree).entries.map { it.node.payload }
    println("IMAGE STAGE $pair nodes=${nodes.size} files=${nodes.count { it is Payload.Regular }} links=${nodes.count { it is Payload.Symlink }} " +
        "apps=${admitted.layout.entries.size} ms=${(System.nanoTime() - start) / 1_000_000}")
    admitted.apps.input.origin.let { origin ->
        if (origin != InventoryOrigin.BUILD_STAGE) println("IMAGE STAGE $pair base=$origin, ${if (origin == InventoryOrigin.SELF_BUILD) "a base of your own" else "the list of its build is lost and was made again"}")
    }
}
