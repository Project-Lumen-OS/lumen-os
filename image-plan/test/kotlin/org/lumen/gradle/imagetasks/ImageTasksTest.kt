// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.imagetasks

import java.nio.file.Files
import java.nio.file.Path
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.gradle.testkit.runner.UnexpectedBuildResultException
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.gradle.erofs.requirePrograms
import org.lumen.imageplan.Here

// The tasks of images.gradle.kts as that script connects them, in whole nested builds of a NeutralCheckout with the pinned programs. packInputsTest and paxProfileTest hold the classes
// behind them and cannot notice a fault in the script: what runs again and what does not, what a refused image leaves, and whether a step can be left out. Every build has the configuration
// cache on, which fails on a task that keeps its script, the project or another task, and the same words again go by the configuration that is kept.
private const val BUILD_ID = "202612170949"
private val MODELS = NeutralCheckout.MODELS
private val steps = listOf("Need", "Stage", "Archive", "Plan", "Verify", "Pack", "Check")

private class Build(val ok: Boolean, val output: String, val tasks: Map<String, TaskOutcome>) {
    fun ran(task: String) = tasks[task] == TaskOutcome.SUCCESS
    /** Whether Gradle has taken the configuration of an earlier build. */
    val kept get() = "Reusing configuration cache." in output
    fun requireOk() = check(ok) { output }
    /** Only [task] failed, and for this [reason]. */
    fun requireFailure(task: String, reason: String) {
        val failed = tasks.filterValues { it == TaskOutcome.FAILED }.keys
        check(!ok && failed == setOf(task) && reason in output) { "expected $task to fail with '$reason', failed: $failed\n$output" }
        println("  REFUSED $task: $reason")
    }
}

/** The Gradle and the programs of this build, see build.gradle.kts. The nested builds of all tests share one home, and with it the daemon. */
private object Given {
    val distribution: Path = Path.of(System.getProperty("lumen.gradle"))
    val classes: String = System.getProperty("lumen.packaging.classes")
    val libraries: String = System.getProperty("lumen.packaging.libraries")
    val types: List<String> = System.getProperty("lumen.packaging.tasks").split(java.io.File.pathSeparator)
    val home: Path = Files.createDirectories(Path.of(System.getProperty("lumen.testkit")))
}

private class Lab(private val scratch: Path) {
    private val home = Given.home
    private val logs = Files.createDirectory(scratch.resolve("logs"))
    private var builds = 0
    val checkout = NeutralCheckout(Here.checkout, Files.createDirectory(scratch.resolve("checkout")), Given.classes, Given.libraries, Given.types)
    private val images = checkout.module.resolve("build/images")

    init { Files.writeString(home.resolve("gradle.properties"), "org.gradle.jvmargs=-Xmx1g -XX:ActiveProcessorCount=2 -Duser.home=${System.getProperty("user.home")}\n") }

    /** One build. The packages and the build id are given, unless [change] has another value for them or, with null, none. */
    fun build(vararg arguments: String, change: Map<String, String?> = emptyMap()): Build {
        val given = mapOf("lumenApps" to "${checkout.packages}", "buildId" to BUILD_ID) + change
        // Gradle takes this word once. One worker, unless the case is about more.
        val workers = if (arguments.any { it.startsWith("--max-workers=") }) emptyList() else listOf("--max-workers=1")
        val all = listOf("--offline", "--no-build-cache", "--configuration-cache", "--console=plain", "--no-watch-fs") + workers +
            given.filterValues { it != null }.map { (name, value) -> "-P$name=$value" } + arguments.map { if (it.startsWith("-")) it else ":image-plan:$it" }
        val result = try {
            GradleRunner.create().withProjectDir(checkout.root.toFile()).withGradleInstallation(Given.distribution.toFile()).withTestKitDir(home.toFile()).withArguments(all).run()
        } catch (error: UnexpectedBuildResultException) { error.buildResult }
        val ok = "BUILD SUCCESSFUL" in result.output
        check(ok != "BUILD FAILED" in result.output) { "no outcome:\n${result.output}" }
        Files.writeString(logs.resolve("%02d.log".format(builds++)), "${all.joinToString(" ")}\n\n${result.output}")
        return Build(ok, result.output, result.tasks.associate { it.path.removePrefix(":image-plan:") to it.outcome })
    }
    fun both(vararg more: String, change: Map<String, String?> = emptyMap()) = build("images", "-Pmodels=g0111,g0058", *more, change = change)

