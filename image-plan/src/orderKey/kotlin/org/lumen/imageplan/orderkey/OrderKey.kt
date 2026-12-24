// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.orderkey

import org.lumen.gradle.erofs.PackagingTarget
import org.lumen.gradle.erofs.PreparedErofsIdentity
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.devicejoin.DeviceJoinDeclared
import org.lumen.imageplan.deviceorigin.DeviceOriginBefore
import org.lumen.imageplan.deviceproof.DeviceProofBuild
import org.lumen.imageplan.deviceproof.DeviceProofMode
import org.lumen.imageplan.inputreceipt.InputRevision
import org.lumen.imageplan.inputreceipt.SourceInput
import org.lumen.imageplan.orderkey.OrderField.*
import org.lumen.imageplan.orderkey.OrderProblem.*
import org.lumen.imageplan.orderkey.OrderRecord.*
import org.lumen.tracks.resume.RunKey

// No wider than what the records themselves accept, so a fault is named here instead of thrown there.
// Without a dash in the model a pair ID can be split in one way only.
private val modelForm = Regex("[a-z0-9]{1,32}")
private val stockForm = Regex("v?[0-9]{1,8}(?:[.][0-9]{1,8}){1,3}")
private val gitId = Regex("(?!0{40})[0-9a-f]{40}")
private val sha256 = Regex("[0-9a-f]{64}")
private val label = Regex("[A-Za-z0-9][A-Za-z0-9._+-]{0,95}")
private val name = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")
private val appForm = Regex("Lumen[A-Za-z0-9]+")
private val uuidForm = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
private val toolForm = Regex("[0-9]+(?:[.][0-9]+){1,2}")
private val epochs = 1L..4_294_967_295L

/**
 * What is asked for, written down before anything is packed. Every field is a statement of whoever orders, null when
 * nothing was said. There is no default, and nothing here completes an order from another record.
 */
internal data class PackOrder(
    val model: String?, val stock: String?,
    /** Git object names: the commit, and the tree of its sources. */
    val commit: String?, val tree: String?,
    /** One build. The same commit can be built more than once. */
    val buildId: String?,
    /** What the base was made from. [InputRevision.id] is its version, in whatever order the rows are. */
    val inputs: List<SourceInput>?,
    /** SHA-256 of every app of the pair. Several versions can have the same ones, so they never stand for [stock]. */
    val packages: Map<String, String>?,
    // Three separate answers, although two of the existing records call theirs "mode".
    /** How the run is started: RunKey.mode. */
    val runProfile: String?,
    /** How the device is to start the image: DeviceProofBuild.mode. */
    val deviceMode: DeviceProofMode?,
    /** What is built: DeviceProofBuild.variant. */
    val variant: String?,
    val tag: String?,
    // The packing parameters, named as in PreparedErofsIdentity.
    val versionId: String?, val uuid: String?, val epochSeconds: Long?, val mkfsVersion: String?, val fsckVersion: String?,
)

internal enum class OrderField {
    MODEL, STOCK, COMMIT, TREE, BUILD_ID, INPUTS, PACKAGES, RUN_PROFILE, DEVICE_MODE, VARIANT, TAG,
    VERSION_ID, UUID, EPOCH_SECONDS, MKFS_VERSION, FSCK_VERSION,
}

/** Where a value stands. BUILD, DECLARATION, REVISION and ADMISSION are the four parts of [DeviceOriginBefore]. */
internal enum class OrderRecord { ORDER, RUN_KEY, IDENTITY, BUILD, DECLARATION, REVISION, ADMISSION }
internal enum class OrderProblem { EMPTY, MALFORMED, DIFFERENT }

/** Without a [field] the whole record is missing. Of all that a caller wrote it holds at most the name of an [app]. */
internal data class OrderIssue(val record: OrderRecord, val field: OrderField?, val problem: OrderProblem, val app: String? = null) {
    override fun toString() = "$record${field?.let { ".$it" }.orEmpty()}=$problem${app?.let { "($it)" }.orEmpty()}"
}

internal sealed interface OrderRead
internal sealed interface OrderJoin

/** Every problem at once, and nothing to go on with. */
internal data class OrderStopped(val issues: List<OrderIssue>) : OrderRead, OrderJoin {
    fun summary() = "ORDERKEY STOPPED candidate=NOT_ISSUED ${issues.joinToString(" ")}"
}

