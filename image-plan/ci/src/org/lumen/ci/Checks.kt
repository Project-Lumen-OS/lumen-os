// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.*
import org.lumen.tracks.gateproof.GateReceipt
import org.lumen.tracks.retention.retentionCases
import org.lumen.tracks.otastable.lineCoverageCases
import org.lumen.tracks.otastable.stableReachCases
import org.lumen.tracks.channelcases.main as channelTest
import org.lumen.tracks.stableready.main as readinessTest
import org.lumen.tracks.stableready.stableTransitionCases
import org.lumen.tracks.pool.main as poolTest
import org.lumen.tracks.changes.main as changesTest
import org.lumen.tracks.outcomes.main as outcomesTest

val registryFile: Path = Path.of("registry.toml")

private val groups = listOf("pool", "outcomes", "changes", "retention", "stable-reach", "line-coverage", "live-channels", "stable-readiness", "stable-transition", "beta-candidates", "form", "sources", "private-words")

fun main() {
    val done = mutableListOf<String>()
    val reg = Planner.load(registryFile).registry
    listOf("matrix-plan-assignment", "free-capacity", "aging-after-pressure", "runner-loss", "trust-scope-and-pairs")
        .forEach { poolTest(arrayOf(".", it)) }
    done += "pool"
    listOf("scope", "selection", "required").forEach { outcomesTest(arrayOf(it)) }
    done += "outcomes"
    changesTest(arrayOf("shared-exclusion-determinism"))
    done += "changes"
    check(retentionCases.size == 5)
    retentionCases.values.forEach { it() }
    done += "retention"
    val stableReach = stableReachCases(reg, registryFile.toAbsolutePath().parent)
    check(stableReach.size == 16)
    stableReach.values.forEach { it() }
    done += "stable-reach"
    val lineCoverage = lineCoverageCases(reg)
    check(lineCoverage.size == 14)
    lineCoverage.values.forEach { it() }
    done += "line-coverage"
    // Beta to Stable in Live, on normalized observations: the choice, one step, and the readiness of every catalog.
    channelTest(arrayOf(registryFile.toString(), "all"))
    done += "live-channels"
    readinessTest(arrayOf(registryFile.toString(), "all"))
    done += "stable-readiness"
    stableTransitionCases(registryFile)
    done += "stable-transition"
    // Never published, on hold, outside of the wave and excluded. ImageForm and the plan of the images refuse them by the same answer. The teaching tables
    // have a model for the decisions that no real one has today.
    val teaching = Planner.unreviewed(registryFile.resolveSibling("src/test/fixtures/registry/registry.toml")).registry
    for (q in Request.entries) {
        val selector = when(q) { Request.ALL -> ""; Request.GROUP -> "other"; else -> "other000" }
        check("other000" !in teaching.betaCandidates(q, selector))
    }
    check(listOf("other000", "held000", "ext4000").none(teaching.betaCandidates(Request.ALL, "")::contains))
    check(listOf("g0153", "g0058", "g0092").none(reg.betaCandidates(Request.ALL, "")::contains))
    done += "beta-candidates"
    val workflows = Path.of("../.github/workflows")
    checkWorkflow(Files.readString(workflows.resolve("check.yml")))
    pinnedActions(workflows)
    done += "form"
    sourceCases()
    done += "sources"
    privateWordCases(registryFile.toAbsolutePath().normalize().parent.parent)
    done += "private-words"
    check(done == groups) { "groups of ciContracts: $done" }
    println("CI40 PASS integration contracts groups=${done.size}")
    GateReceipt.asked()?.write(groups, done)
}

/**
 * check.yml asks what a pull request is asked and nothing else. It takes no word from whoever starts it, has no secret, may write nothing and runs on machines of
 * GitHub alone. A cache is only read by a pull request: whatever its code leaves there would come back into a build of main.
 */
private fun checkWorkflow(text: String) {
    val code = text.lines().filterNot { it.trim().startsWith("#") }.joinToString("\n")
    check("\"on\":\n  pull_request:\n  push:\n    branches: [main]\n" in code && "\npermissions:\n  contents: read\njobs:\n" in code) { "check.yml has another trigger or another permission" }
    check(listOf("secrets", "inputs.", ": write", "pull_request_target", "self-hosted", "workflow_run").none(code::contains)) { "check.yml takes a value from outside or asks for more than it needs" }
    val runners = Regex("runs-on: +(\\S+)").findAll(code).map { it.groupValues[1] }.toSet()
    check(runners.isNotEmpty() && runners.all { it.matches(Regex("ubuntu-\\d\\d\\.04")) }) { "check.yml runs on $runners" }
    val steps = code.split(Regex("\n      - "))
    for (step in steps.filter { "actions/cache/save@" in it }) check("github.ref == 'refs/heads/main'" in step && "github.event_name != 'pull_request'" in step) { "a pull request could write a cache" }
    check("actions/cache@" !in code) { "actions/cache writes at the end of a job whoever started it" }
    check(":image-plan:ciPublicClone" in code && "hostTests" in code) { "check.yml does not ask for all checks" }
}

/** Every action of every workflow by its full commit, because a tag can be moved. */
private fun pinnedActions(place: Path) {
    val files = Files.list(place).use { it.toList() }.sorted()
    check(files.map { "${it.fileName}" } == listOf("check.yml", "image.yml", "release.yml", "stage.yml")) { "other workflows than check, image, release and stage: $files" }
    for (file in files) for (used in Regex("uses: +(\\S+)").findAll(Files.readString(file)).map { it.groupValues[1] })
        check(used.matches(Regex("actions/[a-z-]+(/[a-z]+)?@[0-9a-f]{40}"))) { "${file.fileName} calls $used, which is not an action of GitHub with its full commit" }
}
