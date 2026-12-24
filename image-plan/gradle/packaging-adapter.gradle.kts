import org.lumen.gradle.suite.KotlinJar

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// Compile the optional packaging adapter separately. No image, command runner or signing task.
// The planner exposes internal types to this friend module, not to an application classpath.
val adapterLibDir = requireNotNull(gradle.gradleHomeDir).resolve("lib")
val adapterPins = mapOf(
    "commons-codec-1.18.0.jar" to "ba005f304cef92a3dede24a38ad5ac9b8afccf0d8f75839d6c1338634cf7f6e4",
    "commons-compress-1.28.0.jar" to "e1522945218456f3649a39bc4afd70ce4bd466221519dba7d378f2141a4642ca",
    "commons-io-2.20.0.jar" to "df90bba0fe3cb586b7f164e78fe8f8f4da3f2dd5c27fa645f888100ccc25dd72",
    "commons-lang3-3.20.0.jar" to "69e5c9fa35da7a51a5fd2099dfe56a2d8d32cf233e2f6d770e796146440263f4",
)
val adapterKotlin = adapterLibDir.resolve("kotlin-stdlib-2.4.10.jar")
val adapterLibraries = adapterPins.keys.sorted().map { adapterLibDir.resolve(it) }
val adapterApi = layout.buildDirectory.file("classes/plan.jar")
val adapterSources = fileTree("src/packaging/kotlin") { include("**/*.kt") }
val adapterJar = layout.buildDirectory.file("classes/packaging-adapter.jar")
val adapterCp = files(adapterKotlin, adapterLibDir.resolve("annotations-24.0.1.jar"), adapterLibraries, adapterApi)

// The raw bytes of every input are compared on each invocation, whether or not Kotlin runs. Not in a task of its own: -x could drop it.
tasks.register<KotlinJar>("compilePackagingAdapter") {
    group = "verification"
    description = "Compile the PAX encoder and its hand-over against the current planner. No image is produced."
    dependsOn("compileImagePlan")
    sources.from(adapterSources)
    libraries.from(adapterCp)
    friends.from(adapterApi)
    pins.set(adapterPins)
    required.set(listOf("org/lumen/imageplan/ErofsPax", "org/lumen/imageplan/paxexport/PaxExport", "paxstream/PaxStreamMainKt"))
    // A producer dropped with -x never allows reuse.
    producers.set(listOf("compileImagePlan"))
    jar.set(adapterJar)
    outputs.doNotCacheIf("reuse only this directory's own verified output") { true }
}

// Checks of the adapter module. Never on the classpath of a packaging task.
val adapterCheckSources = fileTree("src/packagingTest/kotlin") { include("**/*.kt") }
val adapterCheckJar = layout.buildDirectory.file("classes/packaging-checks.jar")
val adapterPlanChecks = layout.buildDirectory.file("classes/check.jar")
tasks.register<KotlinJar>("compilePackagingChecks") {
    group = "verification"
    description = "Compile the neutral checks of the packaging adapter."
    // PackRouteTest borrows the neutral producers of ProducerBindTest instead of keeping a second set of them.
    dependsOn("compilePackagingAdapter", "compilePlanTests")
    sources.from(adapterCheckSources)
    libraries.from(adapterCp, adapterJar, adapterPlanChecks)
    friends.from(adapterApi, adapterJar, adapterPlanChecks)
    jar.set(adapterCheckJar)
}
extra["packagingLibraries"] = files(adapterKotlin, adapterLibraries.filter { !it.name.startsWith("commons-codec-") })
extra["packagingClasses"] = files(adapterApi, adapterJar).builtBy("compilePackagingAdapter")
extra["packagingChecks"] = files(adapterCheckJar).builtBy("compilePackagingChecks")
