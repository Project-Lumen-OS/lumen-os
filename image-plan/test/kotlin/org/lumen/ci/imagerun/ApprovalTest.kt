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
    /** The tables of main beside the programs. What the real one says today is no part of a case. */
    private val tables: Path = Files.createDirectories(root.resolve("tables/image-plan"))
    /** The word of the table of the next releases about the model of this host. */
    fun next(word: String) { Files.writeString(Files.createDirectories(tables.resolveSibling(WAVE).parent).resolve("wave.tsv"), "$target\t-\t-\t$version\tota\t1\t$word\n") }
    init { next("press") }


    fun job(command: String, vararg options: Pair<String, String>, form: String = "", number: Int = 1, more: Map<String, String> = emptyMap()) {
        val env = more + own + mapOf("LUMEN_IMAGE_STORE" to "$images", "LUMEN_IMAGE_STATE" to "$state", "LUMEN_IMAGE_RUNNER" to "r_1", "LUMEN_IMAGE_HANDOVER" to "$hand", "LUMEN_IMAGE_FORM" to form, "LUMEN_IMAGE_PLAN" to plan,
            "GITHUB_RUN_ID" to "77", "GITHUB_RUN_NUMBER" to "$number", "GITHUB_RUN_ATTEMPT" to "1", "LUMEN_REVISION" to REVISION)
        ImageJob(ground.module, root.resolve("work"), options.toMap(), env, { said += it }, tables, models = { planner ?: ground.allowing(target) }, host = { free }).run(command)
    }

    /** One stage of a new press of the owner, or of that with the number [approval]. [works] says whether its job is at work, [by] whether it was the owner, and [title] what for. The runs of [ended] are over. */
    fun stage(stage: String, approval: Int = this.approval + 1, works: Boolean = true, by: Approver = LocalRunner.OWNER, word: String = Approval.word("77", hand.resolve("accepted/accepted.tsv")), command: String = "imageStage",
              title: String = LocalRunner.titleOf(planned.plan), ended: List<Int> = emptyList()) {
        this.approval = approval
        val answers = LocalRunner.answers(Files.createDirectories(root.resolve("approval")), LocalStage(1, stage, approval.toLong(), works, by = by, title = title), REVISION, word)
        Files.write(answers.resolve("ended"), ended.map { "$it" })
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
            plan = look(planImages(Rules(by, recipes, ground.starts), ground.read(form), CheckoutInputs(own, by.registry, recipes), Run("77", number.toLong(), 1, REVISION)).table.write(hand.resolve("plan/plan.tsv"))).sha256
        } else {
            job("imagePlan", form = form, number = number)
            LocalRunner.copy(root.resolve("work/plan"), hand.resolve("plan"))
            plan = Files.readAllLines(root.resolve("work/outputs.txt")).single { it.startsWith("plan=") }.substringAfter('=')
        }
    }
}

