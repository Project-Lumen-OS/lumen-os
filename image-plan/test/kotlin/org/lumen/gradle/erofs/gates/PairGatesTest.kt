// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.gates

import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.attribute.PosixFilePermissions
import org.gradle.api.Task
import org.gradle.api.tasks.TaskProvider
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.gradle.erofs.paxhandover.PaxHandoverInputs
import org.lumen.gradle.erofs.paxhandover.bindPaxHandover
import org.lumen.gradle.suite.StepEnd
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.Here
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.ImageMetadataWriter
import org.lumen.imageplan.ImageMetadataWriter.Declaration
import org.lumen.imageplan.ImageMetadataWriter.Declarations
import org.lumen.imageplan.ImageMetadataWriter.Kind
import org.lumen.imageplan.ImageMetadataWriter.VerifiedInventory
import org.lumen.imageplan.ImageMetadataWriter.VerifiedNode
import org.lumen.imageplan.PrepackTreeAudit
import org.lumen.imageplan.PrepackTreeAudit.Binding
import org.lumen.imageplan.digest
import org.lumen.imageplan.packchain.PackChainTables
import org.lumen.imageplan.packchain.archive
import org.lumen.imageplan.packwire.PackWirePlanExport
import org.lumen.imageplan.paxexport.PaxExport
import org.lumen.imageplan.paxexport.PaxExportContent
import org.lumen.imageplan.treebind.TreeBind
import org.lumen.imageplan.treebind.TreeBindIssue
import org.lumen.imageplan.treebind.TreeBindKey
import org.lumen.imageplan.treebind.TreeBindPart
import org.lumen.imageplan.treebind.TreeBindRejected
import org.lumen.imageplan.treebind.TreeBindReview
import org.lumen.imageplan.treebind.TreeBindRoot

// The selected model decides which layout, base and partition a delivery has to name, and only the approved plan knows
// them. Every delivery below was written by the real producers and agrees with itself; the foreign ones are then renamed.
private const val COMMON_BASE = "NEUTRAL BASE OF TWO VERSIONS\n"

private const val OTHER_PLAN = "Approved plan belongs to another model"
private const val INVALID_PLAN = "Invalid approved plan"
private const val NO_PLAN = "Approved plan is missing or linked"
private const val FROM_DELIVERY = "BLOCKED: :plan takes what it should know by itself from layout.txt"
private const val OTHER_ARCHIVE = ":audit did not accept this archive for the requested root"

private fun unplanned(field: String, model: String) = "Layout record '$field' does not follow from the approved plan of $model"
/** [how] is one of [ENDS]. */
private fun notRun(task: String, how: String, danger: String = "") = "BLOCKED: :$task did not run in this build, $how$danger"
private fun notPlanned(how: String) = notRun("plan", how, ". The plans of two versions have the same size, so an earlier one could pass for this one")
private fun notAudited(how: String) = notRun("audit", how, ". The tree may be laid out for another root")

private fun value(file: Path, name: String) = Files.readAllLines(file).single { it.startsWith("$name=") }.substringAfter('=')

/** [from] with another value in one line. Null drops the line. */
private fun edited(from: Path, name: String, value: String?, to: Path = from): Path {
    val lines = Files.readAllLines(from)
    val after = lines.mapNotNull { if (!it.startsWith("$name=")) it else value?.let { new -> "$name=$new" } }
    check(after != lines) { "no fault in ${from.fileName}" }
    return Files.write(to, after)
}

/** All that a delivery says about its model is one line in two files. No byte of the rest has to change. */
private fun rename(d: Delivery, model: String) {
    for (file in listOf(d.layout, d.record)) edited(file, "modelId", model)
}

/** The files of [own] that a consumer reads, each with the same one of [other]. */
private fun places(own: Delivery, other: Delivery) = listOf("inventory.tsv", "declarations.tsv", "fs_config", "file_contexts", "layout.txt").map { own.document(it) to other.document(it) } +
    listOf("image.tar", "receipt.tsv").map { own.archives.resolve(it) to other.archives.resolve(it) }

