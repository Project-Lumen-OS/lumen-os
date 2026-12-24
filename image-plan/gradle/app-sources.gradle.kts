import org.lumen.gradle.apps.AssembleApps
import org.lumen.gradle.suite.SuiteKind.PACKAGING
import org.lumen.gradle.suite.SuiteRun
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The source trees of the apps, out of apps/, vendors/ and devices/ of this checkout. README-apps.md says how an app is put together.
val planner = files(layout.buildDirectory.file("classes/plan.jar"), requireNotNull(gradle.gradleHomeDir).resolve("lib/kotlin-stdlib-2.4.10.jar"))

tasks.register<AssembleApps>("assembleApps") {
    group = "lumen"
    description = "Put the source tree of every package together that an image needs, or of -Papp=LumenHome,Projector-g0111,... Leaves one directory for each key of apps/packages.tsv in build/app-sources/trees."
    dependsOn("compileImagePlan")
    runtime.from(planner)
    checkout.set(layout.projectDirectory.dir(".."))
    packages.set("image-plan/apps/packages.tsv")
    takes(listOf("apps", "devices", "image-plan/apps/packages.tsv", "keys/public", "support/apps", "vendors"), without = listOf("apps/sdk", "apps/third_party"))
    registry.set(layout.projectDirectory.file("registry.toml"))
    tables.from("app-operations.tsv", "revisions.tsv")
    names.set(providers.gradleProperty("app").map { it.split(',').map(String::trim).filter(String::isNotEmpty).toSet() }.orElse(emptySet()))
    destination.set(layout.buildDirectory.dir("app-sources/trees"))
    reports.set(layout.buildDirectory.dir("app-sources/reports"))
}

// The same program for the tests that are scripts, see tools/apps/app. Gradle gives them its class path, and whoever starts one by hand finds it in this file.
val scriptsPath = layout.buildDirectory.file("classes/scripts.classpath")
tasks.register("scriptsProgram") {
    description = "Compile the program behind tools/apps/app and write its class path."
    dependsOn("compileImagePlan")
    val (from, to) = files(planner) to scriptsPath
    inputs.files(from)
    outputs.file(to)
    doLast { to.get().asFile.writeText(from.asPath) }
}
suites.add("appSourceTest", PACKAGING, "org.lumen.imageplan.appsource.AppSourceTestKt")
tasks.register<SuiteRun>("appSourceTest") {
    group = "verification"
    description = "Hold every rule of the recipes of the apps to a small neutral checkout, with the refusals and their places (-PappSourceCase=id,id)."
    dependsOn("compilePlanTests")
    val selection = providers.gradleProperty("appSourceCase").orElse("all")
    classpath = files(planner, layout.buildDirectory.file("classes/check.jar"))
    mainClass.set("org.lumen.imageplan.appsource.AppSourceTestKt")
    maxHeapSize = "128m"
    takes(listOf(scratch.get().asFile, selection.get()))
}
