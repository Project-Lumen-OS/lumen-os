// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.baserecords

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.attribute.PosixFilePermissions
import java.util.HexFormat
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.baserecords.BaseIssue.*
import org.lumen.imageplan.createPrivateFile
import org.lumen.imageplan.digest
import org.lumen.imageplan.ext4reader.BaseTree
import org.lumen.imageplan.ext4reader.Ext4Census
import org.lumen.imageplan.ext4reader.Ext4Limits
import org.lumen.imageplan.ext4reader.Ext4Reader
import org.lumen.imageplan.inputreceipt.InventoryOrigin
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.packinputs.PackBase
import org.lumen.imageplan.packinputs.PackBuildList
import org.lumen.imageplan.packread.PackReadCompare.Capability
import org.lumen.imageplan.paxreader.PaxReaderFile
import org.lumen.imageplan.selfbuild.SelfBase
import org.lumen.imageplan.systemlayer.LayerGround
import org.lumen.imageplan.systemlayer.LayerTables
import paxstream.PaxStreamDocuments

/**
 * The records of one Android base, made from the directory of its finished build. Every column of the inventory is compared with a
 * record apart from the image, and provenance.tsv says which one. A record that is missing, that is of another run or that differs is
 * a refusal. Android keeps no record of modes, owners, labels and capabilities, so the
 * staged tree is packed again here with the tools of the build, and both images are compared: see BasePacking and SecondPacking.
 *
 *     inventory.tsv, sources.tsv, origin.tsv, capabilities.tsv     as PackBase reads them
 *     provenance.tsv                 columns, nodes, the record behind them, its SHA-256 and what it shows
 *     ninja-rows.tsv                 the rows of .ninja_log that it is about
 *
 * [recorded] is the row of bases.tsv. If the build made that very image, these are the records for bases/<name> of the module. An Android build does not repeat byte for byte, so
 * for anybody else it is a base of his own in the place of that one: then base.tsv names it, and system.img and installed-files.json come along, so that the directory is all
 * that an image needs. Nothing here is a permission to package.
 */
internal class BaseRecords(private val build: BaseBuild, recorded: LayerGround, sourceText: Path, private val destination: Path) {
    private class Proof(val columns: String, val nodes: Int?, val record: String, val sha256: String, val shows: String)

    private val source = BaseBuild.small(sourceText)
    private val sourceId = digest(source)
    private val proofs = mutableListOf<Proof>()
    private val rowsText = build.rows.joinToString("") { it.text + "\n" }
    val image: String
    val census: Ext4Census
    val packing: PackingFacts
    val secondSha256: String
    private val sources: List<Pair<String, String>>
    /** Null if the build made the recorded image. */
    val own: SelfBase?
    val pin: LayerGround

