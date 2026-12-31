// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import com.google.gson.JsonObject
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.lumen.ci.sourcesOf
import org.lumen.imageplan.Planner
import org.lumen.imageplan.approval.APPROVERS
import org.lumen.imageplan.approval.Approver
import org.lumen.imageplan.approval.Asked
import org.lumen.imageplan.approval.Button
import org.lumen.imageplan.approval.Pressed

/** One start for the images: by the form of the private repository, or with [button] by hand in the public one. */
internal data class LocalStart(val form: Map<String, String>, val number: Long, val attempt: Int = 1, val button: Boolean = false)

/** One press of the button release with this [form], in which `images` may be the word of images that are there already. [by] has pressed it. */
internal data class LocalRelease(val form: Map<String, String>, val by: Approver = LocalRunner.OWNER)

/**
 * One stage on a computer of the project, as lumen.sh starts it. [approval] is the number of the public run, which [by] has pressed, in its attempt [again], and [works] says whether its job is at work
 * there. That one has the name [job], or the one that the word of the images gives it, and the run the [title], or the one of a press for these very images. [attempt] is the one of the stage itself, which
 * has only one.
 */
internal data class LocalStage(val images: Long, val stage: String, val approval: Long, val works: Boolean = true, val word: String? = null, val attempt: Int = 1, val job: String? = null, val again: Int = 1, val by: Approver = LocalRunner.OWNER,
    val title: String? = null)

/**
 * Runs image.yml, release.yml and stage.yml without GitHub, by their buttons and by the forms that call them: the same jobs in the same order, the same lines of bash, the same conditions and the
 * same files between the jobs. Every host has a checkout, a temporary directory and a state of its own, so a file that a job does not hand over
 * is missing in the next one. Nothing is sent anywhere.
 *
 * Not the same as on GitHub: the steps that ask git or GitHub, how GitHub picks a host, its limits of time and space, what a fresh runner of GitHub needs, and
 * the actions for the checkout and the artifacts, which are replaced by copies on this disk. Where a public run would start one on the computers of the
 * project, that one runs here at once.
 *
 * [gradle] is a Gradle distribution or, for the quick test, a stand-in for one. [spoil] may damage what was handed over, after each job. Without [inputs] the
 * checkout is the input. With neutral ones the computer with the keys is [neutralSigner], which answers as soon as somebody asks unless [signs] says that nobody has started it,
 * and in the place of releaseStage stands a job that only says what it was started with, see release.sh. For the button of a release that computer answers only what the public run has hung out.
 * [away] are the hosts that lose their contact with GitHub in the middle of a job: their jobs fail, and the next attempt finds other hosts.
 */
