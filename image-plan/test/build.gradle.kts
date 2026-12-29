// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// image-plan/test: the tests of image-plan, of its task types (packaging-tasks) and of the programs behind the workflows (ci).
//   ./gradlew :image-plan-test:check                              all of them
//   ./gradlew :image-plan-test:test --tests '*MatrixTest'         one subject, or one case: --tests '*MatrixTest.sound'
// No base, no package and no image: the files are neutral ones, and the models are the teaching ones (fixtures/teaching) or those of the checkout, see Here.kt. What starts the pinned packers of an image is
// left out with the reason where a computer has others.
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.lumen.gradle.TreeArg

plugins { id("lumen.kotlin") }

val classes = rootDir.resolve("image-plan/build/classes")
/** The programs, compiled by :image-plan as an image takes them. */
val programs = files(listOf("plan", "packaging-adapter", "ci").map { classes.resolve("$it.jar") })
/** The task types, the very JAR that the tasks of :image-plan are registered from. */
val taskTypesJar: File = rootDir.resolve("image-plan/packaging-tasks/build/classes/packaging-tasks.jar")
val taskTypes = configurations.create("taskTypes") { isCanBeConsumed = false; attributes { attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME)) } }
val distribution: File = requireNotNull(gradle.gradleHomeDir)
/** What the programs take from Gradle, and the whole of it for ProjectBuilder, which calls the real task actions. The parsers of the programs are newer than those of Gradle. */
val ofGradle = fileTree(distribution.resolve("lib")) { include("*.jar", "plugins/*.jar"); exclude("plugins/junit*", "plugins/hamcrest*", "plugins/testng*", "plugins/opentest4j*", "gson-*", "tomlj-*") }
val libraries = files(distribution.resolve("lib").listFiles().orEmpty().filter { it.name.matches(Regex("(kotlin-stdlib|commons-compress|commons-io|commons-lang3)-[0-9.]+\\.jar")) })

sourceSets.main { java.setSrcDirs(emptyList<Any>()) }
sourceSets.test { java.setSrcDirs(listOf("kotlin")) }
dependencies {
    taskTypes("org.lumen.gradle:packaging-tasks")
    testImplementation(files(programs).builtBy(":image-plan:compilePackagingAdapter", ":image-plan:compileLocalCi"))
    testImplementation(files(taskTypes))
    testImplementation(libs.gson)
    testImplementation(ofGradle)
    // The step that takes the signed files belongs to the project release, and a rehearsal of a run starts it as it is.
    testRuntimeOnly(project(":release"))
}
// Here without the names of the tasks that make them: the compiler asks while the build runs, and without a configuration cache, as in the workflows, Gradle would wait there for itself.
tasks.withType<KotlinCompile>().configureEach { friendPaths.from(programs, taskTypesJar) }

// For the tests of :release and :signer, which make their small signed packages and file systems with the same classes.
configurations.create("lab") {
    isCanBeResolved = false
    outgoing.artifact(tasks.compileTestKotlin.flatMap { it.destinationDirectory })
}

/** What a rehearsal of image.yml copies as the checkout of a computer: the workflows, the programs behind them and the tables of the models, and nothing else. */
val rehearsed = tasks.register<Sync>("rehearsedCheckout") {
    from(rootDir) {
        include(".github/workflows/*.yml", "build-logic/build.gradle.kts", "gradle/**", "image-plan/**", "tools/release/wave.tsv", "devices/**/*.toml", "devices/*/certs/platform.x509.pem", "vendors/**/*.toml")
        exclude("**/build/**", "**/.gradle/**", "**/*.md", "image-plan/src/**", "image-plan/test/**", "image-plan/ci/src/**", "image-plan/packaging-tasks/**")
    }
    into(layout.buildDirectory.dir("checkout"))
}

