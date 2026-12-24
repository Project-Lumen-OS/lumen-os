import javax.inject.Inject
import org.gradle.build.event.BuildEventsListenerRegistry
import org.lumen.gradle.suite.CheckAllEnds
import org.lumen.gradle.suite.CheckAllPlan
import org.lumen.gradle.suite.IsolatedInputs
import org.lumen.gradle.suite.KotlinJar
import org.lumen.gradle.suite.SuiteKind.CI
import org.lumen.gradle.suite.SuiteKind.LANE
import org.lumen.gradle.suite.WorkerExec
import org.lumen.gradle.suite.isolated
import org.lumen.gradle.suite.isolatedFaults
import org.lumen.gradle.suite.isolatedInputs
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// No repositories or plugin downloads. Use the same distribution as compileImagePlan.
val ciLib = requireNotNull(gradle.gradleHomeDir).resolve("lib")
val ciKotlin = listOf("kotlin-stdlib-2.4.10", "annotations-24.0.1").map { ciLib.resolve("$it.jar") }
val ciCp = files(layout.buildDirectory.file("classes/plan.jar"), ciKotlin, ciLib.resolve("gson-2.13.1.jar"))
val ciJar = layout.buildDirectory.file("classes/ci.jar")
val ciSources = fileTree("ci/src") { include("**/*.kt") }

// The suites of this directory. ciLiveTests needs an isolated local worker, which no pull request has.
for (suite in listOf("ciContracts", "ciRecovery", "ciLiveTests", "imageRunTest")) suites.add(suite, CI)

// Only the compiler output is reusable. The checks that run it stay uncacheable, see localCi.
val compileLocalCi = tasks.register<KotlinJar>("compileLocalCi") {
    dependsOn("compileImagePlan")
    sources.from(ciSources)
    libraries.from(ciCp)
    friends.from(layout.buildDirectory.file("classes/plan.jar"))
    jar.set(ciJar)
    maxHeapSize = "512m"
}

fun localCi(name: String, entry: String, vararg params: String) = tasks.register<WorkerExec>(name) {
    group = "Local verification"
    dependsOn(compileLocalCi)
    classpath = files(ciJar, ciCp)
    mainClass.set("org.lumen.ci.${entry}Kt")
    workingDir = projectDir
    args(*params)
    outputs.doNotCacheIf("never reuse observations, receipts or state") { true }
    outputs.upToDateWhen { false }
}
localCi("ciContracts", "Checks")
localCi("ciRecovery", "Recovery")

localCi("checkTestKeyDirectory", "KeyPaths").configure {
    val directory = providers.gradleProperty("labDir")
    description = "Validate an empty local test volume without generating any credentials."
    doFirst {
        require(directory.isPresent) { "BLOCKED: labDir required" }
        args(directory.get())
    }
}

// Only the two offline test entry points share this implementation. A direct retry requires exactly one tag.
for ((taskName, command) in mapOf("ciSandbox" to "publish", "liveCatalogSync" to "sync", "recoverLive" to "recover")) {
    localCi(taskName, "Worker", command).configure {
        val location = providers.gradleProperty("labDir")
        val tag = providers.gradleProperty("labTag").orElse("")
        val stock = providers.gradleProperty("labStock").orElse("")
        val commit = isolated("labCommit").orElse("")
        doFirst {
            require(!System.getenv().containsKey("GITHUB_ACTIONS") && !System.getenv().containsKey("CI"))
            require(location.isPresent) { "BLOCKED: private local test directory required" }
            args(location.get(), tag.get(), stock.get(), commit.get())
        }
    }
}

localCi("ciLiveTests", "Chain").configure {
    val commit = isolated("labCommit")
    doFirst {
        require(!System.getenv().containsKey("GITHUB_ACTIONS") && !System.getenv().containsKey("CI"))
        require(commit.orNull?.matches(Regex("[0-9a-f]{40}")) == true) { "BLOCKED: labCommit required" }
        args(commit.get())
    }
}

