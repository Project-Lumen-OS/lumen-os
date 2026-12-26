// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.lumen.ci.outcomes.Outcome
import org.lumen.ci.outcomes.RunOutcomes
import org.lumen.ci.outcomes.Stage
import org.lumen.ci.outcomes.Status
import org.lumen.ci.outcomes.summarizeOutcomes
import org.lumen.ci.privateWords
import org.lumen.imageplan.Target
import org.lumen.imageplan.imageanswers.AnswerRow as Row
import org.lumen.imageplan.imageanswers.BaseOrigin
import org.lumen.imageplan.imageanswers.ImageAnswer

/** The plan together with the SHA-256 by which every later record names it. */
internal class Planned(val plan: ImagePlan, val sha256: String) {
    val head get() = plan.run.rows + listOf(listOf("plan", sha256))

    /** A record of another start, of other sources or of another form is refused, however well it fits otherwise. */
    fun owns(table: Table) = need(table.rows.take(head.size) == head, "${table.kind} is from another run or another plan")
}

private const val COMMON = "imagecommon-v1"
private const val RESULT = "imageresult-v3"
private const val ACCEPTED = "imageaccepted-v1"
internal const val STAND_IN = "stand-in of a rehearsal, not an image"

/**
 * What all images of one ABI share, looked at and hashed once: the [packages], and in a rehearsal the bases, build lists and layer inputs of its [inputs]. Only
 * the digests go on. Every computer makes the files again, and the record decides whether they are the right ones.
 */
internal fun makeCommon(planned: Planned, abi: String, inputs: NeutralInputs?, packages: Path, file: Path): Table {
    val images = planned.plan.images.filter { it.abi == abi }
    need(images.isNotEmpty(), "the plan has no image of this ABI")
    fun row(kind: String, name: String, file: Path) = look(file).let { listOf(kind, name, it.sha256, "${it.size}") }
    val rows = mutableListOf<List<String>>()
    if (inputs != null) for (base in images.map { it.base }.distinct().sorted()) {
        val seen = row("base", base, inputs.base(base))
        for (image in images.filter { it.base == base }) need(inputs.models.getValue(image.model).baseSha256 == seen[2], "the base $base is not the one of ${image.model}")
        rows += listOf(seen, row("build-list", base, inputs.buildList(base)))
    }
    for ((name, own) in packagesOf(packages, Target.of(abi))) rows += row("package", name, own)
    if (inputs != null) for ((name, own) in filesOf(inputs.layer)) {
        rows += row("layer", name, own).also { need(it[2] == name, "a layer input is not named by its SHA-256") }
    }
    return Table(COMMON, planned.head + listOf(listOf("abi", abi)) + rows).also { it.write(file) }
}

/** The common part of [abi] as it arrived. */
internal fun readCommon(planned: Planned, abi: String, file: Path): Table {
    val table = Table.read(COMMON, file)
    planned.owns(table)
    need(table.one("abi") == abi, "the common part is for another ABI")
    return table
}

/** The packages in [place] have to be the recorded ones: all of them, or with [whole] = false those that an image has asked for, and no other file. */
internal fun requirePackages(common: Table, place: Path, whole: Boolean = true): Map<String, Path> {
    val listed = common.all("package", 3).associate { (name, sha, size) -> name to (sha to size) }
    val files = packagesOf(place, Target.of(common.one("abi")))
    val present = files.mapValues { (_, file) -> look(file).let { it.sha256 to "${it.size}" } }
    val differ = (present.keys + if (whole) listed.keys else emptySet()).filter { listed[it] != present[it] }.sorted()
    need(differ.isEmpty(), "packages differ from the common part: ${differ.take(5).joinToString(" ")}")
    return files
}

/** [seen] has for each fact what is there instead of what the plan says about [image]. */
private fun requireMade(image: PlannedImage, seen: Map<String, String?>, who: String) {
    val other = seen.filter { (name, value) -> value == null || value != image.made[name] }.keys
    need(other.isEmpty(), "$who another ${other.joinToString(" and another ")} for ${image.model} than the plan")
}

