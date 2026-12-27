import org.lumen.gradle.suite.KotlinJar
import org.lumen.gradle.suite.distribution

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// Compile the optional packaging adapter separately. No image, command runner or signing task.
// The planner exposes internal types to this friend module, not to an application classpath.
val adapterKotlin = distribution.jar("kotlin-stdlib")
// What writes and reads the archive. commons-codec is a declared dependency of commons-compress, which the compiler wants and the tar classes never load.
val adapterTar = listOf("commons-compress", "commons-io", "commons-lang3").map(distribution::jar)
val adapterLibraries = listOf(distribution.jar("commons-codec")) + adapterTar
val adapterApi = layout.buildDirectory.file("classes/plan.jar")
val adapterSources = fileTree("src/packaging/kotlin") { include("**/*.kt") }
val adapterJar = layout.buildDirectory.file("classes/packaging-adapter.jar")
val adapterCp = files(adapterKotlin, distribution.jar("annotations"), adapterLibraries, adapterApi, configurations["parsers"])

// The raw bytes of every input are compared on each invocation, whether or not Kotlin runs. Not in a task of its own: -x could drop it.
tasks.register<KotlinJar>("compilePackagingAdapter") {
    group = "verification"
    description = "Compile the PAX encoder and its hand-over against the current planner. No image is produced."
    dependsOn("compileImagePlan")
    sources.from(adapterSources)
    libraries.from(adapterCp)
    friends.from(adapterApi)
    pins.set(distribution.pins("commons-codec", "commons-compress", "commons-io", "commons-lang3"))
    required.set(listOf("org/lumen/imageplan/ErofsPax", "org/lumen/imageplan/paxexport/PaxExport", "paxstream/PaxStreamMainKt"))
    // A producer dropped with -x never allows reuse.
    producers.set(listOf("compileImagePlan"))
    jar.set(adapterJar)
}

// What writes the archive is one set of files, which every archive is held to. The parsers have no part in that, so they go with the programs.
extra["packagingLibraries"] = files(adapterKotlin, adapterTar)
extra["packagingClasses"] = files(adapterApi, adapterJar, configurations["parsers"]).builtBy("compilePackagingAdapter")
