// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.localimage

import org.lumen.gradle.erofs.ErofsProfile
import org.lumen.gradle.erofs.PackagingTarget
import org.lumen.gradle.erofs.PreparedErofsIdentity
import org.lumen.gradle.erofs.hash
import org.lumen.gradle.erofs.identityread.ErofsIdentitySeen
import org.lumen.gradle.erofs.identityread.requireReadback
import org.lumen.gradle.erofs.paxext4.E2FS
import org.lumen.gradle.erofs.paxext4.E2FSCK
import org.lumen.gradle.erofs.paxext4.E2FS_VERSION
import org.lumen.gradle.erofs.paxext4.Ext4Order
import org.lumen.gradle.erofs.paxext4.MKE2FS
import org.lumen.gradle.erofs.paxext4.PaxExt4Published
import org.lumen.gradle.erofs.paxpack.PaxErofsPublished
import org.lumen.gradle.erofs.paxprofile.LOCAL
import org.lumen.gradle.erofs.paxprofile.PaxErofsProfile
import org.lumen.gradle.erofs.paxprofile.UNSIGNED
import org.lumen.gradle.erofs.sha256
import org.lumen.imageplan.systemlayer.LayerFact
import org.lumen.imageplan.systemlayer.LayerFacts
import org.lumen.imageplan.systemlayer.LayerStamps
import org.lumen.imageplan.systemlayer.LayerTerm
import org.lumen.imageplan.systemlayer.layerImageUuid
import org.lumen.tracks.imageanswers.AnswerRow as Row
import org.lumen.tracks.imageanswers.BaseOrigin
import org.lumen.tracks.imageanswers.ImageAnswer
import java.util.HexFormat

// What an image is ordered as and the answers about it, apart from gradle/images.gradle.kts so that they can be checked.
// Everything here is about one local image. None of it is a permission to install, sign or release.

/** The words that go with every image. */
fun imageNote(signed: Boolean) = if (signed) "local, with signed packages, no permission to install or release" else "local, unsigned, no permission to install, sign or release"

/**
 * What the recipe of a model fixes about one image beside its files: the time and the UUID, and for ext4 the start value of its directory hashes and its free room. Nobody chooses any of
 * them. They follow from layer/models.tsv, the version, the build id and the base, so the same order has the same image. [madeOf] is the text behind the UUID, null for ext4, whose UUID
 * the table has as it is. [budget] is the most bytes that the image may have.
 */
