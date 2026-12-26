// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packchain

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.AppProjection
import org.lumen.imageplan.Bench
import org.lumen.imageplan.Here
import org.lumen.imageplan.ImageVariant
import org.lumen.imageplan.createPrivateDirectory
import org.lumen.imageplan.dirbind49.DirBindIssue
import org.lumen.imageplan.dirbind49.DirBindRejected
import org.lumen.imageplan.dirpolicy.DirPolicyRule
import org.lumen.imageplan.dirpolicy.dirPolicyDirectories
import org.lumen.imageplan.inputreceipt.InputReceiptIssue
import org.lumen.imageplan.inputreceipt.InputReceiptPart
import org.lumen.imageplan.inputreceipt.InputReceiptProblem
import org.lumen.imageplan.inputreceipt.InputUse
import org.lumen.imageplan.packchain.PackRouteIssue.*
import org.lumen.imageplan.projectionbind.ProjectionBindIssue
import org.lumen.imageplan.projectionbind.ProjectionBindRejected
import org.lumen.imageplan.receiptbind.ReceiptBindRefused
import org.lumen.imageplan.taken
import org.lumen.imageplan.treebind.TreeBindIssue
import org.lumen.imageplan.treebind.TreeBindRejected
import org.lumen.imageplan.treebind.TreeBindRoot
import org.lumen.imageplan.treebind.TreeBindRootIssue
import org.lumen.imageplan.treebind.TreeBindRootRejected

// The complete route from published producers to a compared archive, in one JVM. One model of each recipe: most declare every
// attribute of their apps, the others stop before the documents. The trees of all models are worked out by matrixStage from the real
// packages and bases. The packages here are the neutral files of ProducerBindTest. No APK, real base or image.
private const val MODEL = "g0082"
private const val SPARE = "etc/added.conf"
private const val OWN = "priv-app/LumenHome"
private const val SHARED = "product/overlay"

private class RouteLab(module: Path, private val scratch: Path) {
    private val bench = Bench(module, scratch)
    private val tables = PackChainTables(module.resolve("registry.toml"))
    val planner = tables.planner
    val set by lazy(::published)
    var refused = 0

    /** With the trees of all models, as a stage has them. */
    fun published(): AppProjection = bench.projection().also { createPrivateDirectory(it.root); it.prepare(); it.verify() }
    fun fresh(): Path = Files.createTempDirectory(scratch, "route-")
    fun sample(model: String = MODEL, set: AppProjection = this.set, system: TreeBindRoot = TreeBindRoot.PARTITION) =
        PackChainSample(tables, model, projection = set, system = system)

    /** A sound stage and base. Only the request or the producers differ from case to case. */
    fun staged(sample: PackChainSample): Path = fresh().also {
        Files.writeString(it.resolve("base.bin"), "NEUTRAL BASE, NOT AN IMAGE\n")
        sample.stage(it.resolve("tree"))
    }

    fun PackChainSample.admit(root: Path, set: AppProjection, rules: List<DirPolicyRule> = this.rules, use: InputUse = InputUse.PACKAGING,
                              system: TreeBindRoot? = TreeBindRoot.PARTITION) =
        request(root.resolve("base.bin"), rules, use, system).let { (route, request) -> route.admit(request, root.resolve("tree"), set.taken(request.subject.model)) }

    inline fun <reified T : Throwable> refuse(action: () -> Unit): T {
        val e = runCatching(action).exceptionOrNull()
        check(e is T) { "expected ${T::class.java.simpleName}, got $e" }
        refused++
        return e
    }
}

class PackRouteTest {
    @TempDir lateinit var scratch: Path
    private val lab by lazy { scratch.toRealPath().let { RouteLab(Here.teachingModule(it), it) } }

    // Producers, stage, documents, archive, its independent reading and the comparison of every node.
    // The recipe says what is asked of a model, so the first model of each one stands for the others.
    @Test fun everyRecipe(): Unit = lab.run {
        val rows = planner.registry.planned().distinctBy { it.recipe }
        check(rows.map { it.capabilities.abi }.toSet().size == 2 && rows.map { it.capabilities.fs }.toSet() == setOf("erofs", "ext4")) { "$rows" }
        var placed = 0
        val undeclared = mutableListOf<String>()
        // An archive does not name its model: models with the same apps in the same places share one, and no others do.
        val archives = mutableMapOf<String, Map<String, String>>()
        var exact = 0
        for (system in TreeBindRoot.entries) for (row in rows) {
            val sample = sample(row.id, system = system)
            val root = fresh()
            if (row.recipe in listOf("hb", "play6")) {
                // The sample supplies an owner and a label of its own. Nobody declared them, so nothing is handed over.
                val e = refuse<IllegalStateException> { sample.deliver(root) }
                check(e.message!!.startsWith("APPLABELS UNCONFIRMED model=${sample.model} ") && Files.notExists(root.resolve("documents"))) { "$e" }
                undeclared += sample.model
                continue
            }
            val report = sample.check(sample.deliver(root), archive(root))
            report.requireExact()
            val pins = sample.contents.associate { it.app to it.sha256 }
            val apps = system.place(sample.layout).associate { it.path to pins.getValue(it.app) }
            check(report.nodes == sample.nodes && archives.getOrPut(report.subject.imageSha256) { apps } == apps)
            exact++
            placed += sample.layout.entries.size
        }
        val roots = TreeBindRoot.entries.size
        val (open, declared) = rows.partition { it.recipe in listOf("hb", "play6") }
        check(exact == roots * declared.size && undeclared.size == roots * open.size && undeclared.toSet().size == open.size)
        check(placed == roots * declared.sumOf { it.apps.placed(ImageVariant.PUBLIC).size } && archives.values.toSet().size == archives.size)
    }

