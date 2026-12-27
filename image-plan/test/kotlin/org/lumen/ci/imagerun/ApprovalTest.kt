// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import org.junit.jupiter.api.Test
import org.lumen.imageplan.Planner
import org.lumen.imageplan.approval.Approver
import org.lumen.imageplan.approval.Asked
import org.lumen.imageplan.approval.Button
import org.lumen.imageplan.digest
import org.lumen.imageplan.imageanswers.ImageFiles

/** One job after the other on one host, as a runner starts them: [real] with the checkout as the input, or with the neutral files of a rehearsal. */
internal class OneHost(private val ground: Ground, name: String, var real: Boolean, val target: String = "g0111") {
    val root = ground.place(name)
    val given = LocalRunner.neutralInputs(Files.createDirectory(root.resolve("inputs")), mapOf(target to "arm64"))
    val state: Path = Files.createDirectory(root.resolve("state"))
    val hand: Path = Files.createDirectory(root.resolve("handover"))
    val images: Path = Files.createDirectory(root.resolve("images"))
    val said = mutableListOf<String>()
    var approval = 0
    private var planner: Planner? = null
    /** The version that the registry allows for the real images here. */
    var version = "1.0.10-beta1"
    var free = NEUTRAL_HOST
    var plan = ""
    val planned get() = Planned(ImagePlan.read(hand.resolve("plan/plan.tsv"), plan), plan)

    init { if (!real) Files.createFile(state.resolve(NeutralInputs.MARK)) }

    /** What this computer gives its jobs. */
    private val own get() = if (real) ground.checkoutEnv(given, emptyList()) else mapOf("LUMEN_IMAGE_INPUTS" to "$given")
    private val allowed get() = ground.allowing(target, "$version neutral")
    /** One more release that went out. */
    fun known(row: String) = given.resolve("releases.tsv").let { Files.writeString(it, Files.readString(it) + row + "\n") }

    /** Takes an image of these bytes for each model of the plan as accepted, and gives the first one. */
    fun accept(): Pair<Path, Seen> {
        val files = planned.plan.images.map { Files.writeString(root.resolve("accepted-${it.model}.img"), "x") }
        val answers = planned.plan.images.map { Files.writeString(Files.createDirectories(hand.resolve("accepted")).resolve("${it.model}.tsv"), "neutral answer of ${it.model}\n") }
        Table("imageaccepted-v1", planned.head + planned.plan.images.mapIndexed { i, it -> listOf("image", it.model, look(files[i]).sha256, "${look(files[i]).size}", look(answers[i]).sha256) }).write(hand.resolve("accepted/accepted.tsv"))
        return files.first() to look(files.first())
    }
    val releases: Path = Files.createDirectory(root.resolve("releases"))
    val handover: Path = Files.createDirectory(root.resolve("questions"))
    /** Where somebody has put the token that may publish. Nobody has. */
    var token: Path? = null

    fun job(command: String, vararg options: Pair<String, String>, form: String = "", number: Int = 1, more: Map<String, String> = emptyMap()) {
        val env = more + own + mapOf("LUMEN_IMAGE_STORE" to "$images", "LUMEN_IMAGE_STATE" to "$state", "LUMEN_IMAGE_RUNNER" to "r_1", "LUMEN_IMAGE_HANDOVER" to "$hand", "LUMEN_IMAGE_FORM" to form, "LUMEN_IMAGE_PLAN" to plan,
            "GITHUB_RUN_ID" to "77", "GITHUB_RUN_NUMBER" to "$number", "GITHUB_RUN_ATTEMPT" to "1", "LUMEN_REVISION" to REVISION)
        ImageJob(ground.module, root.resolve("work"), options.toMap(), env, { said += it }, models = { planner ?: ground.allowing(target) }, host = { free }).run(command)
    }

