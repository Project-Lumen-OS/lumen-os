import org.lumen.gradle.suite.SuiteKind.ADAPTER
import org.lumen.gradle.suite.SuiteRun
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// Checks of the ext4 reader, with which an image reads the files of its base.
val baseTreeRuntime = files(extra["packagingClasses"], extra["packagingLibraries"])
val baseTreeChecks = files(extra["packagingChecks"])
val baseTreeRegistry = extra["teachingRegistry"] as File

suites.add("ext4ReadTest", ADAPTER, "org.lumen.imageplan.ext4reader.Ext4ReadTestKt")
tasks.register<SuiteRun>("ext4ReadTest") {
    group = "verification"
    description = "Read small neutral ext4 images, sound and damaged, and write their trees (-Pext4ReadCase=id,id)."
    dependsOn("compilePackagingChecks")
    val selection = providers.gradleProperty("ext4ReadCase").orElse("all")
    val fixtures = layout.projectDirectory.dir("src/packagingTest/ext4")
    inputs.dir(fixtures).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(baseTreeRegistry).withPathSensitivity(PathSensitivity.RELATIVE)
    classpath = baseTreeChecks + baseTreeRuntime
    mainClass.set("org.lumen.imageplan.ext4reader.Ext4ReadTestKt")
    maxHeapSize = "256m"
    takes(listOf(fixtures.asFile, scratch.get().asFile, baseTreeRegistry, selection.get()))
}