private fun GatesLab.layout(model: String) = AppLayout.resolve(planner, model)

/** Contents that do not depend on the version, for a base that both versions have. */
private fun GatesLab.common(model: String, base: String = COMMON_BASE, partition: String = "system"): Delivery {
    val layout = layout(model)
    val d = Delivery(fresh(), model)
    val texts = layout.entries.associate { it.path to "neutral ${it.app}\n" }
    val folders = texts.keys.flatMap { path -> generateSequence(path) { it.substringBeforeLast('/', "") }.drop(1).takeWhile { it.isNotEmpty() } }
    val kinds = ((folders + "").associateWith { Kind.DIRECTORY } + texts.mapValues { Kind.REGULAR }).toSortedMap()
    for ((path, kind) in kinds) {
        val target = d.tree.resolve(path)
        if (kind == Kind.DIRECTORY) Files.createDirectory(target) else Files.writeString(target, texts.getValue(path), CREATE_NEW)
        Files.setPosixFilePermissions(target, PosixFilePermissions.fromString(if (kind == Kind.DIRECTORY) "rwxr-xr-x" else "rw-r--r--"))
    }
    val binding = ImageMetadataWriter.Binding(layout.identity, digest(base), partition)
    val census = VerifiedInventory(binding, kinds.map { (path, kind) -> VerifiedNode(path, kind, 0uL) }, setOf("system_file"))
    val declared = Declarations(binding, kinds.map { (path, kind) ->
        Declaration(path, ImageAttributes(if (kind == Kind.DIRECTORY) "0755" else "0644", 0, 0, "u:object_r:system_file:s0"))
    })
    PaxExport.export(layout, census, declared, PaxExportContent(binding, PaxExport.censusId(census), texts.mapValues { digest(it.value) }), d.documents)
    archive(d.root)
    PackWirePlanExport.export(plans(row(model)), model, d.plan)
    return d
}

/** One reviewed row. What it says about the descriptions of a tree plays no part in the plan. */
private fun GatesLab.row(model: String, change: (Binding) -> Binding = { it }): TreeBindReview {
    val none = digest("not used here")
    return TreeBindReview(TreeBindKey(model, "neutral-source", change(Binding(layout(model).identity, digest(COMMON_BASE), "system"))),
        none, none, none, emptySet())
}

private fun GatesLab.plans(vararg rows: TreeBindReview) = TreeBind(planner, emptyList(), rows.toList(), emptyList())

private fun GatesLab.unreviewed(issue: TreeBindIssue, part: TreeBindPart, plans: TreeBind, model: String = FIRST) {
    val target = fresh().resolve("plan.txt")
    val error = runCatching { PackWirePlanExport.export(plans, model, target) }.exceptionOrNull()
    check(error is TreeBindRejected && error.issue == issue && error.part == part) { "expected $issue $part, got $error" }
    check(Files.notExists(target)) { "a refused plan was written" }
    count(error.message)
}

/** What imageVerify does when [requested] is ordered. It leaves a report also of an archive that differs. */
private fun GatesLab.audit(d: Delivery, requested: TreeBindRoot, archives: Path = d.archives) {
    Files.deleteIfExists(d.report)
    val sample = sample(system = requested)
    val report = sample.check(sample.audit(d.root), archives)
    Files.write(d.report, listOf(report.summary()) + report.rows())
    report.requireExact()
}

