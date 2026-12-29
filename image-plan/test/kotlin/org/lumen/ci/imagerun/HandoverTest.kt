// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.Test
import org.lumen.imageplan.digest
import org.lumen.imageplan.imageanswers.ImageFiles

private val MADE = MadeOn("r_1", 1, 90, "store")

/** A plan of two models with their common part and results, as the jobs leave them. */
private class Handed(ground: Ground, name: String, models: Map<String, String> = mapOf("g0111" to "arm64", "g0155" to "arm32")) {
    val given = ground.inputs("$name-inputs", models)
    val root = ground.place(name)
    val planned: Planned
    val commons = root.resolve("common")
    val results = root.resolve("results")
    init {
        val plan = planImages(ground.rules, ground.read(ground.form(models.keys.singleOrNull() ?: "all")), given, ground.run)
        val file = plan.table.write(root.resolve("plan.tsv"))
        planned = Planned(ImagePlan.read(file, look(file).sha256), look(file).sha256)
        same(planned.plan.table.text, plan.table.text)
        for (abi in plan.abis) makeCommon(planned, abi, given, given.packages, commons.resolve("common-$abi.tsv"))
        for (image in plan.images) {
            compare(image, given)
            takeResult(planned, image, true, common(image), left(image, "neutral ${image.model}"), MADE, results.resolve("image-${image.model}"))
        }
    }
    fun left(image: PlannedImage): Path = root.resolve("images/${image.model}")
    /** What the stand-in leaves for [image], with this [text] in the place of the image. */
    private fun left(image: PlannedImage, text: String): Path = left(image).also { place ->
        val bytes = Files.writeString(Files.createDirectories(place).resolve(ImageFiles.IMAGE), text)
        Files.writeString(place.resolve("differences.tsv"), "neutral\n")
        Files.writeString(place.resolve("summary.tsv"), standInAnswer(image, look(bytes), REVISION))
    }
    fun compare(image: PlannedImage, own: NeutralInputs) = requireNeutral(planned, image, own, common(image))
    fun common(image: PlannedImage): Path = commons.resolve("common-${image.abi}.tsv")
    fun reasons() = checkResults(planned, commons, results).outcomes.filterValues { it.status != Status.PASS }.mapValues { "${it.value.status} ${it.value.reason}" }
    fun facts(old: String, new: String): Path = given.root.resolve("models.tsv").let { file -> Files.writeString(file, Files.readString(file).also { check(old in it) }.replace(old, new)) }
    fun change(name: String, old: String, new: String) { val file = root.resolve(name); val text = Files.readString(file); check(old in text); Files.writeString(file, text.replace(old, new)) }
}

private fun oneAnswer(place: Path) {
    LocalRunner.neutralSigner(place)
    val answer = Files.readAllLines(place.resolve("asked/answer.tsv")).map { it.split('\t') }
    same(answer.last(), listOf("END", "21"))
    for ((_, name, sha256) in answer.filter { it[0] == "file" }) check(look(place.resolve("asked/answer").resolve(name)).sha256 == sha256) { "$place: $name is not the file of the answer" }
}

