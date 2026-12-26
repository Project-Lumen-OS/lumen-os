// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import kotlin.system.exitProcess
import org.lumen.ci.outcomes.Status
import org.lumen.ci.pool.Demand
import org.lumen.ci.pool.PoolPlanner
import org.lumen.ci.releasepick.LiveStarts
import org.lumen.ci.releasepick.StableVersion
import org.lumen.imageplan.Planner
import org.lumen.imageplan.Target
import org.lumen.models.Boundary

private const val RESULTS = "imageresults-v1"
private const val NOTHING = ":image-plan:imageNothing"
/** What makes the parts that all images share, and what makes one image. Full names: Gradle searches `:apps` in the root alone. The case calls compares them with the tasks that there are. */
internal val SHARED_CALL = listOf(":fetchInputs", ":image-plan:apps", ":image-plan:gmsProps")
internal const val IMAGE_CALL = ":image-plan:image"
/** Writes down which files of an image the computer with the keys has to sign. */
internal const val ORDER_CALL = ":image-plan:signOrder"
/** Where that task leaves its order, below image-plan. */
internal const val ORDER = "build/sign-order"
/** Where the task `apps` leaves the packages of all models, below image-plan. */
internal const val APPS = "build/apps/packages"

/**
 * The jobs of .github/workflows/image.yml and stage.yml. A command has the name of its Gradle task. [module] is image-plan of this checkout, [work] the place for what the job
 * leaves, [env] what the runner and the workflow give. What an earlier job left is below LUMEN_IMAGE_HANDOVER.
 */
