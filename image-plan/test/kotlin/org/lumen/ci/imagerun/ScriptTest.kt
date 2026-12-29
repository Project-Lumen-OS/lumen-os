// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import org.junit.jupiter.api.Test
import org.lumen.imageplan.approval.Button

/** A program in the place of curl that answers as GitHub does out of the files in FAKE, and writes down there what it was asked. */
private fun Ground.fakeCurl(root: Path): Path {
    val fake = Files.createDirectory(root.resolve("bin"))
    Files.writeString(fake.resolve("curl"), """
        #!/usr/bin/bash
        address=; out=; words=()
        while [[ ${'$'}# -gt 0 ]]; do case ${'$'}1 in --output) out=${'$'}2; shift ;; --data) echo "${'$'}2" >> "${'$'}FAKE/data"; shift ;; --header) [[ ${'$'}2 == @- ]] && head -n 1 > "${'$'}FAKE/header"; shift ;; --max-time|--retry|--request) shift ;; http*) address=${'$'}1 ;; esac; words+=("${'$'}1"); shift; done
        echo "${'$'}address ${'$'}{words[*]}" >> "${'$'}FAKE/asked"
        answer() { if [[ -n ${'$'}out ]]; then cp "${'$'}FAKE/${'$'}1" "${'$'}out"; else cat "${'$'}FAKE/${'$'}1"; fi; }
        case ${'$'}address in
          */runs/1/approvals|*/runs/7/approvals*) answer reviews ;;
          */actions/runs/9001) answer made ;;
          */actions/runs/7) answer run ;;
          */actions/runs/7/jobs*) answer jobs ;;
          */workflows/*.yml/runs\?event=workflow_dispatch*) if [[ -e ${'$'}FAKE/found ]]; then cat "${'$'}FAKE/found"; else echo '{"workflow_runs":[]}'; fi ;;
          */compare/*...main*) answer main ;;
          */workflows/stage.yml/runs*) answer stages ;;
          */workflows/check.yml/runs*) answer checks ;;
          */workflows/thorough.yml/runs*) answer thorough ;;
          */dispatches) if [[ -e ${'$'}FAKE/refuse ]]; then echo '{"message":"Bad credentials"}'; exit 22; fi; touch "${'$'}FAKE/next"; echo '{"workflow_run_id":42,"run_url":"x","html_url":"y"}' ;;
          */runs/42/rerun-failed-jobs) touch "${'$'}FAKE/next" ;;
          */runs/42) if [[ -e ${'$'}FAKE/next ]]; then rm "${'$'}FAKE/next"; echo x >> "${'$'}FAKE/tries"; echo '{"run_attempt":1,"status":"in_progress","conclusion":null}'
            else n=${'$'}(wc -l < "${'$'}FAKE/tries"); printf '{"run_attempt":%s,"status":"completed","conclusion":"%s"}' "${'$'}n" "${'$'}(sed -n "${'$'}{n}p" "${'$'}FAKE/ends")"; fi ;;
          */runs/42/artifacts*) echo '{"artifacts":[{"id":5}]}' ;;
          */artifacts/5/zip) cp "${'$'}FAKE/zip-${'$'}(wc -l < "${'$'}FAKE/tries" | tr -d ' ')" "${'$'}out" ;;
          *) exit 22 ;;
        esac
    """.trimIndent().trim() + "\n")
    fake.resolve("curl").toFile().setExecutable(true)
    return fake
}

/** One script of ci/ behind [fake], with the exit and everything that it said. */
internal fun Ground.script(fake: Path, here: Path, env: Map<String, String>, vararg words: String): Pair<Int, String> {
    val process = ProcessBuilder(listOf("/usr/bin/bash", "${module.resolve("ci/${words[0]}")}") + words.drop(1)).redirectErrorStream(true)
    process.environment().run { clear(); putAll(mapOf("PATH" to "$fake:/usr/bin:/bin", "FAKE" to "$here", "GITHUB_API_URL" to "https://api.github.com", "GITHUB_SERVER_URL" to "https://github.com", "RUNNER_TEMP" to "$here") + env) }
    val run = process.start()
    val text = run.inputStream.bufferedReader().readText()
    return run.waitFor() to text
}

