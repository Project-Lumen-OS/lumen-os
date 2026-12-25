// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.localimage

import org.lumen.gradle.erofs.paxpack.PaxErofsPublished
import org.lumen.imageplan.systemlayer.layerImageUuid
import org.lumen.tracks.imageanswers.IMAGE_DISK_MIB
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat

// What an image is ordered as, which images somebody means and the answers about them, as texts: no image, archive or packer. The cases belong to PaxProfileTest.
private val PAIR = ImagePair("g0111", "v1.3.38")
private const val BUILD = "202612170949"
private const val MAKER = "d770f4cf4d3579da63584972ee1ad6b8da0c008947874dc469ebb1ef6648867d"
private const val CHECKER = "8bc2596495e8d832cd94008aed4b301b1ec3fe512e430b39e608d5122a609d20"
private const val OWN = "2c1d0e9f-8a7b-4c6d-9e5f-4a3b2c1d0e9f"
private const val SEED = "7a6b5c4d-3e2f-4d1c-8b9a-0f1e2d3c4b5a"
private const val NOTE = "local, unsigned, no permission to install, sign or release"
private const val SIGNED = "local, with signed packages, no permission to install or release"
private val BASE = "a".repeat(64)
private val ARCHIVE = "b".repeat(64)
private val OTHER = "d".repeat(64)
private val LIST = "e".repeat(64)

private fun refused(text: String, block: () -> Unit) {
    val error = runCatching(block).exceptionOrNull()
    check((error is IllegalArgumentException || error is IllegalStateException) && error.message.orEmpty().startsWith(text)) { "expected '$text', got $error" }
    println("  REFUSED ${error.message}")
}

/** The columns of layer/models.tsv, with what the descriptors of some models say about the public image. */
private val MODELS = """
    layer-models|2
    model|key|value
    g0111|recipe|neutral
    g0111|base|arm64
    g0111|tag|x50-{v}-pub
    g0111|uuid|lumen-x50:{tag}:{bid}:{base_sha256}
    g0111|epoch|1230768000
    g0111|budget|2500000000
    g0082|like|g0111
    g0082|tag|z9x-{v}
    g0063|uuid|lumen-{TAGP}:{tag}:{bid}:{base_sha256}
    g0063|word.TAGP|rs20plus
    g0063|tag|{TAGP}-{v}
    g0063|epoch|{bidepoch}
    g0063|budget|2500000000
    g0114|like|g0063
    g0114|word.TAGP|rs30ultra-g0114
    g0114|tag|{TAGP}-{v}-pub
    g0114|budget|3072716800
    g0130|tag|hb-{v}-release
    g0130|uuid|lumen-hb:{tag}:{base_sha256}
    g0130|epoch|{bidepoch}
    g0058|recipe|neutral
    g0058|uuid|$OWN
    g0058|epoch|{bidepoch}
    g0058|word.hash_seed|$SEED
    g0058|word.reserve|67108864
""".trimIndent().replace('|', '\t')

private fun image(model: String, base: String = BASE, models: String = MODELS, container: String = "erofs", version: String = "0.0.0", build: String = BUILD, file: String = base) =
    LocalImage.of(models, ImagePair(model, "v1.0.0"), container, version, build, base, file)

/**
 * The UUID and the time that the recipe of a model gives an image. The vectors are not from this code: they were worked
 * out by hand for version 0.0.0 and this build id, and Python made the UUID of the text.
 */