    /** One stage with a new approval of the owner, the one of this [approval], or none. */
    fun stage(stage: String, approval: Int = this.approval + 1, approved: Boolean = true, word: String = Approval.word("77", hand.resolve("accepted/accepted.tsv")), command: String = "imageStage") {
        this.approval = approval
        val answers = LocalRunner.answers(Files.createDirectories(root.resolve("approval")), LocalStage(1, stage, approval.toLong(), approved), REVISION, word)
        job(command, more = mapOf("LUMEN_STAGE" to stage, "LUMEN_HANDOVER" to "$handover", "LUMEN_APPROVAL" to "$approval", "LUMEN_APPROVAL_PLACE" to "$answers", "LUMEN_RELEASES" to "$releases", "LUMEN_PUBLISH_TOKEN_FILE" to "${token ?: ""}"))
    }

    /** From here on the model of this host allows its [version]. Until then it allows none, whatever the real one allows today. */
    fun allow() { planner = allowed }
    /**
     * The plan of a form, with which the later jobs go on. They get the digest that the job names in outputs.txt, as the workflow gives it to them. For
     * a real image the plan is made as the job makes it, with a model that allows [version]: what the real one allows is no part of a case.
     */
    fun start(form: String, number: Int = 1) {
        LocalRunner.wipe(hand.resolve("plan"))
        if (real) allowed.let { by ->
            val recipes = recipesOf(ground.registry)
            plan = look(planImages(Rules(by, recipes, emptySet(), ground.starts), ground.read(form), CheckoutInputs(own, by.registry, recipes), Run("77", number.toLong(), 1, REVISION)).table.write(hand.resolve("plan/plan.tsv"))).sha256
        } else {
            job("imagePlan", form = form, number = number)
            LocalRunner.copy(root.resolve("work/plan"), hand.resolve("plan"))
            plan = Files.readAllLines(root.resolve("work/outputs.txt")).single { it.startsWith("plan=") }.substringAfter('=')
        }
    }
}