    fun file(model: String, name: String): Path = images.resolve("$model/$name")
    fun rows(model: String, name: String) = Files.readAllLines(file(model, name)).map { it.split('\t') }
    /** Everything about one finished image agrees, and nothing but the image and its answers is left. Gives its digest. */
    fun requireImage(model: String): String {
        val names = Files.list(images.resolve(model)).use { all -> all.map { "${it.fileName}" }.toList() }.toSet()
        check(names == setOf("system.img", "summary.tsv", "stage.tsv", "differences.tsv", "inputs.tsv")) { "$names" }
        val sha256 = digest(file(model, "system.img"))
        val summary = rows(model, "summary.tsv")
        fun one(word: String) = summary.single { it[0] == word }.drop(1)
        check(one("model") == listOf(model) && one("image") == listOf(sha256, "${Files.size(file(model, "system.img"))}") && one("base") == listOf(digest(checkout.image)) && one("stage") == listOf(digest(file(model, "stage.tsv"))) &&
            one("authorization") == listOf("NOT_GRANTED") && one("review").first() == "none" && one("epoch") == listOf("1797500940") && one("budget") == listOf(NeutralCheckout.BUDGET)) { "$summary" }
        check(summary.filter { it[0] == "package" }.map { it[2] to it[3] } == checkout.taken.getValue(model).map { it to digest(checkout.packages.resolve("$it.apk")) }) { "$summary" }
        if (model == MODELS[1]) check(one("container") == listOf("ext4") && one("uuid") == listOf(NeutralCheckout.UUID) && one("hash-seed") == listOf(NeutralCheckout.SEED) && one("reserve") == listOf(NeutralCheckout.RESERVE)) { "$summary" }
        else check(one("container") == listOf("erofs") && one("uuid-source") == listOf("neutral:neutral-0.0.0:$BUILD_ID:${digest(checkout.image)}") && one("compressed").single().toInt() > 0) { "$summary" }
        check(Files.notExists(images.resolve("work/$model"))) { "the trees between the steps are left" }
        return sha256
    }
    /** Nobody can take what is there for an image of [model]. */
    fun requireNone(model: String) = check(Files.notExists(images.resolve(model)) && Files.notExists(images.resolve("work/$model"))) { "$model: something is left" }
}

class ImageTasksTest {
    private lateinit var lab: Lab

    @BeforeEach fun aCheckout(@TempDir scratch: Path) {
        requirePrograms("erofs")
        requirePrograms("ext4")
        lab = Lab(scratch.toRealPath())
    }

    // Both containers in one build, then what a later build does again: nothing, the images that a changed file goes into, and no other one.
    @Test fun again(): Unit = lab.run {
        both().run {
            requireOk()
            for (model in MODELS) check(steps.all { ran("image$it-$model") } && ran("image-$model") && "IMAGE $model is made, because it is not there" in output && "nobody has reviewed this model" in output) { output }
            check(ran("imageBase-neutral") && "IMAGES 2 of 2" in output) { output }
        }
        val first = MODELS.map(::requireImage)
        both().run {
            requireOk()
            check(kept) { "the same build is configured again\n$output" }
            for (model in MODELS) check(steps.none { it != "Need" && ran("image$it-$model") } && "IMAGE $model is unchanged" in output) { "$tasks\n$output" }
        }
        check(MODELS.map(::requireImage) == first)
        // A package of one of them, a file of the layer that both have, then the same bytes as in the beginning.
        val (own, other) = MODELS.map { checkout.taken.getValue(it) }.let { (one, two) -> one.first { it !in two } to MODELS[1] }
        checkout.pack(own, "second")
        // A change of a package is none of the configuration. The steps run out of the kept one, and find it.
        both().run { requireOk(); check(kept && ran("imageStage-${MODELS[0]}") && !ran("imageStage-$other") && "IMAGE $other is unchanged" in output && "is made, because ${checkout.packages.resolve("$own.apk")} is another one" in output) { output } }
        val second = MODELS.map(::requireImage)
        check(second[0] != first[0] && second[1] == first[1])
        checkout.place("neutral/conf.txt", "another line of a layer\n")
        both().requireOk()
        check(MODELS.map(::requireImage).zip(second).all { (now, before) -> now != before })
        checkout.pack(own, "first")
        checkout.place("neutral/conf.txt", "neutral line of a layer\n")
        both().requireOk()
        check(MODELS.map(::requireImage) == first) { "the same files give another image" }
        // What the tables say about one model is no matter of the other one.
        checkout.fact("g0111", "tag", "neutral-other-{v}")
        both().run { requireOk(); check(ran("imageStage-${MODELS[0]}") && !ran("imageStage-$other") && "IMAGE ${MODELS[0]} is made, because a table, a program, " in output && "IMAGE $other is unchanged" in output) { output } }
        checkout.fact("g0111", "tag", "neutral-{v}")
        both().run { requireOk(); check(!ran("imageStage-$other")) { output } }
        check(MODELS.map(::requireImage) == first)
        // An image that somebody changed in its place is made again.
        Files.write(file(other, "system.img"), byteArrayOf(1))
        both().run { requireOk(); check(ran("imageStage-$other") && !ran("imageStage-${MODELS[0]}")) { output } }
        check(MODELS.map(::requireImage) == first)
        // Whoever brings signed files never gets the unsigned image that is there. The neutral recipe has no row in signing.tsv, so the stage says that nobody can sign it.
        build("image", "-Pmodel=g0111", change = mapOf("signedFiles" to "${checkout.root}")).run { requireFailure("imageStage-${MODELS[0]}", "SIGNING g0111: layer/signing.tsv has no row for "); check("IMAGE ${MODELS[0]} is made, because a table, a program, the signed files, the version, the build id or the commit is another one" in output) { output } }
        requireNone(MODELS[0])
    }