internal fun imageFactsCase() {
    val arm64 = "c360fbb1cd39e05a546dc16d1d2543532f7ac029d03d4b5a8afe767c9f9208ee"
    val other = "b".repeat(64)
    for ((model, base, text, uuid) in listOf(
        listOf("g0111", arm64, "lumen-x50:x50-0.0.0-pub:202612170949:$arm64", "876c4881-2072-553a-bbb7-739d13486eba"),
        listOf("g0082", arm64, "lumen-x50:z9x-0.0.0:202612170949:$arm64", "927e7037-6035-59bb-bcd0-1b1440977546"),
        listOf("g0063", arm64, "lumen-rs20plus:rs20plus-0.0.0:202612170949:$arm64", "80ee589a-3c62-5b32-89d0-6ed391cd7e9e"),
        listOf("g0114", other, "lumen-rs30ultra-g0114:rs30ultra-g0114-0.0.0-pub:202612170949:$other", "fe18e223-c135-500f-ba2a-6086855878af"),
        // This one has no build id in its name.
        listOf("g0130", other, "lumen-hb:hb-0.0.0-release:$other", "0bef1f03-289f-52ed-9481-48e7d2617194"))) {
        val made = image(model, base)
        check(made.madeOf == text && made.identity.uuid == uuid) { "${made.madeOf} ${made.identity.uuid}, expected $text $uuid" }
        // It is called after the recorded image, whatever file is read for it.
        check(image(model, base, file = OTHER).run { identity == made.identity && madeOf == text && baseFile == OTHER && this.base == base })
        println("  UUID ${made.identity.uuid} ${made.madeOf}")
    }
    // Not ASCII: the bytes are UTF-8, as in Python.
    check(layerImageUuid("\u00fc") == "b704e3d7-b35f-5eed-b433-38a8f4dcac1c") { layerImageUuid("\u00fc") }

    // The time is fixed, or the one of calendar.timegm for the build id.
    check(image("g0111").run { identity.epochSeconds == 1230768000L && budget == 2_500_000_000L && !ext4 && identity.mkfsVersion == "1.9" && makers == (MAKER to CHECKER) })
    check(image("g0114").run { identity.epochSeconds == 1797500940L && budget == 3_072_716_800L })
    check(image("g0063", build = "202402292359").identity.epochSeconds == 1709251140L)
    check(image("g0111", version = "1.0.10-beta4").identity.run { buildId == "local-1.0.10-beta4-$BUILD" && target.versionId == "local" && target.revisionId == "unsigned" })
    for (build in listOf("202613170949", "202602290949", "202612172460", "lumen")) refused("BLOCKED: the build id $build is no time") { image("g0063", build = build) }

    // With ext4 the table has the UUIDs themselves.
    image("g0058", container = "ext4").run { check(ext4 && identity.uuid == OWN && hashSeed == SEED && reserve == 67108864L && madeOf == null && budget == null && identity.mkfsVersion == "1.47.2") }
    fun changed(from: String, to: String) = MODELS.replace(from, to).also { check(it != MODELS) }
    refused("BLOCKED: g0058 has an image with erofs, and its uuid in layer/models.tsv is that of an ext4 image") { image("g0058") }
    refused("BLOCKED: g0111 has an image with ext4, and its uuid in layer/models.tsv is a text") { image("g0111", container = "ext4") }
    refused("BLOCKED: layer/models.tsv has no reserve for g0058") { image("g0058", container = "ext4", models = changed("g0058\tword.reserve\t67108864", "")) }
    refused("BLOCKED: layer/models.tsv has no hash_seed for g0058") { image("g0058", container = "ext4", models = changed("g0058\tword.hash_seed\t$SEED\n", "")) }
    refused("BLOCKED: nobody says how many bytes the reserve {free} is") { image("g0058", container = "ext4", models = changed("67108864", "{free}")) }
    for ((from, to, reason) in listOf(Triple("67108864", "33554433", "Invalid reserve of 33554433 bytes"), Triple(SEED, OWN, "One UUID for the image and for its hashes"), Triple(SEED, "random", "Expected canonical lowercase UUID")))
        refused("BLOCKED: the order of the ext4 image: $reason") { image("g0058", container = "ext4", models = changed(from, to)) }

    refused("BLOCKED: layer/models.tsv has no model") { image("model") }
    refused("BLOCKED: layer/models.tsv has no g0111") { image("g0111", models = "") }
    refused("BLOCKED: layer/models.tsv has no epoch for g0111") { image("g0111", models = changed("g0111\tepoch\t1230768000\n", "")) }
    refused("BLOCKED: layer/models.tsv has no uuid for g0111") { image("g0111", models = changed("g0111\tuuid\tlumen-x50:{tag}:{bid}:{base_sha256}\n", "")) }
    refused("BLOCKED: nobody says what the time {day} is") { image("g0063", models = changed("{bidepoch}", "{day}")) }
    refused("BLOCKED: models.tsv VALUE g0111 budget") { image("g0111", models = changed("budget\t2500000000", "budget\t{size}")) }
    for ((name, reason) in listOf("lumen-{WORD}" to "BLOCKED: nobody says what {WORD} is in the UUID", "neutral {env:TAG|none}" to "BLOCKED: neutral {env:TAG|none} cannot be the name of an image", "a b" to "BLOCKED: a b cannot be the name of an image"))
        refused(reason) { image("g0111", models = changed("lumen-x50:{tag}:{bid}:{base_sha256}", name)) }
    check(LocalImage.baseOf(MODELS, "g0082") == "arm64")
    refused("BLOCKED: layer/models.tsv has no base for g0130") { LocalImage.baseOf(MODELS, "g0130") }

    // The room for an image: what a small project says it has, or else the disk itself.
    val here = File(".").absoluteFile
    check(imageNoRoom(here, IMAGE_DISK_MIB) == null && imageNoRoom(here, 13277) == "It has 13277 MiB of free disk, and one image needs 14336")
    check(imageNoRoom(here).let { it == null || it.endsWith(" MiB of free disk, and one image needs 14336") })
}

