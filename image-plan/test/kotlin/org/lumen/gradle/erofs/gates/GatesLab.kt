// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.gates

import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.internal.TaskInternal
import org.gradle.api.internal.TaskOutputsInternal
import org.gradle.api.tasks.TaskProvider
import org.gradle.testfixtures.ProjectBuilder
import org.lumen.gradle.erofs.ErofsProfile
import org.lumen.gradle.erofs.PackagingTarget
import org.lumen.gradle.erofs.PreparedErofsIdentity
import org.lumen.gradle.erofs.packwire.PackWireBinding
import org.lumen.gradle.erofs.packwire.PackWireSource
import org.lumen.gradle.erofs.packwire.PackWireTasks
import org.lumen.gradle.erofs.packwire.registerPackWire
import org.lumen.gradle.erofs.paxreceipt.PaxReceiptBinding
import org.lumen.gradle.erofs.paxreceipt.PaxReceiptContract
import org.lumen.gradle.erofs.paxreceipt.PaxReceiptInputs
import org.lumen.gradle.erofs.paxreceipt.PaxReceiptVerify
import org.lumen.gradle.erofs.paxreceipt.registerPaxReceipt
import org.lumen.gradle.suite.StepEnd
import org.lumen.gradle.suite.buildWitness
import org.lumen.gradle.suite.witnessed
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.digest
import org.lumen.imageplan.packchain.PackChainSample
import org.lumen.imageplan.packchain.PackChainTables
import org.lumen.imageplan.packchain.archive
import org.lumen.imageplan.treebind.TreeBindReceipt
import org.lumen.imageplan.treebind.TreeBindRoot
import java.nio.file.Files
import java.nio.file.Path

// What all cases of gatesTest share: a delivery that the real producers wrote and both contracts, PackWire and PaxReceipt, accepted as
// a whole, and the two ways to ask them again after a fault. Neutral trees only: no image, no packer, no approval.
/** Two models with the same apps at the same places. */
internal const val FIRST = "g0171"
internal const val SECOND = "twin000"
internal const val LINK = "bin/neutral-link"
internal const val TOOL = "bin/neutral-tool" // where LINK points
internal const val BLOCK = 512
private const val EPOCH = 946684800L // the one that the archives of PackChainSample are written with
private val DOCUMENTS = listOf("inventory.tsv", "declarations.tsv", "fs_config", "file_contexts")

internal const val FOREIGN_MODEL = "Layout record belongs to another model"
internal const val EXTENSION = "path or label"
internal fun follows(name: String) = "$name does not follow from the current inventory"
internal fun recorded(name: String) = "packwire record '$name' does not match the current input"
internal fun receipted(name: String) = "Receipt '$name' does not describe the current input"

/** What the producers of one model left behind. Without a [made] the contents do not depend on the model. */
internal class Delivery(val root: Path, val model: String, private val made: Pair<PackChainSample, TreeBindReceipt>? = null) {
    val sample get() = checkNotNull(made).first
    val receipt get() = checkNotNull(made).second
    val tree: Path = root.resolve("tree")
    val documents: Path = root.resolve("documents")
    val layout: Path = document("layout.txt")
    val archives: Path = root.resolve("archive")
    val record: Path = root.resolve("packwire.txt")
    /** The approved plan, written by the exporter of the planner from the review alone. No delivery takes part in it. */
    val plan: Path = root.resolve("plan.txt")
    val report: Path = root.resolve("report.tsv")

    fun document(name: String): Path = documents.resolve(name)
    fun tar(): ByteArray = Files.readAllBytes(archives.resolve("image.tar"))
    fun nodes(): List<List<String>> = Files.readAllLines(document("inventory.tsv")).map { it.split('\t') }.filter { it.first() == "node" }
    fun position(path: String): Int = nodes().indexOfFirst { it[1] == path }.also { check(it >= 0) { "no node $path" } }
    fun differs(path: String, what: String) = "Archive entry ${position(path)}: $what differs from the current inventory"
}

