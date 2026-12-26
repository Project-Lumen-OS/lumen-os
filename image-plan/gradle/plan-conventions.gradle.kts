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
import org.lumen.gradle.suite.WorkerExec

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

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

    @TaskAction fun render() {
        runner.javaexec {
            classpath = runtime
            mainClass.set("org.lumen.imageplan.RegistryKt")
            args(module.file("registry.toml").get().asFile, destination.get().asFile)
            jvmArgs("-Duser.language=en", "-Duser.country=US", "-Duser.timezone=UTC", "-Dfile.encoding=UTF-8")
        }.assertNormalExitValue()
        Snapshot.check(destination.get().asFile, Snapshot.reports, module.get().asFile)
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
        val registry = layout.projectDirectory.file("registry.toml")
        val operations = layout.projectDirectory.file("app-operations.tsv")
        val revisions = layout.projectDirectory.file("revisions.tsv")
        val planInputs = files(registry, operations, revisions)
        // Planner.load reads these exact siblings. Register each as required, rather
        // than as a file collection that can snapshot successfully with missing entries.
        fun Task.requirePlannerInputs() {
            inputs.file(registry).withPropertyName("registry").withPathSensitivity(PathSensitivity.RELATIVE)
            inputs.file(operations).withPropertyName("appOperations").withPathSensitivity(PathSensitivity.RELATIVE)
            inputs.file(revisions).withPropertyName("revisions").withPathSensitivity(PathSensitivity.RELATIVE)
        }
        val compileMain = tasks.register<KotlinJar>("compileImagePlan") {
            // The reader of the models, which is the project :models of the root build. No part of an image waits for a library of that build.
            sources.from(fileTree("src/main/kotlin") { include("**/*.kt") }, fileTree("../tools/models/src/main/kotlin") { include("**/*.kt") })
            libraries.from(common)
            jar.set(mainOut)
            classpath = files(compiler)
        }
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
        tasks.register<WorkerExec>("reviewedReport") {
            group = "planning"
            description = "Name what the tables of the registry give now and nobody has reviewed, and write Reviewed.kt as it would be to build/reviewed. Changes no source."
            dependsOn(compileMain)
            val dest = layout.buildDirectory.dir("reviewed").get().asFile
            doNotTrackState("a person asks for it, to look at the tables as they are now")
            classpath = files(stdlib, mainOut)
            mainClass.set("org.lumen.imageplan.ReviewedReportKt")
            args(location.asFile, dest)
            doFirst {
                clear(dest)
                dest.mkdirs()
            }
        }
        val hits = gradle.sharedServices.registerIfAbsent("planHits", PlanHits::class.java) {}
        listener.onTaskCompletion(hits)
        Unit
    }
}

apply<PlanConventions>()
