import org.lumen.gradle.suite.CheckAllPlan
import org.lumen.gradle.suite.SuiteKind.LANE
import org.lumen.gradle.suite.SuiteRun
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// What `check` asks, and how a task asks for suites as gates. Which suites there are is said where they are registered, see SuiteBook.
// Which of them has to run again after a change is decided by Gradle: every suite declares what it reads.
val book = suites
val everySuite by lazy { book.names() }
tasks.register("suiteBook") {
    group = "verification"
    description = "Hold the book of the suites to the tasks, their start classes and ci/suite-cases.tsv, so that no check is left out without a word. Runs no suite."
    // The book is about the tasks, so it is asked while they are configured. Only the answer goes into the configuration cache.
    val faults = objects.listProperty<String>()
    val own = this
    gradle.taskGraph.whenReady {
        if (!hasTask(own)) return@whenReady
        val listed = CheckAllPlan.listed(file("ci/suite-cases.tsv").readLines().drop(1))
        faults.set(book.faults() + (listed - tasks.names).map { "ci/suite-cases.tsv has cases of $it, which is no task" } +
            (everySuite - listed).map { "$it is in the book and has no row in ci/suite-cases.tsv" })
    }
    doLast {
        check(faults.get().isEmpty()) { "BLOCKED: the book of the suites does not fit this checkout, see ADDING_A_MODEL.md\n${faults.get().joinToString("\n")}" }
    }
}
// The kept answer of a suite is none for a gate. Whoever asks for gates says so here, and they run in his build, see SuiteRun. The word of
// a task counts only if the task is in the graph. It may be configured for a look at it alone, as isolatedReaders does.
val demandedGates = mutableSetOf<String>()
extra["demandedGates"] = demandedGates
tasks.configureEach { extensions.extraProperties["demandedGates"] = demandedGates }
val demandGates: (Task, () -> Collection<String>) -> Unit = { task, names -> gradle.taskGraph.whenReady { if (hasTask(task)) demandedGates += names() } }
extra["demandGates"] = demandGates

fun Task.requireGates(names: Collection<String>) {
    require(names.isNotEmpty() && everySuite.containsAll(names))
    // Every suite names its diagnostic selection <suite>Case.
    require(providers.gradlePropertiesPrefixedBy("").get().keys.none { it.endsWith("Case") }) { "BLOCKED: no narrowing required suites" }
    require(generateSequence(gradle) { it.parent }.all { it.startParameter.excludedTaskNames.isEmpty() }) { "BLOCKED: no excluded tasks" }
    dependsOn(names)
    demandGates(this) { names }
    doLast {
        for (gate in names) {
            val result = tasks.named(gate).get().state
            check(result.executed && !result.skipped && !result.noSource && result.failure == null) {
                "BLOCKED: missing required gate $gate"
            }
        }
        logger.lifecycle("SELECT completed ${names.sorted().joinToString(",")}")
    }
}
// The one set of checks that everybody can ask: whatever is a function of these sources. No input from outside, no program of the host, no
// nested build and no image. A suite of the type SuiteRun belongs to it without a word. A developer runs it as `check`, where the answers are
// kept for the same bytes. ciFast, ciPublicClone and standaloneBuild ask the same names, each of them anew, see ci/local.gradle.kts.
val sourceChecks: Provider<Set<String>> = providers.provider {
    setOf("planRegistry", "planCases", "paxProfileTest", "appPackageTest", "suiteBookTest", "suiteBook", "ciContracts", "isolatedReaders") +
        tasks.withType<SuiteRun>().filter { it.name in everySuite && it.host.isEmpty && !it.asksHost.get() }.map { it.name }
}
extra["sourceChecks"] = sourceChecks
tasks.named("check") {
    description = "The fast checks of these sources: the plan, the layers, the suites around packaging and the tables. No input from outside. A pull request is asked the same."
    dependsOn(sourceChecks, "modelTables")
}
tasks.register("contractChecks") {
    group = "verification"
    description = "The JUnit lane of the planner, planTest. The apps have their tests beside them: ./gradlew hostTests of the whole build."
    requireGates(book.names(LANE))
}