/**
 * One call of Gradle for [images] of one version, out of the checkout, [together] of them at a time, in [place] or on the disk. Each one is recorded and stored as soon as it is made, and one that fails does not stop the others.
 * Their packages come out of the build cache of the common job or are made again, and are compared behind them.
 */
internal fun checkoutImages(images: List<PlannedImage>, together: Int, place: Path?): List<String> =
    listOf(IMAGES_CALL, RESULTS_CALL, "--continue") + words(images) + "-PimagesTogether=$together" + listOfNotNull(place?.let { "-PimagesIn=$it" })

private fun words(images: List<PlannedImage>) = versionOf(images).let { version -> listOf("-Pmodels=${images.joinToString(",") { it.model }}") + if (Row.checkingVersion(version)) emptyList() else listOf("-PimageVersion=$version") }

/** The one version of [images], which share a call. */
internal fun versionOf(images: List<PlannedImage>): String = images.map { it.made.getValue("version") }.distinct().single()

/** The call before that one for a trial, a beta or a stable: which of their files need a signature. Null for a check, whose images are unsigned ones. signed.sh starts it. */
internal fun orderCall(images: List<PlannedImage>, neutral: Boolean): List<String>? = when {
    Row.checkingVersion(versionOf(images)) -> null
    neutral -> listOf(":image-plan:imageStandIn", "-PimageModels=${images.joinToString(",") { it.model }}", "-PimageOrder=yes")
    else -> listOf(ORDER_CALL) + words(images)
}

/** Compares the neutral [inputs] of a rehearsal for [image] with the common part, as every computer does with its packages. */
internal fun requireNeutral(planned: Planned, image: PlannedImage, inputs: NeutralInputs, common: Path) {
    val table = readCommon(planned, image.abi, common)
    val name = image.model
    val facts = inputs.models[name] ?: refuse("no inputs of this model")
    need(facts.base == image.base, "this runner has another base for $name than the plan")
    val own = inputs.made(name)
    requireMade(image, own.keys.union(image.made.keys).associateWith(own::get), "this runner has")
    fun same(kind: String, item: String, file: Path) {
        val row = table.all(kind, 3).singleOrNull { it[0] == item } ?: refuse("the common part has no $kind $item")
        need(look(file).let { it.sha256 == row[1] && "${it.size}" == row[2] }, "$kind $item of this runner has another SHA-256 than the common part")
    }
    same("base", facts.base, inputs.base(facts.base))
    same("build-list", facts.base, inputs.buildList(facts.base))
    val listed = table.all("layer", 3).associate { it[0] to it[1] }
    val present = filesOf(inputs.layer)
    need(present.keys == listed.keys, "this runner has other layer inputs than the common part")
    for ((item, file) in present) need(look(file).sha256 == listed[item], "layer input $item of this runner has another SHA-256 than the common part")
    requirePackages(table, inputs.packages)
}

private fun summary(file: Path): ImageAnswer = ImageAnswer.read(Files.readString(file)).also { answer ->
    answer.unknown?.let { refuse("the answer has a row that nobody knows") }
    answer.twice?.let { refuse("the answer has a row twice: $it") }
}

