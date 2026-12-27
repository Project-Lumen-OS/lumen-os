// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxpack

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import org.gradle.api.Task
import org.gradle.api.tasks.TaskProvider
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.gradle.erofs.ErofsProfile
import org.lumen.gradle.erofs.FSCK
import org.lumen.gradle.erofs.LIBLZ4
import org.lumen.gradle.erofs.MKFS
import org.lumen.gradle.erofs.PackagingTarget
import org.lumen.gradle.erofs.PreparedErofsIdentity
import org.lumen.gradle.erofs.ToolFailure
import org.lumen.gradle.erofs.ToolPin
import org.lumen.gradle.erofs.localimage.hostSays
import org.lumen.gradle.erofs.localimage.hostTable
import org.lumen.gradle.erofs.localimage.imageHost
import org.lumen.gradle.erofs.localimage.imageHostTable
import org.lumen.gradle.erofs.localimage.imagePackers
import org.lumen.gradle.erofs.packwire.PackWireEntry
import org.lumen.gradle.erofs.packwire.losses
import org.lumen.gradle.erofs.packwire.registerPackWire
import org.lumen.gradle.erofs.paxprofile.PaxErofsProfile
import org.lumen.gradle.erofs.paxreceipt.registerPaxReceipt
import org.lumen.gradle.erofs.requirePrograms
import org.lumen.gradle.suite.StepEnd
import org.lumen.gradle.suite.buildWitness
import org.lumen.gradle.suite.witnessed
import org.lumen.imageplan.Here
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.packchain.PackChainSample
import org.lumen.imageplan.packchain.PackChainTables
import org.lumen.imageplan.packchain.PackHandoff
import org.lumen.imageplan.packchain.archive
import org.lumen.imageplan.paxreader.NeutralBytes
import org.lumen.imageplan.paxreader.NeutralImage
import org.lumen.imageplan.paxreader.NeutralNode
import org.lumen.imageplan.paxreader.PaxReaderEntry
import org.lumen.imageplan.paxreader.PaxReaderImage
import org.lumen.imageplan.paxreader.PaxReaderProfile
import org.lumen.imageplan.paxreader.PaxReaderType
import org.lumen.imageplan.paxreader.paxReaderChecksum
import org.lumen.imageplan.paxreader.paxReaderTable
import org.lumen.imageplan.paxreader.readPaxReaderImage

// The tasks around the pinned EROFS programs. Neutral trees only, no firmware and no approval. The pinned programs run
// wherever they can show a fault. A stand-in replaces one of them only for a fault that it never has by itself.
internal const val MKFS_SHA = "d770f4cf4d3579da63584972ee1ad6b8da0c008947874dc469ebb1ef6648867d"
internal const val FSCK_SHA = "8bc2596495e8d832cd94008aed4b301b1ec3fe512e430b39e608d5122a609d20"
private const val EPOCH = 946684800L // the one that archive() of PackChain writes
/** The one that the build declares, and any other. */
private const val UUID = "0b7c1d2e-3f40-4a5b-8c6d-7e8f9a0b1c2d"
private const val OTHER_UUID = "00000000-0000-4000-8000-000000000001"
private const val REAL = "/usr/bin/mkfs.erofs"
private const val STALE = "NEUTRAL MARKER OF AN EARLIER RESULT, NOT AN IMAGE\n"

private val LZ4 = ErofsProfile.PAX_LZ4HC_NOINLINE_V1
private val LARGE = ErofsProfile.PAX_LZ4HC_NOINLINE_64K_V1
/** Longer than a block and easy to compress. */
private const val MOST = 2_500_000_000L
private val LONG = mapOf("etc/long.conf" to "a neutral line that is repeated\n".repeat(2000), "etc/longer.conf" to "and another one\n".repeat(9000))