/** A consumer behind all gates, which have really run. Only the end of the audit is still open, and with [gate] also that of another one, which came to this [end]. */
private fun GatesLab.consumer(d: Delivery, gate: (Wired) -> TaskProvider<out Task>? = { null }, end: StepEnd? = null): Pair<Wired, PaxHandoverInputs> {
    val tasks = wired(d)
    for (task in listOf(tasks.plan, tasks.wire.prepare, tasks.wire.requireMetadata, tasks.receipt)) tasks.end(task, if (task === gate(tasks)) end else StepEnd.RAN)
    val handover = tasks.project.objects.newInstance(PaxHandoverInputs::class.java)
    val consumer = tasks.project.tasks.register("consumer").get()
    consumer.bindPaxHandover(handover, tasks.wire, tasks.receipt, tasks.audit)
    check(tasks.audit.get() in consumer.taskDependencies.getDependencies(consumer)) { "the consumer does not wait for the audit" }
    check(handover.plan.get().asFile == d.plan.toFile()) { "the plan is no input of the consumer" }
    check(handover.report.get().asFile == d.report.toFile()) { "the report of the audit is no input of the consumer" }
    return tasks to handover
}

/** Every action that reads the plan has to stop, and none may leave a record behind. */
private fun GatesLab.tasksRefuse(reason: String, tasks: Wired) {
    refused(reason) { tasks.end(tasks.wire.prepare) }
    check(Files.notExists(tasks.record)) { "a refused run left a record" }
    tasks.pretend(tasks.wire.prepare)
    refused(reason) { tasks.end(tasks.wire.requireMetadata) }
    refused(reason) { tasks.end(tasks.receipt) }
}

private fun chainOf(lab: GatesLab, model: String) = lab.deliver(model)
private fun commonOf(lab: GatesLab, model: String) = lab.common(model)

class PairGatesTest {
    @TempDir lateinit var scratch: Path
    private val lab by lazy { GatesLab(PackChainTables(Here.teachingTables), scratch.toRealPath()) }

    @Test fun ownPlan(): Unit = lab.run {
        for (make in listOf(::chainOf, ::commonOf)) {
            val models = listOf(FIRST, SECOND).map { model ->
                val d = make(this, model)
                check(accept(d).layoutId == layout(model).identity)
                check(Files.readAllLines(d.plan).drop(1) == Files.readAllLines(d.layout).subList(1, 5)) { "plan and record name different values" }
                println("  ACCEPTED ${d.model}")
                Files.readAllLines(d.plan)
            }
            // One base and one partition for both models. Only the layout tells their plans apart.
            check(models[0].zip(models[1]).filter { (a, b) -> a != b }.map { it.first.substringBefore('=') } == listOf("modelId", "layoutId"))
        }
    }

    // The finding of /102: a complete delivery of the other model passed after one line was changed.
    @Test fun foreignDelivery(): Unit = lab.run {
        for (make in listOf(::chainOf, ::commonOf)) for ((selected, foreign) in listOf(FIRST to SECOND, SECOND to FIRST)) {
            val own = make(this, selected)
            val other = make(this, foreign)
            accept(own)
            accept(other)
            bothRefuse(FOREIGN_MODEL, other.also { edited(it.plan, "modelId", own.model) }, own.model)
            rename(other, own.model)
            bothRefuse(unplanned("layoutId", own.model), other, own.model, own.plan)
        }
    }

    @Test fun commonImage(): Unit = lab.run {
        val (first, second) = listOf(FIRST, SECOND).map { common(it) }
        val seen = listOf(first, second).map { accept(it) }
        check(first.tar().contentEquals(second.tar()) && seen[0].archiveSha256 == seen[1].archiveSha256 && seen[0].layoutId != seen[1].layoutId)
        for (name in listOf("treeSha256", "baseArtifactSha256", "partition")) check(value(first.record, name) == value(second.record, name)) { name }
        // The archive itself names no model. The one of the other model is as good as the own one.
        Files.write(first.archives.resolve("image.tar"), second.tar())
        receipt(first)
        println("  ACCEPTED one archive for two models ${seen[0].archiveSha256}")
    }