/** The answer of the image against the plan. The job that made the image asks this, and the one that checks all of them asks again. */
private fun requireAnswer(image: PlannedImage, said: ImageAnswer, revision: String) {
    need(said.one(Row.MODEL) == listOf(image.model), "the answer is about another image")
    need(said.one(Row.AUTHORIZATION) == listOf(Row.NOT_GRANTED), "the answer speaks of an authorization")
    need(BaseOrigin.entries.none { !it.recorded && said.one(Row.ORIGIN)?.first() == it.name }, "the answer is about an image on an own base, which only its builder takes")
    need((said.one(Row.CONTAINER) ?: listOf("erofs")) == listOf(image.container), "the answer is about an image with another file system")
    val layer = said.one(Row.LAYER)?.let { if (it == listOf(Row.NONE)) "no" else if (it.size == 2) "yes" else null }
    val version = if (layer == "no") "-" else said.one(Row.LAYER_VERSION)?.firstOrNull()
    // A UUID of the recipe is worked out from the version, the build and the base, all three of which are compared here.
    val uuid = said.one(Row.UUID)?.singleOrNull()?.takeIf(NeutralInputs.UUID::matches).let { if (it != null && image.made["uuid"] == "-" && said.one(Row.UUID_SOURCE).let { by -> by != null }) "-" else it }
    val epoch = said.one(Row.EPOCH)?.singleOrNull()?.let { if (image.made["epoch"] == "-" && (it.toLongOrNull() ?: 0) > 0) "-" else it }
    // Of a checkout the plan knows the name of the base alone. All images of one base are compared with each other later.
    fun later(fact: String, value: String?) = if (value != null && image.made[fact] == LATER) LATER else value
    requireMade(image, mapOf("base" to later("base", said.one(Row.BASE)?.singleOrNull()), "build" to later("build", said.one(Row.BUILD)?.singleOrNull()), "epoch" to epoch, "uuid" to uuid, "layer" to layer, "version" to version), "the answer names")
    need((layer == "no" || Row.checkingVersion("$version")) == (said.one(Row.SIGNED) == null), "the answer is about an image ${if (said.one(Row.SIGNED) == null) "without signed files that has the version of a release or a trial" else "with signed files that is only a check"}")
    need((layer == "no" || Row.localVersion("$version")) == (said.one(Row.RELEASE_CANDIDATE) == null), "the answer names a version of a release without its decision, or a decision without such a version")
    need(said.one(Row.LAYER_SOURCE_COMMIT)?.singleOrNull() == if (layer == "no" || Row.localVersion("$version")) null else revision, "the answer names another source commit than the one of these sources, or none for a release")
}

/** Some value for each fact that the plan of a checkout leaves to its recipe. */
internal val NEUTRAL_FACTS = mapOf(Row.BASE to "0".repeat(64), Row.EPOCH to "1230768000", Row.UUID to "00000000-0000-0000-0000-000000000001", Row.BUILD to "neutral")

/** What the task image would say about [seen], for a rehearsal. A fact that the plan does not know is taken from [some]. */
internal fun standInAnswer(image: PlannedImage, seen: Seen, revision: String, some: Map<Row, String> = emptyMap()): String {
    fun made(row: Row) = row.row(image.made.getValue(row.word).let { if (it == LATER) some[row] ?: it else it })
    return ImageAnswer(listOf(Row.IMAGE_SUMMARY.row(1), Row.NOTE.row(STAND_IN), Row.MODEL.row(image.model), Row.CONTAINER.row(image.container), Row.IMAGE.row(seen.sha256, seen.size),
        if (image.made["layer"] == "yes") Row.LAYER.row("neutral", "0".repeat(64)) else Row.LAYER.row(Row.NONE), Row.LAYER_VERSION.row(image.made.getValue("version"), "202601010000"),
        made(Row.BASE), made(Row.EPOCH), made(Row.UUID), made(Row.BUILD)) + (if (Row.UUID in some) listOf(Row.UUID_SOURCE.row("neutral")) else emptyList()) + image.made.getValue("version").let { version ->
        val (signed, released) = (image.made["layer"] == "yes" && !Row.checkingVersion(version)) to (image.made["layer"] == "yes" && !Row.localVersion(version))
        listOfNotNull(Row.LAYER_SOURCE_COMMIT.row(revision).takeIf { released }, Row.SIGNED.row("0".repeat(64), "0".repeat(64)).takeIf { signed }, Row.RELEASE_CANDIDATE.row("neutral").takeIf { released })
    } +
        listOf(Row.AUTHORIZATION.row(Row.NOT_GRANTED))).text()
}

/** What the tasks of a job did, from the lines `made cached current` that ci/shared.init.gradle.kts leaves in [file], one for each call of Gradle: made anew, taken from the build cache, or up to date. */
internal fun taskCounts(file: String?): String = file?.let(Path::of)?.takeIf(Files::isRegularFile)?.let(Files::readAllLines).orEmpty().map { line -> line.split('\t').map(String::toInt) }
    .let { calls -> "${calls.size} calls of Gradle, tasks ${calls.sumOf { it[0] }} made, ${calls.sumOf { it[1] }} from the cache, ${calls.sumOf { it[2] }} up to date" }

