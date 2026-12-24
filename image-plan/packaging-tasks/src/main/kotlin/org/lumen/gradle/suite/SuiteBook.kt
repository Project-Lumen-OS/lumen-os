// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.suite

import java.io.File
import java.util.SortedSet
import org.gradle.api.Project
import org.gradle.api.tasks.JavaExec

/** The book of this project, made by whoever asks first. */
val Project.suites: SuiteBook get() = extensions.findByType(SuiteBook::class.java) ?: extensions.create("suites", SuiteBook::class.java, this)

/** What a suite stands on. */
enum class SuiteKind {
    /** Exact JUnit methods against a list, a lane of contracts/. contractChecks answers for all of them. */
    LANE,

    /** The checks of ci.jar. */
    CI,

    /** The checks of the planner itself. Most of them need inputs from outside. */
    PLANNER,

    /** The checks around packaging that need only the classes of the planner. */
    PACKAGING,

    /** The packaging adapter and what stands on it. */
    ADAPTER,
}

/** One suite. [starts] are the main classes that it runs, in its own JVM or in a nested build. A lane and the checks of ci.jar name none. */
class Suite(val name: String, val kind: SuiteKind, val starts: List<String>)

/** A check that is no suite of a complete run, and [why]. The suite [near] holds the same code there. */
class Apart(val name: String, val why: String, val near: String?, val starts: List<String>)

/**
 * The one list of the suites of this build. Whoever registers a suite adds it here and says its [SuiteKind] and what it starts. The gates of a complete run,
 * and with them checkAll, come from these entries. What a suite reads is no matter of this list: its task declares it, and Gradle decides by that when to ask again.
 */
open class SuiteBook(private val project: Project) {
    private val suites = sortedMapOf<String, Suite>()
    private val apart = sortedMapOf<String, Apart>()
    private var read = false

    private fun open(what: String) = require(!read) { "BLOCKED: $what comes after the list of suites was read. Apply its script before gradle/source-checks.gradle.kts" }

    fun add(name: String, kind: SuiteKind, vararg starts: String) {
        open("suite $name")
        require(name !in apart && suites.put(name, Suite(name, kind, starts.asList())) == null) { "BLOCKED: suite $name is registered twice" }
    }

    /** A task that looks like a suite and is none, because [why]. */
    fun apart(name: String, why: String, near: String? = null, vararg starts: String) {
        open("check $name")
        require(name !in suites && apart.put(name, Apart(name, why, near, starts.asList())) == null) { "BLOCKED: check $name is registered twice" }
    }

    /** The suites of [kinds], or all of them. */
    fun names(vararg kinds: SuiteKind): SortedSet<String> {
        read = true
        return suites.values.filter { kinds.isEmpty() || it.kind in kinds }.map { it.name }.toSortedSet()
    }

    /** Where the entries, the tasks and the sources do not agree. Empty if all is well. */
    fun faults(): List<String> {
        val main = project.tasks.withType(JavaExec::class.java).names.associateWith { project.tasks.named(it, JavaExec::class.java).get().mainClass.orNull }
        return bookFaults(suites.values, apart.values, project.tasks.names.associateWith { main[it] }, project.tasks.withType(SuiteRun::class.java).names, project.projectDir)
    }
}

/** The suites are named so. A JUnit lane and a compiler are parts of one. */
private val LIKELY = Regex("(?!compile).+(Test|Tests)")

/**
 * The same for any entries. [tasks] are all tasks of the build, each with the class that it starts, and [runs] those of them with the type SuiteRun. A task that
 * starts a class of the test sources of [module] is a check, whatever its name is. A suite whose class never compares its cases would lose one without a word.
 */
fun bookFaults(suites: Collection<Suite>, apart: Collection<Apart>, tasks: Map<String, String?>, runs: Set<String>, module: File): List<String> {
    val known = (suites.map { it.name } + apart.map { it.name }).toSet()
    val sources = module.resolve("src").list().orEmpty().sorted().map { "src/$it/kotlin" } + "packaging-tasks/src/test/kotlin"
    fun text(main: String, places: List<String>) = places.map { module.resolve("$it/${main.removeSuffix("Kt").replace('.', '/')}.kt") }.firstOrNull(File::isFile)?.readText()
    val tested = sources.filter { place -> place.split('/').any { it == "test" || it.endsWith("Test") } }
    val likely = runs + tasks.filter { (name, main) -> LIKELY.matches(name) || main != null && text(main, tested) != null }.keys
    val started = suites.associate { suite -> suite.name to (suite.starts + listOfNotNull(tasks[suite.name])).distinct() } + apart.associate { it.name to it.starts }
    return (likely.toSortedSet() - known).map { "$it looks like a suite and is not in the book: add it, or say with apart why it is none" } +
        (known - tasks.keys).map { "$it is in the book and no task" } +
        suites.filter { it.kind != SuiteKind.CI && tasks[it.name] != null && tasks[it.name] !in it.starts }.map { "${it.name} runs ${tasks[it.name]} and says it starts ${it.starts}" } +
        apart.filter { check -> check.near != null && suites.none { it.name == check.near } }.map { "${it.name} is near ${it.near}, which is no suite" } +
        started.flatMap { (name, classes) -> classes.filter { text(it, sources + "ci/src") == null }.map { "$name starts $it, which no source has" } } +
        suites.flatMap { suite -> started.getValue(suite.name).filter { main -> text(main, sources + "ci/src")?.contains("GateReceipt.asked()") == false }
            .map { "${suite.name} starts $it, which never compares its cases with ci/suite-cases.tsv" } }
}
