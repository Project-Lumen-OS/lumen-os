// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.outcomes

enum class Status { PASS, FAIL, BLOCKED, SKIPPED }

data class Outcome(val status: Status, val reasons: List<String> = emptyList())

data class Stage(
    val requiredSteps: Set<String> = emptySet(),
    val sharedSteps: Set<String> = emptySet(),
    val skipReason: String? = null,
)

data class ModelOutcome(val outcome: Outcome, val stages: Map<String, Outcome>)

data class RunOutcomes(
    val outcome: Outcome,
    val models: Map<String, ModelOutcome>,
    val shared: Map<String, Outcome>,
)

/** Selection defines obligations independently of observed results. Only declared steps count.
 * Step outcomes are evaluated facts from the same attempt, not the reporter's process status. */
fun summarizeOutcomes(
    selection: Map<String, Map<String, Stage>>,
    modelSteps: Map<String, Map<String, Outcome>>,
    sharedSteps: Map<String, Outcome>,
): RunOutcomes {
    val shared = sortedMapOf<String, Outcome>()
    val models = selection.toSortedMap().mapValues { (target, plan) ->
        val stages = plan.toSortedMap().mapValues { (stage, requirements) ->
            val (local, dependencies, skip) = requirements
            when {
                target.isBlank() || stage.isBlank() -> blocked("invalid model or stage id")
                skip != null -> if (skip.isBlank() || local.isNotEmpty() || dependencies.isNotEmpty()) {
                    blocked("invalid skip: reason required and expected steps must be empty")
                } else Outcome(Status.SKIPPED, listOf(skip))
                local.isEmpty() -> blocked("empty required step selection")
                local.any(String::isBlank) || dependencies.any(String::isBlank) -> blocked("invalid step id")
                else -> {
                    val steps = local.sorted().map { id ->
                        val fact = observed(modelSteps[target]?.get(id))
                        val required = if (fact.status == Status.SKIPPED) {
                            Outcome(Status.BLOCKED, listOf("required step skipped") + fact.reasons)
                        } else fact
                        "step $id" to required
                    }
                    val prerequisites = dependencies.sorted().map { id ->
                        val fact = shared.getOrPut(id) { observed(sharedSteps[id]) }
                        "shared $id" to if (fact.status == Status.PASS) fact else Outcome(
                            Status.BLOCKED, listOf("dependency ${fact.status}") + fact.reasons,
                        )
                    }
                    combine(steps + prerequisites, "empty required step selection")
                }
            }
        }
        ModelOutcome(combine(stages.toList(), "empty stage selection"), stages)
    }
    return RunOutcomes(
        combine(models.map { (id, model) -> id to model.outcome }, "empty model selection"),
        models, shared.toMap(),
    )
}

private fun blocked(reason: String) = Outcome(Status.BLOCKED, listOf(reason))

private fun observed(fact: Outcome?): Outcome = when {
    fact == null -> blocked("missing step result")
    fact.status == Status.PASS -> Outcome(Status.PASS, listOf("confirmed step result"))
    else -> fact.copy(reasons = fact.reasons.filter(String::isNotBlank).ifEmpty { listOf(fact.status.name) })
}

private fun combine(parts: List<Pair<String, Outcome>>, emptyReason: String): Outcome {
    if (parts.isEmpty()) return blocked(emptyReason)
    val states = parts.map { it.second.status }
    val status = when {
        Status.FAIL in states -> Status.FAIL
        Status.BLOCKED in states -> Status.BLOCKED
        Status.PASS in states -> Status.PASS
        else -> Status.SKIPPED
    }
    val reasons = parts.filter { it.second.status != Status.PASS }.flatMap { (id, item) ->
        item.reasons.map { "$id: $it" }
    }
    return Outcome(status, if (status == Status.PASS) listOf("all required results passed") + reasons else reasons)
}
