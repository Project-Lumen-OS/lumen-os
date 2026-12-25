// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import org.lumen.imageplan.AppAssignment
import org.lumen.imageplan.AppLabels
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.PackageIdentity
import org.lumen.imageplan.PairPackages
import org.lumen.imageplan.Planner
import org.lumen.imageplan.inputreceipt.RestoredBase
import org.lumen.imageplan.packchain.PackAdmitted
import org.lumen.imageplan.packchain.PackExt4
import org.lumen.imageplan.packchain.PackExt4Facts
import org.lumen.imageplan.packchain.PackHandoff
import org.lumen.imageplan.packinputs.PackInputsIssue.*
import org.lumen.imageplan.packread.PackReadCompare
import org.lumen.imageplan.systemlayer.LayerChange
import org.lumen.imageplan.systemlayer.LayerGround
import org.lumen.imageplan.systemlayer.LayerModel
import org.lumen.imageplan.systemlayer.LayerTables
import org.lumen.imageplan.systemlayer.LayerTerm
import org.lumen.imageplan.systemlayer.LayerTools
import org.lumen.imageplan.systemlayer.layerLeastFree
import org.lumen.tracks.ext4reader.BaseTree
import org.lumen.tracks.imageanswers.AnswerRow as Row
import org.lumen.tracks.imageanswers.BaseOrigin
import org.lumen.tracks.imageanswers.ImageAnswer
import org.lumen.tracks.paxreader.BLOCK
import org.lumen.tracks.paxreader.PaxReaderImage
import org.lumen.tracks.paxreader.PaxReaderProfile
import org.lumen.tracks.paxreader.PaxReaderType

/** The registry and the labels of its apps. A build has those of its module. The check of the matrix brings the pairs that every table knows. */
internal class PackRegistry(val planner: Planner, labels: () -> AppLabels) {
    val labels by lazy(labels)

    companion object {
        fun load(module: Path) = module.resolve("registry.toml").let { file -> Planner.load(file).let { planner -> PackRegistry(planner) { AppLabels.load(planner.registry, file.resolveSibling("app-labels.tsv")) } } }
    }
}

/** What the registry, the tables, the records of the base and the order say about one pair. Every process of the chain reads all of it for itself. */
internal class PackSources(private val module: Path, val order: PackOrder, private val pair: String, private val tools: LayerTools = LayerTools.Real, private val shared: PackShared = PackShared(module, order)) {
    private val registry = shared.registry
    val planner get() = registry.planner
    val layout: AppLayout = pair.split('-', limit = 2).let { cells ->
        demand(cells.size == 2, PAIR, "$pair is no model with a stock")
        AppLayout.resolve(planner, cells[0], cells[1])
    }
    private val profile = layout.declaration.profile
    /** What the version of a release is asked more, null for a checking build. */
    val release: PackRelease? = PackRelease.of(order, profile, layout.declaration.stock)
    private val model: LayerModel = shared.model(profile.id)
    val tables: LayerTables get() = shared.tables
    val places: PackPlaces = order.places(model.base)
    private val base: PackBase = shared.base(model, layout)
    val packages: PairPackages = shared.packages(pair)

    /** What the finished packages say about themselves, by their app. */
    private val identities: Map<String, PackageIdentity> = packages.apks.associate { apk -> apk.app to (tools.identity(apk.file) ?: shared.assigned.identity(apk.recipe)) }
    val records = PackRecords(base, layout, model, order, identities, shared.reviews.of(pair))
    /** Null for a build stage, whose answers say nothing more. */
    val origin: String? = base.origin.name.takeIf { name -> BaseOrigin.entries.any { it.name == name && it.said } }

    /** Every file that a row names is there, and the texts among them fit the rows, before anything of the base is looked at. */
    val layer: PackLayer by lazy { PackLayer(if (base.own == null) shared.tables.plan(profile.id) else shared.tables.plan(profile.id, base.own::into), order.files, records, tools) }

