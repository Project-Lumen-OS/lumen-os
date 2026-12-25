import java.util.UUID
import org.gradle.build.event.BuildEventsListenerRegistry
import org.gradle.tooling.events.FinishEvent
import org.gradle.tooling.events.OperationCompletionListener
import org.gradle.tooling.events.task.TaskFinishEvent
import org.gradle.tooling.events.task.TaskSuccessResult
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters

import java.security.MessageDigest
import java.util.HexFormat
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

import org.gradle.work.DisableCachingByDefault
import javax.inject.Inject
import org.lumen.gradle.suite.KotlinJar
import org.lumen.gradle.suite.SuiteKind.PLANNER
import org.lumen.gradle.suite.SuiteRun
import org.lumen.gradle.suite.isolated
import org.lumen.gradle.suite.suites
import org.lumen.tracks.gateproof.GateReceipt

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

/**
 * The reviewed names of the cases of a task, as suite-cases.gradle.kts has left them there. Gradle gives Task.extensions away only while a task is configured,
 * so each task takes its own there. What is in them is looked up when the task runs: that script comes later.
 */
object Receipts {
    private fun given(own: ExtraPropertiesExtension): String? = if (own.has("gatecases")) own.get("gatecases") as String else null

    /** For the one JVM that does the check of the task with [own]. */
    fun hand(own: ExtraPropertiesExtension, spec: JavaExecSpec) {
        given(own)?.let { spec.systemProperty("gatecases", it) }
    }

    /** The same on a command line. */
    fun option(own: ExtraPropertiesExtension): List<String> = listOfNotNull(given(own)?.let { "-Dgatecases=$it" })

    /** Only behind a check that throws as soon as one of [cases] fails. */
    fun write(own: ExtraPropertiesExtension, cases: Set<String>) {
        GateReceipt.asked(given(own))?.write(cases, cases)
    }
}

abstract class TreeWork : DefaultTask() {
    @get:Inject abstract val runner: ExecOperations
    @get:Classpath abstract val runtime: ConfigurableFileCollection
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val declarations: ConfigurableFileCollection
    @get:Input abstract val runName: Property<String>
    @get:Internal abstract val module: DirectoryProperty
    private val own = extensions.extraProperties

    init {
        group = "verification"
        doNotTrackState("Inspect physical modes, links and bytes in a fresh private directory on each run")
    }

    protected fun launch(action: String) {
        runner.javaexec {
            classpath = runtime
            mainClass.set("org.lumen.imageplan.TreeControlsKt")
            maxHeapSize = "256m"
            args(module.get().asFile, runName.get(), action)
            Receipts.hand(own, this)
        }.assertNormalExitValue()
    }
}

@DisableCachingByDefault(because = "Controlled trees must be new")
abstract class PrepareTreeControls : TreeWork() {
    @get:OutputDirectory abstract val trees: DirectoryProperty
    @TaskAction fun prepare() = launch("prepare")
}

@DisableCachingByDefault(because = "Verify the actual on-disk files every time")
abstract class VerifyTreeControls : TreeWork() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val trees: DirectoryProperty
    @get:OutputFile abstract val report: RegularFileProperty
    @TaskAction fun verify() = launch("verify")
}

@DisableCachingByDefault(because = "Mutations use fresh test directories")
abstract class TreeNegativeTests : TreeWork() {
    @TaskAction fun test() = launch("reject")
}

// Compile offline with the compiler and stdlib from the verified Gradle distribution.
// A distribution change requires a fresh tool inventory, not dynamic dependency resolution.
// The review snapshots are checked even on a cache hit, before and after the pure render.
object Snapshot {
    val inputs = setOf("app-operations.tsv", "registry.toml", "revisions.tsv")
    val reports = setOf("apps.tsv", "hardware.tsv", "installer-review.tsv", "live-rules.tsv", "trace.tsv")

    /** The digests have one place, which is compiled into the planner. They are looked at before that too, so here it is read as text. */
    private fun reviewed(module: File): Map<String, String> = Regex("\"([a-z./-]+)\" to \"([0-9a-f]{64})\"")
        .findAll(module.resolve("src/main/kotlin/org/lumen/imageplan/Reviewed.kt").readText()).associate { it.groupValues[1] to it.groupValues[2] }

    fun check(dir: File, names: Set<String>, module: File) {
        val pins = reviewed(module)
        require(dir.canonicalFile == dir && dir.isDirectory) { "unsafe snapshot directory" }
        for (name in names) {
            val file = dir.resolve(name).toPath()
            require(Files.isRegularFile(file, NOFOLLOW_LINKS) && Files.getAttribute(file, "unix:nlink") == 1 &&
                sha256(file.toFile()) == pins.getValue(name)) { "missing or unreviewed snapshot: $name. See :image-plan:reviewedReport" }
        }
    }
    fun sha256(file: File): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file.readBytes()))
}

