// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.orderkey

import java.io.File
import java.io.InputStream
import java.lang.reflect.Modifier
import java.nio.file.Files
import java.nio.file.Path
import java.security.Security
import java.util.jar.JarFile
import org.lumen.gradle.erofs.PackagingTarget
import org.lumen.gradle.erofs.PreparedErofsIdentity
import org.lumen.imageplan.AppProjection
import org.lumen.imageplan.taken
import org.lumen.imageplan.Bench
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.StandIns
import org.lumen.imageplan.teachingModule
import org.lumen.imageplan.baseproof.ReviewedSystemBase
import org.lumen.imageplan.createPrivateDirectory
import org.lumen.imageplan.devicejoin.DeviceJoinDeclared
import org.lumen.imageplan.devicejoin.DeviceJoinIssue
import org.lumen.imageplan.devicejoin.DeviceJoinReport
import org.lumen.imageplan.deviceorigin.DeviceOriginBefore
import org.lumen.imageplan.deviceorigin.DeviceOriginReport
import org.lumen.imageplan.deviceorigin.verifyOrigin
import org.lumen.imageplan.deviceproof.DeviceProof
import org.lumen.imageplan.deviceproof.DeviceProofBuild
import org.lumen.imageplan.deviceproof.DeviceProofIssue
import org.lumen.imageplan.deviceproof.DeviceProofListing
import org.lumen.imageplan.deviceproof.DeviceProofMode.INSTALLED
import org.lumen.imageplan.deviceproof.DeviceProofMode.LIVE
import org.lumen.imageplan.deviceproof.DeviceProofPacking
import org.lumen.imageplan.deviceproof.DeviceProofReport
import org.lumen.imageplan.digest
import org.lumen.imageplan.dirpolicy.DirPolicyExceptions
import org.lumen.imageplan.dirpolicy.dirPolicyRegister
import org.lumen.imageplan.inputreceipt.InputReceipt
import org.lumen.imageplan.inputreceipt.InputRevision
import org.lumen.imageplan.inputreceipt.InputUse
import org.lumen.imageplan.inputreceipt.InventoryOrigin
import org.lumen.imageplan.inputreceipt.InventoryRecord
import org.lumen.imageplan.inputreceipt.RevisionRecord
import org.lumen.imageplan.inputreceipt.SourceInput
import org.lumen.imageplan.inputreceipt.UseRecord
import org.lumen.imageplan.orderkey.OrderField.*
import org.lumen.imageplan.packchain.PackAdmitted
import org.lumen.imageplan.packchain.PackChainSample
import org.lumen.imageplan.packchain.PackChainTables
import org.lumen.imageplan.packchain.PackRoute
import org.lumen.imageplan.packmanifest.PackManifestPacked
import org.lumen.imageplan.packread.PackReadCompare
import org.lumen.imageplan.treebind.TreeBindRoot
import org.lumen.imageplan.treebind.TreeBindRootReview
import org.lumen.tracks.gateproof.GateReceipt
import org.lumen.tracks.largeio.LargeFile
import org.lumen.tracks.paxreader.PaxReaderImage
import org.lumen.tracks.resume.Lease
import org.lumen.tracks.resume.ResumeJournal
import org.lumen.tracks.resume.ResumePlan
import org.lumen.tracks.resume.RunKey

// Orders are written first, from neutral words and the reviewed pins of the apps. The admissions come from the real
// PackRoute over neutral trees, whose apps are the neutral producers of ProducerBindTest. No APK, real base or image.
private const val Z9X = "g0082-v6.15.58"
private const val Z9X_NEXT = "g0082-v6.15.62"
private const val RS30 = "g0171-v1.2.11"
private const val SIBLING = "twin000-v1.2.11" // the stock string of RS30, another model

/** The one app that no two models share. */
private const val PROJECTOR = "LumenProjector"
private const val OTHER_PROJECTOR = "ADMISSION.PACKAGES=DIFFERENT($PROJECTOR)"

private fun git(text: String) = digest(text).take(40)
private val sources = listOf("neutral/base", "neutral/patches", "neutral/tools").map { SourceInput(it, git(it)) }
private fun revision(inputs: List<SourceInput>) = checkNotNull(InputRevision.id(inputs))