/** The scripts before Gradle, over a GitHub that the test plays. */
internal class ScriptTest : Ground() {
    /** The scripts that ask GitHub about a release: which run made the images, what the approval is, and which stages were done. And the one that hands downloads on. */
    @Test fun scripts() {
        val root = place("scripts")
        val fake = fakeCurl(root)
        var number = 0
        val word = "9001.${"ab".repeat(20)}"
        val private = "Project-Lumen-OS/lumen-infra"
        fun ask(files: Map<String, String>, env: Map<String, String>, vararg words: String): Triple<Int, String, Path> {
            val here = Files.createDirectory(root.resolve("run-${number++}"))
            for ((name, text) in files) Files.writeString(here.resolve(name), text)
            return script(fake, here, mapOf("TOKEN" to "neutral", "GITHUB_REPOSITORY" to private, "IMAGES" to word, "GITHUB_OUTPUT" to "${here.resolve("output")}", "GITHUB_ENV" to "${here.resolve("env")}") + env, *words).let { (exit, text) -> Triple(exit, text, here) }
        }
        val own = mapOf("full_name" to private)
        val call = mapOf("path" to "${ImageCaller.PUBLIC}/$JOBS@main", "sha" to REVISION, "ref" to "refs/heads/main")
        val made = mapOf("id" to 9001, "repository" to own, "head_repository" to own, "path" to ".github/workflows/image.yml", "event" to "workflow_dispatch", "head_branch" to "main", "status" to "completed", "conclusion" to "success", "referenced_workflows" to listOf(call))
        fun json(value: Any) = com.google.gson.Gson().toJson(value)
        ask(mapOf("made" to json(made)), emptyMap(), "made.sh").let { (exit, text, _) -> check(exit == 0) { text } }
        for ((name, value, reason) in listOf<Triple<String, Any, String>>(Triple("id", 9002, "another run"), Triple("repository", mapOf("full_name" to "a/b"), "another repository"), Triple("path", ".github/workflows/other.yml", "another workflow than image.yml"),
            Triple("event", "push", "no start by hand"), Triple("head_branch", "other", "not from main"), Triple("conclusion", "failure", "did not end well"), Triple("status", "in_progress", "did not end well"),
            Triple("referenced_workflows", emptyList<Any>(), "did not call image.yml"), Triple("referenced_workflows", listOf(call + ("ref" to "refs/heads/other")), "did not call image.yml"),
            Triple("referenced_workflows", listOf(call + ("path" to "somebody/lumen-os/$JOBS@main")), "did not call image.yml"))) {
            val (exit, text, _) = ask(mapOf("made" to json(made + (name to value))), emptyMap(), "made.sh")
            check(exit == 1 && reason in text) { "$name $value: $exit $text" }
        }
        // The approval is asked in the public repository, whatever repository this one is.
        val answers = mapOf("run" to json(mapOf("id" to 7, "head_sha" to REVISION)), "reviews" to "[]", "jobs" to "{}", "main" to "{}")
        ask(answers, mapOf("LUMEN_APPROVAL" to "7"), "approval.sh").let { (exit, text, here) ->
            check(exit == 0 && Files.readAllLines(here.resolve("env")) == listOf("LUMEN_APPROVAL_PLACE=${here.resolve("approval")}", "LUMEN_TABLES_COMMIT=$REVISION")) { text }
            same(filesOf(here.resolve("approval")).keys, setOf("run.json", "reviews.json", "jobs.json", "main.json"))
            check(Files.readAllLines(here.resolve("asked")).all { it.startsWith("https://api.github.com/repos/${ImageCaller.PUBLIC}/") })
        }
        check(ask(answers + ("run" to """{"id":7,"head_sha":"x...y"}"""), mapOf("LUMEN_APPROVAL" to "7"), "approval.sh").first != 0)
        check(ask(answers, mapOf("LUMEN_APPROVAL" to "7/../8"), "approval.sh").first != 0)
        // Only a run that ended well, with the whole title.
        val stage = made + mapOf("path" to ".github/workflows/stage.yml", "run_attempt" to 1, "referenced_workflows" to listOf(mapOf("path" to "${ImageCaller.PUBLIC}/$STAGE@$REVISION", "sha" to REVISION)))
        fun stages(vararg runs: Map<String, Any>) = mapOf("stages" to json(mapOf("workflow_runs" to runs.map { stage + it })))
        fun run(id: Int, title: String) = mapOf<String, Any>("id" to id, "display_title" to title)
        val done = stages(run(5, "take $word"), run(4, "release $word"), run(3, "take $word"))
        fun output(files: Map<String, String>, stage: String, commit: String = REVISION) = ask(files, mapOf("LUMEN_STAGE" to stage, "COMMIT" to commit), "before.sh").second
        same(Button.STAGES.map { output(done, it) }, listOf("", "take was done in run 5\n", "take was done in run 5\nrelease was done in run 4\n", "take was done in run 5\nrelease was done in run 4\n"))
        // The title alone is no stage: whatever else GitHub says about that run has to be right too, and the same commit has judged there.
        val take = run(5, "take $word")
        for (other in listOf(null, run(5, "take ${word}c"), run(5, "take 9001.${"cd".repeat(20)}"), take + ("conclusion" to "failure"), take + ("status" to "in_progress"), take + ("run_attempt" to 2), take + ("event" to "push"), take + ("head_branch" to "other"),
            take + ("path" to ".github/workflows/other.yml"), take + ("repository" to mapOf("full_name" to "a/b")), take + ("head_repository" to mapOf("full_name" to "a/b")), take + ("referenced_workflows" to emptyList<Any>()),
            take + ("referenced_workflows" to listOf(mapOf("path" to "${ImageCaller.PUBLIC}/$STAGE@main", "sha" to REVISION))), take + ("referenced_workflows" to listOf(mapOf("path" to "somebody/lumen-os/$STAGE@$REVISION", "sha" to REVISION)))))
            check("the stage take was not done for these images" in output(if (other == null) stages() else stages(other), "release")) { "$other" }
        check("by the rules of ${REVISION.reversed()}" in output(done, "release", REVISION.reversed()))
        check("no such stage" in output(done, "everything"))
        // A beta or a stable is made of a commit that main has asked everything. A run of a pull request is no such run, whatever it says about the same commit.
        val checked = mapOf("id" to 11, "head_sha" to REVISION, "event" to "push", "head_branch" to "main", "path" to ".github/workflows/check.yml", "status" to "completed", "conclusion" to "success", "head_repository" to mapOf("full_name" to ImageCaller.PUBLIC))
        fun asked(vararg runs: Map<String, Any>) = ask(mapOf("checks" to json(mapOf("workflow_runs" to runs.toList()))), mapOf("REPOSITORY" to ImageCaller.PUBLIC, "COMMIT" to REVISION), "checked.sh")
        asked(checked + ("conclusion" to "failure"), checked).let { (exit, text, here) -> check(exit == 0 && "in run 11" in text && "head_sha=$REVISION" in Files.readString(here.resolve("asked"))) { text } }
        for (other in listOf(null, checked + ("conclusion" to "failure"), checked + ("status" to "in_progress"), checked + ("event" to "pull_request"), checked + ("head_branch" to "other"), checked + ("head_sha" to REVISION.reversed()),
            checked + ("path" to ".github/workflows/other.yml"), checked + ("head_repository" to mapOf("full_name" to "a/b"))))
            (if (other == null) asked() else asked(other)).let { (exit, text, _) -> check(exit == 1 && "check has not ended well" in text) { "$other: $exit $text" } }
        // For a release it wants the run that takes no kept answer too. It is found by its title, because its button takes an older commit as well.
        val whole = checked - "head_sha" + mapOf("id" to 12, "event" to "schedule", "path" to ".github/workflows/thorough.yml", "display_title" to "thorough $REVISION")
        fun thorough(vararg runs: Map<String, Any>) = ask(mapOf("checks" to checked, "thorough" to runs.toList()).mapValues { (_, all) -> json(mapOf("workflow_runs" to (all as? List<*> ?: listOf(all)))) },
            mapOf("REPOSITORY" to ImageCaller.PUBLIC, "COMMIT" to REVISION), "checked.sh", "thorough")
        for (one in listOf(whole, whole + ("event" to "workflow_dispatch"))) thorough(one).let { (exit, text, _) -> check(exit == 0 && "in run 11" in text && "in run 12" in text) { text } }
        for (other in listOf(whole + ("conclusion" to "failure"), whole + ("display_title" to "thorough ${REVISION.reversed()}"), whole + ("display_title" to "$REVISION"), whole + ("event" to "push"), whole + ("head_branch" to "other"),
            whole + ("path" to ".github/workflows/check.yml"), whole + ("head_repository" to mapOf("full_name" to "a/b"))))
            thorough(other).let { (exit, text, _) -> check(exit == 1 && "thorough has not ended well" in text) { "$other: $exit $text" } }
        // A stage of a release takes nothing that another job has written, whatever the computer offers. Every other job does.
        val gradle = Files.createDirectories(root.resolve("gradle/bin")).resolve("gradle").also { Files.writeString(it, "#!/usr/bin/bash\nenv; echo \"CALL $*\"\n"); it.toFile().setExecutable(true) }
        val offers = mapOf("LUMEN_SEED" to "$root", "LUMEN_SHARED_CACHE" to "/shared", "LUMEN_SHARED_CACHE_PUSH" to "yes", "LUMEN_BUILD_CACHE" to "/kept", "LUMEN_GRADLE_USER_HOME" to "${root.resolve("home")}")
        fun step(task: String) = ask(emptyMap(), offers + mapOf("LUMEN_GRADLE_HOME" to "${gradle.parent.parent}", "JAVA_HOME" to System.getProperty("java.home"), "LUMEN_REVISION" to REVISION), "step.sh", task).let { (exit, text, _) -> check(exit == 0) { text }; text.lines() }
        step(":image-plan:imageStage").let { said ->
            check(offers.keys.none { name -> said.any { it.startsWith("$name=") } } && said.any { it.startsWith("GRADLE_USER_HOME=") && "stage-gradle-" in it } && "--no-build-cache" in said.last { it.startsWith("CALL ") }) { "$said" }
        }
        step(":image-plan:imagePlan").let { said -> check(offers.all { (name, value) -> "$name=$value" in said } && "--build-cache" in said.last { it.startsWith("CALL ") }) { "$said" } }
        step(":image-plan:imageStageBack").let { said -> check(said.any { it.startsWith("GRADLE_USER_HOME=") && "stage-gradle-" in it }) }
        // One home gives its downloads and its compiled scripts, another empty one gets them. What a job has left beside them, such as a script for every build, does not go along.
        val (giver, taker, seed) = listOf("giver", "taker", "seed").map { Files.createDirectory(root.resolve(it)) }
        val goes = setOf("caches/modules-2/files/a.jar", "wrapper/dists/gradle/ok", "caches/9.8.0/generated-gradle-jars/api.jar", "caches/9.8.0/kotlin-dsl/scripts/x", "caches/9.8.0/transforms/y", "caches/jars-9/z")
        for (name in goes + listOf("caches/modules-2/modules-2.lock", "caches/build-cache-1/x", "caches/9.8.0/workerMain/x", "init.d/evil.gradle", "gradle.properties")) giver.resolve(name).let { Files.createDirectories(it.parent); Files.writeString(it, "x") }
        fun seed(what: String, home: Path, revision: String = REVISION) = ask(emptyMap(), mapOf("LUMEN_SEED" to "$seed", "GRADLE_USER_HOME" to "$home", "LUMEN_REVISION" to revision), "seed.sh", what).let { (exit, text, _) -> check(exit == 0) { text } }
        fun kept(kind: String) = Files.list(seed).use { all -> all.map { "${it.fileName}" }.filter { it.startsWith(kind) }.toList() }
        // A fresh runner of GitHub has no such folder yet, and the first job of the button runs there.
        Files.delete(seed); Files.createDirectory(root.resolve("first")).let { first -> seed("give", first); same(filesOf(first).keys, emptySet<String>()) }
        seed("keep", giver); seed("give", taker)
        same(filesOf(taker).keys, goes)
        check(Files.list(seed).use { all -> all.toList() }.let { all -> all.size == 2 && all.all { Files.getPosixFilePermissions(it).size == 4 } }) { "others could not read it" }
        // The scripts of another commit help too. The kept files do not become more and more.
        for (n in 1..6) { seed("keep", giver, sha(n).takeLast(40)); Thread.sleep(20) }
        same(kept("scripts-").size, 4)
        Files.createDirectory(root.resolve("later")).let { later -> seed("give", later, sha(9).takeLast(40)); same(filesOf(later).keys, goes) }
        // A damaged one leaves nothing half unpacked.
        seed.resolve(kept("scripts-").max()).let { file -> Files.write(file, ByteArray(20_000) { 7 }) }
        Files.createDirectory(root.resolve("empty")).let { empty -> seed("give", empty, kept("scripts-").max().removePrefix("scripts-").removeSuffix(".tar")); same(filesOf(empty).keys, emptySet<String>()) }
    }

