import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.security.MessageDigest
import java.util.HexFormat
import java.util.UUID
import javax.xml.parsers.DocumentBuilderFactory
import org.gradle.api.tasks.testing.*
import org.lumen.gradle.suite.SuiteKind.LANE
import org.lumen.gradle.suite.isolated
import org.lumen.gradle.suite.suites
import org.lumen.tracks.gateproof.GateReceipt
import org.w3c.dom.Element

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

apply(plugin = "java-base")

// The lane plan: the cases of the registry and the planner as JUnit methods, contracts/plan.tsv names each one with its method. The gate is planTest.
// It counts what JUnit has run in this very build, by its events and by its XML, so a case that is gone, skipped or new is a failure.
// JUnit comes from outside, so `check` asks the same cases without it, see planCases. The apps have their tests beside them, see docs/TESTING.md.

class ExactResults(private val expected: Set<String>) : TestListener {
    private val seen = mutableListOf<String>()
    private var summary: TestResult? = null
    override fun beforeSuite(suite: TestDescriptor) = Unit
    override fun beforeTest(test: TestDescriptor) = Unit
    override fun afterSuite(suite: TestDescriptor, result: TestResult) {
        if (suite.parent == null) summary = result
    }
    override fun afterTest(test: TestDescriptor, result: TestResult) {
        if (result.resultType == TestResult.ResultType.SUCCESS) seen.add("${test.className}#${test.name}")
    }
    fun checkRun() {
        val r = checkNotNull(summary) { "BLOCKED: no completion event" }
        check(r.failedTestCount == 0L && r.resultType != TestResult.ResultType.FAILURE) { "FAIL: test failure" }
        check(r.skippedTestCount == 0L) { "SKIPPED: required test not executed" }
        check(expected.isNotEmpty() && seen.size == expected.size && seen.toSet() == expected &&
            r.testCount == seen.size.toLong() && r.successfulTestCount == r.testCount) {
            "BLOCKED: expected ${expected.size} exact tests, completed ${seen.size}; missing=${expected - seen.toSet()}, extra=${seen.toSet() - expected}"
        }
    }
}

/** The cases in the XML of JUnit under [folder] are [expected], each once and without a fault. */
fun exactXml(folder: File, expected: Set<String>) {
    val factory = DocumentBuilderFactory.newInstance().apply {
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        isXIncludeAware = false
        isExpandEntityReferences = false
    }
    val actual = folder.listFiles().orEmpty().filter { it.extension == "xml" }.flatMap { file ->
        require(Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS))
        val suite = factory.newDocumentBuilder().parse(file).documentElement
        val cases = suite.getElementsByTagName("testcase")
        check(suite.tagName == "testsuite" && cases.length > 0 && suite.getAttribute("tests").toInt() == cases.length &&
            listOf("skipped", "failures", "errors").all { suite.getAttribute(it) == "0" } &&
            listOf("skipped", "failure", "error").none { suite.getElementsByTagName(it).length > 0 }) {
            "BLOCKED: inconsistent or unsuccessful JUnit XML"
        }
        List(cases.length) { (cases.item(it) as Element).run { getAttribute("classname") + "#" + getAttribute("name") } }
    }
    check(expected.isNotEmpty() && actual.sorted() == expected.sorted()) { "BLOCKED: wrong or missing JUnit XML cases" }
}

val junitPins = mapOf(
    "junit-4.13.2.jar" to "8e495b634469d64fb8acfa3495a065cbacc8a0fff55ce1e31007be4c16dc57d3",
    "hamcrest-core-1.3.jar" to "66fdef91e9739348df7a096aa384a5685f4e875584cce89386a7a47251c4d8e9"
)
// Gradle would stop here without a value as well, but for an empty one it does not say which input is meant.
fun Task.junit() = isolated("testLibraries").orElse("").map { directory ->
    require(directory.isNotBlank()) { "BLOCKED: missing isolated input: testLibraries, see docs/TESTING.md" }
    junitPins.map { (name, sha) ->
        file(directory).resolve(name).also { jar ->
            require(Files.isRegularFile(jar.toPath(), NOFOLLOW_LINKS) && jar.canonicalFile == jar.absoluteFile &&
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jar.readBytes())) == sha) { "BLOCKED: unverified input $name" }
        }
    }
}