/** Changes the only line that starts with [prefix]; null drops it, a line break adds one. The rows are [counted] again, otherwise only the count is refused. */
internal fun editLine(file: Path, prefix: String, counted: Boolean = true, change: (String) -> String?) {
    val lines = Files.readAllLines(file)
    val at = lines.indices.single { lines[it].startsWith(prefix) }
    val after = change(lines[at])
    check(after != lines[at]) { "no fault in ${file.fileName}" }
    val changed = lines.flatMapIndexed { index, line -> if (index == at) after?.split('\n').orEmpty() else listOf(line) }
    Files.write(file, if (counted && changed.size != lines.size && lines.last().startsWith("end\t")) changed.dropLast(1) + "end\t${changed.size - 5}" else changed)
}

/** Names the changed metadata in the layout record, as a repeated metadata stage would. */
internal fun rebind(d: Delivery) {
    val sums = mapOf("fsConfigSha256" to "fs_config", "fileContextsSha256" to "file_contexts").mapValues { digest(Files.readAllBytes(d.document(it.value))) }
    Files.write(d.layout, Files.readAllLines(d.layout).map { line -> line.substringBefore('=').let { name -> sums[name]?.let { "$name=$it" } ?: line } })
}

// A small TAR walk of its own, so that it cannot share a mistake with the code under test.
internal fun size(tar: ByteArray, header: Int) = String(tar, header + 124, 11, Charsets.US_ASCII).toInt(8)

/** Offset of the extension and of the header behind it, in the order of the inventory. */
internal fun entries(tar: ByteArray): List<Pair<Int, Int>> = buildList {
    var at = 0
    while (tar[at].toInt() != 0) {
        val extension = at
        check(tar[at + 156].toInt().toChar() == 'x')
        at += BLOCK + (size(tar, at) + BLOCK - 1) / BLOCK * BLOCK
        add(extension to at)
        at += BLOCK + (size(tar, at) + BLOCK - 1) / BLOCK * BLOCK
    }
}

/** The header at [at] with another type [flag], with the size of [body] and a right checksum, and [body] in whole blocks behind it. */
internal fun header(tar: ByteArray, at: Int, flag: Char, body: ByteArray? = null, change: ByteArray.() -> Unit = {}): ByteArray {
    val header = tar.copyOfRange(at, at + BLOCK).apply(change)
    header[156] = flag.code.toByte()
    if (body != null) body.size.toString(8).padStart(11, '0').toByteArray().copyInto(header, 124)
    header.fill(' '.code.toByte(), 148, 156)
    (header.sumOf { it.toInt() and 0xff }.toString(8).padStart(6, '0') + Char(0)).toByteArray().copyInto(header, 148)
    return header + (body?.run { copyOf((size + BLOCK - 1) / BLOCK * BLOCK) } ?: ByteArray(0))
}

/** Every end of a step but a good one, with the words of a refusal about it. */
internal val ENDS = listOf(null to "it was left out", StepEnd.FAILED to "it has not come to its end", StepEnd.KEPT to "Gradle has kept an earlier result")

/** The real tasks in one project. Their producers are placeholders, and the test decides how each of them ends. */
internal class Wired(
    val project: Project, val plan: TaskProvider<Task>, val audit: TaskProvider<Task>, val wire: PackWireTasks, val receipt: TaskProvider<PaxReceiptVerify>,
) {
    /** Lets [task] end like this by its own words: by all of its actions as Gradle runs them, by the first one alone, by the question about its key alone, or by nothing for one that was left out. */
    fun end(task: TaskProvider<out Task>, how: StepEnd? = StepEnd.RAN) {
        val own = task.get()
        when (how) {
            StepEnd.RAN -> own.actions.toList().forEach { it.execute(own) }
            StepEnd.FAILED -> own.actions.first().execute(own)
            StepEnd.KEPT -> check("witness" in own.inputs.properties) { "no part of its key asks the witness" }
            null -> Unit
        }
        check(project.buildWitness().get().end(own.path) == how) { "${own.path} says another end than $how" }
    }

    /** As if [task] had run, for a fault that lies before it. */
    fun pretend(task: TaskProvider<out Task>) = project.buildWitness().get().ended(task.get().path, emptyMap())

    val record: Path get() = wire.prepare.get().record.get().asFile.toPath()
    fun prepare() = wire.prepare.get().prepare()
    fun requireMetadata() = wire.requireMetadata.get().requireMetadata()

    /** What Gradle asks before it reuses a result of the consumer, whose action then does not run. */
    val reusable: Boolean
        get() = project.tasks.getByName("consumer").let { (it.outputs as TaskOutputsInternal).upToDateSpec.isSatisfiedBy(it as TaskInternal) }
}