class LocalImage private constructor(val pair: ImagePair, val container: String, val version: String, val build: String, val base: String, /** The SHA-256 of the file that is read as the base, see LayerGround. */ val baseFile: String, /** Whether the files that came back from the signing computer are in it. */ val signed: Boolean, val identity: PreparedErofsIdentity, val madeOf: String?,
    private val seed: String?, private val room: Long?, val budget: Long?) {
    val ext4 get() = container == "ext4"
    val hashSeed: String get() = checkNotNull(seed) { "BLOCKED: only an ext4 image has a hash seed" }
    val reserve: Long get() = checkNotNull(room) { "BLOCKED: only an ext4 image has a reserve" }
    val profile get() = if (ext4) ErofsProfile.PAX_EXT4_V1 else ErofsProfile.PAX_LZ4HC_NOINLINE_V1
    /** The program that makes the image and the one that checks it, for the gates before the packer. */
    val makers: Pair<String, String> get() = if (ext4) MKE2FS.sha to E2FSCK.sha else PaxErofsProfile.PAX_LZ4HC_NOINLINE_V1.run { mkfsSha256 to fsckSha256 }

    companion object {
        /** The name of the base of [model] in the text of layer/models.tsv. */
        fun baseOf(models: String, model: String): String = requireNotNull(facts(models, model)?.get(LayerFact.BASE)) { "BLOCKED: layer/models.tsv has no base for $model" }

        /** From the text of layer/models.tsv. [base] is the SHA-256 of the recorded image of the base, and [baseFile] that of the published one. */
        fun of(models: String, pair: ImagePair, container: String, version: String, build: String, base: String, baseFile: String = base, signed: Boolean = false): LocalImage {
            val facts = requireNotNull(facts(models, pair.model)) { "BLOCKED: layer/models.tsv has no ${pair.model}" }
            val stamps = requireNotNull(LayerStamps.of(pair.model, facts)) { "BLOCKED: layer/models.tsv has no time and no UUID for ${pair.model}" }
            val seconds = requireNotNull(stamps.seconds(build)?.takeIf { it in 1..4_294_967_295L }) { "BLOCKED: layer/models.tsv has no epoch for ${pair.model}" }
            val madeOf = stamps.name(version, build, base)
            val uuid = requireNotNull(stamps.fixed ?: madeOf?.let(::layerImageUuid)) { "BLOCKED: layer/models.tsv has no uuid for ${pair.model}" }
            val ext4 = container == "ext4"
            require(ext4 == (stamps.fixed != null)) { "BLOCKED: ${pair.model} has an image with $container, and its uuid in layer/models.tsv is ${if (ext4) "a text" else "that of an ext4 image"}" }
            val tool = PaxErofsProfile.PAX_LZ4HC_NOINLINE_V1.let { if (ext4) E2FS_VERSION to E2FS_VERSION else it.mkfsVersion to it.fsckVersion }
            // The name goes into the summary. It never looks like that of a release.
            val identity = PreparedErofsIdentity(PackagingTarget(LOCAL, "$pair", UNSIGNED), seconds, uuid, "local-$version-$build", tool.first, tool.second)
            fun bytes(name: String, value: String?) = value?.let { requireNotNull(it.toLongOrNull()) { "BLOCKED: nobody says how many bytes the $name $it is" } }
            val room = if (ext4) requireNotNull(bytes("reserve", facts[LayerTerm.RESERVE])) { "BLOCKED: layer/models.tsv has no reserve for ${pair.model}" } else null
            val seed = if (ext4) requireNotNull(stamps.hashSeed) { "BLOCKED: layer/models.tsv has no hash_seed for ${pair.model}" } else null
            // The packer would refuse the same order, but only behind the stage and the archive.
            if (ext4) try { Ext4Order(seconds, uuid, seed!!, room!!) } catch (refusal: IllegalArgumentException) { throw IllegalArgumentException("BLOCKED: the order of the ext4 image: ${refusal.message}", refusal) }
            return LocalImage(pair, container, version, build, base, baseFile, signed, identity, madeOf, seed, room, bytes("budget", facts[LayerFact.BUDGET]))
        }

        /** What the table says about [model], null if it has no row of it. It is read by the class that the planner reads it with, and the stage checks all of it. */
        private fun facts(models: String, model: String): LayerFacts? = LayerFacts.read(LayerFacts.rows(models)) { issue, id, key, _ -> throw IllegalArgumentException("BLOCKED: models.tsv $issue ${listOfNotNull(id, key).joinToString(" ")}") }[model]
    }
}

private const val EXACT = "PACKREAD EXACT "
private const val MATCH = "IMAGE MATCH "
/** The origin that an answer names, null for one that is no word of [BaseOrigin]. A build stage is not named in the header and the report of an image. */
private fun originOf(word: String?): BaseOrigin? = BaseOrigin.entries.singleOrNull { it.name == word }

/** The fields of a header, exactly the [names] and for a base that is no recorded build stage its origin, of the image with this digest. */
internal fun imageHeader(header: String, names: Set<Row>, sha256: String): Map<Row, String> {
    val rows = ImageAnswer.read(header).rows.map { Row.of(it.first()) to it.drop(1).joinToString("\t") }
    val read = rows.toMap()
    // A repeated field would hide its first value, and an unknown one would go unseen.
    check(read.size == rows.size && read.keys - Row.ORIGIN == names) { "BLOCKED: header of the image with the fields ${ImageAnswer.read(header).rows.map { it.first() }}" }
    check(read[Row.IMAGE] == sha256) { "BLOCKED: the header was read from another image than the one packed in this build" }
    read[Row.ORIGIN].let { check(it == null || originOf(it)?.said == true) { "BLOCKED: the header names the origin $it" } }
    return names.associateWith(read::getValue) + listOfNotNull(read[Row.ORIGIN]?.let { Row.ORIGIN to it })
}

/** The word about the base in the answer about its image, nothing for a build stage. */
private fun origin(read: Map<Row, String>) = read[Row.ORIGIN]?.let { "origin=$it " }.orEmpty()

