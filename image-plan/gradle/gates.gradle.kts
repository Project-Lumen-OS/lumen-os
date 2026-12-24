import org.lumen.gradle.suite.KotlinJar
import org.lumen.gradle.suite.SuiteKind.ADAPTER
import org.lumen.gradle.suite.SuiteRun
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The plan, PackWire and PaxReceipt of one pair against faults and foreign deliveries, on neutral trees only: no image, packer or approval.
// A module of its own, because packaging-checks.jar is compiled without the packaging tasks.
val gateLib = requireNotNull(gradle.gradleHomeDir).resolve("lib")
// The JAR that the gates themselves are registered from, not a second build of it.
val gateTasks = files(buildscript.configurations.getByName("classpath"))
require(gateTasks.files.any { it.name == "packaging-tasks.jar" }) { "BLOCKED: packaging tasks absent" }
val gateModules = files(extra["packagingChecks"], extra["packagingClasses"], gateTasks)
val gateLibraries = extra["packagingLibraries"] as FileCollection
val gateRegistry = extra["teachingRegistry"] as File // and the tables beside it, no real ones
val gateTables = extra["teachingTables"] as FileTree
// ProjectBuilder calls the real task actions. It needs the complete distribution, of the version in use.
val gateGradle = fileTree(gateLib) { include("*.jar", "plugins/*.jar") }
val gateSources = fileTree("src/gatesTest/kotlin") { include("**/*.kt") }
val gateJar = layout.buildDirectory.file("classes/gates.jar")

val compileGates = tasks.register<KotlinJar>("compileGates") {
    group = "verification"
    description = "Compile the checks of the packaging contracts against the classes in use."
    sources.from(gateSources)
    libraries.from(gateModules, gateGradle)
    friends.from(gateModules)
    moduleName.set("gates")
    jar.set(gateJar)
    maxHeapSize = "512m"
}

/** A suite of this module about neutral deliveries of the layouts in the teaching tables. */
fun gate(name: String, property: String, entry: String, about: String, heap: String, configure: SuiteRun.() -> Unit = {}) {
    suites.add(name, ADAPTER, entry)
    tasks.register<SuiteRun>(name) {
        group = "verification"
        description = "$about (-P$property=id,id)."
        dependsOn(compileGates)
        val selection = providers.gradleProperty(property).orElse("all")
        inputs.files(gateTables).withPathSensitivity(PathSensitivity.RELATIVE)
        classpath = files(gateJar, gateModules, gateLibraries)
        mainClass.set(entry)
        maxHeapSize = heap
        takes(listOf(gateRegistry, scratch.get().asFile, selection.get()))
        configure()
    }
}

gate("deviceJoinTest", "deviceJoinCase", "org.lumen.gradle.erofs.devicejoin.DeviceJoinTestKt",
    "Tie the device check to the image that was read. Neutral images only", "256m")
gate("gatesTest", "gatesCase", "org.lumen.gradle.erofs.gates.GatesTestKt",
    "Refuse a delivery that the plan of its pair does not lead to, a lost, retargeted or stale link and a capability that is not the reviewed one", "512m") {
    classpath += gateGradle
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED") // ProjectBuilder on JDK 21
}
