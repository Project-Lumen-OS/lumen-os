// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.imagerun

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import kotlin.system.exitProcess
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.Planner
import org.lumen.imageplan.Target
import org.lumen.tracks.outcomes.Status
import org.lumen.tracks.pool.Demand
import org.lumen.tracks.pool.PoolPlanner
import org.lumen.tracks.pool.ModelStock as PoolPair
import org.lumen.tracks.releasepick.LiveStarts
import org.lumen.tracks.releasepick.ModelStock
import org.lumen.tracks.releasepick.StableVersion

private const val SIGNED = "imagesigned-v1"
private const val RELEASED = "imagereleased-v1"
private const val RESULTS = "imageresults-v1"
private const val NOTHING = ":image-plan:imageNothing"
/** What makes the parts that all images share, and what makes one image. Full names: Gradle searches `:apps` in the root alone. The case calls compares them with the tasks that there are. */
internal val SHARED_CALL = listOf(":fetchInputs", ":image-plan:apps", ":image-plan:gmsProps")
internal const val IMAGE_CALL = ":image-plan:image"
/** Where the task `apps` leaves the packages of all models, below image-plan. */
internal const val APPS = "build/apps/packages"
/** The end of every stage that nobody has connected. It is a refusal and no success, so nothing behind it runs. */
internal const val LATER_STAGE = "not connected yet, it needs its own acceptance"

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
        Rules(planner, recipesOf(module.resolve("layer")), admittedPairs(module.resolve("ci/stable-admitted.tsv"), planner.registry),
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
    private val image by lazy { option("imagePair").let { name -> planned.plan.images.singleOrNull { it.pair.name == name } ?: refuse("this image is not in the plan") } }
    private val common by lazy { handover.resolve("common/common-${image.abi}.tsv") }
    private val accepted by lazy { handover.resolve("accepted/accepted.tsv") }
    private val holder by lazy { "${run.id}.${image.pair.name}" }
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
            for (large in listOf("images", "tmp")) LocalRunner.wipe(module.resolve("build").resolve(large))
            HostRoom(PoolPlanner(rules.planner), state, runner).giveBack(holder)
            say("IMAGE ROOM given back")
        }
        "imageSharedBack" -> {
            HostRoom(PoolPlanner(rules.planner), state, runner).giveBack(sharedHolder)
            say("IMAGE ROOM of the shared part given back")
        }
        "imageCheck" -> check()
        "imageStage" -> told(env["LUMEN_STAGE"].orEmpty().takeIf { it in Approval.STAGES } ?: "stage") { stage() }
        "imageQueueClose" -> queueClose()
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
        // Which images an earlier run has left open is known only there. Any pair stands for them, so that the other fields are asked.
        val raw = env["LUMEN_IMAGE_FORM"] ?: refuse("no form in LUMEN_IMAGE_FORM")
        val form = ImageForm.read(raw, registry) { registry.matrix().take(1).map { it.key } }
        val rows = if (form.repeat != null) emptyList() else form.declared(registry)
        Files.createDirectories(work)
        val commit = env["LUMEN_COMMIT"]?.takeIf { it.matches(Regex("[0-9a-f]{40}")) } ?: refuse("LUMEN_COMMIT is not the full commit that is asked for")
        Files.writeString(work.resolve("outputs.txt"), "form=${ImageForm.handOn(raw, commit)}\n")
        val asked = if (form.repeat != null) "what run ${form.repeat} did not finish" else "${rows.size} images of ${rows.map { it.profile.id }.distinct().size} models"
        say("IMAGE ASK ${form.kind.name.lowercase()} $asked")
        return listOf("${form.kind.name.lowercase()}: $asked", "from commit $commit") + if (form.repeat != null) emptyList() else listOf(rows.joinToString(" ") { it.key.name })
    }

    private fun makePlan() {
        val raw = env["LUMEN_IMAGE_FORM"] ?: refuse("no form in LUMEN_IMAGE_FORM")
        val form = ImageForm.read(raw, rules.planner.registry, ::unfinished)
        val plan = planImages(rules, form, inputs, run)
        val file = plan.table.write(work.resolve("plan/plan.tsv"))
        Files.writeString(work.resolve("outputs.txt"), plan.outputs(look(file).sha256).entries.joinToString("") { "${it.key}=${it.value}\n" })
        page(report(plan, null), report(plan, null, open = true))
        for (one in plan.images) say("IMAGE PLAN ${one.pair.name} ${one.abi} base=${one.base} build=yes beta=\"${one.beta}\" stable=\"${one.stable}\"")
        for ((pair, reason) in plan.left) say("IMAGE LEFT OUT ${pair.name}: $reason")
        for (host in inputs.hosts) say("IMAGE HOST ${host.runner.id} slots=${host.runner.slots} memory=${host.runner.total.memoryMib} disk-free=${host.runner.freeDiskMib} of ${host.runner.total.diskMib} MiB bases=${host.bases.joinToString(",").ifEmpty { "-" }}")
        say("IMAGE PLAN kind=${plan.kind.name.lowercase()} images=${plan.images.size} left=${plan.left.size} slots=${plan.slots} published=nothing")
    }

    /** What the run [id] has planned and not finished. Its records are artifacts of that run, which the workflow has brought here. */
    private fun unfinished(id: Long): List<ModelStock> {
        val former = handover.resolve("former")
        val file = former.resolve("plan/plan.tsv")
        need(Files.isRegularFile(file, NOFOLLOW_LINKS), "run $id has left no plan")
        val plan = ImagePlan.read(file, look(file).sha256)
        need(plan.run.id == "$id" && plan.rehearsal == inputs.rehearsal, "the plan is not the one of run $id")
        val results = former.resolve("results/results.tsv").takeIf(Files::exists)?.let { Table.read(RESULTS, it) }
        val good = results?.all("result", 3).orEmpty().filter { it[1] == "${Status.PASS}" }.map { it[0] }.toSet()
        return plan.images.map { it.pair }.filter { it.name !in good }
    }

    /**
     * The place of these images in the queue of each model, and with it the numbers of the release. Images may be older than their release, so the
     * rules and the known releases of today are asked once more. With [keep] = false nothing is taken, and only a refusal comes out.
     */
    private fun places(keep: Boolean) {
        val plan = planned.plan
        val registry = rules.planner.registry
        val releases = inputs.releases(registry, plan.kind)
        val version = if (plan.version == "auto") null else StableVersion.parse(plan.version)
        val today = inputs.of(plan.kind)
        for (image in plan.images) {
            need(registry.matrix().any { it.key == image.pair }, "${image.pair.name} is not declared any more")
            val form = ImageForm(Choice.Model(image.pair.model), image.pair.stock, plan.kind, null, version)
            val against = rules.answer(registry.plan(image.pair.model, image.pair.stock), form, today, releases).against(plan.kind)
            need(against.isEmpty(), "${image.pair.name} may not go out by the rules of today: ${against.distinct().joinToString(", ")}")
            val closed = image.ways - waysOf(rules.planner, rules.starts, registry.plan(image.pair.model, image.pair.stock))
            need(closed.isEmpty(), "${image.pair.name} may not go out by the rules of today: ${closed.joinToString(" ") { it.name.lowercase() }} is closed")
        }
        for (model in plan.models) {
            val images = plan.images.filter { it.pair.model == model }
            // One release has one place. Which of its stocks Live may show is asked for each of them when the catalogue is made.
            val ways = images.flatMap { it.ways }.toSet()
            val name = if (inputs.rehearsal) null else images.map { it.made.getValue("version") }.distinct().singleOrNull() ?: refuse("registry.toml allows different versions for the stocks of $model")
            val inside = ImageVersion(registry.profiles.getValue(model), name)
            fun next(old: OtaQueue) = old.enqueue(run.number, planned.sha256, plan.kind, version, ways, images.map { it.pair.stock }, releases, inside).also { new ->
                if (Way.LIVE in ways) LiveSync(rules).run(LiveSync.read(state.root.resolve("catalog")), new.foreseen()) { it }
            }
            val queue = if (keep) OtaQueue.change(state, model, ::next) else next(OtaQueue.change(state, model) { it })
            say("IMAGE ${if (keep) "TICKET" else "FORESEEN"} ${queue.shown(run.number)}")
        }
    }

    /** The calls that make what all images share. A rehearsal with neutral files has it already. */
    private fun shared() {
        val images = planned.plan.images
        room(sharedHolder, images.first().pair.run { PoolPair(model, stock) }, "what ${images.size} images share", SHARED_DEMAND)
        Files.createDirectories(work)
        Files.write(work.resolve("shared.args"), if (directory == null) SHARED_CALL else listOf(NOTHING))
        say("IMAGE SHARED images=${images.size}")
    }

    /** Where `apps` leaves the packages, or the neutral ones of a rehearsal. */
    private val packages: Path get() = directory?.packages ?: module.resolve(APPS)

    /** Waits for room on this host, at most -PimageRoomMinutes. */
    private fun room(holder: String, pair: PoolPair, what: String, demand: Demand) {
        val room = HostRoom(PoolPlanner(rules.planner), state, runner)
        val end = Instant.now().plus(Duration.ofMinutes(options["imageRoomMinutes"]?.toLongOrNull()?.takeIf { it in 0..60 } ?: 0))
        while (true) {
            val now = host()
            val reason = room.take(holder, pair, Instant.now(), now, demand) ?: break
            val seen = "$reason. ${now.diskMib} MiB of disk and ${now.memoryMib} MiB of memory are free before what other jobs there hold, ${demand.diskMib} and ${demand.memoryMib} are needed"
            need(Instant.now() < end, "no room for $what on ${runner.id}: $seen. Free some space there or start the failed jobs of this run again")
            say("IMAGE ROOM waits on ${runner.id}: $seen")
            Thread.sleep(20_000)
        }
    }

    private fun inputs() {
        room(holder, PoolPair(image.pair.model, image.pair.stock), image.pair.name, IMAGE_DEMAND)
        Files.createDirectories(work)
        // The checkout of a rehearsal has no Git that could say from when its commit is.
        val call = directory?.let { standInImage(planned, image, it, common) } ?: (checkoutImage(planned, image, common) + if (inputs.rehearsal) listOf("-PbuildId=200001010000") else emptyList())
        Files.writeString(work.resolve("began"), "${Instant.now().epochSecond}")
        Files.write(work.resolve("image.args"), call)
        say("IMAGE INPUTS ${image.pair.name} equal to the common part, room on ${runner.id}, ${call[0]}")
    }

    private fun result() {
        val name = image.pair.name
        val left = module.resolve(IMAGES).resolve(name)
        val seen = look(left.resolve(IMAGE_FILE))
        if (directory == null) requirePackages(readCommon(planned, image.abi, common), packages, whole = false)
        val store = ImageStore.of(env)
        val kept = store?.put(left.resolve(IMAGE_FILE), seen, planned.plan.kind, name)
        need(kept != false || planned.plan.kind == Kind.CHECK, "the store has no room for the image of a release")
        val seconds = Files.readString(work.resolve("began")).toLong().let { Instant.now().epochSecond - it }
        val facts = MadeOn(runner.id, run.attempt, seconds, TaskCounts.read(env["LUMEN_TASK_COUNTS"]), when (kept) { null -> "artifact"; true -> "store"; false -> "not kept" })
        val table = takeResult(planned, image, inputs.rehearsal, common, left, facts, work.resolve("image-$name"))
        say("IMAGE BUILT $name ${table.all("image", 2).single().joinToString(" ")} by ${table.one("made-by")} on ${runner.id} in $seconds s, ${facts.tasks}, ${facts.kept}")
    }

    /** Only for a rehearsal: the files that the task image would leave, about neutral bytes that are the same for all stocks of a model. */
    private fun standIn() {
        need(inputs.rehearsal, "a stand-in only in a rehearsal")
        val place = Files.createDirectories(module.resolve(IMAGES).resolve(image.pair.name))
        val file = place.resolve(IMAGE_FILE)
        Files.writeString(file, "neutral bytes for ${image.pair.model}\n")
        Files.writeString(place.resolve("summary.tsv"), standInAnswer(image, look(file), planned.plan.run.revision, if (directory == null) NEUTRAL_FACTS else emptyMap()))
        Files.writeString(place.resolve("differences.tsv"), "$STAND_IN\n")
    }

    private fun check() {
        val checked = checkResults(planned, handover.resolve("common"), handover.resolve("results"))
        Files.createDirectories(work)
        Table(RESULTS, planned.head + checked.outcomes.models.map { (name, seen) -> listOf("result", name, "${seen.outcome.status}", checked.made[name]?.runner ?: LATER) }).write(work.resolve("results/results.tsv"))
        page(report(planned.plan, checked), report(planned.plan, checked, open = true))
        for ((name, seen) in checked.outcomes.models) say("IMAGE CHECK $name ${seen.outcome.status} ${seen.outcome.reasons.joinToString(", ")}")
        need(checked.outcomes.outcome.status == Status.PASS, "not every image of the plan is there and right: ${checked.images.size} of ${planned.plan.images.size}. Nothing goes on from here")
        requireOneLiveImage(planned.plan, checked.images)
        val file = checked.table.write(work.resolve("accepted/accepted.tsv"))
        if (planned.plan.kind != Kind.CHECK) for (page in listOf("summary.md", "public.md"))
            Files.writeString(work.resolve(page), "\nTo release these images, start `release` in the public repository with the word `${Approval.word(run.id, file)}`.\n", java.nio.file.StandardOpenOption.APPEND)
        say("IMAGE CHECK PASS images=${checked.images.size} published=nothing")
    }

    /**
     * One stage of a release. First it asks who has let it go, see [Approval], and marks that as used. Then it does its own step for all images
     * of the plan. Outside of a rehearsal every step ends with [LATER_STAGE]: nobody has connected one.
     */
    private fun stage(): List<String> {
        val stage = env["LUMEN_STAGE"]?.takeIf { it in Approval.STAGES } ?: refuse("a stage is ${Approval.STAGES.joinToString(", ")}")
        need(planned.plan.kind != Kind.CHECK, "a check build is never released")
        need(run.attempt == 1, "a stage is not repeated: it needs a new approval, start release again")
        val approval = Approval(env)
        val who = approval.by(stage, planned.plan.run.id, accepted)
        readAccepted(planned, accepted)
        approval.use(stage, state)
        say("IMAGE APPROVED $stage by $who")
        return listOf("approved by $who") + when (stage) {
            "sign" -> sign()
            "release" -> release()
            "ota" -> ota()
            else -> planned.plan.models.map(::catalog)
        }
    }

    /**
     * The gate to a signature. It compares the bytes of every image with the accepted ones, asks whether they could go out today, and stops there: there is
     * no key, no program that signs and no way to give it one. In a rehearsal it leaves a record of that name, so the stages behind it can be tried.
     */
    private fun sign(): List<String> {
        val images = readAccepted(planned, accepted)
        for ((name, seen) in images) ownCopy(name, seen) { } // whoever connects the signature signs in here, and only this file
        say("IMAGE SIGN ${images.size} images are the accepted ones")
        places(keep = false)
        need(planned.plan.rehearsal, "signing is $LATER_STAGE: no key is connected, nothing is signed and nothing is published")
        Table(SIGNED, planned.head + listOf(listOf("origin", NeutralInputs.MARK)) + images.map { (name, seen) -> listOf("signed", name, seen.sha256) }).write(work.resolve("signed/signed.tsv"))
        return listOf("${images.size} images signed, rehearsal only")
    }

    /**
     * Copies the image of [name] out of the store into a folder of this job, compares the copy, and gives only that to [use]. In the store other accounts write, so a file
     * there could be another one a moment after it was compared. One image at a time: each takes a gigabyte.
     */
    private fun <T> ownCopy(name: String, seen: Seen, use: (Path) -> T): T {
        val store = ImageStore.of(env) ?: refuse("LUMEN_IMAGE_STORE of this runner is not set")
        need(Files.exists(store.file(seen.sha256), NOFOLLOW_LINKS), "the image of $name is not in the store any more, make it again")
        val own = handover.resolve("own-image").resolve("$name.img")
        LocalRunner.wipe(own.parent)
        Files.createDirectories(own.parent)
        try {
            Files.copy(store.file(seen.sha256), own, NOFOLLOW_LINKS)
            need(look(own) == seen, "the image of $name has another SHA-256 than the accepted one")
            return use(own)
        } finally { LocalRunner.wipe(own.parent) }
    }

    private fun signed(): Map<String, String> {
        val table = Table.read(SIGNED, handover.resolve("signed/signed.tsv")).also(planned::owns)
        need(table.one("origin") == NeutralInputs.MARK && planned.plan.rehearsal, "publication is $LATER_STAGE: nothing is connected that could publish")
        return table.all("signed", 2).associate { it[0] to it[1] }.also { need(it == readAccepted(planned, accepted).mapValues { (_, seen) -> seen.sha256 }, "the signed images are not the accepted ones") }
    }

    /** The files for people. The queue is on this computer, so what could not be offered later is not published first. In a rehearsal it leaves only the record that they would be out. */
    private fun release(): List<String> {
        val images = signed()
        places(keep = false)
        Table(RELEASED, planned.head + listOf(listOf("origin", NeutralInputs.MARK)) + images.map { (name, sha) -> listOf("released", name, sha) }).write(work.resolve("released/released.tsv"))
        return listOf("${images.size} files released, rehearsal only")
    }

    private fun released() = signed().also { made ->
        need(Table.read(RELEASED, handover.resolve("released/released.tsv")).also(planned::owns).all("released", 2).associate { it[0] to it[1] } == made, "the released files are not the signed ones")
    }

    /**
     * Takes a place in the queue of each model, hands the images in and publishes what is first. If that is still an earlier release, the job ends at once: the
     * runner that it would hold is the one on which the earlier one has to go on. When something is refused, a place that led to no publication is given up.
     */
    private fun ota(): List<String> {
        val made = released()
        places(keep = false) // for every model first, because a place that is given up again is gone for these images
        try {
            places(keep = true)
            for (model in planned.plan.models) {
                OtaQueue.change(state, model) { it.ready(run.number, planned.plan.images.filter { image -> image.pair.model == model }.associate { image -> image.pair.stock to made.getValue(image.pair.name) }) }
                serve(model)
            }
        } catch (refused: ImageRefused) { close(); throw refused }
        return planned.plan.models.map { model ->
            val queue = OtaQueue.change(state, model) { it }
            val now = queue.turn(run.number)
            val first = queue.first()?.number
            need(now != Turn.STARTED, "start ${run.number} was published with an unknown result: a person has to look before anything is repeated")
            "${queue.shown(run.number)}${if (now == Turn.READY) ", it goes out after start $first without another button" else ""}".also { if (now == Turn.READY) say("IMAGE OTA $it") }
        }
    }

    /**
     * Publishes the first form of the queue of [model] if it is ready, then the next one, until one is first that is not. Every job
     * that ends a form calls this, so a form that was ready too early is not forgotten. Says whether something went out. Whoever connects
     * a real publication has to keep the signed files of a form that is ready on this host too: here only their SHA-256 are kept.
     */
    private fun serve(model: String): Boolean {
        var some = false
        while (true) {
            var next: Ticket? = null
            val queue = OtaQueue.change(state, model) { old ->
                next = old.first()?.takeIf { old.turn(it.number) == Turn.READY }
                need(next == null || inputs.rehearsal, "publication is $LATER_STAGE: nothing is connected that could publish")
                next?.let { old.start(it.number) } ?: old
            }
            val now = next ?: return some
            // The confirmation is read back from the place of publication. Here that place is a directory of the rehearsal.
            val made = queue.made(now.number)
            val receipt = Table("publication-v1", listOf(listOf("origin", NeutralInputs.MARK), listOf("tag", queue.tag(now))) + made.map { (stock, image) -> listOf("image", stock, image) })
            val file = receipt.write(state.root.resolve("publications/${queue.tag(now)}.tsv"))
            say("IMAGE OTA ${OtaQueue.change(state, model) { it.confirm(now.number, look(file).sha256, made) }.shown(now.number)} rehearsal only")
            some = true
        }
    }

    private fun catalog(model: String): String {
        released()
        need(planned.plan.rehearsal, "the catalogue of Lumen Live is $LATER_STAGE: no real catalogue is connected")
        val now = OtaQueue.change(state, model) { it }.turn(run.number)
        if (now == Turn.READY) return "the catalogue of $model stays as it is, start ${run.number} is not published yet".also { say("IMAGE CATALOG $it") }
        need(now == Turn.CONFIRMED, "no confirmed publication of $model in this run, the catalogue stays as it is")
        return bring(model)
    }

    private fun bring(model: String): String {
        val queue = OtaQueue.change(state, model) { it }
        return state.locked("catalog") { place ->
            val result = LiveSync(rules).run(LiveSync.read(place), queue) { LiveSync.write(place, it) }
            "$model ${result.steps.map { it.javaClass.simpleName }} open=${result.open} rehearsal only".also { say("IMAGE CATALOG $it") }
        }
    }

    /** A place that led to no publication is given up, and the release behind it goes on here. */
    private fun close() {
        val open = planned.plan.models.mapNotNull { model ->
            fun OtaQueue.has() = tickets.any { it.number == run.number } // a form that was refused has no place everywhere
            runCatching {
                OtaQueue.change(state, model) { if (it.has()) it.close(run.number) else it }.let { if (it.has()) say("IMAGE CLOSE ${it.shown(run.number)}") }
                if (serve(model)) bring(model)
            }.exceptionOrNull()?.let { "$model ${it.message}" }
        }
        need(open.isEmpty(), open.joinToString("; ") { it.replace("BLOCKED: ", "") })
    }

    /** For a person who has looked: start NUMBER of this model has published nothing. What waits behind it goes on here. */
    private fun queueClose() {
        val number = option("imageTicket").toLongOrNull() ?: refuse("-PimageTicket is the number of a start")
        need(options["imageLooked"] == "nothing-published", "-PimageLooked=nothing-published says that a person has looked")
        val model = option("imageModel")
        say("IMAGE CLOSE ${OtaQueue.change(state, model) { it.close(number, looked = true) }.shown(number)}")
        if (serve(model)) bring(model)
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