/** Accepts only the one line about a comparison of [count] nodes without a difference. */
internal fun imageNodes(pair: String, sha256: String, count: Int, nodes: String) {
    val wanted = "${EXACT}pair=$pair partition=system image=$sha256 read=$sha256 nodes=$count inodes=NOT_TESTED -\n"
    check(nodes == wanted) { "BLOCKED: no exact comparison of this image: ${nodes.substringBefore('\n').take(300)}" }
}

fun imageDigest(bytes: ByteArray): String = HexFormat.of().formatHex(sha256().digest(bytes))
fun imageDigest(file: java.io.File): String = hash(file.toPath())

/**
 * The one answer about the image: [nodes] is the comparison of every inode with the tree that was audited again, [header]
 * what the same reading found beside them. Both have to be about the image that was [published] in this build, and the
 * counts of two separate readings have to agree.
 */
fun LocalImage.report(published: PaxErofsPublished, nodes: String, header: String): String {
    val read = imageHeader(header, Row.erofsHeader, published.sha256)
    identity.requireReadback(ErofsIdentitySeen(read[Row.UUID], read[Row.EPOCH]?.toLongOrNull()))
    check(read[Row.FILES] == "${published.files}" && read[Row.COMPRESSED] == "${published.compressed}") {
        "BLOCKED: two readings count ${read[Row.FILES]} files and ${read[Row.COMPRESSED]} compressed, then ${published.files} and ${published.compressed}"
    }
    imageNodes("$pair", published.sha256, published.nodes, nodes)
    return "${MATCH}pair=$pair image=${published.sha256} uuid=${read[Row.UUID]} epoch=${read[Row.EPOCH]} files=${read[Row.FILES]} " +
        "compressed=${read[Row.COMPRESSED]} capabilities=${read[Row.CAPABILITIES]} ${origin(read)}${imageNote(signed)}\n$nodes"
}

/** The same for an image with ext4. */
fun LocalImage.report(published: PaxExt4Published, nodes: String, header: String): String {
    val read = imageHeader(header, Row.ext4Header, published.sha256)
    for ((name, wanted) in listOf(Row.UUID to identity.uuid, Row.HASH_SEED to hashSeed, Row.EPOCH to "${identity.epochSeconds}", Row.FOREIGN_TIMES to "0", Row.FILES to "${published.files}", Row.CAPABILITIES to "${published.capabilities}"))
        check(read[name] == wanted) { "BLOCKED: the image has ${name.word} ${read[name]}, not $wanted" }
    check(published.reserve == reserve) { "BLOCKED: the image was ordered with ${published.reserve} free bytes, not $reserve" }
    val least = Ext4Order.leastFree(reserve)
    check(read[Row.FREE_BLOCKS] == "${published.freeBlocks}" && published.freeBlocks >= least) { "BLOCKED: the image has ${read[Row.FREE_BLOCKS]} free blocks, the packer counted ${published.freeBlocks}, and $least are the reserve" }
    imageNodes("$pair", published.sha256, published.nodes, nodes)
    return "${MATCH}pair=$pair image=${published.sha256} uuid=${read[Row.UUID]} epoch=${read[Row.EPOCH]} files=${read[Row.FILES]} " +
        "capabilities=${read[Row.CAPABILITIES]} free-blocks=${read[Row.FREE_BLOCKS]} ${origin(read)}${imageNote(signed)}\n$nodes"
}

/**
 * What was made from what. [stage] has the bytes of stage.tsv of the delivery, which names every record and every package, and [staged] is the
 * [imageDigest] that this file had when the stage of this build was done. [report] is the answer of [LocalImage.report] in this build.
 */