    /** Everything that can be asked before is asked before the staged tree is packed again, which takes minutes. */
    init {
        demand(destination.isAbsolute && destination.normalize() == destination && destination.parent != null && Files.isDirectory(destination.parent, NOFOLLOW_LINKS) &&
            destination.parent.toRealPath() == destination.parent && Files.notExists(destination, NOFOLLOW_LINKS), DESTINATION, "a new directory in a real one is needed")
        demand(!destination.startsWith(build.root), DESTINATION, "lies in the build")
        build.requireOneRun()
        // BASE_INFO.txt is what the build script wrote about its result.
        val pinned = build.pinned()
        own = if (pinned.first == recorded.image) null else SelfBase.of(recorded, pinned.first, pinned.second, build.stagedSystem)
        pin = own?.ground ?: recorded
        demand(pinned.second == pin.source, SOURCE_KEY, "BASE_INFO.txt has another source key than bases.tsv has for ${pin.name}")
        demand(pinned.second == sourceId, SOURCE_KEY, "the text of the sources has another digest than the source key of BASE_INFO.txt")
        sources = parts()
        LargeFile.open(build.image).use { file ->
            image = file.sha256()
            demand(image == pin.image, IMAGE_DIFFERENT, "system.img is not the image of BASE_INFO.txt")
            demand(BaseBuild.sha256(build.packed) == image, IMAGE_DIFFERENT, "system.img is not a copy of the image that the packer wrote")
            census = census(file, image)
            demand(census.uuid == BaseBuild.uuid(build.fingerprint), UUID_DIFFERENT, "the UUID of the image does not follow from the fingerprint of system_image_info.txt")
            identity()
            listed()
            staged()
            demand(Files.getFileStore(destination.parent).usableSpace > ROOM * file.size, DESTINATION, "no room for another image and a copy of the tree")
            val work = Files.createTempDirectory(destination.parent, ".${destination.fileName}.baserecords-")
            try {
                LargeFile.open(BasePacking.pack(build, work)).use { second ->
                    secondSha256 = second.sha256()
                    packing = SecondPacking.compare(file, census, second, census(second, secondSha256))
                }
            } finally {
                discard(work)
            }
        }
        // The packer had no reason to write in the build. If it did, the records above are no longer what was compared.
        build.requireOneRun()
        demand(build.staged().keys == census.nodes.map { it.path }.toSet() - LOST, STAGE_KIND, "the staged tree changed while it was packed again")
        attributes()
        run()
    }

    private fun identity() {
        val property = "ro.system.build.fingerprint=${build.fingerprint}"
        val properties = build.stagedSystem.resolve("build.prop")
        demand(Files.isRegularFile(properties, NOFOLLOW_LINKS) && Files.isReadable(properties), MISSING, "build.prop of the staged tree")
        demand(BaseBuild.small(properties).lineSequence().count { it == property } == 1, IDENTITY, "build.prop has another fingerprint than system_image_info.txt")
    }

    private fun census(file: LargeFile, sha256: String) = Ext4Reader(PaxReaderFile(file), Ext4Limits()).let { BaseTree.census(it, it.read(), sha256, file.size) }

    /** Every file and link of the image is a row of one of the two lists, with its content, and no row is left over. */
    private fun listed() {
        val lists = listOf(build.systemList to "", build.rootList to "root/").map { (path, above) ->
            val name = path.fileName.toString()
            val list = PackBuildList.read(path, BaseBuild.sha256(path))
            Triple(name, list, list.rows.associateByTo(mutableMapOf()) { row ->
                demand(row.name.startsWith("/" + above.ifEmpty { "system/" }), LIST_EXTRA, "$name line ${row.line} is not below its directory", row.name)
                row.name.removePrefix("/").removePrefix(above)
            })
        }
        val counts = Array(2) { IntArray(2) }
        for ((path, node, _, _, names) in census.nodes) {
            val index = if (path.startsWith("system/")) 0 else 1
            val (name, _, left) = lists[index]
            val row = left.remove(path)
            when (val payload = node.payload) {
                Payload.Directory -> demand(row == null, LIST_KIND, "$name line ${row?.line} is a directory in the image", path)
                is Payload.Regular -> {
                    demand(row != null, LIST_LACKS, "$name has no row for a file of the image", path)
                    demand(row!!.size == payload.length && row.sha256 == payload.sha256, LIST_FILE, "$name line ${row.line} has another content than the image", path)
                    demand(names == 1, LIST_KIND, "a file of the image has a second name", path)
                    counts[index][0]++
                }
                is Payload.Symlink -> {
                    demand(row != null, LIST_LACKS, "$name has no row for a link of the image", path)
                    demand(row!!.sha256 == digest(payload.target), LIST_LINK, "$name line ${row.line} is not the target of the link in the image", path)
                    counts[index][1]++
                }
            }
        }
        for ((index, entry) in lists.withIndex()) {
            val (name, list, left) = entry
            left.values.firstOrNull()?.let { throw BaseRefused(LIST_EXTRA, "$name line ${it.line} is not in the image", it.name) }
            val (files, links) = counts[index]
            proofs += Proof("size sha256", files, name, list.sha256, "every file ${if (index == 0) "below" else "beside"} the system directory, written before the image")
            proofs += Proof("target", links, name, list.sha256, "the digest of the target of every link there")
        }
    }

