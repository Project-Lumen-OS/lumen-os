// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.suite

import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.tooling.events.FinishEvent
import org.gradle.tooling.events.OperationCompletionListener
import org.gradle.tooling.events.task.TaskFailureResult
import org.gradle.tooling.events.task.TaskFinishEvent
import org.gradle.tooling.events.task.TaskSuccessResult

/** How a task came to its end. One that never had its turn has none of these. */
enum class TaskEnd {
    RAN,

    /** It gave the answer that it has kept for the same inputs. */
    KEPT,

    /** Gradle has passed it over, so it has checked nothing. */
    PASSED_OVER,
    FAILED,
}

/**
 * What the task checkAll asks here. [needs] has every suite and every gate with the isolated inputs that it and whatever stands behind it ask for, see isolatedInputs, [given] are the inputs
 * of this run. For those in [closed] not everything is known: without its input a task cannot say what stands behind it, and more inputs may be missing there.
 */
class CheckAllPlan(needs: Map<String, Map<String, String?>>, given: Set<String>, closed: Set<String>) {
    private val total = needs.size

    /** Whoever has all that he cannot do without. */
    val runs: Set<String> = needs.filterValues { asked -> (asked - given).values.all { it != null } }.keys.toSortedSet()

    init {
        // Asked once more, Gradle would leave out what stands behind such a task, and say nothing.
        val unclear = runs.intersect(closed)
        require(unclear.isEmpty()) { "BLOCKED: ${unclear.joinToString()} cannot say what stands behind, and no input is missing there" }
    }

    /** One line for each suite or gate that is not asked or not asked completely, with the reason. A release has none of them. */
    val left: List<String> = needs.toSortedMap().mapNotNull { (name, asked) ->
        val missing = (asked - given).toSortedMap()
        val lost = missing.filterValues { !it.isNullOrEmpty() }
        when {
            name !in runs -> "NOT RUN $name: missing ${missing.filterValues { it == null }.keys.joinToString()}" + if (name in closed) ", and what stands behind that is not known yet" else ""
            lost.isEmpty() -> null
            else -> "SHORTER $name: " + lost.entries.joinToString("; ") { (input, what) -> "without $input it leaves out $what" }
        }
    }

    /** The last words of a run in which the tasks [ended] like this. */
    fun summary(ended: Map<String, TaskEnd>): List<String> {
        val unasked = runs.filter { ended[it] != TaskEnd.RAN && ended[it] != TaskEnd.KEPT }.map { name ->
            when (ended[name]) {
                TaskEnd.FAILED -> "FAILED $name"
                TaskEnd.PASSED_OVER -> "NOT RUN $name: Gradle has passed it over"
                else -> "NOT RUN $name: something before it failed. With --continue the others are asked all the same"
            }
        }
        val (ran, kept, failed) = listOf(TaskEnd.RAN, TaskEnd.KEPT, TaskEnd.FAILED).map { end -> runs.count { ended[it] == end } }
        return unasked + left + "of $total suites and gates $ran ran, $kept kept their answer for the same inputs, $failed failed, ${total - ran - kept - failed} did not run"
    }

    companion object {
        /** Every suite and gate that ci/suite-cases.tsv knows by its [rows], without the head. A lane has no rows of its own, contractChecks answers for all of them. */
        fun listed(rows: List<String>): Set<String> = rows.flatMap { row ->
            val (suite, case) = row.split('\t')
            if (suite == "contractChecks") listOf(suite, "${case}Test") else listOf(suite)
        }.toSet()
    }
}

/** Hears how every task of the build ends and says the last word of checkAll, also behind a failure. Without checkAll it says nothing. */
abstract class CheckAllEnds : BuildService<BuildServiceParameters.None>, OperationCompletionListener, AutoCloseable {
    private val ended = mutableMapOf<String, TaskEnd>()
    private var plan: CheckAllPlan? = null
    private var project = ""

    /** [place] is the path of the project whose tasks [asked] names, with the colon behind it. */
    @Synchronized fun follow(asked: CheckAllPlan, place: String) {
        plan = asked
        project = place
    }

    @Synchronized override fun onFinish(event: FinishEvent) {
        if (event !is TaskFinishEvent) return
        val result = event.result
        ended[event.descriptor.taskPath] = when {
            result is TaskSuccessResult -> if (result.isUpToDate || result.isFromCache) TaskEnd.KEPT else TaskEnd.RAN
            result is TaskFailureResult -> TaskEnd.FAILED
            else -> TaskEnd.PASSED_OVER
        }
    }

    @Synchronized override fun close() {
        // An included build repeats short names, so only those of the project itself count.
        val own = ended.filterKeys { it.startsWith(project) }.mapKeys { (path, _) -> path.removePrefix(project) }
        plan?.summary(own)?.forEach { println("CHECKALL $it") }
    }
}