/** What one job hands to the next: the common part, the results, the answers about an image. */
internal class HandoverTest : Ground() {
    @Test fun handover() {
        val good = Handed(this, "handed-good")
        val checked = checkResults(good.planned, good.commons, good.results)
        same(checked.whole to checked.images.size, true to 2)
        checked.table.write(good.root.resolve("accepted.tsv"))
        same(readAccepted(good.planned, good.root.resolve("accepted.tsv")).keys, setOf("g0111", "g0155"))
        check("may be a beta" in report(good.planned.plan, null))
        check("| g0111 | built | r_1 | 1.5 | ${checked.images.first { it[0] == "g0111" }[1]} | store |\n" in report(good.planned.plan, checked)) { report(good.planned.plan, checked) }

        // One spoiled thing, and exactly the images that it concerns are named. The other one stays good.
        fun spoiled(name: String, model: String?, reason: String, damage: Handed.() -> Unit) {
            val seen = Handed(this, "handed-$name").run { damage(); reasons() }
            check(seen.keys == if (model == null) setOf("g0111", "g0155") else setOf(model)) { "$name: $seen" }
            check(seen.values.all { reason in it }) { "$name: $seen" }
        }
        val one = "results/image-g0111"
        spoiled("missing", "g0111", "no result from the image job") { LocalRunner.wipe(root.resolve(one)) }
        spoiled("digest", "g0111", "wrong digest") { change("$one/differences.tsv", "neutral", "changed") }
        spoiled("record", "g0111", "names another image") { change("$one/result.tsv", look(root.resolve("images/g0111/${ImageFiles.IMAGE}")).sha256, sha(1)) }
        spoiled("cut", "g0111", "not a whole imageresult-v3") { change("$one/result.tsv", "END\t", "EN") }
        spoiled("run", "g0111", "from another run or another plan") { change("$one/result.tsv", "run\t9001", "run\t9002") }
        spoiled("plan", "g0111", "from another run or another plan") { change("$one/result.tsv", planned.sha256, sha(2)) }
        spoiled("swapped", "g0111", "about another model") { change("$one/result.tsv", "model\tg0111", "model\tg0155") }
        spoiled("extra-file", "g0111", "wrong file") { Files.writeString(root.resolve("$one/more.txt"), "x") }
        spoiled("common", "g0111", "no common part") { change("common/common-arm64.tsv", "END\t", "EN") }
        val stranger = Handed(this, "handed-stranger")
        LocalRunner.copy(stranger.root.resolve(one), stranger.results.resolve("image-g0082"))
        refused("a result that the plan does not have") { stranger.reasons() }
        // Each job leaves the results of its images in one artifact, and GitHub unpacks several of them into folders of their own. A result that is there twice is none.
        Handed(this, "handed-jobs").run {
            for ((i, name) in listOf("image-g0111", "image-g0155").withIndex()) Files.move(results.resolve(name), Files.createDirectories(results.resolve("image-${i + 1}")).resolve(name))
            same(reasons(), emptyMap<String, String>())
            LocalRunner.copy(results.resolve("image-1/image-g0111"), results.resolve("image-2/image-g0111"))
            refused("two results of one image") { reasons() }
        }
        // The second attempt of a job takes over what the first one has made, but only for this plan and this common part, and only if the store has the image still.
        Handed(this, "handed-earlier").run {
            val image = planned.plan.images.first()
            val store = ImageStore(root.resolve("store").also(Files::createDirectory), 1)
            fun earlier(store: ImageStore?) = earlierResult(planned, image, common(image), results, store)
            same(earlier(null) to earlier(store), null to null)
            val file = left(image).resolve(ImageFiles.IMAGE)
            store.put(file, look(file), Kind.CHECK, image.model)
            same(earlier(store), results.resolve("image-${image.model}"))
            change("common/common-${image.abi}.tsv", "\nEND\t", "\nmore\tneutral\nEND\t")
            same(earlier(store), null)
        }
        // One that waits for its signature is told from one that failed, and a result that came later counts.
        Handed(this, "handed-waits").run {
            val waits = Files.createDirectories(root.resolve("waits"))
            fun seen() = checkResults(planned, commons, results, waits)
            val question = digest("neutral").let { "files-g0111-${it.take(16)}" to it }
            Files.writeString(waits.resolve("g0111"), "${question.first}\t${question.second}\n")
            // Its question stays among those of this start, so the table of all of them stays the same one.
            seen().let { all -> same(Triple(all.whole, all.waits, all.asked), Triple(true, emptySet<String>(), mapOf(question))) }
            LocalRunner.wipe(root.resolve(one))
            seen().let { left ->
                check(!left.whole && left.outcomes.getValue("g0111").run { status == Status.BLOCKED && reason == WAITS } && left.waits == setOf("g0111"))
                check("1 of them wait for their signature: g0111. Start `signer.jar`" in report(planned.plan, left)) { report(planned.plan, left) }
            }
        }
        refused("the plan is not the one of the plan job") { ImagePlan.read(good.root.resolve("plan.tsv"), sha(1)) }
        refused("the plan is not the one of the plan job") { ImagePlan.read(good.root.resolve("plan.tsv"), null) }

        // A runner whose copy differs from the common part makes no image.
        fun differs(name: String, reason: String, damage: Handed.() -> Unit) = Handed(this, "handed-$name").run {
            val image = planned.plan.images.first()
            damage()
            refused(reason) { compare(image, NeutralInputs(given.root, emptyMap())) }
        }
        differs("base", "base arm64 of this runner has another SHA-256") { Files.writeString(given.base("arm64"), "neutral base arm65\n") }
        differs("layer", "layer input") { filesOf(given.layer).values.forEach { Files.writeString(it, "other") } }
        differs("package", "packages differ from the common part: neutral/Neutral.apk") { given.packages.resolve("neutral/Neutral.apk").let { apk -> Files.copy(LocalRunner.neutralPackage(root.resolve("other.apk"), "other"), apk, java.nio.file.StandardCopyOption.REPLACE_EXISTING) } }
        differs("package-more", "packages differ from the common part: more.apk") { LocalRunner.neutralPackage(given.packages.resolve("more.apk"), "more") }
        differs("package-less", "packages differ from the common part: neutral/Neutral.apk") { Files.move(given.packages.resolve("neutral/Neutral.apk"), given.packages.resolve("other.apk")) }
        differs("build-list", "build-list arm64 of this runner has another SHA-256") { Files.writeString(given.buildList("arm64"), "[ ]\n") }
        // One plan, one image: what the runner of the plan had is what every other one has to have.
        fun drifts(fact: String, damage: Handed.() -> Unit) = differs("drift-${fact.replace(' ', '-')}", "this runner has another $fact for g0111 than the plan", damage)
        drifts("epoch") { facts("1230768000", "1230768001") }
        drifts("uuid") { facts("-000000000001", "-000000000002") }
        drifts("build") { facts("\tneutral\t", "\tolder\t") }
        drifts("version") { facts("\t1.0.10-beta1\n", "\t1.0.10-beta2\n") }
        drifts("base") { facts(look(given.base("arm64")).sha256, sha(3)) }
        drifts("epoch and another uuid") { facts("1230768000", "1230768001"); facts("-000000000001", "-000000000002") }

        // And what the answer says about its image is compared where it is made and again where all of them are checked.
        val facts = listOf(Triple("epoch\t", "epoch", "epoch\t-"), Triple("base\t", "base", "base\t${sha(3)}"), Triple("epoch\t", "epoch", "epoch\t1"), Triple("uuid\t", "uuid", "uuid\t0"), Triple("build\t", "build", "build\tolder"),
            Triple("layer\t", "layer and another version", "layer\tnone"), Triple("layer-version\t", "version", "layer-version\t0.0.0\t202601010000"), Triple("layer\t", "layer", null))
        fun answer(row: String, reason: String, now: String?) = Handed(this, "handed-answer-${reason.hashCode()}-${now.hashCode()}").run {
            fun edit(file: Path) = Files.writeString(file, Files.readAllLines(file).also { all -> check(all.count { it.startsWith(row) } == 1) }.mapNotNull { if (it.startsWith(row)) now else it }.joinToString("") { "$it\n" })
            val image = planned.plan.images.first()
            edit(left(image).resolve("summary.tsv"))
            refused(reason) { takeResult(planned, image, true, common(image), left(image), MADE, root.resolve("again")) }
            val old = look(root.resolve("$one/summary.tsv")).sha256
            edit(root.resolve("$one/summary.tsv"))
            change("$one/result.tsv", old, look(root.resolve("$one/summary.tsv")).sha256)
            same(reasons().mapValues { reason in it.value }, mapOf(image.model to true))
        }
        for ((row, name, now) in facts) answer(row, "the answer names another $name for g0111 than the plan", now)
        answer("model\t", "the answer is about another image", "model\tg0155")
        answer("authorization\t", "the answer speaks of an authorization", "authorization\tGRANTED")
        answer("signed\t", "the answer is about an image without signed files that has the version of a release", null)
        for (now in listOf("layer-source-commit\t${REVISION.reversed()}", null)) answer("layer-source-commit\t", "the answer names another source commit than the one of these sources, or none for a release", now)
        answer("base\t", "the answer has a row twice", "note\tx")
        answer("container\t", "the answer is about an image with another file system", "container\text4")
        refused("a stand-in is no image") {
            Handed(this, "handed-stand-in").run {
                val image = planned.plan.images.first()
                takeResult(planned, image, false, common(image), left(image), MADE, root.resolve("again"))
            }
        }
        // A real image is made by the task image of the checkout, with properties that its script knows, and lies where that script leaves it.
        val planOf = { kind: String -> allowing("g0111", "1.0.10-beta1 neutral").let { by -> planImages(Rules(by, mapOf("g0111" to Recipe("arm64")), starts), read(form("g0111", kind)), checkout(by), run) } }
        val calls = listOf("check", "trial", "beta").map { kind ->
            val root = place("handed-checkout-$kind")
            val file = planOf(kind).table.write(root.resolve("plan.tsv"))
            val planned = Planned(ImagePlan.read(file, look(file).sha256), look(file).sha256)
            val packages = LocalRunner.neutralPackage(root.resolve("packages/neutral/Neutral.apk"), "neutral").parent.parent
            makeCommon(planned, "arm64", null, packages, root.resolve("common.tsv"))
            readCommon(planned, "arm64", root.resolve("common.tsv"))
            checkoutImages(planned.plan.images, 3, Path.of("/tmpfs/of-this-job")) to orderCall(planned.plan.images, neutral = false)
        }
        // A check has no order. That of a trial or a beta is asked with the same words as its image, or the signed files would answer another order.
        val words = listOf("-Pmodels=g0111")
        val images = listOf(IMAGES_CALL, RESULTS_CALL, "--continue")
        val place = listOf("-PimagesTogether=3", "-PimagesIn=/tmpfs/of-this-job")
        same(calls, listOf(images + words + place to null) + listOf("1.0.10-beta1-trial1", "1.0.10-beta1").map { version -> (words + "-PimageVersion=$version").let { images + it + place to listOf(ORDER_CALL) + it } })
        val script = Files.readString(module.resolve("gradle/images.gradle.kts"))
        for (name in (calls.last().first.filter { it.startsWith("-P") } + "-PsignedFiles=x").map { it.substringBefore('=').removePrefix("-P") }) check("\"$name\"" in script) { "image does not know $name" }
        check("dir(\"${IMAGES.removePrefix("build/")}\")" in script) { "image leaves nothing in $IMAGES" }
        // The Play 6 has ext4, and its answer has to say so.
        Handed(this, "handed-ext4", mapOf("g0058" to "arm32-legacy")).run {
            val image = planned.plan.images.single()
            same(image.container to reasons(), "ext4" to emptyMap<String, String>())
            left(image).resolve("summary.tsv").let { file -> Files.writeString(file, Files.readString(file).replace("container\text4", "container\terofs")) }
            refused("the answer is about an image with another file system") { takeResult(planned, image, true, common(image), left(image), MADE, root.resolve("again")) }
        }
        // Without a time or a UUID of its own an image takes the ones of its recipe, and the answer has to say so.
        val named = Handed(this, "handed-uuid").run {
            given.root.resolve("models.tsv").let { file -> Files.writeString(file, Files.readString(file).replace("00000000-0000-0000-0000-000000000001", "-").replace("1230768000", "-")) }
            val own = NeutralInputs(given.root, emptyMap())
            val image = planned.plan.images.first().let { it.copy(made = own.made(it.model)) }
            val left = left(image)
            fun said(source: String?) = runCatching {
                val seen = look(left.resolve(ImageFiles.IMAGE))
                Files.writeString(left.resolve("summary.tsv"), standInAnswer(image, seen, REVISION).replace(STAND_IN, "x").replace("epoch\t-", "epoch\t1766534400").replace("uuid\t-", "uuid\t00000000-0000-0000-0000-000000000009" + source?.let { "\nuuid-source\t$it" }.orEmpty()))
                val place = root.resolve("uuid-${source.hashCode()}")
                takeResult(planned, image, false, common(image), left, MADE, place).one("made-by")
            }.fold({ it }, { it.message })
            listOf(said("made of lumen-x50:neutral"), said(null))
        }
        same(named, listOf("image", "BLOCKED: the answer names another uuid for g0111 than the plan"))
        val native = inputs("native", mapOf("g0111" to "arm64"))
        java.util.zip.ZipOutputStream(Files.newOutputStream(native.packages.resolve("neutral/Old.apk"))).use { it.putNextEntry(java.util.zip.ZipEntry("lib/armeabi-v7a/libneutral.so")); it.closeEntry() }
        same(org.lumen.imageplan.Target.entries.associateWith { packagesOf(native.packages, it).keys.map { name -> name.substringAfter('/') } },
            mapOf(org.lumen.imageplan.Target.ARM32 to listOf("Neutral.apk", "Old.apk"), org.lumen.imageplan.Target.ARM64 to listOf("Neutral.apk")))
    }

