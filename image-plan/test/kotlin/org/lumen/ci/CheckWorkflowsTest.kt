// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.lumen.ci.imagerun.Yaml
import org.lumen.imageplan.Here

/** What a change of check.yml or thorough.yml must not lose unseen: a pull request that could write into a build of main, and a part of the tests that nobody starts any more. */
@Suppress("UNCHECKED_CAST")
class CheckWorkflowsTest {
    private val place: Path = Here.checkout.resolve(".github/workflows")
    private val check = Work("check.yml")
    private val thorough = Work("thorough.yml")

    /** One workflow as GitHub reads it, without its comments. */
    private inner class Work(val name: String) {
        val top = Yaml.read(Files.readString(place.resolve(name)))
        val jobs = top["jobs"] as Map<String, Map<String, Any>>
        val triggers = (top["on"] as Map<String, Any>).keys
        fun steps(job: Map<String, Any>) = job["steps"] as List<Map<String, Any>>
        val steps = jobs.values.flatMap(::steps)
        /** Every text in it. */
        val words: List<String> = mutableListOf<String>().also { all ->
            fun walk(value: Any?) { when (value) { is Map<*, *> -> value.forEach { (key, inside) -> all += "$key"; walk(inside) }; is List<*> -> value.forEach(::walk); else -> all += "$value" } }
            walk(top)
        }
        /** What each row of the matrix asks, by the name of the row. */
        val rows: Map<String, String> = jobs.getValue("work").let { work ->
            val rows = ((work["strategy"] as Map<String, Any>)["matrix"] as Map<String, Any>)["include"] as List<Map<String, String>>
            check(work["name"] == "\${{ matrix.job }}" && "if" !in work && rows.map { it["job"] }.toSet().size == rows.size) { "$name: a row has no name of its own, or is left out" }
            rows.associate { it.getValue("job") to it.getValue("tasks") }
        }
        /** Whether [task] is asked, in all of its parts if the rows divide it. */
        fun asks(task: String): Boolean {
            val parts = rows.values.map { it.split(' ') }.filter { task in it }.map { words -> words.singleOrNull { it.startsWith("-Pshard=") }?.substringAfter('=') ?: "1/1" }
            val of = parts.firstOrNull()?.substringAfter('/')?.toInt() ?: return false
            return parts.toSet() == (1..of).map { "$it/$of" }.toSet()
        }
        val build get() = steps(jobs.getValue("work")).single { "./gradlew" in "${it["run"]}" }
        fun uses(action: String) = steps.filter { "${it["uses"]}".startsWith("$action@") }
    }

    /** Whoever sends a pull request brings his own code. It gets no secret and no computer of ours, writes nothing, and leaves nothing for a later build of main. */
    @Test fun aPullRequestCanDoNoHarm() {
        for (one in listOf(check, thorough)) {
            check(one.top["permissions"] == mapOf("contents" to "read") && one.jobs.values.none { "permissions" in it }) { "${one.name} may do more than read" }
            check(one.words.none { "secrets." in it || it == "secrets" || "self-hosted" in it }) { "${one.name} takes a secret or a computer of ours" }
            check(one.jobs.values.all { "${it["runs-on"]}".matches(Regex("ubuntu-\\d\\d\\.04")) }) { "${one.name} runs elsewhere" }
            // Such a word would be a part of the program that the shell reads. It reaches a step in its environment.
            check(one.steps.none { "\${{" in "${it["run"]}" }) { "${one.name} puts a word from outside into a command" }
        }
        check(check.triggers == setOf("pull_request", "push") && (check.top["on"] as Map<String, Any>)["push"] == mapOf("branches" to listOf("main"))) { "check.yml has the triggers ${check.triggers}" }
        check(thorough.triggers == setOf("push", "schedule", "workflow_dispatch") && (thorough.top["on"] as Map<String, Any>)["push"] == mapOf("branches" to listOf("main"))) { "thorough.yml has the triggers ${thorough.triggers}" }
        check(check.words.none { Regex("(?<!')\\binputs\\.").containsMatchIn(it) }) { "check.yml takes a word from whoever starts it" } // the file 'inputs.lock' is none
        // actions/cache itself writes at the end of a job, whoever started it.
        check(check.uses("actions/cache").isEmpty() && check.uses("actions/cache/save").all { "${it["if"]}".startsWith("github.event_name != 'pull_request' && github.ref == 'refs/heads/main'") }) { "a pull request could write a cache" }
    }