    // Consistent in itself and with the right name and layout, but not for the base or the partition of the plan.
    @Test fun base(): Unit = lab.run {
        val d = common(FIRST, base = "ANOTHER NEUTRAL BASE\n")
        accept(d, edited(d.plan, "baseArtifactSha256", digest("ANOTHER NEUTRAL BASE\n"), d.root.resolve("other-plan.txt")))
        bothRefuse(unplanned("baseArtifactSha256", d.model), d)
    }

    @Test fun partition(): Unit = lab.run {
        val d = common(FIRST, partition = "vendor")
        accept(d, edited(d.plan, "partition", "vendor", d.root.resolve("other-plan.txt")))
        bothRefuse(unplanned("partition", d.model), d)
    }

    @Test fun planFile(): Unit = lab.run {
        val own = deliver(FIRST)
        val other = deliver(SECOND)
        accept(own)
        bothRefuse(OTHER_PLAN, own, plan = other.plan)
        bothRefuse(unplanned("layoutId", own.model), own, plan = edited(other.plan, "modelId", own.model, other.root.resolve("renamed.txt")))
        val text = Files.readString(own.plan)
        val id = value(own.plan, "layoutId")
        val faults = listOf(text.removeSuffix("\n"), text + "partition=system\n", text.replace("\n", "\r\n"), text.replace("partition=system\n", ""),
            text.replace("packwire-plan-v1", "packwire-layout-v1"), text.replace(id, id.uppercase()), text.replace(id, id.drop(1)), "")
        for ((index, fault) in faults.withIndex()) {
            check(fault != text)
            bothRefuse(INVALID_PLAN, own, plan = Files.writeString(own.root.resolve("fault$index.txt"), fault))
        }
        // The record of the delivery is no plan, not even its own.
        bothRefuse(INVALID_PLAN, own, plan = own.layout)
        bothRefuse(NO_PLAN, own, plan = own.root.resolve("absent.txt"))
        bothRefuse(NO_PLAN, own, plan = Files.createSymbolicLink(own.root.resolve("link.txt"), own.plan))
        bothRefuse(NO_PLAN, own, plan = own.documents)
    }

    // The second finding of /102: everything else in the record of PackWire was compared, its model was not.
    @Test fun recordModel(): Unit = lab.run {
        val d = common(FIRST)
        accept(d)
        val sound = Files.readAllBytes(d.record)
        for (model in listOf(SECOND, null)) {
            edited(d.record, "modelId", model)
            refused(recorded("modelId")) { receipt(d) }
            Files.write(d.record, sound)
        }
        receipt(d)
    }

    // The plan exists only for a model with one reviewed row, and only if that row is about the layout of this very model.
    @Test fun modelReview(): Unit = lab.run {
        unreviewed(TreeBindIssue.NO_REVIEW, TreeBindPart.REVIEW, plans(row(SECOND)))
        unreviewed(TreeBindIssue.AMBIGUOUS_REVIEW, TreeBindPart.REVIEW, plans(row(FIRST), row(FIRST) { it.copy(baseArtifactSha256 = digest("another")) }))
        unreviewed(TreeBindIssue.LAYOUT, TreeBindPart.REVIEW, plans(row(FIRST) { it.copy(layoutId = layout(SECOND).identity) }))
        unreviewed(TreeBindIssue.PARTITION, TreeBindPart.REVIEW, plans(row(FIRST) { it.copy(partition = "vendor") }))
        unreviewed(TreeBindIssue.SELECTION, TreeBindPart.REVIEW, plans(row(FIRST)), "g0000")
        unreviewed(TreeBindIssue.SELECTION, TreeBindPart.REVIEW, plans(row(FIRST)), "held000")
        val both = plans(row(FIRST), row(SECOND))
        val target = fresh().resolve("plan.txt")
        PackWirePlanExport.export(both, SECOND, target)
        check(value(target, "layoutId") == layout(SECOND).identity)
        check(runCatching { PackWirePlanExport.export(both, FIRST, target) }.exceptionOrNull() is FileAlreadyExistsException)
    }