/** Who has let what go: the approvals of the owner, the questions to the computer with the keys, and the gates before a stage. */
internal class ApprovalTest : Ground() {
    /** What GitHub has to say about the public run before a stage goes on, each way with its refusal. */
    @Test fun approvals() {
        val accepted = Files.writeString(work.resolve("approved.tsv"), "neutral\n")
        val word = Approval.word("9001", accepted)
        check(word.matches(Button.word) && "release $word".length < 70) { "GitHub may cut the title: $word" }
        val people = listOf(LocalRunner.OWNER, Approver("Second", 2))
        fun plan(approval: Long?) = ImagePlan(run, Kind.BETA, "auto", true, 1, "0".repeat(64), emptyList(), emptyMap(), approval)
        var number = 0
        fun by(env: Map<String, String> = emptyMap(), stage: String = "take", approved: Boolean = true, now: Instant = Instant.now(), job: String? = null, by: Long? = null, damage: (Path) -> Unit = {}, change: (com.google.gson.JsonObject) -> Unit = {}): String {
            val answers = LocalRunner.answers(place("approval-${number++}"), LocalStage(1, stage, 7, approved, job = job), REVISION, word, change).also(damage)
            return Approval(mapOf("LUMEN_APPROVAL" to "7", "LUMEN_APPROVAL_PLACE" to "$answers") + env, people) { now }.by(stage, plan(by), accepted)
        }
        fun set(name: String, value: Any) = { run: com.google.gson.JsonObject -> run.add(name, com.google.gson.Gson().toJsonTree(value)) }
        fun answer(name: String, text: String) = { place: Path -> Files.writeString(place.resolve(name), text); Unit }
        fun replaced(name: String, old: String, new: String) = { place: Path -> place.resolve(name).let { file -> Files.readString(file).let { check(old in it) { it }; Files.writeString(file, it.replace(old, new)) } }; Unit }
        fun review(login: String, state: String = "approved", place: String = "lumen-build", id: Long = if (login == LocalRunner.OWNER.login) LocalRunner.OWNER.id else 2) = """{"state":"$state","environments":[{"name":"$place"}],"user":{"login":"$login","id":$id}}"""
        same(Button.STAGES.map { by(stage = it) }.toSet(), setOf(LocalRunner.OWNER.login))
        same(by(damage = answer("reviews.json", "[${review("SECOND")}]")), "Second")
        // The run that has made the images is known by them. Any other one has to name them, and for a publication every one has to.
        same(by(job = "build $REVISION", by = 7), LocalRunner.OWNER.login)
        for ((made, stage) in listOf(8L to "take", null to "take", 7L to "release")) refused("so the approval is for something else") { by(stage = stage, job = if (stage == "take") "build $REVISION" else "publish $REVISION", by = made) }
        refused("GitHub has answered about another run") { by(mapOf("LUMEN_APPROVAL" to "8")) }
        refused("nobody has asked GitHub") { by(mapOf("LUMEN_APPROVAL_PLACE" to "")) }
        refused("is not at work: waiting") { by(approved = false) }
        val fork = mapOf("full_name" to "somebody/lumen-os")
        for ((name, value, reason) in listOf<Triple<String, Any, String>>(Triple("repository", fork, "from another repository"), Triple("head_repository", fork, "from another repository"),
            Triple("path", ".github/workflows/image.yml", "of another workflow"), Triple("event", "push", "not started by hand on main"), Triple("head_branch", "other", "not started by hand on main"),
            Triple("run_attempt", 0, "which attempt"), Triple("conclusion", "cancelled", "has ended with cancelled"), Triple("conclusion", "success", "has ended with success"), Triple("conclusion", "failure", "has ended with failure"),
            Triple("head_sha", "main", "names no commit"))) refused(reason) { by(change = set(name, value)) }
        // The job that was let go has these very images in its name and is at work.
        for ((old, new, reason) in listOf(Triple("build $word", "build 9001.${"0".repeat(40)}", "something else"), Triple("build $word", "build $word and more", "something else"), Triple("build $word", "publish $word", "something else"),
            Triple("in_progress", "completed", "is not at work: completed"), Triple("in_progress", "queued", "is not at work: queued"))) refused(reason) { by(damage = replaced("jobs.json", old, new)) }
        refused("began more than 24 hours ago") { by(now = Instant.now().plus(Duration.ofHours(25))) }
        refused("began more than 24 hours ago") { by(now = Instant.now().minus(Duration.ofHours(1))) } // a clock that is far behind
        refused("does not say when its job began") { by(damage = replaced("jobs.json", "\"started_at\"", "\"begun\"")) }
        for (text in listOf("""{"status":"diverged","merge_base_commit":{"sha":"$REVISION"}}""", """{"status":"ahead","merge_base_commit":{"sha":"${REVISION.reversed()}"}}""", """{"message":"Not Found"}""", "[]"))
            refused("its commit is not on main") { by(damage = answer("main.json", text)) }
        for (reviews in listOf("[]", "[${review(LocalRunner.OWNER.login, place = "lumen-release")}]", """{"message":"Not Found"}""")) refused("nobody has approved lumen-build") { by(damage = answer("reviews.json", reviews)) }
        refused("nobody has approved lumen-release") { by(stage = "ota", damage = answer("reviews.json", "[${review(LocalRunner.OWNER.login)}]")) } // the build alone publishes nothing
        refused("lumen-build was refused") { by(damage = answer("reviews.json", "[${review(LocalRunner.OWNER.login)},${review(LocalRunner.OWNER.login, "rejected")}]")) }
        for (other in listOf(review("somebody", id = 9), review(LocalRunner.OWNER.login, id = 9), review("somebody", id = LocalRunner.OWNER.id))) refused("approved by nobody who may do that") { by(damage = answer("reviews.json", "[$other]")) }
        refused("cannot be read: run.json") { by(damage = answer("run.json", "<html>")) }
        for (name in listOf("reviews.json", "jobs.json", "main.json")) refused("cannot be read: $name") { by(damage = { Files.delete(it.resolve(name)) }) }
        // Once for each stage, and once more when the owner was asked again. Another stage of the same run has an approval of its own.
        val state = HostState(place("approval-state").also { Files.createFile(it.resolve(NeutralInputs.MARK)) }, inputs("approval-inputs", mapOf("g0111" to "arm64")))
        fun of(run: String, again: Int = 1) = Approval(mapOf("LUMEN_APPROVAL" to run, "LUMEN_APPROVAL_PLACE" to "${LocalRunner.answers(place("approval-${number++}"), LocalStage(1, "take", run.toLongOrNull() ?: 0, again = again), REVISION, word)}"))
        of("7").use("take", state); of("7").use("release", state); of("8").use("take", state); of("7", 2).use("take", state)
        refused("this approval of lumen-build was used already for the stage take") { of("7").use("take", state) }
        refused("LUMEN_APPROVAL is the number of a run") { of("../7").use("take", state) }
        // Given back it is good once more, and nobody gives back what was not taken.
        of("7").back("take", state)
        of("7").use("take", state)
        refused("this approval of lumen-release was not in use for the stage ota") { of("7").back("ota", state) }
        // What may stand on a public page.
        same(publicText("made on r_12, for ur_1\n"), "made on a computer, for ur_1\n")
        for (secret in listOf("see /home" + "/me/x", "at 192.168" + ".8.1")) check(publicText("one\n$secret\n").let { secret !in it && "It is in the private run" in it })
    }