    /** The rows of three answers of real images in their order: a 32 bit one, a 64 bit one, and one with ext4. */
    @Test fun realAnswers() {
        val layer = """
        layer|neutral|{sha}
        layer-version|{version}|202612170949
        layer-source-commit|{revision}
        layer-added-files|86
        layer-removed-files|90
        layer-edited-files|5
        layer-added-directories|5
        layer-removed-directories|63
        layer-edited-directories|0
        layer-unchanged-rows|0
        layer-changes|{sha}
        layer-key-rows|3
        layer-stock-data-rows|1
        layer-input-missing-rows|0
        layer-in-part-rows|0
        layer-open-rows|0
    """
        val head = "image-summary|1\nnote|local, unsigned, no permission to install, sign or release\nmodel|{model}\nbase|{base}\nbase-file|{sha}\nstage|{sha}\n"
        val tail = "package|LumenHome|Home|{sha}|110\npackage|LumenStore|Store|{sha}|2\nsigned|{sha}|{sha}\nsigned-by|platform|{sha}\nsigned-file|system/a.apk|{sha}|{sha}\nbuild|{build}\nrelease-candidate|neutral\nauthorization|NOT_GRANTED\n"
        val erofs = "${head}origin|BUILD_STAGE|{sha}\ncommit|{revision}\nreview|same|0|-\narchive|{sha}\ncontainer|erofs\nimage|{image}|{size}\nbudget|2500000000\nnodes|5929\nfiles|5359\ncompressed|1891\ncapabilities|2\nlinks-in-own-block|4\ncleared-paddings|0|0\n$layer" +
            "mkfs.erofs|1.9|{sha}\nfsck.erofs|1.9|{sha}\nepoch|1797500940\nuuid|00000000-0000-0000-0000-000000000009\nuuid-source|neutral:{version}:{base}\n$tail"
        val ext4 = "${head}origin|BUILD_STAGE|{sha}\ncommit|{revision}\nreview|same|0|-\narchive|{sha}\ncontainer|ext4\nimage|{image}|{size}\nbudget|2500000000\nnodes|5929\nfiles|5314\ncapabilities|2\n$layer" +
            "mke2fs|1.47.2|{sha}\ndebugfs|1.47.2|{sha}\ne2fsck|1.47.2|{sha}\nlibext2fs.so.2|1.47.2|{sha}\nepoch|1797500940\nuuid|{uuid}\nhash-seed|00000000-0000-0000-0000-000000000007\nreserve|67108864\nfree-blocks|15872\n$tail"
        val answers = listOf(Triple("g0171", "arm32", erofs), Triple("g0111", "arm64", erofs), Triple("g0058", "arm32-legacy", ext4))
        fun taken(name: String, model: String, base: String, answer: String): String = Handed(this, name, mapOf(model to base)).run {
            given.root.resolve("models.tsv").let { file -> Files.writeString(file, Files.readString(file).replace("1230768000", "-").let { if (base == "arm32-legacy") it else it.replace("00000000-0000-0000-0000-000000000001", "-") }) }
            val own = NeutralInputs(given.root, emptyMap())
            val image = planned.plan.images.single().let { it.copy(made = own.made(model)) }
            val left = left(image)
            val seen = look(left.resolve(ImageFiles.IMAGE))
            val words = image.made + mapOf("model" to model, "revision" to REVISION, "sha" to sha(7), "image" to seen.sha256, "size" to "${seen.size}")
            Files.writeString(left.resolve("summary.tsv"), answer.lines().map(String::trim).filter(String::isNotEmpty).joinToString("") { "$it\n" }.replace(Regex("\\{([a-z]+)}")) { words.getValue(it.groupValues[1]) }.replace('|', '\t'))
            takeResult(planned, image, false, common(image), left, MADE, root.resolve("again")).one("made-by")
        }
        for ((model, base, answer) in answers) same(taken("answer-$model", model, base, answer), "image")
        // The same answer about a base that somebody built for himself is his alone.
        answers[1].let { (model, base, answer) -> refused("the answer is about an image on an own base") { taken("answer-own-base", model, base, answer.replace("BUILD_STAGE", "SELF_BUILD")) } }
        // A row that may stand once is still refused twice, and so is one that no writer has.
        val (model, base, answer) = answers.first()
        refused("the answer has a row twice: origin") { taken("answer-twice", model, base, answer + "origin|BUILD_STAGE|{sha}\n") }
        refused("the answer names a version of a release without its decision") { taken("answer-undecided", model, base, answer.replace("release-candidate|neutral\n", "")) }
        refused("without signed files that has the version of a release") { taken("answer-unsigned", model, base, answer.replace("signed|{sha}|{sha}\n", "unsigned|neutral\n")) }
        refused("the answer has a row that nobody knows") { taken("answer-unknown", model, base, answer + "neutral-note|neutral\n") }
    }