@Suppress("UNCHECKED_CAST")
val demandGates = extra["demandGates"] as (Task, () -> Collection<String>) -> Unit
// Every suite of the book and not a second list of them. A script that adds one has to be applied before this one.
val requiredSuites: Set<String> = suites.names()
// The gates beside the book.
val everyGate: Set<String> = requiredSuites + listOf("planRegistry", "contractChecks", "apps", "storeModules")
// Whoever compares his cases himself, and so has rows in suite-cases.tsv. The rows of the lanes are those of contractChecks.
extra["caseOwners"] = everyGate - suites.names(LANE)

// Each of these takes as long as many others together. Started last they decide how long the whole run is, so they and what they
// need come first. Only an order of preference: it adds no task to a run and waits for none.
val longest = listOf("imageTasksTest", "suiteRunTest")
tasks.configureEach { if (name in requiredSuites && name !in longest) shouldRunAfter(longest) }

// What `check` asks, see gradle/source-checks.gradle.kts. ciFast and ciPublicClone, the gate of a pull request, ask it too and have no list of their own.
@Suppress("UNCHECKED_CAST")
val sourceChecks = extra["sourceChecks"] as Provider<Set<String>>
// The two checks on control trees come on top. They refuse what an earlier run has left and need a new treeRun each time, which `check` does not have.
val cloneGates: Provider<Set<String>> = sourceChecks.map { it + setOf("treeNegativeTests", "verifyTreeControls") }

/** Every suite names its diagnostic selection <suite>Case. A gate takes none. */
fun refuseNarrowing() = require(providers.gradlePropertiesPrefixedBy("").get().keys.none { it.endsWith("Case") }) { "BLOCKED: no narrowing required suites" }

for ((entry, word) in mapOf("ciFast" to "fast", "ciPublicClone" to "public_clone")) tasks.register(entry) {
    group = "Local verification"
    description = "What `check` asks, each of it anew, and the two checks on control trees. A pull request is asked this. No input from outside."
    demandGates(this) { cloneGates.get() }
    dependsOn(providers.provider {
        refuseNarrowing()
        cloneGates.get()
    })
    require(generateSequence(gradle) { it.parent }.none { it.startParameter.isContinueOnFailure }) {
        "BLOCKED: a rejected common input must stop all its consumers"
    }
    require(generateSequence(gradle) { it.parent }.all { it.startParameter.excludedTaskNames.isEmpty() }) { "BLOCKED: no excluded tasks" }
    doLast {
        val gates = cloneGates.get()
        for (id in gates) {
            val state = tasks.getByName(id).state
            check(state.executed && !state.noSource && state.failure == null && (!state.skipped ||
                (id == "planRegistry" && state.upToDate))) { "BLOCKED: mandatory gate $id" }
        }
        logger.lifecycle("CI40 COMPLETED $word gates=${gates.joinToString(",")} release=false")
    }
}

/** The isolated inputs of this run by their names. A wrong one is refused before Gradle visits any task that reads it, and is not taken for a missing one. */
fun givenInputs(): Set<String> {
    refuseNarrowing()
    require(System.getenv("CI") == null && System.getenv("GITHUB_ACTIONS") == null) {
        "BLOCKED: checkAll is for an isolated computer of its own; no signing in Actions"
    }
    // This checks the form only. Whoever reads an input still holds what is in it to his pins.
    val given = IsolatedInputs.complete.mapNotNull { (id, shape) -> providers.gradleProperty(id).orNull?.takeIf { it.isNotBlank() }?.let { id to shape.accepts(it) } }.toMap()
    val bad = given.filterValues { !it }.keys
    require(bad.isEmpty()) {
        "BLOCKED: invalid inputs: ${bad.joinToString()}" + bad.mapNotNull { id -> IsolatedInputs.complete.getValue(id).hint?.let { "; $id must be $it" } }.joinToString("")
    }
    return given.keys
}

