import org.lumen.gradle.suite.KotlinJar
import org.lumen.gradle.suite.SuiteKind.ADAPTER
import org.lumen.gradle.suite.SuiteRun
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// Checks of the tasks that start the pinned EROFS programs, on neutral trees only.
// A module of its own, because packaging-checks.jar is compiled without the packaging tasks.
val erofsLib = requireNotNull(gradle.gradleHomeDir).resolve("lib")
// The JAR that the tasks themselves are registered from, not a second build of it.
val erofsTasks = files(buildscript.configurations.getByName("classpath"))
require(erofsTasks.files.any { it.name == "packaging-tasks.jar" }) { "BLOCKED: packaging tasks absent" }
val erofsModules = files(extra["packagingChecks"], extra["packagingClasses"], erofsTasks)
val erofsLibraries = extra["packagingLibraries"] as FileCollection
val erofsRegistry = extra["teachingRegistry"] as File // and the tables beside it, no real ones
val erofsTables = extra["teachingTables"] as FileTree
// ProjectBuilder calls the real task actions. It needs the complete distribution, of the version in use.
val erofsGradle = fileTree(erofsLib) { include("*.jar", "plugins/*.jar") }
val erofsSources = fileTree("src/paxErofsTest/kotlin") { include("**/*.kt") }
val erofsJar = layout.buildDirectory.file("classes/pax-erofs.jar")

val compilePaxErofs = tasks.register<KotlinJar>("compilePaxErofs") {
    group = "verification"
    description = "Compile the checks of the EROFS packing tasks against the packaging classes in use."
    sources.from(erofsSources)
    libraries.from(erofsModules, erofsGradle)
    friends.from(erofsModules)
    moduleName.set("pax-erofs")
    jar.set(erofsJar)
    maxHeapSize = "512m"
}

suites.add("paxErofsTest", ADAPTER, "org.lumen.gradle.erofs.paxpack.PaxErofsTestKt")
tasks.register<SuiteRun>("paxErofsTest") {
    group = "verification"
    description = "Run the pinned EROFS programs on neutral trees and refuse every faulty run (-PpaxErofsCase=id,id)."
    dependsOn(compilePaxErofs)
    val selection = providers.gradleProperty("paxErofsCase").orElse("all")
    inputs.files(erofsTables).withPathSensitivity(PathSensitivity.RELATIVE)
    asksHost.set(true) // the pinned programs
    classpath = files(erofsJar, erofsModules, erofsLibraries, erofsGradle)
    mainClass.set("org.lumen.gradle.erofs.paxpack.PaxErofsTestKt")
    maxHeapSize = "512m"
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED") // ProjectBuilder on JDK 21
    takes(listOf(erofsRegistry, scratch.get().asFile, selection.get()))
}
