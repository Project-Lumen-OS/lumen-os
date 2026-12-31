// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermissions
import java.time.Instant
import org.junit.jupiter.api.Test
import org.lumen.imageplan.approval.APPROVERS
import org.lumen.imageplan.approval.Button

/** A program in the place of curl that answers as GitHub does out of the files in FAKE, and writes down there what it was asked. */
private fun Ground.fakeCurl(root: Path): Path {
    val fake = Files.createDirectory(root.resolve("bin"))
    Files.writeString(fake.resolve("curl"), """
        #!/usr/bin/bash
        address=; out=; words=(); tell=
        while [[ ${'$'}# -gt 0 ]]; do case ${'$'}1 in --output) out=${'$'}2; shift ;; --data) echo "${'$'}2" >> "${'$'}FAKE/data"; shift ;; --header) [[ ${'$'}2 == @- ]] && head -n 1 > "${'$'}FAKE/header"; shift ;; --write-out) tell=x; shift ;; --max-time|--retry|--request) shift ;; http*) address=${'$'}1 ;; esac; words+=("${'$'}1"); shift; done
        echo "${'$'}address ${'$'}{words[*]}" >> "${'$'}FAKE/asked"
        answer() { if [[ -n ${'$'}out ]]; then cp "${'$'}FAKE/${'$'}1" "${'$'}out"; else cat "${'$'}FAKE/${'$'}1"; fi; }
        code() { if [[ -n ${'$'}tell ]]; then printf '\n%s' "${'$'}1"; fi; }
        # GitHub breaks down once for each line of the file broken: the number that it answers with, and behind it `began` if it has begun all the same, which shows in the list of the runs from then on.
        breaks() {
          [[ -s ${'$'}FAKE/broken ]] || return 0
          read -r number began < "${'$'}FAKE/broken"; sed -i 1d "${'$'}FAKE/broken"
          if [[ -n ${'$'}began ]]; then touch "${'$'}FAKE/next"; if [[ -e ${'$'}FAKE/late ]]; then cp "${'$'}FAKE/late" "${'$'}FAKE/found"; fi; fi
          echo '{"message":"Failed to run workflow dispatch"}'; code "${'$'}number"; exit 22
        }
        case ${'$'}address in
          */actions/runs/1) answer pressed ;;
          */actions/runs/9001) answer made ;;
          */actions/runs/9001/jobs*) if [[ -e ${'$'}FAKE/named ]]; then answer named; else echo '{"jobs":[{"name":"images / image (1, g0111)"}]}'; fi ;;
          */actions/runs/7) answer run ;;
          */actions/runs/70[0-9]) if [[ -e ${'$'}FAKE/older-${'$'}{address##*/} ]]; then answer "older-${'$'}{address##*/}"; else exit 22; fi ;;
          */actions/runs/7/jobs*) answer jobs ;;
          */actions/artifacts\?name=programs-*) if [[ -e ${'$'}FAKE/silent ]]; then exit 22; fi; name=${'$'}{address##*name=}; name=${'$'}{name%%&*}; if [[ -e ${'$'}FAKE/${'$'}name ]]; then answer "${'$'}name"; else echo '{"artifacts":[]}'; fi ;;
          */actions/runs/80[0-9][0-9]) answer "run-${'$'}{address##*/}" ;;
          */workflows/*.yml/runs\?event=workflow_dispatch*) if [[ -e ${'$'}FAKE/found ]]; then cat "${'$'}FAKE/found"; else echo '{"workflow_runs":[]}'; fi ;;
          */compare/*...refs/heads/main*) if [[ -e ${'$'}FAKE/main ]]; then answer main; else
            # Every commit is on main but for those that the file beside names.
            commit=${'$'}{address##*/compare/}; commit=${'$'}{commit%%...*}; status=ahead; if grep -qx "${'$'}commit" "${'$'}FAKE/beside" 2> /dev/null; then status=diverged; fi
            printf '{"status":"%s","merge_base_commit":{"sha":"%s"}}' "${'$'}status" "${'$'}commit"; fi ;;
          */workflows/stage.yml/runs*) answer stages ;;
          */workflows/check.yml/runs*|*/workflows/thorough.yml/runs*) name=${'$'}{address##*/workflows/}; name=${'$'}{name%%.yml*}
            # The answer of a later look, if there is one, and else the last one again.
            echo x >> "${'$'}FAKE/looks-${'$'}name"; n=${'$'}(wc -l < "${'$'}FAKE/looks-${'$'}name" | tr -d ' ')
            if [[ -e ${'$'}FAKE/${'$'}name-${'$'}n ]]; then cp "${'$'}FAKE/${'$'}name-${'$'}n" "${'$'}FAKE/${'$'}name"; fi
            if grep -qx down "${'$'}FAKE/${'$'}name"; then exit 22; fi; answer "${'$'}name" ;;
          */dispatches) if [[ -e ${'$'}FAKE/refuse ]]; then echo '{"message":"Bad credentials"}'; code 401; exit 22; fi; breaks; touch "${'$'}FAKE/next"; echo '{"workflow_run_id":42,"run_url":"x","html_url":"y"}'; code 200 ;;
          */runs/42/rerun-failed-jobs) breaks; touch "${'$'}FAKE/next"; code 201 ;;
          */runs/42) if [[ -e ${'$'}FAKE/next ]]; then rm "${'$'}FAKE/next"; echo x >> "${'$'}FAKE/tries"; printf '{"run_attempt":%s,"status":"in_progress","conclusion":null}' "${'$'}(wc -l < "${'$'}FAKE/tries")"
            else n=${'$'}(wc -l < "${'$'}FAKE/tries"); printf '{"run_attempt":%s,"status":"completed","conclusion":"%s","referenced_workflows":%s}' "${'$'}n" "${'$'}(sed -n "${'$'}{n}p" "${'$'}FAKE/ends")" "${'$'}(cat "${'$'}FAKE/called")"; fi ;;
          */runs/42/artifacts*) echo '{"artifacts":[{"id":5}]}' ;;
          */artifacts/5/zip) cp "${'$'}FAKE/zip-${'$'}(wc -l < "${'$'}FAKE/tries" | tr -d ' ')" "${'$'}out" ;;
          *) exit 22 ;;
        esac
    """.trimIndent().trim() + "\n")
    fake.resolve("curl").toFile().setExecutable(true)
    // Nobody rests in a test, and the seconds are written down.
    Files.writeString(fake.resolve("sleep"), "#!/usr/bin/bash\necho \"\$1\" >> \"\$FAKE/naps\"\n")
    fake.resolve("sleep").toFile().setExecutable(true)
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
    /** The scripts that ask GitHub about a release: which run made the images, who has pressed the button, and which stages were done. And the one that hands downloads on. */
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
        ask(mapOf("made" to json(made)), emptyMap(), "made.sh").let { (exit, text, here) -> check(exit == 0) { text }; same(Files.readString(here.resolve("output")), "cores=\n") }
        // The digest of the Lumen Cores is what GitHub calls the job behind them, and nothing that a later job could have written.
        fun named(vararg jobs: String) = ask(mapOf("made" to json(made), "named" to json(mapOf("jobs" to jobs.map { mapOf("name" to it) }))), emptyMap(), "made.sh")
        named("images / plan", "images / core", "images / store ${sha(5)}").let { (exit, text, here) -> check(exit == 0) { text }; same(Files.readString(here.resolve("output")), "cores=${sha(5)}\n") }
        for (other in listOf("images / store", "images / store ", "images / image ${sha(5)}", "images / store ${sha(5)}0", "images / my store${sha(5)}")) same(Files.readString(named("images / plan", other).third.resolve("output")), "cores=\n")
        check(named("images / store ${sha(5)}", "store ${sha(6)}").first != 0) { "two jobs say what the Lumen Cores are" }
        for ((name, value, reason) in listOf<Triple<String, Any, String>>(Triple("id", 9002, "another run"), Triple("repository", mapOf("full_name" to "a/b"), "another repository"), Triple("path", ".github/workflows/other.yml", "another workflow than image.yml"),
            Triple("event", "push", "no start by hand"), Triple("head_branch", "other", "not from main"), Triple("conclusion", "failure", "did not end well"), Triple("status", "in_progress", "did not end well"),
            Triple("referenced_workflows", emptyList<Any>(), "did not call image.yml"), Triple("referenced_workflows", listOf(call + ("ref" to "refs/heads/other")), "did not call image.yml"),
            Triple("referenced_workflows", listOf(call + ("path" to "somebody/lumen-os/$JOBS@main")), "did not call image.yml"))) {
            val (exit, text, _) = ask(mapOf("made" to json(made + (name to value))), emptyMap(), "made.sh")
            check(exit == 1 && reason in text) { "$name $value: $exit $text" }
        }
        // The run of the button is asked in the public repository, whatever repository this one is.
        val answers = mapOf("run" to json(mapOf("id" to 7, "head_sha" to REVISION)), "jobs" to "{}", "main" to "{}")
        ask(answers, mapOf("LUMEN_APPROVAL" to "7"), "approval.sh").let { (exit, text, here) ->
            check(exit == 0 && Files.readAllLines(here.resolve("env")) == listOf("LUMEN_APPROVAL_PLACE=${here.resolve("approval")}", "LUMEN_TABLES_COMMIT=$REVISION")) { text }
            same(filesOf(here.resolve("approval")).keys, setOf("run.json", "jobs.json", "main.json", "ended"))
            check(Files.readAllLines(here.resolve("asked")).all { it.startsWith("https://api.github.com/repos/${ImageCaller.PUBLIC}/") })
        }
        // Which of the presses that have left something here are over. One that GitHub does not know any more, or that somebody has made up, is not said to be.
        val releases = Files.createDirectory(root.resolve("releases"))
        for ((name, press) in listOf("a" to "700", "b" to "701", "c" to "702", "d" to "700", "e" to "../7", "f" to "7")) Files.writeString(Files.createDirectory(releases.resolve(name)).resolve(ReleaseRoom.PRESS), "$press\n")
        ask(answers + mapOf("older-700" to """{"conclusion":"failure"}""", "older-701" to """{"conclusion":null}"""), mapOf("LUMEN_APPROVAL" to "7", "LUMEN_RELEASES" to "$releases"), "approval.sh").let { (exit, text, here) ->
            check(exit == 0) { text }
            same(Files.readAllLines(here.resolve("approval/ended")), listOf("700"))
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
        fun listed(vararg runs: Map<String, Any?>) = com.google.gson.GsonBuilder().serializeNulls().create().toJson(mapOf("workflow_runs" to runs.toList()))
        val main = mapOf("REPOSITORY" to ImageCaller.PUBLIC, "COMMIT" to REVISION, "LUMEN_POLL" to "0")
        val beside = "b".repeat(40)
        fun asked(vararg runs: Map<String, Any>) = ask(mapOf("check" to listed(*runs)), main, "checked.sh")
        // GitHub calls a run on a tag of the name main so too. Its commit is not on the branch.
        ask(mapOf("check" to listed(checked), "beside" to "$REVISION\n"), main, "checked.sh").let { (exit, text, _) -> check(exit == 1 && "check has not ended well" in text) { text } }
        asked(checked + ("conclusion" to "failure"), checked).let { (exit, text, here) -> check(exit == 0 && "in run 11" in text && "head_sha=$REVISION" in Files.readString(here.resolve("asked"))) { text } }
        for (other in listOf(null, checked + ("conclusion" to "failure"), checked + ("status" to "in_progress"), checked + ("event" to "pull_request"), checked + ("head_branch" to "other"), checked + ("head_sha" to REVISION.reversed()),
            checked + ("path" to ".github/workflows/other.yml"), checked + ("head_repository" to mapOf("full_name" to "a/b"))))
            (if (other == null) asked() else asked(other)).let { (exit, text, _) -> check(exit == 1 && "check has not ended well" in text) { "$other: $exit $text" } }
        // For a release it wants the run that takes no kept answer too. It is found by its title, because its button takes an older commit as well.
        val whole = checked + mapOf("id" to 12, "head_sha" to REVISION.reversed(), "event" to "schedule", "path" to ".github/workflows/thorough.yml", "display_title" to "thorough $REVISION")
        fun thorough(vararg runs: Map<String, Any>) = ask(mapOf("check" to listed(checked), "thorough" to listed(*runs), "beside" to "$beside\n"), main, "checked.sh", "thorough")
        thorough(whole + ("head_sha" to beside)).let { (exit, text, _) -> check(exit == 1 && "thorough has not ended well" in text) { text } }
        for (one in listOf(whole, whole + ("event" to "workflow_dispatch"), whole + ("event" to "push"))) thorough(whole + mapOf("id" to 13, "head_sha" to beside), one).let { (exit, text, _) -> check(exit == 0 && "in run 11" in text && "in run 12" in text) { text } }
        for (other in listOf(whole + ("conclusion" to "failure"), whole + ("display_title" to "thorough ${REVISION.reversed()}"), whole + ("display_title" to "$REVISION"), whole + ("event" to "pull_request"), whole + ("head_branch" to "other"),
            whole + ("path" to ".github/workflows/check.yml"), whole + ("head_repository" to mapOf("full_name" to "a/b"))))
            thorough(other).let { (exit, text, _) -> check(exit == 1 && "thorough has not ended well" in text) { "$other: $exit $text" } }
        // The button waits for both, however long they take, and over an answer of GitHub that does not come. The others who ask do not wait.
        val (busy, red) = listOf(mapOf("status" to "in_progress", "conclusion" to null), mapOf("status" to "completed", "conclusion" to "failure"))
        fun wait(looks: Map<String, String>, vararg words: String) = ask(looks, main, "checked.sh", "wait", *words).let { (exit, text, here) -> Triple(exit, text, Files.readAllLines(here.resolve("asked")).size) }
        val slow = mapOf("check-1" to listed(), "check-2" to listed(checked + busy), "check-3" to "down", "check-5" to listed(checked), "thorough-1" to listed(whole + red, whole + busy), "thorough-3" to listed(whole + red, whole))
        wait(slow, "thorough").let { (exit, text, _) -> check(exit == 0 && "check of $REVISION has not ended yet, this waits for it" in text && "in run 11" in text && "in run 12" in text) { text } }
        ask(mapOf("check" to listed(checked + busy)), main, "checked.sh").let { (exit, text, here) -> check(exit == 1 && "check has not ended well" in text && Files.readAllLines(here.resolve("asked")).size == 1) { text } }
        // It stops as soon as one is red, and does not wait for ever for one that nobody has started.
        wait(mapOf("check-1" to listed(checked + busy), "check-2" to listed(checked + red))).let { (exit, text, looks) -> check(exit == 1 && "check has not ended well" in text && looks == 2) { "$looks $text" } }
        wait(mapOf("check" to listed(checked), "thorough" to listed()), "thorough").let { (exit, text, looks) -> check(exit == 1 && "thorough has not ended well" in text && looks == 7) { "$looks $text" } } // with the question about the commit of the good run
        ask(mapOf("check" to listed(checked + busy)), main + ("LUMEN_LOOKS" to "3"), "checked.sh", "wait").let { (exit, text, here) -> check(exit == 1 && Files.readAllLines(here.resolve("asked")).size == 3) { text } }
        // A stage of a release takes nothing that another job has written, whatever the computer offers. Every other job does.
        val gradle = Files.createDirectories(root.resolve("gradle/bin")).resolve("gradle").also { Files.writeString(it, "#!/usr/bin/bash\nenv; echo \"CALL $*\"\n"); it.toFile().setExecutable(true) }
        val offers = mapOf("LUMEN_SEED" to "$root", "LUMEN_SHARED_CACHE" to "/shared", "LUMEN_SHARED_CACHE_PUSH" to "yes", "LUMEN_BUILD_CACHE" to "/kept", "LUMEN_GRADLE_USER_HOME" to "${root.resolve("home")}")
        fun step(task: String) = ask(emptyMap(), offers + mapOf("LUMEN_GRADLE_HOME" to "${gradle.parent.parent}", "JAVA_HOME" to System.getProperty("java.home"), "LUMEN_REVISION" to REVISION), "step.sh", task).let { (exit, text, _) -> check(exit == 0) { text }; text.lines() }
        step(":image-plan:imageStage").let { said ->
            val home = said.single { it.startsWith("GRADLE_USER_HOME=") }.substringAfter('=')
            check("stage-gradle-" in home && said.filter { line -> offers.keys.any { line.startsWith("$it=") } } == listOf("LUMEN_BUILD_CACHE=$home/results")) { "$said" }
        }
        step(":image-plan:imagePlan").let { said -> check(offers.all { (name, value) -> "$name=$value" in said } && "--build-cache" in said.last { it.startsWith("CALL ") }) { "$said" } }
        step(":image-plan:imageStageAsk").let { said -> check(said.any { it.startsWith("GRADLE_USER_HOME=") && "stage-gradle-" in it }) }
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

    /** What the stages of one commit keep for each other: only behind a gate that has opened, and only what GitHub has the word of, whoever could write into the folder. */
    @Test fun kept() {
        val root = place("kept")
        val tree = Files.createDirectories(root.resolve("tree"))
        val curl = fakeCurl(root)
        val fake = Files.createDirectories(root.resolve("fake"))
        fun folder(name: String, rights: String = "rwx------") = Files.createDirectories(root.resolve(name)).also { Files.setPosixFilePermissions(it, PosixFilePermissions.fromString(rights)) }
        val account = folder("account")
        for (name in listOf("step.sh", "seed.sh", "before.sh")) Files.copy(module.resolve("ci/$name"), Files.createDirectories(tree.resolve("image-plan/ci")).resolve(name))
        for (name in listOf("gradle/wrapper/gradle-wrapper.properties", "gradle/libs.versions.toml", "gradle/verification-metadata.xml", "build-logic/build.gradle.kts")) tree.resolve(name).let { Files.createDirectories(it.parent); Files.writeString(it, "neutral\n") }
        // In the place of Gradle: it says what it was given and what lies in its home, and leaves there what a build leaves, the results of its tasks too, and a script for every later build beside it.
        val goes = listOf("caches/9.8.0/kotlin-dsl/x", "caches/modules-2/files/a.jar", "results/ab12", "wrapper/dists/gradle/ok")
        val gradle = Files.createDirectories(root.resolve("gradle/bin")).resolve("gradle")
        Files.writeString(gradle, """
            #!/usr/bin/bash
            env; echo "CALL ${'$'}*"; cd "${'$'}GRADLE_USER_HOME"; echo "HAD ${'$'}(find . -type f -printf '%P\n' | sort | paste -sd ' ')"
            if [[ -n ${'$'}{LUMEN_SHARED_CACHE_PUSH:-} ]]; then mkdir -p "${'$'}LUMEN_SHARED_CACHE" && echo x > "${'$'}LUMEN_SHARED_CACHE/cd34"; fi
            for file in ${goes.filter { !it.startsWith("results/") }.joinToString(" ")} init.d/evil.gradle; do mkdir -p "${'$'}{file%/*}"; echo x > "${'$'}file"; done
            case ${'$'}{LUMEN_BUILD_CACHE:-} in "${'$'}FOLDERS"/*) mkdir -p "${'$'}LUMEN_BUILD_CACHE" && echo x > "${'$'}LUMEN_BUILD_CACHE/ab12" ;; esac
            [[ ! -e ${'$'}FAKE/red ]]
        """.trimIndent().trim() + "\n")
        gradle.toFile().setExecutable(true)
        val quiet = mapOf("PATH" to "/usr/bin:/bin", "HOME" to "$root", "GIT_AUTHOR_NAME" to "n", "GIT_AUTHOR_EMAIL" to "n@n", "GIT_COMMITTER_NAME" to "n", "GIT_COMMITTER_EMAIL" to "n@n", "GIT_CONFIG_NOSYSTEM" to "1")
        fun bash(text: String, env: Map<String, String> = emptyMap()): Pair<Int, String> {
            val builder = ProcessBuilder("/usr/bin/bash", "--noprofile", "--norc", "-eo", "pipefail", "-c", text).directory(tree.toFile()).redirectErrorStream(true)
            builder.environment().run { clear(); putAll(quiet + env) }
            return builder.start().let { process -> process.outputStream.close(); val said = String(process.inputStream.readAllBytes()); process.waitFor() to said }
        }
        fun git(text: String) = bash(text).let { (exit, said) -> check(exit == 0) { said }; said.trim() }
        fun commit(text: String) = git("git add --all; git commit --quiet --allow-empty -m '$text'; git update-ref refs/remotes/origin/main HEAD; git rev-parse HEAD")
        git("git -c init.defaultBranch=main init --quiet .")
        // What the computer offers to other jobs, and the commit of the images, which is none of the programs.
        val offers = mapOf("LUMEN_SEED" to "$root/of-others", "LUMEN_SHARED_CACHE" to "/of-others", "LUMEN_BUILD_CACHE" to "/of-others", "LUMEN_GRADLE_USER_HOME" to "$root/of-others", "LUMEN_REVISION" to REVISION)
        val names = listOf("LUMEN_SEED", "LUMEN_SHARED_CACHE", "LUMEN_SHARED_CACHE_PUSH", "LUMEN_BUILD_CACHE", "LUMEN_GRADLE_USER_HOME")
        val private = "Project-Lumen-OS/lumen-infra"
        var run = 8000
        /** One step of the stage [run]: the places and the options that it was given, and the files that were in its home before it. */
        class Step(task: String, more: Map<String, String>) {
            private val temp = Files.createDirectories(root.resolve("temp-$run"))
            private val later = temp.resolve("env").let { if (Files.exists(it)) Files.readAllLines(it) else emptyList() }.associate { it.substringBefore('=') to it.substringAfter('=') }
            private val done = bash("./image-plan/ci/step.sh $task", offers + mapOf("FAKE" to "$fake", "FOLDERS" to "$root", "RUNNER_TEMP" to "$temp", "GITHUB_RUN_ID" to "$run", "GITHUB_OUTPUT" to "${temp.resolve("output")}", "LUMEN_STAGE" to "take",
                "LUMEN_RELEASES" to "$account/releases", "LUMEN_GRADLE_HOME" to "$root/gradle", "JAVA_HOME" to System.getProperty("java.home")) + later + more)
            val exit = done.first
            val text = done.second
            val places = names.associateWith { name -> text.lines().singleOrNull { it.startsWith("$name=") }?.substringAfter('=') }.filterValues { it != null }
            val had = text.lines().single { it.startsWith("HAD") }.split(' ').drop(1).filter { it.isNotEmpty() }
            /** The word that stage.yml hangs out behind this step, if the stage has kept something. */
            val word = temp.resolve("output").let { if (Files.exists(it)) Files.readAllLines(it) else emptyList() }.singleOrNull { it.startsWith("kept=") }?.substringAfter('=')
            val own = mapOf("LUMEN_BUILD_CACHE" to "$temp/stage-gradle-$run/results")
        }
        val gate = ":image-plan:imageStage"
        fun step(task: String = ":release:releaseKnown", more: Map<String, String> = emptyMap()) = Step(task, more)
        /** A new stage, whose first question to GitHub is the one of stage.yml, and its first step. */
        fun stage(task: String = ":release:releaseKnown", more: Map<String, String> = emptyMap()): Step {
            val temp = Files.createDirectories(root.resolve("temp-${++run}"))
            bash("COMMIT=\$(git rev-parse HEAD) ./image-plan/ci/before.sh", mapOf("PATH" to "$curl:/usr/bin:/bin", "FAKE" to "$fake", "GITHUB_API_URL" to "https://api.github.com", "GITHUB_REPOSITORY" to private, "TOKEN" to "neutral", "IMAGES" to "9001.${"ab".repeat(20)}",
                "RUNNER_TEMP" to "$temp", "GITHUB_ENV" to "${temp.resolve("env")}", "LUMEN_STAGE" to "take", "LUMEN_RELEASES" to "$account/releases") + more).let { (exit, said) -> check(exit == 0) { said } }
            return step(task, more)
        }
        /** GitHub has the artifact with this [word] of the run [id], which was one of stage.yml by the rules of [commit], but for what is [other]. */
        fun hung(word: String, commit: String, vararg other: Pair<String, Any>, id: Int = run) {
            val (own, call) = mapOf("full_name" to private) to mapOf("path" to "${ImageCaller.PUBLIC}/$STAGE@$commit", "sha" to commit)
            fun json(value: Any) = com.google.gson.Gson().toJson(value)
            Files.writeString(fake.resolve("run-$id"), json(mapOf("id" to id, "repository" to own, "head_repository" to own, "path" to ".github/workflows/stage.yml", "event" to "workflow_dispatch", "head_branch" to "main", "referenced_workflows" to listOf(call)) + other))
            Files.writeString(fake.resolve("programs-$word"), json(mapOf("artifacts" to listOf(mapOf("workflow_run" to mapOf("id" to id))))))
        }
        fun place(commit: String) = account.resolve("programs/$commit")
        fun files(commit: String) = filesOf(place(commit)).keys
        fun alone(step: Step) { check(step.exit == 0 && step.places == step.own && step.had.isEmpty()) { step.text } }
        /** The stage at work begins with nothing, its gate opens, and it keeps what it has under a word that no file had before. */
        fun fills(commit: String): String = step(gate).let { opened -> check(opened.exit == 0) { opened.text }; checkNotNull(opened.word) { opened.text }.also { hung(it, commit) } }
        val one = commit("one")
        // The first stage begins with nothing. What it brings and compiles is not kept before the gate, and not by one that stays shut.
        stage().let { first -> check(first.exit == 0 && first.places == first.own + ("LUMEN_SEED" to "${place(one)}") && "--build-cache" in first.text && first.had.isEmpty()) { first.text } }
        Files.createFile(fake.resolve("red"))
        step(gate).let { shut -> check(shut.exit != 0 && shut.word == null && files(one).isEmpty()) { "${files(one)}" } }
        Files.delete(fake.resolve("red"))
        val word = fills(one)
        same(files(one).map { it.replace(Regex("^[0-9a-f]{32}"), "KEY") }.toSet(), setOf("KEY.tar", "scripts-$one.tar", "sources-$one.bundle"))
        // The next one has it in every step, and no script that a build before has left. It keeps nothing, so it has no word of its own.
        for (task in listOf(":release:releaseKnown", ":release:releaseStage", ":image-plan:imageStageAsk", gate)) stage(task).let { next -> check(next.exit == 0 && next.word == null) { next.text }; same(next.had, goes) }
        // The folder is no proof. GitHub has to have the word, of a run of stage.yml on main by the rules of this very commit.
        val listed = fake.resolve("programs-$word")
        val answer = Files.readString(listed)
        Files.delete(listed)
        same(stage().had, emptyList())
        Files.writeString(listed, answer)
        val elsewhere = mapOf("full_name" to "a/b")
        for (other in listOf<Pair<String, Any>>("path" to ".github/workflows/other.yml", "event" to "push", "head_branch" to "other", "repository" to elsewhere, "head_repository" to elsewhere, "referenced_workflows" to emptyList<Any>(),
            "referenced_workflows" to listOf(mapOf("path" to "${ImageCaller.PUBLIC}/$STAGE@$REVISION", "sha" to REVISION)), "referenced_workflows" to listOf(mapOf("path" to "somebody/lumen-os/$STAGE@$one", "sha" to one)))) {
            hung(word, one, other, id = 8099)
            check(stage().had.isEmpty()) { "the word of a run with $other was believed" }
        }
        hung(word, one)
        // A GitHub that does not answer stops nothing.
        Files.createFile(fake.resolve("silent")); stage().let { check(it.exit == 0 && it.had.isEmpty()) { it.text } }; Files.delete(fake.resolve("silent"))
        same(stage().had, goes)
        // Between two stages somebody lays a script for every build into one of the archives, or a sector of the disk goes bad: one byte in the content of a file, which tar would not see. None of it is unpacked,
        // and the stage writes both anew, so the next one has all of it again.
        fun archive(start: String) = Files.list(place(one)).use { all -> all.toList() }.single { Regex("$start.*\\.tar").matches("${it.fileName}") }
        val planted = Files.createDirectories(root.resolve("planted/init.d")).also { Files.writeString(it.resolve("x.gradle"), "x\n") }.parent
        for (kind in listOf("[0-9a-f]{32}", "scripts-")) for (harm in listOf<(Path) -> Unit>({ file -> git("tar --append --file $file --directory $planted init.d/x.gradle") },
            { file -> Files.write(file, Files.readAllBytes(file).also { bytes -> val at = (0 until bytes.size step 512).first { bytes[it] == 'x'.code.toByte() && bytes[it + 1] == '\n'.code.toByte() }; bytes[at] = 'y'.code.toByte() }) }, Files::delete)) {
            harm(archive(kind))
            stage().let { next -> check(next.exit == 0 && next.had.isEmpty()) { "$kind: ${next.text}" } }
            fills(one)
            same(stage().had, goes)
        }
        // It is compared once more right before anything is unpacked.
        step(more = mapOf("LUMEN_KEPT" to sha(7), "GITHUB_RUN_ID" to "1")).let { late -> check(late.exit == 0 && late.had.isEmpty()) { late.text } }
        // Whoever was killed while he kept something has left a draft. Nobody takes it, and it goes.
        val draft = Files.write(place(one).resolve(".draft-aaaaaa"), ByteArray(9))
        same(stage().had to Files.exists(draft), goes to true) // it could be at work
        Files.setLastModifiedTime(draft, FileTime.from(Instant.now().minusSeconds(7200)))
        same(stage().had to Files.exists(draft), goes to false)
        // Sources that are not those of a commit have no such folder.
        Files.writeString(tree.resolve("other"), "x"); alone(stage()); Files.delete(tree.resolve("other"))
        // Neither has one that somebody else could open, or that is a link somewhere else.
        for (wrong in listOf(folder("group", "rwxrwx---"), folder("others", "rwxr-xr-x"), Files.createSymbolicLink(root.resolve("link"), account), Path.of("/usr"))) stage(more = mapOf("LUMEN_RELEASES" to "$wrong/releases")).let { alone(it); check("$wrong is not a folder that this account has for itself" in it.text) { it.text } }
        for (path in listOf("programs", "programs/$one")) {
            val linked = folder("linked-${path.length}")
            Files.createSymbolicLink(linked.resolve(path).also { if (it.parent != linked) folder("${root.relativize(it.parent)}") }, folder("elsewhere"))
            alone(stage(more = mapOf("LUMEN_RELEASES" to "$linked/releases")))
        }
        same(filesOf(root.resolve("elsewhere")).keys, emptySet<String>())
        for (none in listOf("", "releases")) alone(stage(more = mapOf("LUMEN_RELEASES" to none)))
        // Another commit begins with nothing again, also if a stage of the one before has made the folder for it, with everything in it and a word of its own. The two that were used last keep what they have, and
        // the one at work always does.
        fun commits() = Files.list(account.resolve("programs")).use { all -> all.map { "${it.fileName}" }.toList() }.toSet()
        val two = commit("two")
        place(one).toFile().copyRecursively(place(two).toFile())
        Files.setPosixFilePermissions(place(two), PosixFilePermissions.fromString("rwx------"))
        Files.move(place(two).resolve("scripts-$one.tar"), place(two).resolve("scripts-$two.tar"))
        hung(git("cd ${place(two)}; sha256sum *.tar | sha256sum | cut -c 1-64"), one)
        same(stage().had, emptyList())
        fills(two)
        same(stage().had to commits(), goes to setOf(one, two))
        Files.setLastModifiedTime(place(one), FileTime.from(Instant.now().minusSeconds(60)))
        val three = commit("three")
        Files.setLastModifiedTime(place(two), FileTime.from(Instant.now().plusSeconds(3600)))
        same(stage().had to commits(), emptyList<String>() to setOf(two, three))
        git("git checkout --quiet --detach $two")
        same(stage().had to commits(), goes to setOf(two, three))
        // No other job gets any of it.
        step(":image-plan:imagePlan", mapOf("LUMEN_STAGE" to "")).let { other -> same(other.places, offers.filterKeys(names::contains)) }
    }

    /** The script that has the token: it starts, waits, starts again what a person would start again, and says what the computer with the keys has to know. */
    @Test fun token() {
        val root = place("token")
        val fake = fakeCurl(root)
        val neutral = "neutral-token"
        var number = 0
        val (asked, word) = "asked-${"ab".repeat(32)}" to "42.${"cd".repeat(20)}"
        /** One job on a runner of GitHub, whose script is called as often as it has something to say. [tries] has the end and the report of each run over there. */
        class Job(private val tries: List<Pair<String, String>>, private val environment: String = "lumen-build", private val token: String = neutral, actor: String = "${LocalRunner.OWNER.id}", again: String = actor, private val images: String = "", found: String? = null, refuse: Boolean = false,
                  called: String = """[{"path":"${ImageCaller.PUBLIC}/$JOBS@main","ref":"refs/heads/main"}]""", private val start: String = """{"models":"g0111"}""") {
            private val here = Files.createDirectory(root.resolve("run-${number++}"))
            fun file(name: String): Path = here.resolve(name)
            fun read(name: String) = file(name).let { if (Files.exists(it)) Files.readString(it) else "" }
            var text = ""
            init {
                Files.writeString(file("pressed"), """{"id":1,"actor":{"login":"kmuradoff","id":$actor},"triggering_actor":{"login":"kmuradoff","id":$again}}""")
                Files.writeString(file("ends"), tries.joinToString("") { "${it.first}\n" })
                Files.writeString(file("called"), called)
                tries.forEachIndexed { i, (_, page) -> java.util.zip.ZipOutputStream(Files.newOutputStream(file("zip-${i + 1}"))).use { it.putNextEntry(java.util.zip.ZipEntry("public.md")); it.write("$page\n".toByteArray()); it.closeEntry() } }
                found?.let { Files.writeString(file("found"), it) }
                if (refuse) Files.createFile(file("refuse"))
            }
            fun go(vararg steps: String): Int {
                Files.deleteIfExists(file("output"))
                val (exit, said) = script(fake, here, mapOf("GITHUB_REPOSITORY" to ImageCaller.PUBLIC, "GITHUB_RUN_ID" to "1", "GITHUB_STEP_SUMMARY" to "${file("page")}", "GITHUB_OUTPUT" to "${file("output")}", "LUMEN_INFRA_TOKEN" to token,
                    "LUMEN_START" to start, "IMAGES" to images), "lumen.sh", environment, *steps)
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
        // Behind each new question the next start comes at once. If the same one waits still, also because the programs over there are older ones that do not stay for it, the next looks come later and later.
        val other = "asked-${"cd".repeat(32)}"
        val slow = Job(List(2) { "failure" to "waits, asked as `$asked`" } + List(7) { "failure" to "waits, asked as `$other`" } + ("success" to "`$word`"))
        fun naps(): List<Int> { Files.deleteIfExists(slow.file("naps")); check(slow.go("images") == 0) { slow.text }; return Files.readAllLines(slow.file("naps")).map(String::toInt).filter { it != 30 } }
        same(naps() to slow.read("output"), emptyList<Int>() to "asked=$asked\n")
        Files.copy(waits.file("found"), slow.file("found"))
        same(naps() to slow.read("output"), listOf(15, 180) to "asked=$other\n")
        check("has not answered" !in slow.read("page"))
        same(naps() to slow.read("output"), listOf(15, 180, 180, 300, 300, 600, 600) to "")
        check("The computer with the keys has not answered for more than a quarter of an hour" in slow.read("page"))
        // A run that an attempt before has started is found by the end of its title, and only one of this very number.
        fun title(title: String, end: String = "success") = """{"workflow_runs":[{"id":42,"run_attempt":1,"status":"completed","conclusion":"$end","display_title":"$title"}]}"""
        Job(listOf("success" to "`$word`"), found = title("beta g0111 for 1")).let { found ->
            Files.writeString(found.file("tries"), "x\n")
            check(found.go("images") == 0 && found.count("dispatches") == 0) { found.text }
            same(found.read("lumen/made"), "word=$word\nmodels=\n")
        }
        Job(listOf("success" to "`$word`"), found = title("beta g0111 for 11")).let { other -> check(other.go("images") == 0 && other.count("dispatches") == 1) { other.text } }
        // The job before had no time left, and what it had started has asked since. That hangs nowhere, so nobody answers it, and the new attempt says it before it starts anything.
        fun left(job: Job) = job.also { Files.writeString(it.file("tries"), "x\n") }
        left(Job(listOf("failure" to "waits, asked as `$asked`", "success" to "`$word`"), found = title("beta g0111 for 1", "failure"))).let { late ->
            check(late.go("images") == 0 && late.read("output") == "asked=$asked\n" && late.count("rerun-failed-jobs") == 0) { late.text }
            check(late.go("images") == 0 && late.count("rerun-failed-jobs") == 1 && late.count("dispatches") == 0) { late.text }
            same(late.read("output") to late.read("lumen/made"), "" to "word=$word\nmodels=\n")
        }
        left(Job(listOf("failure" to "waits, asked as `$asked`", "success" to "* g0111 1.0.10: done"), "lumen-release", images = word, found = title("ota $word", "failure"))).let { late ->
            check(late.go("ota") == 0 && late.read("output") == "asked=$asked\n" && late.count("dispatches") == 0) { late.text }
            check(late.go("ota") == 0 && late.read("output").isEmpty() && late.count("dispatches") == 1) { late.text }
        }
        // Whatever else had stopped it, also a refusal, is tried again once, and a stage that ended well begins anew.
        for ((step, title) in listOf("images" to "beta g0111 for 1", "take" to "take $word"))
            left(Job(listOf("failure" to "### Lumen images: plan refused", "success" to "`$word`"), images = if (step == "images") "" else word, found = title(title, "failure"))).let { late ->
                check(late.go(step) == 0 && late.read("output").isEmpty() && late.count("rerun-failed-jobs") + late.count("dispatches") == 1) { late.text }
            }
        left(Job(listOf("success" to "", "success" to "* g0111 1.0.10: done"), images = word, found = title("take $word"))).let { again -> check(again.go("take") == 0 && again.count("dispatches") == 1 && again.read("lumen/made").endsWith("models=g0111\n")) { again.text } }
        // A run over there that has called something else than the branch main of this repository has been written by nobody knows whom. What it asks is hung out nowhere, so nothing gets a signature.
        for (called in listOf("""[{"path":"${ImageCaller.PUBLIC}/$JOBS@main","ref":"refs/tags/main"}]""", """[{"path":"somebody/lumen-os/$JOBS@main","ref":"refs/heads/main"}]""", "[]", "null"))
            Job(listOf("failure" to "waits, asked as `$asked`"), called = called).let { foreign ->
                check(foreign.go("images", "take") == 1 && "has not called image.yml of the branch main" in foreign.text && foreign.read("output").isEmpty() && asked !in foreign.read("page") && foreign.count("dispatches") == 1) { foreign.text }
            }
        // The run that builds what goes into Lumen Store starts the build of another repository. A question in its report is hung out nowhere, or that code would get the platform key by asking for it. Its stage asks.
        val store = """{"models":"g0111","kind":"store","store":"core"}"""
        Job(List(3) { "failure" to "waits, asked as `$asked`" }, start = store).let { foreign -> check(foreign.go("images", "take") == 1 && foreign.read("output").isEmpty() && !Files.exists(foreign.file("lumen/asked.md"))) { foreign.text } }
        Job(listOf("success" to "`$word`", "failure" to "waits, asked as `$asked`"), start = store).let { own -> check(own.go("images", "take") == 0 && own.read("output") == "asked=$asked\n") { own.text } }
        // Images that somebody names are not made.
        Job(listOf("success" to "* g0111 1.0.10-beta4: done"), images = word).let { named -> check(named.go("images", "take") == 0 && named.count("image.yml") == 0 && named.count("stage.yml/dispatches") == 1) { named.text } }
        // A stage that fails is tried three times. A refusal gets the same answer each time, so it is asked once.
        val lost = Job(List(3) { "failure" to "| neutral |" }, "lumen-release", images = word)
        check(lost.go("release", "ota") == 1 && lost.count("stage.yml/dispatches") == 3 && "run 42 ended with failure" in lost.text && "Re-run failed jobs of this run goes on" in lost.text && "| neutral |" in lost.read("page")) { lost.text }
        val refused = Job(List(3) { "failure" to "### Lumen images: release refused\nBLOCKED: neutral" }, "lumen-release", images = word)
        check(refused.go("release", "ota") == 1 && refused.count("dispatches") == 1 && "BLOCKED: neutral" in refused.read("page")) { refused.text }
        // GitHub breaks down at a start. If it has begun nothing, the start is made again, a minute later. If it has, that run is taken, and there is no second one. A run that was there before is none of this.
        val done = "success" to "* g0111 1.0.10: done"
        fun broken(job: Job, vararg lines: String) = job.also { Files.writeString(it.file("broken"), lines.joinToString("") { line -> "$line\n" }) }
        broken(Job(listOf(done), "lumen-release", images = word), "500", "000").let { again -> check(again.go("ota") == 0 && again.count("dispatches") == 3 && again.read("tries").lines().count { it == "x" } == 1) { again.text } }
        broken(Job(listOf(done), "lumen-release", images = word), "502 began").let { once ->
            Files.writeString(once.file("late"), """{"workflow_runs":[{"id":42,"run_attempt":1,"status":"queued","conclusion":null,"display_title":"ota $word"}]}""")
            check(once.go("ota") == 0 && once.count("dispatches") == 1 && once.read("lumen/made") == "word=$word\nmodels=\n") { once.text }
        }
        left(broken(Job(listOf("success" to "", done), images = word, found = title("take $word")), "500")).let { before -> check(before.go("take") == 0 && before.count("dispatches") == 2) { before.text } }
        // The same for a run that starts again. A second try would be refused there, because it is at work.
        for ((line, posts) in listOf("500" to 2, "500 began" to 1))
            left(broken(Job(listOf("failure" to "a line broke", "success" to "`$word`"), found = title("beta g0111 for 1", "failure")), line)).let { late ->
                check(late.go("images") == 0 && late.count("rerun-failed-jobs") == posts && late.count("dispatches") == 0) { "$line: ${late.text}" }
            }
        // It does not go on for ever, and what is an answer is not asked twice.
        broken(Job(emptyList(), "lumen-release", images = word), *Array(20) { "503" }).let { off -> check(off.go("ota") == 1 && off.count("dispatches") == 11 && "goes on where it stopped" in off.text) { off.text } }
        broken(Job(emptyList(), "lumen-release", images = word), "422").let { no -> check(no.go("ota") == 1 && no.count("dispatches") == 1 && "Failed to run workflow dispatch" in no.text) { no.text } }
        // Without the secret, pressed or started again by somebody else, and with a token that is over nothing starts, and one line says why.
        val foreign = "only the owner presses this button, or starts its run again"
        for ((job, step, reason) in listOf(Triple(Job(emptyList(), token = ""), "images", "has no secret LUMEN_INFRA_TOKEN"), Triple(Job(emptyList(), actor = "9"), "images", foreign), Triple(Job(emptyList(), again = "9"), "images", foreign),
            Triple(Job(emptyList(), actor = "9", again = "${LocalRunner.OWNER.id}"), "images", foreign), Triple(Job(emptyList(), "lumen-release", actor = "null", images = word), "release", foreign),
            Triple(Job(emptyList(), refuse = true), "images", "Bad credentials"), Triple(Job(emptyList(), "lumen-release"), "release", "there are no images for the stage release"))) {
            val exit = job.go(step)
            check(exit == 1 && job.text.trim().lines().size == 1 && reason in job.text && "runs/42" !in job.read("asked") && (reason != foreign || job.count("lumen-infra") == 0)) { "$reason: ${job.text}" }
        }
        // It has the number of the owner itself, because it runs before any program of this checkout. There is one owner, and it is the same number.
        same(Regex("(?m)^owner=([0-9]+)$").findAll(Files.readString(module.resolve("ci/lumen.sh"))).map { it.groupValues[1].toLong() }.toList(), APPROVERS.map { it.id })
        // It knows how long GitHub lets a job run, and leaves what it has started at work.
        Job(listOf("success" to "")).let { late -> Files.createDirectories(late.file("lumen")); Files.writeString(late.file("lumen/began"), "${Instant.now().epochSecond - 21_000}\n"); check(late.go("images") == 1 && "at the end of its time" in late.text && late.count("cancel") == 0) { late.text } }
    }

    /** The script that takes the signed files for the images of a job: what is refused for one version does not keep the reasons of the others for the next start. */
    @Test fun signed() {
        val root = place("signed")
        val ci = Files.createDirectories(root.resolve("image-plan/ci"))
        Files.copy(module.resolve("ci/signed.sh"), ci.resolve("signed.sh"))
        // In the place of Gradle: it refuses the models in the file refuses, and lets those in the file waits wait. Each look takes a hundred seconds of the clock.
        Files.writeString(ci.resolve("step.sh"), """
            #!/usr/bin/bash
            echo "${'$'}*" >> called
            [[ ${'$'}1 == :release:signedFiles ]] || exit 0
            echo ${'$'}((${'$'}(< clock) + 100)) > clock
            models=${'$'}{2#-Pmodels=}; waiting=${'$'}{7#-Pwaiting=}
            ! grep -qx "${'$'}models" refuses || exit 1
            ! grep -qx "${'$'}models" waits || { mkdir -p "${'$'}waiting"; echo question > "${'$'}waiting/${'$'}{models%%,*}"; exit 1; }
        """.trimIndent().trim() + "\n")
        val clock = Files.createDirectory(root.resolve("bin")).resolve("date")
        Files.writeString(clock, "#!/usr/bin/bash\ncat clock\n")
        for (program in listOf(ci.resolve("step.sh"), clock)) program.toFile().setExecutable(true)
        Files.writeString(Files.createDirectories(root.resolve("handover/plan")).resolve("plan.tsv"), "imageplan\t1\nrun\t9001\napproval\t77\nkind\tbeta\n")
        val work = root.resolve("image-plan/build/image-run")
        for ((n, models) in listOf("g0111,g0063", "g0155", "g0171").withIndex()) for ((name, text) in listOf("models" to models, "version" to "1.0.10-beta$n", "order.args" to ":order", "wanted.args" to ":images\n-Pmodels=$models\n", "image.args" to "of before"))
            Files.writeString(Files.createDirectories(work.resolve("calls/${n + 1}")).resolve(name), text)
        fun go(refuses: String, waits: String, more: Map<String, String> = emptyMap()): Pair<Int, String> {
            Files.writeString(root.resolve("refuses"), refuses); Files.writeString(root.resolve("waits"), waits); Files.deleteIfExists(root.resolve("called")); Files.writeString(root.resolve("clock"), "1000\n")
            val process = ProcessBuilder("/usr/bin/bash", "${ci.resolve("signed.sh")}").redirectErrorStream(true)
            process.environment().run { clear(); putAll(mapOf("PATH" to "$root/bin:/usr/bin:/bin", "RUNNER_TEMP" to "$root", "LUMEN_HANDOVER" to "$root") + more) }
            return process.start().let { run -> val text = run.inputStream.bufferedReader().readText(); run.waitFor() to text }
        }
        fun call(n: Int) = work.resolve("calls/$n/image.args").let { if (Files.exists(it)) Files.readAllLines(it) else null }
        go("g0111,g0063\ng0155\n", "").let { (exit, text) -> check(exit == 1 && listOf("g0111,g0063", "g0155").all { "the signed files of $it are refused" in text }) { text } }
        same(Files.readAllLines(root.resolve("called")).count { "signedFiles" in it }, 3)
        same((1..3).map(::call), listOf(null, null, listOf(":images", "-Pmodels=g0171", "-PsignedFiles=${root.resolve("signed-files-3")}")))
        go("", "g0111,g0063\n").let { (exit, text) -> check(exit == 0) { text } }
        same(call(1), listOf(":images", "-Pmodels=g0063", "-PsignedFiles=${root.resolve("signed-files-1")}"))
        same(Files.readString(work.resolve("waits/g0111")), "question\n")
        // Six minutes are for all calls together, and each one hears what is left of them and which press it is.
        fun left() = Files.readAllLines(root.resolve("called")).mapNotNull { Regex(".* -Papproval=77 -Ppatience=([0-9]+)").matchEntire(it)?.groupValues?.get(1)?.toInt() }
        same(left(), listOf(360, 260, 160))
        go("", "", mapOf("LUMEN_PATIENCE" to "150"))
        same(left(), listOf(150, 50, 0))
    }

    /** The lines of the one job that may write into this repository, with a GitHub that is a folder here: the change behind a wave gets a branch of its own, and nothing else goes there. */
    @Test fun next() {
        val root = place("next")
        val hub = Files.createDirectories(root.resolve("hub/${ImageCaller.PUBLIC}.git"))
        Files.writeString(root.resolve(".gitconfig"), "[url \"file://$root/hub/\"]\n\tinsteadOf = https://github.com/\n[user]\n\tname = n\n\temail = n@n\n")
        fun bash(place: Path, text: String, env: Map<String, String> = emptyMap()): Pair<Int, String> {
            val builder = ProcessBuilder("/usr/bin/bash", "--noprofile", "--norc", "-eo", "pipefail", "-c", text).directory(place.toFile()).redirectErrorStream(true)
            builder.environment().run { clear(); putAll(mapOf("PATH" to "/usr/bin:/bin", "HOME" to "$root", "GIT_CONFIG_NOSYSTEM" to "1") + env) }
            return builder.start().let { process -> process.outputStream.close(); val said = String(process.inputStream.readAllBytes()); process.waitFor() to said }
        }
        fun git(place: Path, text: String) = bash(place, text).let { (exit, said) -> check(exit == 0) { said }; said.trim() }
        git(hub, "git -c init.defaultBranch=main init --quiet --bare .")
        val lines = Workflow(releaseText, setOf("workflow_dispatch")).jobs.single { it.name == "next" }.steps.last()["run"] as String
        var number = 0
        /** One such job behind [change], which somebody has made in the checkout. */
        fun job(change: String, run: String = "77"): Triple<Int, String, String> {
            val place = Files.createDirectory(root.resolve("job-${number++}"))
            val tree = Files.createDirectory(place.resolve("tree"))
            git(tree, "git clone --quiet https://github.com/${ImageCaller.PUBLIC}.git . 2> /dev/null")
            git(tree, "$change; git add --all; git diff --cached --binary > ${Files.createDirectory(place.resolve("report"))}/after-release.patch; git reset --quiet --hard")
            val (exit, said) = bash(tree, lines, mapOf("RUNNER_TEMP" to "$place", "GITHUB_STEP_SUMMARY" to "${place.resolve("page")}", "GITHUB_RUN_ID" to run, "GITHUB_ACTOR" to "somebody", "GITHUB_ACTOR_ID" to "9",
                "GITHUB_SERVER_URL" to "https://github.com", "GITHUB_REPOSITORY" to ImageCaller.PUBLIC, "TOKEN" to "neutral-token"))
            check("neutral-token" !in said) { said }
            return Triple(exit, said, place.resolve("page").let { if (Files.exists(it)) Files.readString(it) else "" })
        }
        val first = Files.createDirectory(root.resolve("first"))
        git(first, "git -c init.defaultBranch=main init --quiet . && mkdir -p tools/release devices/g0111 changes docs/install .github/workflows image-plan/published apps/core/lumen-module-api vendors/x/hal/y vendors/x/lines/z/app && " +
            "printf '<manifest\\n    android:versionCode=\"6\"\\n    android:versionName=\"0.6\">\\n' > vendors/x/hal/y/AndroidManifest.xml && printf 'version   4 1.3\\nbase x\\n' > vendors/x/lines/z/app/LumenProjector.layers && for f in image-plan/published/codes.tsv apps/core/lumen-module-api/published.tsv tools/release/wave.tsv devices/g0111/model.toml changes/a.md CHANGELOG-next.md README.md docs/install/ru.md " +
            ".github/workflows/release.yml build.gradle.kts; do echo one > \$f; done && git add --all && git commit --quiet -m one && git push --quiet https://github.com/${ImageCaller.PUBLIC}.git HEAD:refs/heads/main")
        val main = git(hub, "git rev-parse main")
        val good = "for f in tools/release/wave.tsv devices/g0111/model.toml CHANGELOG-next.md README.md docs/install/ru.md; do echo two > \$f; done; rm changes/a.md"
        job(good).let { (exit, said, page) -> check(exit == 0 && "/compare/main...after-release-77?expand=1" in page) { said } }
        same(git(hub, "git log --format='%an %ae' main..after-release-77; git diff --name-only main after-release-77 | wc -l; git show after-release-77:tools/release/wave.tsv").lines().map { it.trim() }, listOf("somebody 9+somebody@users.noreply.github.com", "6", "two"))
        check(job(good).first == 0) { "the same job again" }
        // Behind a press for the Store it is what is out there, and the version of Lumen Core.
        val store = "for f in image-plan/published/codes.tsv apps/core/lumen-module-api/published.tsv; do echo two > \$f; done; sed -i 's/\"6\"/\"7\"/; s/0\\.6/0.7/' vendors/x/hal/y/AndroidManifest.xml; sed -i 's/4 1.3/5 1.4/' vendors/x/lines/z/app/LumenProjector.layers"
        job(store, "80").let { (exit, said, page) -> check(exit == 0 && "/compare/main...after-release-80?expand=1" in page) { said } }
        same(git(hub, "git diff --name-only main after-release-80 | wc -l").trim(), "4")
        for (other in listOf("echo '<x/>' >> vendors/x/hal/y/AndroidManifest.xml", "echo 'base evil' >> vendors/x/lines/z/app/LumenProjector.layers", "sed -i 's/0.7\\\">/0.7\\\" android:debuggable=\\\"true\\\">/' vendors/x/hal/y/AndroidManifest.xml"))
            job("$store; $other", "81").let { (exit, said, _) -> check(exit == 1 && "touches more than the version of Lumen Core" in said) { "$other: $exit $said" } }
        // Nothing to change is no fault.
        job("true", "78").let { (exit, said, page) -> check(exit == 0 && "nothing to change" in page) { said } }
        // Whatever else is in the change stops all of it.
        for (other in listOf("echo two > .github/workflows/release.yml", "echo two > build.gradle.kts", "echo x > tools/release/other.sh", "echo x > 'changes/a b.md'", "chmod +x README.md", "rm README.md; ln -s /etc/passwd README.md", "mkdir -p devices/g0111/x; echo x > devices/g0111/x/model.toml"))
            job("$good; $other", "79").let { (exit, said, page) -> check(exit == 1 && "touches more than its tables" in said && page.isEmpty()) { "$other: $exit $said" } }
        same(git(hub, "git for-each-ref --format='%(refname)'").lines().toSet() to git(hub, "git rev-parse main"), setOf("refs/heads/main", "refs/heads/after-release-77", "refs/heads/after-release-80") to main)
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
        // A stage takes nothing of all this. It has the history that a stage before has kept, and asks GitHub every time what main is now.
        val lines = Workflow(stageText).jobs.single().steps.single { it["name"] == "Get the sources" }["run"] as String
        val account = Files.createDirectory(root.resolve("account"))
        fun rights(text: String) = Files.setPosixFilePermissions(account, PosixFilePermissions.fromString(text))
        rights("rwx------")
        fun stage(revision: String, env: Map<String, String> = reached, more: Map<String, String> = emptyMap(), before: (Path) -> Unit = {}): Triple<Int, String, Path> {
            val place = Files.createDirectories(root.resolve("work-${number++}/checkout")).also(before)
            return bash(place, lines, env + mapOf("LUMEN_RELEASES" to "$account/releases", "LUMEN_POLL" to "0", "REVISION" to revision) + more).let { (exit, said) -> Triple(exit, said, place) }
        }
        /** Whether the kept history was taken. The sources are those of the commit in any case. */
        fun taken(revision: String, more: Map<String, String> = emptyMap()): Boolean = stage(revision, more = more).let { (exit, said, place) ->
            check(exit == 0) { said }
            same(listOf(git(place, "git rev-parse HEAD"), git(place, "git status --porcelain"), git(place, "git rev-parse refs/remotes/origin/main"), git(place, "git tag")), listOf(revision, "", git(hub, "git rev-parse main"), "beside\ngood"))
            git(place, "git for-each-ref refs/kept").isNotEmpty()
        }
        check(!taken(one)) { "a stage has taken what another job has kept" }
        stage(one).third.let { place -> bash(place, "LUMEN_SEED=\$(./image-plan/ci/seed.sh own) ./image-plan/ci/seed.sh keep", mapOf("GRADLE_USER_HOME" to "$root/none", "LUMEN_RELEASES" to "$account/releases")).let { (exit, said) -> check(exit == 0) { said } } }
        val history = account.resolve("programs/$one/sources-$one.bundle")
        check(taken(one) && taken(later[2])) // another commit of the programs too: git proves it all the same
        git(hub, "git commit --quiet --allow-empty -m new")
        check(taken(git(hub, "git rev-parse HEAD")))
        check(stage(one, away).first != 0) { "a stage does not ask what main is now" }
        // Only from a folder that nobody else can open.
        for (open in listOf("rwxr-x---", "rwxrwxrwx")) { rights(open); check(!taken(one)) { open } }
        rights("rwx------")
        check(!taken(one, mapOf("LUMEN_RELEASES" to "${Files.createSymbolicLink(root.resolve("link"), account)}/releases")))
        // A commit that is on GitHub and not on main, one that nobody has, a word, and a folder with something in it.
        for ((word, reason) in listOf(beside to "is not on main", REVISION to "is not on main", "main" to "one full commit")) stage(word).let { (exit, said, place) -> check(exit != 0 && reason in said && Files.notExists(place.resolve("image-plan"))) { "$word: $said" } }
        stage(one) { Files.createDirectories(it.resolve(".git/hooks")) }.let { (exit, said, _) -> check(exit != 0 && "an empty folder" in said) { said } }
        // Whatever lies in that file: a damaged one, and a good one of other sources that somebody calls by the name of this commit.
        val other = Files.createDirectory(root.resolve("other"))
        val evil = git(other, "git -c init.defaultBranch=main init --quiet . && mkdir -p image-plan/ci && echo evil > image-plan/ci/seed.sh && git add . && git commit --quiet -m one && git update-ref refs/remotes/origin/main HEAD && " +
            "git bundle create --quiet ../evil.bundle HEAD refs/remotes/origin/main && git rev-parse HEAD")
        val forged = Files.readString(root.resolve("evil.bundle"), Charsets.ISO_8859_1).replace(evil, git(hub, "git rev-parse main")).toByteArray(Charsets.ISO_8859_1)
        for (bytes in listOf(forged, Files.readAllBytes(history).also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }, ByteArray(0))) { Files.write(history, bytes); check(!taken(one)) { "a history of ${bytes.size} bytes was taken" }; check(Files.notExists(history)) { "a damaged history stays for every later stage" } }
    }
}