/**
 * What each task of the build asks for. Some take an input only inside an action, and paxExportSmall has a default there: without it the suite ends green with
 * a shorter check. That is why a task gets an input only from isolated, which notes the reader. No script may read one past that, and that is looked for here.
 */
val askedInputs: Map<String, Set<String>> by lazy {
    val scripts = fileTree(projectDir) {
        include("*.gradle.kts", "gradle/*.gradle.kts", "ci/*.gradle.kts", "packaging-tasks/*.gradle.kts", "packaging-tasks/src/main/**/*.kt")
    }.files.associateBy({ it.relativeTo(projectDir).invariantSeparatorsPath }) { it.readText() }.toSortedMap()
    val faults = isolatedFaults(scripts, IsolatedInputs.complete.keys, list = "packaging-tasks/src/main/kotlin/org/lumen/gradle/suite/IsolatedInputs.kt")
    require(faults.isEmpty()) { "BLOCKED: unknown readers of isolated inputs\n${faults.joinToString("\n")}" }
    // A task says it while it is configured, so all of them are. One that refuses this kind of run, such as ciFast with --continue, reads nothing itself.
    tasks.names.toList().mapNotNull { runCatching { tasks.getByName(it) }.getOrNull() }.associate { it.name to it.isolatedInputs.keys }.filterValues { it.isNotEmpty() }
}

/** Everything that each gate needs, itself included. What is behind a task in [closed] is not known here for want of an input. */
class GateNeeds(val steps: Map<String, Set<Task>>, val closed: Set<Task>)

// Every task is asked only once: when an input was refused, Gradle 9.8.0 answers the next question about the same task with an incomplete set and
// without an error. A task may stay closed, but only one that reads an input which this run was not given.
val gateNeeds by lazy {
    val known = mutableMapOf<Task, Set<Task>>()
    val closed = linkedSetOf<Task>()
    fun next(task: Task): Set<Task> = known.getOrPut(task) {
        try {
            task.taskDependencies.getDependencies(task) + task.finalizedBy.getDependencies(task)
        } catch (refused: Exception) {
            if (task.isolatedInputs.keys.none { providers.gradleProperty(it).orNull.isNullOrBlank() }) throw refused
            closed += task
            emptySet()
        }
    }
    val steps = (everyGate + sourceChecks.get()).associateWith { id ->
        val found = linkedSetOf<Task>()
        val open = ArrayDeque(listOf(tasks.getByName(id)))
        while (open.isNotEmpty()) open.removeFirst().let { if (found.add(it)) open += next(it) }
        found
    }
    val own = steps.values.flatten().filter { it.project == project }.map { it.name }.toSet()
    val faults = IsolatedInputs.faults(askedInputs, own, closed.isNotEmpty())
    require(faults.isEmpty()) { "BLOCKED: the readers of the isolated inputs are not those of a complete run\n${faults.joinToString("\n")}" }
    GateNeeds(steps, closed)
}
/** The isolated inputs that these ask for. An included build has none. */
fun Iterable<Task>.inputsFromOutside(): Map<String, String?> = isolatedInputs(filter { it.project == project })

tasks.register("isolatedReaders") {
    group = "verification"
    description = "Print which tasks ask for an isolated input. Refuse a script that reads one without a word, an input that no task of a complete run asks for, and one that a task of `check` asks for. Reads none."
    // As the book of the suites: the question is about the tasks, and only the answer goes into the configuration cache.
    val readers = objects.listProperty<String>()
    val faults = objects.listProperty<String>()
    val own = this
    gradle.taskGraph.whenReady {
        if (!hasTask(own)) return@whenReady
        // Whatever stands behind a task that is closed here for want of an input may be in the complete run or not.
        val known = gateNeeds.steps.values.flatten().map { it.name }.toSet()
        readers.set(IsolatedInputs.complete.keys.map { input ->
            val (inside, other) = askedInputs.filterValues { input in it }.keys.sorted().partition(known::contains)
            "READERS $input ${inside.joinToString(",").ifEmpty { "-" }}${if (other.isEmpty()) "" else " and beside the known part of a complete run ${other.joinToString(",")}"}"
        } + "READERS CLOSED ${gateNeeds.closed.map { it.name }.sorted()}")
        // What a pull request is asked has to work in a clone without anything beside it.
        val outside = sourceChecks.get().associateWith { gateNeeds.steps.getValue(it).inputsFromOutside().filterValues { without -> without == null }.keys }.filterValues { it.isNotEmpty() }
        faults.set(outside.map { (task, inputs) -> "$task asks for $inputs" })
    }
    doLast {
        readers.get().forEach(logger::lifecycle)
        check(faults.get().isEmpty()) { "BLOCKED: `check` needs no input from outside, and of its tasks these ask for one: ${faults.get()}" }
    }
}