internal class ImageJob(private val module: Path, private val work: Path, private val options: Map<String, String>, private val env: Map<String, String>,
                        private val say: (String) -> Unit, /** The reviewed registry. A case may ask with another one. */
                        private val reviewed: () -> Planner = { Planner.load(module.resolve("registry.toml")) }, private val host: () -> HostNow = { hostNow(module) }) {
    private val inputs by lazy { ImageInputs.of(env, { rules.planner.registry }, { rules.recipes }) }
    /** Only in a rehearsal with neutral files in the place of the checkout. */
    private val directory get() = inputs as? NeutralInputs
    private val state by lazy { HostState.of(env, inputs) }
    private val rules by lazy {
        val planner = reviewed()
        Rules(planner, recipesOf(module.resolve("layer")), admittedModels(module.resolve("ci/stable-admitted.tsv"), planner.registry),
            LiveStarts.load(module.resolve("registry.toml"), planner.registry))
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

    private fun option(name: String) = options[name]?.takeIf { it.isNotBlank() } ?: refuse("-P$name is needed")
    private val image by lazy { option("imageModel").let { model -> planned.plan.images.singleOrNull { it.model == model } ?: refuse("this image is not in the plan") } }
    private val common by lazy { handover.resolve("common/common-${image.abi}.tsv") }
    private val accepted by lazy { handover.resolve("accepted/accepted.tsv") }
    private val holder by lazy { "${run.id}.${image.model}" }
    /** There is one job for what all images of a start share. */
    private val sharedHolder by lazy { "${run.id}.shared" }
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
        "imageResult" -> result()
        "imageRoomBack" -> {
            // The checkout stays on the runner until its next job. Its trees and archives must not, they are most of the space.
            for (large in listOf("images", "tmp", ORDER.removePrefix("build/"))) LocalRunner.wipe(module.resolve("build").resolve(large))
            HostRoom(PoolPlanner(rules.planner), state, runner).giveBack(holder)
            say("IMAGE ROOM given back")
        }
        "imageSharedBack" -> {
            HostRoom(PoolPlanner(rules.planner), state, runner).giveBack(sharedHolder)
            say("IMAGE ROOM of the shared part given back")
        }
        "imageCheck" -> check()
        "imageStage" -> told(env["LUMEN_STAGE"].orEmpty().takeIf { it in Approval.STAGES } ?: "stage") { stage() }
        "imageStageBack" -> {
            Approval(env).back(stageName(), state)
            say("IMAGE APPROVAL of ${stageName()} given back")
        }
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

    /** A form for the computers of the project, looked at before anybody is asked for an approval. What these computers have is asked by their own plan. */
    private fun ask(): List<String> {
        val registry = rules.planner.registry
        // Which images an earlier run has left open is known only there. Any model stands for them, so that the other fields are asked.
        val raw = env["LUMEN_IMAGE_FORM"] ?: refuse("no form in LUMEN_IMAGE_FORM")
        val form = ImageForm.read(raw, registry) { registry.profiles.keys.take(1) }
        val rows = if (form.repeat != null) emptyList() else form.declared(registry)
        Files.createDirectories(work)
        val commit = env["LUMEN_COMMIT"]?.takeIf { it.matches(Regex("[0-9a-f]{40}")) } ?: refuse("LUMEN_COMMIT is not the full commit that is asked for")
        Files.writeString(work.resolve("outputs.txt"), "form=${ImageForm.handOn(raw, commit)}\n")
        val asked = if (form.repeat != null) "what run ${form.repeat} did not finish" else "${rows.size} images"
        say("IMAGE ASK ${form.kind.name.lowercase()} $asked")
        return listOf("${form.kind.name.lowercase()}: $asked", "from commit $commit") + if (form.repeat != null) emptyList() else listOf(rows.joinToString(" ") { it.id })
    }

    private fun makePlan() {
        val raw = env["LUMEN_IMAGE_FORM"] ?: refuse("no form in LUMEN_IMAGE_FORM")
        val form = ImageForm.read(raw, rules.planner.registry, ::unfinished)
        val plan = planImages(rules, form, inputs, run)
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
            val closed = image.ways - waysOf(rules.planner, rules.starts, profile)
            need(closed.isEmpty(), "${image.model} may not go out by the rules of today: ${closed.joinToString(" ") { it.name.lowercase() }} is closed")
        }
    }

    /** The calls that make what all images share. A rehearsal with neutral files has it already. */
    private fun shared() {
        val images = planned.plan.images
        room(sharedHolder, images.first().model, "what ${images.size} images share", SHARED_DEMAND)
        Files.createDirectories(work)
        Files.write(work.resolve("shared.args"), if (directory == null) SHARED_CALL else listOf(NOTHING))
        say("IMAGE SHARED images=${images.size}")
    }

    /** Where `apps` leaves the packages, or the neutral ones of a rehearsal. */
    private val packages: Path get() = directory?.packages ?: module.resolve(APPS)

    /** Waits for room on this host, at most -PimageRoomMinutes. */
    private fun room(holder: String, model: String, what: String, demand: Demand) {
        val room = HostRoom(PoolPlanner(rules.planner), state, runner)
        val end = Instant.now().plus(Duration.ofMinutes(options["imageRoomMinutes"]?.toLongOrNull()?.takeIf { it in 0..60 } ?: 0))
        while (true) {
            val now = host()
            val reason = room.take(holder, model, Instant.now(), now, demand) ?: break
            val seen = "$reason. ${now.diskMib} MiB of disk and ${now.memoryMib} MiB of memory are free before what other jobs there hold, ${demand.diskMib} and ${demand.memoryMib} are needed"
            need(Instant.now() < end, "no room for $what on ${runner.id}: $seen. Free some space there or start the failed jobs of this run again")
            say("IMAGE ROOM waits on ${runner.id}: $seen")
            Thread.sleep(20_000)
        }
    }

    private fun inputs() {
        room(holder, image.model, image.model, IMAGE_DEMAND)
        Files.createDirectories(work)
        // The checkout of a rehearsal has no Git that could say from when its commit is.
        val call = directory?.let { standInImage(planned, image, it, common) } ?: (checkoutImage(planned, image, common) + if (inputs.rehearsal) listOf("-PbuildId=200001010000") else emptyList())
        Files.writeString(work.resolve("began"), "${Instant.now().epochSecond}")
        Files.write(work.resolve("image.args"), call)
        orderCall(image, directory != null)?.let {
            Files.write(work.resolve("order.args"), it)
            Files.writeString(work.resolve("order.version"), image.made.getValue("version"))
        }
        say("IMAGE INPUTS ${image.model} equal to the common part, room on ${runner.id}, ${call[0]}")
    }

    private fun result() {
        val name = image.model
        val left = module.resolve(IMAGES).resolve(name)
        val seen = look(left.resolve(IMAGE_FILE))
        if (directory == null) requirePackages(readCommon(planned, image.abi, common), packages, whole = false)
        val store = ImageStore.of(env)
        val kept = store?.put(left.resolve(IMAGE_FILE), seen, planned.plan.kind, name)
        need(kept != false || planned.plan.kind == Kind.CHECK, "the store has no room for the image of a release")
        val seconds = Files.readString(work.resolve("began")).toLong().let { Instant.now().epochSecond - it }
        val facts = MadeOn(runner.id, run.attempt, seconds, TaskCounts.read(env["LUMEN_TASK_COUNTS"]), when (kept) { null, false -> "not kept"; true -> "store" })
        val table = takeResult(planned, image, inputs.rehearsal, common, left, facts, work.resolve("image-$name"))
        say("IMAGE BUILT $name ${table.all("image", 2).single().joinToString(" ")} by ${table.one("made-by")} on ${runner.id} in $seconds s, ${facts.tasks}, ${facts.kept}")
    }

    /** Only for a rehearsal: the files that the task image would leave, about neutral bytes. */
    private fun standIn() {
        need(inputs.rehearsal, "a stand-in only in a rehearsal")
        if (options["imageOrder"] != null) return standInOrder()
        if (options["imageStage"] != null) return standInStage()
        val place = Files.createDirectories(module.resolve(IMAGES).resolve(image.model))
        val file = place.resolve(IMAGE_FILE)
        Files.writeString(file, "neutral bytes for ${image.model}\n")
        Files.writeString(place.resolve("summary.tsv"), standInAnswer(image, look(file), planned.plan.run.revision, if (directory == null) NEUTRAL_FACTS else emptyMap()))
        Files.writeString(place.resolve("differences.tsv"), "$STAND_IN\n")
    }

    /** The same of the task signOrder: one neutral file for each model. */
    private fun standInOrder() {
        val (order, file) = module.resolve(ORDER) to "neutral file of ${image.model}\n"
        LocalRunner.wipe(order)
        val draft = Files.writeString(Files.createDirectories(order.resolve("objects")).resolve("draft"), file)
        Files.move(draft, draft.resolveSibling(look(draft).sha256))
        Files.writeString(Files.createDirectory(order.resolve(image.model)).resolve("order.tsv"), "neutral order of ${image.model} ${image.made["version"]}\n")
    }

    /** The same of the task releaseStage: it says what it was started with and publishes nothing. The first start of a stage that the file `waits-<stage>` of the releases names waits for a signature. */
    private fun standInStage() {
        val stage = stageName()
        val releases = Path.of(env.getValue("LUMEN_RELEASES"))
        val place = releases.resolve(env.getValue("IMAGES"))
        val waits = Files.deleteIfExists(releases.resolve("waits-$stage"))
        val images = Files.list(place.resolve("images")).use { all -> all.map { "${it.fileName}" }.sorted().toList() }
        say("STAGE $stage ${if (waits) "waits" else "done"}: ${Files.readString(place.resolve(MODELS)).trim().replace(Regex("[\\t\\n]"), " ")}, images ${images.joinToString(" ")}")
        Files.writeString(work.resolve("stage.md"), if (waits) "* waits for the signature\n" else "* done\n")
        if (waits) { Files.writeString(work.resolve("stage.waits"), "neutral\n"); refuse("this stage waits for a signature") }
        Files.deleteIfExists(work.resolve("stage.waits"))
    }

    private fun check() {
        val checked = checkResults(planned, handover.resolve("common"), handover.resolve("results"), handover.resolve("waits"))
        Files.createDirectories(work)
        Table(RESULTS, planned.head + checked.outcomes.models.map { (name, seen) -> listOf("result", name, "${seen.outcome.status}", checked.made[name]?.runner ?: LATER) }).write(work.resolve("results/results.tsv"))
        page(report(planned.plan, checked), report(planned.plan, checked, open = true))
        for ((name, seen) in checked.outcomes.models) say("IMAGE CHECK $name ${seen.outcome.status} ${seen.outcome.reasons.joinToString(", ")}")
        need(checked.waits.size + checked.images.size < planned.plan.images.size || checked.waits.isEmpty(), "${checked.waits.size} of ${planned.plan.images.size} images wait for their signature. The others are done, and nothing goes on before all are")
        need(checked.outcomes.outcome.status == Status.PASS, "not every image of the plan is there and right: ${checked.images.size} of ${planned.plan.images.size}. Nothing goes on from here")
        val file = checked.table.write(work.resolve("accepted/accepted.tsv"))
        for ((name, answer) in checked.answers) Files.copy(answer, file.resolveSibling("$name.tsv"))
        if (planned.plan.kind.goesOut) for (page in listOf("summary.md", "public.md"))
            Files.writeString(work.resolve(page), "\nTo release these images, start `release` in the public repository with the word `${Approval.word(run.id, file)}`.\n", java.nio.file.StandardOpenOption.APPEND)
        say("IMAGE CHECK PASS images=${checked.images.size} published=nothing")
    }

    private fun stageName() = env["LUMEN_STAGE"]?.takeIf { it in Approval.STAGES } ?: refuse("a stage is ${Approval.STAGES.joinToString(", ")}")

    /**
     * The gate of one stage of a release. It asks who has let the stage go, see [Approval], whether these images could go out today, and whether this computer has what the
     * stage needs. Then it marks the approval as used, and releaseStage goes on from here, see release.sh. A refusal has used nothing.
     */
    private fun stage(): List<String> {
        val stage = stageName()
        need(planned.plan.kind.goesOut, "a ${planned.plan.kind.name.lowercase()} build is never released")
        need(run.attempt == 1, "a stage is not repeated: it needs a new approval, start release again")
        val approval = Approval(env)
        val who = approval.by(stage, planned.plan.run.id, accepted)
        val images = readAccepted(planned, accepted)
        today()
        need(stage == Approval.TAKE || env["LUMEN_PUBLISH_TOKEN_FILE"]?.takeIf { it.isNotBlank() }?.let { Files.isRegularFile(Path.of(it)) } == true,
            "publication is not connected: this computer has no LUMEN_PUBLISH_TOKEN_FILE, and nothing goes out")
        val place = Path.of(env["LUMEN_RELEASES"]?.takeIf { it.isNotBlank() } ?: refuse("LUMEN_RELEASES of this runner is not set")).also { need(it.isAbsolute && Files.isDirectory(it, NOFOLLOW_LINKS), "the folder of the releases is missing or linked") }
            .resolve(Approval.word(planned.plan.run.id, accepted))
        if (stage == Approval.TAKE) lay(images, place) else need(Files.isRegularFile(place.resolve(MODELS), NOFOLLOW_LINKS), "the stage ${Approval.TAKE} has left nothing about these images on this computer")
        approval.use(stage, state)
        say("IMAGE APPROVED $stage by $who")
        return listOf("approved by $who", "${images.size} images")
    }

    /** The accepted images as the queue of a release takes them: images/<model>/system.img with the summary.tsv of each. */
    private fun lay(images: Map<String, Accepted>, place: Path) {
        for ((name, one) in images) {
            val to = Files.createDirectories(place.resolve("images").resolve(name))
            // A stage that has waited for a signature finds its images here. They are compared again like new ones.
            val file = to.resolve(IMAGE_FILE)
            if (!Files.exists(file, NOFOLLOW_LINKS) || look(file) != one.image) copyOwn(name, one.image, file)
            val answer = accepted.resolveSibling("$name.tsv")
            need(look(answer).sha256 == one.answer, "the summary of $name is not the accepted one")
            Files.copy(answer, to.resolve("summary.tsv"), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
        Files.writeString(place.resolve(MODELS), planned.plan.images.joinToString("") { "${it.model}\t${it.made.getValue("version")}\n" })
        say("IMAGE STAGE ${images.size} images are the accepted ones")
    }

    /** Copies the image of [name] out of the store and compares the copy. In the store other accounts write, so a file there could be another one a moment after it was compared. */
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
        /** Which models these images are of and their versions, for releaseStage. */
        const val MODELS = "models.tsv"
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
