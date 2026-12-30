// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration
import java.time.Instant
import kotlin.system.exitProcess
import org.lumen.ci.releasepick.LiveStarts
import org.lumen.ci.releasepick.StableVersion
import org.lumen.imageplan.Planner
import org.lumen.imageplan.approval.Asked
import org.lumen.imageplan.approval.Button
import org.lumen.imageplan.digest
import org.lumen.imageplan.imageanswers.IMAGE_APART_MIB
import org.lumen.imageplan.imageanswers.ImageFiles

private const val RESULTS = "imageresults-v1"
private const val NOTHING = ":image-plan:imageNothing"
/** What makes the parts that all images share and records them, and what makes the images of a job. Full names: Gradle searches `:apps` in the root alone. The case calls compares them with the tasks that there are. */
internal val SHARED_CALL = listOf(":fetchInputs", ":image-plan:apps", ":image-plan:gmsProps", RECORD_CALL)
private const val RECORD_CALL = ":image-plan:imageCommon"
internal const val IMAGES_CALL = ":image-plan:images"
internal const val RESULTS_CALL = ":image-plan:imageResults"
/** Writes down which files of an image the computer with the keys has to sign. */
internal const val ORDER_CALL = ":image-plan:signOrder"
/** Where that task leaves its order, below image-plan. */
internal const val ORDER = "build/sign-order"
/** Where the task `apps` leaves the packages of all models, below image-plan. */
internal const val APPS = "build/apps/packages"

/**
 * The jobs of .github/workflows/image.yml and stage.yml. A command has the name of its Gradle task. [module] is image-plan of this checkout, [work] the place for what the job
 * leaves, [env] what the runner and the workflow give. What an earlier job left is below LUMEN_IMAGE_HANDOVER. A stage of a release runs the programs of the one commit that the owner has put into the
 * form of the private repository, and reads the tables of main in LUMEN_TABLES beside them: what a model may do today is no part of these programs.
 */