extra["ciClasspath"] = files(ciJar, ciCp)
apply(from = "ci/image-run.gradle.kts")

// Every suite and gate in one run, each one whose isolated inputs are given. There is no list of them here. The book says which suites there are,
// ci/suite-cases.tsv is held against it, and the graph says what each one reads. ciFast, ciPublicClone and standaloneBuild only ask a part of the same
// once more under rules of their own, so they are not in it, and --continue is allowed here.
val checkAllStrict = providers.gradleProperty("checkAllStrict").map { it.toBooleanStrict() }.orElse(false)
val checkAllPlan by lazy {
    val given = givenInputs()
    val needs = gateNeeds.steps.mapValues { (_, steps) -> steps.inputsFromOutside() }
    val lost = CheckAllPlan.listed(file("ci/suite-cases.tsv").readLines().drop(1)) - needs.keys
    require(lost.isEmpty()) { "BLOCKED: ci/suite-cases.tsv has cases of $lost, and checkAll does not ask them. They are gone from the book of the suites or from this task" }
    CheckAllPlan(needs, given, gateNeeds.steps.filterValues { steps -> steps.any(gateNeeds.closed::contains) }.keys)
}
interface BuildEnds { @get:Inject val registry: BuildEventsListenerRegistry }
val checkAllEnds = gradle.sharedServices.registerIfAbsent("checkAll", CheckAllEnds::class.java) {}
objects.newInstance<BuildEnds>().registry.onTaskCompletion(checkAllEnds)
tasks.register("checkAll") {
    group = "verification"
    description = "Every suite and gate whose isolated inputs are given. Names the others at the end, each with the inputs that it misses, also behind a failure (use --continue). " +
        "With -PcheckAllStrict=true, as before a release, nothing may be left out and no kept answer counts."
    val own = this
    dependsOn(providers.provider {
        require(generateSequence(gradle) { it.parent }.all { it.startParameter.excludedTaskNames.isEmpty() }) { "BLOCKED: no excluded tasks" }
        require(!checkAllStrict.get() || checkAllPlan.left.isEmpty()) { "BLOCKED: checkAllStrict leaves nothing out, and here is missing\n${checkAllPlan.left.joinToString("\n")}" }
        checkAllPlan.runs
    })
    demandGates(this) { if (checkAllStrict.get()) checkAllPlan.runs else emptySet() }
    gradle.taskGraph.whenReady {
        if (!hasTask(own)) return@whenReady
        // With --dry-run no task comes to an end, and what would be left out is known already.
        if (generateSequence(gradle) { it.parent }.any { it.startParameter.isDryRun }) checkAllPlan.left.forEach { logger.lifecycle("CHECKALL $it") }
        else checkAllEnds.get().follow(checkAllPlan, own.project.buildTreePath.trimEnd(':') + ":")
    }
    doLast {
        for (name in checkAllPlan.runs) {
            val state = tasks.getByName(name).state
            check(state.executed && !state.noSource && state.failure == null && (!state.skipped || state.upToDate && (name == "planRegistry" || !checkAllStrict.get()))) { "BLOCKED: $name has checked nothing" }
        }
    }
}