    /** Without a [change] as the base and the apps alone make it. That is enough for the documents and never for the review of a layer. */
    fun inputs(change: LayerChange? = null, reviewed: LayerChange? = change, packages: PairPackages = this.packages) = PackInputs(planner, registry.labels, layout, records, packages.contents(), change, reviewed, shared.accepted(base))

    /** What is packed, after every question about the unsigned tree: that tree as it is, or with the signed files in it that the order of this build names. */
    fun delivery(inputs: PackInputs, change: LayerChange): PackDelivery = order.signed?.let { PackSigning(this, inputs, change).signed(it) } ?: PackDelivery(inputs, change, packages)

    /** The package files by their place in the partition. */
    val placed: Map<String, Path> get() = packages.apks.associate { it.app to it.file }.let { files -> layout.entries.zip(records.root.place(layout)).associate { (entry, placed) -> placed.path to files.getValue(entry.app) } }

    /** Every finished package is what apps.tsv says about it, so none of another app or version gets in. A release asks the published codes too. */
    fun requirePackages() {
        for (apk in packages.apks) shared.assigned.identity(apk.recipe).let { declared ->
            demand(identities.getValue(apk.app) == declared, PACKAGE_VERSION, "${apk.app} is ${identities[apk.app]}, and apps.tsv has ${apk.recipe} as $declared")
        }
        release?.requirePackages(layout, identities)
    }

    /** The inputs with the change of the layer. The files of the base tree are compared with the records. */
    fun complete(): Pair<PackInputs, LayerChange> {
        val tree = places.tree.resolve(BaseTree.TREE_NAME)
        base.own?.requireTree(tree.resolve(records.root.prefix))
        val change = layer.change(placed, tree)
        val reviewed = if (records.reviewed == records.layer) change else layer.change(placed, tree, values = records.reviewed)
        return inputs(change, reviewed).also { it.requireDirectories(); it.requireWhole() } to change
    }

    /** Which packages went into the image, for stage.tsv: the app, the build that made it, its bytes and its version code. */
    fun rows(): List<List<String>> = packages.apks.map { apk -> Row.PACKAGE.row(apk.app, apk.recipe, apk.pin, identities[apk.app]?.code ?: Row.NONE) }

    /** Every file of the checkout, of the inputs and of the packages that decided the image, with its SHA-256, so that a later build knows whether it is still the same one. */
    fun files(): List<Pair<String, String>> = packages.apks.map { "${it.file}" to it.pin } + layer.inputs.files(order.files)
}

/** What several pairs of one process have in common, each read once. */
internal class PackShared(private val module: Path, private val order: PackOrder, val registry: PackRegistry = PackRegistry.load(module), val tables: LayerTables = LayerTables.load(module.resolve("layer"), order.files), assignment: AppAssignment? = null) {
    val assigned: AppAssignment by lazy { assignment ?: finished.assigned(registry.planner) }
    val reviews: PackReviews by lazy { PackReviews.load(module) }
    val restored: RestoredBases by lazy { RestoredBases.load(module) }
    private val finished by lazy { PackPackages(order.packages) }
    private val bases = mutableMapOf<String, PackBase>()

    fun model(id: String): LayerModel = tables.models[id] ?: throw PackInputsRefused(PAIR, "layer/models.tsv has no $id")
    fun packages(pair: String): PairPackages = finished.of(assigned, pair)

    /** What accepts the restored base of these records. It knows the recorded image, and the documents of an image are about the file that is read. */
    fun accepted(base: PackBase): List<RestoredBase> = restored.accepted.map { if (it.imageSha256 == base.ground.image) it.copy(imageSha256 = base.ground.file) else it }

    /** Reads the image of a base into its tree and census, unless they are there. Whoever takes a file or an attribute of them compares it with the records. */
    fun tree(ground: LayerGround) = order.places(ground).let { places ->
        if (Files.notExists(places.tree)) BaseTree.read(places.image, (order.self?.ground ?: ground).file, places.tree.also { Files.createDirectories(it.parent) })
    }