/**
 * All records say what was ordered. Issued only by [OrderAccepted.join], with [before] for DeviceProof.verifyOrigin.
 * Agreement is not origin: an order copied from a result agrees with it as well, and nothing in these types can tell.
 */
internal sealed interface OrderJoined : OrderJoin {
    val order: OrderAccepted
    val before: DeviceOriginBefore

    fun summary() = "ORDERKEY AGREES pair=${order.identity.target.pairId} candidate=NOT_ISSUED ORIGIN(order)"
}

private class Joined(override val order: OrderAccepted, override val before: DeviceOriginBefore) : OrderJoined

private class Findings {
    val issues = mutableListOf<OrderIssue>()

    fun note(record: OrderRecord, field: OrderField?, problem: OrderProblem, app: String? = null) {
        issues += OrderIssue(record, field, problem, app)
    }

    /** One text of the order. The result means something only if nothing at all was noted. */
    fun read(field: OrderField, value: String?, form: Regex): String {
        if (value.isNullOrBlank()) note(ORDER, field, EMPTY) else if (!form.matches(value)) note(ORDER, field, MALFORMED)
        return value.orEmpty()
    }

    fun same(record: OrderRecord, field: OrderField, ordered: Any?, given: Any?, app: String? = null) {
        if (given == null || given is String && given.isBlank()) note(record, field, EMPTY, app)
        else if (given != ordered) note(record, field, DIFFERENT, app)
    }
}

/**
 * A complete order in the types of the existing records. Issued only by [of], from the order alone, so all of it is
 * there before the first tree is staged. [key] does not name the source tree, the build ID, the apps or the packing
 * parameters: two different orders can have equal keys, and only [join] tells them apart.
 */