/** What a run presents. Written by hand here, never taken from an accepted order. */
private data class Records(val key: RunKey?, val identity: PreparedErofsIdentity?, val before: DeviceOriginBefore) {
    fun key(change: RunKey.() -> RunKey) = copy(key = key!!.change())
    fun identity(change: PreparedErofsIdentity.() -> PreparedErofsIdentity) = copy(identity = identity!!.change())
    fun target(change: PackagingTarget.() -> PackagingTarget) = identity { copy(target = target.change()) }
    fun before(change: DeviceOriginBefore.() -> DeviceOriginBefore) = copy(before = before.change())
    fun build(change: DeviceProofBuild.() -> DeviceProofBuild) = before { copy(ordered = ordered!!.change()) }
    fun declared(change: DeviceJoinDeclared.() -> DeviceJoinDeclared) = before { copy(declared = declared!!.change()) }
}

private class Lab(module: Path, private val scratch: Path) {
    private val tables = PackChainTables(module.resolve("registry.toml"))
    val planner = tables.planner
    val published: AppProjection =
        Bench(module, scratch).projection().also { createPrivateDirectory(it.root); it.prepare(); it.verify() }
    private val admissions = mutableMapOf<Pair<String, List<SourceInput>>, PackAdmitted>()
    var stops = 0
        private set

    fun apps(pair: String) = published.jobs.getValue(pair).second.associate { it.app to it.pin }

    fun order(pair: String) = PackOrder(
        model = pair.substringBefore('-'), stock = pair.substringAfter('-'),
        commit = git("commit"), tree = git("tree"), buildId = "neutral-build-1", inputs = sources, packages = apps(pair),
        runProfile = "full", deviceMode = LIVE, variant = "clean", tag = "neutral-tag-1",
        versionId = "neutral-version-1", uuid = "0b7c1d2e-3f40-4a5b-8c6d-7e8f9a0b1c2d", epochSeconds = 946684800L,
        mkfsVersion = "0.1.2", fsckVersion = "0.1.3")

    fun records(pair: String, admitted: String = pair) = Records(
        RunKey(git("commit"), revision(sources), pair.substringBefore('-'), pair.substringAfter('-'), "full", "neutral-tag-1"),
        PreparedErofsIdentity(PackagingTarget("neutral-version-1", pair, revision(sources)), 946684800L,
            "0b7c1d2e-3f40-4a5b-8c6d-7e8f9a0b1c2d", "neutral-build-1", "0.1.2", "0.1.3"),
        DeviceOriginBefore(admit(admitted), DeviceProofBuild("clean", LIVE, git("commit"), git("tree"), "neutral-build-1"),
            DeviceJoinDeclared(pair, "neutral-build-1", "0b7c1d2e-3f40-4a5b-8c6d-7e8f9a0b1c2d", 946684800L), revision(sources)))

    /** The neutral tree of a pair through the whole PackRoute, with [inputs] on record as what its base was made from. */
    fun admit(pair: String, inputs: List<SourceInput> = sources): PackAdmitted = admissions.getOrPut(pair to inputs) {
        val root = Files.createTempDirectory(scratch, "tree-")
        val sample = PackChainSample(tables, pair.substringBefore('-'), pair.substringAfter('-'), projection = published)
        val base = Files.writeString(root.resolve("base.bin"), "NEUTRAL BASE, NOT AN IMAGE\n")
        val stage = root.resolve("tree").also(sample::stage)
        val (route, request) = sample.request(base)
        // The sample records a single input. Keep its reviewed row and record the same base with the given ones.
        val review = route.admit(request, stage, published.taken(pair)).checked.tree.review
        val (model, stock, sourceId, sha) = request.subject
        val revision = revision(inputs)
        val receipt = InputReceipt(planner.registry, listOf(RevisionRecord(request.subject, inputs)),
            listOf(InventoryRecord(request.subject, revision, review.inventorySha256, InventoryOrigin.BUILD_STAGE)),
            listOf(UseRecord(request.subject, revision, review.inventorySha256, InputUse.PACKAGING, "neutral, not a decision")))
        PackRoute(planner, receipt, listOf(ReviewedSystemBase(model, stock, sourceId, sha)), listOf(review),
            listOf(TreeBindRootReview(model, stock, review.inventorySha256, TreeBindRoot.PARTITION)), tables.labels,
            DirPolicyExceptions.of(planner, dirPolicyRegister)).admit(request.copy(sources = inputs.reversed()), stage, published.taken(pair))
    }

    private fun join(order: PackOrder, records: Records): OrderJoin = when (val read = OrderAccepted.of(order)) {
        is OrderStopped -> read
        is OrderAccepted -> records.run { read.join(key, identity, before) }
    }

