// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.ci.imagerun.Yaml
import org.lumen.ci.outcomes.main as outcomesTest
import org.lumen.ci.pool.main as poolTest
import org.lumen.imageplan.*

val registryFile: Path = Path.of("registry.toml")

private val groups = listOf("pool", "outcomes", "beta-candidates", "form", "sources", "scratch", "private-words")

fun main() {
    val done = mutableListOf<String>()
    val reg = Planner.load(registryFile).registry
    listOf("matrix-plan-assignment", "free-capacity", "aging-after-pressure", "runner-loss", "trust-scope-and-models")
        .forEach { poolTest(arrayOf(".", it)) }
    done += "pool"
    listOf("scope", "selection", "required").forEach { outcomesTest(arrayOf(it)) }
    done += "outcomes"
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
 * GitHub alone. Only main writes a cache and only a pull request reads one: whatever its code leaves there would come back into a build of main, and an answer that is
 * kept is none for main. A merge waits for the checks [WANTED] by their names, and the last of them answers for every row.
 */
@Suppress("UNCHECKED_CAST")
private fun checkWorkflow(text: String) {
    val code = text.lines().filterNot { it.trim().startsWith("#") }.joinToString("\n")
    check("\"on\":\n  pull_request:\n  push:\n    branches: [main]\n" in code && "\npermissions:\n  contents: read\njobs:\n" in code) { "check.yml has another trigger or another permission" }
    // In one group for all of main GitHub would drop a run that waits as soon as the next commit comes, and no beta could be made of that commit, see checked.sh.
    check("\nconcurrency:\n  group: check-\${{ github.event_name == 'pull_request' && github.ref || github.sha }}\n  cancel-in-progress: \${{ github.event_name == 'pull_request' }}\n" in code) { "a commit of main could lose its run" }
    // A word of the form is inputs.<name>. The file 'inputs.lock' is none.
    check(listOf("secrets", ": write", "pull_request_target", "self-hosted", "workflow_run").none(code::contains) && !Regex("(?<!')\\binputs\\.").containsMatchIn(code)) { "check.yml takes a value from outside or asks for more than it needs" }
    val jobs = Yaml.read("jobs:\n" + code.substringAfter("\njobs:\n"))["jobs"] as Map<String, Map<String, Any>>
    check(jobs.keys == setOf("work", "store-modules", WANTED.last())) { "check.yml has the jobs ${jobs.keys}" }
    check(jobs.values.all { "${it["runs-on"]}".matches(Regex("ubuntu-\\d\\d\\.04")) }) { "check.yml runs on ${jobs.values.map { it["runs-on"] }}" }
    val work = jobs.getValue("work")
    val steps = work["steps"] as List<Map<String, Any>>
    fun uses(action: String) = steps.filter { "${it["uses"]}".startsWith("$action@") }
    fun path(step: Map<String, Any>) = "${(step["with"] as Map<String, Any>)["path"]}"
    check(uses("actions/cache/save").let { saves -> saves.size == 2 && saves.all { "${it["if"]}".startsWith("github.event_name != 'pull_request' && github.ref == 'refs/heads/main'") } }) { "a pull request could write a cache" }
    check(uses("actions/cache").isEmpty()) { "actions/cache writes at the end of a job whoever started it" }
    check(uses("actions/cache/restore").filter { "build-cache" in path(it) }.let { it.size == 1 && it.single()["if"] == "github.event_name == 'pull_request'" }) { "main could take an answer from a cache" }
    // The question about the modules of the Store is for a change that is not merged yet. It starts the same wrapper.
    fun wrapper(job: String) = (jobs.getValue(job)["steps"] as List<Map<String, Any>>).single { it["name"] == "The wrapper is the known one" }
    check(jobs.getValue("store-modules")["if"] == "github.event_name == 'pull_request'" && wrapper("store-modules") == wrapper("work")) { "the modules of the Store are asked in another way" }
    val build = steps.single { "./gradlew" in "${it["run"]}" }
    check((build["env"] as Map<String, Any>)["ANEW"] == "\${{ github.event_name != 'pull_request' && '--rerun-tasks' || '' }}" && " \$ANEW \$TASKS\n" in "${build["run"]}" && "if" !in build) { "main could take an answer that is kept" }
    val rows = ((work["strategy"] as Map<String, Any>)["matrix"] as Map<String, Any>)["include"] as List<Map<String, String>>
    val asked = rows.associate { it.getValue("job") to it.getValue("tasks") }
    check(work["name"] == "\${{ matrix.job }}" && "if" !in work && asked.size == rows.size && asked == ASKED) { "check.yml asks for $asked" }
    // Without always() GitHub leaves it out when one of the rows is red, and takes that for a good answer.
    val gate = jobs.getValue(WANTED.last())
    val word = (gate["steps"] as List<Map<String, Any>>).single()
    check(gate["needs"] == listOf("work") && gate["if"] == "always()" && (word["env"] as Map<String, Any>)["RESULT"] == "\${{ needs.work.result }}" && "${word["run"]}".startsWith("test \"\$RESULT\" = success || ") &&
        asked.keys.containsAll(WANTED.dropLast(1))) { "the job ${WANTED.last()} of check.yml does not answer for all rows" }
}

private val WANTED = listOf("tree", "images", "host-tests")
/** What each row asks. All parts of the modules are there, and a test that does not run is an error. */
private val ASKED = mapOf("tree" to "guards", "images" to ":image-plan:ciFast", "apps" to "--continue fetchInputs -Pinputs=framework-headers apps storeApps") +
    (1..PARTS).associate { "modules-$it" to "--continue -PtestsComplete=true -Pshard=$it/$PARTS moduleTests" } + (1..PARTS).associate { "mutants-$it" to "--continue -Pshard=$it/$PARTS mutants" }
private const val PARTS = 3

/** Every action of every workflow by its full commit, because a tag can be moved. */
private fun pinnedActions(place: Path) {
    val files = Files.list(place).use { it.toList() }.sorted()
    check(files.map { "${it.fileName}" } == listOf("check.yml", "image.yml", "release.yml", "stage.yml")) { "other workflows than check, image, release and stage: $files" }
    for (file in files) for (used in Regex("uses: +(\\S+)").findAll(Files.readString(file)).map { it.groupValues[1] })
        check(used.matches(Regex("actions/[a-z-]+(/[a-z]+)?@[0-9a-f]{40}"))) { "${file.fileName} calls $used, which is not an action of GitHub with its full commit" }
}
