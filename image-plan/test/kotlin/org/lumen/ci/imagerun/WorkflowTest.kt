// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import org.junit.jupiter.api.Test
import org.lumen.imageplan.approval.Button
import org.lumen.imageplan.approval.Pressed

/** The workflows and forms as they are written. */
internal class WorkflowTest : Ground() {
    /** Every task that a job starts is one of this build, under the name with which the job starts it. A rehearsal with neutral files would not see that: it starts no Gradle. */
    @Test fun calls() {
        val scripts = Files.list(module.resolve("ci")).use { it.toList() }.filter { "$it".endsWith(".sh") }.joinToString("") { file -> Files.readAllLines(file).filterNot { it.startsWith("#") }.joinToString("\n", postfix = "\n") }
        val named = Regex("(?:step\\.sh |call=\\()(:[\\w:-]+)").findAll(workflowText + stageText + releaseText + scripts).map { it.groupValues[1] }.toSet()
        check(named.size > 5 && listOf(":release:releaseKnown", ":release:releaseStage", ":release:signedFiles").all(named::contains))
        val started = named + SHARED_CALL + IMAGES_CALL + RESULTS_CALL + ORDER_CALL
        val unknown = started - tasks
        check(unknown.isEmpty()) { "no task of this build: $unknown" }
        // And step.sh lets them through.
        val open = Regex("=~ (\\S+) ]]").find(Files.readString(module.resolve("ci/step.sh")))!!.groupValues[1].toRegex()
        check(started.all(open::matches)) { "step.sh refuses a task of the workflows" }
        // A runner that waits for a signature is busy: six minutes at most, in the jobs of the images and in the stages.
        same(Regex("LUMEN_PATIENCE:-([0-9]+)").findAll(scripts).map { it.groupValues[1] }.toList(), listOf("360", "360"))
    }