internal class OrderAccepted private constructor(
    val key: RunKey, val build: DeviceProofBuild, val identity: PreparedErofsIdentity, val packages: Map<String, String>,
) : OrderRead {
    /**
     * Compares each record of the run with the order, never with another record. All of them are taken at their word.
     * A missing one is named and not replaced by what the order would have it say.
     */
    fun join(key: RunKey?, identity: PreparedErofsIdentity?, before: DeviceOriginBefore): OrderJoin {
        val found = Findings()
        val order = this
        val revisionId = order.key.inputsSha256
        fun pair(record: OrderRecord, model: String, stock: String) {
            found.same(record, MODEL, order.key.model, model)
            found.same(record, STOCK, order.key.stockVersion, stock)
        }
        fun pair(record: OrderRecord, id: String) = pair(record, id.substringBefore('-'), id.substringAfter('-', ""))

        if (key == null) found.note(RUN_KEY, null, EMPTY) else {
            pair(RUN_KEY, key.model, key.stockVersion)
            found.same(RUN_KEY, COMMIT, order.key.commitSha, key.commitSha)
            found.same(RUN_KEY, INPUTS, revisionId, key.inputsSha256)
            found.same(RUN_KEY, RUN_PROFILE, order.key.mode, key.mode)
            found.same(RUN_KEY, TAG, order.key.tag, key.tag)
        }
        if (identity == null) found.note(IDENTITY, null, EMPTY) else {
            pair(IDENTITY, identity.target.pairId)
            found.same(IDENTITY, INPUTS, revisionId, identity.target.revisionId)
            found.same(IDENTITY, VERSION_ID, order.identity.target.versionId, identity.target.versionId)
            found.same(IDENTITY, BUILD_ID, order.identity.buildId, identity.buildId)
            found.same(IDENTITY, UUID, order.identity.uuid, identity.uuid)
            found.same(IDENTITY, EPOCH_SECONDS, order.identity.epochSeconds, identity.epochSeconds)
            found.same(IDENTITY, MKFS_VERSION, order.identity.mkfsVersion, identity.mkfsVersion)
            found.same(IDENTITY, FSCK_VERSION, order.identity.fsckVersion, identity.fsckVersion)
        }
        val made = before.ordered
        if (made == null) found.note(BUILD, null, EMPTY) else {
            found.same(BUILD, COMMIT, order.build.commit, made.commit)
            found.same(BUILD, TREE, order.build.tree, made.tree)
            found.same(BUILD, BUILD_ID, order.build.buildId, made.buildId)
            found.same(BUILD, DEVICE_MODE, order.build.mode, made.mode)
            found.same(BUILD, VARIANT, order.build.variant, made.variant)
        }
        val declared = before.declared
        if (declared == null) found.note(DECLARATION, null, EMPTY) else {
            pair(DECLARATION, declared.pairId)
            found.same(DECLARATION, BUILD_ID, order.identity.buildId, declared.buildId)
            found.same(DECLARATION, UUID, order.identity.uuid, declared.uuid)
            found.same(DECLARATION, EPOCH_SECONDS, order.identity.epochSeconds, declared.epochSeconds)
        }
        found.same(REVISION, INPUTS, revisionId, before.revisionId)
        val admitted = before.admitted
        if (admitted == null) found.note(ADMISSION, null, EMPTY) else {
            // The pair that was confirmed for packaging. The apps cannot stand in for it, nor can the reviewed inventory,
            // which is one for the whole matrix.
            val input = admitted.apps.input
            pair(ADMISSION, input.subject.model, input.subject.stock)
            found.same(ADMISSION, INPUTS, revisionId, input.revisionId)
            val audit = admitted.checked.tree
            val files = audit.checked.tree?.entries.orEmpty().associate { it.path to (it.node.payload as? Payload.Regular)?.sha256 }
            val staged = audit.root.place(admitted.layout).associate { it.app to files[it.path] }
            for (app in (order.packages.keys + staged.keys).sorted()) {
                found.same(ADMISSION, PACKAGES, order.packages[app], staged[app], app)
            }
        }
        return if (found.issues.isEmpty()) Joined(order, before) else OrderStopped(found.issues)
    }

    companion object {
        /** Completeness and form of the order itself. Nothing else is looked at, so nothing else can fill a gap. */
        fun of(order: PackOrder): OrderRead {
            // The caller may still hold both collections.
            val inputs = order.inputs?.toList().orEmpty()
            val packages = order.packages?.toMap().orEmpty()
            val found = Findings()
            val model = found.read(MODEL, order.model, modelForm)
            val stock = found.read(STOCK, order.stock, stockForm)
            val commit = found.read(COMMIT, order.commit, gitId)
            val tree = found.read(TREE, order.tree, gitId)
            // As in DeviceProof: a commit never has the name of its own tree.
            if (gitId.matches(tree) && tree == commit) found.note(ORDER, TREE, MALFORMED)
            val buildId = found.read(BUILD_ID, order.buildId, name)
            val revisionId = InputRevision.id(inputs)
            if (inputs.isEmpty() || inputs.any { it.name.isBlank() || it.revision.isBlank() }) found.note(ORDER, INPUTS, EMPTY)
            else if (revisionId == null) found.note(ORDER, INPUTS, MALFORMED)
            if (packages.isEmpty()) found.note(ORDER, PACKAGES, EMPTY)
            for ((app, sha) in packages) {
                if (!appForm.matches(app)) found.note(ORDER, PACKAGES, MALFORMED)
                else if (sha.isBlank()) found.note(ORDER, PACKAGES, EMPTY, app)
                else if (!sha256.matches(sha)) found.note(ORDER, PACKAGES, MALFORMED, app)
            }
            val runProfile = found.read(RUN_PROFILE, order.runProfile, label)
            if (order.deviceMode == null) found.note(ORDER, DEVICE_MODE, EMPTY)
            val variant = found.read(VARIANT, order.variant, name)
            val tag = found.read(TAG, order.tag, label)
            val versionId = found.read(VERSION_ID, order.versionId, name)
            val uuid = found.read(UUID, order.uuid, uuidForm)
            if (order.epochSeconds == null) found.note(ORDER, EPOCH_SECONDS, EMPTY)
            else if (order.epochSeconds !in epochs) found.note(ORDER, EPOCH_SECONDS, MALFORMED)
            val mkfs = found.read(MKFS_VERSION, order.mkfsVersion, toolForm)
            val fsck = found.read(FSCK_VERSION, order.fsckVersion, toolForm)
            if (found.issues.isNotEmpty() || revisionId == null || order.deviceMode == null || order.epochSeconds == null) {
                return OrderStopped(found.issues)
            }
            return OrderAccepted(
                RunKey(commit, revisionId, model, stock, runProfile, tag),
                DeviceProofBuild(variant, order.deviceMode, commit, tree, buildId),
                PreparedErofsIdentity(PackagingTarget(versionId, "$model-$stock", revisionId), order.epochSeconds, uuid, buildId, mkfs, fsck),
                packages)
        }
    }
}
