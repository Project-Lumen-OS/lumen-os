// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.*
import org.lumen.tracks.live.channelDeliveryCases
import org.lumen.tracks.outcomes.main as outcomesTest
import org.lumen.tracks.pool.main as poolTest
import org.lumen.tracks.releasepick.LiveStarts
import org.lumen.tracks.releasepick.releasePickCases

val registryFile: Path = Path.of("registry.toml")

private val groups = listOf("pool", "outcomes", "release-pick", "live-channels", "beta-candidates", "form", "sources", "scratch", "private-words")

fun main() {
    val done = mutableListOf<String>()
    val reg = Planner.load(registryFile).registry
    listOf("matrix-plan-assignment", "free-capacity", "aging-after-pressure", "runner-loss", "trust-scope-and-pairs")
        .forEach { poolTest(arrayOf(".", it)) }
    done += "pool"
    listOf("scope", "selection", "required").forEach { outcomesTest(arrayOf(it)) }
    done += "outcomes"
    // Which release Live gets, and from Beta to Stable in its catalog, both on normalized observations.
    val starts = LiveStarts.load(registryFile, reg)
    for ((group, cases) in listOf("release-pick" to releasePickCases(reg, starts), "live-channels" to channelDeliveryCases(reg, starts))) {
        for ((name, case) in cases) runCatching(case).onFailure { throw IllegalStateException("$group $name", it) }
        done += group
    }
    // Never published, on hold, outside of the wave and excluded. ImageForm and the plan of the images refuse them by the same answer. The teaching tables
    // have a model for the decisions that no real one has today.
    val teaching = Planner.unreviewed(registryFile.resolveSibling("src/test/fixtures/registry/registry.toml")).registry
    for (q in Request.entries) {
        val selector = when(q) { Request.ALL -> ""; Request.GROUP -> "other"; else -> "other000" }
        check("other000" !in teaching.betaCandidates(q, selector))
    }
    check(listOf("other000", "held000", "ext4000").none(teaching.betaCandidates(Request.ALL, "")::contains))
    check(listOf("g0058", "g0092").none(reg.betaCandidates(Request.ALL, "")::contains))
    done += "beta-candidates"
    val workflows = Path.of("../.github/workflows")
    checkWorkflow(Files.readString(workflows.resolve("check.yml")))
    pinnedActions(workflows)
    done += "form"
    sourceCases()
    done += "sources"
    scratchChecks()
    done += "scratch"
    privateWordCases(registryFile.toAbsolutePath().normalize().parent.parent)
    done += "private-words"
    check(done == groups) { "groups of ciContracts: $done" }
    println("CI40 PASS integration contracts groups=${done.size}")
}

/**
 * check.yml asks what a pull request is asked and nothing else. It takes no word from whoever starts it, has no secret, may write nothing and runs on machines of
 * GitHub alone. A cache is only read by a pull request: whatever its code leaves there would come back into a build of main.
 * A merge waits for the jobs [WANTED] by their names, and the last of them answers for every job that is not one of them.
 */
private fun checkWorkflow(text: String) {
    val code = text.lines().filterNot { it.trim().startsWith("#") }.joinToString("\n")
    check("\"on\":\n  pull_request:\n  push:\n    branches: [main]\n" in code && "\npermissions:\n  contents: read\njobs:\n" in code) { "check.yml has another trigger or another permission" }
    // A word of the form is inputs.<name>. The file 'inputs.lock' is none.
    check(listOf("secrets", ": write", "pull_request_target", "self-hosted", "workflow_run").none(code::contains) && !Regex("(?<!')\\binputs\\.").containsMatchIn(code)) { "check.yml takes a value from outside or asks for more than it needs" }
    val runners = Regex("runs-on: +(\\S+)").findAll(code).map { it.groupValues[1] }.toSet()
    check(runners.isNotEmpty() && runners.all { it.matches(Regex("ubuntu-\\d\\d\\.04")) }) { "check.yml runs on $runners" }
    val steps = code.split(Regex("\n      - "))
    for (step in steps.filter { "actions/cache/save@" in it }) check("github.ref == 'refs/heads/main'" in step && "github.event_name != 'pull_request'" in step) { "a pull request could write a cache" }
    check("actions/cache@" !in code) { "actions/cache writes at the end of a job whoever started it" }
    val jobs = code.substringAfter("\njobs:\n").split(Regex("(?m)^  (?=[a-z-]+:$)")).filter { it.isNotBlank() }.associateBy { it.substringBefore(':') }
    fun asks(job: String, vararg tasks: String) = check(tasks.all { Regex("(?m)[ :]$it$").containsMatchIn(jobs[job].orEmpty()) }) { "the job $job of check.yml does not ask for ${tasks.asList()}" }
    asks("tree", "guards")
    asks("images", "ciPublicClone :image-plan:imageRunTest")
    asks("modules", "hostTests")
    asks("apps", "fetchInputs -Pinputs=framework-headers apps")
    asks("suites", "fetchInputs -Pinputs=framework-headers hostSuites")
    asks("simulations", "simulations")
    for (job in listOf("suites", "simulations")) check("-PsuitesComplete=true" in jobs.getValue(job)) { "the job $job of check.yml could lose a suite unseen" }
    check(jobs.keys.containsAll(WANTED)) { "a merge waits for $WANTED, and check.yml has ${jobs.keys}" }
    val (gate, behind) = jobs.getValue(WANTED.last()) to jobs.keys - WANTED
    // Without always() GitHub leaves it out when one of the others is red, and takes that for a good answer.
    check("    needs: [${behind.joinToString(", ")}]\n    if: always()\n" in gate && "join(needs.*.result, ' ')" in gate && "test \"\$RESULTS\" = \"${behind.joinToString(" ") { "success" }}\" || " in gate) {
        "the job ${WANTED.last()} of check.yml does not answer for $behind"
    }
}

private val WANTED = listOf("tree", "images", "host-tests")

/** Every action of every workflow by its full commit, because a tag can be moved. */
private fun pinnedActions(place: Path) {
    val files = Files.list(place).use { it.toList() }.sorted()
    check(files.map { "${it.fileName}" } == listOf("check.yml", "image.yml", "release.yml", "stage.yml")) { "other workflows than check, image, release and stage: $files" }
    for (file in files) for (used in Regex("uses: +(\\S+)").findAll(Files.readString(file)).map { it.groupValues[1] })
        check(used.matches(Regex("actions/[a-z-]+(/[a-z]+)?@[0-9a-f]{40}"))) { "${file.fileName} calls $used, which is not an action of GitHub with its full commit" }
}
