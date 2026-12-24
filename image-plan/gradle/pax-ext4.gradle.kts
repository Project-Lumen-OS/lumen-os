import org.lumen.gradle.suite.KotlinJar
import org.lumen.gradle.suite.SuiteRun

import org.lumen.gradle.suite.SuiteKind.ADAPTER
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// Checks of PaxExt4Pack, the step from a verified archive to an ext4 image. Neutral trees only.
// A module of its own like pax-erofs, because packaging-checks.jar is compiled without the packaging tasks.
val ext4Lib = requireNotNull(gradle.gradleHomeDir).resolve("lib")
val ext4Tasks = files(buildscript.configurations.getByName("classpath"))
val ext4Modules = files(extra["packagingChecks"], extra["packagingClasses"], ext4Tasks)
val ext4Libraries = extra["packagingLibraries"] as FileCollection
val ext4Registry = extra["teachingRegistry"] as File // and the tables beside it, no real ones
val ext4Tables = extra["teachingTables"] as FileTree
val ext4Gradle = fileTree(ext4Lib) { include("*.jar", "plugins/*.jar") } // ProjectBuilder needs the complete distribution
val ext4Sources = fileTree("src/paxExt4Test/kotlin") { include("**/*.kt") }
val ext4Jar = layout.buildDirectory.file("classes/pax-ext4.jar")

val compilePaxExt4 = tasks.register<KotlinJar>("compilePaxExt4") {
    group = "verification"
    description = "Compile the checks of the ext4 packing task against the packaging classes in use."
    sources.from(ext4Sources)
    libraries.from(ext4Modules, ext4Gradle)
    friends.from(ext4Modules)
    moduleName.set("pax-ext4")
    jar.set(ext4Jar)
    maxHeapSize = "512m"
}

suites.add("paxExt4Test", ADAPTER, "org.lumen.gradle.erofs.paxext4.PaxExt4TestKt")
tasks.register<SuiteRun>("paxExt4Test") {
    group = "verification"
    description = "Run the pinned programs of e2fsprogs on neutral trees and refuse every faulty run (-PpaxExt4Case=id,id)."
    dependsOn(compilePaxExt4)
    val selection = providers.gradleProperty("paxExt4Case").orElse("all")
    inputs.files(ext4Tables).withPathSensitivity(PathSensitivity.RELATIVE)
    asksHost.set(true) // the pinned programs
    classpath = files(ext4Jar, ext4Modules, ext4Libraries, ext4Gradle)
    mainClass.set("org.lumen.gradle.erofs.paxext4.PaxExt4TestKt")
    maxHeapSize = "768m"
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED") // ProjectBuilder on JDK 21
    takes(listOf(ext4Registry, scratch.get().asFile, selection.get()))
}