    // The route must not fall back to contents that only promise the pin of a producer.
    @Test fun producers(): Unit = lab.run {
        val set = published()
        val sample = sample(set = set)
        val root = staged(sample)
        val (layout, apks) = set.jobs.getValue(MODEL)
        sample.admit(root, set)
        for (apk in apks) {
            val good = Files.readAllBytes(apk.file)
            Files.write(apk.file, good + 0)
            // The same tree with the same contents passes without the producers, so the refusal is theirs.
            val (route, request) = sample.request(root.resolve("base.bin"))
            route.check(request, root.resolve("tree"), sample.contents)
            val e = refuse<ProjectionBindRejected> { sample.admit(root, set) }
            check(e.issue == ProjectionBindIssue.PRODUCER && e.app == apk.app)
            Files.write(apk.file, good)
        }
        val admitted = sample.admit(root, set)
        check(admitted.apps.receipt.recipes.keys == layout.required.toSet() && admitted.checked.tree === admitted.apps.receipt.apks.tree)
    }

    @Test fun comparison(): Unit = lab.run {
        val sample = sample()
        val root = staged(sample)
        check(sample.admit(root, set).apps.input.use == InputUse.PACKAGING)
        val e = refuse<ReceiptBindRefused> { sample.admit(root, set, use = InputUse.LOCAL_COMPARISON) }
        check(e.refusal.issues == setOf(InputReceiptIssue(InputReceiptPart.USE, InputReceiptProblem.OTHER_USE)))
    }

    // Where the system directory lies has to be recorded, even if the directory names suggest an answer.
    @Test fun root(): Unit = lab.run {
        val sample = sample()
        val root = staged(sample)
        sample.admit(root, set)
        check(refuse<TreeBindRootRejected> { sample.admit(root, set, system = null) }.issue == TreeBindRootIssue.NO_PROOF)
        for (stated in TreeBindRoot.entries) {
            val other = TreeBindRoot.entries.single { it != stated }
            val moved = sample(system = other)
            val e = refuse<TreeBindRejected> { moved.admit(staged(moved), set, system = stated) }
            check(e.issue == TreeBindIssue.CHANGE_MISSING && e.relativePath == stated.place(sample.layout).first().path)
        }
    }

    // Both kinds of directory, each without an answer, with another one and with one too many.
    @Test fun directories(): Unit = lab.run {
        val sample = sample()
        val root = staged(sample)
        val own = dirPolicyDirectories(sample.layout).map { it.path }.toSet()
        check(OWN in own && SHARED !in own && sample.rules.map { it.path }.containsAll(listOf(OWN, SHARED)))
        fun rules(path: String, change: (DirPolicyRule) -> DirPolicyRule?) = sample.rules.mapNotNull { if (it.path == path) change(it) else it }
        fun admit(rules: List<DirPolicyRule>) { sample.admit(root, set, rules) }
        fun shared(issue: PackRouteIssue, path: String, rules: List<DirPolicyRule>) {
            val e = refuse<PackRouteRejected> { admit(rules) }
            check(e.issue == issue && e.relativePath == path) { "expected $issue $path, got $e ${e.relativePath}" }
            check(path !in "$e") { "a path in the default text" }
        }
        val wrong = listOf<(DirPolicyRule) -> DirPolicyRule>({ it.copy(mode = "0700") }, { it.copy(uid = 7) }, { it.copy(gid = 7) },
            { it.copy(label = "u:object_r:neutral_conf:s0") })
        val silent = listOf<(DirPolicyRule) -> DirPolicyRule?>({ null }, { it.copy(mode = null) }, { it.copy(uid = null) }, { it.copy(gid = null) },
            { it.copy(label = null) }, { it.copy(open = setOf("neutral")) })
        for (rule in sample.rules) for (change in silent + wrong) {
            val changed = rules(rule.path, change)
            if (rule.path in own) check(refuse<DirBindRejected> { admit(changed) }.issue == DirBindIssue.DIRECTORIES)
            else shared(if (change in silent) SHARED_UNDECIDED else SHARED_DIFFERENT, rule.path, changed)
        }
        // The same answer from two sources is one answer. Two answers are none.
        val again = sample.rules.single { it.path == SHARED }
        admit(sample.rules + again.copy(source = "neutral:2"))
        shared(SHARED_UNDECIDED, SHARED, sample.rules + again.copy(mode = "0700"))
        shared(RULE_UNUSED, "etc", sample.rules + again.copy(path = "etc"))
    }

    // The stage changed after it was prepared, in the file of a producer and beside it.
    @Test fun stage(): Unit = lab.run {
        val sample = sample()
        for (path in listOf(SPARE, sample.layout.entries.first().path)) {
            val root = staged(sample)
            Files.write(root.resolve("tree").resolve(path), Files.readAllBytes(root.resolve("tree").resolve(path)) + 0)
            refuse<IllegalStateException> { sample.admit(root, set) }
        }
    }
}
