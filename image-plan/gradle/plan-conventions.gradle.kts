import org.lumen.gradle.suite.KotlinJar
import org.lumen.gradle.suite.distribution

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The planner, compiled with the compiler and stdlib from the verified Gradle distribution.
// A distribution change requires a fresh tool inventory, not dynamic dependency resolution.
require(gradle.gradleVersion == "9.8.0" && JavaVersion.current() == JavaVersion.VERSION_21) { "BLOCKED: require Gradle 9.8.0 and JDK 21" }
val stdlib = distribution.jar("kotlin-stdlib")
/** What the programs read JSON and TOML with: the versions of gradle/libs.versions.toml, compared with gradle/verification-metadata.xml. */
val parsers = configurations.create("parsers") {
    isCanBeConsumed = false
    attributes { attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME)) }
}
for (name in listOf("gson", "tomlj")) dependencies.add(parsers.name, extensions.getByType<VersionCatalogsExtension>().named("libs").findLibrary(name).get())
val planJar = layout.buildDirectory.file("classes/plan.jar")
val compilePlan = tasks.register<KotlinJar>("compileImagePlan") {
    // The reader of the models, which is the project :models of the root build. An image is made by programs that are compiled here from their sources, and never by a JAR of another project.
    sources.from(fileTree("src/main/kotlin") { include("**/*.kt") }, fileTree("../tools/models/src/main/kotlin") { include("**/*.kt") })
    libraries.from(stdlib, distribution.jar("annotations"), parsers)
    jar.set(planJar)
}
// The planner as a program, for the scripts behind this one. Whoever runs it waits until it is compiled.
extra["planner"] = files(planJar, stdlib, parsers).builtBy(compilePlan)
