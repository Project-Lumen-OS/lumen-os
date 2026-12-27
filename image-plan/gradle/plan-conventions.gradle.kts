import org.lumen.gradle.suite.KotlinJar
import org.lumen.gradle.suite.distribution

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The planner, compiled offline with the compiler and stdlib from the verified Gradle distribution.
// A distribution change requires a fresh tool inventory, not dynamic dependency resolution.
require(gradle.gradleVersion == "9.8.0" && JavaVersion.current() == JavaVersion.VERSION_21) { "BLOCKED: require Gradle 9.8.0 and JDK 21" }
val stdlib = distribution.jar("kotlin-stdlib")
val planJar = layout.buildDirectory.file("classes/plan.jar")
val compilePlan = tasks.register<KotlinJar>("compileImagePlan") {
    // The reader of the models, which is the project :models of the root build. No part of an image waits for a library of that build.
    sources.from(fileTree("src/main/kotlin") { include("**/*.kt") }, fileTree("../tools/models/src/main/kotlin") { include("**/*.kt") })
    libraries.from(stdlib, distribution.jar("annotations"))
    jar.set(planJar)
}
// The planner as a program, for the scripts behind this one. Whoever runs it waits until it is compiled.
extra["planner"] = files(planJar, stdlib).builtBy(compilePlan)