    /** The jobs of a rehearsal ask at the same time, and each goes on with the answer as soon as it is back: then the answer is whole and nobody writes it any more. */
    @Test fun oneSigner() {
        val jobs = Executors.newFixedThreadPool(4)
        try {
            for (round in 1..25) {
                val place = place("one-signer-$round")
                val ask = Files.createDirectories(place.resolve("asked/ask/g0111"))
                for (n in 1..20) Files.writeString(ask.resolve("p$n.apk"), "package $n\n".repeat(200))
                Files.writeString(ask.resolve("order.tsv"), "order\n")
                Files.writeString(place.resolve("asked/job.tsv"), "job\n")
                // get() brings whatever ends a job to this thread, and with it the case is red
                for (job in List(4) { jobs.submit { oneAnswer(place) } }) job.get(1, TimeUnit.MINUTES)
            }
        } finally {
            jobs.shutdownNow()
        }
    }

    /** Another job is still laying its question down, under a name with a dot in front that is gone the next moment. The answer to the finished one does not wait for it, and nothing is written into it. */
    @Test fun aQuestionThatIsNotLaidDownYet() {
        val place = place("signer-draft")
        val draft = Files.createDirectories(place.resolve(".ask-1"))
        Files.writeString(draft.resolve("job.tsv"), "job\n")
        val ask = Files.createDirectories(place.resolve("asked/ask/g0111"))
        Files.writeString(ask.resolve("order.tsv"), "order\n")
        Files.writeString(ask.resolve("p1.apk"), "package\n")
        Files.writeString(place.resolve("asked/job.tsv"), "job\n")
        LocalRunner.neutralSigner(place)
        check(Files.exists(place.resolve("asked/answer.tsv")))
        same(Files.list(draft).use { all -> all.map { "${it.fileName}" }.toList() }, listOf("job.tsv"))
    }
}