    /** Everything agrees, and the check that takes it from here still names every missing result and the unproven origin. */
    fun agrees(order: PackOrder, records: Records): OrderJoined {
        val joined = join(order, records)
        check(joined is OrderJoined && joined.before === records.before) { "$joined" }
        check(joined.summary() == "ORDERKEY AGREES pair=${order.model}-${order.stock} candidate=NOT_ISSUED ORIGIN(order)") { joined.summary() }
        val key = joined.order.key
        val report = DeviceProof(planner, emptyList()).verifyOrigin(key.model, key.stockVersion, joined.order.build.mode, null, null, joined.before)
        check(report.findings.isEmpty() && report.join.findings.map { it.issue } == listOf(DeviceJoinIssue.ORIGIN)) { report.summary() }
        check(DeviceProofIssue.NO_PACKING in report.join.evidence.map { it.issue } || order.model !in listOf("g0082", "g0171"))
        check(report.summary().startsWith("DEVICEORIGIN BLOCKED ") && " candidate=NOT_ISSUED " in report.summary())
        return joined
    }

    /** Exactly these issues, in any order. */
    fun stops(order: PackOrder, records: Records, vararg expected: String) {
        val result = join(order, records)
        check(result is OrderStopped && result.issues.map { "$it" }.sorted() == expected.sorted()) { "expected ${expected.toList()}, got $result" }
        check(result.summary().startsWith("ORDERKEY STOPPED candidate=NOT_ISSUED "))
        stops++
    }
}

private fun different(field: OrderField, vararg records: OrderRecord) = records.map { "$it.$field=DIFFERENT" }.toTypedArray()

/** Another valid value of every field, and the records that have to contradict it. */
private val others: Map<OrderField, Pair<PackOrder.() -> PackOrder, Set<OrderRecord>>> = run {
    fun row(vararg records: OrderRecord, change: PackOrder.() -> PackOrder) = change to records.toSet()
    linkedMapOf(
        MODEL to row(OrderRecord.RUN_KEY, OrderRecord.IDENTITY, OrderRecord.DECLARATION, OrderRecord.ADMISSION) { copy(model = "g0001") },
        STOCK to row(OrderRecord.RUN_KEY, OrderRecord.IDENTITY, OrderRecord.DECLARATION, OrderRecord.ADMISSION) { copy(stock = "v0.0.1") },
        COMMIT to row(OrderRecord.RUN_KEY, OrderRecord.BUILD) { copy(commit = git("other")) },
        TREE to row(OrderRecord.BUILD) { copy(tree = git("other")) },
        BUILD_ID to row(OrderRecord.IDENTITY, OrderRecord.BUILD, OrderRecord.DECLARATION) { copy(buildId = "neutral-build-2") },
        INPUTS to row(OrderRecord.RUN_KEY, OrderRecord.IDENTITY, OrderRecord.REVISION, OrderRecord.ADMISSION) { copy(inputs = sources.drop(1)) },
        PACKAGES to row(OrderRecord.ADMISSION) { copy(packages = packages!! + ("LumenHome" to digest("other"))) },
        RUN_PROFILE to row(OrderRecord.RUN_KEY) { copy(runProfile = "fast") },
        DEVICE_MODE to row(OrderRecord.BUILD) { copy(deviceMode = INSTALLED) },
        VARIANT to row(OrderRecord.BUILD) { copy(variant = "other") },
        TAG to row(OrderRecord.RUN_KEY) { copy(tag = "neutral-tag-2") },
        VERSION_ID to row(OrderRecord.IDENTITY) { copy(versionId = "neutral-version-2") },
        UUID to row(OrderRecord.IDENTITY, OrderRecord.DECLARATION) { copy(uuid = "5d0c2b1a-9f8e-4d7c-8b6a-1f2e3d4c5b6a") },
        EPOCH_SECONDS to row(OrderRecord.IDENTITY, OrderRecord.DECLARATION) { copy(epochSeconds = 946684801L) },
        MKFS_VERSION to row(OrderRecord.IDENTITY) { copy(mkfsVersion = "0.1.3") },
        FSCK_VERSION to row(OrderRecord.IDENTITY) { copy(fsckVersion = "0.1.2") })
}