private val REGISTRY = """
    [excluded]
    members = 'g0092'

    [layer_big]
    fs = 'erofs'
    family = 'horse'
    line = 'big'
    buildApps = 'LumenHome LumenProjector LumenTvInput LumenPowerOverlay LumenFrameworkOverlay LumenInfo'
    testApps = 'LumenInfo'
    overlays = 'POWER_A'

    [layer_bigger]
    parent = 'layer_big'
    line = 'bigger'
    overlays = 'POWER_B FW'

    [model_g0001]
    parent = 'layer_big'
    brand = 'xgimi'
    recipe = 'x50'
    stock = 'v1.2.99 v1.3.38 v1.3.5'

    [model_g0002]
    parent = 'layer_bigger'
    brand = 'xgimi'
    recipe = 'z9x'
    stock = 'v1.0.0'

    [model_kd11cn]
    fs = 'ext4'
    brand = 'jmgo'
    recipe = 'x50'
    stock = '1.1.52.6 1.1.9.7'
    buildApps = 'LumenTvInput'

    [model_g0153]
    parent = 'layer_big'
    brand = 'dangbei'
    recipe = 'rs30'
    stock = 'v6.9.26'
    boundary = 'HOLD'
""".trimIndent()

/** Which images the words of a person mean. */
internal fun imageSelectionCase() {
    val all = ImageSelection(REGISTRY)
    fun many(names: String? = null, family: String? = null, brand: String? = null, every: Boolean = false, stocks: Boolean = false) = all.many(names, family, brand, every, stocks).joinToString(" ")
    fun same(found: String, wanted: String) = check(found == wanted) { "$found, expected $wanted" }
    // The newest stock counts by its numbers and not by its letters.
    same("${all.one("g0001")} ${all.one("G0001", "v1.2.99")} ${all.one("kd11cn")}", "g0001-v1.3.38 g0001-v1.2.99 kd11cn-1.1.52.6")
    same(many("g0002, g0001,g0002"), "g0002-v1.0.0 g0001-v1.3.38")
    same(many(every = true), "g0001-v1.3.38 g0002-v1.0.0 kd11cn-1.1.52.6")
    same(many(every = true, stocks = true), "g0001-v1.2.99 g0001-v1.3.38 g0001-v1.3.5 g0002-v1.0.0 kd11cn-1.1.52.6 kd11cn-1.1.9.7")
    check(all.every().joinToString(" ") == many(every = true, stocks = true))
    // A family is a recipe, a line or a family of the registry, and all words have to fit.
    same("${many(family = "x50")} | ${many(family = "bigger")} | ${many(family = "horse")}", "g0001-v1.3.38 kd11cn-1.1.52.6 | g0002-v1.0.0 | g0001-v1.3.38 g0002-v1.0.0")
    same(many(family = "x50", brand = "jmgo"), "kd11cn-1.1.52.6")
    same(all.container("g0002") + all.container("kd11cn"), "erofsext4")
    refused("BLOCKED: say which images") { many() }
    refused("BLOCKED: the registry has no model g0092. It has g0001, g0002, g0153, kd11cn") { all.one("g0092") }
    refused("BLOCKED: g0001 has no stock v9.9.9, only v1.2.99, v1.3.5, v1.3.38") { all.one("g0001", "v9.9.9") }
    for (held in listOf({ all.one("g0153") }, { many("g0001,g0153") }, { many("g0153", stocks = true) })) refused("BLOCKED: g0153 is on hold, no image is made of it") { held() }
    refused("BLOCKED: the registry has no family rs99, only big, bigger, horse, rs30, x50, z9x") { many(family = "rs99") }
    refused("BLOCKED: the registry has no brand sony") { many(brand = "sony") }
    refused("BLOCKED: no model of the registry fits all of these words") { many(family = "z9x", brand = "jmgo") }
    refused("BLOCKED: no model of the registry fits all of these words") { many(family = "rs30") } // its only model is on hold
    refused("BLOCKED: registry.toml has no layer_gone") { ImageSelection(REGISTRY.replaceFirst("parent = 'layer_big'", "parent = 'layer_gone'")) }
    refused("BLOCKED: registry.toml: layer_big is its own parent") { ImageSelection(REGISTRY.replaceFirst("fs = 'erofs'", "parent = 'layer_big'")) }
}