/** Where and how one image was made. Nothing is decided by it, people read it in the report. */
internal data class MadeOn(val runner: String, val attempt: Int, val seconds: Long, val kept: String)

/** What `image` leaves in [IMAGES] for a model: the image itself and its answers. */
internal const val IMAGES = "build/images"
internal const val IMAGE_FILE = "system.img"
private const val SUMMARY = "summary.tsv"
private val answers = listOf(SUMMARY, "differences.tsv")

/** The handover of one image out of the directory [left]: its answers and a record about them. The image itself is named by its SHA-256. [common] is the file of its ABI. */
internal fun takeResult(planned: Planned, image: PlannedImage, rehearsal: Boolean, common: Path, left: Path, made: MadeOn, place: Path): Table {
    val name = image.model
    val files = answers.associateWith { left.resolve(it) }
    need(files.values.all { Files.isRegularFile(it, NOFOLLOW_LINKS) }, "the image has no complete answer")
    val said = summary(files.getValue(SUMMARY))
    val standIn = said.one(Row.NOTE) == listOf(STAND_IN)
    need(!standIn || rehearsal, "a stand-in is no image")
    requireAnswer(image, said, planned.plan.run.revision)
    val seen = look(left.resolve(IMAGE_FILE))
    need(said.one(Row.IMAGE) == listOf(seen.sha256, "${seen.size}"), "the image is not the one of its answer")
    need(Files.notExists(place, NOFOLLOW_LINKS), "an occupied place for the result")
    Files.createDirectories(place)
    val rows = files.map { (item, file) -> look(Files.copy(file, place.resolve(item))).let { listOf("file", item, it.sha256) } }
    return Table(RESULT, planned.head + listOf(listOf("model", name), listOf("image", seen.sha256, "${seen.size}"), listOf("common", look(common).sha256),
        listOf("made-by", if (standIn) "STAND-IN" else "image"), listOf("made-on", made.runner, "${made.attempt}", "${made.seconds}", made.kept)) + rows).also { it.write(place.resolve("result.tsv")) }
}

/** Why an image of a beta or a stable is not there yet, although nothing is wrong with it. */
internal const val WAITS = "waits for its signature"

private class ReadResult(val image: List<String>, val base: String, val made: MadeOn)

private fun readResult(planned: Planned, image: PlannedImage, commonSha256: String, place: Path): ReadResult {
    val table = Table.read(RESULT, place.resolve("result.tsv"))
    planned.owns(table)
    need(table.one("model") == image.model, "the result is about another model")
    val listed = table.all("file", 2).associate { it[0] to it[1] }
    val present = filesOf(place).filterKeys { it != "result.tsv" }.mapValues { look(it.value).sha256 }
    need(listed == present && listed.keys == answers.toSet(), "wrong digest or a wrong file in the result")
    need(table.one("common") == commonSha256, "made from another common part")
    val (sha, size) = table.all("image", 2).single()
    val said = summary(place.resolve(SUMMARY))
    need(said.one(Row.IMAGE) == listOf(sha, size), "the record names another image than its answer")
    requireAnswer(image, said, planned.plan.run.revision)
    need(table.one("made-by").let { it == "image" || it == "STAND-IN" && planned.plan.rehearsal }, "made in another way than the plan asks for")
    val made = table.all("made-on", 4).single().let { MadeOn(it[0], it[1].toInt(), it[2].toLong(), it[3]) }
    return ReadResult(listOf(image.model, sha, size), said.one(Row.BASE)!!.single(), made)
}

/**
 * Every image of the plan with what is known about it. The plan says what has to be there, not the files that happened to arrive. [answers] has the summary of each image. [waits] are the ones without
 * their signed files, and [asked] all questions that this start has ever laid down, answered or not: so the same table comes out as long as nothing new is asked.
 */
internal class Checked(val outcomes: RunOutcomes, val images: List<List<String>>, val made: Map<String, MadeOn>, val table: Table, val answers: Map<String, Path>, val waits: Set<String>, val asked: Map<String, String>)

