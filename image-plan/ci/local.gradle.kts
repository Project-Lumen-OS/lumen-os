import org.lumen.gradle.suite.KotlinJar

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The programs behind the workflows, compiled with the distribution of Gradle like the planner. Their tests are in :image-plan-test.
val ciLib = requireNotNull(gradle.gradleHomeDir).resolve("lib")
val ciCp = files(layout.buildDirectory.file("classes/plan.jar"), listOf("kotlin-stdlib-2.4.10", "annotations-24.0.1", "gson-2.13.1", "plugins/snakeyaml-2.6").map { ciLib.resolve("$it.jar") })
val ciJar = layout.buildDirectory.file("classes/ci.jar")

tasks.register<KotlinJar>("compileLocalCi") {
    dependsOn("compileImagePlan")
    sources.from(fileTree("ci/src") { include("**/*.kt") })
    libraries.from(ciCp)
    friends.from(layout.buildDirectory.file("classes/plan.jar"))
    jar.set(ciJar)
    maxHeapSize = "512m"
}

extra["ciClasspath"] = files(ciJar, ciCp)
apply(from = "ci/image-run.gradle.kts")