internal fun digest(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
private fun names(directory: Path) = Files.list(directory).use { all -> all.map { "${it.fileName}" }.toList().toSet() }

/** Everything that the neutral chain writes for one model before its image. */
internal class Delivery(val root: Path, val sample: PackChainSample) {
    val documents: Path = root.resolve("documents")
    val archives: Path = root.resolve("archive")
    val tar: Path = archives.resolve("image.tar")
    val plan: Path = root.resolve("plan.txt")
    val report: Path = root.resolve("report.tsv")
    /** The place of the published result. */
    val erofs: Path = root.resolve("erofs")
}

/** The real tasks in one project. Only the producers before them are placeholders, whose files are made by the real code. */
internal class Wired(val delivery: Delivery, val pack: PaxErofsPack) {
    val stages: Path = pack.temporaryDir.toPath().resolve("stages")
    /** What the packer says about itself, which is all that the next step goes by. */
    private val witness = pack.project.buildWitness().get()
    val end: StepEnd? get() = witness.end(pack.path)
    val answers: Map<java.io.File, String> get() = witness.files(pack.path)
}

/** All actions of this task in their order, as Gradle runs them. The last one is its word at the witness. One that ends otherwise ([how]) has no action, and only the question about its key if Gradle has kept its result. */
private fun end(task: TaskProvider<out Task>, how: StepEnd? = StepEnd.RAN) = task.get().let { own ->
    if (how == StepEnd.RAN) for (action in own.actions.toList()) action.execute(own)
    if (how == StepEnd.KEPT) check("witness" in own.inputs.properties)
}

internal class PaxErofsLab(private val tables: PackChainTables, private val scratch: Path) {
    private var serial = 0
    var refusals = 0

    fun fresh(): Path = Files.createDirectory(scratch.resolve("run${serial++}"))

    /** The complete reason: a refusal for anything else is not the one under test. */
    fun refused(reason: String, block: () -> Any?) {
        val error = runCatching(block).exceptionOrNull() ?: error("accepted, expected '$reason'")
        check((error is IllegalArgumentException || error is IllegalStateException) && error.message == reason) { "expected '$reason', got $error" }
        refusals++
        println("  REFUSED $reason")
    }

    /** A small tree without a capability, in which no file is longer than a block. */
    fun chain(model: String = "g0171"): Delivery = delivery(PackChainSample(tables, model, true))

    /** With two capabilities and two files that lz4hc makes shorter, unless [long] is false. */
    fun local(model: String = "eye000", long: Boolean = true, links: Int = 0): Delivery = delivery(PackChainSample(tables, model, true,
        capabilities = mapOf("bin/neutral-ping" to 0xc0uL, "bin/neutral-run" to 0xc0uL), more = if (long) LONG else emptyMap(), moreLinks = (0 until links).associate { "etc/neutral-link-$it" to "../bin/neutral-target-".padEnd(24 + it % 40, 'n') }))

    private fun delivery(sample: PackChainSample): Delivery {
        return Delivery(fresh(), sample).also {
            sample.plan(it.plan)
            sample.deliver(it.root)
            archive(it.root)
        }
    }

    /**
     * Up to the packing task. Every gate before it has really run.
     * [checked] and [audited] are the ends of the receipt check and of the audit, null for one that was left out.
     */
    fun wired(d: Delivery, profile: ErofsProfile = LZ4, maker: String = "1.9", checker: String = "1.9",
              makerSha: String = MKFS_SHA, checkerSha: String = FSCK_SHA,
              target: Pair<String, String> = "local" to "unsigned",
              checked: StepEnd? = StepEnd.RAN, audited: StepEnd? = StepEnd.RAN): Wired {
        val project = ProjectBuilder.builder().withProjectDir(fresh().toFile()).withGradleUserHomeDir(fresh().toFile()).build()
        fun producer(name: String, output: Path, inputs: List<Path> = emptyList(), files: List<Path> = listOf(output)) = project.tasks.register(name) {
            it.inputs.files(inputs)
            it.outputs.file(output)
            it.witnessed(files.map(Path::toFile), declared = name == "plan")
        }
        fun document(name: String) = d.documents.resolve(name)
        val model = d.sample.model
        val read = listOf("inventory.tsv", "declarations.tsv", "fs_config", "file_contexts").map(::document)
        val planned = producer("plan", d.plan)
        val metadata = producer("metadata", d.documents, files = read.plusElement(document("layout.txt")))
        val archived = producer("archive", d.archives, read, listOf(d.archives.resolve("receipt.tsv")))
        val audit = producer("audit", d.report)
        for (step in listOf(planned, metadata, archived)) end(step)
        val identity = PreparedErofsIdentity(PackagingTarget(target.first, model, target.second), EPOCH, UUID, "neutral-$model", maker, checker)
        val wire = project.registerPackWire(identity, planned) {
            it.preparedTree.set(d.root.resolve("tree").toFile())
            it.fsConfig.set(document("fs_config").toFile())
            it.fileContexts.set(document("file_contexts").toFile())
            it.layoutRecord.set(document("layout.txt").toFile())
            it.profile.set(profile)
            it.mkfsSha256.set(makerSha)
            it.fsckSha256.set(checkerSha)
        }
        val receipt = project.registerPaxReceipt(model, planned, metadata, archived, wire.prepare) {
            it.archiveDirectory.set(d.archives.toFile())
            it.inventory.set(document("inventory.tsv").toFile())
            it.declarations.set(document("declarations.tsv").toFile())
            it.fsConfig.set(document("fs_config").toFile())
            it.fileContexts.set(document("file_contexts").toFile())
            it.layoutRecord.set(document("layout.txt").toFile())
            it.packwireRecord.set(wire.prepare.flatMap { task -> task.record })
            it.epochSeconds.set(EPOCH)
        }
        val pack = project.tasks.register("pack", PaxErofsPack::class.java) {
            it.bindPaxErofs(wire, receipt, audit)
            it.reader.from(System.getProperty("java.class.path").split(':'))
            it.destination.set(d.erofs.toFile())
            it.witnessed()
        }.get()

        Files.createDirectories(wire.prepare.get().record.get().asFile.toPath().parent)
        end(wire.prepare)
        end(wire.requireMetadata)
        end(receipt, checked)
        val exact = d.sample.check(d.sample.audit(d.root), d.archives)
        Files.write(d.report, listOf(exact.summary()) + exact.rows())
        exact.requireExact()
        end(audit, audited)
        return Wired(d, pack)
    }

    /** All actions of the task in their order, as Gradle runs them. It answers for its image and for nothing else. */
    fun pack(w: Wired): PaxErofsPublished {
        for (action in w.pack.actions.toList()) action.execute(w.pack)
        return w.pack.packed().also { check(w.end == StepEnd.RAN && w.answers == mapOf(it.image to it.sha256)) { "${w.end} ${w.answers}" } }
    }

    /** A refusal has to take an earlier result with it, leave no stage and publish nothing. */
    fun fails(reason: String, w: Wired, left: Set<String> = emptySet(), accept: (String) -> Boolean = { it == reason }) {
        val erofs = w.delivery.erofs
        if (Files.notExists(erofs, NOFOLLOW_LINKS)) {
            Files.createDirectory(erofs)
            for (name in listOf("image.erofs", "report.txt")) Files.writeString(erofs.resolve(name), STALE)
        }
        val error = runCatching { pack(w) }.exceptionOrNull() ?: error("accepted, expected '$reason'")
        check((error is IllegalArgumentException || error is IllegalStateException) && accept(error.message.orEmpty())) { "expected '$reason', got $error" }
        check(Files.notExists(erofs, NOFOLLOW_LINKS)) { "a result is there after '$reason'" }
        check(w.end != StepEnd.RAN && w.answers.isEmpty()) { "a result was handed on after '$reason'" }
        check(Files.notExists(w.stages) || names(w.stages) == left) { "left behind after '$reason': ${names(w.stages)}" }
        refusals++
        println("  REFUSED $reason")
    }

    /** A program of the same name that asks the real one for its [version] and then does [body] in the stage of the run. */
    fun standIn(name: String, body: String, version: String = "exec /usr/bin/$name -V"): ToolPin {
        val directory = fresh()
        val file = Files.writeString(directory.resolve(name), "#!/bin/sh\nif [ \"\$1\" = -V ]; then $version; fi\n$body\n")
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwx------"))
        return ToolPin(name, if (name == "mkfs.erofs") MKFS_SHA else FSCK_SHA, directory.toRealPath(), digest(Files.readAllBytes(file)))
    }

    /** The complete chain of one model with a stand-in for mkfs.erofs. */
    fun making(body: String, d: Delivery = chain(), limit: Duration = Duration.ofSeconds(30)): Wired = wired(d).also {
        it.pack.programs = PaxErofsPrograms(mkfs = standIn("mkfs.erofs", body), limit = limit)
    }

    /** The real reader, behind a class of its name that adds a byte to the image when the real one is done. */
    fun changingReader(): Path {
        val name = "org.lumen.imageplan.paxreader.PaxReaderMainKt"
        val source = Files.writeString(Files.createDirectories(fresh().resolve("org/lumen/imageplan/paxreader")).resolve("PaxReaderMainKt.java"), """
            package org.lumen.imageplan.paxreader;
            import java.net.*; import java.nio.file.*; import java.util.*;
            public class PaxReaderMainKt {
                public static void main(String[] args) throws Exception {
                    List<URL> real = new ArrayList<>();
                    for (String path : System.getProperty("java.class.path").split(":")) real.add(Path.of(path).toUri().toURL());
                    try (URLClassLoader loader = new URLClassLoader(real.subList(1, real.size()).toArray(new URL[0]), ClassLoader.getPlatformClassLoader())) {
                        loader.loadClass("$name").getMethod("main", String[].class).invoke(null, (Object) args);
                    }
                    Files.write(Path.of(args[0]), new byte[] {0}, StandardOpenOption.APPEND);
                }
            }
        """.trimIndent())
        val classes = fresh().toRealPath()
        check(javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", "$classes", "$source") == 0)
        return classes
    }

    /** What the pinned program itself writes for the archive of [d], without the task. */
    fun raw(d: Delivery): Path {
        val raw = fresh().resolve("raw.erofs")
        val command = PaxErofsProfile.PAX_LZ4HC_NOINLINE_V1.copy(epochSeconds = EPOCH, uuid = UUID).mkfsArguments("$raw", "${d.tar}")
        check(ProcessBuilder(listOf(REAL) + command).redirectErrorStream(true).redirectOutput(fresh().resolve("log").toFile()).start().waitFor() == 0)
        return raw
    }

    /** The complete chain of one model with a stand-in for fsck.erofs. */
    fun checking(body: String): Wired = wired(chain()).also { it.pack.programs = PaxErofsPrograms(fsck = standIn("fsck.erofs", body)) }
}

/** A report of the pinned programs has no such line. One of a stand-in names the bytes that ran beside the declared ones. */
private fun requireStandIns(w: Wired, report: Map<String, String>) {
    val wanted = listOf("mkfs" to w.pack.programs.mkfs, "fsck" to w.pack.programs.fsck).filter { (_, pin) -> pin.path.parent != Path.of("/usr/bin") }
        .associate { (name, pin) -> "standIn.${name}Sha256" to digest(Files.readAllBytes(pin.path)) }
    check(report.filterKeys { it.startsWith("standIn") } == wanted && MKFS_SHA !in wanted.values && FSCK_SHA !in wanted.values) { "$report" }
}

/** The published pair of files, compared with the archive by the reader of the test itself. What its report says about the files is counted again here. */
private fun PaxErofsLab.accepted(w: Wired, compressed: Int = 0, profile: ErofsProfile = LZ4): PaxErofsPublished {
    val reader = if (profile == LARGE) PaxReaderProfile.LZ4_NOINLINE_64K else PaxReaderProfile.LZ4_NOINLINE_4K
    val d = w.delivery
    val published = pack(w)
    check(names(d.erofs) == setOf("image.erofs", "report.txt") && names(w.stages).isEmpty()) { "${names(d.erofs)} ${names(w.stages)}" }
    val image = d.erofs.resolve("image.erofs").toRealPath()
    val raw = Files.readAllBytes(image)
    val sha256 = digest(raw)
    val parsed = readPaxReaderImage(raw, reader)
    val files = parsed.entries.filter { it.type == PaxReaderType.FILE }
    val capabilities = Files.readAllLines(d.documents.resolve("inventory.tsv")).count { it.startsWith("capability\t") }
    check(image == published.image.toPath().toRealPath() && "${parsed.uuid}" == UUID && parsed.epoch == EPOCH && parsed.entries.none(parsed::ownTime) && files.none { it.layout == 2 })
    check(files.count { it.compressed } == compressed && parsed.entries.mapNotNull { it.capability?.hex } == List(capabilities) { "01000002c0000000000000000000000000000000" })
    check(published.run { this.sha256 == sha256 && size == raw.size.toLong() && budget == 2_500_000_000L && archiveSha256 == digest(Files.readAllBytes(d.tar)) &&
        nodes == d.sample.nodes && this.files == files.size && this.compressed == compressed })
    val lines = Files.readAllLines(d.erofs.resolve("report.txt"))
    val report = lines.associate { it.substringBefore('=') to it.substringAfter('=') }
    val wanted = mapOf("schema" to "pax-erofs-pack-v1", "purpose" to "local-unsigned-image-not-an-approval", "archiveSha256" to published.archiveSha256, "imageSha256" to sha256,
        "imageBytes" to "${raw.size}", "mkfsSha256" to MKFS_SHA, "fsckSha256" to FSCK_SHA, "profile" to "$profile",
        "arguments" to "--workers=4 -b4096 -zlz4hc ${if (profile == LARGE) "-C65536 " else ""}-E noinline_data -T$EPOCH --all-time -U$UUID --tar=f out.erofs in.tar",
        "equalContents" to "${files.size}", "compressedFiles" to "$compressed", "imageBudget" to "2500000000",
        "conclusion.modelId" to d.sample.model, "conclusion.imageSha256" to sha256, "conclusion.entries" to "${d.sample.nodes}")
    check(report.size == lines.size && wanted.all { (name, value) -> report[name] == value }) { "$report" }
    check(report["conclusion.CAPABILITY"] == if (capabilities == 0) null else "KEPT nodes=$capabilities different=0 unread=0") { "$report" }
    requireStandIns(w, report)
    check(listOf("UID", "GID", "MODE", "LABEL", "LINK_TARGET").all { report["conclusion.$it"]!!.startsWith("KEPT ") } && "conclusion.objection" !in report) { "$report" }
    val exact = PackHandoff.checkImage(d.sample.layout, d.sample.audit(d.root), d.sample.evidence, published.sha256, image, reader)
    exact.requireExact()
    println("  PACKED ${exact.summary()} compressed=$compressed")
    return published
}

/**
 * The places behind the inodes that belong to nothing, each with its border, by the format and not by the code under test: up to the
 * next slot of 32 bytes behind a plain or an inline inode, and for a compressed file up to the next multiple of 8, where its index
 * begins, and from the end of the index, which the separate reader knows, to the next slot.
 */
private fun gaps(image: PaxReaderImage): List<Pair<Int, IntRange>> = (image.entries.distinctBy { it.nid }.map { node ->
    val end = node.nid * 32 + (if (node.uid > 65535) 64 else 32) + node.xattrSize + if (node.layout == 2) (node.size - 1) % 4096 + 1 else 0
    (if (node.compressed) 8 else 32) to end
} + image.regions.filter { it.owner.endsWith(" cluster map") }.map { 32 to it.end })
    .map { (border, end) -> border to (end.toInt() until ((end + border - 1) / border * border).toInt()) }.filter { !it.second.isEmpty() }

/** An archive of one directory with files, each one with its name, label and text. */
private fun neutralTar(files: List<Triple<String, String, String>>): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    fun entry(name: String, kind: Char, mode: String, text: String) {
        val head = ByteArray(512)
        fun put(at: Int, value: String) { value.encodeToByteArray().copyInto(head, at) }
        for ((at, value) in listOf(0 to name, 100 to mode.padStart(7, '0'), 108 to "0000000", 116 to "0000000", 124 to text.length.toString(8).padStart(11, '0'), 136 to "0".repeat(11),
            148 to " ".repeat(8), 156 to "$kind", 257 to "ustar", 263 to "00")) put(at, value)
        put(148, head.sumOf { it.toInt() }.toString(8).padStart(6, '0') + "\u0000 ")
        out.write(head)
        out.write(text.encodeToByteArray().copyOf((text.length + 511) / 512 * 512))
    }
    fun node(name: String, label: String, kind: Char, mode: String, text: String) {
        val record = " SCHILY.xattr.security.selinux=$label\u0000\n"
        entry("pax", 'x', "644", "${(1..4).map { record.length + it }.single { "$it".length + record.length == it }}$record")
        entry(name, kind, mode, text)
    }
    node("./", "u:object_r:neutral:s0", '5', "755", "")
    for ((name, label, text) in files) node("./$name", label, '0', "644", text)
    out.write(ByteArray(1024))
    return out.toByteArray()
}

private fun flipped(path: Path, at: Long) = Files.readAllBytes(path)[at.toInt()].toInt() xor 1

class PaxErofsTest {
    @BeforeEach fun thePinnedPrograms() = requirePrograms("erofs")
    @TempDir lateinit var scratch: Path
    private val lab by lazy { PaxErofsLab(PackChainTables(Here.teachingTables), scratch.toRealPath()) }

    @Test fun packed(): Unit = lab.run {
        val digests = listOf("g0171", "eye000").map { model ->
            val w = wired(chain(model))
            check(w.end == null) { "it says ${w.end} before its turn" }
            val first = accepted(w)
            // The one line that may be another one after another run of the program is left out.
            fun said() = Files.readAllLines(w.delivery.erofs.resolve("report.txt")).filterNot { it.startsWith("clearedPaddings=") }
            val report = said()
            // Again over its own result, and in another project: the same bytes and the same report.
            check(accepted(w).sha256 == first.sha256 && accepted(wired(chain(model))).sha256 == first.sha256)
            check(said() == report)
            first.sha256
        }
        check(digests.distinct().size == 2)
        // A stand-in that only calls the real program is accepted, so no refusal below comes from the stand-in itself.
        accepted(making("exec $REAL \"\$@\""))
    }

    @Test fun changedArchive(): Unit = lab.run {
        val own = making("$REAL \"\$@\" || exit 9; /usr/bin/chmod 600 in.tar; echo >> in.tar")
        fails("The archive of run a was changed while it was packed", own)
        val d = chain()
        val w = wired(d)
        w.pack.programs = PaxErofsPrograms(mkfs = standIn("mkfs.erofs", "echo >> '${d.tar}'; exec $REAL \"\$@\""))
        fails("The archive was changed while it was packed", w)
        // After the receipt check and before the copy.
        val late = wired(chain())
        val bytes = Files.readAllBytes(late.delivery.tar)
        Files.write(late.delivery.tar, bytes.copyOf(bytes.size - 512))
        fails("Archive does not end after the current inventory", late)
        Files.delete(late.delivery.tar)
        fails("image.tar is missing or linked", late)
    }

    @Test fun foreignReceipt(): Unit = lab.run {
        // The archive and receipt of another model with the same apps, which agree with each other.
        val w = wired(chain())
        val other = chain("twin000")
        val own = Files.readAllBytes(w.delivery.archives.resolve("receipt.tsv"))
        for (name in listOf("image.tar", "receipt.tsv")) Files.write(w.delivery.archives.resolve(name), Files.readAllBytes(other.archives.resolve(name)))
        fails("Receipt 'inventory' does not describe the current input", w)
        Files.write(w.delivery.archives.resolve("receipt.tsv"), own)
        fails("an entry of the archive differs from the current inventory", w) { it.startsWith("Archive entry ") && it.endsWith(" differs from the current inventory") }
        // A receipt check or an audit that did not run in this build, whatever its files say.
        for ((end, how) in listOf(null to "it was left out", StepEnd.KEPT to "Gradle has kept an earlier result")) {
            fails("BLOCKED: :paxReceiptVerify_g0171 did not run in this build, $how", wired(chain(), checked = end))
            fails("BLOCKED: :audit did not run in this build, $how. The tree may be laid out for another root", wired(chain(), audited = end))
        }
    }

    @Test fun profile(): Unit = lab.run {
        // The profile of the other packer gets through every gate before this task, and no further.
        fails(":pack does not implement PAX_EXT4_V1", wired(chain(), ErofsProfile.PAX_EXT4_V1))
        for (other in listOf("lz4", "none")) refused("No command is known for compression $other") { PaxErofsProfile.PAX_LZ4HC_NOINLINE_V1.copy(compression = other).mkfsArguments("a", "b") }
    }

    // With capabilities and files that become shorter.
    @Test fun lz4hc(): Unit = lab.run {
        val w = wired(local())
        val first = accepted(w, 2)
        val report = Files.readString(w.delivery.erofs.resolve("report.txt"))
        check(accepted(w, 2).sha256 == first.sha256 && accepted(wired(local()), 2).sha256 == first.sha256)
        check(Files.readString(w.delivery.erofs.resolve("report.txt")) == report)
        // No file of this tree is longer than a block, so none can become shorter, and the report says so.
        accepted(wired(local(long = false)), 0)
        accepted(making("exec $REAL \"\$@\"", local()), 2)
        // Every kind of loss is known from the declaration, and this one has none.
        check(LZ4.losses(PackWireEntry("bin/tool", 'F', "0 2000", "0750", 0xc0uL)).isEmpty())
    }

    // The same tree in clusters of 64 KiB. The links that Linux 5.15 refuses are moved there too: the reader of the profile would not take the image with one of them.
    @Test fun lz4hcClusters(): Unit = lab.run {
        val small = accepted(wired(local(links = 1200)), 2)
        val large = accepted(wired(local(links = 1200), LARGE), 2, LARGE)
        println("  CLUSTERS ${small.size} -> ${large.size} moved=${large.movedLinks}")
        check(large.size <= small.size && checkNotNull(large.movedLinks) >= 5 && large.sha256 != small.sha256)
        check(LARGE.losses(PackWireEntry("bin/tool", 'F', "0 2000", "0750", 0xc0uL)).isEmpty())
        refused("No command is known for clusters of 5000 bytes") { PaxErofsProfile.PAX_LZ4HC_NOINLINE_V1.copy(clusterSize = 5000).mkfsArguments("a", "b") }
    }

    @Test fun lz4hcLimits(): Unit = lab.run {
        val local = checkNotNull(PaxErofsBounds.of(LZ4))
        check(local.run { archive == 4_294_967_296L && image == 2_500_000_000L && program == Duration.ofMinutes(10) && reader == Duration.ofMinutes(5) && readerHeap == "768m" && packed == "LZ4_NOINLINE_4K" })
        check(PaxErofsBounds.of(ErofsProfile.PAX_EXT4_V1) == null)
        // The limits are those that the programs were really started with, every one of them.
        fun started(w: Wired, bounds: PaxErofsBounds, extra: List<String>) {
            val (readers, tools) = w.pack.started.partition { it.name == "The separate reader" }
            check(tools.map { it.name }.groupingBy { it }.eachCount() == mapOf("mkfs.erofs" to 3, "fsck.erofs" to 5) && tools.all { it.limit == bounds.program }) { "${tools.map { it.name to it.limit }}" }
            val reader = readers.single()
            check(reader.limit == bounds.reader && reader.command.filter { it.startsWith("-Xmx") } == listOf("-Xmx${bounds.readerHeap}") && reader.command.takeLast(1 + extra.size).drop(1) == extra) { "${reader.command.takeLast(3)} ${reader.limit}" }
        }
        wired(local()).let { accepted(it, 2); started(it, local, listOf("LZ4_NOINLINE_4K")) }
        // Sparse: no such archive and no such image is written.
        val w = wired(local())
        Files.delete(w.delivery.tar)
        java.io.RandomAccessFile(w.delivery.tar.toFile(), "rw").use { it.setLength(4_294_967_297L) }
        fails("Archive of 4294967297 bytes, at most 4294967296 in a local unsigned image", w)
        fails("Image of 2500001792 bytes, at most 2500000000", making("$REAL \"\$@\" || exit 9; /usr/bin/truncate -s 2500001792 out.erofs", local()))
        // A model has its own budget. It counts to the last byte and can be larger than the bound of the profile.
        val bytes = accepted(wired(local()), 2).size
        fails("Image of $bytes bytes, at most ${bytes - 1}", wired(local()).also { it.pack.budget.set(bytes - 1) })
        check(pack(wired(local()).also { it.pack.budget.set(bytes) }).run { budget == bytes && size == bytes && "imageBudget=$bytes" in Files.readAllLines(image.toPath().resolveSibling("report.txt")) })
        check(local.forModel(3_072_716_800L).run { image == 3_072_716_800L && archive == local.archive && packed == local.packed } && local.forModel(null) === local)
        fails("No budget of 0 bytes for a local unsigned image", wired(local()).also { it.pack.budget.set(0L) })
    }

    // mkfs.erofs puts the targets of some links behind the block of their inode, where Linux 5.15 does not look for them.
    @Test fun lz4hcLinks(): Unit = lab.run {
        val d = local(links = 1200)
        val raw = raw(d)
        fun read(image: Path, profile: PaxReaderProfile) = LargeFile.open(image).use { readPaxReaderImage(it, profile) }
        val before = read(raw, PaxReaderProfile.LZ4_NOINLINE)
        val published = accepted(wired(d), 2)
        val after = read(published.image.toPath().toRealPath(), PaxReaderProfile.LZ4_NOINLINE_4K)
        val moved = after.entries.filter { it.type == PaxReaderType.SYMLINK && it.layout == 0 }
        println("  LINKS ${after.entries.count { it.type == PaxReaderType.SYMLINK }} moved=${moved.size}")
        check(moved.size >= 5 && published.movedLinks == moved.size && "linksInOwnBlock=${moved.size}" in Files.readAllLines(d.erofs.resolve("report.txt")))
        // The rule once more, by hand. Exactly the links that break it were moved, and nothing else is different.
        fun long(entry: PaxReaderEntry) = entry.uid > 65535
        val broken = before.entries.filter { it.type == PaxReaderType.SYMLINK && (it.nid * 32 + (if (long(it)) 64 else 32) - 1) % 4096 + 1 + it.xattrSize + it.size > 4096 }.map { it.path }
        // Some of them have a long inode, and one of those goes over the end of its block itself.
        println("  LONG moved=${moved.count(::long)} long inodes over a block=${before.entries.count { long(it) && it.nid * 32 % 4096 == 4064L }}")
        check(moved.any(::long) && before.entries.any { long(it) && it.nid * 32 % 4096 == 4064L })
        check(broken == moved.map { it.path }) { "$broken" }
        check(after.entries.map { it.copy(layout = 0) } == before.entries.map { it.copy(layout = 0) } || after.entries.map { if (it in moved) it.copy(layout = 2) else it } == before.entries)
        check(Files.size(published.image.toPath()) == Files.size(raw) + 4096L * moved.size)
        refused("OUT_OF_BOUNDS: ${broken.first()} target is not in the block of its inode") { read(raw, PaxReaderProfile.LZ4_NOINLINE_4K) }
        // Nothing is left to do, and then nothing is written.
        val again = Files.copy(published.image.toPath(), fresh().resolve("again.erofs"))
        val time = Files.getLastModifiedTime(again)
        check(moveLinks(again, MOST) == 0 && Files.mismatch(again, published.image.toPath()) == -1L && Files.getLastModifiedTime(again) == time)
        // Another kind of image and a damaged one stay as they are. The checks behind this refuse them by their own names.
        fun kept(change: (ByteArray) -> ByteArray) {
            val bytes = change(Files.readAllBytes(raw))
            val file = Files.write(fresh().resolve("kept.erofs"), bytes)
            check(moveLinks(file, MOST) == 0 && Files.readAllBytes(file).contentEquals(bytes)) { "written into another kind of image" }
        }
        kept { it.also { b -> b[1024] = 0 } }
        kept { it.also { b -> b[1024 + 48] = (b[1024 + 48] + 1).toByte() } }
        kept { it.copyOf(it.size - 4096) }
        fun sealed(change: (java.nio.ByteBuffer) -> Unit) = Files.readAllBytes(raw).also { b ->
            val view = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            change(view)
            view.putInt(1028, paxReaderChecksum(b).toInt())
        }
        kept { sealed { it.putInt(1024 + 80, 5) } }
        // A sound superblock with a root that lies outside of the image.
        val lost = Files.write(fresh().resolve("lost.erofs"), sealed { it.putShort(1024 + 14, -1) })
        refused("The links of this image cannot be moved: inode number 65535") { moveLinks(lost, MOST) }
        // Damage in an inode that would be written over is not repaired: a format bit without a meaning, and an address.
        val at = before.entries.single { it.path == broken.first() }.nid * 32
        for (offset in listOf(1, 16)) Files.write(fresh().resolve("damaged.erofs"), sealed { it.put((at + offset).toInt(), 1) }).let { damaged ->
            val bytes = Files.readAllBytes(damaged)
            refused("The links of this image cannot be moved: the inode of a link at $at") { moveLinks(damaged, MOST) }
            check(Files.readAllBytes(damaged).contentEquals(bytes)) { "written into a damaged image" }
        }
        // One byte more than the profile allows, and nobody looks into it.
        val copy = Files.copy(raw, fresh().resolve("long.erofs"))
        check(moveLinks(copy, Files.size(copy) - 1) == 0 && Files.mismatch(copy, raw) == -1L && moveLinks(copy, Files.size(copy)) == moved.size)
        // Bytes behind a plain inode and behind a directory that belong to nothing, as the program leaves them now and then.
        val base = Files.copy(raw, fresh().resolve("clean.erofs")).also { clearPadding(it, MOST) }
        val clean = Files.readAllBytes(base)
        fun end(path: String) = before.entries.single { it.path == path }.run { nid * 32 + (if (long(this)) 64 else 32) + xattrSize + if (layout == 2) (size - 1) % 4096 + 1 else 0 }.toInt()
        val places = before.entries.filter { it.layout == 0 || it.layout == 2 }.map { it.path }.filter { end(it) % 32 != 0 }
        val packed = before.entries.first { it.compressed && end(it.path) % 8 != 0 }.path
        val (plain, folder) = places.first { path -> before.entries.single { it.path == path }.layout == 0 } to places.first { path -> before.entries.single { it.path == path }.type == PaxReaderType.DIRECTORY }
        val dirty = Files.write(fresh().resolve("dirty.erofs"), clean.clone().also { b -> for (path in listOf(plain, folder, packed)) b[end(path)] = 0x6d; java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(1028, paxReaderChecksum(b).toInt()) })
        check(runCatching { read(dirty, PaxReaderProfile.LZ4_NOINLINE) }.exceptionOrNull()?.message.orEmpty().startsWith("UNACCOUNTED: data in "))
        check(clearPadding(dirty, MOST) == 3 && Files.readAllBytes(dirty).contentEquals(clean) && clearPadding(dirty, MOST) == 0)
        check("clearedPaddings=" in Files.readString(d.erofs.resolve("report.txt")))
        // Two names of one directory block, so that a small image would have directories without an end.
        val root = before.entries.single { it.path == "/etc" }.nid * 32
        val endless = Files.write(fresh().resolve("endless.erofs"), sealed { it.putInt((root + 8).toInt(), 4194305) })
        refused("The links of this image cannot be moved: directories of more than 4194304 bytes") { moveLinks(endless, MOST) }
    }

    // mkfs.erofs now and then leaves bytes of its own memory behind an inode. Here they are put there, up to both ends of a gap.
    @Test fun lz4hcPadding(): Unit = lab.run {
        val d = local(links = 1200)
        val wild = Files.readAllBytes(raw(d))
        fun image(bytes: ByteArray) = Files.write(fresh().resolve("image.erofs"), bytes)
        val clean = image(wild).let { clearPadding(it, MOST); Files.readAllBytes(it) }
        val gaps = gaps(readPaxReaderImage(clean, PaxReaderProfile.LZ4_NOINLINE))
        /** The number that the task has to come to, found in the bytes of the packer. */
        fun left(bytes: ByteArray) = gaps.count { (_, gap) -> gap.any { bytes[it] != 0.toByte() } }
        check(clearPadding(image(wild), MOST) == left(wild) && left(clean) == 0)
        fun sealed(from: ByteArray, change: (ByteBuffer) -> Unit) = from.clone().also { bytes ->
            val view = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            change(view)
            view.putInt(1028, paxReaderChecksum(bytes).toInt())
        }
        fun filled(vararg places: Int) = sealed(clean) { for (at in places) { check(it.get(at) == 0.toByte()) { "$at is no gap" }; it.put(at, 0x6d) } }
        // What was put there is gone, and every other byte and the checksum are as before.
        fun cleared(count: Int, vararg places: Int) {
            val file = image(filled(*places))
            check(clearPadding(file, MOST) == count && Files.readAllBytes(file).contentEquals(clean)) { "$count places at ${places.take(4)}" }
        }
        val all = gaps.flatMap { it.second }.toIntArray()
        cleared(gaps.size, *all)
        val (index, slot) = gaps.partition { it.first == 8 }
        println("  GAPS ${gaps.size} before an index=${index.size} left by the program=${left(wild)}")
        // With a border of 8 the last place would stay, and one byte too much would be a part of the next inode.
        val wide = slot.first { (_, gap) -> gap.count() > 8 && clean[gap.last + 1] != 0.toByte() }.second
        cleared(1, wide.last)
        cleared(1, wide.first)
        cleared(1, wide.first, wide.last)
        // Before an index the border is 8. What lies there is not cleared, with a border of 32 it would be.
        val narrow = index.first().second
        check((narrow.last + 1) % 8 == 0)
        cleared(1, narrow.last)
        cleared(1, narrow.first)
        // The checksum covers the first block, so it is worked out again when a gap lies there.
        cleared(1, slot.first { it.second.last < 4096 }.second.last)

        fun kept(what: String, bytes: ByteArray, most: Long = MOST) {
            val file = image(bytes)
            check(clearPadding(file, most) == 0 && Files.readAllBytes(file).contentEquals(bytes)) { "written into $what" }
        }
        kept("the index of a file", filled(narrow.last + 1))
        // Another kind of image stays as it is, also with bytes in its gaps. The checksum is right in all but one.
        val full = filled(*all)
        kept("an image with another magic number", sealed(full) { it.put(1024, 0) })
        kept("an image with larger blocks", sealed(full) { it.put(1024 + 12, 13) })
        kept("an image without a checksum", sealed(full) { it.putInt(1024 + 8, it.getInt(1024 + 8) and 1.inv()) })
        kept("an image with another feature", sealed(full) { it.putInt(1024 + 80, 5) })
        kept("an image with another length", sealed(full) { it.putInt(1024 + 36, it.getInt(1024 + 36) + 1) })
        kept("an image that was cut", full.copyOf(full.size - 4096))
        kept("an image with a wrong checksum", full.clone().also { it[1028] = (it[1028].toInt() xor 1).toByte() })
        kept("an image over the bound", full, full.size - 1L)
        check(clearPadding(image(full), full.size.toLong()) == gaps.size)
        refused("The links of this image cannot be moved: inode number 65535") { clearPadding(image(sealed(full) { it.putShort(1024 + 14, -1) }), MOST) }

        // Two runs that leave other bytes in other places come to the same image, and the number of each of them is said.
        val sound = accepted(wired(d), 2)
        val given = fresh().toRealPath()
        val runs = listOf(full, filled(narrow.last, wide.first, wide.last, slot.last().second.last))
        for ((name, bytes) in listOf("run-a", "run-b").zip(runs)) Files.write(given.resolve(name), bytes)
        val both = accepted(making("exec /usr/bin/cp '$given/'\"\${PWD##*/}\" out.erofs", d), 2)
        check(both.sha256 == sound.sha256 && both.clearedPaddings == runs.map(::left) && both.clearedPaddings == listOf(gaps.size, 3)) { "${both.clearedPaddings}" }
        check("clearedPaddings=${gaps.size},3" in Files.readAllLines(d.erofs.resolve("report.txt")))
        // The same for what the pinned program left in the two runs of this task.
        val seen = fresh().toRealPath()
        val own = accepted(making("$REAL \"\$@\" && exec /usr/bin/cp out.erofs '$seen/'\"\${PWD##*/}\"", d), 2)
        check(own.sha256 == sound.sha256 && own.clearedPaddings == listOf("run-a", "run-b").map { left(Files.readAllBytes(seen.resolve(it))) }) { "${own.clearedPaddings}" }
    }

    // The same memory of the program behind the index of a compressed file. The separate reader says where each index ends.
    @Test fun lz4hcIndexEnd(): Unit = lab.run {
        // From two records on, and labels of every length, so that an index begins at every place of its slot.
        val tar = Files.write(fresh().resolve("neutral.tar"), neutralTar((2..52).map { count ->
            Triple("neutral-$count.conf", "u:object_r:neutral_${"n".repeat(count % 33)}:s0", "$count blocks\n".run { repeat(count * 4096 / length) }) } + Triple("neutral.conf", "u:object_r:neutral:s0", "short\n")))
        val raw = fresh().resolve("raw.erofs")
        val command = PaxErofsProfile.PAX_LZ4HC_NOINLINE_V1.copy(epochSeconds = EPOCH, uuid = UUID).mkfsArguments("$raw", "$tar")
        check(ProcessBuilder(listOf(REAL) + command).redirectErrorStream(true).redirectOutput(fresh().resolve("log").toFile()).start().waitFor() == 0)
        val wild = Files.readAllBytes(raw)
        fun file(bytes: ByteArray) = Files.write(fresh().resolve("image.erofs"), bytes)
        val clean = file(wild).let { clearPadding(it, MOST); Files.readAllBytes(it) }
        val regions = readPaxReaderImage(clean, PaxReaderProfile.LZ4_NOINLINE).regions
        // Every hole between two things that the reader knows was cleared if the program had left something in it.
        val holes = regions.zipWithNext { a, b -> (a.end until b.start).map { it.toInt() } }.filter { it.isNotEmpty() }
        check(holes.flatten().all { clean[it] == 0.toByte() } && clearPadding(file(wild), MOST) == holes.count { hole -> hole.any { wild[it] != 0.toByte() } })
        val indexes = regions.filter { it.owner.endsWith(" cluster map") }
        val gaps = indexes.map { (it.end until (it.end + 31) / 32 * 32).toList().map(Long::toInt) }
        println("  INDEXES ${indexes.size} lengths=${indexes.map { it.end - it.start }.distinct().size} places=${indexes.map { it.start % 32 }.distinct().sorted()} gaps=${gaps.map { it.size }.distinct().sorted()}")
        check(indexes.size == 51 && indexes.map { it.start % 32 }.toSet() == setOf(0L, 8L, 16L, 24L) && gaps.map { it.size }.toSet() == setOf(0, 8, 16, 24))
        fun changed(places: Collection<Int>) = clean.clone().also { bytes ->
            for (at in places) bytes[at] = (bytes[at] + 0x6d).toByte()
            java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(1028, paxReaderChecksum(bytes).toInt())
        }
        fun cleared(count: Int, places: Collection<Int>) {
            val bytes = changed(places)
            check(runCatching { readPaxReaderImage(bytes, PaxReaderProfile.LZ4_NOINLINE) }.exceptionOrNull()?.message.orEmpty().startsWith("UNACCOUNTED: data in "))
            val image = file(bytes)
            check(clearPadding(image, MOST) == count && Files.readAllBytes(image).contentEquals(clean)) { "$count places at ${places.take(4)}" }
        }
        cleared(gaps.count { it.isNotEmpty() }, gaps.flatten())
        for (gap in gaps.filter { it.isNotEmpty() }) { cleared(1, listOf(gap.first())); cleared(1, listOf(gap.last())) }
        // The last byte of an index is not in a gap.
        for (index in indexes) {
            val bytes = changed(listOf(index.end.toInt() - 1))
            val image = file(bytes)
            check(clearPadding(image, MOST) == 0 && Files.readAllBytes(image).contentEquals(bytes)) { "written into the ${index.owner}" }
        }
    }

    // Images that fsck.erofs accepts. The reader is told the profile and refuses whatever does not follow from it.
    @Test fun lz4hcForeign(): Unit = lab.run {
        fun without(what: String) = "for a; do shift; case \"\$a\" in $what) ;; *) set -- \"\$@\" \"\$a\";; esac; done; exec $REAL \"\$@\""
        fails("The separate reader refused the image: SUPERBLOCK: unsupported image without padded LZ4 compression", making(without("-zlz4hc"), local()))
        fails("The separate reader refused the image: DATA_LAYOUT: a file with inline data", making(without("-E|noinline_data"), local())) {
            it.startsWith("The separate reader refused the image: DATA_LAYOUT: /") && it.endsWith(": inline data of a file")
        }
        // The nodes are the same with larger clusters and with the full index, but the declared command writes neither.
        for (size in listOf(65536, 1048576)) fails("The separate reader refused the image: SUPERBLOCK: unsupported clusters of more than one block", making("exec $REAL \"\$@\" -C$size", local()))
        fails("The separate reader refused the image: INODE_FORMAT: unsupported full index", making("exec $REAL \"\$@\" -E legacy-compress,noinline_data", local())) {
            it.startsWith("The separate reader refused the image: INODE_FORMAT: /") && it.endsWith(" unsupported full index")
        }
        // LZ4 by its superblock, and still nothing in it is compressed.
        fails("The separate reader found no compressed file among 25, and 2 are longer than a block", making("echo '0 .*' > hints; exec $REAL \"\$@\" --compress-hints=hints", local()))
        fails("objection=target", wired(local(), target = "neutral" to "neutral")) { "objection=target is not local and unsigned" in it.lines() }
        fails("objection=image header", making("exec $REAL \"\$@\" -U$OTHER_UUID", local())) { "objection=image header is not the declared one" in it.lines() }

        // Linux 5.15 cannot read an inline tail that goes on in the next block. fsck.erofs 1.9 refuses these two, and the reader
        // does so without it.
        fun crossing(node: String) = NeutralImage(listOf(NeutralNode("/", null, mode = 0x1ed), NeutralNode("/link", NeutralBytes("t".repeat(200).toByteArray()), true, mode = 0x1ff, link = true)) +
            (0 until 20).map { NeutralNode("/neutral-$it", NeutralBytes(0, emptyList()), false) },
            packed = true, fits = { path, tail, size -> (tail % 4096 + size <= 4096) == (path != node) }).bytes.write(fresh().resolve("crossing.erofs"))
        for (node in listOf("/link", "/")) {
            val w = making("exec /usr/bin/cp '${crossing(node)}' out.erofs", local())
            fails("fsck.erofs exited 1", w)
            w.pack.programs = PaxErofsPrograms(mkfs = w.pack.programs.mkfs, fsck = standIn("fsck.erofs", "exit 0"))
            fails("The separate reader refused the image: OUT_OF_BOUNDS: $node inline data crosses a block", w)
        }

        // One bit of a stored capability, with a sound checksum of the first block. No digest of a file covers it.
        val sound = Files.readAllBytes(accepted(wired(local()), 2).image.toPath())
        val value = HexFormat.of().parseHex("01000002c0000000")
        val at = (0 until sound.size - value.size).first { i -> value.indices.all { sound[i + it] == value[it] } } + 4
        sound[at] = 0x80.toByte()
        java.nio.ByteBuffer.wrap(sound).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(1028, paxReaderChecksum(sound).toInt())
        val less = Files.write(fresh().resolve("less.erofs"), sound)
        fails("CAPABILITY=LOST", making("exec /usr/bin/cp '$less' out.erofs", local())) { said ->
            said.lines().any { it.startsWith("CAPABILITY=LOST nodes=2 different=") } && "objection=" !in said
        }
    }

    @Test fun toolPin(): Unit = lab.run {
        fails("Declared SHA-256 is not the fixed Lab pin for mkfs.erofs", wired(chain(), makerSha = FSCK_SHA))
        fails("Declared SHA-256 is not the fixed Lab pin for fsck.erofs", wired(chain(), checkerSha = MKFS_SHA))
        // Another file in the place of the program, and one that is exchanged after the first run.
        val w = wired(chain())
        val body = "exec $REAL \"\$@\""
        val other = standIn("mkfs.erofs", body)
        w.pack.programs = PaxErofsPrograms(mkfs = ToolPin("mkfs.erofs", MKFS_SHA, other.path.parent))
        fails("Executable SHA-256 mismatch for mkfs.erofs", w)
        fails("Executable SHA-256 mismatch for mkfs.erofs", making("echo '# more' >> \"\$0\"; $body"))
        // The right program, but another compressor behind it.
        w.pack.programs = PaxErofsPrograms(mkfs = ToolPin("mkfs.erofs", MKFS_SHA, library = ToolPin(LIBLZ4.name, LIBLZ4.sha, LIBLZ4.path.parent, "0".repeat(64))))
        fails("Library SHA-256 mismatch for liblz4.so.1", w)
        check(MKFS.library === LIBLZ4 && LIBLZ4.bytes == LIBLZ4.sha && LIBLZ4.sha == digest(Files.readAllBytes(LIBLZ4.path)))
        // The program behind a link in its path, and one that nobody may start.
        val behind = Files.createSymbolicLink(fresh().toRealPath().resolve("bin"), Path.of("/usr/bin"))
        w.pack.programs = PaxErofsPrograms(mkfs = ToolPin("mkfs.erofs", MKFS_SHA, behind))
        fails("Not a pinned executable path", w)
        w.pack.programs = PaxErofsPrograms(fsck = ToolPin("fsck.erofs", FSCK_SHA, behind))
        fails("Not a pinned executable path", w)
        Files.setPosixFilePermissions(other.path, PosixFilePermissions.fromString("rw-------"))
        w.pack.programs = PaxErofsPrograms(mkfs = other)
        fails("Not a pinned executable path", w)
        // What the owner of a computer reads: everything that is missing or another one at once, with the release that he has to look for.
        val empty = fresh().toRealPath()
        val own = standIn("fsck.erofs", body).path
        val said = hostSays(listOf(ToolPin("mkfs.erofs", MKFS_SHA, empty, release = "neutral-tools 1"), ToolPin("fsck.erofs", FSCK_SHA, own.parent, release = "neutral-tools 1")) to ToolPin(LIBLZ4.name, LIBLZ4.sha, empty, release = "neutral-library 2"))
        check(said.lacks == listOf("mkfs.erofs is missing. Wanted: $empty/mkfs.erofs of neutral-tools 1")) { "${said.lacks}" }
        check(said.others == listOf("fsck.erofs is another one than neutral-tools 1, its SHA-256 is ${digest(Files.readAllBytes(own))}", "liblz4.so.1 is not in its place. Wanted: $empty/liblz4.so.1 of neutral-library 2")) { "${said.others}" }
        check(imageHost("erofs").run { lacks.isEmpty() && others.isEmpty() })
        // host.tsv for a computer that has nothing: for each container every program that its task starts, and its library.
        val nothing = imagePackers.mapValues { (_, packer) -> packer.first.map { ToolPin(it.name, it.sha, empty) } to ToolPin(packer.second.name, packer.second.sha, empty) }
        fun row(container: String, programs: List<String>, library: String) = "$container\t${(programs.map { "$it is missing" } + "$library is not in its place").joinToString("; ")}\n"
        val table = "container\tlacks\n" + row("erofs", listOf("mkfs.erofs", "fsck.erofs"), "liblz4.so.1") + row("ext4", listOf("mke2fs", "debugfs", "e2fsck"), "libext2fs.so.2")
        check(hostTable(nothing) == table) { hostTable(nothing) }
        // On this one the first program is there, whatever it has for ext4. No pin of the table leads to a stand-in.
        check(imageHostTable().startsWith("container\tlacks\nerofs\t\next4\t") && imagePackers.values.flatMap { it.first + it.second }.all { it.bytes == it.sha && it.path.startsWith("/usr") })
        check(MKFS.path == Path.of(REAL) && MKFS.sha == MKFS_SHA && MKFS.bytes == MKFS_SHA && FSCK.sha == FSCK_SHA && FSCK.bytes == FSCK_SHA)
    }

    // A checking build takes the program of the computer, whatever its version is, and its answer names it. The separate reader still compares every node.
    @Test fun anyVersion(): Unit = lab.run {
        val w = wired(chain())
        val other = standIn("mkfs.erofs", "exec $REAL \"\$@\"", version = "echo 'mkfs.erofs (erofs-utils) 1.8.10'; exit 0")
        val mkfs = ToolPin("mkfs.erofs", MKFS_SHA, other.path.parent, library = LIBLZ4, release = "neutral-tools 1")
        w.pack.programs = PaxErofsPrograms(mkfs = mkfs)
        fails("Executable SHA-256 mismatch for mkfs.erofs", w) { it.startsWith("Executable SHA-256 mismatch for mkfs.erofs. Wanted: ") }
        w.pack.anyVersion.set(true)
        pack(w)
        check(w.pack.packed().others == listOf("mkfs.erofs is another one than neutral-tools 1, its SHA-256 is ${digest(Files.readAllBytes(other.path))}")) { "${w.pack.packed().others}" }
        // The pinned ones stay the pinned ones, and what is no such program at all is refused all the same.
        check(MKFS.installed() === MKFS && mkfs.installed()!!.run { anyVersion && sha == MKFS_SHA && library === LIBLZ4 } && ToolPin("mkfs.erofs", MKFS_SHA, fresh().toRealPath()).installed() == null)
        w.pack.programs = PaxErofsPrograms(mkfs = ToolPin("mkfs.erofs", MKFS_SHA, standIn("mkfs.erofs", "exit 9", version = "echo neutral; exit 0").path.parent))
        fails("no word about its version", w) { "does not say what it is: neutral" in it }
    }

    @Test fun version(): Unit = lab.run {
        fails("Version mismatch for mkfs.erofs", wired(chain(), maker = "1.9.1"))
        fails("Version mismatch for fsck.erofs", wired(chain(), checker = "1.8"))
        // Whatever the program answers, it is an answer about its version.
        val w = wired(chain())
        w.pack.programs = PaxErofsPrograms(mkfs = standIn("mkfs.erofs", "exit 9", version = "printf '\\377 neutral'; exit 0"))
        fails("Version mismatch for mkfs.erofs", w)
    }

    @Test fun unequalRuns(): Unit = lab.run {
        val w = making("if [ -e \"\$0.ran\" ]; then exec $REAL \"\$@\" -T946684801; fi; : > \"\$0.ran\"; exec $REAL \"\$@\"")
        fails("Two runs wrote different images", w) { it.matches(Regex("Two runs wrote different images: ([0-9a-f]{64}) and (?!\\1)[0-9a-f]{64}")) }
    }

    // Two equal images that fsck.erofs accepts. Only the separate reader can tell that they are not this archive.
    @Test fun reader(): Unit = lab.run {
        fun concluded(vararg wanted: String): (String) -> Boolean = { said -> wanted.all { row -> said.lines().any { it.startsWith(row) } } }
        fails("UID=LOST GID=LOST", making("exec $REAL \"\$@\" --all-root"), accept = concluded("UID=LOST nodes=41 telling=1 different=1", "GID=LOST nodes=41 telling=6 different=6", "MODE=KEPT", "LABEL=KEPT"))
        fails("objection=image header", making("exec $REAL \"\$@\" -U$OTHER_UUID"), accept = concluded("objection=image header is not the declared one"))
        fails("objection=image header", making("exec $REAL \"\$@\" -T946684801"), accept = concluded("objection=image header is not the declared one"))
        fails("The separate reader refused the image: SUPERBLOCK: unsupported volume name", making("exec $REAL \"\$@\" -Lneutral"))

        // The archive of the other model: the same nodes, owners and labels with other contents.
        val other = chain("twin000").tar
        val command = PaxErofsProfile.PAX_LZ4HC_NOINLINE_V1.copy(epochSeconds = EPOCH, uuid = UUID).mkfsArguments("out.erofs", "$other")
        fails("The separate reader found other contents in 15 files", making("exec $REAL ${command.joinToString(" ")}")) {
            it.startsWith("The separate reader found other contents in 15 files, wanted 19, the first is ")
        }
        // One bit of one file, behind the block that the checksum covers.
        val sound = accepted(wired(chain()))
        val entry = readPaxReaderImage(Files.readAllBytes(sound.image.toPath()), PaxReaderProfile.LZ4_NOINLINE_4K).run {
            regions.filter { it.owner.endsWith(" data") && it.start >= 4096 }.minBy { it.start }
        }
        val octal = flipped(sound.image.toPath(), entry.start).toString(8).padStart(3, '0')
        val damage = "$REAL \"\$@\" || exit 9; /usr/bin/printf '\\$octal' | /usr/bin/dd of=out.erofs bs=1 seek=${entry.start} conv=notrunc 2>&1"
        fails("The separate reader found other contents in 1 files, wanted 19, the first is ${entry.owner.removePrefix("/").removeSuffix(" data")}", making(damage))
    }

    // Whatever is missing in the table of the reader, nobody guesses it.
    @Test fun lz4hcTable(): Unit = lab.run {
        val image = accepted(wired(local()), 2).image.toPath().toRealPath()
        val table = LargeFile.open(image).use { paxReaderTable(it, PaxReaderProfile.LZ4_NOINLINE_4K) }
        fun seen(text: String) = PaxErofsSeen.of(text, "LZ4_NOINLINE_4K")
        val sound = seen(table)
        check(sound.requireCompressed(4096) == 2 && sound.nodes.count { it.xattrs!!.size == 2 } == 2 && sound.header.uuid == UUID)
        fun broken(what: String, text: String) {
            check(text != table) { "no fault in $what" }
            refused("The table of the separate reader has no valid $what") { seen(text) }
        }
        val rows = table.lines()
        val file = rows.first { it.endsWith("\tplain\t-") }
        val packed = rows.first { it.endsWith("\tlz4\t-") }
        val folder = rows.first { "\tD\t" in it }
        val link = rows.first { "\tL\t" in it }
        for (text in listOf("", table.dropLast(1), table + "\n", rows.drop(1).joinToString("\n"))) broken("beginning and end", text)
        check(sound.readSha256 == digest(Files.readAllBytes(image)) && sound.header.epochSeconds == EPOCH)
        broken("image digest", table.replace(sound.readSha256, sound.readSha256.uppercase()))
        broken("epoch", table.replace("epoch\t", "epoch\t-"))
        broken("uuid", table.replace("uuid\t", "id\t"))
        broken("node", table.replace(file, file.replace("\tF\t", "\tX\t")))
        broken("content", table.replace(file, file.replace("\tF\t", "\tD\t")))
        broken("target", table.replace(link, link.replace("->", "")))
        broken("list of paths", table.replace(link, file))
        // Each profile gets its own table and no other one.
        broken("beginning and end", table.replace("LZ4_NOINLINE_4K", "UNCOMPRESSED"))
        broken("beginning and end", table.replace("paxreader-table\t2", "paxreader-table\t1"))
        broken("beginning and end", table.replace("profile\tLZ4_NOINLINE_4K\n", ""))
        broken("beginning and end", table.replace(file + "\n", ""))
        broken("node", table.replace(file, file.substringBeforeLast('\t')))
        broken("attribute", table.replace("security.capability=", "security.capability:"))
        broken("form of a file", table.replace(packed, packed.replace("\tlz4\t", "\tzstd\t")))
        broken("form of a file", table.replace(packed, packed.replace("\tlz4\t", "\t-\t")))
        broken("form of a file", table.replace(folder, folder.replace(Regex("-\t-$"), "plain\t-")))
        broken("time", table.replace(file, file.dropLast(1) + "later"))
        refused("The separate reader found 1 nodes with a time of their own") { seen(table.replace(file, file.dropLast(1) + "own")).requireCompressed(4096) }
        refused("The separate reader found no compressed file among 25, and 2 are longer than a block") { seen(table.replace("\tlz4\t", "\tplain\t")).requireCompressed(4096) }
    }

    @Test fun failingTool(): Unit = lab.run {
        fails("mkfs.erofs exited 3", making("echo neutral refusal; exit 3"))
        fails("Run a wrote no image", making("exit 0"))
        // Its first superblock byte, which only fsck.erofs can refuse here.
        fails("fsck.erofs exited 1", making("$REAL \"\$@\" || exit 9; /usr/bin/printf '\\000' | /usr/bin/dd of=out.erofs bs=1 seek=1024 conv=notrunc 2>&1"))
        // A byte that only the checksum of the superblock covers, in its unused volume name. fsck.erofs 1.9 says so, looks at nothing else and still ends with 0.
        fails("fsck.erofs reported an error and exited 0", making("$REAL \"\$@\" || exit 9; /usr/bin/printf 'x' | /usr/bin/dd of=out.erofs bs=1 seek=1088 conv=notrunc 2>&1"))
        // The complete decoding is a second run of the program, and its answer counts as well.
        val w = wired(chain())
        w.pack.programs = PaxErofsPrograms(fsck = standIn("fsck.erofs", "[ \"\$1\" = --extract ] && exit 4; exec /usr/bin/fsck.erofs \"\$@\""))
        fails("fsck.erofs exited 4", w)
        // Output that is no text, and more of it than this JVM can hold. The reason is still the one of the program.
        fails("mkfs.erofs exited 3", making("printf '\\377 neutral'; exit 3"))
        fails("mkfs.erofs exited 3", making("/usr/bin/truncate -s 600000000 /dev/stdout && [ \$(/usr/bin/stat -Lc %s /dev/stderr) = 600000000 ] && exit 3; exit 9"))
        // What is shown of it: the end, with a sign in the place of every byte that is no text.
        val log = fresh().resolve("tool.log")
        fun said(vararg bytes: ByteArray) = ToolFailure("neutral", bytes.fold(Files.write(log, ByteArray(0))) { file, more -> Files.write(file, more, APPEND) }).said()
        check(said(byteArrayOf(-1, 0, 27), "\tneutral\n".toByteArray()) == "\uFFFD\uFFFD\uFFFD\tneutral\n" && said() == "")
        check(said(ByteArray(20_000) { 'a'.code.toByte() }, "the end".toByteArray()) == "a".repeat(16 * 1024 - 7) + "the end")
        Files.delete(log)
        check(ToolFailure("neutral", log).said().startsWith("The output cannot be read: java.nio.file.NoSuchFileException"))
    }

    // Programs get nothing from the environment of the build, and nothing that they do beside their own output goes unseen.
    @Test fun surroundings(): Unit = lab.run {
        val seen = fresh().toRealPath()
        // As the kernel has it: the shell of the stand-in adds variables of its own.
        val note = "/usr/bin/cat /proc/\$\$/environ >"
        val w = wired(chain())
        w.pack.programs = PaxErofsPrograms(mkfs = standIn("mkfs.erofs", "$note '$seen/mkfs'; exec $REAL \"\$@\""),
            fsck = standIn("fsck.erofs", "$note '$seen/fsck'; exec /usr/bin/fsck.erofs \"\$@\""))
        accepted(w)
        for (name in listOf("mkfs", "fsck")) {
            val variables = Files.readString(seen.resolve(name)).split('\u0000').filter { it.isNotEmpty() }.associate { it.substringBefore('=') to it.substringAfter('=') }
            check(variables.keys == setOf("GRADLE_USER_HOME", "HOME", "LC_ALL", "TMPDIR", "TZ") && variables["LC_ALL"] == "C" && variables["TZ"] == "UTC") { "$name got $variables" }
            val places = mapOf("GRADLE_USER_HOME" to "gradle-home", "HOME" to "home", "TMPDIR" to "tmp")
            check(places.all { (key, place) -> Path.of(variables.getValue(key)).run { startsWith(w.stages.toRealPath()) && endsWith("run-b/$place") } }) { "$name got $variables" }
        }

        // fsck.erofs only reads. The first run of it gets the image alone, the second one with --extract.
        fails("fsck must not change image bytes", checking("[ \"\$1\" = --extract ] || echo >> \"\$1\"; exit 0"))
        fails("fsck must not change image bytes", checking("[ \"\$1\" = --extract ] && echo >> \"\$2\"; exit 0"))

        // Both runs read the one private archive of the task, which nobody may write. Whoever does it all the same is found behind that very run, and the second one does not even start.
        val starts = seen.resolve("starts")
        accepted(making("echo >> ../pax/archive/image.tar; exec $REAL \"\$@\""))
        fails("The archive of run a was changed while it was packed", making("echo start >> '$starts'; /usr/bin/chmod 600 ../pax/archive/image.tar; echo >> ../pax/archive/image.tar; exec $REAL \"\$@\""))
        check(Files.readAllLines(starts).size == 1) { "a changed archive was packed" }

        // A reader that finds everything in its place and then adds a byte.
        val late = wired(chain())
        late.pack.reader.setFrom(changingReader(), late.pack.reader.files)
        fails("The image of g0171 differs from its control", late) { it.matches(Regex("The image of g0171 differs from its control: [0-9a-f]{64}")) }
    }

    // Somebody else puts a result into the same place while this one is made. An empty directory could be replaced by a move.
    @Test fun appeared(): Unit = lab.run {
        for (body in listOf("", "echo neutral > 'D/image.erofs';")) {
            val d = chain()
            val w = wired(d)
            w.pack.programs = PaxErofsPrograms(mkfs = standIn("mkfs.erofs", "/usr/bin/mkdir -p '${d.erofs}'; ${body.replace("D/", "${d.erofs}/")} exec $REAL \"\$@\""))
            refused("Another result appeared while this one was made") { pack(w) }
            check(names(d.erofs) == (if (body.isEmpty()) emptySet() else setOf("image.erofs")) && names(w.stages).isEmpty()) { "${names(d.erofs)} ${names(w.stages)}" }
            check(w.end == StepEnd.FAILED && w.answers.isEmpty()) { "a result was handed on" }
        }
    }

    @Test fun timeout(): Unit = lab.run {
        val started = System.nanoTime()
        fails("Timed out: mkfs.erofs", making("exec /usr/bin/sleep 60", limit = Duration.ofSeconds(3)))
        check(Duration.ofNanos(System.nanoTime() - started) < Duration.ofSeconds(45)) { "the program was not stopped" }
        check(ProcessHandle.current().children().noneMatch { it.isAlive && it.info().command().orElse("").endsWith("sleep") }) { "the program still runs" }
    }

    @Test fun occupied(): Unit = lab.run {
        val w = wired(chain())
        accepted(w)
        val lock = Files.createDirectory(w.stages.resolve(".erofs-lock"))
        fails("The stage is occupied by another run, or one was killed. Delete ${w.stages.toRealPath()} only if none is running", w, setOf(".erofs-lock"))
        Files.delete(lock)
        accepted(w)
    }

    @Test fun stale(): Unit = lab.run {
        // A real result, then a failure: nothing is left that could pass for the image of the changed archive.
        val w = wired(chain())
        accepted(w)
        val sound = Files.readAllBytes(w.delivery.tar)
        Files.write(w.delivery.tar, sound.copyOf(sound.size - 512))
        fails("Archive does not end after the current inventory", w)
        Files.write(w.delivery.tar, sound)

        // A link in its place is taken away and not followed.
        val elsewhere = Files.writeString(fresh().resolve("image.erofs"), STALE).parent
        Files.createSymbolicLink(w.delivery.erofs, elsewhere)
        accepted(w)
        check(names(elsewhere) == setOf("image.erofs") && !Files.isSymbolicLink(w.delivery.erofs))

        // Something else in that place is neither deleted nor packed over. The old result is gone all the same.
        val note = Files.writeString(w.delivery.erofs.resolve("note.txt"), "neutral\n")
        refused("Not a result of :pack: erofs/[note.txt]") { pack(w) }
        check(names(w.delivery.erofs) == setOf("note.txt") && Files.readString(note) == "neutral\n")
    }
}