internal class GatesLab(private val tables: PackChainTables, private val scratch: Path) {
    val planner = tables.planner
    private var serial = 0
    var refusals = 0
        private set

    fun fresh(): Path = Files.createDirectory(scratch.resolve("run${serial++}"))

    /** The neutral sample. Its apps differ from version to version, its links and its files with a capability do not. */
    fun sample(model: String = FIRST, links: Boolean = true, capabilities: Map<String, ULong> = emptyMap(), system: TreeBindRoot = TreeBindRoot.PARTITION,
               change: (String, Node) -> Node = { _, node -> node }) = PackChainSample(tables, model, links, change, system = system, capabilities = capabilities)

    /** A complete delivery by the real producers. It has to be accepted, or no refusal of the cases would mean anything. */
    fun deliver(model: String = FIRST, links: Boolean = true, capabilities: Map<String, ULong> = emptyMap(), system: TreeBindRoot = TreeBindRoot.PARTITION,
                change: (String, Node) -> Node = { _, node -> node }): Delivery {
        val sample = sample(model, links, capabilities, system, change)
        val root = fresh()
        val d = Delivery(root, sample.model, sample to sample.deliver(root))
        archive(root)
        sample.plan(d.plan)
        val (binding, tar) = accept(d) to d.tar()
        check(binding.entries == sample.nodes && binding.archiveSize == tar.size.toLong() && binding.archiveSha256 == digest(tar))
        sample.check(d.receipt, d.archives).requireExact()
        return d
    }

    /** The plan of a model without a delivery, or a second copy of one. */
    fun plan(sample: PackChainSample): Path = fresh().resolve("plan.txt").also(sample::plan)

    /** Both checks in their order. */
    fun accept(d: Delivery, plan: Path = d.plan): PaxReceiptBinding {
        Files.writeString(d.record, wire(d, plan = plan).render())
        return receipt(d, plan = plan)
    }

    private fun identity(model: String) = PreparedErofsIdentity(PackagingTarget("neutral", model, "neutral"), EPOCH,
        "00000000-0000-4000-8000-000000000001", "neutral-$model", "1.9.1", "1.9.1")

    /** [d] as PackWire reads it, with single inputs of another delivery. */
    fun wire(d: Delivery, model: String = d.model, plan: Path = d.plan, fsConfig: Path = d.document("fs_config"), fileContexts: Path = d.document("file_contexts"),
             layout: Path = d.layout): PackWireBinding =
        PackWireSource(d.tree, fsConfig, fileContexts, layout, plan, identity(model), ErofsProfile.PAX_LZ4HC_NOINLINE_V1, "a".repeat(64), "b".repeat(64)).bind()

    /** [d] as PaxReceipt reads it, with single inputs of another delivery. */
    fun receipt(d: Delivery, archives: Path = d.archives, model: String = d.model, plan: Path = d.plan, inventory: Path = d.document("inventory.tsv"),
                declarations: Path = d.document("declarations.tsv"), fsConfig: Path = d.document("fs_config"), fileContexts: Path = d.document("file_contexts"),
                layout: Path = d.layout, record: Path = d.record, reference: String? = null): PaxReceiptBinding =
        PaxReceiptContract.verify(archives, PaxReceiptInputs(inventory, declarations, fsConfig, fileContexts, layout, plan, record, model, EPOCH, reference))

