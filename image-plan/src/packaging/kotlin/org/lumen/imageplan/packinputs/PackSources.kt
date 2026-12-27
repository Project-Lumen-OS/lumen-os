// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packinputs

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.AppAssignment
import org.lumen.imageplan.AppLayout
import org.lumen.imageplan.ModelPackages
import org.lumen.imageplan.PackageIdentity
import org.lumen.imageplan.Planner
import org.lumen.imageplan.SYSTEM
import org.lumen.imageplan.ext4reader.BaseTree
import org.lumen.imageplan.imageanswers.AnswerRow as Row
import org.lumen.imageplan.packinputs.PackInputsIssue.*
import org.lumen.imageplan.systemlayer.LayerChange
import org.lumen.imageplan.systemlayer.LayerGround
import org.lumen.imageplan.systemlayer.LayerModel
import org.lumen.imageplan.systemlayer.LayerStamp
import org.lumen.imageplan.systemlayer.LayerTables
import org.lumen.imageplan.systemlayer.LayerTools

/** What the registry, the tables, the records of the base and the order say about one model. The stage of an image and its check read all of it for themselves. */
internal class PackSources(private val module: Path, val order: PackOrder, private val id: String, private val tools: LayerTools = LayerTools.Real, private val shared: PackShared = PackShared(module, order)) {
    val layout: AppLayout = AppLayout.resolve(shared.planner, id)
    private val profile = layout.profile
    /** What the version of a release or of a trial is asked more, null for a checking build. */
    val release: PackRelease? = PackRelease.of(order, profile)
    val model: LayerModel = shared.model(profile.id)
    val tables: LayerTables get() = shared.tables
    val places: PackPlaces = order.places(model.base)
    private val base: PackBase = shared.base(model, layout)
    val packages: ModelPackages = shared.packages(id)

    /** What the finished packages say about themselves, by their app. */
    private val identities: Map<String, PackageIdentity> = packages.apks.associate { apk -> apk.app to (tools.identity(apk.file) ?: shared.assigned.identity(apk.recipe)) }
    /** The time and the UUID of the image of this order. */
    val stamp: LayerStamp by lazy { model.stamps.of(order.version, order.buildId, base.ground.image) }
    val records = PackRecords(base, model, order, identities, shared.reviews.of(id))

    /** Every file that a row names is there, and the texts among them fit the rows, before anything of the base is looked at. */
    val layer: PackLayer by lazy { PackLayer(if (base.own == null) shared.tables.plan(profile.id) else shared.tables.plan(profile.id, base.own::into), order.files, records, tools) }

    /** Without a [change] as the base and the apps alone make it. That is enough for the questions about both and never for the review of a layer. */
    fun inputs(change: LayerChange? = null, reviewed: LayerChange? = change, packages: ModelPackages = this.packages) = PackInputs(layout, records, packages, change, reviewed)

    /** What is packed, after every question about the unsigned tree: that tree as it is, or with the signed files in it that the order of this build names. */
    fun delivery(inputs: PackInputs, change: LayerChange): PackDelivery = PackDelivery(inputs, change, packages, places).let { unsigned -> order.signed?.let { PackSigning(this, unsigned).signed(it) } ?: unsigned }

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
        base.own?.requireTree(tree.resolve(SYSTEM))
        val change = layer.change(packages.places(), tree)
        val reviewed = if (records.reviewed == records.layer) change else layer.change(packages.places(), tree, values = records.reviewed)
        return inputs(change, reviewed).also { it.requireDirectories(); it.requireWhole(); it.requireOnce() } to change
    }

    /** Which packages went into the image: the app, the build that made it, its bytes and its version code. */
    fun rows(): List<List<String>> = packages.apks.map { apk -> Row.PACKAGE.row(apk.app, apk.recipe, apk.pin, identities[apk.app]?.code ?: Row.NONE) }

    /** Every file of the checkout, of the inputs and of the packages that decided the image, with its SHA-256, so that a later build knows whether it is still the same one. */
    fun files(): List<Pair<String, String>> = packages.apks.map { "${it.file}" to it.pin } + layer.sources
}

/** What several models of one process have in common, each read once. */
internal class PackShared(module: Path, private val order: PackOrder, val planner: Planner = Planner.load(module), val tables: LayerTables = LayerTables.load(module.resolve("layer"), order.files, planner.registry.models()), assignment: AppAssignment? = null) {
    val assigned: AppAssignment by lazy { assignment ?: finished.assigned(planner) }
    val reviews: PackReviews by lazy { PackReviews.load(module) }
    private val finished by lazy { PackPackages(order.packages) }
    private val bases = mutableMapOf<String, PackBase>()

    fun model(id: String): LayerModel = tables.model(id)
    fun packages(model: String): ModelPackages = finished.of(assigned, model)

    /** Reads the image of a base into its tree and census, unless they are there. Whoever takes a file or an attribute of them compares it with the records. */
    fun tree(ground: LayerGround) = order.places(ground).let { places ->
        BaseTree.current(places.image, (order.self?.ground ?: ground).file, places.tree.also { Files.createDirectories(it.parent) })
    }

    /** The records of the base of [model]. One of somebody's own is held to what the model needs. */
    fun base(model: LayerModel, layout: AppLayout): PackBase {
        order.self?.requireFor(model, layout.target.primary, tables)
        return synchronized(bases) { bases.getOrPut(model.base.name) { PackBase.load(order.places(model.base).records, order.self?.ground ?: model.base, order.self) } }
    }
}