    /** The image has the names and kinds of the staged tree and one directory more, which mke2fs makes. */
    private fun staged() {
        val left = build.staged().toMutableMap()
        for ((path, node) in census.nodes) {
            if (path == LOST) continue
            val found = left.remove(path) ?: throw BaseRefused(STAGE_LACKS, "the staged tree lacks a node of the image", path)
            demand(found.type == type(node.payload), STAGE_KIND, "the staged tree has another kind of node than the image", path)
            when (val payload = node.payload) {
                Payload.Directory -> {}
                is Payload.Regular -> demand(found.size == payload.length, STAGE_SIZE, "a staged file has another length than in the image", path)
                is Payload.Symlink -> demand(found.target == payload.target, STAGE_TARGET, "a staged link has another target than in the image", path)
            }
        }
        left.keys.minOrNull()?.let { throw BaseRefused(STAGE_EXTRA, "the image lacks a node of the staged tree", it) }
        val made = census.nodes.count { it.path == LOST }
        proofs += Proof("path type", census.nodes.size - made, "system and root", "-", "the staged tree has the same names and kinds, nothing in it is newer than the image")
        if (made == 1) proofs += Proof("path type", 1, "host/linux-x86/bin/mke2fs", BaseBuild.sha256(build.tools.getValue("mke2fs")), "$LOST, which this program adds to every file system")
    }

    private fun attributes() {
        proofs += Proof("mode uid gid label capability", census.nodes.size, "second packing", secondSha256,
            "the staged tree packed again with the tools below while these records were made: equal in every node, and ${packing.bytes} different bytes in ${packing.fields} fields, all of them times. It is not kept, the same task makes one with other times again")
        proofs += Proof("label", census.nodes.size, build.root.relativize(build.contexts).toString(), BaseBuild.sha256(build.contexts), "the labels that the packer was told to use")
    }

    private fun run() {
        proofs += Proof("run", null, ".ninja_log", digest(rowsText), "the list and the image come from one run, the list first, and are still the files of their rows")
        proofs += Proof("run", null, "system_image_info.txt", BaseBuild.sha256(build.info), "written while the image was made; the UUID of the image follows from its fingerprint ${build.fingerprint}")
        proofs += Proof("image", null, "BASE_INFO.txt", BaseBuild.sha256(build.pin), "the SHA-256 of the image and its source key, ${packing.tail} bytes behind the file system end with a footer about it")
        for ((name, path) in build.tools) proofs += Proof("tool", null, "host/linux-x86/bin/$name", BaseBuild.sha256(path), "a tool of this build that packs the image")
        proofs += Proof("source", null, "text of the source key", sourceId, "the manifest, the build container, the patches and the settings; that they lead to this image was not tried")
    }

    /** The parts of the source key as the records name them. The settings of the build are in the key and are no part. */
    private fun parts(): List<Pair<String, String>> {
        demand(source.endsWith("\n"), SOURCE_FORM, "the text of the sources has no last line end")
        val parts = source.dropLast(1).split('\n').mapIndexedNotNull { index, line ->
            val cells = line.split(' ')
            val part = when {
                cells[0] == "base" && '=' in line -> return@mapIndexedNotNull null
                cells.size == 2 && cells[0] in setOf("manifest", "dockerfile") -> cells[0] to cells[1]
                cells.size == 3 && cells[0] == "patch" && patch.matches(cells[1]) -> "patch/${cells[1]}" to cells[2]
                else -> null
            }
            demand(part != null && sha.matches(part.second), SOURCE_FORM, "line ${index + 1} of the text of the sources")
            part
        }.sortedBy { it.first }
        demand(parts.map { it.first }.let { it.distinct().size == it.size && it.containsAll(listOf("manifest", "dockerfile")) }, SOURCE_FORM, "the text of the sources has a part twice or lacks one")
        return parts
    }

