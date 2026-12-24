import org.lumen.gradle.suite.KotlinJar
import org.lumen.gradle.suite.SuiteKind.ADAPTER
import org.lumen.gradle.suite.SuiteRun
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The order from before packing against the records of the run. Values and neutral trees only: no image, packer or journal.
// A layer of its own on top: RunKey is in ci.jar, DeviceOriginBefore in packaging-adapter.jar and PreparedErofsIdentity in
// packaging-tasks.jar. None of these three knows another one, and nothing they are built from may depend on this module.
val orderLib = requireNotNull(gradle.gradleHomeDir).resolve("lib")
val orderKotlin = listOf("kotlin-stdlib-2.4.10", "annotations-24.0.1").map { orderLib.resolve("$it.jar") }
val orderPlanner = extra["packagingClasses"] as FileCollection // plan.jar and packaging-adapter.jar
val orderLibraries = extra["packagingLibraries"] as FileCollection
val orderCi = files(layout.buildDirectory.file("classes/ci.jar")).builtBy("compileLocalCi")
val orderTasks = files(buildscript.configurations.getByName("classpath"))
val orderChecks = files(extra["packagingChecks"], files(layout.buildDirectory.file("classes/check.jar")).builtBy("compilePlanTests"))
val orderJar = layout.buildDirectory.file("classes/order-key.jar")
val orderCheckJar = layout.buildDirectory.file("classes/order-key-checks.jar")
val orderDirectory = extra["teachingDirectory"] as File
val orderTables = extra["teachingTables"] as FileTree

/** [friends] are the modules whose internal types are used. ci.jar and packaging-tasks.jar are used by their public ones. */
fun compileOrder(name: String, about: String, directory: String, jar: Provider<RegularFile>, friends: FileCollection) =
    tasks.register<KotlinJar>(name) {
        group = "verification"
        description = about
        sources.from(fileTree(directory) { include("**/*.kt") })
        libraries.from(orderKotlin, friends, orderCi, orderTasks)
        this.friends.from(friends)
        moduleName.set(jar.map { it.asFile.nameWithoutExtension })
        this.jar.set(jar)
    }

val compileOrderKey = compileOrder("compileOrderKey", "Compile the comparison of an order with RunKey and DeviceOriginBefore.",
    "src/orderKey/kotlin", orderJar, orderPlanner)
val orderClasses = files(orderJar).builtBy(compileOrderKey)
val compileOrderKeyChecks = compileOrder("compileOrderKeyChecks", "Compile the neutral checks of the order.",
    "src/orderKeyTest/kotlin", orderCheckJar, files(orderClasses, orderPlanner, orderChecks))

// The only suite outside of ci/ that uses ci.jar, for the types in these two files.
suites.add("orderKeyTest", ADAPTER, "org.lumen.imageplan.orderkey.OrderKeyTestKt")
tasks.register<SuiteRun>("orderKeyTest") {
    group = "verification"
    description = "Stop at every gap in the order and every difference from it (-PorderKeyCase=id,id). Neutral trees, no image."
    dependsOn(compileOrderKeyChecks)
    val selection = providers.gradleProperty("orderKeyCase").orElse("all")
    classpath = files(orderCheckJar, orderClasses, orderPlanner, orderChecks, orderCi, orderTasks, orderLibraries)
    mainClass.set("org.lumen.imageplan.orderkey.OrderKeyTestKt")
    maxHeapSize = "384m"
    inputs.files(orderTables).withPathSensitivity(PathSensitivity.RELATIVE)
    takes(listOf(orderDirectory, scratch.get().asFile, selection.get()))
}