private val cases: Map<String, Lab.() -> String> = linkedMapOf(
    "match" to {
        for (pair in listOf(Z9X, Z9X_NEXT, RS30, SIBLING)) {
            val asked = order(pair)
            // Complete before the pair has a tree.
            val read = OrderAccepted.of(asked) as OrderAccepted
            val given = records(pair)
            check(read.key == given.key && read.identity == given.identity && read.build == given.before.ordered)
            agrees(asked, given)
        }
        "pairs=4"
    },
    "models" to {
        // Two models, two stocks, some of the apps. Every app that differs is named as well.
        for ((mine, theirs) in listOf(Z9X to RS30, RS30 to Z9X)) {
            val apps = (apps(mine).entries - apps(theirs).entries + (apps(theirs).entries - apps(mine).entries)).map { it.key }.toSet()
            val named = apps.map { "ADMISSION.PACKAGES=${if (it in apps(theirs)) "DIFFERENT" else "EMPTY"}($it)" }
            check(apps.isNotEmpty())
            val all = OrderRecord.entries.filter { it in others.getValue(MODEL).second }.toTypedArray()
            stops(order(mine), records(theirs), *different(MODEL, *all), *different(STOCK, *all), *named.toTypedArray())
        }
        // One stock string for two models of one line: their Projector is another one, because the menu of a model is in it. All other apps are the same.
        check((apps(RS30).entries - apps(SIBLING).entries).map { it.key } == listOf(PROJECTOR) && apps(RS30).keys == apps(SIBLING).keys)
        for ((mine, theirs) in listOf(RS30 to SIBLING, SIBLING to RS30)) {
            stops(order(mine), records(theirs), *different(MODEL, *others.getValue(MODEL).second.toTypedArray()), OTHER_PROJECTOR)
            stops(order(mine), records(mine, admitted = theirs), "ADMISSION.MODEL=DIFFERENT", OTHER_PROJECTOR)
        }
        "different apps and one other app"
    },
    // The apps, the builds that made them, the tree, the revision and the order in all other respects are the same here.
    // What is left is the version that was chosen, and it has to be compared in each record on its own.
    "versions" to {
        for ((mine, theirs) in listOf(Z9X to Z9X_NEXT, Z9X_NEXT to Z9X)) {
            val (a, b) = listOf(mine, theirs).map { admit(it) }
            check(order(mine) == order(theirs).copy(stock = order(mine).stock) && a.apps.input.revisionId == b.apps.input.revisionId)
            check(a.apps.receipt.recipes == b.apps.receipt.recipes)
            check(a.checked.tree.checked.tree!!.entries == b.checked.tree.checked.tree!!.entries)
            stops(order(mine), records(theirs), *different(STOCK, *others.getValue(STOCK).second.toTypedArray()))
            // Relabelled by hand to the version of the order. Nobody can relabel the admission.
            stops(order(mine), records(mine, admitted = theirs), "ADMISSION.STOCK=DIFFERENT")
            val own = records(mine)
            stops(order(mine), own.key { copy(stockVersion = theirs.substringAfter('-')) }, "RUN_KEY.STOCK=DIFFERENT")
            stops(order(mine), own.target { copy(pairId = theirs) }, "IDENTITY.STOCK=DIFFERENT")
            stops(order(mine), own.declared { copy(pairId = theirs) }, "DECLARATION.STOCK=DIFFERENT")
        }
        // The whole matrix. Pairs with one set of apps cannot be told apart by it, so no choice can be read back from it. Two models always differ in
        // the Projector, so they are grouped by all the other apps, and it is named beside the fields.
        val open = planner.registry.matrix().filter { it.boundary != Boundary.HOLD && it.profile.recipe !in listOf("hb", "play6") }
            .map { "${it.profile.id}-${it.stock}" }
        val shared = open.groupBy { apps(it) - PROJECTOR }.values.filter { it.size > 1 }
        var versions = 0
        var models = 0
        for (group in shared) for (mine in group) for (theirs in group - mine) {
            val fields = listOfNotNull(MODEL.takeIf { mine.substringBefore('-') != theirs.substringBefore('-') },
                STOCK.takeIf { mine.substringAfter('-') != theirs.substringAfter('-') })
            check(apps(mine) == apps(theirs) == (MODEL !in fields)) { "$mine and $theirs" }
            val named = listOfNotNull(OTHER_PROJECTOR.takeIf { MODEL in fields })
            stops(order(mine), records(theirs), *(fields.flatMap { different(it, *others.getValue(it).second.toTypedArray()).toList() } + named).toTypedArray())
            stops(order(mine), records(mine, admitted = theirs), *(fields.map { "ADMISSION.$it=DIFFERENT" } + named).toTypedArray())
            if (fields == listOf(STOCK)) versions++ else models++
        }
        for (pair in open) agrees(order(pair), records(pair))
        check(versions > 0 && models > 0)
        "pairs=${open.size} sets=${open.map(::apps).distinct().size} shared=${shared.size} by ${shared.sumOf { it.size }} pairs, " +
            "same model=$versions other model=$models"
    },
    "fields" to {
        check(others.keys == OrderField.entries.toSet())
        val given = records(Z9X)
        val asked = order(Z9X)
        val key = (OrderAccepted.of(asked) as OrderAccepted).key
        val unseen = mutableListOf<OrderField>()
        for ((field, row) in others) {
            val (change, contradicted) = row
            val app = if (field == PACKAGES) "(LumenHome)" else ""
            stops(asked.change(), given, *contradicted.map { "$it.$field=DIFFERENT$app" }.toTypedArray())
            if ((OrderAccepted.of(asked.change()) as OrderAccepted).key == key) unseen += field
        }
        // Equal keys of two different orders: RunKey alone would pass one for the other.
        check(unseen == listOf(TREE, BUILD_ID, PACKAGES, DEVICE_MODE, VARIANT, VERSION_ID, UUID, EPOCH_SECONDS, MKFS_VERSION, FSCK_VERSION)) { "$unseen" }

        // The other way round: one field of one record. The names are those of its class, so that a new one is missed here.
        val other = git("other")
        val single: Map<Class<*>, Map<String, Pair<Records, String>>> = mapOf(
            RunKey::class.java to mapOf(
                "commitSha" to (given.key { copy(commitSha = other) } to "RUN_KEY.COMMIT"),
                "inputsSha256" to (given.key { copy(inputsSha256 = digest("other")) } to "RUN_KEY.INPUTS"),
                "model" to (given.key { copy(model = "g0171") } to "RUN_KEY.MODEL"),
                "stockVersion" to (given.key { copy(stockVersion = "v6.15.62") } to "RUN_KEY.STOCK"),
                "mode" to (given.key { copy(mode = "local") } to "RUN_KEY.RUN_PROFILE"),
                "tag" to (given.key { copy(tag = "neutral-tag-2") } to "RUN_KEY.TAG")),
            PackagingTarget::class.java to mapOf(
                "versionId" to (given.target { copy(versionId = "other") } to "IDENTITY.VERSION_ID"),
                "pairId" to (given.target { copy(pairId = "g0171-v6.15.58") } to "IDENTITY.MODEL"),
                "revisionId" to (given.target { copy(revisionId = "neutral") } to "IDENTITY.INPUTS")),
            PreparedErofsIdentity::class.java to mapOf(
                "target" to (given.target { copy(pairId = "g0082-v6.15.62") } to "IDENTITY.STOCK"),
                "epochSeconds" to (given.identity { copy(epochSeconds = 1L) } to "IDENTITY.EPOCH_SECONDS"),
                "uuid" to (given.identity { copy(uuid = "00000000-0000-4000-8000-000000000001") } to "IDENTITY.UUID"),
                "buildId" to (given.identity { copy(buildId = "other") } to "IDENTITY.BUILD_ID"),
                "mkfsVersion" to (given.identity { copy(mkfsVersion = "0.1") } to "IDENTITY.MKFS_VERSION"),
                "fsckVersion" to (given.identity { copy(fsckVersion = "0.1") } to "IDENTITY.FSCK_VERSION")),
            DeviceProofBuild::class.java to mapOf(
                "variant" to (given.build { copy(variant = "other") } to "BUILD.VARIANT"),
                "mode" to (given.build { copy(mode = INSTALLED) } to "BUILD.DEVICE_MODE"),
                "commit" to (given.build { copy(commit = other) } to "BUILD.COMMIT"),
                "tree" to (given.build { copy(tree = other) } to "BUILD.TREE"),
                "buildId" to (given.build { copy(buildId = "other") } to "BUILD.BUILD_ID")),
            DeviceJoinDeclared::class.java to mapOf(
                "pairId" to (given.declared { copy(pairId = "g0171-v6.15.58") } to "DECLARATION.MODEL"),
                "buildId" to (given.declared { copy(buildId = "other") } to "DECLARATION.BUILD_ID"),
                "uuid" to (given.declared { copy(uuid = "00000000-0000-4000-8000-000000000001") } to "DECLARATION.UUID"),
                "epochSeconds" to (given.declared { copy(epochSeconds = 1L) } to "DECLARATION.EPOCH_SECONDS")),
            DeviceOriginBefore::class.java to mapOf(
                "admitted" to (given.before { copy(admitted = admit(Z9X, sources.take(1))) } to "ADMISSION.INPUTS"),
                "ordered" to (given.build { copy(commit = git("tree"), tree = git("tree")) } to "BUILD.COMMIT"),
                "declared" to (given.declared { copy(pairId = "g0082-v6.15.62") } to "DECLARATION.STOCK"),
                "revisionId" to (given.before { copy(revisionId = digest("other")) } to "REVISION.INPUTS")))
        for ((type, rows) in single) {
            check(type.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.map { it.name }.toSet() == rows.keys) { "$type" }
            for ((records, issue) in rows.values) stops(asked, records, "$issue=DIFFERENT")
        }
        "order=${others.size} records=${single.values.sumOf { it.size }}, not in RunKey: $unseen"
    },
    // Three answers that look alike. A value in the place of another one is a difference there and nowhere else.
    "modes" to {
        val asked = order(Z9X)
        val given = records(Z9X)
        stops(asked, given.key { copy(mode = "LIVE") }, "RUN_KEY.RUN_PROFILE=DIFFERENT")
        stops(asked, given.key { copy(mode = "clean") }, "RUN_KEY.RUN_PROFILE=DIFFERENT")
        stops(asked, given.build { copy(variant = "full") }, "BUILD.VARIANT=DIFFERENT")
        stops(asked, given.build { copy(variant = "LIVE") }, "BUILD.VARIANT=DIFFERENT")
        stops(asked.copy(runProfile = "clean", variant = "full"), given, "RUN_KEY.RUN_PROFILE=DIFFERENT", "BUILD.VARIANT=DIFFERENT")
        // Another profile of the run says nothing about the device or the variant, and the other way round.
        val key = agrees(asked, given).order.key
        for (profile in listOf("fast", "public_clone", "local")) {
            val joined = agrees(asked.copy(runProfile = profile), given.key { copy(mode = profile) })
            check(joined.order.build == given.before.ordered)
        }
        check(agrees(asked.copy(variant = "other"), given.build { copy(variant = "other") }).order.key == key)
        val installed = OrderAccepted.of(asked.copy(deviceMode = INSTALLED)) as OrderAccepted
        check(installed.key == key && installed.join(given.key, given.identity, given.build { copy(mode = INSTALLED) }.before) is OrderJoined)
        "run profile, device mode and variant"
    },
    "empty" to {
        val asked = order(Z9X)
        val given = records(Z9X)
        // Every record has the value that the order lacks. It is not taken from there, and nothing else is compared.
        val gaps: Map<OrderField, List<PackOrder.() -> PackOrder>> = mapOf(
            MODEL to listOf({ copy(model = null) }, { copy(model = "") }), STOCK to listOf({ copy(stock = null) }, { copy(stock = " ") }),
            COMMIT to listOf({ copy(commit = null) }, { copy(commit = "") }), TREE to listOf({ copy(tree = null) }, { copy(tree = "") }),
            BUILD_ID to listOf({ copy(buildId = null) }, { copy(buildId = "") }),
            INPUTS to listOf({ copy(inputs = null) }, { copy(inputs = emptyList()) }, { copy(inputs = sources + SourceInput("neutral/more", "")) },
                { copy(inputs = sources + SourceInput("", git("more"))) }),
            PACKAGES to listOf({ copy(packages = null) }, { copy(packages = emptyMap()) }),
            RUN_PROFILE to listOf({ copy(runProfile = null) }, { copy(runProfile = "") }), DEVICE_MODE to listOf({ copy(deviceMode = null) }),
            VARIANT to listOf({ copy(variant = null) }, { copy(variant = "\t") }), TAG to listOf({ copy(tag = null) }, { copy(tag = "") }),
            VERSION_ID to listOf({ copy(versionId = null) }, { copy(versionId = "") }), UUID to listOf({ copy(uuid = null) }, { copy(uuid = "") }),
            EPOCH_SECONDS to listOf({ copy(epochSeconds = null) }),
            MKFS_VERSION to listOf({ copy(mkfsVersion = null) }, { copy(mkfsVersion = "") }),
            FSCK_VERSION to listOf({ copy(fsckVersion = null) }, { copy(fsckVersion = "") }))
        check(gaps.keys == OrderField.entries.toSet())
        for ((field, changes) in gaps) for (change in changes) stops(asked.change(), given, "ORDER.$field=EMPTY")
        stops(asked.copy(packages = asked.packages!! + ("LumenHome" to "")), given, "ORDER.PACKAGES=EMPTY(LumenHome)")
        stops(gaps.values.fold(asked) { order, changes -> order.(changes.first())() }, given, *OrderField.entries.map { "ORDER.$it=EMPTY" }.toTypedArray())

        // A gap on both sides is not an agreement.
        stops(asked.copy(variant = ""), given.build { copy(variant = "") }, "ORDER.VARIANT=EMPTY")
        stops(asked.copy(commit = null), given.build { copy(commit = "") }, "ORDER.COMMIT=EMPTY")

        // The other side is not completed from the order either.
        val nothing = Records(null, null, DeviceOriginBefore(null, null, null, null))
        stops(asked, nothing, "RUN_KEY=EMPTY", "IDENTITY=EMPTY", "BUILD=EMPTY", "DECLARATION=EMPTY", "REVISION.INPUTS=EMPTY", "ADMISSION=EMPTY")
        stops(asked, given.copy(key = null), "RUN_KEY=EMPTY")
        stops(asked, given.copy(identity = null), "IDENTITY=EMPTY")
        stops(asked, given.before { copy(ordered = null) }, "BUILD=EMPTY")
        stops(asked, given.before { copy(declared = null) }, "DECLARATION=EMPTY")
        stops(asked, given.before { copy(admitted = null) }, "ADMISSION=EMPTY")
        for (blank in listOf(null, "", " ")) stops(asked, given.before { copy(revisionId = blank) }, "REVISION.INPUTS=EMPTY")
        stops(asked, given.build { copy(variant = "", commit = " ", tree = "", buildId = "") },
            "BUILD.VARIANT=EMPTY", "BUILD.COMMIT=EMPTY", "BUILD.TREE=EMPTY", "BUILD.BUILD_ID=EMPTY")
        stops(asked, given.declared { copy(pairId = "", buildId = "", uuid = "") },
            "DECLARATION.MODEL=EMPTY", "DECLARATION.STOCK=EMPTY", "DECLARATION.BUILD_ID=EMPTY", "DECLARATION.UUID=EMPTY")
        // An app too few in the order, then one too many.
        stops(asked.copy(packages = asked.packages - "LumenHome"), given, "ADMISSION.PACKAGES=DIFFERENT(LumenHome)")
        stops(asked.copy(packages = asked.packages + ("LumenNeutral" to digest("more"))), given, "ADMISSION.PACKAGES=EMPTY(LumenNeutral)")
        "fields=${gaps.size} and every record"
    },
    "form" to {
        val asked = order(Z9X)
        val given = records(Z9X)
        fun wrong(field: OrderField, vararg changes: PackOrder.() -> PackOrder) {
            for (change in changes) stops(asked.change(), given, "ORDER.$field=MALFORMED")
        }
        wrong(MODEL, { copy(model = "g0082-v6") }, { copy(model = "G0082") }, { copy(model = "g".repeat(33)) })
        wrong(STOCK, { copy(stock = "6") }, { copy(stock = "v6.15.58-1") }, { copy(stock = "v6..58") }, { copy(stock = "v6.15.58\n") })
        wrong(COMMIT, { copy(commit = "0".repeat(40)) }, { copy(commit = git("commit").take(12)) }, { copy(commit = digest("commit")) }, { copy(commit = "main") })
        wrong(TREE, { copy(tree = commit) }, { copy(tree = "0".repeat(40)) }, { copy(tree = git("tree").uppercase()) })
        wrong(BUILD_ID, { copy(buildId = "a b") }, { copy(buildId = "b".repeat(129)) }, { copy(buildId = "../b") })
        wrong(INPUTS, { copy(inputs = sources + sources.first()) }, { copy(inputs = sources + SourceInput("neutral/more", "main")) },
            { copy(inputs = sources + SourceInput("../more", git("more"))) }, { copy(inputs = sources + SourceInput("neutral/more", "0".repeat(40))) })
        wrong(PACKAGES, { copy(packages = packages!! + ("Home" to digest("home"))) })
        stops(asked.copy(packages = asked.packages!! + ("LumenHome" to git("short"))), given, "ORDER.PACKAGES=MALFORMED(LumenHome)")
        wrong(RUN_PROFILE, { copy(runProfile = "full fast") }, { copy(runProfile = "f".repeat(97)) })
        wrong(VARIANT, { copy(variant = "clean/other") }, { copy(variant = "clean+other") })
        wrong(TAG, { copy(tag = "-tag") }, { copy(tag = "t".repeat(97)) })
        wrong(VERSION_ID, { copy(versionId = "1+2") })
        wrong(UUID, { copy(uuid = "0B7C1D2E-3F40-4A5B-8C6D-7E8F9A0B1C2D") }, { copy(uuid = "0b7c1d2e3f404a5b8c6d7e8f9a0b1c2d") })
        wrong(EPOCH_SECONDS, { copy(epochSeconds = 0L) }, { copy(epochSeconds = -1L) }, { copy(epochSeconds = 4_294_967_296L) })
        wrong(MKFS_VERSION, { copy(mkfsVersion = "1") }, { copy(mkfsVersion = "v0.1.2") })
        wrong(FSCK_VERSION, { copy(fsckVersion = "0.1.2.3") })
        // The longest values pass the constructors of all records, so a refusal is always an answer and never an exception.
        val long = "x".repeat(96)
        for (epoch in listOf(1L, 4_294_967_295L)) check(OrderAccepted.of(asked.copy(model = "m".repeat(32), stock = "v12345678.12345678.12345678.12345678",
            buildId = long + long.take(32), runProfile = long, variant = long + long.take(32), tag = long, versionId = long + long.take(32),
            epochSeconds = epoch)) is OrderAccepted)
        val pairs = planner.registry.matrix().map { it.profile.id to it.stock }
        for ((model, stock) in pairs) check(OrderAccepted.of(asked.copy(model = model, stock = stock)) is OrderAccepted) { "$model $stock" }
        "every pair of the registry can be ordered: ${pairs.size}"
    },
    "sequence" to {
        val asked = order(Z9X)
        val given = records(Z9X)
        val key = agrees(asked, given).order.key
        val orders = sources.flatMap { a -> (sources - a).flatMap { b -> listOf(listOf(a, b) + (sources - a - b)) } }
        check(orders.distinct().size == 6)
        for (inputs in orders) {
            val apps = asked.packages!!.entries.shuffled(java.util.Random(orders.indexOf(inputs).toLong())).associate { it.toPair() }
            // Where a host keeps an input is no part of its version.
            val here = inputs.map { it.copy(location = Path.of("/neutral/${it.name}")) }
            check(agrees(asked.copy(inputs = here, packages = apps), given.before { copy(admitted = admit(Z9X, inputs)) }).order.key == key)
        }
        // The same names and revisions in other pairs are another version.
        val (a, b, c) = sources
        val crossed = listOf(a.copy(revision = b.revision), b.copy(revision = a.revision), c)
        stops(asked.copy(inputs = crossed), given, *different(INPUTS, *others.getValue(INPUTS).second.toTypedArray()))
        val (first, second) = asked.packages!!.entries.take(2)
        stops(asked.copy(packages = asked.packages + (first.key to second.value) + (second.key to first.value)), given,
            "ADMISSION.PACKAGES=DIFFERENT(${first.key})", "ADMISSION.PACKAGES=DIFFERENT(${second.key})")
        // The caller changes its collections after the order was read.
        val rows = sources.toMutableList()
        val apps = asked.packages.toMutableMap()
        val read = OrderAccepted.of(asked.copy(inputs = rows, packages = apps)) as OrderAccepted
        rows.clear()
        apps.clear()
        check(read.join(given.key, given.identity, given.before) is OrderJoined)
        "orders of inputs=${orders.size}"
    },
    // No way back: nothing in the module takes a result or makes an order.
    "one-way" to {
        val jar = Path.of(PackOrder::class.java.protectionDomain.codeSource.location.toURI())
        val types = JarFile(jar.toFile()).use { file ->
            file.entries().toList().map { it.name }.filter { it.endsWith(".class") }.map { Class.forName(it.removeSuffix(".class").replace('/', '.')) }
        }
        check(PackOrder::class.java in types && types.all { it.packageName == "org.lumen.imageplan.orderkey" })
        val seen = types.flatMap { type -> type.declaredMethods.flatMap { it.parameterTypes.toList() + it.returnType } + type.declaredConstructors.flatMap { it.parameterTypes.toList() } }
        val results = listOf(DeviceProofPacking::class, DeviceProofListing::class, DeviceProofReport::class, DeviceJoinReport::class,
            DeviceOriginReport::class, PackManifestPacked::class, PackReadCompare.Readback::class, PaxReaderImage::class, LargeFile::class,
            ResumeJournal::class, ResumePlan::class, Lease::class, Path::class, File::class, InputStream::class, ByteArray::class).map { it.java }
        check(RunKey::class.java in seen && seen.none { it in results }) { "${seen.map { it.simpleName }.distinct()}" }
        val makers = types.flatMap { type -> type.declaredMethods.filter { it.returnType == PackOrder::class.java }.map { "${type.simpleName}.${it.name}" } }
        check(makers.toSet() == setOf("PackOrder.copy", "PackOrder.copy\$default")) { "$makers" }
        "classes=${types.size}"
    },
)

/** Arguments: teaching tables, private scratch directory, "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 3) { "tables, scratch directory and selection required" }
    val names = if (args[2] == "all") cases.keys.toList() else args[2].split(',')
    require(names.all { it in cases } && names.distinct().size == names.size) { "unknown or repeated case" }
    check(Security.insertProviderAt(StandIns, 1) == 1)
    val scratch = Path.of(args[1]).toRealPath()
    val lab = Lab(teachingModule(Path.of(args[0]), scratch), scratch)
    val passed = mutableListOf<String>()
    for (name in names) {
        println("ORDERKEY $name ${cases.getValue(name)(lab)}")
        passed += name
    }
    println("ORDERKEY ${names.size}/${cases.size} stops=${lab.stops} neutral orders, trees and producers, no image and no candidate")
    GateReceipt.asked()?.write(cases.keys, passed)
}