fun LocalImage.summary(published: PaxErofsPublished, staged: String?, stage: ByteArray, report: String): String {
    val seen = StageAnswer(this, published.nodes, published.sha256, staged, stage, report)
    requirePublished(published.image, published.sha256, published.size, published.budget)
    val tools = PaxErofsProfile.PAX_LZ4HC_NOINLINE_V1
    return ImageAnswer(seen.head + listOf(
        Row.ARCHIVE.row(published.archiveSha256), Row.CONTAINER.row(container), Row.IMAGE.row(published.sha256, published.size), Row.BUDGET.row(published.budget),
        Row.NODES.row(published.nodes), Row.FILES.row(published.files), Row.COMPRESSED.row(checkNotNull(published.compressed) { "BLOCKED: nobody counted the compressed files" }),
        Row.CAPABILITIES.row(Regex(" capabilities=([0-9]+) ").find(report)!!.groupValues[1]),
        Row.LINKS_IN_OWN_BLOCK.row(checkNotNull(published.movedLinks) { "BLOCKED: nobody looked for links that the kernel refuses" }),
        // One number for each run of mkfs.erofs.
        Row.CLEARED_PADDINGS.row(*checkNotNull(published.clearedPaddings) { "BLOCKED: nobody looked for bytes that the packer leaves between two inodes" }.toTypedArray())) +
        seen.layer + listOf(
        Row.MKFS_EROFS.row(tools.mkfsVersion, tools.mkfsSha256), Row.FSCK_EROFS.row(tools.fsckVersion, tools.fsckSha256)) + others(published.others) + listOf(
        Row.EPOCH.row(identity.epochSeconds), Row.UUID.row(identity.uuid), Row.UUID_SOURCE.row(checkNotNull(madeOf))) + seen.tail).text()
}

/** The same for an image with ext4. */
fun LocalImage.summary(published: PaxExt4Published, staged: String?, stage: ByteArray, report: String): String {
    val seen = StageAnswer(this, published.nodes, published.sha256, staged, stage, report)
    requirePublished(published.image, published.sha256, published.size, published.budget)
    return ImageAnswer(seen.head + listOf(
        Row.ARCHIVE.row(published.archiveSha256), Row.CONTAINER.row(container), Row.IMAGE.row(published.sha256, published.size), Row.BUDGET.row(published.budget),
        Row.NODES.row(published.nodes), Row.FILES.row(published.files), Row.CAPABILITIES.row(published.capabilities)) + seen.layer +
        E2FS.map { tool -> checkNotNull(Row.of(tool.name)) { "${tool.name} has no row in the summary" }.row(E2FS_VERSION, tool.sha) } + others(published.others) +
        listOf(Row.EPOCH.row(identity.epochSeconds), Row.UUID.row(identity.uuid), Row.HASH_SEED.row(hashSeed), Row.RESERVE.row(published.reserve), Row.FREE_BLOCKS.row(published.freeBlocks)) + seen.tail).text()
}

/** The rows above name the pinned programs. Here is what ran in the place of one of them. No release has such a row. */
private fun LocalImage.others(all: List<String>): List<List<String>> = all.map { Row.OTHER_PROGRAM.row(it) }.also { check(it.isEmpty() || Row.localVersion(version)) { "BLOCKED: a release is made with the pinned programs alone: ${all.joinToString(", ")}" } }

private fun LocalImage.requirePublished(image: java.io.File, sha256: String, size: Long, allowed: Long) {
    check(budget == null || allowed == budget) { "BLOCKED: the image was packed for a budget of $allowed bytes, not $budget" }
    check(size <= allowed && image.length() == size && hash(image.toPath()) == sha256) { "BLOCKED: the image is no longer the one that was compared" }
}

/** The rows of stage.tsv that a summary repeats, after the questions whether the file belongs to this build and to this [image]. */
internal class StageAnswer(image: LocalImage, nodes: Int, sha256: String, staged: String?, stage: ByteArray, report: String) {
    /** The first and the last rows of every summary, whatever the container is. */
    val head: List<List<String>>
    val tail: List<List<String>>
    val layer: List<List<String>>