    /** The records of the base of [model]. One of somebody's own is held to what the model needs. */
    fun base(model: LayerModel, layout: AppLayout): PackBase {
        order.self?.requireFor(model, layout.target.primary, tables)
        return synchronized(bases) { bases.getOrPut(model.base.name) { PackBase.load(order.places(model.base).records, order.self?.ground ?: model.base, order.self).also { if (order.self == null) restored.require(it) } } }
    }
}

/**
 * The later processes of the chain. Each of them loads the records again and audits the delivered tree as it is now, with the
 * same packages. Nothing that an earlier process said about the tree is taken over. An answer is local evidence about
 * one tree and no permission to install, sign or release.
 */
internal object PackAudit {
    /** A system layer is worked out again from the files of the base and never taken from the delivery, and a signed file is proven again. */
    private fun admitted(sources: PackSources, delivery: Path): PackAdmitted = checkNotNull(sources.ask(first = false) { packed ->
        val (route, request) = packed.inputs.route(sources.places.image)
        route.admit(request, delivery.resolve(PackStage.TREE_NAME), packed.packages)
    }).delivered

    /** Compares every node of the archive in [archives] with the audited tree. */
    fun archive(sources: PackSources, delivery: Path, archives: Path): PackReadCompare.Report =
        admitted(sources, delivery).run { PackHandoff.check(layout, checked.tree, evidence, archives) }

    /** Compares every inode of an LZ4 image with the audited tree. [recorded] is the digest that its packer reported in this build. */
    fun image(sources: PackSources, delivery: Path, image: Path, recorded: String): Pair<PackReadCompare.Report, PackImageFacts> {
        var facts: PackImageFacts? = null
        val report = admitted(sources, delivery).run {
            PackHandoff.checkImage(layout, checked.tree, evidence, recorded, image, PaxReaderProfile.LZ4_NOINLINE_4K) { facts = PackImageFacts(it) }
        }
        return report to checkNotNull(facts)
    }

    /** The same for an image with ext4. Its header has to be the one of the model. */
    fun ext4(sources: PackSources, delivery: Path, image: Path, recorded: String): Pair<PackReadCompare.Report, PackExt4Facts> {
        var facts: PackExt4Facts? = null
        val report = admitted(sources, delivery).run { PackExt4.check(layout, checked.tree, evidence, recorded, image) { facts = it } }
        checkNotNull(facts).requireModel(sources.layer.plan.model)
        return report to checkNotNull(facts)
    }