    private fun inventory() = table(listOf("path", "type", "mode", "uid", "gid", "label", "capability", "size", "sha256", "target"), census.nodes.map { (path, node, capability) ->
        val payload = node.payload
        val a = node.attributes
        demand(path.isEmpty() || PackBase.path.matches(path) && PackBase.direct(path), FORM, "a path that the records cannot carry", path)
        demand(payload !is Payload.Symlink || PaxStreamDocuments.target.matches(payload.target), FORM, "a target that the records cannot carry", path)
        demand(a.label != null, LABEL, "a node without a label", path)
        listOf(path.ifEmpty { "." }, type(payload), a.mode, a.uid, a.gid, a.label, mask(path, capability), (payload as? Payload.Regular)?.length ?: "-",
            (payload as? Payload.Regular)?.sha256 ?: "-", (payload as? Payload.Symlink)?.target ?: "-")
    })

    /** The permitted set, if revision 2 with the effective bit and without an inheritable set is all there is. */
    private fun mask(path: String, capability: Capability): String = when (capability) {
        Capability.Absent -> "0x0"
        is Capability.Raw -> {
            val bytes = HexFormat.of().parseHex(capability.hex)
            fun word(at: Int) = (0..3).fold(0uL) { all, i -> all or ((bytes[at + i].toULong() and 0xffuL) shl (8 * i)) }
            demand(bytes.size == 20 && word(0) == 0x02000001uL && word(8) == 0uL && word(16) == 0uL, CAPABILITY, "a capability that a mask alone cannot say", path)
            "0x" + (word(4) or (word(12) shl 32)).toString(16)
        }
    }

    private fun origin(documents: Map<String, String>): String {
        fun of(record: String) = proofs.first { it.record == record }.sha256
        val rows = listOf(
            listOf(PackBase.INVENTORY, documents.getValue("inventory.tsv"), "inventory.tsv, whose columns were compared with the records below"),
            listOf(PackBase.SOURCES, digest(sources.joinToString("") { "${it.first}\t${it.second}\n" }), "the ${sources.size} source parts of the build"),
            listOf("build-list", of("installed-files.json"), "installed-files.json: size and SHA-256 of every file and the target of every link below the system directory, written by the build before it packed the image"),
            listOf("build/installed-files-root.json", of("installed-files-root.json"), "the same for the files and links beside the system directory"),
            listOf("build/ninja-rows.tsv", of(".ninja_log"), "rows of .ninja_log: the list and the image come from one run, the list first"),
            listOf("build/second-packing", secondSha256, "modes, owners, labels and capabilities of all nodes: the staged tree packed again with the tools of the same build, different only in times"),
            listOf("build/system_image_info.txt", of("system_image_info.txt"), "what the packer was told"),
            listOf("derived/provenance.tsv", documents.getValue("provenance.tsv"), "which record stands behind which column")) +
            census.nodes.filter { !it.path.startsWith("system/") }.mapNotNull { (path, node) -> (node.payload as? Payload.Regular)?.let { listOf("file/$path", it.sha256, "a file beside the system directory, as installed-files-root.json has it") } }
        return table(listOf("name", "sha256", "proves"), listOf(listOf((if (own == null) InventoryOrigin.BUILD_STAGE else InventoryOrigin.SELF_BUILD).name, "-", "-")) + rows.sortedBy { it.first() })
    }

    private fun capabilities() = table(listOf("path", "permitted", "source"), census.nodes.filter { it.capability != Capability.Absent }.map { listOf(it.path, mask(it.path, it.capability), "found in the image and in the second packing") })