    @Test fun tasks(): Unit = lab.run {
        val own = deliver(FIRST)
        // The file of an earlier build is still there when the step was left out, failed or found nothing to do.
        for ((end, how) in ENDS) tasksRefuse(notPlanned(how), wired(own).also { it.end(it.plan, end) })
        wired(own).run { for (task in listOf(plan, wire.prepare, wire.requireMetadata, receipt)) end(task) }

        for (reads in listOf(own.layout, own.documents, own.root)) {
            tasksRefuse(FROM_DELIVERY, wired(own, reads = listOf(reads)).also { it.end(it.plan) })
        }
        tasksRefuse(FROM_DELIVERY, wired(own, plan = own.layout).also { it.end(it.plan) })

        val other = deliver(SECOND)
        accept(other)
        rename(other, own.model)
        tasksRefuse(unplanned("layoutId", own.model), wired(other, own.model, own.plan).also { it.end(it.plan) })
    }

    @Test fun handover(): Unit = lab.run {
        val own = deliver(FIRST)
        val other = deliver(SECOND)
        accept(other)
        val (tasks, handover) = consumer(own)
        audit(own, TreeBindRoot.PARTITION)
        tasks.end(tasks.audit)
        val stage = fresh()
        check(handover.open(stage).layoutId == layout(FIRST).identity)
        check(Files.readAllBytes(stage.resolve("pax/plan.txt")).contentEquals(Files.readAllBytes(own.plan)))
        // After the receipt check, before the copy: the consumer compares its own copies with the plan again.
        rename(other, own.model)
        for ((to, from) in places(own, other)) Files.write(to, Files.readAllBytes(from))
        refused(unplanned("layoutId", own.model)) { handover.open(fresh()) }
    }

    // The same model, plan and root, with one other mode in the tree: the complete delivery of another build, which agrees with itself, its record and its audit. Only the digests of the steps of this build tell it apart.
    @Test fun anotherBuild(): Unit = lab.run {
        val own = deliver(FIRST)
        val later = deliver(FIRST) { path, node -> if (path == "etc/neutral.conf") node.copy(attributes = node.attributes.copy(mode = "0600")) else node }
        fun audited(d: Delivery) = d.sample.check(d.sample.audit(d.root), d.archives).also { it.requireExact() }.let { Files.write(d.report, listOf(it.summary()) + it.rows()) }
        for (d in listOf(own, later)) audited(d)
        val (tasks, handover) = consumer(own)
        tasks.end(tasks.audit)
        handover.open(fresh())
        // Every file alone is found by what it says. All of them together say nothing that is wrong.
        val places = places(own, later) + (tasks.record to later.record) + (own.report to later.report)
        for ((to, from) in places) Files.write(to, Files.readAllBytes(from))
        refused("BLOCKED: declarations.tsv is not as :paxReceiptVerify_$FIRST left it in this build") { handover.open(fresh()) }
        // The same before the receipt check: what it finds agrees with itself, and no step of this build has left it.
        val early = deliver(FIRST)
        val steps = wired(early)
        for (task in listOf(steps.plan, steps.wire.prepare)) steps.end(task)
        for ((to, from) in places(early, later)) Files.write(to, Files.readAllBytes(from))
        Files.writeString(steps.record, wire(early).render())
        refused("BLOCKED: declarations.tsv is not as :metadata left it in this build") { steps.end(steps.receipt) }
    }

