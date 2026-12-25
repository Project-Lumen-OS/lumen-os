// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.imagerun

import com.google.gson.JsonObject
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.attribute.BasicFileAttributes
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.lumen.ci.sourcesOf
import org.lumen.imageplan.Planner
import org.lumen.tracks.form.FlatJson
import org.lumen.tracks.imageanswers.AnswerRow
import org.lumen.tracks.pool.Demand
import org.lumen.tracks.pool.Job
import org.lumen.tracks.pool.Mode
import org.lumen.tracks.pool.ModelStock
import org.lumen.tracks.pool.Origin
import org.lumen.tracks.pool.PoolInventory
import org.lumen.tracks.pool.PoolPlanner
import org.lumen.tracks.pool.Runner
import org.lumen.tracks.pool.Snapshot

/** One start for the images: by the form of the private repository, or with [button] by hand in the public one. */
internal data class LocalStart(val form: Map<String, String>, val number: Long, val attempt: Int = 1, val button: Boolean = false)

/** One press of the button release for the images of start [images], beginning with the stage [from]. [approved] are the stages that the owner lets go when he is asked. */
internal data class LocalRelease(val images: Long, val approved: Collection<String> = Approval.STAGES, val from: String = Approval.STAGES.first(), val word: String? = null)

/** One stage on a computer of the project, as release.yml or a person starts it. [approval] is the number of the public run, and [approved] says whether this stage was let go there. */
internal data class LocalStage(val images: Long, val stage: String, val approval: Long, val approved: Boolean = true, val word: String? = null, val attempt: Int = 1)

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
 * and in the place of stage.py stands a program that only says what it was started with.
 */