    /** The table of all questions of one run: its name is its digest, so whoever changes one of them has another table. And what the builds see of the computer that answers. */
    @Test fun questions() {
        val sha256 = listOf("one", "two").map { digest(it) }
        val asked = sha256.associateBy { "files-g0111-${it.take(16)}" }
        val table = Asked(7, REVISION, null, Button.IMAGES, asked)
        same(Asked.read("${table.name}.tsv", table.text).run { listOf(approval, commit, images, stage, questions) }, listOf(7L, REVISION, null, "images", asked.toSortedMap()))
        val word = "9001.${"ab".repeat(20)}"
        same(Asked.read(Asked(7, REVISION, word, "take", asked).name + ".tsv", Asked(7, REVISION, word, "take", asked).text).images, word)
        fun wrong(block: () -> Any?) = check(runCatching(block).exceptionOrNull() is IllegalArgumentException) { "accepted" }
        for ((old, new) in listOf("approval\t7" to "approval\t8", sha256[0] to sha256[1], "END\t2" to "END\t1", "stage\timages" to "stage\ttake", "lumen-asked\t1" to "lumen-asked\t2")) wrong { Asked.read("${table.name}.tsv", table.text.replace(old, new).also { check(it != table.text) }) }
        for (short in listOf(table.text.dropLast(1), "", table.text.lines().take(4).joinToString("\n"))) wrong { Asked.read("${table.name}.tsv", short) }
        for (made in listOf({ Asked(0, REVISION, null, "images", asked) }, { Asked(7, "main", null, "images", asked) }, { Asked(7, REVISION, null, "take", asked) }, { Asked(7, REVISION, word, "images", asked) }, { Asked(7, REVISION, word, "sign", asked) },
            { Asked(7, REVISION, null, "images", emptyMap()) }, { Asked(7, REVISION, null, "images", mapOf("files-g0111-${"0".repeat(16)}" to sha256[0])) })) wrong(made)

        val folder = place("questions")
        val now = Instant.now()
        val questions = Questions(mapOf("LUMEN_HANDOVER" to "$folder")) { now }
        check(questions.lay(table).let { "as `${table.name}`" in it && "It has never looked here by itself" in it })
        same(Files.readString(folder.resolve("${table.name}.tsv")), table.text)
        val seen = Files.createFile(folder.resolve(Questions.SEEN))
        fun after(minutes: Long): String { Files.setLastModifiedTime(seen, java.nio.file.attribute.FileTime.from(now.minus(Duration.ofMinutes(minutes)))); return questions.lay(table).substringAfter("answered. ") }
        same(listOf(1L, 40, 300).map(::after), listOf("It is at work and looks every minute.", "It has not looked here for 40 minutes: is it on?", "It has not looked here for 5 hours: is it on?"))
        same(Files.list(folder).use { it.count() }, 2L) // laid down once, and no draft is left
        // When one of them is answered, the other one is no new question. Another run or stage asks for itself.
        val left = asked.entries.first().toPair().let { mapOf(it) }
        check("as `${table.name}`" in questions.lay(Asked(7, REVISION, null, Button.IMAGES, left)))
        for (other in listOf(Asked(8, REVISION, null, Button.IMAGES, left), Asked(7, REVISION, word, "take", left))) check("as `${other.name}`" in questions.lay(other))
        same(Files.list(folder).use { it.count() }, 4L)
        for (env in listOf(emptyMap(), mapOf("LUMEN_HANDOVER" to "${folder.resolve("nothing")}"))) refused("this runner names no LUMEN_HANDOVER") { Questions(env) }
        val waits = Files.writeString(work.resolve("waits-g0111"), asked.entries.joinToString("") { "${it.key}\t${it.value}\n" })
        same(Questions.read(listOf(waits)), asked)
        refused("a file about the questions is damaged") { Questions.read(listOf(Files.writeString(waits, "1.0.10-beta1\n"))) }
    }