@CacheableTask
abstract class RenderRegistry : DefaultTask() {
    @get:Inject abstract val runner: ExecOperations
    @get:Classpath abstract val runtime: ConfigurableFileCollection
    @get:Input abstract val toolchain: Property<String>
    @get:Internal abstract val module: DirectoryProperty // the three named inputs below
    @get:OutputDirectory abstract val destination: DirectoryProperty
    private val own = extensions.extraProperties

    @TaskAction fun render() {
        runner.javaexec {
            classpath = runtime
            mainClass.set("org.lumen.imageplan.RegistryKt")
            args(module.file("registry.toml").get().asFile, destination.get().asFile)
            jvmArgs("-Duser.language=en", "-Duser.country=US", "-Duser.timezone=UTC", "-Dfile.encoding=UTF-8")
        }.assertNormalExitValue()
        Snapshot.check(destination.get().asFile, Snapshot.reports, module.get().asFile)
        Receipts.write(own, Snapshot.reports)
    }
}

// Count real Gradle outcomes, not matches of content hashes or the success of the consumer.
abstract class PlanHits : BuildService<BuildServiceParameters.None>, OperationCompletionListener, AutoCloseable {
    private val counts = sortedMapOf<String, Int>()
    @Synchronized override fun onFinish(event: FinishEvent) {
        if (event !is TaskFinishEvent) return
        val name = event.descriptor.taskPath.substringAfterLast(":")
        if (name != "planRegistry") return
        val result = event.result
        val outcome = when {
            result !is TaskSuccessResult -> "other"
            result.isFromCache -> "cache"
            result.isUpToDate -> "unchanged"
            else -> "executed"
        }
        counts[outcome] = (counts[outcome] ?: 0) + 1
    }
    @Synchronized override fun close() {
        if (counts.isNotEmpty()) println("LUMEN CACHE " + listOf("cache", "unchanged", "executed", "other")
            .joinToString(" ") { "$it=${counts[it] ?: 0}" })
    }
}