internal class LocalRunner(private val source: Path, private val place: Path, private val gradle: Path, private val inputs: Path?, private val parallel: Int,
    private val extra: Map<String, String> = emptyMap(), private val say: (String) -> Unit = {}, private val signs: () -> Boolean = { true }, private val spoil: (String, Path) -> Unit = { _, _ -> }) {
    class Ran(val results: Map<String, String>, val log: List<String>, val artifacts: Path, val hosts: Map<String, String>)

    private val planner = Planner.load(source.resolve("image-plan/registry.toml"))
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

    fun images(asked: LocalStart, revision: String): Begun {
        val workflow = Workflow(Files.readString(source.resolve(JOBS)), Workflow.BOTH)
        val id = "run_id" to "${RUN + asked.number}"
        if (asked.button) return workflow.pressed(asked.form).let { Begun(workflow, it, mapOf(id, "event" to mapOf("inputs" to it)), asked.number, asked.attempt, artifacts("${asked.number}"), revision, button = true) }
        val caller = ImageCaller(ImageCaller.forms(source, planner.registry).getValue(FORM.substringAfterLast('/')))
        return Begun(workflow, caller.given(Workflow.pressed(caller.fields, asked.form)), mapOf(id), asked.number, asked.attempt, artifacts("${asked.number}"), revision)
    }

    fun start(asked: LocalRelease, revision: String): Ran {
        val number = count("release")
        val workflow = Workflow(Files.readString(source.resolve(RELEASE)), setOf("workflow_dispatch"))
        val given = workflow.pressed(mapOf("images" to (asked.word ?: word(asked.images)), "from" to asked.from))
        return Begun(workflow, given, mapOf("run_id" to "${PRESSED + number}"), number, 1, artifacts("release-$number"), revision, button = true, approved = asked.approved.map(Approval::environment).toSet()).upTo(null)
    }

    fun start(asked: LocalStage, revision: String): Ran {
        val number = count("stage")
        val caller = ImageCaller(Files.readString(source.resolve(STAGE_FORM)))
        val form = Workflow.pressed(caller.fields, mapOf("images" to (asked.word ?: word(asked.images)), "stage" to asked.stage, "approval" to "${asked.approval}"))
        val ran = Begun(Workflow(Files.readString(source.resolve(STAGE))), caller.given(form), mapOf("run_id" to "${STAGES + number}"), number, asked.attempt, artifacts("stage-$number"), revision, stage = asked).upTo(null)
        if (ran.results.values.all { it == "success" }) stages += "${asked.stage} ${form["images"]}"
        return ran
    }

    /** The runs of the stages that ended well, by the title that GitHub would give them. */
    private val stages = mutableListOf<String>()
    private fun word(images: Long) = artifacts("$images").resolve("accepted/accepted.tsv").let { if (Files.exists(it)) Approval.word("${RUN + images}", it) else "${RUN + images}.${"0".repeat(40)}" }
    private fun artifacts(name: String): Path = Files.createDirectories(place.resolve("artifacts-$name"))
    /** The next number of its kind here, also when another runner has begun in the same place. */
    private fun count(kind: String): Long = generateSequence(1L) { it + 1 }.first { Files.notExists(place.resolve("artifacts-$kind-$it")) }

    /** One start that can stand still behind a job, so the jobs of another start can run there. Every job has the whole machine until its end. */
    inner class Begun(private val workflow: Workflow, private val given: Map<String, String>, github: Map<String, Any>, private val number: Long, private val attempt: Int, private val artifacts: Path,
        private val revision: String, private val button: Boolean = false, private val approved: Set<String> = setOf("lumen-build"), private val stage: LocalStage? = null) {
        private val results = linkedMapOf<String, String>()
        private val outputs = mutableMapOf<String, Map<String, String>>()
        private val hosts = mutableMapOf<String, String>()
        private val github = jsonOf(github + mapOf("sha" to revision, "ref" to "refs/heads/main", "token" to "none"))

        init { if (!button) need(given.keys == workflow.inputs.keys, "the form gives something else than the workflow asks for") }

        /** Runs what is left, or only as far as the job [last]. */
        fun upTo(last: String?): Ran {
            for (job in workflow.jobs.filter { it.name !in results }) {
                run(job)
                if (job.name == last) break
            }
            return Ran(results.toMap(), log.toList(), artifacts, hosts.toMap())
        }

        /** What the button "Re-run failed jobs" does: the good jobs and their artifacts stay, and each failed or skipped one runs again. */
        fun again(): Ran { results.entries.removeIf { it.value != "success" }; return upTo(null) }

        private fun run(job: WorkflowJob) {
            val needs = jsonOf(job.needs.associateWith { mapOf("result" to results.getValue(it), "outputs" to outputs[it].orEmpty()) })
            val states = mapOf("success" to job.needs.all { results[it] == "success" }, "failure" to job.needs.any { results[it] == "failure" }, "always" to true, "cancelled" to false)
            val scope = mapOf("inputs" to jsonOf(given), "needs" to needs, "github" to github)
            if (!Expression.holds(job.condition, Scope(scope, states))) { results[job.name] = "skipped"; note("JOB ${job.name} skipped"); return }
            val rows = job.matrix?.let { rowsOf(com.google.gson.JsonParser.parseString(Expression.fill(it, Scope(scope)))) } ?: listOf(JsonObject())
            need(rows.isNotEmpty(), "job ${job.name} has an empty matrix")
            val labels = Expression.fill(job.runsOn, Scope(scope)).let { if (it.startsWith("[")) com.google.gson.JsonParser.parseString(it).asJsonArray.map { label -> label.asString } else listOf(it) }
            // Whatever a button starts is on a runner of GitHub, and nothing else is there.
            need(button == ("self-hosted" !in labels), "job ${job.name} is on a wrong kind of runner: $labels")
            if (button && job.environment != null && job.environment !in approved) { results[job.name] = "failure"; note("JOB ${job.name} waits for the approval of ${job.environment}, nobody gave it"); return }
            val left = rows.toMutableList()
            var good = true
            while (left.isNotEmpty()) {
                val wave = spread(job.name, labels.last(), left)
                val threads = wave.entries.toList().chunked(parallel).flatMap { part ->
                    part.map { (row, host) ->
                        thread {
                            val title = job.name + row.entrySet().joinToString("") { " ${it.value.asString}" }
                            val done = runCatching { one(job, row, host, scope) }.onFailure { note("JOB $title ${it.message}") }.getOrNull()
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
            if (rows.first().get("pair") == null) return rows.zip(pool).associate { (row, host) -> row to host.id }
            val jobs = rows.mapIndexed { i, row ->
                val pair = row.get("pair").asString
                Job("j_$i", ModelStock(pair.substringBefore('-'), pair.substringAfter('-')), Mode.LOCAL_IMAGE, Instant.EPOCH, -i, IMAGE_DEMAND, requiresTrustedRunner = true)
            }
            val seen = PoolPlanner(planner).place(Snapshot(Origin.INTERNAL, Instant.EPOCH, jobs, PoolInventory.validated(pool)))
            need(seen.assignments.isNotEmpty(), "no host takes a job: ${seen.blocked.map { it.reason }.distinct()}")
            return seen.assignments.associate { rows[it.jobId.removePrefix("j_").toInt()] to it.runnerId }
        }

        /** The outputs of the job. Anything that goes wrong in it is an exception. */
        private fun one(job: WorkflowJob, row: JsonObject, host: String, scope: Map<String, com.google.gson.JsonElement>): Map<String, String> {
            val home = Files.createDirectories(place.resolve(host))
            val (checkout, temp, state) = listOf("checkout", "temp", "state").map { home.resolve(it) }
            wipe(temp)
            for (own in listOf(temp, checkout)) Files.createDirectories(own)
            if (Files.notExists(state)) Files.createDirectories(state).also { if (neutral) Files.createFile(it.resolve(NeutralInputs.MARK)) }
            val known = scope + mapOf("matrix" to row)
            val steps = mutableMapOf<String, Map<String, String>>()
            val called = jsonOf(mapOf("workflow_repository" to ImageCaller.PUBLIC, "workflow_sha" to revision))
            // Without the names of the runner, which GitHub does not know yet at this place.
            val common = (workflow.top["env"] as? Map<*, *>).orEmpty().entries.associate { "${it.key}" to Expression.fill("${it.value}", Scope(scope)) } + job.env.mapValues { Expression.fill(it.value, Scope(known)) }
            val runner = jsonOf(mapOf("temp" to "$temp", "environment" to if (button) "github-hosted" else "self-hosted"))
            fun seen(good: Boolean) = Scope(known + mapOf("job" to called, "runner" to runner, "env" to jsonOf(common), "steps" to jsonOf(steps.mapValues { mapOf("outputs" to it.value) })),
                mapOf("success" to good, "failure" to !good, "always" to true, "cancelled" to false))
            val later = mutableMapOf<String, String>()
            var failed: String? = null
            for (step in job.steps) {
                val name = (step["name"] ?: step["uses"]) as String
                try {
                    if (!Expression.holds(step["if"] as? String, seen(failed == null))) continue
                    val with = (step["with"] as? Map<*, *>).orEmpty().entries.associate { "${it.key}" to Expression.fill("${it.value}", seen(true)) }
                    val uses = step["uses"] as? String
                    when {
                        // These ask git or GitHub, and here is neither.
                        name in listOf("Only the main form", "Only a commit of main", "Only main of the project", "Only main of the project and one whole word", "Only images of a commit of main", "Ask GitHub which run made the images", "Get the base of the project", "Ask GitHub what is out") -> Unit
                        name == "Name the commit" -> steps[step["id"] as String] = mapOf("revision" to revision)
                        name == "Ask the public repository about the approval" -> later["LUMEN_APPROVAL_PLACE"] = "${answers(Files.createDirectories(temp.resolve("approval")), stage!!, revision, given.getValue("images"))}"
                        name == "Ask whether the stages before were done" -> for (before in Approval.before(stage!!.stage)) need("$before ${given["images"]}" in stages, "the stage $before was not done for these images")
                        name == "Start it on the computers of the project and show its report" -> startImages(FlatJson(Expression.fill((step["env"] as Map<*, *>)["LUMEN_START"] as String, seen(true))).parse().mapValues { "${it.value}" })
                        name == "Start the stage on the computers of the project" -> Regex("lumen\\.sh stage\\.yml (\\S+) .*stage=(\\S+)").find("${step["run"]}")!!.destructured.let { (environment, stage) ->
                            need(environment == job.environment && environment == Approval.environment(stage), "the job ${job.name} starts another stage than the one that was approved")
                            goesOn(start(LocalStage(0, stage, PRESSED + number, word = given.getValue("images")), revision))
                        }
                        name == "Get a runner of GitHub ready" -> later += mapOf("LUMEN_IMAGE_SLOTS" to "4", "LUMEN_IMAGE_RUNNER" to "r_1")
                        uses?.startsWith("actions/checkout@") == true -> { need(with["ref"] == revision || with["ref"] == "main" || button && with["ref"] == null, "a checkout of something else"); checkOut(checkout) }
                        uses?.startsWith("actions/upload-artifact@") == true -> upload(checkout, with, artifacts)
                        uses?.startsWith("actions/download-artifact@") == true -> download(with, with["run-id"]?.let { id -> id.toLong().let { if (it > STAGES) artifacts("stage-${it - STAGES}") else artifacts("${it - RUN}") } } ?: artifacts)
                        step["run"] != null -> {
                            val said = temp.resolve("said-${steps.size}-${step["id"] ?: "step"}")
                            val own = (step["env"] as? Map<*, *>).orEmpty().entries.associate { "${it.key}" to Expression.fill("${it.value}", seen(true)) }
                            val whole = common + own + listOfNotNull(inputs?.let { "LUMEN_IMAGE_INPUTS" to "$it" } ?: ("LUMEN_IMAGE_REHEARSAL" to "yes"), if (button) null else "LUMEN_IMAGE_STORE" to "$store", "LUMEN_HANDOVER" to "$questions", "GITHUB_ENV" to "${temp.resolve("github-env")}") +
                                // Only the neutral stage.py gets a place and a token: nobody publishes from a rehearsal.
                                (if (inputs == null) emptyMap() else mapOf("LUMEN_RELEASES" to "$releases", "LUMEN_PUBLISH_TOKEN_FILE" to "$token")) +
                                mapOf("GITHUB_RUN_ID" to github.get("run_id").asString, "GITHUB_RUN_NUMBER" to "$number", "GITHUB_RUN_ATTEMPT" to "$attempt", "LUMEN_REVISION" to revision, "GITHUB_REF" to "refs/heads/main",
                                    "GITHUB_OUTPUT" to "$said", "GITHUB_STEP_SUMMARY" to "${home.resolve("summary-$number.md")}", "RUNNER_TEMP" to "$temp", "LUMEN_IMAGE_STATE" to "$state",
                                    "LUMEN_IMAGE_RUNNER" to if (host.matches(NeutralInputs.RUNNER)) host else pool.firstOrNull()?.id ?: "r_1", "LUMEN_GRADLE_HOME" to "$gradle") + later + extra
                            fun run() = bash(Expression.fill(step["run"] as String, seen(true)), checkout, whole, job.minutes)
                            try {
                                // Between two starts of a job somebody goes to the computer with the keys. Here that is at once.
                                if (inputs != null && "signed.sh" in "${step["run"]}" && signs()) runCatching(::run).onFailure { neutralSigner(questions); run() } else run()
                            } finally {
                                // As on GitHub, a step that fails keeps the outputs that it has written before.
                                (step["id"] as? String)?.let { id -> steps[id] = if (Files.exists(said)) Files.readAllLines(said).associate { it.substringBefore('=') to it.substringAfter('=') } else emptyMap() }
                            }
                        }
                        else -> refuse("the rehearsal has nothing for the step $name")
                    }
                } catch (stopped: Exception) { if (failed == null) failed = "step \"$name\": ${stopped.message}" }
            }
            failed?.let { refuse(it) }
            return job.outputs.mapValues { Expression.fill(it.value, seen(true)) }
        }

        /** What the job lumen of a public run does: the form of the private repository starts with these fields, and its run goes on here. */
        private fun startImages(form: Map<String, String>) = goesOn(start(LocalStart(form, generateSequence(number + 1) { it + 1 }.first { Files.notExists(place.resolve("artifacts-$it")) }), revision))
        private fun goesOn(ran: Ran) = need(ran.results.values.none { it == "failure" }, "the run on the computers of the project ended with failure")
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
        if (inputs != null) Files.writeString(checkout.resolve("tools/release/stage.py"), NEUTRAL_STAGE)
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
        val OWNER = Approval.APPROVERS.first()
        private const val PRESSED = 9_700_000L

        /** What GitHub would answer about the public run that let a stage go. A case may [change] the run. */
        fun answers(place: Path, asked: LocalStage, revision: String, word: String = asked.word!!, change: (JsonObject) -> Unit = {}): Path {
            val public = mapOf("full_name" to ImageCaller.PUBLIC)
            val run = jsonOf(mapOf("id" to asked.approval, "path" to RELEASE, "event" to "workflow_dispatch", "head_branch" to "main", "head_sha" to revision, "run_attempt" to 1, "status" to "in_progress",
                "display_title" to "release $word", "run_started_at" to "${Instant.now().minusSeconds(60)}", "repository" to public, "head_repository" to public)).also(change)
            Files.writeString(place.resolve("run.json"), "$run")
            Files.writeString(place.resolve("main.json"), """{"status":"ahead","merge_base_commit":{"sha":"$revision"}}""")
            Files.writeString(place.resolve("reviews.json"), if (asked.approved) """[{"state":"approved","comment":"","environments":[{"name":"${Approval.environment(asked.stage)}"}],"user":{"login":"${OWNER.login}","id":${OWNER.id}}}]""" else "[]")
            return place
        }
        private const val IMAGES = "lumen-infra"
        private const val COMMON = "lumen-infra-common"
        private const val RUN = 9000L
        private const val STAGES = 9_500_000L
        private val SHOWN = listOf("IMAGE ", "MATRIX STAGE ", "STAGE ", "SIGNATURE_")

        /** stage.py without a release: it says with what it was started. The first start of a stage that the file `waits` of the releases names waits for a signature. */
        private val NEUTRAL_STAGE = """
            import os, sys
            stage, releases, word, handover, commit, report = sys.argv[1:]
            with open(os.path.join(releases, word, "models.tsv")) as f:
                models = " ".join(line.strip().replace("\t", " ") for line in f)
            images = sorted(os.listdir(os.path.join(releases, word, "images")))
            waits = os.path.join(releases, "waits-" + stage)
            token = "with a token" if os.environ.get("GH_TOKEN") else "without a token"
            print("STAGE %s %s %s: %s, images %s" % (stage, "waits" if os.path.exists(waits) else "done", token, models, " ".join(images)))
            with open(report, "w") as f:
                f.write("* %s\n" % ("waits for the signature" if os.path.exists(waits) else "done"))
            if os.path.exists(waits):
                os.remove(waits)
                sys.exit(3)
        """.trimIndent() + "\n"

        /** Answers every question in [place] with neutral bytes, in the form of tools/sign/handover.py. The computer with the keys would sign them. */
        fun neutralSigner(place: Path) {
            for (folder in Files.list(place).use { it.toList() }.filter { !"${it.fileName}".startsWith(".") && Files.notExists(it.resolve("answer.tsv")) }) {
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
                Files.writeString(folder.resolve("answer.tsv"), answer.joinToString("") { it.joinToString("\t", postfix = "\n") })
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

        /** Neutral inputs for [pairs]: texts in the places of the packages, bases and layer inputs, and a pool of three hosts. */
        fun neutralInputs(root: Path, pairs: Map<String, String>, releases: List<String> = emptyList(), disk: Long = 100_000): Path {
            fun put(name: String, text: String) = root.resolve(name).also { Files.createDirectories(it.parent); Files.writeString(it, text) }
            put(NeutralInputs.MARK, "")
            for (base in pairs.values.distinct()) { put("bases/$base/system.img", "neutral base $base\n"); put("bases/$base/installed-files.json", "[]\n") }
            put("draft", "neutral layer input\n").let { draft -> Files.createDirectories(root.resolve("layer")); Files.move(draft, root.resolve("layer").resolve(look(draft).sha256)) }
            neutralPackage(root.resolve("packages/neutral/Neutral.apk"), "neutral")
            put("pairs.tsv", (listOf(listOf("pair", "base", "base-sha256", "epoch", "uuid", "build", "version")) + pairs.map { (pair, base) ->
                listOf(pair, base, look(root.resolve("bases/$base/system.img")).sha256, "1230768000", "00000000-0000-0000-0000-000000000001", "neutral", "1.0.10-beta1")
            }).joinToString("") { it.joinToString("\t", postfix = "\n") })
            put("pool.tsv", "runner\tslots\tmemory-mib\tdisk-mib\n" + (1..3).joinToString("") { "r_$it\t1\t16000\t$disk\n" })
            put("releases.tsv", (listOf("tag\tmodel\tversion\tstate") + releases).joinToString("") { "$it\n" })
            return root
        }
    }
}
