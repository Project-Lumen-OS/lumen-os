import org.lumen.gradle.suite.SuiteKind.ADAPTER
import org.lumen.gradle.suite.SuiteRun
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// When the answer of a suite is kept and when it is not. The JAR is the one that the suites themselves are registered from.
val suiteTypes = files(buildscript.configurations.getByName("classpath"))
val suiteRuntime = files(extra["packagingChecks"], extra["packagingClasses"], extra["packagingLibraries"])
suites.add("suiteRunTest", ADAPTER, "org.lumen.imageplan.suiterun.SuiteRunTestKt")
tasks.register<SuiteRun>("suiteRunTest") {
    group = "verification"
    description = "Keep the answer of a neutral suite only for the same bytes, and never for a gate (-PsuiteRunCase=id,id). Nested builds."
    dependsOn("compilePackagingChecks")
    val selection = providers.gradleProperty("suiteRunCase").orElse("all")
    val home = requireNotNull(gradle.gradleHomeDir)
    inputs.files(suiteTypes).withPathSensitivity(PathSensitivity.RELATIVE)
    classpath = suiteRuntime
    mainClass.set("org.lumen.imageplan.suiterun.SuiteRunTestKt")
    maxHeapSize = "128m"
    host.from(fileTree(home))
    takes(listOf(home, suiteTypes.files.single { it.name == "packaging-tasks.jar" }, scratch.get().asFile, selection.get()))
}