    /** A beta is made only of a commit whose run of check has ended well, so each commit of main keeps its run, and it is asked everything. */
    @Test fun aCommitOfMainIsAskedEverything() {
        val group = check.top["concurrency"] as Map<String, Any>
        check(group == mapOf("group" to "check-\${{ github.event_name == 'pull_request' && github.ref || github.sha }}", "cancel-in-progress" to "\${{ github.event_name == 'pull_request' }}")) { "a commit of main could lose its run: $group" }
        check((check.build["env"] as Map<String, Any>)["SINCE"] == "\${{ github.event_name == 'pull_request' && 'HEAD^1' || '' }}" && "if" !in check.build) { "main could leave something out" }
        for (task in listOf("guards", ":image-plan:check", ":image-plan-test:check", "moduleTests", "packages")) check(check.asks(task)) { "check.yml does not ask for all of $task: ${check.rows}" }
        for ((row, tasks) in check.rows) if ("moduleTests" in tasks || "-test:" in tasks) check("-PtestsComplete=true" in tasks) { "in $row a test that cannot run would be taken for a good one" }
    }

    /** thorough.yml asks what check.yml asks, all of it anew, and whether the tests see broken code. */
    @Test fun nothingKeptIsTakenForAnAnswer() {
        check(thorough.rows.entries.containsAll(check.rows.entries)) { "thorough.yml leaves out ${check.rows - thorough.rows.keys}" }
        for (task in listOf("mutants", ":shell-testkit:plantedFaults")) check(thorough.asks(task)) { "thorough.yml does not ask for all of $task" }
        check(" --no-build-cache " in "${thorough.build["run"]}" && thorough.words.none { "-Psince" in it }) { "thorough.yml takes a kept answer, or leaves something out" }
        // The build compares every library with its digest. Nothing else that a cache holds is looked at again, and what thorough.yml leaves would be a kept answer for the next one.
        for (cache in thorough.steps.filter { "${it["uses"]}".startsWith("actions/cache") })
            check("${cache["uses"]}".startsWith("actions/cache/restore@") && (cache["with"] as Map<String, Any>)["path"] == "~/.gradle/caches/modules-2") { "thorough.yml takes more than libraries out of a cache, or leaves something in one: $cache" }
        check(thorough.top["run-name"] == "thorough \${{ inputs.revision || github.sha }}") { "checked.sh finds a run by this title" }
        // The button of a release waits for the run of each merge, so none may give way to the next one.
        check("concurrency" !in thorough.top) { "a commit of main could lose its run" }
        check("test \"\$GITHUB_REF\" = refs/heads/main" in "${thorough.steps.first()["run"]}") { "thorough.yml takes a commit that is not on main" }
    }

    /** The rule of main waits for these three names. GitHub takes a wanted job that was left out for a good one, so the last one always runs and answers for all rows. */
    @Test fun aMergeWaitsForAllRows() {
        check(check.rows.keys.containsAll(listOf("tree", "images")))
        val gate = check.jobs.getValue("host-tests")
        val word = check.steps(gate).single()
        check(gate["needs"] == listOf("work") && gate["if"] == "always()" && (word["env"] as Map<String, Any>)["RESULT"] == "\${{ needs.work.result }}" && "${word["run"]}".startsWith("test \"\$RESULT\" = success || ")) { "the job host-tests does not answer for all rows" }
    }

    /** A tag of an action can be moved, and the wrapper starts everything else. */
    @Test fun whatIsStartedIsTheKnownOne() {
        for (file in Files.list(place).use { it.toList() }) for (used in Regex("uses: +(\\S+)").findAll(Files.readString(file)).map { it.groupValues[1] })
            check(used.matches(Regex("actions/[a-z-]+(/[a-z]+)?@[0-9a-f]{40}"))) { "${file.fileName} calls $used, which is not an action of GitHub with its full commit" }
        val wrapper = listOf(check, thorough).flatMap { one -> one.jobs.values.filter { job -> one.steps(job).any { "./gradlew" in "${it["run"]}" } }.map { job -> one.steps(job).single { it["name"] == "The wrapper is the known one" } } }
        check(wrapper.size > 1 && wrapper.toSet().size == 1 && "sha256sum --check --strict" in "${wrapper.first()["run"]}") { "a job starts another wrapper" }
    }
}