    /** The script that has the token: it starts, waits, starts again what a person would start again, and says what the computer with the keys has to know. */
    @Test fun token() {
        val root = place("token")
        val fake = fakeCurl(root)
        val neutral = "neutral-token"
        var number = 0
        val (asked, word) = "asked-${"ab".repeat(32)}" to "42.${"cd".repeat(20)}"
        /** One job on a runner of GitHub, whose script is called as often as it has something to say. [tries] has the end and the report of each run over there. */
        class Job(private val tries: List<Pair<String, String>>, private val environment: String = "lumen-build", private val token: String = neutral, private val reviewed: String = environment, private val images: String = "", found: String? = null, refuse: Boolean = false) {
            private val here = Files.createDirectory(root.resolve("run-${number++}"))
            fun file(name: String): Path = here.resolve(name)
            fun read(name: String) = file(name).let { if (Files.exists(it)) Files.readString(it) else "" }
            var text = ""
            init {
                Files.writeString(file("reviews"), if (reviewed.isEmpty()) "[]" else """[{"state":"approved","environments":[{"name":"$reviewed"}],"user":{"login":"owner"}}]""")
                Files.writeString(file("ends"), tries.joinToString("") { "${it.first}\n" })
                tries.forEachIndexed { i, (_, page) -> java.util.zip.ZipOutputStream(Files.newOutputStream(file("zip-${i + 1}"))).use { it.putNextEntry(java.util.zip.ZipEntry("public.md")); it.write("$page\n".toByteArray()); it.closeEntry() } }
                found?.let { Files.writeString(file("found"), it) }
                if (refuse) Files.createFile(file("refuse"))
            }
            fun go(vararg steps: String): Int {
                Files.deleteIfExists(file("output"))
                val (exit, said) = script(fake, here, mapOf("GITHUB_REPOSITORY" to ImageCaller.PUBLIC, "GITHUB_RUN_ID" to "1", "GITHUB_STEP_SUMMARY" to "${file("page")}", "GITHUB_OUTPUT" to "${file("output")}", "LUMEN_INFRA_TOKEN" to token,
                    "LUMEN_START" to """{"models":"g0111"}""", "IMAGES" to images, "LUMEN_POLL" to "0"), "lumen.sh", environment, *steps)
                check(listOf(said, read("page"), read("asked"), read("data"), read("lumen/made")).none { neutral in it }) { "the token is in a command line or on a page" }
                text = said
                return exit
            }
            fun count(address: String) = read("asked").lines().count { address in it }
        }
        // From the images to the last thing that the build has to leave.
        val good = Job(listOf("success" to "| neutral |\nThe word of these images is `$word`.", "success" to "* g0111 1.0.10-beta4: done\n* g0063 1.0.10-beta2: done"))
        check(good.go("images", "take") == 0) { good.text }
        same(good.read("data").lines().filter { it.isNotEmpty() }, listOf("""{"ref":"main","inputs":{"models":"g0111","approval":"1"}}""", """{"ref":"main","inputs":{"images":"$word","stage":"take","approval":"1"}}"""))
        same(good.read("header").trim(), "Authorization: Bearer $neutral")
        check(listOf("workflows/image.yml/dispatches", "workflows/stage.yml/dispatches").all { good.count(it) == 1 } && "/lumen-infra/" in good.read("asked") && listOf("| neutral |", "actions/runs/42").all { it in good.read("page") }) { good.text }
        same(good.read("lumen/made"), "word=$word\nmodels=g0111,g0063\n")
        same(good.read("output"), "")
        // It ends to say what is asked. The next call starts the same run again, and what is asked already is not said twice.
        val waits = Job(listOf("failure" to "waits, asked as `$asked`", "failure" to "waits, asked as `$asked`", "success" to "`$word`", "failure" to "a line broke", "success" to "* g0111 1.0.10: done"))
        check(waits.go("images", "take") == 0) { waits.text }
        same(waits.read("output"), "asked=$asked\n")
        check("$asked" in waits.read("lumen/asked.md") && !Files.exists(waits.file("lumen/made")))
        Files.writeString(waits.file("found"), """{"workflow_runs":[{"id":42,"run_attempt":1,"status":"completed","conclusion":"failure","display_title":"beta g0111 for 1"},{"id":41,"run_attempt":1,"status":"completed","conclusion":"success","display_title":"beta g0111 for 11"}]}""")
        check(waits.go("images", "take") == 0) { waits.text }
        same(listOf("rerun-failed-jobs", "image.yml/dispatches", "stage.yml/dispatches").map(waits::count), listOf(2, 1, 2))
        same(waits.read("output") to waits.read("lumen/made"), "" to "word=$word\nmodels=g0111\n")
        // A run that an attempt before has started is found by the end of its title, and only one of this very number.
        fun title(title: String, end: String = "success") = """{"workflow_runs":[{"id":42,"run_attempt":1,"status":"completed","conclusion":"$end","display_title":"$title"}]}"""
        Job(listOf("success" to "`$word`"), found = title("beta g0111 for 1")).let { found ->
            Files.writeString(found.file("tries"), "x\n")
            check(found.go("images") == 0 && found.count("dispatches") == 0) { found.text }
            same(found.read("lumen/made"), "word=$word\nmodels=\n")
        }
        Job(listOf("success" to "`$word`"), found = title("beta g0111 for 11")).let { other -> check(other.go("images") == 0 && other.count("dispatches") == 1) { other.text } }
        // Images that somebody names are not made.
        Job(listOf("success" to "* g0111 1.0.10-beta4: done"), images = word).let { named -> check(named.go("images", "take") == 0 && named.count("image.yml") == 0 && named.count("stage.yml/dispatches") == 1) { named.text } }
        // A stage that fails is tried three times. A refusal gets the same answer each time, so it is asked once.
        val lost = Job(List(3) { "failure" to "| neutral |" }, "lumen-release", images = word)
        check(lost.go("release", "ota") == 1 && lost.count("stage.yml/dispatches") == 3 && "run 42 ended with failure" in lost.text && "Re-run failed jobs of this run goes on" in lost.text && "| neutral |" in lost.read("page")) { lost.text }
        val refused = Job(List(3) { "failure" to "### Lumen images: release refused\nBLOCKED: neutral" }, "lumen-release", images = word)
        check(refused.go("release", "ota") == 1 && refused.count("dispatches") == 1 && "BLOCKED: neutral" in refused.read("page")) { refused.text }
        // Without the secret, without a review, with a review of another environment and with a token that is over nothing starts, and one line says why.
        for ((job, reason) in listOf(Job(emptyList(), token = "") to "has no secret LUMEN_INFRA_TOKEN", Job(emptyList(), reviewed = "") to "nobody has approved the environment lumen-build",
            Job(emptyList(), "lumen-release", reviewed = "lumen-build", images = word) to "nobody has approved the environment lumen-release", Job(emptyList(), refuse = true) to "Bad credentials", Job(emptyList(), "lumen-release") to "there are no images for the stage release")) {
            val exit = job.go(if (job.read("reviews").contains("lumen-build") || "LUMEN_INFRA" in reason) "images" else "release")
            check(exit == 1 && job.text.trim().lines().size == 1 && reason in job.text && "runs/42" !in job.read("asked")) { "$reason: ${job.text}" }
        }
        // It knows how long GitHub lets a job run, and leaves what it has started at work.
        Job(listOf("success" to "")).let { late -> Files.createDirectories(late.file("lumen")); Files.writeString(late.file("lumen/began"), "${Instant.now().epochSecond - 21_000}\n"); check(late.go("images") == 1 && "at the end of its time" in late.text && late.count("cancel") == 0) { late.text } }
    }