internal fun imageAnswersCase(scratch: Path) {
    // Text in the place of an image. Only its length and digest matter here.
    val text = "NEUTRAL TEXT, NOT AN IMAGE\n".toByteArray()
    val file = Files.write(scratch.resolve("image.erofs"), text)
    val sum = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text))
    val order = LocalImage.of(MODELS, PAIR, "erofs", "0.0.0", BUILD, BASE, OTHER)
    val uuid = order.identity.uuid
    fun published(sha: String = sum, size: Long = text.size.toLong(), budget: Long = 2_500_000_000L, files: Int = 20, compressed: Int? = 7, moved: Int? = 3, cleared: List<Int>? = listOf(4, 2), others: List<String> = emptyList()) =
        PaxErofsPublished(file.toFile(), sha, size, budget, ARCHIVE, 45, files, compressed, moved, cleared, others)
    val nodes = "PACKREAD EXACT pair=$PAIR partition=system image=$sum read=$sum nodes=45 inodes=NOT_TESTED -\n"
    val header = "image\t$sum\nuuid\t$uuid\nepoch\t1230768000\nfiles\t20\ncompressed\t7\ncapabilities\t2\n"
    val report = order.report(published(), nodes, header)
    check(report == "IMAGE MATCH pair=$PAIR image=$sum uuid=$uuid epoch=1230768000 files=20 compressed=7 capabilities=2 $NOTE\n$nodes") { report }

    fun header(text: String, change: (String) -> String) = refused(text) { change(header).let { check(it != header); order.report(published(), nodes, it) } }
    val twisted = OWN
    header("BLOCKED: header of the image") { it.replace("uuid\t$uuid\n", "") }
    header("BLOCKED: header of the image") { it + "note\tneutral\n" }
    // The first value would be hidden by the second one.
    header("BLOCKED: header of the image") { "uuid\t$twisted\n$it" }
    header("BLOCKED: header of the image") { "" }
    header("BLOCKED: the header was read from another image") { it.replace(sum, OTHER) }
    header("EROFS readback does not match the declaration of $PAIR: UUID expected $uuid, found") { it.replace(uuid, twisted) }
    header("EROFS readback does not match the declaration of $PAIR: EPOCH_SECONDS expected 1230768000, found") { it.replace("1230768000", "1230768001") }
    header("EROFS readback does not match the declaration of $PAIR: EPOCH_SECONDS expected 1230768000, not read") { it.replace("1230768000", "none") }
    header("BLOCKED: two readings count 20 files and 0 compressed, then 20 and 7") { it.replace("compressed\t7", "compressed\t0") }
    header("BLOCKED: two readings count 21 files") { it.replace("files\t20", "files\t21") }
    for (other in listOf(nodes.replace("EXACT", "DIFFERENT"), nodes.replace(" -\n", " UID:1\n"), nodes.replace("nodes=45", "nodes=44"), nodes.replace("$PAIR", "g0082-v6.15.58"), nodes.replace(sum, OTHER), nodes + nodes, ""))
        refused("BLOCKED: no exact comparison of this image") { order.report(published(), other, header) }

    val counts = listOf("added", "removed", "edited").let { all -> all.map { "$it-files" } + all.map { "$it-directories" } + "unchanged-rows" }.mapIndexed { i, name -> "layer-$name\t${i + 1}" }
    val layer = listOf("layer\tneutral\t$OTHER", "layer-version\t0.0.0\t$BUILD") + counts + "layer-changes\t$OTHER" + listOf("key", "stock-data", "input-missing", "in-part", "open").mapIndexed { i, state -> "layer-$state-rows\t${i + 7}" }
    val packages = listOf("package\tLumenHome\tHome\t$OTHER\t110", "package\tLumenStore\tStore\t$ARCHIVE\t2")
    fun rows(all: List<String>) = all.joinToString("") { "$it\n" }
    val stage = rows(listOf("packstage\t1", "pair\tg0111\tv1.3.38", "image\t$OTHER", "source\tneutral", "origin\tBUILD_STAGE", "commit\tnone", "review\tother\t2\tdelta", "authorization\tNOT_GRANTED", "nodes\t45", "build-list\t$LIST") + layer + packages +
        listOf("unsigned\tThe packages.", "unsigned\tThe modules.", "record\ta\tb", "record\tc\td"))
    fun digest(text: String) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))
    fun answer(stage: String, report: String, published: PaxErofsPublished = published(), staged: String? = digest(stage), order: LocalImage = LocalImage.of(MODELS, PAIR, "erofs", "0.0.0", BUILD, BASE, OTHER)) = order.summary(published, staged, stage.toByteArray(), report)
    val summary = answer(stage, report)
    val wanted = """
        image-summary|1
        note|$NOTE
        pair|$PAIR
        base|$BASE
        base-file|$OTHER
        stage|${digest(stage)}
        origin|BUILD_STAGE|$LIST
        commit|none
        review|other|2|delta
        PACKAGES
        archive|$ARCHIVE
        container|erofs
        image|$sum|${text.size}
        budget|2500000000
        nodes|45
        files|20
        compressed|7
        capabilities|2
        links-in-own-block|3
        cleared-paddings|4|2
        LAYER
        mkfs.erofs|1.9|$MAKER
        fsck.erofs|1.9|$CHECKER
        epoch|1230768000
        uuid|$uuid
        uuid-source|lumen-x50:x50-0.0.0-pub:$BUILD:$BASE
        unsigned|The packages.
        unsigned|The modules.
        build|local-0.0.0-$BUILD
        authorization|NOT_GRANTED

    """.trimIndent().replace('|', '\t').replace("PACKAGES\n", rows(packages)).replace("LAYER\n", rows(layer))
    check(summary == wanted) { summary }

    fun stage(text: String, change: (String) -> String) = refused(text) { change(stage).let { check(it != stage); answer(it, report) } }
    stage("BLOCKED: stage.tsv is about another delivery") { it.replace("v1.3.38", "v1.2.64") }
    stage("BLOCKED: stage.tsv is about another delivery") { it.replace("nodes\t45", "nodes\t46") }
    stage("BLOCKED: stage.tsv names an authorization") { it.replace("NOT_GRANTED", "GRANTED") }
    stage("BLOCKED: stage.tsv has no single row image") { it + "image\t$OTHER\n" }
    // The UUID was worked out before the first task ran. The delivery says from which base, version and build id it has to follow.
    stage("BLOCKED: stage.tsv is about another base than the one that the image was ordered for") { it.replace("image\t$OTHER", "image\t$BASE") }
    for ((from, to) in listOf("layer-version\t0.0.0" to "layer-version\t0.0.0-other", BUILD to "202612170950")) stage("BLOCKED: the delivery has another version or build id than the image was ordered with") { it.replace(from, to) }
    // Without the list of the build the word alone would go into the summary, and with the other word there is no build stage at all.
    stage("BLOCKED: stage.tsv names no list of the build behind its origin") { it.replace("BUILD_STAGE", "READ_FROM_IMAGE") }
    for (other in listOf("-", "e", LIST.uppercase(), "$LIST\tneutral")) stage("BLOCKED: stage.tsv names no list of the build behind its origin") { it.replace(LIST, other) }
    stage("BLOCKED: stage.tsv has no single row build-list") { it.replace("build-list\t$LIST\n", "") }
    stage("BLOCKED: stage.tsv has no single row origin") { it.replace("origin\tBUILD_STAGE\n", "") }
    // A restored origin is another word with another list, and the image, the summary and the stage all say so.
    val marked = order.report(published(), nodes, header + "origin\tRESTORED_STAGE\n")
    check(marked == report.replace(" capabilities=2 ", " capabilities=2 origin=RESTORED_STAGE ") && marked != report) { marked }
    for (word in listOf("BUILD_STAGE", "READ_FROM_IMAGE", "")) header("BLOCKED: the header names the origin $word") { it + "origin\t$word\n" }
    val proofs = rows(listOf("restored-by-decision\tNEUTRAL-1", "restored-names-of-the-run\t7", "restored-ground\trun\t6", "restored-ground\tmade-again\t1", "restored-without\tinstalled-files.json\tneutral"))
    val again = stage.replace("origin\tBUILD_STAGE\n", "origin\tRESTORED_STAGE\n").replace("build-list\t", "restored-list\t") + proofs
    check(answer(again, marked) == summary.replace(digest(stage), digest(again)).replace("origin\tBUILD_STAGE\t$LIST\n", "origin\tRESTORED_STAGE\t$LIST\n$proofs")) { answer(again, marked) }
    fun restored(text: String, report: String = marked, change: (String) -> String) = refused(text) { answer(change(again), report) }
    restored("BLOCKED: the image and stage.tsv name another origin of the base", report) { it }
    refused("BLOCKED: the image and stage.tsv name another origin of the base") { answer(stage, marked) }
    restored("BLOCKED: stage.tsv has no single row restored-list") { it.replace("restored-list\t", "build-list\t") }
    restored("BLOCKED: stage.tsv says only a part about its restored origin") { it + "build-list\t$LIST\n" }
    for (row in proofs.lines().filter { it.isNotEmpty() && "ground" !in it }) restored("BLOCKED: stage.tsv says only a part about its restored origin") { it.replace("$row\n", "") }
    restored("BLOCKED: stage.tsv says only a part about its restored origin") { it + "restored-note\tneutral\n" }
    restored("BLOCKED: stage.tsv names no list of the build behind its origin") { it.replace(LIST, "-") }
    restored("BLOCKED: stage.tsv has no single row build-list") { it.replace("RESTORED_STAGE", "BUILD_STAGE") }
    restored("BLOCKED: stage.tsv calls a restored origin a build stage", report) { it.replace("RESTORED_STAGE", "BUILD_STAGE").replace("restored-list\t", "build-list\t") }
    // An own base is a third word, with the list of its build. The image and the stage have to agree on it like on the other two.
    val ownMark = order.report(published(), nodes, header + "origin\tSELF_BUILD\n")
    val own = stage.replace("origin\tBUILD_STAGE\n", "origin\tSELF_BUILD\n")
    check(answer(own, ownMark) == summary.replace(digest(stage), digest(own)).replace("origin\tBUILD_STAGE\t", "origin\tSELF_BUILD\t")) { answer(own, ownMark) }
    for ((text, seen) in listOf(own to report, own to marked, stage to ownMark, again to ownMark)) refused("BLOCKED: the image and stage.tsv name another origin of the base") { answer(text, seen) }
    // Written once more after the stage, with rows that no other check looks at, or no stage at all in this build.
    for (staged in listOf(digest(stage.replace("source\tneutral", "source\tother")), null)) refused("BLOCKED: stage.tsv is not the one that the stage of this build wrote") { answer(stage, report, staged = staged) }
    // One word of the stage that no other row repeats still changes the summary.
    val another = stage.replace("source\tneutral", "source\tother")
    check(another != stage && answer(another, report) == summary.replace(digest(stage), digest(another)))
    // The rows about the system layer go on unchanged, all of them.
    for (wrong in layer.indices.map { layer - layer[it] } + listOf(layer.reversed(), layer + "layer\tnone", listOf("layer\tnone"), listOf(layer[0].substringBeforeLast('\t')) + layer.drop(1)))
        refused("BLOCKED: stage.tsv says only a part about its layer") { answer(stage.replace(rows(layer), rows(wrong)), report) }
    // The version of a release has its decision beside it, in the stage and in the summary. No other version has one.
    val released = stage.replace("layer-version\t0.0.0", "layer-version\t1.0.10-beta4")
    val source = "layer-version\t1.0.10-beta4\t$BUILD\n".let { it to it + "layer-source-commit\t${"0123456789".repeat(4)}\n" }
    // It is only finished with its signed files, and then the receipt stands where the missing signatures stood.
    val receipt = rows(listOf("signed\t$LIST\t$OTHER", "signed-by\tplatform\t$ARCHIVE", "signed-file\tsystem/a.apk\t$OTHER\t$LIST", "signed-file\tsystem/b.apk\t$LIST\t$OTHER"))
    fun signed(text: String) = text.replace("unsigned\tThe packages.\nunsigned\tThe modules.\n", receipt).also { check(it != text) }
    val candidate = released.replace(source.first, source.second) + "release-candidate\tNEUTRAL-1\n"
    val allowed = signed(candidate)
    fun beta(signed: Boolean) = LocalImage.of(MODELS, PAIR, "erofs", "1.0.10-beta4", BUILD, BASE, OTHER, signed)
    val beta = beta(true)
    val seen = beta.report(published(), nodes, header.replace(uuid, beta.identity.uuid))
    answer(allowed, seen, order = beta).let { said -> check("release-candidate\tNEUTRAL-1\nauthorization\tNOT_GRANTED\n" in said && source.second in said && "${receipt}build\tlocal-1.0.10-beta4-$BUILD\n" in said && "unsigned" !in said && "note\t$SIGNED\n" in said && seen.lines().first().endsWith(SIGNED)) { said } }
    beta(false).let { order -> refused("BLOCKED: an image with the version 1.0.10-beta4 is only finished with its signed files") { answer(candidate, order.report(published(), nodes, header.replace(uuid, order.identity.uuid)), order = order) } }
    refused("BLOCKED: stage.tsv is about an unsigned delivery, and the image was ordered with signed files") { answer(candidate, seen, order = beta) }
    refused("BLOCKED: stage.tsv is about signed files, and the image was ordered without any") { answer(signed(stage), report) }
    for (row in receipt.lines().filter { it.isNotEmpty() && "a.apk" !in it && "b.apk" !in it }) refused("BLOCKED: stage.tsv is about an unsigned delivery") { answer(allowed.replace("$row\n", ""), seen, order = beta) }
    // A checking image can be signed too, for the first trial on a projector.
    LocalImage.of(MODELS, PAIR, "erofs", "0.0.0", BUILD, BASE, OTHER, signed = true).let { order -> check(receipt in answer(signed(stage), order.report(published(), nodes, header), order = order)) }
    refused("BLOCKED: stage.tsv names no source commit for a release") { answer(released + "release-candidate\tNEUTRAL-1\n", seen, order = beta) }
    refused("BLOCKED: stage.tsv names no decision for the version 1.0.10-beta4") { answer(released, seen, order = beta) }
    refused("BLOCKED: stage.tsv names a decision for the version 0.0.0") { answer(stage + "release-candidate\tNEUTRAL-1\n", report) }
    refused("BLOCKED: stage.tsv names a source commit for a checking build") { answer(allowed.replace("1.0.10-beta4", "0.0.0").replace("release-candidate\tNEUTRAL-1\n", ""), report) }
    // A program of another version than the pinned one is named, and no release is made with one.
    val others = listOf("mkfs.erofs is another one", "liblz4.so.1 is another one")
    check(answer(stage, report, published(others = others)) == summary.replace("epoch\t1230768000", "other-program\t${others[0]}\nother-program\t${others[1]}\nepoch\t1230768000"))
    refused("BLOCKED: a release is made with the pinned programs alone: ${others[0]}") { answer(allowed, seen, published(others = others.take(1)), order = beta) }
    // A row that no writer has, and a second one where one may stand, are no longer passed over.
    for (row in listOf("neutral-row", "source")) refused("BLOCKED: stage.tsv has the row $row, which nobody knows or which may stand only once") { answer("$stage$row\tneutral\n", report) }
    for (other in listOf(report.replace(sum, OTHER), nodes, "")) refused("BLOCKED: the image was not compared in this build") { answer(stage, other) }
    refused("BLOCKED: nobody looked for links that the kernel refuses") { answer(stage, report, published(moved = null)) }
    refused("BLOCKED: nobody looked for bytes that the packer leaves between two inodes") { answer(stage, report, published(cleared = null)) }
    refused("BLOCKED: the image was packed for a budget of 1000 bytes, not 2500000000") { answer(stage, report, published(budget = 1000)) }
    refused("BLOCKED: the image is no longer the one that was compared") { answer(stage, report, published(size = text.size + 1L)) }
    Files.write(file, text.clone().also { it[0] = 'n'.code.toByte() })
    refused("BLOCKED: the image is no longer the one that was compared") { answer(stage, report) }
}