/** The folder image-<model> of each result. A job leaves one artifact with all of its results. GitHub unpacks several artifacts into folders with their names, but a single one into [results] itself. */
private fun placesOf(results: Path): Map<String, Path> {
    if (!Files.isDirectory(results, NOFOLLOW_LINKS)) return emptyMap()
    val all = Files.walk(results, 3).use { every -> every.filter { "${it.fileName}" == "result.tsv" }.map { it.parent }.toList() }
    return all.associateBy { "${it.fileName}" }.also { need(it.size == all.size, "two results of one image") }
}

/** The result of [image] that an earlier attempt of the same job has left in [results], if it holds still: about this plan, this common part and an image that is in [store]. */
internal fun earlierResult(planned: Planned, image: PlannedImage, common: Path, results: Path, store: ImageStore?): Path? = placesOf(results)["image-${image.model}"]?.takeIf { place ->
    val read = try { readResult(planned, image, look(common).sha256, place) } catch (_: ImageRefused) { return null }
    val file = store?.file(read.image[1]) ?: return@takeIf read.made.kept == NOT_KEPT
    Files.isRegularFile(file, NOFOLLOW_LINKS) && "${Files.size(file)}" == read.image[2]
}
internal const val NOT_KEPT = "not kept"

/** [waiting] has a file for each image whose job has ended without the signed files, see signed.sh. One that was made since has a result, and that counts. */
internal fun checkResults(planned: Planned, commons: Path, results: Path, waiting: Path? = null): Checked {
    val plan = planned.plan
    val left = waiting?.takeIf { Files.isDirectory(it, NOFOLLOW_LINKS) }?.let(::filesOf).orEmpty()
    val waits = left.keys.map { name -> name.substringAfterLast('/') }.toSet()
    val expected = plan.images.associateBy { "image-${it.model}" }
    val present = placesOf(results)
    need((present.keys - expected.keys).isEmpty(), "a result that the plan does not have")
    val shared = plan.abis.associateWith { abi ->
        runCatching { commons.resolve("common-$abi.tsv").let { readCommon(planned, abi, it); look(it).sha256 } }
    }
    val images = mutableListOf<List<String>>()
    val made = mutableMapOf<String, MadeOn>()
    val answers = mutableMapOf<String, Path>()
    val bases = mutableMapOf<String, String>()
    val facts = expected.map { (place, image) ->
        val common = shared.getValue(image.abi).getOrNull()
        image.model to mapOf("result" to when {
            place !in present -> Outcome(Status.BLOCKED, listOf(if (image.model in waits) WAITS else "no result from the image job"))
            common == null -> Outcome(Status.BLOCKED, listOf("no common part to compare with"))
            else -> try {
                val read = readResult(planned, image, common, present.getValue(place))
                need(bases.getOrPut(image.base) { read.base } == read.base, "made on another base ${image.base} than the images before it")
                val answer = present.getValue(place).resolve(SUMMARY)
                images += read.image + look(answer).sha256
                answers[image.model] = answer
                made[image.model] = read.made
                Outcome(Status.PASS)
            }
                catch (refused: ImageRefused) { Outcome(Status.FAIL, listOf(refused.message!!.removePrefix("BLOCKED: "))) }
        })
    }.toMap()
    val outcomes = summarizeOutcomes(plan.images.associate { it.model to mapOf("image" to Stage(setOf("result"), setOf("common-${it.abi}"))) }, facts,
        shared.map { (abi, seen) -> "common-$abi" to (if (seen.isSuccess) Outcome(Status.PASS) else Outcome(Status.FAIL, listOf("${seen.exceptionOrNull()?.message}"))) }.toMap())
    return Checked(outcomes, images, made, Table(ACCEPTED, planned.head + images.map { listOf("image") + it }), answers, expected.values.filter { "image-${it.model}" !in present && it.model in waits }.map { it.model }.toSet(), Questions.read(left.values))
}

/** One image that the report has accepted, and the SHA-256 of its summary.tsv, which says what is in it and by whom it is signed. */
internal data class Accepted(val image: Seen, val answer: String)