    init {
        check(staged != null && imageDigest(stage) == staged) { "BLOCKED: stage.tsv is not the one that the stage of this build wrote" }
        val answer = ImageAnswer.read(stage.decodeToString())
        fun row(name: Row): List<String> = checkNotNull(answer.one(name)) { "BLOCKED: stage.tsv has no single row ${name.word}" }
        check(row(Row.PAIR).joinToString("-") == "${image.pair}" && row(Row.NODES) == listOf("$nodes")) { "BLOCKED: stage.tsv is about another delivery" }
        check(row(Row.IMAGE) == listOf(image.baseFile)) { "BLOCKED: stage.tsv is about another base than the one that the image was ordered for" }
        check(row(Row.AUTHORIZATION) == listOf(Row.NOT_GRANTED)) { "BLOCKED: stage.tsv names an authorization" }
        val origin = row(Row.ORIGIN)
        val stands = originOf(origin.singleOrNull())
        val restored = stands == BaseOrigin.RESTORED_STAGE
        val list = row(if (restored) Row.RESTORED_LIST else Row.BUILD_LIST)
        check(stands != null && list.singleOrNull()?.matches(Regex("[0-9a-f]{64}")) == true) { "BLOCKED: stage.tsv names no list of the build behind its origin" }
        // What takes the place of the build list goes on into the summary, with what is missing. A build stage has none of these rows.
        val proofs = answer.rows.filter { it.first().startsWith("restored-") && it.first() != Row.RESTORED_LIST.word }
        if (restored) check(answer.all(Row.BUILD_LIST).isEmpty() && proofs.map { it.first() }.distinct() == Row.restored.map { it.word }) { "BLOCKED: stage.tsv says only a part about its restored origin" }
        else check(proofs.isEmpty() && answer.all(Row.RESTORED_LIST).isEmpty()) { "BLOCKED: stage.tsv calls a restored origin a build stage" }
        check(report.startsWith("${MATCH}pair=${image.pair} image=$sha256 ")) { "BLOCKED: the image was not compared in this build" }
        check(Regex(" origin=(\\S+) ").find(report.substringBefore('\n'))?.groupValues?.get(1) == stands.name.takeIf { stands.said }) { "BLOCKED: the image and stage.tsv name another origin of the base" }
        layer = answer.rows.filter { it.first() == Row.LAYER.word || it.first().startsWith("layer-") }
        check(layer.map { it.first() } == Row.layer.filter { it != Row.LAYER_SOURCE_COMMIT || answer.one(it) != null }.map { it.word } && layer.first().size == 3) { "BLOCKED: stage.tsv says only a part about its layer" }
        // The time and the UUID were worked out before the first task ran. The stage says from which version and build id the delivery was really made.
        check(row(Row.LAYER_VERSION) == listOf(image.version, image.build)) { "BLOCKED: the delivery has another version or build id than the image was ordered with" }
        val candidate = answer.one(Row.RELEASE_CANDIDATE)?.single()
        check(Row.localVersion(image.version) == (candidate == null)) { "BLOCKED: stage.tsv names ${if (candidate == null) "no decision" else "a decision"} for the version ${image.version}" }
        check((answer.one(Row.LAYER_SOURCE_COMMIT) == null) == (candidate == null)) { "BLOCKED: stage.tsv names ${if (candidate == null) "a source commit for a checking build" else "no source commit for a release"}" }
        check(stands.recorded || candidate == null) { "BLOCKED: stage.tsv names a release on an own base" }
        // All of the above are asked by their names. What is left over would go unread.
        check(answer.unknown == null && answer.twice == null) { "BLOCKED: stage.tsv has the row ${answer.unknown ?: answer.twice}, which nobody knows or which may stand only once" }
        // An unsigned image says what it lacks, and a signed one which order was answered, by whose keys and in which files.
        check((answer.one(Row.SIGNED) != null) == image.signed && answer.all(Row.SIGNED_BY).isNotEmpty() == image.signed && answer.all(Row.SIGNED_FILE).isNotEmpty() == image.signed && (!image.signed || answer.all(Row.UNSIGNED).isEmpty())) {
            "BLOCKED: stage.tsv is about ${if (image.signed) "an unsigned delivery, and the image was ordered with signed files" else "signed files, and the image was ordered without any"}" }
        check(image.signed || Row.localVersion(image.version)) { "BLOCKED: an image with the version ${image.version} is only finished with its signed files, -PsignedFiles=<directory>" }
        head = listOf(Row.IMAGE_SUMMARY.row(1), Row.NOTE.row(imageNote(image.signed)), Row.PAIR.row("${image.pair}"), Row.BASE.row(image.base), Row.BASE_FILE.row(image.baseFile), Row.STAGE.row(staged), Row.ORIGIN.row(origin.single(), list.single())) + proofs +
            answer.of(listOf(Row.COMMIT, Row.REVIEW, Row.PACKAGE))
        tail = answer.of(listOf(Row.UNSIGNED)) + answer.of(listOf(Row.SIGNED, Row.SIGNED_BY, Row.SIGNED_FILE)) + listOf(Row.BUILD.row(image.identity.buildId)) + answer.of(listOf(Row.RELEASE_CANDIDATE)) + listOf(Row.AUTHORIZATION.row(Row.NOT_GRANTED))
    }
}