    /**
     * One process. [args] are the action, the module directory, the order and the pair, then the paths of that action.
     * Every answer is a new file. The last one appears only if nothing was refused.
     *
     *     plan     plan record
     *     verify   delivery, archive directory, report
     *     image    delivery, packed image, its recorded SHA-256, report, header
     *     ext4     the same for an image with ext4
     */
    fun run(args: List<String>, tools: LayerTools = LayerTools.Real) {
        val counts = mapOf("plan" to 5, "verify" to 7, "image" to 9, "ext4" to 9)
        require(args.isNotEmpty() && counts[args[0]] == args.size) { "BLOCKED: one of the actions ${counts.keys} with its paths required" }
        fun path(index: Int): Path = Path.of(args[index])
        val sources = PackSources(path(1), PackOrder.read(path(1), path(2)), args[3], tools)
        /** The header of an image: exactly the fields that its reader wants, and last the origin of a base that is no recorded build stage. */
        fun header(fields: Set<Row>, rows: List<List<String>>) {
            check(rows.map { it.first() } == fields.map { it.word }) { "BLOCKED: another header than its reader wants" }
            Files.writeString(path(8), ImageAnswer(rows + listOfNotNull(sources.origin?.let { Row.ORIGIN.row(it) })).text())
        }
        fun answer(report: PackReadCompare.Report, path: Path) {
            Files.write(path, listOf(report.summary()) + report.rows())
            println(report.summary())
            report.requireExact()
        }
        when (args[0]) {
            "plan" -> sources.inputs().plan(path(4), sources.origin)
            "verify" -> answer(archive(sources, path(4), path(5)), path(6))
            "image" -> {
                val (report, facts) = image(sources, path(4), path(5), args[6])
                answer(report, path(7))
                facts.requireProfile()
                // The declared time and UUID belong to the build that asked for the image and are compared there.
                facts.run { header(Row.erofsHeader, listOf(Row.IMAGE.row(args[6]), Row.UUID.row("$uuid"), Row.EPOCH.row(epoch), Row.FILES.row(files), Row.COMPRESSED.row(compressed), Row.CAPABILITIES.row(capabilities))) }
            }
        }
        if (args[0] == "ext4") {
            val (report, facts) = ext4(sources, path(4), path(5), args[6])
            answer(report, path(7))
            fun head(name: String) = facts.head.getValue(name)
            header(Row.ext4Header, listOf(Row.IMAGE.row(args[6]), Row.UUID.row(facts.uuid), Row.HASH_SEED.row(head("hash-seed").single()), Row.EPOCH.row(head("epoch").single()), Row.FOREIGN_TIMES.row(head("foreign-times").single()),
                Row.FILES.row(facts.files), Row.CAPABILITIES.row(facts.capabilities), Row.BLOCKS.row(head("blocks")[0]), Row.FREE_BLOCKS.row(head("blocks")[1])))
        }
        println("IMAGE CHECK ${args[0]} ${args[3]} ${sources.origin?.let { "origin=$it " }.orEmpty()}local, ${if (sources.order.signed == null) "unsigned" else "with signed files"}")
    }
}

/** What an image says beside its nodes, and what their comparison does not see. */
internal class PackImageFacts(image: PaxReaderImage) {
    val uuid = image.uuid
    val epoch = image.epoch
    private val regular = image.entries.filter { it.type == PaxReaderType.FILE }
    val files = regular.size
    val compressed = regular.count { it.compressed }
    val capabilities = image.entries.count { it.capability != null }
    private val long = regular.count { it.size > BLOCK && !it.compressed }
    private val foreign = image.entries.count { it.modified != null && it.modified != Instant.ofEpochSecond(epoch) }

    /**
     * The nodes of an image that nobody compressed are the same ones. It is accepted only if every file fits into one block,
     * because only then it is certain that none could become shorter. Every node has to have the one time of the image.
     */
    fun requireProfile() {
        demand(compressed > 0 || long == 0, IMAGE_NOT_COMPRESSED, "none of $files files is compressed, and $long are longer than a block")
        demand(foreign == 0, IMAGE_TIMES, "$foreign nodes have a time of their own")
    }
}

/**
 * UUID, hash seed and free room as models.tsv has them. Whoever asks for the image names the first two as well, and without this a
 * mistake there would only be compared with itself. The free room can lack a last group that mke2fs left out, at most 600 blocks and a hundredth.
 */
internal fun PackExt4Facts.requireModel(model: LayerModel) {
    fun same(name: String, wanted: String?, found: String) = demand(wanted == found, IMAGE_MODEL, "the image has $name $found, and models.tsv ${wanted ?: "none"} for ${model.id}")
    same("uuid", model.uuid, uuid)
    same("hash_seed", model.words[LayerTerm.HASH_SEED.table], head.getValue("hash-seed").single())
    val free = head.getValue("blocks")[1].toLong()
    val reserve = model.words[LayerTerm.RESERVE.table]?.toLongOrNull() ?: throw PackInputsRefused(IMAGE_MODEL, "models.tsv has no reserve for ${model.id}")
    demand(free >= layerLeastFree(reserve), IMAGE_MODEL, "the image has $free free blocks, and models.tsv wants $reserve bytes for ${model.id}")
}

fun main(args: Array<String>) = PackAudit.run(args.toList())