    /** The destination appears complete or not at all. */
    fun write() {
        val common = mapOf("inventory.tsv" to inventory(), "sources.tsv" to table(listOf("name", "revision"), sources.map { listOf(it.first, it.second) }), "ninja-rows.tsv" to rowsText,
            "provenance.tsv" to table(listOf("columns", "nodes", "record", "sha256", "shows"), proofs.map { listOf(it.columns, it.nodes ?: "-", it.record, it.sha256, it.shows) }))
        val sums = common.mapValues { digest(it.value) }
        val staging = Files.createTempDirectory(destination.parent, ".${destination.fileName}.baserecords-") // for its owner only
        try {
            fun put(path: Path, text: String) = createPrivateFile(path).use { it.write(text.encodeToByteArray()) }
            for ((name, text) in common + mapOf("origin.tsv" to origin(sums), "capabilities.tsv" to capabilities())) put(staging.resolve(name), text)
            own?.let {
                put(staging.resolve(SelfBase.FILE), it.text)
                Files.copy(build.systemList, staging.resolve(SelfBase.LIST))
                Files.copy(build.image, staging.resolve(SelfBase.IMAGE))
            }
            demand(Files.notExists(destination, NOFOLLOW_LINKS), DESTINATION, "occupied meanwhile")
            Files.move(staging, destination, ATOMIC_MOVE)
        } catch (failure: Throwable) {
            discard(staging)
            throw failure
        }
    }

    private companion object {
        const val LOST = "lost+found"
        /** The image, and what the packer puts together before it writes it. */
        const val ROOM = 2
        /** A copy of the staged tree can have directories that nobody may write in. */
        fun discard(path: Path) {
            if (Files.isDirectory(path, NOFOLLOW_LINKS)) {
                Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"))
                Files.newDirectoryStream(path).use { it.toList() }.forEach(::discard)
            }
            Files.delete(path)
        }
        val patch = Regex("[a-z0-9-]+/[A-Za-z0-9._-]+")
        val sha = Regex("[0-9a-f]{64}")
        fun type(payload: Payload) = when (payload) {
            Payload.Directory -> 'd'
            is Payload.Regular -> 'f'
            is Payload.Symlink -> 'l'
        }
        fun table(header: List<String>, rows: List<List<Any?>>) = (listOf(header) + rows).joinToString("") { it.joinToString("\t", postfix = "\n") }
    }
}

/** The SHA-256 of the image and the source key in BASE_INFO.txt, two lines as the build script writes them. */
internal fun BaseBuild.pinned(): Pair<String, String> {
    val found = Regex("([0-9a-f]{64}) {2}system\\.img\nsource \\S+ ([0-9a-f]{64})\n").matchEntire(BaseBuild.small(pin)) ?: throw BaseRefused(FORM, "BASE_INFO.txt")
    return found.groupValues[1] to found.groupValues[2]
}

/** Arguments: the directory of the module, the name of the base in bases.tsv, the directory of the build, the text of the source key and the directory to create. */
fun main(args: Array<String>) {
    require(args.size == 5) { "BLOCKED: module, base, build, sources and destination required" }
    val start = System.nanoTime()
    val tables = LayerTables.load(Path.of(args[0]).resolve("layer"))
    val recorded = requireNotNull(tables.bases[args[1]]) { "BLOCKED: layer/bases.tsv has no ${args[1]}, only ${tables.bases.keys}" }
    val records = BaseRecords(BaseBuild(Path.of(args[2]), recorded.product), recorded, Path.of(args[3]), Path.of(args[4]))
    records.write()
    println("BASE RECORDS base=${recorded.name} image=${records.image} nodes=${records.census.nodes.size} differentBytes=${records.packing.bytes} ms=${(System.nanoTime() - start) / 1_000_000}")
    println(if (records.own == null) "BASE RECORDS the image is the recorded one of ${recorded.name}. Its records are inventory.tsv, sources.tsv, origin.tsv and capabilities.tsv, for image-plan/bases/${recorded.name}"
        else "BASE RECORDS a base of your own in the place of ${recorded.name}. Give its directory to an image with -Pbase=<directory>" + if (records.pin.source == recorded.source) "" else ". It has other sources than the recorded one, and nobody asks whether it has the same patches")
}
