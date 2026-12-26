apply(plugin = "java-base")
apply(from = "gradle/plan-conventions.gradle.kts")
// The tables about every model, made of the files of the models.
apply(from = "gradle/profiles.gradle.kts")

apply(from = "gradle/packaging-adapter.gradle.kts")

apply(from = "gradle/pax-stream.gradle.kts")

// Makes the records of a base from the directory of its finished Android build. No gate and no other task takes its result.
apply(from = "gradle/base-records.gradle.kts")
// The images: from the checkout, the packages and the inputs of inputs.lock to system.img.
apply(from = "gradle/images.gradle.kts")
// All pairs of the registry at once, before any of them is an image.
apply(from = "gradle/matrix.gradle.kts")
// The delivery of a pair against the last published image of its model.
apply(from = "gradle/published.gradle.kts")

// The source trees of the apps, by their recipes in the checkout.
apply(from = "gradle/app-sources.gradle.kts")
// What each model needs against what its packages and its plan have.
apply(from = "gradle/isolation.gradle.kts")
// The packages of the images.
apply(from = "gradle/apps.gradle.kts")
// The Kotlin behind the workflows, and the steps of a run as tasks.
apply(from = "ci/local.gradle.kts")
// Which tasks work with the configuration cache, and that the others say so.
apply(from = "gradle/configuration-cache.gradle.kts")

// The tests are a project of their own, :image-plan-test in the folder test. These are the questions to the tables and the apps of the checkout.
val questions = listOf("planRegistry", "modelTables", "modelRules", "appRules", "isolation", "matrixCheck")
tasks.named("check") {
    description = "What the tables of every model and the sources of the apps have to hold. No input from outside, no base and no image. The tests of the programs are in :image-plan-test."
    dependsOn(questions)
}
tasks.register("ciFast") {
    group = "verification"
    description = "What GitHub asks of image-plan: `check`."
    dependsOn(questions)
}