internal fun readAccepted(planned: Planned, file: Path): Map<String, Accepted> {
    val table = Table.read(ACCEPTED, file)
    planned.owns(table)
    return table.all("image", 4).associate { (model, sha, size, answer) -> model to Accepted(Seen(sha, size.toLong()), answer) }
        .also { need(it.keys == planned.plan.images.map { image -> image.model }.toSet(), "not every image of the plan was accepted") }
}

/**
 * What may stand on a page that everybody can read. The names of the computers go, and a text in which something else is found that has no place in public, such
 * as an address or a path of a home directory, goes as a whole: whoever may see it finds it in the private run.
 */
internal fun publicText(text: String): String = text.replace(Regex("\\br_[0-9]+\\b"), "a computer").let { open ->
    if (privateWords(open).isEmpty()) open else "### Lumen images\nThe answer of this run has something in it that does not belong here. It is in the private run.\n"
}

/** For people: one row for each model, and what was left out with its reason. An [open] one says nothing about the computers. */
internal fun report(plan: ImagePlan, checked: Checked?, open: Boolean = false, /** How the computer with the keys gets to know what is asked. */ asked: String? = null): String = buildString {
    val done = checked?.images.orEmpty().associateBy { it[0] }
    appendLine("### Lumen images: ${plan.kind.name.lowercase()}${if (plan.rehearsal) " (rehearsal)" else ""}")
    if (checked != null) appendLine("${done.size} of ${plan.images.size} built from `${plan.run.revision}`, ${plan.left.size} left out\n")
    // What an image may become is said before the build, and behind it only where somebody goes on from here to a release.
    val may = checked == null || plan.kind.goesOut
    val columns = (if (checked == null) listOf("image") else listOfNotNull("image", "state", "on".takeIf { !open }, "minutes", "SHA-256", "file".takeIf { !open })) + if (may) listOf("may be a beta", "may be a stable", "ways") else emptyList()
    fun line(cells: List<String>) = appendLine(cells.joinToString(" | ", "| ", " |"))
    line(columns)
    line(columns.map { "---" })
    for (image in plan.images) {
        val name = image.model
        val built = checked?.let {
            val outcome = it.outcomes.models[name]?.outcome
            val made = it.made[name]
            listOf(outcome?.run { if (status == Status.PASS) "built" else "$status ${reasons.joinToString(", ")}" } ?: "not built") +
                (made?.run { listOfNotNull(runner.takeIf { !open }, "%.1f".format(java.util.Locale.ROOT, seconds / 60.0)) } ?: listOfNotNull("-".takeIf { !open }, "-")) + listOfNotNull(done[name]?.get(1) ?: "-", (made?.kept ?: "-").takeIf { !open })
        }.orEmpty()
        line(listOf(name) + built + if (may) listOf(image.beta, image.stable, image.ways.joinToString(" ") { it.name.lowercase() }.ifEmpty { "-" }) else emptyList())
    }
    if (!plan.rehearsal) appendLine(if (plan.kind == Kind.CHECK) "\nEvery image is local and unsigned. Nothing here signs or publishes one." else "\nEvery image is packed with files that the computer with the keys has signed. Nothing here publishes one." +
        if (plan.kind == Kind.TRIAL) " A trial is for our own projectors and never released: `trialUpdate` makes the update for one of them, see docs/RELEASE.md." else "")
    checked?.waits?.takeIf { it.isNotEmpty() }?.let { appendLine("\n${it.size} of them wait for their signature: ${it.sorted().joinToString(" ")}. ${asked ?: "Start `signer.jar` on the computer with the keys, and then `Re-run failed jobs` here."}") }
    for (image in plan.images) image.made["version"]?.takeIf { it != "-" && !Row.checkingVersion(it) }?.let { appendLine("* ${image.model} has the version $it inside, as a ${if (Row.localVersion(it)) "trial" else "candidate"}") }
    if (plan.left.isNotEmpty()) appendLine("\nLeft out:")
    for ((model, reason) in plan.left) appendLine("* $model: $reason")
}