internal class ImageJob(private val module: Path, private val work: Path, private val options: Map<String, String>, private val env: Map<String, String>,
                        private val say: (String) -> Unit, /** Where the tables of the models are. */
                        private val tables: Path = env["LUMEN_TABLES"]?.takeIf { it.isNotBlank() }?.let { Path.of(it).resolve("image-plan") } ?: module,
                        /** The models of that checkout. A case may ask with other ones. */
                        private val models: () -> Planner = { Planner.load(tables) }, private val host: () -> HostNow = { hostNow(module) }) {
    private val inputs by lazy { ImageInputs.of(env, { rules.planner.registry }, { rules.recipes }) }
    /** Only in a rehearsal with neutral files in the place of the checkout. */
    private val directory get() = inputs as? NeutralInputs
    private val state by lazy { HostState.of(env, inputs) }
    private val rules by lazy {
        val planner = models()
        Rules(planner, recipesOf(planner.registry), LiveStarts.of(planner.registry), waveOf(tables.resolveSibling(WAVE)))
    }
    private val run by lazy { Run.of(env) }
    private val handover by lazy { Path.of(env["LUMEN_IMAGE_HANDOVER"]?.takeIf { it.isNotBlank() } ?: refuse("LUMEN_IMAGE_HANDOVER is not set")) }
    private val planned by lazy {
        val plan = ImagePlan.read(handover.resolve("plan/plan.tsv"), env["LUMEN_IMAGE_PLAN"])
        need(plan.run.copy(attempt = run.attempt) == run, "the plan is from another run or other sources")
        // A plan of a rehearsal and real inputs do not meet, whatever their digests say.
        need(plan.rehearsal == inputs.rehearsal, "the plan and this runner are not both for a rehearsal or both real")
        Planned(plan, env.getValue("LUMEN_IMAGE_PLAN"))
    }

    /** The plan of a press for Lumen Store, null for one of images. */
    private val ofStore by lazy { handover.resolve("plan/plan.tsv").takeIf(StorePlan::isOne)?.let { StorePlan.read(it, env["LUMEN_IMAGE_PLAN"]) }?.also { need(it.run.copy(attempt = run.attempt) == run, "the plan is from another run or other sources") } }

    private fun option(name: String) = options[name]?.takeIf { it.isNotBlank() } ?: refuse("-P$name is needed")
    private fun image(model: String) = planned.plan.images.singleOrNull { it.model == model } ?: refuse("this image is not in the plan")
    /** The images of this job, one row of [ImagePlan.batches]. */
    private val batch by lazy { option("imageModels").split(' ', ',').map(::image) }
    private fun commonOf(image: PlannedImage): Path = handover.resolve("common/common-${image.abi}.tsv")
    private val accepted by lazy { handover.resolve("accepted/accepted.tsv") }
    private val holder by lazy { "${run.id}.${option("imageBatch")}" }
    /** The results of this job, one folder image-<model> for each. */
    private val results: Path get() = work.resolve("images")
    /** There is one job for what all images of a start share. */
    private val sharedHolder by lazy { "${run.id}.shared" }
    /** And one for what a press for Lumen Store brings. */
    private val storeHolder by lazy { "${run.id}.store" }
    private val runner by lazy {
        val id = env["LUMEN_IMAGE_RUNNER"]?.takeIf { it.matches(NeutralInputs.RUNNER) } ?: refuse("LUMEN_IMAGE_RUNNER of this runner is not set")
        inputs.pool.singleOrNull { it.id == id } ?: refuse("this runner is not in pool.tsv")
    }

    fun run(command: String) = when (command) {
        "imageAsk" -> told("asked") { ask() }
        "imagePlan" -> plan()
        "imageShared" -> shared()
        "imageCommon" -> for (abi in planned.plan.abis) makeCommon(planned, abi, directory, packages, work.resolve("common/common-$abi.tsv")).let { table ->
            say("IMAGE COMMON $abi ${table.rows.groupingBy { it[0] }.eachCount().filterKeys { it in setOf("base", "package", "layer") }}")
        }
        "imageNothing" -> say("IMAGE NOTHING to do in this step")
        "imageInputs" -> inputs()
        "imageStandIn" -> standIn()
        "imageResult" -> image(option("imageModel")).let { result(it, Path.of(option("imageShop")), option("imageBegan").toLong()) }
        "imageRoomBack" -> {
            // The checkout stays on the runner until its next job. Its trees and archives must not, they are most of the space.
            for (large in listOf("images", "tmp", ORDER.removePrefix("build/"))) LocalRunner.wipe(module.resolve("build").resolve(large))
            host().tmpfs?.let { LocalRunner.wipe(shopIn(it)) }
            HostRoom(state, runner).giveBack(holder)
            say("IMAGE ROOM given back after ${taskCounts(env["LUMEN_TASK_COUNTS"])}")
        }
        "imageSharedBack" -> {
            HostRoom(state, runner).giveBack(sharedHolder)
            say("IMAGE ROOM of the shared part given back")
        }
        "imageStoreRoom" -> room(storeHolder, "what Lumen Store brings", listOf(SHARED_DEMAND)).let { say("IMAGE ROOM taken for the Store") }
        "imageStoreRoomBack" -> HostRoom(state, runner).giveBack(storeHolder).let { say("IMAGE ROOM of the Store given back") }
        "imageCheck" -> check()
        "imageStage" -> told(env["LUMEN_STAGE"].orEmpty().takeIf { it in Button.STAGES } ?: "stage") { if (ofStore == null) stage() else storeStage(ofStore!!) }
        "imageStageAsk" -> stageAsk()
        else -> refuse("no such job")
    }

    /** What [text] says goes on the page of the run, and into the file for the public one. */
    private fun page(text: String, open: String = text) {
        Files.createDirectories(work)
        Files.writeString(work.resolve("summary.md"), text)
        Files.writeString(work.resolve("public.md"), publicText(open))
    }

    /** The answer of one step on the page of the run, and the reason of a refusal there too and not only in the log. */
    private fun told(what: String, step: () -> List<String>) = try { page("### Lumen images: $what\n${step().joinToString("") { "* $it\n" }}") } catch (refused: ImageRefused) {
        page("### Lumen images: $what refused\n${refused.message}\n")
        throw refused
    }

    private fun plan() = try { makePlan() } catch (refused: ImageRefused) {
        page("### Lumen images: not started\n${refused.message}\n")
        throw refused
    }

    /**
     * A form for the computers of the project, looked at before anything is started there and before the wait for main: what the plan would refuse there, such as a version that is out already, is said here.
     * What these computers have is asked by their own plan.
     */
    private fun ask(): List<String> {
        val registry = rules.planner.registry
        // Which images an earlier run has left open is known only there. Any model stands for them, so that the other fields are asked.
        val raw = env["LUMEN_IMAGE_FORM"] ?: refuse("no form in LUMEN_IMAGE_FORM")
        val form = ImageForm.read(raw, registry) { registry.profiles.keys.take(1) }
        need(form.approval == null, "approval is no field of a button")
        Files.createDirectories(work)
        val kind = form.kind.name.lowercase()
        // How far such images are out is known to the stages, and whether they were made for this form too.
        if (form.images != null) return listOf("$kind: goes on with the images ${form.images} of ${form.words.joinToString(" ")}").also { Files.writeString(work.resolve("outputs.txt"), "") }
        val commit = env["LUMEN_COMMIT"]?.takeIf { it.matches(Regex("[0-9a-f]{40}")) } ?: refuse("LUMEN_COMMIT is not the full commit that is asked for")
        val (open, closed) = if (form.repeat != null) emptyList<Answer>() to emptyList() else chosen(rules, form, inputs.of(form.kind, form.trial))
        Files.writeString(work.resolve("outputs.txt"), "form=${ImageForm.handOn(raw, commit)}\n")
        val asked = if (form.repeat != null) "what run ${form.repeat} did not finish" else "${open.size} images"
        say("IMAGE ASK $kind $asked")
        return listOf("$kind: $asked", "from commit $commit") + listOf(open.joinToString(" ") { it.model.id }).filter { it.isNotEmpty() } + closed.map { "left out: ${it.model.id}, ${it.reasons(form.kind)}" }
    }

    private fun makePlan() {
        val raw = env["LUMEN_IMAGE_FORM"] ?: refuse("no form in LUMEN_IMAGE_FORM")
        val form = ImageForm.read(raw, rules.planner.registry, ::unfinished)
        val plan = planImages(rules, form, inputs, run)
        if (plan.kind.goesOut && !plan.rehearsal) ReleaseRoom.demand(plan.images.size, host().diskMib + (ImageStore.of(env)?.openMib(plan.images.map { it.model }) ?: 0) + ReleaseRoom.held(env["LUMEN_HANDOVER"]?.takeIf { it.isNotBlank() }?.let(Path::of)))
        val file = plan.table.write(work.resolve("plan/plan.tsv"))
        Files.writeString(work.resolve("outputs.txt"), plan.outputs(look(file).sha256).entries.joinToString("") { "${it.key}=${it.value}\n" })
        page(report(plan, null), report(plan, null, open = true))
        for (one in plan.images) say("IMAGE PLAN ${one.model} ${one.abi} base=${one.base} build=yes beta=\"${one.beta}\" stable=\"${one.stable}\"")
        for ((model, reason) in plan.left) say("IMAGE LEFT OUT $model: $reason")
        for (host in inputs.hosts) say("IMAGE HOST ${host.runner.id} slots=${host.runner.slots} memory=${host.runner.total.memoryMib} disk-free=${host.runner.freeDiskMib} of ${host.runner.total.diskMib} MiB bases=${host.bases.joinToString(",").ifEmpty { "-" }}")
        say("IMAGE PLAN kind=${plan.kind.name.lowercase()} images=${plan.images.size} left=${plan.left.size} slots=${plan.slots} published=nothing")
    }

    /** What the run [id] has planned and not finished. Its records are artifacts of that run, which the workflow has brought here. */
    private fun unfinished(id: Long): List<String> {
        val former = handover.resolve("former")
        val file = former.resolve("plan/plan.tsv")
        need(Files.isRegularFile(file, NOFOLLOW_LINKS), "run $id has left no plan")
        val plan = ImagePlan.read(file, look(file).sha256)
        need(plan.run.id == "$id" && plan.rehearsal == inputs.rehearsal, "the plan is not the one of run $id")
        val results = former.resolve("results/results.tsv").takeIf(Files::exists)?.let { Table.read(RESULTS, it) }
        val good = results?.all("result", 3).orEmpty().filter { it[1] == "${Status.PASS}" }.map { it[0] }.toSet()
        return plan.images.map { it.model }.filter { it !in good }
    }

    /**
     * Images may be older than their release, so the rules and the releases of today are asked once more. A stage after the first one finds the release that it goes on
     * with among them, and that one does not speak against itself.
     */
    private fun today() {
        val plan = planned.plan
        val registry = rules.planner.registry
        val versions = plan.images.associate { it.model to it.made.getValue("version") }
        val releases = inputs.releases(registry, plan.kind).filterNot { versions[it.model] == it.version }
        val asked = if (plan.version == "auto") null else StableVersion.parse(plan.version)
        val today = inputs.of(plan.kind)
        for (image in plan.images) {
            val profile = registry.profiles[image.model] ?: refuse("${image.model} is not declared any more")
            val against = rules.answer(profile, ImageForm(Choice.Model(image.model), plan.kind, null, asked), today, releases).against(plan.kind)
            need(against.isEmpty(), "${image.model} may not go out by the rules of today: ${against.distinct().joinToString(", ")}")
            val closed = image.ways - waysOf(rules.starts, profile)
            need(closed.isEmpty(), "${image.model} may not go out by the rules of today: ${closed.joinToString(" ") { it.word }} is closed")
        }
    }

    /** The calls that make what all images share. A rehearsal with neutral files has it already. */
    private fun shared() {
        val images = planned.plan.images
        room(sharedHolder, "what ${images.size} images share", listOf(SHARED_DEMAND))
        Files.createDirectories(work)
        Files.write(work.resolve("shared.args"), if (directory == null) SHARED_CALL else listOf(NOTHING, RECORD_CALL))
        say("IMAGE SHARED images=${images.size}")
    }

    /** Where `apps` leaves the packages, or the neutral ones of a rehearsal. */
    private val packages: Path get() = directory?.packages ?: module.resolve(APPS)

    /** Waits for room on this host, at most -PimageRoomMinutes, and takes the first of [demands] that it has now. The last one is the least that will do. */
    private fun room(holder: String, what: String, demands: Collection<Demand>): Demand {
        val room = HostRoom(state, runner)
        val end = Instant.now().plus(Duration.ofMinutes(options["imageRoomMinutes"]?.toLongOrNull()?.takeIf { it in 0..60 } ?: 0))
        while (true) {
            val now = host()
            val reasons = demands.map { demand -> room.take(holder, Instant.now(), now, demand) ?: return demand }
            val least = demands.last()
            val seen = "${reasons.last()}. ${now.diskMib} MiB of disk and ${now.memoryMib} MiB of memory are free before what other jobs there hold, ${least.diskMib} and ${least.memoryMib} are needed"
            need(Instant.now() < end, "no room for $what on ${runner.id}: $seen. Free some space there or start the failed jobs of this run again")
            say("IMAGE ROOM waits on ${runner.id}: $seen")
            Thread.sleep(20_000)
        }
    }

    /**
     * The directory of this runner in the memory of its host, for the images that are being made. It is named after the checkout, which only one job at a time has, so what a killed one has left there goes, and the
     * images of another runner of the same computer stay.
     */
    private fun shopIn(tmpfs: Path): Path = tmpfs.resolve("lumen-images-${java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest("${module.toRealPath()}".toByteArray())).take(12)}")

    /**
     * Compares the inputs of this computer with the plan, takes room, and writes the calls that make the images: `calls/<n>` with image.args, one for each version and file system. For a trial, a beta or a
     * stable there are order.args and wanted.args instead, out of which signed.sh makes that file. What an earlier attempt of this job has made is not made again.
     *
     * An image writes 5.8 GB on its way, and the disks of these computers take that for some images and not for many. So they are made in memory where there is enough of it, several at a time if there is
     * even more, and else one after the other on the disk. An ext4 image needs twice as much and always stands on the disk.
     */
    private fun inputs() {
        host().tmpfs?.let { LocalRunner.wipe(shopIn(it)) }
        val before = batch.associateWith { earlierResult(planned, it, commonOf(it), handover.resolve("made"), ImageStore.of(env)) }
        for ((image, place) in before) if (place != null) LocalRunner.copy(place, Files.createDirectories(results).resolve(place.fileName))
        val open = before.filterValues { it == null }.keys
        for (image in open) directory?.let { requireNeutral(planned, image, it, commonOf(image)) } ?: readCommon(planned, image.abi, commonOf(image))
        val (large, light) = open.partition { it.container == "ext4" }
        val now = host()
        // What went wrong in memory is not tried there again.
        val places = (minOf(TOGETHER, light.size) downTo 1).filter { run.attempt == 1 && now.tmpfs != null && now.tmpfsMib >= it * IMAGE_APART_MIB }.associateBy { if (large.isEmpty()) inMemory(it) else inMemory(it, IMAGE_DEMAND.diskMib) }
        val together = if (open.isEmpty()) 0 else places[room(holder, open.joinToString(" ") { it.model }, places.keys + IMAGE_DEMAND)] ?: 0
        val shop = if (together == 0) null else Files.createDirectory(shopIn(now.tmpfs!!), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
        for ((i, images) in open.groupBy { it.made["version"] to (it.container == "ext4") }.values.withIndex()) {
            val place = shop.takeIf { images.first() !in large }
            val call = Files.createDirectories(work.resolve("calls/${i + 1}"))
            Files.writeString(call.resolve("models"), images.joinToString(",") { it.model })
            Files.writeString(call.resolve("version"), versionOf(images))
            // The checkout of a rehearsal has no Git that could say from when its commit is.
            val words = if (directory != null) listOf(":image-plan:imageStandIn", "-PimageModels=${images.joinToString(",") { it.model }}") else checkoutImages(images, if (place == null) 1 else together, place) + if (inputs.rehearsal) listOf("-PbuildId=200001010000") else emptyList()
            val order = orderCall(images, directory != null)
            Files.write(call.resolve(if (order == null) "image.args" else "wanted.args"), words)
            if (order != null) Files.write(call.resolve("order.args"), order)
        }
        say("IMAGE INPUTS ${batch.joinToString(" ") { it.model }} equal to the common part, ${batch.size - open.size} made before, ${if (together == 0) "one at a time on the disk" else "$together at a time in memory"} on ${runner.id}")
    }

    /** Records [image], which was [began] at that second in [shop], and lays it into the store. Its place here is free again for the next one. */
    private fun result(image: PlannedImage, shop: Path, began: Long) {
        val name = image.model
        val left = shop.resolve(name)
        val seen = look(left.resolve(ImageFiles.IMAGE))
        if (directory == null) requirePackages(readCommon(planned, image.abi, commonOf(image)), packages, whole = false)
        val store = ImageStore.of(env)
        val kept = store?.put(left.resolve(ImageFiles.IMAGE), seen, planned.plan.kind, name, if (planned.plan.kind.goesOut) ReleaseRoom.of(planned.plan.images.size) else 0)
        need(kept != false || planned.plan.kind == Kind.CHECK, "the store has no room for the image of a release")
        val facts = MadeOn(runner.id, run.attempt, Instant.now().epochSecond - began, if (kept == true) "store" else NOT_KEPT)
        val table = takeResult(planned, image, inputs.rehearsal, commonOf(image), left, facts, results.resolve("image-$name"))
        LocalRunner.wipe(left)
        say("IMAGE BUILT $name ${table.all("image", 2).single().joinToString(" ")} by ${table.one("made-by")} on ${runner.id} in ${facts.seconds} s, ${facts.kept}")
    }

    /** Only for a rehearsal: what the tasks images and imageResults would leave, about neutral bytes. As with --continue, an image that is refused does not stop the others. */
    private fun standIn() {
        need(inputs.rehearsal, "a stand-in only in a rehearsal")
        if (options["imageStage"] != null) return standInStage()
        if (options["imageOrder"] != null) return standInOrder()
        val refused = batch.mapNotNull { image ->
            try {
                val place = Files.createDirectories(module.resolve(IMAGES).resolve(image.model))
                val file = Files.writeString(place.resolve(ImageFiles.IMAGE), "neutral bytes for ${image.model}\n")
                Files.writeString(place.resolve(ImageFiles.SUMMARY), standInAnswer(image, look(file), planned.plan.run.revision, if (directory == null) NEUTRAL_FACTS else emptyMap()))
                Files.writeString(place.resolve(ImageFiles.DIFFERENCES), "$STAND_IN\n")
                result(image, module.resolve(IMAGES), Instant.now().epochSecond)
                null
            } catch (stopped: ImageRefused) { stopped.also { say("IMAGE FAILED ${image.model}: ${it.message}") } }
        }
        refused.firstOrNull()?.let { throw it }
    }

    /** The same of the task signOrder: one neutral file for each model. */
    private fun standInOrder() {
        val order = module.resolve(ORDER)
        LocalRunner.wipe(order)
        for (image in batch) {
            val draft = Files.writeString(Files.createDirectories(order.resolve("objects")).resolve("draft"), "neutral file of ${image.model}\n")
            val sha256 = look(draft).sha256
            Files.move(draft, draft.resolveSibling(sha256))
            Files.writeString(Files.createDirectory(order.resolve(image.model)).resolve("order.tsv"), "neutral order of ${image.model} ${image.made["version"]}\nfile\tneutral.apk\t$sha256\n")
        }
    }

    /** The same of the task releaseStage: it says what it was started with and publishes nothing. The first start of a stage that the file `waits-<stage>` of the releases names waits for a signature. */
    private fun standInStage() {
        val stage = stageName()
        val releases = Path.of(env.getValue("LUMEN_RELEASES"))
        val place = releases.resolve(env.getValue("IMAGES"))
        val waits = Files.deleteIfExists(releases.resolve("waits-$stage"))
        // A press for Lumen Store has no images.
        val images = Files.list(place.resolve("images").takeIf(Files::isDirectory) ?: place.resolve("${StoreMade.PLACE}/files")).use { all -> all.map { "${it.fileName}" }.sorted().toList() }
        say("STAGE $stage ${if (waits) "waits" else "done"}: ${Files.readString(place.resolve(ReleaseRoom.MODELS)).trim().replace(Regex("[\\t\\n]"), " ")}, images ${images.joinToString(" ")}")
        Files.writeString(work.resolve("stage.md"), if (waits) "* waits for the signature\n" else "* done\n")
        if (waits) { Files.writeString(work.resolve("stage.waits"), digest("neutral").let { "sums-neutral-${it.take(16)}\t$it\n" }); refuse("this stage waits for a signature") }
        Files.deleteIfExists(work.resolve("stage.waits"))
    }

    private fun check() {
        val checked = checkResults(planned, handover.resolve("common"), handover.resolve("results"), handover.resolve("waits"))
        Files.createDirectories(work)
        Table(RESULTS, planned.head + checked.outcomes.map { (name, seen) -> listOf("result", name, "${seen.status}", checked.made[name]?.runner ?: LATER) }).write(work.resolve("results/results.tsv"))
        // Started by a person here, nobody could prove whose press these questions belong to, so a person answers them too.
        val asked = planned.plan.approval?.takeIf { checked.waits.isNotEmpty() }?.let { Questions(env).lay(Asked(it, planned.plan.run.revision, null, Button.IMAGES, checked.asked)) }
        page(report(planned.plan, checked, asked = asked), report(planned.plan, checked, open = true, asked = asked))
        for ((name, seen) in checked.outcomes) say("IMAGE CHECK $name ${seen.status} ${seen.reason}".trimEnd())
        need(checked.waits.size + checked.images.size < planned.plan.images.size || checked.waits.isEmpty(), "${checked.waits.size} of ${planned.plan.images.size} images wait for their signature. The others are done, and nothing goes on before all are")
        need(checked.whole, "not every image of the plan is there and right: ${checked.images.size} of ${planned.plan.images.size}. Nothing goes on from here")
        val file = checked.table.write(work.resolve("accepted/accepted.tsv"))
        for ((name, answer) in checked.answers) Files.copy(answer, file.resolveSibling("$name.tsv"))
        if (planned.plan.kind.goesOut) for (page in listOf("summary.md", "public.md"))
            Files.writeString(work.resolve(page), "\nThe word of these images is `${Approval.word(run.id, file)}`. The button `release` of the public repository goes on with it.\n", java.nio.file.StandardOpenOption.APPEND)
        say("IMAGE CHECK PASS images=${checked.images.size} published=nothing")
    }

    private fun stageName() = env["LUMEN_STAGE"]?.takeIf { it in Button.STAGES } ?: refuse("a stage is ${Button.STAGES.joinToString(", ")}")

    /**
     * The gate of one stage of a release. It asks who has pressed the button for it, see [Approval], whether these images could go out today, and whether this computer has what the
     * stage needs. Then releaseStage goes on from here, see release.sh.
     */
    private fun stage(): List<String> {
        val stage = stageName()
        need(planned.plan.kind.goesOut, "a ${planned.plan.kind.name.lowercase()} build is never released")
        need(run.attempt == 1, "this run is not started again, the button of the public repository makes a new one for each try")
        val who = Approval(env).by(stage, planned.plan, accepted)
        val images = readAccepted(planned, accepted)
        today()
        val place = placeOf(stage, planned.plan.run)
        // The table of the releases says how a model goes out, and whoever has pressed the button may have said it too. Then both have to mean the same, also after the table has changed.
        for (image in planned.plan.images) rules.wave[image.model]?.let { (way) -> need(way in image.ways, "${image.model} goes out as ${way.word} by $WAVE, and this run was started for ${image.ways.joinToString(" ") { it.word }}") }
        if (stage == Button.TAKE) {
            for (gone in ReleaseRoom.tidy(place, images.keys, ended())) say("IMAGE STAGE the work of $gone is gone")
            lay(images, place)
        } else need(Files.isRegularFile(place.resolve(ReleaseRoom.MODELS), NOFOLLOW_LINKS), "the stage ${Button.TAKE} has left nothing about these images on this computer")
        Files.writeString(place.resolve(ReleaseRoom.PRESS), "${env.getValue("LUMEN_APPROVAL")}\n")
        say("IMAGE STAGE $stage pressed by $who")
        return listOf("pressed by $who", "${images.size} images") + RulesBehind.said(env, module.parent)
    }

    /** The folder of this press on the computer that publishes, if that one has all that the [stage] needs. */
    private fun placeOf(stage: String, made: Run): Path {
        need(stage == Button.TAKE || env["LUMEN_PUBLISH_TOKEN_FILE"]?.takeIf { it.isNotBlank() }?.let { Files.isRegularFile(Path.of(it)) } == true,
            "publication is not connected: this computer has no LUMEN_PUBLISH_TOKEN_FILE, and nothing goes out")
        return Path.of(env["LUMEN_RELEASES"]?.takeIf { it.isNotBlank() } ?: refuse("LUMEN_RELEASES of this runner is not set")).also { need(it.isAbsolute && Files.isDirectory(it, NOFOLLOW_LINKS), "the folder of the releases is missing or linked") }
            .resolve(Approval.word(made.id, accepted))
    }

    /** The gate of a stage for Lumen Store. It asks the same about the press, and lays down what the job `store` has made, by the digests of its table. Whether the lists are right is asked behind it. */
    private fun storeStage(plan: StorePlan): List<String> {
        val stage = stageName()
        need(stage == Button.TAKE || stage == "release", "a press for the Store ends with the stage release")
        need(run.attempt == 1, "this run is not started again, the button of the public repository makes a new one for each try")
        val who = Approval(env).by(stage, plan.run, plan.approval, plan.form, accepted)
        val made = StoreMade.read(accepted, env.getValue("LUMEN_IMAGE_PLAN"))
        val place = placeOf(stage, plan.run)
        val files = place.resolve(StoreMade.PLACE)
        if (stage == Button.TAKE) {
            for ((name, seen) in made.files) files.resolve("files").resolve(name).let { to ->
                Files.createDirectories(to.parent)
                if (!Files.exists(to, NOFOLLOW_LINKS) || look(to) != seen) copyOwn(name, seen, to)
            }
            for (gone in ReleaseRoom.tidy(place, emptySet(), ended())) say("IMAGE STAGE the work of $gone is gone")
            Files.copy(handover.resolve("plan/plan.tsv"), files.resolve("plan.tsv"), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            // The digest comes from GitHub, see made.sh. Which packages it has to name is asked where the platform key is asked for.
            val cores = env["LUMEN_STORE_CORES"].orEmpty()
            if (cores.isEmpty()) Files.deleteIfExists(files.resolve(StoreMade.CORES)) else handover.resolve("cores/${StoreMade.CORES}").let { table ->
                need(look(table).sha256 == cores, "the table of the Lumen Cores is not the one of the job core")
                Files.copy(table, files.resolve(StoreMade.CORES), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
            Files.writeString(place.resolve(ReleaseRoom.MODELS), plan.models.joinToString("") { "$it\t${plan.version}\n" })
        } else need(Files.isRegularFile(files.resolve("plan.tsv"), NOFOLLOW_LINKS), "the stage ${Button.TAKE} has left nothing about this press on this computer")
        Files.writeString(place.resolve(ReleaseRoom.PRESS), "${env.getValue("LUMEN_APPROVAL")}\n")
        say("IMAGE STAGE $stage of the Store pressed by $who")
        return listOf("pressed by $who", "${plan.words.joinToString(" ")} for ${plan.models.joinToString(" ")}, version ${plan.version}") + RulesBehind.said(env, module.parent)
    }

    /** The presses with work on this computer whose runs have ended, as approval.sh has asked GitHub. */
    private fun ended(): Set<Long> = Path.of(env.getValue("LUMEN_APPROVAL_PLACE")).resolve("ended").takeIf(Files::isRegularFile)?.let(Files::readAllLines).orEmpty().mapNotNull(String::toLongOrNull).toSet()

    /** A stage that only lacks signatures says for which questions, see release.sh. The button starts it again when the computer with the keys has answered. */
    private fun stageAsk() {
        val made = ofStore?.run ?: planned.plan.run
        val asked = Asked(env.getValue("LUMEN_APPROVAL").toLong(), made.revision, Approval.word(made.id, accepted), stageName(), Questions.read(listOf(work.resolve("stage.waits"))))
        val said = "\n${Questions(env).lay(asked)}\n"
        for (page in listOf("summary.md", "public.md")) Files.writeString(work.resolve(page), said, java.nio.file.StandardOpenOption.APPEND)
        say("IMAGE ASKED ${asked.questions.size} questions as ${asked.name}")
    }

    /** The accepted images as the queue of a release takes them: images/<model>/system.img with the summary.tsv of each. */
    private fun lay(images: Map<String, Accepted>, place: Path) {
        for ((name, one) in images) {
            val to = Files.createDirectories(place.resolve("images").resolve(name))
            // A stage that has waited for a signature finds its images here. They are compared again like new ones.
            val file = to.resolve(ImageFiles.IMAGE)
            if (!Files.exists(file, NOFOLLOW_LINKS) || look(file) != one.image) copyOwn(name, one.image, file)
            val answer = accepted.resolveSibling("$name.tsv")
            need(look(answer).sha256 == one.answer, "the summary of $name is not the accepted one")
            Files.copy(answer, to.resolve(ImageFiles.SUMMARY), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
        Files.writeString(place.resolve(ReleaseRoom.MODELS), planned.plan.images.joinToString("") { "${it.model}\t${it.made.getValue("version")}\n" })
        say("IMAGE STAGE ${images.size} images are the accepted ones")
    }

    /** Copies the file of [name] out of the store and compares the copy. In the store other accounts write, so a file there could be another one a moment after it was compared. */
    private fun copyOwn(name: String, seen: Seen, to: Path) {
        val store = ImageStore.of(env) ?: refuse("LUMEN_IMAGE_STORE of this runner is not set")
        need(Files.exists(store.file(seen.sha256), NOFOLLOW_LINKS), "the image of $name is not in the store any more, make it again")
        val draft = to.resolveSibling(".draft")
        try {
            Files.copy(store.file(seen.sha256), draft, NOFOLLOW_LINKS, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            need(look(draft) == seen, "the image of $name has another SHA-256 than the accepted one")
            Files.move(draft, to, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally { Files.deleteIfExists(draft) }
    }

    private companion object {
        /** The most images at a time on one computer, if its memory is enough for them. */
        const val TOGETHER = 3
    }
}

/** COMMAND MODULE WORK and NAME=VALUE for each option. */
fun main(args: Array<String>) {
    val (command, module, work) = args
    try {
        val place = Path.of(work)
        need(!Files.isSymbolicLink(place) && Files.isDirectory(Path.of(module), NOFOLLOW_LINKS), "not a module")
        ImageJob(Path.of(module), place, args.drop(3).associate { it.substringBefore('=') to it.substringAfter('=') }, System.getenv(), ::println).run(command)
    } catch (refused: ImageRefused) {
        System.err.println(refused.message)
        exitProcess(2)
    }
}
