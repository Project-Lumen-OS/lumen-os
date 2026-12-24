// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.outcomes

import kotlin.system.exitProcess

private const val A = "fixture-a-v1.2.3"
private const val B = "fixture-b-v1.2.3"
private const val C = "fixture-c-v1.2.3"
private val pass = Outcome(Status.PASS)
private val checkStage = Stage(setOf("verify"), setOf("toolchain"))

private fun scope() {
    val result = summarizeOutcomes(
        mapOf(
            A to mapOf("checks" to checkStage, "optional" to Stage(skipReason = "not applicable")),
            B to mapOf("checks" to checkStage),
            C to mapOf("checks" to checkStage.copy(sharedSteps = setOf("sdk")), "local" to Stage(setOf("verify"))),
        ),
        mapOf(
            A to mapOf("verify" to Outcome(Status.FAIL, listOf("assertion failed"))),
            B to mapOf("verify" to pass), C to mapOf("verify" to pass),
        ),
        mapOf("toolchain" to pass, "sdk" to Outcome(Status.FAIL, listOf("invalid input")),
            "unused" to Outcome(Status.FAIL)),
    )
    check(result.models[A]?.outcome?.status == Status.FAIL)
    check(result.models[A]?.stages?.get("optional")?.status == Status.SKIPPED)
    check(result.models[B]?.outcome == Outcome(Status.PASS, listOf("all required results passed")))
    val blocked = checkNotNull(result.models[C])
    check(blocked.outcome.status == Status.BLOCKED && blocked.stages["local"]?.status == Status.PASS)
    check(blocked.stages["checks"]?.reasons == listOf("shared sdk: dependency FAIL", "shared sdk: invalid input"))
    check(result.shared.keys == setOf("toolchain", "sdk") && result.shared["sdk"]?.status == Status.FAIL)
    check(result.outcome.status == Status.FAIL)
    check(result.outcome.reasons.any { it == "$A: checks: step verify: assertion failed" })
}

private fun selection() {
    fun run(vararg stages: Pair<String, Stage>) = summarizeOutcomes(mapOf(A to mapOf(*stages)),
        mapOf(A to mapOf("verify" to pass)), mapOf("toolchain" to pass))
    check(summarizeOutcomes(emptyMap(), emptyMap(), emptyMap()).outcome ==
        Outcome(Status.BLOCKED, listOf("empty model selection")))
    check(run().models[A]?.outcome == Outcome(Status.BLOCKED, listOf("empty stage selection")))
    check(run("checks" to Stage(sharedSteps = setOf("toolchain"))).models[A]?.stages?.get("checks") ==
        Outcome(Status.BLOCKED, listOf("empty required step selection")))
    check(run("excluded" to Stage(skipReason = "not applicable")).outcome.status == Status.SKIPPED)
    check(run("checks" to checkStage, "excluded" to Stage(skipReason = "not applicable")).outcome.status == Status.PASS)
    check(run("checks" to checkStage.copy(skipReason = "not applicable")).outcome.status == Status.BLOCKED)
}

private fun required() {
    fun run(local: Outcome?, shared: Outcome?) = summarizeOutcomes(
        mapOf(A to mapOf("checks" to checkStage)),
        mapOf(A to if (local == null) emptyMap() else mapOf("verify" to local)),
        if (shared == null) emptyMap() else mapOf("toolchain" to shared),
    )
    val skipped = run(Outcome(Status.SKIPPED, listOf("no tests executed")), pass)
    check(skipped.outcome.status == Status.BLOCKED)
    check(skipped.models[A]?.stages?.get("checks")?.reasons ==
        listOf("step verify: required step skipped", "step verify: no tests executed"))
    val missing = run(pass, null)
    check(missing.outcome.status == Status.BLOCKED)
    check(missing.shared["toolchain"] == Outcome(Status.BLOCKED, listOf("missing step result")))
    check(run(null, pass).outcome.status == Status.BLOCKED)
}

private fun reportOnly(): Outcome {
    val result = summarizeOutcomes(
        mapOf(A to mapOf("checks" to checkStage)),
        mapOf(A to mapOf("report" to pass)), mapOf("toolchain" to pass),
    )
    check(result.models[A]?.stages?.get("checks")?.reasons == listOf("step verify: missing step result"))
    return result.outcome
}

fun main(args: Array<String>) {
    val selection = args.single()
    when (selection) {
        "scope" -> scope()
        "selection" -> selection()
        "required" -> required()
        "report-only" -> {
            check(reportOnly().status == Status.BLOCKED)
            println("CHECK report-only: BLOCKED (intentional exit 1)")
            exitProcess(1)
        }
        else -> error("unknown self-check selector")
    }
    println("CHECK $selection: assertions completed")
}
