// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// The commands of the repository (./gradlew tasks --group lumen) and the guards of the tree that run with ./gradlew check.
plugins {
    id("lumen.pipeline")
    id("lumen.inputs")
    id("lumen.release")
}

// the checks of build-logic itself (build-logic/src/test)
tasks.named("check") { dependsOn(gradle.includedBuild("build-logic").task(":test")) }

// the images (image-plan/gradle/images.gradle.kts): only the inputs that the asked ones need
tasks.register<org.lumen.gradle.inputs.FetchInputsTask>("fetchImageInputs") {
    description = "bring the files of inputs.lock that the images of -Pmodel, -Pmodels, -Pfamily, -Pbrand or -Pall need into the store"
    @Suppress("UNCHECKED_CAST")
    names.set(provider { (project(":image-plan").extra["imageInputs"] as Provider<List<String>>).get() })
}
