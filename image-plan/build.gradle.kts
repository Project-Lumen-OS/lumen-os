apply(from = "gradle/plan-conventions.gradle.kts")
apply(from = "gradle/contract-tests.gradle.kts")

tasks.register("standaloneBuild") {
    group = "build"
    description = "What a pull request is asked, by ciPublicClone, and the two JARs that a clean clone gives: the planner and the local verifier. No firmware or signing."
    dependsOn("ciPublicClone")
    doLast {
        val state = tasks.getByName("ciPublicClone").state
        check(state.executed && !state.skipped && !state.noSource && state.failure == null) { "BLOCKED: ciPublicClone required" }
        for (name in listOf("plan", "ci")) {
            val jar = layout.buildDirectory.file("classes/$name.jar").get().asFile
            check(jar.isFile && jar.canonicalFile == jar.absoluteFile && jar.length() > 0)
        }
        logger.lifecycle("PUBLIC BUILD: plan.jar and ci.jar verified; no firmware or signing")
    }
}

apply(from = "gradle/packaging-adapter.gradle.kts")

apply(from = "gradle/packaging-checks.gradle.kts")

apply(from = "gradle/pax-stream.gradle.kts")

apply(from = "gradle/packaging-gates.gradle.kts")
// Refusals of the typed packaging tasks: a foreign plan, links and capabilities.
apply(from = "gradle/gates.gradle.kts")

// Makes the records of a base from the directory of its finished Android build. No gate and no other task takes its result.
apply(from = "gradle/base-records.gradle.kts")
apply(from = "gradle/base-tree-test.gradle.kts")
// The images: from the checkout, the packages and the inputs of inputs.lock to system.img.
apply(from = "gradle/images.gradle.kts")
apply(from = "gradle/images-test.gradle.kts")
// All pairs of the registry at once, before any of them is an image.
apply(from = "gradle/matrix.gradle.kts")
// The delivery of a pair against the last published image of its model.
apply(from = "gradle/published.gradle.kts")

// The checks of the step from a verified archive to an EROFS image, which start the pinned programs.
apply(from = "gradle/pax-erofs.gradle.kts")
// The same step for a kernel that reads no EROFS.
apply(from = "gradle/pax-ext4.gradle.kts")
// On top of all of them: what was ordered before packing. Nothing depends on this module.
apply(from = "gradle/order-key.gradle.kts")

apply(from = "gradle/suite-run-test.gradle.kts")
// The source trees of the apps, by their recipes in the checkout.
apply(from = "gradle/app-sources.gradle.kts")
// The packages of the images.
apply(from = "gradle/apps.gradle.kts")
// The scripts above add their suites to the book, see SuiteBook. These two read it, so no script with a suite may come behind them.
apply(from = "gradle/source-checks.gradle.kts")
apply(from = "ci/local.gradle.kts")
// The last one: it tells compilers from checks by their main class.
apply(from = "gradle/suite-cases.gradle.kts")
// Which tasks work with the configuration cache, and that the others say so.
apply(from = "gradle/configuration-cache.gradle.kts")
