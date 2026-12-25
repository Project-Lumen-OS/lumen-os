import org.lumen.gradle.suite.SuiteKind.PACKAGING
import org.lumen.gradle.suite.SuiteRun
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// What a model does not have is not in its image, and what it has is there. See Isolation.kt.
val planner = files(layout.buildDirectory.file("classes/plan.jar"), requireNotNull(gradle.gradleHomeDir).resolve("lib/kotlin-stdlib-2.4.10.jar"))

tasks.register<JavaExec>("isolation") {
    group = "verification"
    description = "Hold what each model needs, by its profile, its menu and the parts of its apps, against what its assembled packages and its plan have, in both directions. " +
        "Prints model, stock versions, base, image and the size of each optional part, and writes them to build/reports/isolation."
    dependsOn("compileImagePlan", "assembleApps")
    classpath = planner
    mainClass.set("org.lumen.imageplan.isolation.IsolationKt")
    maxHeapSize = "512m"
    args(projectDir.parentFile, layout.buildDirectory.dir("app-sources").get().asFile, layout.buildDirectory.dir("reports/isolation").get().asFile)
}
suites.add("isolationTest", PACKAGING, "org.lumen.imageplan.isolation.IsolationTestKt")
tasks.register<SuiteRun>("isolationTest") {
    group = "verification"
    description = "Put two small projectors together, plant one fault of each kind into what the build has left, and require that it is named (-PisolationCase=id,id)."
    dependsOn("compilePlanTests")
    val selection = providers.gradleProperty("isolationCase").orElse("all")
    classpath = files(planner, layout.buildDirectory.file("classes/check.jar"))
    mainClass.set("org.lumen.imageplan.isolation.IsolationTestKt")
    maxHeapSize = "128m"
    takes(listOf(scratch.get().asFile, selection.get()))
}
