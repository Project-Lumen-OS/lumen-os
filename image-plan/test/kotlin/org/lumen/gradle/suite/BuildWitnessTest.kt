// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.suite

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

// What a task hears of another one at the BuildWitness, for every way in which Gradle can end that one. The images go by it: what a step has not left in this build goes to no projector.

/**
 * One step, one that takes its file, one that only stands behind it and says how it ended, and somebody who changes the file between them. -Pend says what happens to the first one. The words of all of them are the ones of Gradle
 * itself: nothing here sets the state of a task.
 */
private const val STEPS = """
val end = providers.gradleProperty("end").getOrElse("well")
val left = layout.buildDirectory.file("left.txt").get().asFile
val first = tasks.register("first") {
    val (data, file) = file("data/one") to left
    inputs.file(data)
    outputs.file(file)
    outputs.cacheIf("a function of its input") { true }
    if (end == "disabled") enabled = false
    if (end == "passed") onlyIf("somebody says no") { false }
    doLast {
        file.writeText(data.readText())
        check("bad" !in data.readText()) { "a bad input" }
    }
    witnessed(listOf(file))
    if (end == "late") doLast { error("an action behind the last word") }
}
val meddler = tasks.register("meddler") {
    val file = left
    mustRunAfter(first)
    doLast { file.appendText(" and more") }
}
tasks.register("taker") {
    val (step, file) = goesBy(first) to left
    mustRunAfter(meddler)
    doLast { println("TAKEN " + step.read(file).decodeToString()) }
}
tasks.register("neighbour") {
    val witness = gradle.sharedServices.registerIfAbsent("buildWitness", BuildWitness::class.java)
    usesService(witness)
    mustRunAfter(first)
    doLast { println("SAID " + witness.get().end(":first")) }
}
"""

class BuildWitnessTest {
    @TempDir lateinit var scratch: Path
    private val lab by lazy { GradleLab(scratch.toRealPath()) }

    // Every end of a task, made by Gradle itself. Only a step that ran in this build gives its file away, also when the configuration of both of them was kept.
    @Test fun ends(): Unit = lab.run {
        val here = Project("witness", STEPS)
        val (data, left) = here.write("data/one", "good one") to here.root.resolve("build/left.txt")
        /** What the neighbour hears about the step, how Gradle calls its end, and why the taker is refused, null for one that gets the file. [kept] says whether the configuration has to be that of the build before. */
        fun ask(said: String, first: String?, refused: String?, vararg words: String, kept: Boolean? = null) {
            if (first != KEPT) Files.deleteIfExists(left)
            // Whatever depends on a step that failed is not even started.
            val taker = if (first == FAILED) null else if (refused == null) EXECUTED else FAILED
            val answer = here.wants("--continue", "--configuration-cache", *words, "first", "neighbour", "taker", outcomes = listOfNotNull(first?.let { "first" to it }, "neighbour" to EXECUTED, taker?.let { "taker" to it }).toMap(),
                reasons = if (refused == null) emptyMap() else mapOf("taker" to refused))
            check("SAID $said\n" in answer.text && ("TAKEN good one" in answer.text) == (taker == EXECUTED) && answer.outcomes["taker"] == taker) { answer.text }
            check(kept == null || ("Reusing configuration cache." in answer.text) == kept) { answer.text }
        }
        fun notRun(how: String) = "BLOCKED: :first did not run in this build, $how"
        ask("RAN", EXECUTED, null, kept = false)
        ask("RAN", EXECUTED, null, kept = true)
        ask("KEPT", KEPT, notRun("Gradle has kept an earlier result"), kept = true)
        Files.delete(left)
        here.wants("--build-cache", "first", outcomes = mapOf("first" to EXECUTED))
        ask("KEPT", CACHED, notRun("Gradle has kept an earlier result"), "--build-cache")
        for (kept in listOf(false, true)) ask("null", null, notRun("it was left out"), "-x", "first", kept = kept)
        for (end in listOf("disabled", "passed")) ask("null", "SKIPPED", notRun("it was left out"), "-Pend=$end")
        ask("RAN", EXECUTED, "BLOCKED: left.txt is not as :first left it in this build", "meddler")
        Files.writeString(data, "bad  one")
        ask("FAILED", FAILED, null)
        ask("FAILED", FAILED, null, kept = true)
        // An action behind the last word has failed, and so has the task.
        Files.writeString(data, "good one")
        ask("RAN", FAILED, null, "-Pend=late")
    }
}