class PlanConventions @Inject constructor(private val listener: BuildEventsListenerRegistry) : Plugin<Project> {
    override fun apply(project: Project) = with(project) {
        require(gradle.gradleVersion == "9.8.0" && JavaVersion.current() == JavaVersion.VERSION_21) {
            "BLOCKED: require Gradle 9.8.0 and JDK 21"
        }
        val lib = requireNotNull(gradle.gradleHomeDir).resolve("lib")
        val compiler = listOf(
            "kotlin-compiler-embeddable-2.4.10", "kotlin-stdlib-2.4.10", "kotlin-reflect-2.4.10",
            "kotlin-script-runtime-2.4.10", "kotlinx-coroutines-core-jvm-1.10.2", "annotations-24.0.1"
        ).map { lib.resolve("$it.jar") }
        require(compiler.all { Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) }) { "BLOCKED: incomplete Kotlin toolchain" }
        val stdlib = compiler.single { it.name.startsWith("kotlin-stdlib-") }
        val common = files(stdlib, compiler.single { it.name.startsWith("annotations-") })
        val mainOut = layout.buildDirectory.file("classes/plan.jar")
        val testOut = layout.buildDirectory.file("classes/check.jar")
        val registry = layout.projectDirectory.file("registry.toml")
        val operations = layout.projectDirectory.file("app-operations.tsv")
        val revisions = layout.projectDirectory.file("revisions.tsv")
        val planInputs = files(registry, operations, revisions)
        // A decision of the owner that no real model has today is asked on the teaching tables.
        val teaching = fileTree("src/test/fixtures/registry") { include("*.toml", "*.tsv") }
        // Planner.load reads these exact siblings. Register each as required, rather
        // than as a file collection that can snapshot successfully with missing entries.
        fun Task.requirePlannerInputs() {
            inputs.file(registry).withPropertyName("registry").withPathSensitivity(PathSensitivity.RELATIVE)
            inputs.file(operations).withPropertyName("appOperations").withPathSensitivity(PathSensitivity.RELATIVE)
            inputs.file(revisions).withPropertyName("revisions").withPathSensitivity(PathSensitivity.RELATIVE)
        }
        fun compile(name: String, kind: String, output: Provider<RegularFile>, cp: FileCollection) = tasks.register<KotlinJar>(name) {
            sources.from(fileTree("src/$kind/kotlin") { include("**/*.kt") })
            libraries.from(cp)
            if (kind == "test") friends.from(mainOut)
            jar.set(output)
            classpath = files(compiler)
        }
        val compileMain = compile("compileImagePlan", "main", mainOut, common)
        val compileTests = compile("compilePlanTests", "test", testOut, files(common, mainOut))
        compileTests.configure { dependsOn(compileMain) }
        val location = layout.projectDirectory
        val registryOut = layout.buildDirectory.dir("reports/registry")
        val validateRegistry = tasks.register("validateRegistryInputs") {
            requirePlannerInputs()
            doLast {
                Snapshot.check(registry.asFile.parentFile, Snapshot.inputs, registry.asFile.parentFile)
                val dir = registryOut.get().asFile
                require(dir.canonicalFile == dir && (dir.listFiles() ?: emptyArray()).all {
                    it.name in Snapshot.reports && Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) &&
                        Files.getAttribute(it.toPath(), "unix:nlink") == 1
                }) { "foreign registry output" }
            }
        }
        tasks.register<RenderRegistry>("planRegistry") {
            group = "planning"
            description = "Render the five reviewed planning tables. Never authorize installation."
            require(gradle.startParameter.excludedTaskNames.isEmpty()) { "cannot exclude snapshot checks" }
            dependsOn(validateRegistry, compileMain)
            requirePlannerInputs()
            runtime.from(stdlib, mainOut)
            module.set(layout.projectDirectory)
            toolchain.set("${gradle.gradleVersion}/Kotlin-2.4.10/${Runtime.version()}/${System.getProperty("java.vendor")}")
            destination.set(registryOut)
        }
        tasks.register<JavaExec>("reviewedReport") {
            group = "planning"
            description = "Name what the tables of the registry give now and nobody has reviewed, and write Reviewed.kt as it would be to build/reviewed. Changes no source."
            dependsOn(compileMain)
            val dest = layout.buildDirectory.dir("reviewed")
            outputs.upToDateWhen { false }
            classpath = files(stdlib, mainOut)
            mainClass.set("org.lumen.imageplan.ReviewedReportKt")
            doFirst {
                delete(dest)
                dest.get().asFile.mkdirs()
                args(location.asFile, dest.get().asFile)
            }
        }
        // Nothing else says anything about tables that nobody has reviewed.
        tasks.withType<SuiteRun>().configureEach { mustRunAfter(validateRegistry) }
        val book = project.suites
        // The gate for these cases is the JUnit lane planTest, which needs libraries from outside and compares its events. This is for check.
        book.apart("planCases", "The gate is the lane planTest.", "planTest", "org.lumen.imageplan.RegistryTestKt")
        tasks.register<SuiteRun>("planCases") {
            group = "verification"
            description = "Check the form of the registry, its models and what each of them is allowed, without JUnit (-PplanCasesCase=id,id)."
            dependsOn(compileTests)
            val selection = providers.gradleProperty("planCasesCase").orElse("all")
            requirePlannerInputs()
            inputs.files(teaching).withPropertyName("teaching").withPathSensitivity(PathSensitivity.RELATIVE)
            inputs.file("contracts/version_codes.tsv").withPropertyName("versionCodes").withPathSensitivity(PathSensitivity.RELATIVE)
            classpath = files(stdlib, mainOut, testOut)
            mainClass.set("org.lumen.imageplan.RegistryTestKt")
            maxHeapSize = "256m"
            takes(listOf(registry.asFile, selection.get()))
        }
        fun suite(name: String, entry: String) = book.add(name, PLANNER, "org.lumen.imageplan.${entry}Kt")
        // The control tests intentionally refuse existing runs. Never remove another run on retry.
        val ciEntry = generateSequence(gradle) { it.parent }.flatMap { it.startParameter.taskNames }.any { it.substringAfterLast(':') in
            setOf("ciFast", "ciPublicClone", "checkAll") }
        val defaultRun = if (ciEntry) "ci-${UUID.randomUUID()}" else "local"
        // An input from outside is a function of the task that reads it, see isolated.
        fun Task.tag() = isolated("treeRun", without = "").orElse(defaultRun).map {
            require(it.matches(Regex("[A-Za-z0-9_-]{1,48}"))) { "invalid control run" }
            it
        }
        fun Task.control() = tag().map { id ->
            // Gradle may create output parents before @TaskAction. Check first.
            val build = location.dir("build")
            val run = build.dir("controls-$id")
            for (file in listOf(build.asFile, run.asFile, run.dir("trees").asFile, run.file("inventory.tsv").asFile)) {
                require(!Files.isSymbolicLink(file.toPath())) { "linked control path" }
            }
            run
        }
        tasks.withType<TreeWork>().configureEach {
            dependsOn(compileTests)
            module.set(location)
            runName.set(tag())
            declarations.from(planInputs, teaching)
            runtime.from(stdlib, mainOut, testOut)
        }
        val prepare = tasks.register<PrepareTreeControls>("prepareTreeControls") {
            description = "Stage the reviewed app paths with explicit non-APK controls. Requires a fresh treeRun."
            trees.set(control().map { it.dir("trees") })
        }
        suite("verifyTreeControls", "TreeControls")
        tasks.register<VerifyTreeControls>("verifyTreeControls") {
            description = "Verify the complete staged controls and write a non-release inventory."
            trees.set(prepare.flatMap { it.trees })
            report.set(control().map { it.file("inventory.tsv") })
        }
        suite("treeNegativeTests", "TreeControls")
        tasks.register<TreeNegativeTests>("treeNegativeTests") {
            description = "Reject mismatched inputs and damaged trees. Check Store independence and target bindings."
        }
        val hits = gradle.sharedServices.registerIfAbsent("planHits", PlanHits::class.java) {}
        listener.onTaskCompletion(hits)
        Unit
    }
}

apply<PlanConventions>()
