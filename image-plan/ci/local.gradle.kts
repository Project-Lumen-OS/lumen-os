import org.lumen.gradle.suite.KotlinJar
import org.lumen.gradle.suite.distribution

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The programs behind the workflows, compiled with the distribution of Gradle like the planner. Their tests are in :image-plan-test.
val ciCp = files(layout.buildDirectory.file("classes/plan.jar"), configurations["parsers"], listOf("kotlin-stdlib", "annotations", "snakeyaml").map(distribution::jar))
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