internal class LocalRunner(private val source: Path, private val place: Path, private val gradle: Path, private val inputs: Path?, private val parallel: Int,
    private val extra: Map<String, String> = emptyMap(), private val say: (String) -> Unit = {}, private val signs: () -> Boolean = { true }, private val away: (String) -> Boolean = { false },
    private val spoil: (String, Path) -> Unit = { _, _ -> }) {
    class Ran(val results: Map<String, String>, val log: List<String>, val artifacts: Path, val hosts: Map<String, String>)

    private val planner = Planner.load(source.resolve("image-plan"))
    private val neutral = inputs == null || Files.exists(inputs.resolve(NeutralInputs.MARK))
    // The runs here are none of GitHub Actions, wherever this program itself runs: its own test runs there too.
    private val pool = inputs?.let { NeutralInputs(it, emptyMap()).pool.map { host -> host.copy(slots = 1) } } ?: emptyList()
    private val store = Files.createDirectories(place.resolve("store"))
    private val questions = Files.createDirectories(place.resolve("handover"))
    private val releases = Files.createDirectories(place.resolve("releases"))
    private val token = Files.writeString(place.resolve("neutral-token"), "neutral\n")
    private val log = java.util.Collections.synchronizedList(mutableListOf<String>())
    private fun note(line: String) { log += line; say(line) }

    fun start(asked: LocalStart, revision: String): Ran = images(asked, revision).upTo(null)

    /** Whether a button of the public repository has started it, and not a person here. */
    private val LocalStart.byButton get() = !form[ImageForm.APPROVAL].isNullOrEmpty()

    fun images(asked: LocalStart, revision: String): Begun {
        val workflow = Workflow(Files.readString(source.resolve(JOBS)), Workflow.BOTH)
        val id = "run_id" to "${RUN + asked.number}"
        if (asked.button) return workflow.pressed(asked.form).let { Begun(workflow, it, mapOf(id, "event" to mapOf("inputs" to it)), asked.number, asked.attempt, artifacts("${asked.number}"), revision, button = true) }
        val caller = ImageCaller(ImageCaller.forms(source, planner.registry).getValue(FORM.substringAfterLast('/')))
        return Begun(workflow, caller.given(Workflow.pressed(caller.fields, asked.form)), mapOf(id), asked.number, asked.attempt, artifacts("${asked.number}"), revision, answered = !asked.byButton)
    }

    fun start(asked: LocalRelease, revision: String): Ran = release(asked, revision).upTo(null)

    fun release(asked: LocalRelease, revision: String): Begun {
        val number = count("release")
        val workflow = Workflow(Files.readString(source.resolve(RELEASE)), setOf("workflow_dispatch"))
        val given = workflow.pressed(asked.form)
        return Begun(workflow, given, mapOf("run_id" to "${PRESSED + number}", "event" to mapOf("inputs" to given)), number, 1, artifacts("release-$number"), revision, button = true, by = asked.by)
    }

    fun start(asked: LocalStage, revision: String): Ran {
        val number = count("stage")
        val caller = ImageCaller(Files.readString(source.resolve(STAGE_FORM)))
        val form = Workflow.pressed(caller.fields, mapOf("images" to (asked.word ?: word(asked.images)), "stage" to asked.stage, "approval" to "${asked.approval}"))
        val own = if (asked.title != null) asked else artifacts("${asked.images}").resolve("plan/plan.tsv").let { asked.copy(title = titleOf(ImagePlan.read(it, look(it).sha256))) }
        val ran = Begun(Workflow(Files.readString(source.resolve(STAGE))), caller.given(form), mapOf("run_id" to "${STAGES + number}"), number, asked.attempt, artifacts("stage-$number"), revision, stage = own).upTo(null)
        if (ran.results.values.all { it == "success" }) stages += "${asked.stage} ${form["images"]}"
        return ran
    }

    /** The names of the jobs of each run that makes something, as GitHub would list them. */
    private val named = mutableMapOf<Long, Set<String>>()
    /** The runs of the stages that ended well, by the title that GitHub would give them. */
    private val stages = mutableListOf<String>()
    fun word(images: Long) = artifacts("$images").resolve("accepted/accepted.tsv").let { if (Files.exists(it)) Approval.word("${RUN + images}", it) else "${RUN + images}.${"0".repeat(40)}" }
    private fun artifacts(name: String): Path = Files.createDirectories(place.resolve("artifacts-$name"))
    /** The next number of its kind here, also when another runner has begun in the same place. */
    private fun count(kind: String): Long = generateSequence(1L) { it + 1 }.first { Files.notExists(place.resolve("artifacts-$kind-$it")) }

    /** One start that can stand still behind a job, so the jobs of another start can run there. Every job has the whole machine until its end. */
    inner class Begun(private val workflow: Workflow, private val given: Map<String, String>, github: Map<String, Any>, private val number: Long, private var attempt: Int, private val artifacts: Path,
        private val revision: String, private val button: Boolean = false, private val by: Approver = OWNER, private val stage: LocalStage? = null,
        /** A person who has started it goes to the computer with the keys at once. A public run has to hang out first what is asked. */ private val answered: Boolean = false) {
        /** What a public run has reached on the computers of the project, see lumen.sh. */
        private var made: Begun? = null
        /** The word of the images, as the public run hands it on. */
        val reached get() = word
        private var word = given[Button.IMAGES].orEmpty()
        private val done = mutableSetOf<String>()
        private val shown = mutableSetOf<String>()
        private val results = linkedMapOf<String, String>()
        private val outputs = mutableMapOf<String, Map<String, String>>()
        private val hosts = mutableMapOf<String, String>()
        private val github = jsonOf(github + mapOf("sha" to revision, "ref" to "refs/heads/main", "token" to "none"))
        /** What stands above the run of a button. */
        private val above by lazy { Expression.fill("${workflow.top["run-name"]}", Scope(mapOf("inputs" to jsonOf(given)))) }

        init { if (!button) need(given.keys == workflow.inputs.keys, "the form gives something else than the workflow asks for") }

        /** Runs what is left, or only as far as the job [last]. */
        fun upTo(last: String?): Ran {
            for (job in workflow.jobs.filter { it.name !in results }) {
                run(job)
                if (job.name == last) break
            }
            return Ran(results.toMap(), log.toList(), artifacts, hosts.toMap())
        }

        /** Whoever has started the last attempt. */
        private var last = by

        /** What the button "Re-run failed jobs" does when [who] presses it: the good jobs and their artifacts stay, and each failed or skipped one runs again. A runner of GitHub knows nothing of the attempt before. */
        fun again(who: Approver = by): Ran { attempt++; last = who; done.clear(); results.entries.removeIf { it.value != "success" }; return upTo(null) }

        private fun run(job: WorkflowJob) {
            val needs = jsonOf(job.needs.associateWith { mapOf("result" to results.getValue(it), "outputs" to outputs[it].orEmpty()) })
            val states = mapOf("success" to job.needs.all { results[it] == "success" }, "failure" to job.needs.any { results[it] == "failure" }, "always" to true, "cancelled" to false)
            val scope = mapOf("inputs" to jsonOf(given), "needs" to needs, "github" to github.deepCopy().apply { addProperty("run_attempt", "$attempt") })
            if (!Expression.holds(job.condition, Scope(scope, states))) { results[job.name] = "skipped"; note("JOB ${job.name} skipped"); return }
            val rows = job.matrix?.let { rowsOf(com.google.gson.JsonParser.parseString(Expression.fill(it, Scope(scope)))) } ?: listOf(JsonObject())
            need(rows.isNotEmpty(), "job ${job.name} has an empty matrix")
            val title = job.title?.let { Expression.fill(it, Scope(scope)) }
            if (!button && stage == null && title != null) named[number] = named[number].orEmpty() + title
            val labels = Expression.fill(job.runsOn, Scope(scope)).let { if (it.startsWith("[")) com.google.gson.JsonParser.parseString(it).asJsonArray.map { label -> label.asString } else listOf(it) }
            // Whatever a button starts is on a runner of GitHub, and nothing else is there.
            need(button == ("self-hosted" !in labels), "job ${job.name} is on a wrong kind of runner: $labels")
            if (button && job.environment != null) note("JOB ${job.name} behind ${job.environment}: $title")
            val left = rows.toMutableList()
            var good = true
            while (left.isNotEmpty()) {
                val wave = spread(job.name, labels.last(), left)
                val threads = wave.entries.toList().chunked(parallel).flatMap { part ->
                    part.map { (row, host) ->
                        thread {
                            val title = job.name + row.entrySet().joinToString("") { " ${it.value.asString}" }
                            val done = runCatching { if (away(host)) refuse("the runner has lost its contact with GitHub") else Run(job, row, host, scope).outputs() }.onFailure { note("JOB $title ${it.message}") }.getOrNull()
                            synchronized(results) {
                                if (done == null) good = false else outputs[job.name] = done
                                hosts[title] = host
                            }
                            note("JOB $title on $host ${if (done == null) "failure" else "success"}")
                        }
                    }.onEach { it.join() }
                }
                check(threads.size == wave.size)
                left.removeAll(wave.keys)
            }
            results[job.name] = if (good) "success" else "failure"
            spoil(job.name, artifacts)
        }

        /** Which waiting jobs go to which free host now. The hosts are given by the labels, the rule is the one of the pool. A runner of GitHub is a new one for each job. */
        private fun spread(name: String, label: String, rows: List<JsonObject>): Map<JsonObject, String> {
            if (button) return rows.withIndex().associate { (i, row) -> row to "github-$number-$name-${i + rows.size}" }
            if (label != IMAGES && label != COMMON) return mapOf(rows.first() to label)
            if (pool.isEmpty()) return rows.take(3).withIndex().associate { (i, row) -> row to "r_${i + 1}" }
            if (rows.first().get("batch") == null) return rows.zip(pool).associate { (row, host) -> row to host.id }
            // GitHub gives no job to a runner that is not online.
            val online = pool.filterNot { attempt > 1 && away(it.id) }
            val hosts = spread(rows.size, online, IMAGE_DEMAND)
            need(hosts.isNotEmpty(), "no host takes a job: ${online.map { it.refuses(IMAGE_DEMAND) }.distinct()}")
            return rows.zip(hosts).toMap()
        }

        /** One job on one [host]. Its steps come one after the other, as on GitHub: behind a fault only those that ask for it. */
        private inner class Run(private val job: WorkflowJob, row: JsonObject, private val host: String, private val scope: Map<String, com.google.gson.JsonElement>) {
            private val home = Files.createDirectories(place.resolve(host))
            private val checkout = home.resolve("checkout")
            private val temp = home.resolve("temp").also(::wipe)
            private val state = home.resolve("state")
            private val known = scope + mapOf("matrix" to row)
            /** The outputs of the steps so far, by their names in the workflow. */
            private val steps = mutableMapOf<String, Map<String, String>>()
            /** What a step has written into the environment of the later ones. */
            private val later = mutableMapOf<String, String>()
            // Without the names of the runner, which GitHub does not know yet at this place.
            private val common = filled(workflow.top["env"], Scope(scope)) + job.env.mapValues { Expression.fill(it.value, Scope(known)) }

            init {
                for (own in listOf(temp, checkout)) Files.createDirectories(own)
                if (Files.notExists(state)) Files.createDirectories(state).also { if (neutral) Files.createFile(it.resolve(NeutralInputs.MARK)) }
            }

            private fun seen(good: Boolean = true) = Scope(known + mapOf("job" to jsonOf(mapOf("workflow_repository" to ImageCaller.PUBLIC, "workflow_sha" to revision)),
                "runner" to jsonOf(mapOf("temp" to "$temp", "environment" to if (button) "github-hosted" else "self-hosted")), "env" to jsonOf(common), "steps" to jsonOf(steps.mapValues { mapOf("outputs" to it.value) })),
                mapOf("success" to good, "failure" to !good, "always" to true, "cancelled" to false))

            private fun filled(words: Any?, scope: Scope = seen()) = (words as? Map<*, *>).orEmpty().entries.associate { "${it.key}" to Expression.fill("${it.value}", scope) }

            /** The outputs of the job. Anything that goes wrong in it is an exception. */
            fun outputs(): Map<String, String> {
                var failed: String? = null
                for (step in job.steps) try {
                    if (Expression.holds(step["if"] as? String, seen(failed == null))) step(step)
                } catch (stopped: Exception) { if (failed == null) failed = "step \"${step.title}\": ${stopped.message}" }
                failed?.let { refuse(it) }
                return job.outputs.mapValues { Expression.fill(it.value, seen()) }
            }

            private val Map<String, Any>.title get() = (this["name"] ?: this["uses"]) as String

            private fun step(step: Map<String, Any>) {
                val run = step["run"] as? String
                val uses = step["uses"] as? String
                when {
                    step.title in ASK_GITHUB -> Unit
                    step.title in inPlace -> inPlace.getValue(step.title)(step)
                    run != null && "lumen.sh" in run -> project(step, run)
                    uses != null -> action(uses.substringBefore('@'), filled(step["with"]))
                    run != null -> shell(step, run)
                    else -> refuse("the rehearsal has nothing for the step ${step.title}")
                }
            }

            /** What stands in the place of a step that asks GitHub and whose answer the later ones need. */
            private val inPlace: Map<String, (Map<String, Any>) -> Unit> = mapOf(
                "Name the commit" to { step -> steps[step["id"] as String] = mapOf("revision" to revision) },
                "Only a commit of main" to { step -> checkOut(checkout); steps[step["id"] as String] = mapOf("revision" to revision) },
                "Get the sources" to { step -> need(filled(step["env"])["REVISION"] == revision, "the sources of something else"); checkOut(checkout) },
                "Ask the public repository who has pressed the button" to { _ -> later["LUMEN_APPROVAL_PLACE"] = "${answers(Files.createDirectories(temp.resolve("approval")), stage!!, revision, given.getValue("images"))}" },
                "Ask GitHub which run made the images" to { step -> steps[step["id"] as String] = mapOf("cores" to named[given.getValue("images").substringBefore('.').toLong() - RUN].orEmpty().mapNotNull { Regex("store ([0-9a-f]{64})").matchEntire(it)?.groupValues?.get(1) }.singleOrNull().orEmpty()) },
                "Ask whether the stages before were done" to { _ -> for (before in Approval.before(stage!!.stage)) need("$before ${given["images"]}" in stages, "the stage $before was not done for these images") },
                "Lay the tables of main beside the programs" to { _ -> later["LUMEN_TABLES"] = "$checkout" },
                "Get a runner of GitHub ready" to { _ -> later += mapOf("LUMEN_IMAGE_SLOTS" to "4", "LUMEN_IMAGE_RUNNER" to "r_1") },
            )

            /** What a job of a button starts on the computers of the project. */
            private fun project(step: Map<String, Any>, run: String) {
                val own = filled((step["env"] as Map<*, *>).filterValues { "secrets." !in "$it" })
                val words = run.trim().substringAfter("lumen.sh ").replace("\$STEPS", own["STEPS"].orEmpty()).split(' ')
                val (environment, asked) = words.first() to words.drop(1)
                need(environment == job.environment && asked.all { Button.environment(it) == environment }, "the job ${job.name} starts another stage than those of its environment")
                need(by == OWNER && last == OWNER, "nothing was started: only the owner presses this button, or starts its run again")
                val said = follow(asked, own["LUMEN_START"].orEmpty(), job.title?.let { Expression.fill(it, Scope(scope)) } ?: job.name, Files.createDirectories(temp.resolve("lumen")))
                (step["id"] as? String)?.let { steps[it] = said }
            }

            private fun action(name: String, with: Map<String, String>) = when (name) {
                "actions/checkout" -> { need(with["ref"] == revision || with["ref"] == "main" || button && with["ref"] == null, "a checkout of something else"); checkOut(checkout) }
                "actions/upload-artifact" -> upload(checkout, with, artifacts)
                "actions/download-artifact" -> download(with, with["run-id"]?.toLong()?.let { if (it > STAGES) artifacts("stage-${it - STAGES}") else artifacts("${it - RUN}") } ?: artifacts)
                else -> refuse("the rehearsal has nothing for the action $name")
            }

            private fun shell(step: Map<String, Any>, run: String) {
                val said = temp.resolve("said-${steps.size}-${step["id"] ?: "step"}")
                val environment = common + filled(step["env"]) + ofRunner() + mapOf("GITHUB_OUTPUT" to "$said") + later + extra
                fun run() = bash(Expression.fill(run, seen()), checkout, environment, job.minutes)
                try {
                    run()
                    // Between two starts of a job somebody goes to the computer with the keys. Here that is at once.
                    if (inputs != null && "signed.sh" in run && Files.isDirectory(checkout.resolve("image-plan/build/image-run/waits")) && answered && signs()) { neutralSigner(questions); run() }
                } finally {
                    // As on GitHub, a step that fails keeps the outputs that it has written before.
                    (step["id"] as? String)?.let { id -> steps[id] = if (Files.exists(said)) Files.readAllLines(said).associate { it.substringBefore('=') to it.substringAfter('=') } else emptyMap() }
                }
            }

            /** What GitHub, the service of the runner and the person who has set up the computer give to every step. Only the stand-in of a stage gets a place and a token: nobody publishes from a rehearsal. */
            private fun ofRunner(): Map<String, String> =
                (if (inputs == null) mapOf("LUMEN_IMAGE_REHEARSAL" to "yes") else mapOf("LUMEN_IMAGE_INPUTS" to "$inputs", "LUMEN_RELEASES" to "$releases", "LUMEN_PUBLISH_TOKEN_FILE" to "$token")) +
                    (if (button) emptyMap() else mapOf("LUMEN_IMAGE_STORE" to "$store")) +
                    // The neutral signer has answered before a job starts again, or it does not answer at all.
                    mapOf("LUMEN_PATIENCE" to "0", "LUMEN_HANDOVER" to "$questions", "LUMEN_REVISION" to revision, "LUMEN_IMAGE_STATE" to "$state", "LUMEN_IMAGE_RUNNER" to if (host.matches(NeutralInputs.RUNNER)) host else pool.firstOrNull()?.id ?: "r_1",
                        "LUMEN_GRADLE_HOME" to "$gradle", "GITHUB_RUN_ID" to github.get("run_id").asString, "GITHUB_RUN_NUMBER" to "$number", "GITHUB_RUN_ATTEMPT" to "$attempt", "GITHUB_REF" to "refs/heads/main",
                        "GITHUB_ENV" to "${temp.resolve("github-env")}", "GITHUB_STEP_SUMMARY" to "${home.resolve("summary-$number.md")}", "RUNNER_TEMP" to "$temp")
        }

        /** What lumen.sh does without GitHub: each of [wanted] until it has ended well. The answer has `asked` if this run has to hang something out first. [title] is the name of the job. */
        private fun follow(wanted: List<String>, form: String, title: String, kept: Path): Map<String, String> {
            for (step in wanted) {
                if (step in done || step == Button.IMAGES && word.isNotEmpty()) continue
                var failed = 0
                while (true) {
                    val ran = if (step != Button.IMAGES) start(LocalStage(0, step, PRESSED + number, word = word, job = title, again = attempt, title = above), revision) else made?.again() ?: run {
                        val fields = ImageForm.fields(form).mapValues { "${it.value}" } + (ImageForm.APPROVAL to "${PRESSED + number}")
                        images(LocalStart(fields, generateSequence(number + 1) { it + 1 }.first { Files.notExists(place.resolve("artifacts-$it")) }), revision).also { made = it }.upTo(null)
                    }
                    val page = ran.artifacts.resolve("public/public.md").let { if (Files.exists(it)) Files.readString(it) else "" }
                    if (ran.results.values.none { it == "failure" }) {
                        if (step == Button.IMAGES) word = Regex("`([0-9]+\\.[0-9a-f]{40})`").find(page)?.groupValues?.get(1).orEmpty()
                        break
                    }
                    val asked = Regex("asked-[0-9a-f]{64}").find(page)?.value.takeUnless { step == Button.IMAGES && ImageForm.fields(form)["kind"] == Pressed.STORE }
                    if (asked != null && shown.add(asked)) { Files.writeString(kept.resolve("asked.md"), page); return mapOf("asked" to asked) }
                    need(asked == null, "the computer with the keys does not answer $asked")
                    need(++failed < 3 && !Regex("(?m)^### Lumen images: (not started|[a-z-]+ refused)").containsMatchIn(page), "the run on the computers of the project ended with failure")
                }
                done += step
            }
            val models = releases.resolve(word.ifEmpty { "none" }).resolve("models.tsv").let { if (Files.exists(it)) Files.readAllLines(it).joinToString(",") { line -> line.substringBefore('\t') } else "" }
            Files.writeString(kept.resolve("made"), "word=$word\nmodels=$models\n")
            return emptyMap()
        }
    }

    /** The sources anew. Of an earlier job of this host only compiled classes and the memory of Gradle about them stay. */
    private fun checkOut(checkout: Path) {
        val made = checkout.resolve("image-plan/build")
        if (Files.isDirectory(made)) Files.list(made).use { it.toList() }.filter { "${it.fileName}" != "classes" }.forEach(::wipe)
        for (name in sourcesOf(source)) {
            val copy = checkout.resolve(name)
            val bytes = Files.readAllBytes(source.resolve(name))
            if (Files.exists(copy) && Files.readAllBytes(copy).contentEquals(bytes)) continue
            Files.createDirectories(copy.parent)
            Files.write(copy, bytes)
        }
        Files.list(checkout.resolve("image-plan/ci")).use { it.toList() }.filter { "$it".endsWith(".sh") }.forEach { it.toFile().setExecutable(true) }
    }

    private fun upload(checkout: Path, with: Map<String, String>, artifacts: Path) {
        val from = checkout.resolve(with.getValue("path")) // an absolute path stays what it is
        if (Files.notExists(from, NOFOLLOW_LINKS) && with["if-no-files-found"] == "ignore") return
        need(Files.exists(from, NOFOLLOW_LINKS), "there is nothing to hand over as ${with["name"]}")
        val to = artifacts.resolve(with.getValue("name"))
        need(Files.notExists(to) || with["overwrite"] == "true", "an artifact with the name ${with["name"]} is there already")
        wipe(to)
        if (Files.isDirectory(from)) copy(from, to) else { Files.createDirectories(to); Files.copy(from, to.resolve(from.fileName)) }
        // Now everybody can see what this run asks, the computer with the keys too.
        val table = questions.resolve("${with["name"]}${Asked.ENDING}")
        if (Asked.FILE.matches("${table.fileName}") && signs()) neutralSigner(questions, Asked.read("${table.fileName}", Files.readString(table)).questions.keys)
    }

    private fun download(with: Map<String, String>, artifacts: Path) {
        val to = Path.of(with.getValue("path"))
        with["name"]?.let { name -> need(Files.isDirectory(artifacts.resolve(name)), "no artifact with the name $name"); copy(artifacts.resolve(name), to) }
        with["pattern"]?.let { pattern ->
            Files.createDirectories(to)
            // As the action of GitHub does it: one artifact goes into the folder itself.
            Files.list(artifacts).use { it.toList() }.filter { if (pattern.endsWith("*")) "${it.fileName}".startsWith(pattern.dropLast(1)) else "${it.fileName}" == pattern }
                .let { found -> found.forEach { copy(it, if (found.size == 1) to else to.resolve(it.fileName)) } }
        }
    }

    private fun bash(text: String, checkout: Path, env: Map<String, String>, minutes: Int) {
        val file = Files.createTempFile(Path.of(env.getValue("RUNNER_TEMP")), "step-", ".sh")
        Files.writeString(file, text)
        // The options that GitHub uses for shell: bash.
        val builder = ProcessBuilder("/usr/bin/bash", "--noprofile", "--norc", "-eo", "pipefail", "$file").directory(checkout.toFile()).redirectErrorStream(true)
        builder.environment().run { clear(); putAll(mapOf("PATH" to "/usr/bin:/bin", "JAVA_HOME" to System.getProperty("java.home"), "TMPDIR" to env.getValue("RUNNER_TEMP"))); putAll(env) }
        val process = builder.start()
        val guard = Thread { (process.descendants().toList() + process.toHandle()).forEach { it.destroyForcibly() } }
        Runtime.getRuntime().addShutdownHook(guard)
        process.outputStream.close()
        val told = mutableListOf<String>()
        val reader = thread { process.inputStream.bufferedReader().forEachLine { line -> told += line; if (SHOWN.any(line::startsWith)) note("  $line") } }
        if (!process.waitFor(minutes.toLong(), TimeUnit.MINUTES)) guard.run()
        val exit = process.waitFor()
        reader.join()
        Runtime.getRuntime().removeShutdownHook(guard)
        if (exit != 0) note("  the whole answer of this step is in ${Files.write(file.resolveSibling("${file.fileName}.log"), told)}")
        need(exit == 0, "exit $exit, ${(told.lastOrNull { "BLOCKED" in it } ?: told.firstOrNull { it.startsWith("Exception in ") })?.trim()?.take(400) ?: told.takeLast(3).joinToString(" / ").take(400)}")
    }

    companion object {
        /** The only person of a rehearsal who may release. */
        val OWNER = APPROVERS.first()
        private const val PRESSED = 9_700_000L
        /** These steps ask git or GitHub, and here is neither. */
        private val ASK_GITHUB = setOf("Only the main form", "Get the history of main", "Only main of the project", "Only main of the project and whole words", "Only images of a commit of main", "Get the base of the project",
            "Get the programs of an update package", "Make the change that belongs behind a wave", "Ask as a user does what each model is offered now", "Ask GitHub what is out", "Only a commit that main has asked everything", "Wait until main has asked everything")

        /** The title of a press for the images of [plan]. */
        fun titleOf(plan: ImagePlan) = "release ${plan.form}, from main"

        /** What GitHub would answer about the public run that has started a stage. A case may [change] the run. */
        fun answers(place: Path, asked: LocalStage, revision: String, word: String = asked.word!!, change: (JsonObject) -> Unit = {}): Path {
            val public = mapOf("full_name" to ImageCaller.PUBLIC)
            val by = mapOf("login" to asked.by.login, "id" to asked.by.id)
            val run = jsonOf(mapOf("id" to asked.approval, "path" to RELEASE, "event" to "workflow_dispatch", "head_branch" to "main", "head_sha" to revision, "run_attempt" to asked.again, "status" to "in_progress",
                "display_title" to asked.title!!, "repository" to public, "head_repository" to public, "actor" to by, "triggering_actor" to by)).also { it.add("conclusion", com.google.gson.JsonNull.INSTANCE) }.also(change)
            Files.writeString(place.resolve("run.json"), "$run")
            val job = mapOf("name" to (asked.job ?: Button.jobs(asked.stage, null, word).single()), "status" to if (asked.works) "in_progress" else "waiting", "run_attempt" to asked.again, "started_at" to "${Instant.now().minusSeconds(60)}")
            Files.writeString(place.resolve("jobs.json"), "${jsonOf(mapOf("jobs" to listOf(mapOf("name" to "ask", "status" to "completed", "started_at" to "${Instant.now().minusSeconds(90)}"), job)))}")
            Files.writeString(place.resolve("main.json"), """{"status":"ahead","merge_base_commit":{"sha":"$revision"}}""")
            return place
        }
        private const val IMAGES = "lumen-infra"
        private const val COMMON = "lumen-infra-common"
        private const val RUN = 9000L
        private const val STAGES = 9_500_000L
        private val SHOWN = listOf("IMAGE ", "MATRIX STAGE ", "STAGE ", "STORE ", "SIGNATURE_")

        /**
         * Answers every question in [place], or those with these [names], with neutral bytes, in the form of the class Handover of tools/sign. The computer with the keys would sign them. The jobs of a
         * rehearsal run at the same time and there is one such computer, so one answers after the other, and an answer is there as a whole or not at all.
         * A folder with a dot in front is a question that another job is still laying down, and Path.entries of tools/sign leaves it alone too.
         */
        @Synchronized
        fun neutralSigner(place: Path, names: Set<String>? = null) {
            for (folder in Files.list(place).use { it.toList() }.filter { !"${it.fileName}".startsWith(".") && Files.exists(it.resolve("job.tsv")) && Files.notExists(it.resolve("answer.tsv")) && (names == null || "${it.fileName}" in names) }) {
                val order = filesOf(folder.resolve("ask")).keys.single { it.endsWith("/order.tsv") }
                val signed = filesOf(folder.resolve("ask")).filterKeys { it != order }.map { (name, file) ->
                    val to = Files.createDirectories(folder.resolve("answer/objects")).resolve(file.fileName)
                    Files.writeString(to, Files.readString(file) + "signed\n")
                    listOf("system/$name", "${file.fileName}", look(to).sha256, "${Files.size(to)}")
                }
                val table = listOf(listOf("lumen-signed", "1"), listOf("order", look(folder.resolve("ask").resolve(order)).sha256), listOf("path", "unsigned", "signed", "size")) + signed
                Files.writeString(Files.createDirectories(folder.resolve("answer").resolve(order).parent).resolve("order.tsv"), table.joinToString("") { it.joinToString("\t", postfix = "\n") })
                val files = filesOf(folder.resolve("answer")).map { (name, file) -> look(file).let { listOf("file", name, it.sha256, "${it.size}") } }
                val answer = listOf(listOf("lumen-sign-answer", "1"), listOf("job", look(folder.resolve("job.tsv")).sha256)) + files + listOf(listOf("END", "${files.size}"))
                val ready = Files.writeString(folder.resolve(".answer.tsv"), answer.joinToString("") { it.joinToString("\t", postfix = "\n") })
                Files.move(ready, folder.resolve("answer.tsv"), StandardCopyOption.ATOMIC_MOVE)
            }
        }

        fun copy(from: Path, to: Path) = Files.walk(from).use { all -> all.forEach { file -> to.resolve("${from.relativize(file)}").let { if (Files.isDirectory(file)) Files.createDirectories(it) else Files.copy(file, it) } } }

        /** Only below the place of a rehearsal. A link is taken away and not followed. */
        fun wipe(root: Path) {
            if (Files.notExists(root, NOFOLLOW_LINKS)) return
            Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult { Files.delete(file); return FileVisitResult.CONTINUE }
                override fun postVisitDirectory(dir: Path, error: java.io.IOException?): FileVisitResult { error?.let { throw it }; Files.delete(dir); return FileVisitResult.CONTINUE }
            })
        }

        /** The revision of the sources in a run that has no real one. */
        const val REVISION = "0123456789abcdef0123456789abcdef01234567"

        /** A package with one empty [entry], the same bytes each time. */
        fun neutralPackage(file: Path, entry: String): Path {
            Files.createDirectories(file.parent)
            java.util.zip.ZipOutputStream(Files.newOutputStream(file)).use { it.putNextEntry(java.util.zip.ZipEntry(entry).apply { time = 0 }); it.closeEntry() }
            return file
        }

        /** Neutral inputs for [models], each with the name of its base: texts in the places of the packages, bases and layer inputs, and a pool of three hosts. */
        fun neutralInputs(root: Path, models: Map<String, String>, releases: List<String> = emptyList(), disk: Long = 100_000): Path {
            fun put(name: String, text: String) = root.resolve(name).also { Files.createDirectories(it.parent); Files.writeString(it, text) }
            put(NeutralInputs.MARK, "")
            for (base in models.values.distinct()) { put("bases/$base/system.img", "neutral base $base\n"); put("bases/$base/installed-files.json", "[]\n") }
            put("draft", "neutral layer input\n").let { draft -> Files.createDirectories(root.resolve("layer")); Files.move(draft, root.resolve("layer").resolve(look(draft).sha256)) }
            neutralPackage(root.resolve("packages/neutral/Neutral.apk"), "neutral")
            put("models.tsv", (listOf(listOf("model", "base", "base-sha256", "epoch", "uuid", "build", "version")) + models.map { (model, base) ->
                listOf(model, base, look(root.resolve("bases/$base/system.img")).sha256, "1230768000", "00000000-0000-0000-0000-000000000001", "neutral", "1.0.10-beta1")
            }).joinToString("") { it.joinToString("\t", postfix = "\n") })
            put("pool.tsv", "runner\tslots\tmemory-mib\tdisk-mib\n" + (1..3).joinToString("") { "r_$it\t1\t16000\t$disk\n" })
            put("releases.tsv", (listOf("tag\tmodel\tversion\tstate") + releases).joinToString("") { "$it\n" })
            return root
        }
    }
}