    // Two at a time give the same bytes as one after the other, and one that is refused takes nothing from the other one.
    @Test fun together(): Unit = lab.run {
        fun wipe() = MODELS.forEach { file(it, "system.img").parent.toFile().deleteRecursively() }
        val two = arrayOf("-PimagesTogether=2", "--max-workers=4")
        both().requireOk()
        val alone = MODELS.map(::requireImage)
        wipe()
        both(*two).run { requireOk(); check("IMAGES 2 of 2" in output) { output } }
        check(MODELS.map(::requireImage) == alone) { "images that were made at the same time are other ones" }
        wipe()
        both("--continue", *two, change = mapOf("neutralWrong" to "image-before-check", "neutralModel" to MODELS[0])).requireFailure("imageCheck-${MODELS[0]}", "finished with non-zero exit value 1")
        requireNone(MODELS[0])
        check(requireImage(MODELS[1]) == alone[1])
        // And in a place of their own, such as a tmpfs. There is no other trace of them, and nothing of the way is left there.
        wipe()
        val shop = Files.createDirectory(checkout.root.resolveSibling("shop"))
        both(*two, "-PimagesIn=$shop").requireOk()
        check(MODELS.map { digest(shop.resolve("$it/system.img")) } == alone && MODELS.none { Files.exists(file(it, "system.img")) }) { "images of another place are other ones" }
        check(Files.list(shop.resolve("work")).use { it.count() } == 0L)
        both("-PimagesIn=${shop.resolve("none")}").requireFailure("imageRefused", "is no directory with its full path")
        both("-PimagesTogether=0").requireFailure("imageRefused", "BLOCKED: -PimagesTogether is a number from 1 to 9")
    }

    // Whatever stops an image behind the packing, neither it nor the one before it is left. With --continue the other one is made, and the last lines name both.
    @Test fun refused(): Unit = lab.run {
        for (model in MODELS) {
            val other = MODELS.single { it != model }
            for ((wrong, task, reason) in listOf(Triple("image-before-check", "imageCheck", "finished with non-zero exit value 1"), Triple("image-after-check", "image", "BLOCKED: the image is no longer the one that was compared"),
                Triple("time-limit", "imageCheck", "Timeout has been exceeded"), Triple("stage-text", "image", "BLOCKED: stage.tsv is not the one that the stage of this build wrote"))) {
                if (model == MODELS[1] && wrong == "time-limit") continue // one line for both containers
                checkout.place("neutral/conf.txt", "a line for $wrong of $model\n")
                both("--continue", change = mapOf("neutralWrong" to wrong, "neutralModel" to model)).run {
                    requireFailure("$task-$model", reason)
                    check("IMAGES 1 of 2" in output && "missing: $model." in output) { output }
                }
                requireNone(model)
                requireImage(other)
            }
        }
    }

