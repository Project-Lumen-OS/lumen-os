import org.lumen.gradle.suite.KotlinJar
import org.lumen.gradle.suite.SuiteKind.ADAPTER
import org.lumen.gradle.suite.WorkerExec
import org.lumen.gradle.suite.suites

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// Checks of the tasks of images.gradle.kts in nested builds of a small checkout, whose base, packages and layer are neutral files. packagingClasses and packagingLibraries come from
// packaging-adapter.gradle.kts. It holds, for both containers: what a second build makes again, that a refused or incomplete image is never in its place, and what is said about a wrong
// request. It does not hold: the memory and time that a base of full size needs, and a build that is killed.
val imageTasksPlanner = files(layout.buildDirectory.file("classes/plan.jar")).builtBy("compileImagePlan")
val imageTasksGradle = fileTree(requireNotNull(gradle.gradleHomeDir).resolve("lib")) { include("*.jar", "plugins/*.jar") }
val imageTasksJar = layout.buildDirectory.file("classes/image-tasks.jar")

val compileImageTasksTest = tasks.register<KotlinJar>("compileImageTasksTest") {
    group = "verification"
    description = "Compile the check of the image tasks."
    sources.from(fileTree("src/imageTasksTest/kotlin") { include("**/*.kt") })
    libraries.from(imageTasksPlanner, imageTasksGradle)
    friends.from(imageTasksPlanner)
    moduleName.set("image-tasks")
    jar.set(imageTasksJar)
}

suites.add("imageTasksTest", ADAPTER, "org.lumen.gradle.imagetasks.ImageTasksTestKt")
tasks.register<WorkerExec>("imageTasksTest") {
    group = "verification"
    description = "Make two small images in nested builds, change something, and refuse what is wrong or left out (-PimageTasksCase=id,id). Needs the pinned programs of the host."
    dependsOn(compileImageTasksTest)
    val selection = providers.gradleProperty("imageTasksCase").orElse("all")
    val sources = fileTree(projectDir) { include("*.toml", "*.tsv", "published/**", "gradle/images.gradle.kts", "gradle/pax-stream.gradle.kts", "src/imageTasksTest/base/**") }
    val types = files(buildscript.configurations.getByName("classpath"))
    inputs.property("selection", selection)
    inputs.files(project.extra["packagingClasses"], project.extra["packagingLibraries"], types)
    doNotTrackState("the programs of this computer have their part in the answer")
    classpath = files(imageTasksJar, imageTasksPlanner, imageTasksGradle)
    mainClass.set("org.lumen.gradle.imagetasks.ImageTasksTestKt")
    maxHeapSize = "256m"
    doFirst {
        delete(temporaryDir) // the getter creates it again
        val copy = temporaryDir.resolve("source")
        val scratch = temporaryDir.resolve("scratch").apply { mkdirs() }
        copy {
            from(sources)
            into(copy.resolve("image-plan"))
        }
        systemProperty("java.io.tmpdir", temporaryDir)
        args(copy, scratch, requireNotNull(gradle.gradleHomeDir), files(project.extra["packagingClasses"]).asPath, files(project.extra["packagingLibraries"]).asPath, types.files.single { it.name == "packaging-tasks.jar" }, selection.get())
    }
}