/** Whose press opens what: the run of the button, the questions to the computer with the keys, and the gates before a stage. */
internal class ApprovalTest : Ground() {
    /** What GitHub has to say about the public run before a stage goes on, each way with its refusal. */
    @Test fun presses() {
        val accepted = Files.writeString(work.resolve("approved.tsv"), "neutral\n")
        val word = Approval.word("9001", accepted)
        check(word.matches(Button.word) && "live-catalogue $word".length < 80) { "GitHub may cut the title of a stage: $word" }
        val people = listOf(LocalRunner.OWNER, Approver("Second", 2))
        fun plan(approval: Long?) = ImagePlan(run, Kind.BETA, "auto", true, 1, "0".repeat(64), emptyList(), emptyMap(), approval, setOf("g0111", "family-titan"))
        var number = 0
        fun by(env: Map<String, String> = emptyMap(), stage: String = "take", works: Boolean = true, now: Instant = Instant.now(), job: String? = null, by: Long? = null, again: Int = 1, who: Approver = LocalRunner.OWNER, title: String = "release beta g0111 family-titan, delivery as_allowed, version auto, from main",
               damage: (Path) -> Unit = {}, change: (com.google.gson.JsonObject) -> Unit = {}): String {
            val answers = LocalRunner.answers(place("approval-${number++}"), LocalStage(1, stage, 7, works, job = job, again = again, by = who, title = title), REVISION, word, change).also(damage)
            return Approval(mapOf("LUMEN_APPROVAL" to "7", "LUMEN_APPROVAL_PLACE" to "$answers") + env, people) { now }.by(stage, plan(by), accepted)
        }
        fun set(name: String, value: Any) = { run: com.google.gson.JsonObject -> run.add(name, com.google.gson.Gson().toJsonTree(value)) }
        fun answer(name: String, text: String) = { place: Path -> Files.writeString(place.resolve(name), text); Unit }
        fun replaced(name: String, old: String, new: String) = { place: Path -> place.resolve(name).let { file -> Files.readString(file).let { check(old in it) { it }; Files.writeString(file, it.replace(old, new)) } }; Unit }
        // One press opens every stage, also when the owner has started the run again himself.
        same(Button.STAGES.flatMap { listOf(by(stage = it), by(stage = it, again = 2)) }.toSet(), setOf(LocalRunner.OWNER.login))
        same(by(who = Approver("SECOND", 2)), "Second")
        // GitHub names whoever has pressed and whoever has started it again. Both have to be the owner, by his number and his login.
        val (owner, second) = people.map { mapOf("login" to it.login, "id" to it.id) }
        val others = listOf(mapOf("login" to "somebody", "id" to 9), owner + ("id" to 9), owner + ("login" to "somebody"), mapOf("login" to "github-actions[bot]", "id" to 41898282))
        for ((key, what) in listOf("actor" to "started", "triggering_actor" to "started again")) {
            for (other in others) refused("it was $what by ${other["login"]}, who may not release") { by(change = set(key, other)) }
            for (none in listOf<Any>(emptyMap<String, Any>(), "", mapOf("login" to ""))) refused("it was $what by nobody that GitHub names") { by(change = set(key, none)) }
            refused("it was $what by nobody that GitHub names") { by(change = { it.remove(key) }) }
            refused("started by one person and started again by another one") { by(change = set(key, second)) }
        }
        // The run that has made the images is known by them. Any other one has to name them, and for a publication every one has to.
        same(by(job = "build $REVISION", by = 7), LocalRunner.OWNER.login)
        for ((made, stage) in listOf(8L to "take", null to "take", 7L to "release")) refused("so it was pressed for something else") { by(stage = stage, job = if (stage == "take") "build $REVISION" else "publish $REVISION", by = made) }
        // Whoever has the token of lumen.sh can start the form over there himself, with the number of a good press. Its images go no further if the form was another one.
        by(title = "release beta family-titan,  g0111, delivery as_allowed, version auto, from $word") // the same words
        for (other in listOf("beta g0111, delivery as_allowed, version auto", "beta all, delivery as_allowed, version auto", "stable g0111 family-titan, delivery as_allowed, version auto", "beta g0111 family-titan, delivery live, version auto", "beta g0111 family-titan, delivery as_allowed, version 1.0.11"))
            refused("these images were made for \"beta g0111 family-titan, delivery as_allowed, version auto\", and run 7 of the button was pressed for \"$other\"") { by(title = "release $other, from main") }
        for (other in listOf("release $word", "release everything", "check g0111, from main")) refused("its title is no form of the button: $other") { by(title = other) }
        refused("GitHub has answered about another run") { by(mapOf("LUMEN_APPROVAL" to "8")) }
        refused("LUMEN_APPROVAL is the number of a run") { by(mapOf("LUMEN_APPROVAL" to "../7")) }
        refused("nobody has asked GitHub") { by(mapOf("LUMEN_APPROVAL_PLACE" to "")) }
        refused("is not at work: waiting") { by(works = false) }
        val fork = mapOf("full_name" to "somebody/lumen-os")
        for ((name, value, reason) in listOf<Triple<String, Any, String>>(Triple("repository", fork, "from another repository"), Triple("head_repository", fork, "from another repository"),
            Triple("path", ".github/workflows/image.yml", "of another workflow"), Triple("event", "push", "not started by hand on main"), Triple("event", "schedule", "not started by hand on main"),
            Triple("event", "pull_request", "not started by hand on main"), Triple("event", "repository_dispatch", "not started by hand on main"), Triple("head_branch", "other", "not started by hand on main"),
            Triple("run_attempt", 0, "which attempt"), Triple("conclusion", "cancelled", "has ended with cancelled"), Triple("conclusion", "success", "has ended with success"), Triple("conclusion", "failure", "has ended with failure"),
            Triple("head_sha", "main", "names no commit"))) refused(reason) { by(change = set(name, value)) }
        // Its job has these very images in its name and is at work, in the attempt that the run is at.
        for ((old, new, reason) in listOf(Triple("build $word", "build 9001.${"0".repeat(40)}", "something else"), Triple("build $word", "build $word and more", "something else"), Triple("build $word", "publish $word", "something else"),
            Triple("in_progress", "completed", "is not at work: completed"), Triple("in_progress", "queued", "is not at work: queued"))) refused(reason) { by(damage = replaced("jobs.json", old, new)) }
        for (attempt in listOf("1", "3", "null")) refused("is of another attempt than the run, which is at 2") { by(again = 2, damage = replaced("jobs.json", "\"run_attempt\":2", "\"run_attempt\":$attempt")) }
        refused("began more than 24 hours ago") { by(now = Instant.now().plus(Duration.ofHours(25))) }
        refused("began more than 24 hours ago") { by(now = Instant.now().minus(Duration.ofHours(1))) } // a clock that is far behind
        refused("does not say when its job began") { by(damage = replaced("jobs.json", "\"started_at\"", "\"begun\"")) }
        for (text in listOf("""{"status":"diverged","merge_base_commit":{"sha":"$REVISION"}}""", """{"status":"ahead","merge_base_commit":{"sha":"${REVISION.reversed()}"}}""", """{"message":"Not Found"}""", "[]"))
            refused("its commit is not on main") { by(damage = answer("main.json", text)) }
        refused("cannot be read: run.json") { by(damage = answer("run.json", "<html>")) }
        for (name in listOf("jobs.json", "main.json")) refused("cannot be read: $name") { by(damage = { Files.delete(it.resolve(name)) }) }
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
        // Without a press of the owner nobody even learns whether the images are right.
        for (stage in Button.STAGES) {
            refused("is not at work: waiting") { host.stage(stage, works = false) }
            refused("it was started by somebody, who may not release") { host.stage(stage, by = Approver("somebody", 9)) }
        }
        // Images may be older than their release. What the model allows today counts.
        refused("g0111 may not go out by the rules of today: its model.toml gives the image the version") { host.stage("take") }
        host.allow()
        refused("the image of g0111 is not in the store any more") { host.stage("take") }
        check(ImageStore(host.images, 1).put(file, image, Kind.BETA, "g0111"))
        val pressed = host.approval
        // Somebody holds the model back since the images were made.
        host.next("open")
        refused("g0111 may not go out by the rules of today: held back with the word open in $WAVE") { host.stage("take", approval = pressed) }
        // The first job of the button says it before it waits for anything. A trial goes nowhere.
        fun ask(form: String) = host.job("imageAsk", form = form, more = mapOf("LUMEN_COMMIT" to REVISION))
        refused("refused as beta: g0111: held back with the word open in $WAVE") { ask(beta) }
        ask(form("g0111", "trial"))
        host.next("press")
        ask(beta)
        same(host.said.last(), "IMAGE ASK beta 1 images")
        // Of many models the others go out, and it says what is left out and why.
        ask(form("choose", "beta", models = "family-x50-ultra family-titan"))
        check(Files.readString(host.root.resolve("work/summary.md")).let { "* g0111\n" in it && Regex("\\* left out: h0061, .*its model\\.toml gives the image the version").containsMatchIn(it) }) { Files.readString(host.root.resolve("work/summary.md")) }
        // Images that are made already are not made, so only the words are read.
        ask(beta.dropLast(1) + ""","images":"9001.${"0".repeat(40)}"}""")
        same(Files.readString(host.root.resolve("work/outputs.txt")), "")
        refused("unknown model or family") { ask(form("g9999", "beta").dropLast(1) + ""","images":"9001.${"0".repeat(40)}"}""") }
        // A version that is out already is refused there too, and not behind the wait on our computers.
        OneHost(this, "gates-out", real = true).run {
            allow()
            known(release("x50-1.0.10-beta1", "g0111"))
            refused("refused as beta: g0111: the model.toml of g0111 allows 1.0.10-beta1, and its next beta is 1.0.10-beta2") { job("imageAsk", form = beta, more = mapOf("LUMEN_COMMIT" to REVISION)) }
            // So is a release that finds no room on the first computer, before anything is made. What an earlier one has left there counts as free.
            val small = OneHost(this@ApprovalTest, "gates-room", real = true).also { it.allow(); it.free = NEUTRAL_HOST.copy(diskMib = 19_000) }
            refused("no room for a release of 1 images: the first computer needs 19232 MiB of disk for it and has 19000, ") { small.job("imagePlan", form = beta) }
            small.job("imagePlan", form = form("g0111", "trial"))
            Files.writeString(small.handover.resolve("releases-mib"), "300\n")
            small.job("imagePlan", form = beta, more = mapOf("LUMEN_HANDOVER" to "${small.handover}"))
        }
        // The button was pressed for Lumen OS Live alone, and the table of the next releases has an update for this model.
        OneHost(this, "gates-way", real = true).run {
            start(form("g0111", "beta", "live"))
            allow()
            accept().let { (one, digest) -> ImageStore(images, 1).put(one, digest, Kind.BETA, "g0111") }
            refused("g0111 goes out as ota by $WAVE, and this run was started for live") { stage("take") }
            refused("these images were made for \"beta g0111, delivery live, version auto\"") { stage("take", title = "release beta g0111, delivery as_allowed, version auto, from main") }
        }
        host.stage("take", approval = pressed) // whatever was refused before
        same(host.said.takeLast(2), listOf("IMAGE STAGE 1 images are the accepted ones", "IMAGE STAGE take pressed by ${LocalRunner.OWNER.login}"))
        // Its programs miss a signature, and what they ask is on the page with its name.
        val question = digest("neutral").let { "sums-g0111-${it.take(16)}\t$it" }
        Files.writeString(host.root.resolve("work/stage.waits"), "$question\n")
        host.stage("take", approval = pressed, command = "imageStageAsk")
        val asked = Files.list(host.handover).use { it.toList() }.single().let { Asked.read("${it.fileName}", Files.readString(it)) }
        same(listOf(asked.approval, asked.commit, asked.images, asked.stage, asked.questions.entries.single().toPair()), listOf(pressed.toLong(), REVISION, Approval.word("77", host.hand.resolve("accepted/accepted.tsv")), "take", question.split('\t').let { it[0] to it[1] }))
        check(listOf("summary.md", "public.md").all { asked.name in Files.readString(host.root.resolve("work/$it")) })
        Files.delete(host.root.resolve("work/stage.waits"))
        // The same press opens the stage again: when the signature is there, and after a computer that has died in the middle of it.
        host.stage("take", approval = pressed)
        same(Files.exists(host.state.resolve("approvals")), false) // nothing is kept about it here
        val laid = host.releases.resolve(Approval.word("77", host.hand.resolve("accepted/accepted.tsv")))
        same(filesOf(laid).mapValues { Files.readString(it.value) }, mapOf("images/g0111/summary.tsv" to "neutral answer of g0111\n", "images/g0111/${ImageFiles.IMAGE}" to "x", "models.tsv" to "g0111\t1.0.10-beta1\n", "press" to "$pressed\n"))
        // The work of a press that has ended without a publication gives its room to this one, before its images come.
        val before = host.releases.resolve("76.${"0".repeat(40)}").also { old -> Files.writeString(Files.createDirectories(old.resolve("work/g0111")).resolve("kit"), "x"); Files.writeString(old.resolve("press"), "5\n"); Files.writeString(old.resolve("models.tsv"), "g0111\t1.0.10-beta1\n") }
        for ((ended, there) in listOf(emptyList<Int>() to true, listOf(5) to false)) { host.stage("take", approval = pressed, ended = ended); same(Files.exists(before.resolve("work/g0111")), there) }
        LocalRunner.wipe(before)
        // Nothing goes out from a computer that nobody has connected, whoever has pressed.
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