val planTable = file("contracts/plan.tsv")
val planMethods: Map<String, String> = planTable.readLines().map { it.split('\t') }.let { rows ->
    require(rows.all { it.size == 2 && it.none(String::isBlank) }) { "BLOCKED: contracts/plan.tsv has a damaged row" }
    rows.associate { it[0] to it[1] }.also { cases ->
        require(cases.isNotEmpty() && "all" !in cases && cases.size == rows.size && cases.values.toSet().size == rows.size) { "BLOCKED: contracts/plan.tsv has a repeated case" }
    }
}
val planCase = providers.gradleProperty("planCase").orElse("all")
val selectedMethods = planCase.map { csv ->
    val names = if (csv == "all") planMethods.keys.toList() else csv.split(',')
    require(names.isNotEmpty() && names.size == names.distinct().size && names.all(planMethods::containsKey)) { "BLOCKED: invalid or empty planCase" }
    names.map(planMethods::getValue).toSet()
}
val planClasses = files(layout.buildDirectory.file("classes/plan.jar"), layout.buildDirectory.file("classes/check.jar"),
    gradle.gradleHomeDir!!.resolve("lib/kotlin-stdlib-2.4.10.jar"))
val planOutput = layout.buildDirectory.dir("classes/contracts/plan")
// A place that no other run has: a report that an earlier one left is never taken for an answer.
val planAttempt = UUID.randomUUID().toString()
val planXml = layout.buildDirectory.dir("test-results/$planAttempt/plan")
val planEvents = lazy { ExactResults(selectedMethods.get()) }

val compilePlanContracts = tasks.register<JavaCompile>("compilePlanContracts") {
    dependsOn("compilePlanTests")
    source(fileTree("contracts/plan") { include("**/*.java") })
    classpath = files(junit(), planClasses)
    destinationDirectory.set(planOutput)
    options.release.set(21)
    options.encoding = "UTF-8"
    options.compilerArgs.add("-proc:none")
}
val planJUnit = tasks.register<Test>("planJUnit") {
    dependsOn(compilePlanContracts)
    inputs.property("planCase", planCase)
    listOf(planTable, "registry.toml", "app-operations.tsv", "revisions.tsv", "../release/ota/version_codes.tsv").forEach { inputs.file(it) }
    testClassesDirs = files(planOutput)
    classpath = files(planOutput, junit(), planClasses)
    useJUnit()
    workingDir(projectDir)
    // Without a selection every method of the classes runs, also one that has no row in the table.
    if (planCase.get() != "all") filter {
        isFailOnNoMatchingTests = true
        selectedMethods.get().forEach { includeTest(it.substringBefore('#'), it.substringAfter('#')) }
    }
    failOnNoDiscoveredTests.set(true)
    reports.junitXml.required.set(true)
    reports.junitXml.outputLocation.set(planXml)
    reports.html.required.set(false)
    outputs.upToDateWhen { false }
    outputs.doNotCacheIf("requires current execution events") { true }
    addTestListener(planEvents.value)
}

suites.add("planTest", LANE)
// A Test task without sources has no actions, so what it did is asked behind it and not in it.
tasks.register("planTest") {
    group = "verification"
    description = "The cases of the registry and the planner as JUnit methods, all of them or -PplanCase=id,id. Needs -PtestLibraries."
    dependsOn(planJUnit)
    doLast {
        val state: TaskState = planJUnit.get().state
        check(state.executed && !state.skipped && !state.noSource && state.failure == null) { "BLOCKED: plan did not execute" }
        planEvents.value.checkRun()
        exactXml(planXml.get().asFile, selectedMethods.get())
        logger.lifecycle("REPORT $planAttempt/plan")
        logger.lifecycle("CONTRACT plan ${selectedMethods.get().size}/${planMethods.size} planCase=${planCase.get()}")
    }
}

// source-checks registers contractChecks later. It answers for the lanes in ci/suite-cases.tsv, and only behind the XML of this run.
tasks.matching { it.name == "contractChecks" }.configureEach {
    val own = extensions.extraProperties
    doLast {
        exactXml(planXml.get().asFile, planMethods.values.toSet())
        GateReceipt.asked(if (own.has("gatecases")) own["gatecases"] as String else null)?.write(setOf("plan"), setOf("plan"))
    }
}