    /** [tar] beside the receipt of [now], which names that archive too unless it is [kept]: only the content is left to compare. */
    fun forged(now: Delivery, tar: ByteArray, kept: Boolean = false): Path {
        val directory = fresh()
        Files.write(directory.resolve("image.tar"), tar)
        Files.write(directory.resolve("receipt.tsv"), Files.readAllLines(now.archives.resolve("receipt.tsv")).map {
            if (!kept && it.startsWith("image.tar\t")) "image.tar\t${tar.size}\t${digest(tar)}" else it
        })
        return directory
    }

    /** The tasks of [d], called directly: no nested build and nothing about its up-to-date checks. [reads] are the inputs that the plan task declares. */
    fun wired(d: Delivery, model: String = d.model, plan: Path = d.plan, reads: List<Path> = emptyList()): Wired {
        val project = ProjectBuilder.builder().withProjectDir(fresh().toFile()).withGradleUserHomeDir(fresh().toFile()).build()
        fun producer(name: String, output: Path, inputs: List<Path>, files: List<Path> = listOf(output)) = project.tasks.register(name) {
            it.inputs.files(inputs)
            it.outputs.file(output)
            it.witnessed(files.map(Path::toFile), declared = name == "plan")
        }
        val planned = producer("plan", plan, reads)
        val metadata = producer("metadata", d.documents, emptyList(), (DOCUMENTS + "layout.txt").map(d::document))
        val archived = producer("archive", d.archives, DOCUMENTS.map(d::document), listOf(d.archives.resolve("receipt.tsv")))
        fun document(name: String) = d.document(name).toFile()
        val wire = project.registerPackWire(identity(model), planned) {
            it.preparedTree.set(d.tree.toFile())
            it.fsConfig.set(document("fs_config"))
            it.fileContexts.set(document("file_contexts"))
            it.layoutRecord.set(d.layout.toFile())
            it.profile.set(ErofsProfile.PAX_LZ4HC_NOINLINE_V1)
            it.mkfsSha256.set("a".repeat(64))
            it.fsckSha256.set("b".repeat(64))
        }
        val receipt = project.registerPaxReceipt(model, planned, metadata, archived, wire.prepare) {
            it.archiveDirectory.set(d.archives.toFile())
            it.inventory.set(document("inventory.tsv"))
            it.declarations.set(document("declarations.tsv"))
            it.fsConfig.set(document("fs_config"))
            it.fileContexts.set(document("file_contexts"))
            it.layoutRecord.set(d.layout.toFile())
            it.packwireRecord.set(wire.prepare.flatMap { task -> task.record })
            it.epochSeconds.set(EPOCH)
        }
        return Wired(project, planned, producer("audit", d.report, emptyList()), wire, receipt).also {
            Files.createDirectories(it.record.parent)
            it.end(metadata)
            it.end(archived)
        }
    }

    /** The complete reason: a refusal for anything else is not the one under test. */
    fun refused(reason: String, block: () -> Any?) {
        val error = runCatching(block).exceptionOrNull() ?: error("accepted, expected '$reason'")
        check((error is IllegalArgumentException || error is IllegalStateException) && error.message == reason) { "expected '$reason', got $error" }
        count(reason)
    }

    fun count(reason: String?) {
        refusals++
        println("  REFUSED $reason")
    }

    fun bothRefuse(reason: String, d: Delivery, model: String = d.model, plan: Path = d.plan) {
        refused(reason) { wire(d, model, plan) }
        refused(reason) { receipt(d, model = model, plan = plan) }
    }

    /** One fault in a delivery of its own. */
    fun wireFault(reason: String, capabilities: Map<String, ULong> = emptyMap(), inject: (Delivery) -> Unit) =
        deliver(capabilities = capabilities).let { d -> inject(d); refused(reason) { wire(d) } }
    fun receiptFault(reason: String, capabilities: Map<String, ULong> = emptyMap(), inject: (Delivery) -> Unit) =
        deliver(capabilities = capabilities).let { d -> inject(d); refused(reason) { receipt(d) } }
}