    // A step that somebody leaves out is missed, by its name where the next one asks for its word, and there is no image. The files of an earlier build are gone in some of these cases, and then Gradle misses them first.
    @Test fun excluded(): Unit = lab.run {
        val model = MODELS[0]
        fun left(step: String) = "BLOCKED: :image-plan:$step did not run in this build, it was left out"
        val steps = listOf(Triple("imageNeed-$model", "image-$model", left("imageNeed-$model")), Triple("imageStage-$model", "imageArchive-$model", null), Triple("imageArchive-$model", "paxReceiptVerify_image_$model", null),
            Triple("imagePlan-$model", "packwirePrepare_image_$model", null), Triple("packwirePrepare_image_$model", "paxReceiptVerify_image_$model", left("packwirePrepare_image_$model")),
            Triple("paxReceiptVerify_image_$model", "imageVerify-$model", left("paxReceiptVerify_image_$model")), Triple("imageVerify-$model", "imagePack-$model", null),
            Triple("packwireRequireMetadata_image_$model", "imagePack-$model", left("packwireRequireMetadata_image_$model") + ". The profile may lose Android metadata"),
            Triple("imagePack-$model", "imageCheck-$model", "BLOCKED: no image was packed in this build"), Triple("imageCheck-$model", "image-$model", left("imageCheck-$model")))
        // With all of its steps there is an image, and what they leave beside it is there when one of them is missing.
        build("image", "-Pmodel=g0111").requireOk()
        for ((step, task, reason) in steps) {
            checkout.place("neutral/conf.txt", "a line without $step\n")
            // A step that is left out stays left out in the configuration that Gradle keeps, and is missed again.
            for (again in listOf(false, true)) if (!again || reason != null) {
                val build = build("image", "-Pmodel=g0111", "-x", step)
                check(!build.ok && build.kept == again && build.tasks.filterValues { it == TaskOutcome.FAILED }.keys == setOf(task) && (reason == null || reason in build.output)) { "$step kept=${build.kept}\n${build.output}" }
                requireNone(model)
            }
            println("  REFUSED without $step: $task")
        }
    }

    // Without a directory of somebody the packages come from this build, and only those that the asked models have.
    @Test fun packages(): Unit = lab.run {
        for ((words, models) in listOf("-Pmodel=g0111" to MODELS.take(1), "-Pmodels=g0111,g0058" to MODELS, "-Pmodel=g0058" to MODELS.drop(1))) {
            build("imageOrder", words, change = mapOf("lumenApps" to null)).run { requireOk(); check(ran("imagePackages")) { output } }
            val there = checkout.module.resolve("build/images/apps").let { all -> Files.list(all).use { files -> files.map { "${it.fileName}" to digest(it) }.toList() }.toMap() }
            val wanted = checkout.packagesOf(models)
            check(there.keys == wanted.map { "$it.apk" }.toSet() + "apps.tsv" && wanted.containsAll(models.flatMap { checkout.taken.getValue(it) }) && wanted.all { there["$it.apk"] == digest(checkout.packages.resolve("$it.apk")) }) { "$words more=${there.keys - wanted.map { "$it.apk" }} less=${wanted.map { "$it.apk" } - there.keys}" }
            check(Files.readAllLines(checkout.module.resolve("build/images/apps/apps.tsv")).drop(1).map { it.substringBefore('\t') } == wanted)
        }
    }

    // What is wrong with the request itself, or with this computer, is said before anything is staged.
    @Test fun words(): Unit = lab.run {
        fun refused(task: String, reason: String, vararg words: String, change: Map<String, String?> = emptyMap()) = build(*words, change = change).run { requireFailure(task, reason); check(tasks.keys.none { it.startsWith("imageStage") && ran(it) }) { output } }
        refused("imageRefused", "BLOCKED: say which image: -Pmodel=g0111", "image")
        refused("imageRefused", "BLOCKED: image makes one image and needs -Pmodel", "image", "-Pmodels=g0111,g0058")
        refused("imageRefused", "BLOCKED: the registry has no model g9999", "image", "-Pmodel=g9999")
        refused("imageRefused", "BLOCKED: -PbuildId=yyyyMMddHHmm required, because Git says no commit of this checkout", "image", "-Pmodel=g0111", change = mapOf("buildId" to null))
        refused("imageRefused", "/none is no directory", "image", "-Pmodel=g0111", change = mapOf("signedFiles" to "${checkout.root}/none"))
        refused("imageOrder", "BLOCKED: there is no apps.tsv in", "image", "-Pmodel=g0111", change = mapOf("lumenApps" to "${checkout.root}"))
        build("image", "-Pmodel=g0111", change = mapOf("neutralLacks" to "base-neutral-files")).requireFailure("imageStage-${MODELS[0]}", "MISSING the input base-neutral-files of inputs.lock, see ./gradlew fetchInputs")
        refused("imageNeed-${MODELS[0]}", "BLOCKED: this computer cannot pack the image. It has 100 MiB of free disk", "image", "-Pmodel=g0111", change = mapOf("neutralFreeMib" to "100"))
        // A release needs more than a checking build, and the stage says what.
        build("image", "-Pmodel=g0111", "-PimageVersion=1.0.12").run { requireFailure("imageStage-${MODELS[0]}", "RELEASE 1.0.12 for ${MODELS[0]}: ") }
        requireNone(MODELS[0])
    }
}