    /** The lines of image.yml that bring the sources, with a GitHub that is a folder here: only a commit of main gets in, and only `plan` asks GitHub. */
    @Test fun sources() {
        val root = place("sources")
        val hub = Files.createDirectories(root.resolve("hub/${ImageCaller.PUBLIC}"))
        val seed = Files.createDirectory(root.resolve("seed"))
        val quiet = mapOf("PATH" to "/usr/bin:/bin", "HOME" to "$root", "LUMEN_SEED" to "$seed", "REPOSITORY" to ImageCaller.PUBLIC, "GIT_AUTHOR_NAME" to "n", "GIT_AUTHOR_EMAIL" to "n@n", "GIT_COMMITTER_NAME" to "n", "GIT_COMMITTER_EMAIL" to "n@n", "GIT_CONFIG_NOSYSTEM" to "1")
        val reached = mapOf("GIT_CONFIG_COUNT" to "1", "GIT_CONFIG_KEY_0" to "url.file://$root/hub/.insteadOf", "GIT_CONFIG_VALUE_0" to "https://github.com/")
        val away = mapOf("GIT_ALLOW_PROTOCOL" to "file") // whoever asks GitHub now gets a refusal at once
        fun bash(place: Path, text: String, env: Map<String, String>): Pair<Int, String> {
            val builder = ProcessBuilder("/usr/bin/bash", "--noprofile", "--norc", "-eo", "pipefail", "-c", text).directory(place.toFile()).redirectErrorStream(true)
            builder.environment().run { clear(); putAll(quiet + env) }
            return builder.start().let { process -> process.outputStream.close(); val said = String(process.inputStream.readAllBytes()); process.waitFor() to said }
        }
        fun git(place: Path, text: String) = bash(place, text, emptyMap()).let { (exit, said) -> check(exit == 0) { said }; said.trim() }
        for (name in listOf("seed.sh", "signed.sh")) Files.copy(module.resolve("ci/$name"), Files.createDirectories(hub.resolve("image-plan/ci")).resolve(name))
        for (name in listOf("gradle/wrapper/gradle-wrapper.properties", "gradle/libs.versions.toml", "gradle/verification-metadata.xml", "build-logic/build.gradle.kts")) hub.resolve(name).let { Files.createDirectories(it.parent); Files.writeString(it, "neutral\n") }
        git(hub, "git -c init.defaultBranch=main init --quiet . && git add . && git commit --quiet -m one && git tag good && git checkout --quiet -b side && git commit --quiet --allow-empty -m beside && git tag beside && git checkout --quiet main")
        val (one, beside) = listOf("main", "side").map { git(hub, "git rev-parse $it") }
        val steps = images.jobs.associate { job -> job.name to job.steps.filter { "git " in "${it["run"]}" }.associate { "${it["name"]}" to "${it["run"]}" } }
        var number = 0
        fun begin(revision: String, env: Map<String, String> = reached): Triple<Int, String, Path> {
            val place = Files.createDirectories(root.resolve("work-${number++}/checkout"))
            val own = env + mapOf("REVISION" to revision, "GITHUB_OUTPUT" to "${place.resolveSibling("output")}")
            for (name in listOf("Get the history of main", "Only a commit of main")) bash(place, steps.getValue("plan").getValue(name), own).let { (exit, said) -> if (exit != 0) return Triple(exit, said, place) }
            return Triple(0, Files.readString(place.resolveSibling("output")).trim(), place)
        }
        for (word in listOf("main", "good", one)) same(begin(word).run { first to second }, 0 to "revision=$one")
        for ((word, reason) in listOf("beside" to "this commit is not on main", beside to "this commit is not on main", "gone" to "main has no such commit", "--upload-pack=x" to "revision is main, a tag or a commit")) {
            val (exit, said, place) = begin(word)
            check(exit != 0 && reason in said && Files.notExists(place.resolve("image-plan"))) { "$word: $said" }
        }
        // What it keeps is enough for every other job, and nobody asks GitHub any more.
        fun keep(place: Path) = bash(place, "./image-plan/ci/seed.sh keep", mapOf("GRADLE_USER_HOME" to "$root/none")).let { (exit, said) -> check(exit == 0) { said } }
        keep(begin("main").third)
        fun get(job: String, revision: String, env: Map<String, String>): Pair<Int, Path> = Files.createDirectories(root.resolve("work-${number++}/checkout")).let { place -> bash(place, steps.getValue(job).getValue("Get the sources"), env + ("REVISION" to revision)).first to place }
        for (job in listOf("common", "image", "report")) get(job, one, away).let { (exit, place) -> same(listOf(exit, git(place, "git rev-parse HEAD"), git(place, "git status --porcelain")), listOf(0, one, "")) }
        // The next commit: only what is new comes from GitHub, and the kept files do not become more and more.
        val later = (1..6).map { n -> git(hub, "git commit --quiet --allow-empty -m $n && git rev-parse HEAD").also { begin("main").let { (exit, said, place) -> same(exit to said, 0 to "revision=$it"); keep(place) } } }
        same(Files.list(seed).use { all -> all.map { "${it.fileName}" }.toList() }.size, 4)
        get("image", later.last(), away).let { (exit, place) -> same(exit to git(place, "git rev-parse HEAD"), 0 to later.last()) }
        // A damaged file gives nothing, and neither does one with another commit under this name. Then GitHub is asked.
        val kept = seed.resolve("sources-${later.last()}.bundle")
        for (damage in listOf<() -> Unit>({ Files.write(kept, Files.readAllBytes(kept).also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }) }, { Files.delete(kept) })) {
            damage()
            check(get("image", later.last(), away).first != 0) { "a damaged history was taken" }
            get("image", later.last(), reached).let { (exit, place) -> same(exit to git(place, "git rev-parse HEAD"), 0 to later.last()) }
        }
        Files.copy(seed.resolve("sources-${later[4]}.bundle"), kept)
        check(get("image", later.last(), away).first != 0) { "another commit was taken for this one" }
    }
}