    @Test fun gates() {
        val beta = form("g0111", "beta")
        val host = OneHost(this, "gates-real", real = true)
        refused("g0111: its model.toml gives the image the version") { host.job("imagePlan", form = beta) } // a model without a candidate
        host.start(beta)
        refused("missing or linked file accepted.tsv") { host.stage("take", word = "9.${"0".repeat(40)}") }
        val (file, image) = host.accept()
        // Without an approval nobody even learns whether the images are right.
        for (stage in Button.STAGES) refused("is not at work: waiting") { host.stage(stage, approved = false) }
        // Images may be older than their release. What the model allows today counts.
        refused("g0111 may not go out by the rules of today: its model.toml gives the image the version") { host.stage("take") }
        host.allow()
        refused("the image of g0111 is not in the store any more") { host.stage("take") }
        check(ImageStore(host.images, 1).put(file, image, Kind.BETA, "g0111"))
        val refused = host.approval
        // The button was pressed for Lumen OS Live alone, and the table of the next releases has an update for this model.
        OneHost(this, "gates-way", real = true).run {
            start(form("g0111", "beta", "live"))
            allow()
            accept().let { (one, digest) -> ImageStore(images, 1).put(one, digest, Kind.BETA, "g0111") }
            refused("g0111 goes out as ota by $WAVE, and this run was started for live") { stage("take") }
        }
        host.stage("take", approval = refused) // whatever was refused has not used the approval up
        same(host.said.takeLast(2), listOf("IMAGE STAGE 1 images are the accepted ones", "IMAGE APPROVED take by ${LocalRunner.OWNER.login}"))
        refused("this approval of lumen-build was used already") { host.stage("take", approval = refused) }
        // Its programs miss a signature. The approval is good once more, and what they ask is on the page with its name.
        val question = digest("neutral").let { "sums-g0111-${it.take(16)}\t$it" }
        Files.writeString(host.root.resolve("work/stage.waits"), "$question\n")
        host.stage("take", approval = refused, command = "imageStageBack")
        val asked = Files.list(host.handover).use { it.toList() }.single().let { Asked.read("${it.fileName}", Files.readString(it)) }
        same(listOf(asked.approval, asked.commit, asked.images, asked.stage, asked.questions.entries.single().toPair()), listOf(refused.toLong(), REVISION, Approval.word("77", host.hand.resolve("accepted/accepted.tsv")), "take", question.split('\t').let { it[0] to it[1] }))
        check(listOf("summary.md", "public.md").all { asked.name in Files.readString(host.root.resolve("work/$it")) })
        Files.delete(host.root.resolve("work/stage.waits"))
        host.stage("take", approval = refused)
        refused("was not in use for the stage release") { host.stage("release", command = "imageStageBack") }
        val laid = host.releases.resolve(Approval.word("77", host.hand.resolve("accepted/accepted.tsv")))
        same(filesOf(laid).mapValues { Files.readString(it.value) }, mapOf("images/g0111/summary.tsv" to "neutral answer of g0111\n", "images/g0111/${ImageFiles.IMAGE}" to "x", "models.tsv" to "g0111\t1.0.10-beta1\n"))
        // Nothing goes out from a computer that nobody has connected, however good the approval is, and the approval stays unused.
        for (stage in Button.STAGES.drop(1)) refused("publication is not connected: this computer has no LUMEN_PUBLISH_TOKEN_FILE, and nothing goes out") { host.stage(stage) }
        check("### Lumen images: live-catalogue refused\nBLOCKED: publication is not connected" in Files.readString(host.root.resolve("work/public.md")))
        host.token = Files.writeString(host.root.resolve("token"), "neutral\n")
        host.stage("release", approval = host.approval)
        // The stage behind it finds its own release out by now. A newer one speaks against it, whoever has published that.
        host.known(release("x50-1.0.10-beta1", "g0111"))
        host.stage("ota")
        host.known(release("x50-1.0.10-beta2", "g0111"))
        refused("may not go out by the rules of today: the model.toml of g0111 allows 1.0.10-beta1, and its next beta is 1.0.10-beta3") { host.stage("live-catalogue") }
        // What somebody has changed since is found: in the folder of the release it is put right, in the store and beside the record it is refused.
        val again = OneHost(this, "gates-again", real = true)
        again.start(beta)
        again.allow()
        refused("the stage take has left nothing about these images on this computer") { again.accept(); again.token = host.token; again.stage("release") }
        ImageStore(again.images, 1).put(file, image, Kind.BETA, "g0111")
        again.stage("take")
        val there = Files.list(again.releases).use { it.toList() }.single().resolve("images/g0111/${ImageFiles.IMAGE}")
        Files.writeString(there, "y")
        again.stage("take")
        same(Files.readString(there), "x")
        Files.writeString(again.hand.resolve("accepted/g0111.tsv"), "another answer\n")
        refused("the summary of g0111 is not the accepted one") { again.stage("take") }
        // A model whose first releases had smaller codes: the beta after the last of them has the code of its image, by the rule of today.
        val late = OneHost(this, "gates-late", real = true, "g0082")
        late.version = "1.0.11-beta2"
        late.known(release("z9x-1.0.11-beta1", "g0082"))
        late.start(form("g0082", "beta"))
        // After the last beta of an x.y.z the form names the next one, and the model.toml has to allow it.
        val raised = OneHost(this, "gates-raised", real = true)
        raised.version = "1.1.1-beta1"
        raised.known(release("x50-1.1.0-beta49", "g0111"))
        refused("g0111: 1.1.0-beta50 has no code: a beta goes to 49 and a candidate to 48. Name a higher number in the field version of the form, such as 1.1.1") { raised.start(beta) }
        refused("its model.toml gives the image the version 1.1.1-beta1, not a beta of 1.1.2") { raised.start(form("g0111", "beta", version = "1.1.2")) }
        raised.start(form("g0111", "beta", version = "1.1.1"))
        refused("a stand-in only in a rehearsal") { host.job("imageStandIn", "imageModels" to "g0111") }

        // A plan of a rehearsal on a real runner, and a real plan on one with neutral inputs.
        for (real in listOf(true, false)) {
            val mixed = OneHost(this, "gates-mixed-$real", real)
            mixed.start(beta)
            mixed.state.resolve(NeutralInputs.MARK).let { if (real) Files.createFile(it) else Files.delete(it) }
            mixed.real = !real
            for (job in listOf("imageStage", "imageCheck")) refused("the plan and this runner are not both for a rehearsal or both real") { mixed.job(job, more = mapOf("LUMEN_STAGE" to "take")) }
            refused("the plan and this runner are not both") { mixed.job("imageInputs", "imageModels" to "g0111", "imageBatch" to "1") }
        }
        // What is known today counts, not what the plan knew.
        val list = OneHost(this, "gates-releases", real = false)
        list.start(beta)
        list.accept().let { (file, seen) -> ImageStore(list.images, 1).put(file, seen, Kind.BETA, "g0111") }
        list.stage("take")
        for (tag in listOf("x50-1.0.10-beta2", "x50-1.0.10")) list.known(release(tag, "g0111"))
        refused("may not go out by the rules of today: Stable 1.0.10 is known, and a beta after it needs a higher number") { list.stage("take") }
    }
}