    // One model laid out for both roots of the system directory. Their plan is the same file, so everything before the
    // audit accepts either of them, and only the audit of the order can tell which one was requested.
    @Test fun requestedRoot(): Unit = lab.run {
        val laid = TreeBindRoot.entries.associateWith { deliver(system = it) }
        check(laid.values.map { Files.readString(it.plan) }.distinct().size == 1) { "the plan names a root" }
        check(laid.values.map { accept(it).archiveSha256 }.distinct().size == 2) { "one archive for two roots" }
        for ((requested, own) in laid) {
            val other = laid.getValue(TreeBindRoot.entries.single { it != requested })
            println("  ORDER $requested")

            // The other layout under this order: every earlier check has passed inside consumer(), the audit fails.
            val (misled, foreign) = consumer(other)
            val failure = runCatching { audit(other, requested) }.exceptionOrNull()
            check(failure is PrepackTreeAudit.Mismatch && Files.notExists(other.report)) { "expected a refused tree, got $failure" }
            println("  REFUSED ${failure.message}")
            misled.end(misled.audit, StepEnd.FAILED)
            check(!misled.reusable) { "a result was reused after a refused audit" }
            refused(notAudited("it has not come to its end")) { foreign.open(fresh()) }

            // A report alone: an audit that was left out, that failed, or whose result was kept has not looked at the tree in this build.
            audit(own, requested)
            for ((end, how) in ENDS) {
                val (blind, closed) = consumer(own)
                blind.end(blind.audit, end)
                check(!blind.reusable) { "a result was reused after an audit: $how" }
                refused(notAudited(how)) { closed.open(fresh()) }
            }
            // The same for the two other gates, although every input of the consumer is as before.
            for ((end, how) in ENDS) {
                val (unproven, one) = consumer(own, { it.wire.requireMetadata }, end)
                val (unchecked, two) = consumer(own, { it.receipt }, end)
                for (tasks in listOf(unproven, unchecked)) {
                    tasks.end(tasks.audit)
                    check(!tasks.reusable) { "a result was reused without a gate: $how" }
                }
                refused(notRun("packwireRequireMetadata_${own.model}", how, ". The profile may lose Android metadata")) { one.open(fresh()) }
                refused(notRun("paxReceiptVerify_${own.model}", how)) { two.open(fresh()) }
            }
            val (tasks, handover) = consumer(own)
            tasks.end(tasks.audit)
            check(tasks.reusable) { "an audited result is never reused" }
            fun accepted() {
                val opened = handover.open(fresh())
                check(Files.readAllBytes(opened.archive).contentEquals(own.tar()) && opened.archiveSha256 == digest(own.tar()))
                println("  ACCEPTED $requested ${opened.archiveSha256}")
            }
            accepted()

            // The complete other delivery after the audit. It agrees with itself, with the plan and with its packwire record.
            val places = places(own, other) + (tasks.record to other.record)
            val before = places.associate { (to, _) -> to to Files.readAllBytes(to) }
            for ((to, from) in places) Files.write(to, Files.readAllBytes(from))
            refused(OTHER_ARCHIVE) { handover.open(fresh()) }
            for ((to, bytes) in before) Files.write(to, bytes)
            accepted()

            // The audit of the other order, one that found differences, and reports that are not the line of an exact archive.
            val sound = Files.readString(own.report)
            audit(other, TreeBindRoot.entries.single { it != requested })
            val differs = runCatching { audit(own, requested, other.archives) }.exceptionOrNull()
            check(differs is IllegalStateException && differs.message!!.startsWith("PACKREAD DIFFERENT ")) { "$differs" }
            val faults = listOf(Files.readString(own.report), Files.readString(other.report), sound.replace("model=${own.model} ", "model=$SECOND "),
                sound + sound, sound.removeSuffix("\n"), sound.replace("read=", "read=-"), "")
            for (fault in faults) {
                check(fault != sound)
                Files.writeString(own.report, fault)
                refused(OTHER_ARCHIVE) { handover.open(fresh()) }
            }
            Files.delete(own.report)
            refused("report.tsv is missing or linked") { handover.open(fresh()) }
            Files.writeString(own.report, sound)
            accepted()
            for (d in laid.values) Files.deleteIfExists(d.report)
        }
    }
}