    /** What the files have to be, and what a later change must not lose unseen. */
    @Test fun workflowFile() {
        val (image, stage, release) = Triple(images, Workflow(stageText), Workflow(releaseText, setOf("workflow_dispatch")))
        same(image.jobs.map { it.name }, listOf("ask", "lumen", "plan", "core", "store", "common", "image", "report"))
        same(stage.jobs.map { it.name }, listOf("stage"))
        // The computer with the keys is no runner and never becomes one. No label of a job names another kind of computer than these.
        same(stage.inputs.keys, setOf("images", "stage", "approval", "publish_runner"))
        check("signing" !in workflowText + stageText + releaseText + formText + Files.readString(source.resolve(STAGE_FORM))) { "a workflow names a computer that signs" }
        same(release.jobs.map { it.name }, listOf("ask", "build", "publish", "offers", "report", "next"))
        val behind = listOf("lumen", "build", "publish") // an environment and its secret
        for ((text, workflow) in listOf(workflowText to image, stageText to stage, releaseText to release)) {
            same(workflow.top["permissions"], mapOf("contents" to "read") + if (workflow == release) emptyMap() else mapOf("actions" to "read"))
            // Nothing written, no pull request that would bring its own code to a runner of somebody. The one job that writes has a look of its own below.
            check(listOf("secrets: ", ": write", "pull_request", "concurrency:", "wget", "gh api").none { it in text.lines().filterNot { line -> line.trim().startsWith("#") }.joinToString("\n").replace("    permissions:\n      contents: write\n", "") }) { "a workflow asks for more than it needs" }
            same(workflow.jobs.filter { it.permissions.isNotEmpty() }.associate { it.name to it.permissions }, if (workflow == release) mapOf("next" to mapOf("contents" to "write")) else emptyMap())
            val steps = workflow.jobs.flatMap { it.steps }
            check(steps.none { "\${{" in "${it["run"]}" }) { "a value in a command" } // it reaches a job as data, whoever wrote it
            // GitHub reads the artifacts of another run with it, and asks it about earlier stages and the press.
            same(Regex("github\\.token").findAll(text).count(), steps.count { (it["with"] as? Map<*, *>)?.containsKey("run-id") == true || (it["env"] as? Map<*, *>)?.keys.orEmpty().any { name -> name == "TOKEN" || name == "LUMEN_ASK_TOKEN" } })
            for (job in workflow.jobs) {
                check(job.minutes in 1..350)
                val checkout = job.steps.singleOrNull { "${it["uses"]}".startsWith("actions/checkout@") }?.get("with") as Map<*, *>?
                if (checkout == null) {
                    // On the computers of the project one job asks GitHub for the history of main, and the others take the commit that it has named, out of the file that it has kept. A stage takes the
                    // commit that GitHub itself says about the called file, and never the repository of its caller.
                    val own = job.steps.filter { it["name"] in listOf("Only a commit of main", "Get the sources") }.map { it["name"] to (it["env"] as Map<*, *>)["REVISION"] }
                    same(own, listOf(when (job.name) {
                        "plan" -> "Only a commit of main" to "\${{ fromJSON(inputs.form).revision }}"
                        "stage" -> "Get the sources" to "\${{ job.workflow_sha }}"
                        else -> "Get the sources" to "\${{ needs.plan.outputs.revision }}"
                    }))
                    if (workflow == stage) same((job.steps.single { it["name"] == "Get the sources" }["env"] as Map<*, *>)["REPOSITORY"], "\${{ job.workflow_repository }}")
                    continue
                }
                same(checkout["persist-credentials"], "false")
                // The buttons take their own commit.
                check(job.name in behind + listOf("ask", "offers", "report", "next")) { "${job.name} is on a computer of the project and asks an action for its sources" }
                same(checkout["repository"] to checkout["ref"], null to null)
            }
            // One secret, and only in a job behind an environment. The steps that have it start one script and nothing of Gradle, and beside them the job only hangs out what that script gives it.
            for (job in workflow.jobs) {
                val mine = job.steps.filter { "secrets." in "$it" }
                same(mine.isNotEmpty() to (job.environment != null), (job.name in behind).let { it to it })
                if (job.name !in behind) continue
                same(job.environment, if (job.name == "publish") "lumen-release" else "lumen-build")
                val steps = when (job.name) { "lumen" -> "images"; else -> "\$STEPS" }
                for (step in mine) {
                    same((step["env"] as Map<*, *>)["LUMEN_INFRA_TOKEN"], "\${{ secrets.LUMEN_INFRA_TOKEN }}")
                    same("${step["run"]}".trim(), "./image-plan/ci/lumen.sh ${job.environment} $steps")
                }
                if (job.name == "lumen") { same(job.steps.size to job.steps.last(), 2 to mine.single()); continue }
                // Round after round: the script goes on, and what it has to ask is hung out before it goes on again.
                val rounds = job.steps.drop(1).dropLast(1).chunked(2)
                check(rounds.size >= 4) { "${job.name} has too few rounds" }
                rounds.forEachIndexed { i, (go, tell) ->
                    same(go in mine, true)
                    same(go["if"], if (i == 0) null else "steps.${rounds[i - 1][0]["id"]}.outputs.asked")
                    same(tell["if"], "steps.${go["id"]}.outputs.asked")
                    same((tell["with"] as Map<*, *>).let { it["name"] to it["path"] }, "\${{ steps.${go["id"]}.outputs.asked }}" to "\${{ runner.temp }}/lumen/asked.md")
                }
                check("lumen/made" in "${job.steps.last()["run"]}") { "${job.name} could end before its last step is done" }
            }
        }
        same(Regex("secrets\\.(\\w+)").findAll(workflowText + stageText + releaseText + formText).map { it.groupValues[1] }.toSet(), setOf("LUMEN_INFRA_TOKEN"))
        // The first job that is called lets only a commit of main through, and before that nothing of the checkout runs.
        image.jobs.single { it.name == "plan" }.steps.let { first ->
            val (main, history) = listOf("Only a commit of main", "Get the history of main").map { name -> first.indexOfFirst { it["name"] == name } }
            val lines = "${first[main]["run"]}".lines()
            fun line(text: String) = lines.indexOfFirst { text in it }
            check(first.first()["name"] == "Only the main form" && history == 1 && main == 2 && first.take(main).none { "checkout" in "$it" || ".sh" in "${it["run"]}" }) { "something of the sources could run before the question about their commit" }
            check(line("git merge-base --is-ancestor \"\$commit\" refs/remotes/origin/main ||") in 0 until line("git checkout") && line("git checkout") < line("revision=\$commit")) { "a commit beside main could run" }
        }
        // The job that may write starts nothing out of the checkout and no program that is not on every runner. What it may change is asked by ScriptTest.
        release.jobs.single { it.name == "next" }.steps.let { steps ->
            same(steps.map { "${it["uses"] ?: "bash"}".substringBefore('@') }, listOf("actions/checkout", "actions/download-artifact", "bash"))
            check(listOf("gradlew", ".sh", "./").none { it in "${steps.last()["run"]}" }) { "a program could run with the right to write" }
        }
        // The wait for main is the last thing that the first job does, so whoever has filled the form in wrong hears it at once. A version that is out already is wrong too.
        release.jobs.first().steps.map { it["name"] }.let { names ->
            same(names.takeLast(4), listOf("Ask GitHub what is out", "Check the form", "Show what was asked or the refusal", "Wait until main has asked everything"))
        }
        // Every title says for which kind and models the owner has pressed, also when the images are there already. Without that the computer with the keys would sign for any model.
        fun title(vararg form: Pair<String, String>) = Pressed.read(Expression.fill("${release.top["run-name"]}", Scope(mapOf("inputs" to jsonOf(release.pressed(mapOf(*form)))))))
        for (more in listOf(emptyArray<Pair<String, String>>(), arrayOf("images" to "9001.${"ab".repeat(20)}"))) {
            same(title("target" to "family-titan", "delivery" to "live", *more), Pressed("beta", setOf("family-titan"), "live", "auto"))
            same(title("models" to "g0111, g0063", "kind" to "stable", "version" to "1.0.10", *more), Pressed("stable", setOf("g0111", "g0063"), AS_ALLOWED, "1.0.10"))
        }
        // A stage asks who has pressed the button before its one task, and an old commit brings no old rules with it.
        stage.jobs.single().steps.let { steps ->
            val names = steps.map { it["name"] }
            val order = listOf("Only the main form, and only once", "Get the sources", "Ask GitHub which run made the images", "Read which images they are", "Only images of a commit of main", "Ask the public repository who has pressed the button", "Lay the tables of main beside the programs", "Ask whether the stages before were done", "Let the stage in if the owner has pressed the button for it", "Hang out the word of what is kept for the next stages", "Do the stage", "Say what the stage asks the computer with the keys").map(names::indexOf)
            check(-1 !in order && order == order.sorted()) { "$order" }
            same(steps.mapNotNull { it["run"] as? String }.filter { "step.sh" in it || "release.sh" in it }.map { it.trim() }, listOf("./image-plan/ci/step.sh :image-plan:imageStage", "./image-plan/ci/release.sh", "./image-plan/ci/step.sh :image-plan:imageStageAsk"))
            // The programs run behind the gate alone: without a condition of its own a step is left out when one before it has failed.
            same(steps.single { it["name"] == "Do the stage" }["if"], null)
            // Without a token GitHub answers one address sixty questions an hour. This one can read and nothing else, see permissions above.
            same((steps.single { it["name"] == "Do the stage" }["env"] as Map<*, *>)["LUMEN_ASK_TOKEN"], "\${{ github.token }}")
            // What the next stages begin with has its word at GitHub before anything of a release starts, under the name for which before.sh asks. A stage that could not hang it out goes on.
            same(names.indexOf("Do the stage"), names.indexOf("Hang out the word of what is kept for the next stages") + 1)
            same(steps.filter { it["id"] == "gate" }.map { it["name"] }, listOf("Let the stage in if the owner has pressed the button for it"))
            steps.single { it["name"] == "Hang out the word of what is kept for the next stages" }.let { step ->
                same(listOf(step["if"], step["continue-on-error"], (step["with"] as Map<*, *>)["name"], (step["with"] as Map<*, *>)["path"]), listOf("steps.gate.outputs.kept", "true", "programs-\${{ steps.gate.outputs.kept }}", "\${{ runner.temp }}/programs.sha256"))
            }
            check("artifacts?name=programs-\$word&" in Files.readString(module.resolve("ci/before.sh")) && "/programs.sha256" in Files.readString(module.resolve("ci/seed.sh"))) { "a stage asks for another name than an earlier one has hung out" }
        }
        // The order of a real release: an image is packed with its signed files, and they are asked for before it is made.
        image.jobs.single { it.name == "image" }.steps.mapNotNull { it["run"] as? String }.let { runs ->
            check(runs.indexOfFirst { "bases.sh" in it } < runs.indexOfFirst { "signed.sh" in it } && runs.indexOfFirst { "signed.sh" in it } in 0 until runs.indexOfFirst { "image.args" in it }) { "$runs" }
        }
        // The title says what was pressed, and the name of the job from which commit or which images. The gate and the computer with the keys read the same names, see Button.
        for ((text, button) in listOf(workflowText to image, releaseText to release)) text.lines().single { it.startsWith("run-name: ") }.let { title -> check(button.fields.keys.all { "inputs.$it" in title }) { title } }
        same((image.jobs + release.jobs).filter { it.name in behind }.map { it.title }, listOf("lumen \${{ needs.ask.outputs.revision }}", "build \${{ inputs.images || needs.ask.outputs.revision }}", "publish \${{ needs.build.outputs.word }}"))
        // Whoever looks for his run over there finds it by the end of its title, see lumen.sh.
        check("format(' for {0}', inputs.approval)" in formText.lines().single { it.startsWith("run-name: ") })
        // Labels come from a call alone. A button is on a runner of GitHub, whatever somebody types, and there no image is made and none is handed out.
        fun on(label: String) = "\${{ fromJSON(format('[\"self-hosted\",\"{0}\"]', inputs.$label)) }}"
        same(image.jobs.associate { it.name to it.condition }.filterKeys { it in listOf("ask", "plan") }, mapOf("ask" to "\${{ !inputs.form }}", "plan" to "inputs.form"))
        val handed = image.jobs.flatMap { it.steps }.filter { "${it["uses"]}".startsWith("actions/upload-artifact@") }.map { "${(it["with"] as Map<*, *>)["path"]}" }
        check(handed.all { it.startsWith("image-plan/build/image-run/") } && listOf(".img", "github-hosted", "actions/cache").none { it in workflowText }) { "an image or a base could go to GitHub: $handed" }
        // The base of an image comes from the repository that has started the run, into the one job that needs it.
        same(image.jobs.filter { job -> job.steps.any { "bases.sh" in "${it["run"]}" } }.map { it.name }, listOf("image"))
        same(image.jobs.map { it.runsOn }.toSet(), setOf("ubuntu-26.04", on("runner"), on("common_runner")))
        // Three jobs alone write what the others trust, and they have a runner and an account for themselves. Both write in every step: what the first call of a job compiles is up to date for the next one,
        // which would not store it any more, and every later job would compile it again.
        val writers = image.jobs.filter { job -> "LUMEN_SHARED_CACHE_PUSH" in job.env || job.steps.any { "LUMEN_SHARED_CACHE_PUSH" in "$it" || "seed.sh keep" in "$it" } }
        same(image.jobs.filter { it.runsOn == on("common_runner") }.map { it.name } to writers.map { it.name }, listOf("plan", "core", "common").let { it to it })
        check(writers.all { it.env["LUMEN_SHARED_CACHE_PUSH"] == "yes" }) { "a job keeps only a part of what it compiles" }
        same(image.jobs.filter { it.runsOn == "ubuntu-26.04" }.map { it.name } to release.jobs.map { it.runsOn }.toSet(), listOf("ask", "lumen") to setOf("ubuntu-26.04"))
        fun before(workflow: Workflow, name: String): Set<String> = workflow.jobs.single { it.name == name }.needs.let { needs -> needs.toSet() + needs.flatMap { before(workflow, it) } }
        check("build" in before(release, "publish") && "publish" in before(release, "offers") && listOf("build", "publish").all { "ask" in before(release, it) } && "ask" in before(image, "lumen"))
        same(release.jobs.associate { it.name to it.condition }.filterValues { it != null }, mapOf("publish" to "inputs.kind != 'trial'", "report" to "always()", // a trial goes nowhere
            "next" to "\${{ !cancelled() && needs.publish.result == 'success' && needs.report.result == 'success' }}"))
        check("image" in before(image, "report") && "common" in before(image, "image"))
        // What goes into Lumen Store takes the place of the images. Its job runs the build of another repository, so it is on a computer for images and not on the one whose account writes what all others trust.
        same(image.jobs.associate { it.name to it.condition }.filterKeys { it in listOf("core", "store", "common") }, mapOf("core" to "needs.plan.outputs.store && needs.plan.outputs.store != 'none'",
            "store" to "\${{ !cancelled() && needs.plan.outputs.store && (needs.core.result == 'success' || needs.core.result == 'skipped') }}", "common" to "needs.plan.outputs.images"))
        // That repository gets no token, and what gets the platform key is made before it runs, by another account. The stage reads its digest in the name of the job, see made.sh.
        image.jobs.single { it.name == "store" }.let { store ->
            same(listOf(store.runsOn, store.title, store.env["LUMEN_STORE_CORES"]), listOf(on("runner"), "store \${{ needs.core.outputs.cores }}", "\${{ needs.core.outputs.cores }}"))
            check(store.steps.none { "token" in "$it".lowercase() }) { "the build of another repository could read a token" }
            check(image.jobs.filter { job -> job.steps.any { "storeBuild" in "${it["run"]}" } }.map { it.name } == listOf("store")) { "lumen-modules runs in another job" }
        }
        stage.jobs.single().steps.let { steps ->
            same(steps.single { it["name"] == "Ask GitHub which run made the images" }["id"], "made")
            same((steps.single { it["name"] == "Let the stage in if the owner has pressed the button for it" }["env"] as Map<*, *>)["LUMEN_STORE_CORES"], "\${{ steps.made.outputs.cores }}")
        }
        fun steps(job: String) = release.jobs.single { it.name == job }.steps.mapNotNull { (it["env"] as? Map<*, *>)?.get("STEPS") }.toSet()
        same(steps("build") to steps("publish"), setOf("\${{ inputs.kind == 'trial' && 'images' || 'images take' }}") to setOf("\${{ inputs.kind == 'store' && 'release' || 'release ota live-catalogue' }}"))
        // The title of a press for the Store has the words that go out and the projectors. The computer with the keys reads them there.
        same(title("models" to "g0111, g0100", "kind" to "store", "store" to "fan core"), Pressed.store(setOf("fan", "core"), setOf("g0111", "g0100"), "auto"))
        same(title("target" to "family-titan", "kind" to "store", "store" to "fan", "version" to "back"), Pressed.store(setOf("fan"), setOf("family-titan"), "back"))
        same(title("target" to "family-titan", "kind" to "store") to title("models" to "g0111", "kind" to "store", "store" to "fan", "version" to "1.0.10"), null to null)
        same(Regex("-Pimage(\\w+)Minutes").findAll(workflowText).map { it.groupValues[1] }.toList(), listOf("Room", "Room", "Room", "Room")) // the Lumen Core for the Store, what else goes there, the common part and the images
        // Every task that a step names is registered, and every job of the script is used by a step or made for a person or a rehearsal.
        val named = Regex(":image-plan:(\\w+)").findAll(workflowText + stageText + releaseText).map { it.groupValues[1] }.toSet()
        val registered = Regex("^    \"(image\\w+)\" to ", RegexOption.MULTILINE).findAll(Files.readString(module.resolve("ci/image-run.gradle.kts"))).map { it.groupValues[1] }.toSet()
        same(registered - named, setOf("imageStandIn", "imageNothing", "imageCommon"))
        // The question about all tables stands in a script of its own, and the plan comes after it.
        same(named - registered, setOf("matrixCheck"))
        check(":image-plan:matrixCheck :image-plan:imagePlan" in workflowText)

        for (bad in listOf("a: 1\na: 2\n", "a:\n  b: 1\n    c: 2\n", "a: \"x\n", "- a: 1\n   b: 2\n", "- a\n", "")) refused("workflow") { Yaml.read(bad) }
        // GitHub makes a number or a yes of some words. Here each one is compared as it is written.
        same(Yaml.read("on:\n  a: 15\n  b: true # c\n  d: [x, 1.0]\n  e: |\n    one\n    two\n"), mapOf("on" to mapOf("a" to "15", "b" to "true", "d" to listOf("x", "1.0"), "e" to "one\ntwo\n")))
        val scope = Scope(mapOf("a" to jsonOf(mapOf("b" to "x", "none" to ""))), mapOf("success" to false, "always" to true, "cancelled" to false, "failure" to true))
        for ((text, value) in listOf("a.b == 'x'" to true, "a.b != 'x' || a.b" to true, "!cancelled() && (a.none || a.b == 'y')" to false, "a.gone" to false, "always() && !a.none" to true,
            "a.none && fromJSON(a.none).x" to false, "a.none && fromJSON(a.none).x || a.b" to true, "fromJSON(format('[\"{0}\"]', a.b))" to true)) same(Expression.truth(Expression.eval(text, scope)), value)
        same(Expression.holds("a.b == 'x'", scope) to Expression.holds("always() && a.b == 'x'", scope), false to true)
        for (bad in listOf("b.c", "a.b ==", "(a.b", "a.b a.b", "hashFiles('x')", "a.b && fromJSON(a.none)")) check(runCatching { Expression.eval(bad, scope) }.isFailure) { "accepted $bad" }
    }
}