abstract class Given : CommandLineArgumentProvider {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val checkout: ConfigurableFileCollection
    /** The names of the tasks that a workflow can call. */
    @get:Input abstract val tasks: SetProperty<String>
    @get:Internal abstract val places: MapProperty<String, String>
    override fun asArguments() = places.get().map { (name, value) -> "-D$name=$value" } + "-Dlumen.checkout=${checkout.singleFile}" + "-Dlumen.tasks=${tasks.get().sorted().joinToString(",")}"
}

tasks.test {
    description = "The tests of the planner, the layers, the packers, the task types and the image workflow."
    // Each class has a process of its own, as many at a time as half of the workers.
    forkEvery = 1
    maxParallelForks = (gradle.startParameter.maxWorkerCount / 2).coerceAtLeast(1)
    maxHeapSize = "768m"
    systemProperty("junit.jupiter.execution.timeout.default", "15 m") // whole nested builds
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED") // ProjectBuilder on JDK 21
    // Nothing of a terminal or of one run of a workflow, which the programs would take for their own.
    setEnvironment(listOf("PATH", "HOME", "USER", "LOGNAME", "LANG", "LC_ALL", "TZ").mapNotNull { name -> providers.environmentVariable(name).orNull?.let { name to it } }.toMap() + ("JAVA_HOME" to System.getProperty("java.home")))
    systemProperty("lumen.complete", providers.gradleProperty("testsComplete").getOrElse("false"))
    // bash, git and the packers of this computer have their part in the answer.
    @Suppress("UNCHECKED_CAST") inputs.property("computer", rootProject.extra["computer"] as Provider<String>).optional(true)
    jvmArgumentProviders.add(objects.newInstance<TreeArg>().apply {
        key = "lumen.tree"
        tree = rootDir.path
        reads.from(fileTree(rootDir) {
            include("inputs.lock", "devices/ALIASES.tsv", "devices/*/model.toml", "vendors/**/*.toml", "vendors/**/image/keylayout/*", "vendors/**/image/idc/*", "image-plan/*.tsv", "image-plan/apps/places.tsv", "image-plan/gradle/images.gradle.kts", "image-plan/test/fixtures/**", "keys/public/*.x509.pem", "devices/*/certs/*.x509.pem",
                "devices/_image/bare_apps.tsv", "tools/release/store.toml", "apps/store/core_permissions.tsv", "vendors/xgimi/image/**/keylayout/**", ".github/workflows/*.yml")
            for (folder in listOf("layer", "policy", "bases", "published", "contracts")) include("image-plan/$folder/**")
        })
        // What the rows of the layers name lies anywhere in the checkout. The reviewed plans have every path.
        reads.from(fileTree(rootDir.resolve("image-plan/layer/plans")).files.flatMap { plan -> plan.readLines().flatMap { it.split('\t', ',') } }.distinct().filter { '/' in it && !it.startsWith("/") }.map(rootDir::resolve).filter { it.isFile })
    })
    jvmArgumentProviders.add(objects.newInstance<Given>().apply {
        checkout.from(rehearsed)
        tasks = provider { rootProject.tasks.names.map { ":$it" } + listOf(":image-plan", ":release").flatMap { path -> project(path).tasks.names.map { "$path:$it" } } }
        // For the nested builds of ImageTasksTest.
        places.put("lumen.gradle", distribution.path)
        places.put("lumen.testkit", layout.buildDirectory.dir("testkit").map { it.asFile.path })
        val parsers = configurations.testRuntimeClasspath.map { all -> all.filter { it.name.startsWith("gson-") || it.name.startsWith("tomlj-") }.map { it.path }.sorted() }
        places.put("lumen.packaging.classes", parsers.map { more -> (listOf("plan", "packaging-adapter").map { classes.resolve("$it.jar").path } + more).joinToString(File.pathSeparator) })
        places.put("lumen.packaging.libraries", libraries.asPath)
        places.put("lumen.packaging.tasks", provider { (listOf(taskTypesJar) + (taskTypes - files(taskTypesJar))).joinToString(File.pathSeparator) { it.path } })
    })
}
