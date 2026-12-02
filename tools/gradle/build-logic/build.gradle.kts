// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Convention plugins of the host test build (docs/repo/TESTING.md): lumen.host-test, lumen.pitest, lumen.robolectric.
plugins {
    `java-gradle-plugin`
}

// outputs next to the main build's (build/gradle, or -Plumen.out), never in the source tree
layout.buildDirectory = file(providers.gradleProperty("lumen.out").map { "$it/build-logic" }
    .getOrElse(rootDir.resolve("../../../build/gradle/build-logic").path))

dependencies {
    implementation(libs.pitest.gradle.plugin)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = 17
}

gradlePlugin {
    plugins {
        create("hostTest") {
            id = "lumen.host-test"
            implementationClass = "org.lumen.gradle.HostTestPlugin"
        }
        create("pitest") {
            id = "lumen.pitest"
            implementationClass = "org.lumen.gradle.PitestPlugin"
        }
        create("robolectric") {
            id = "lumen.robolectric"
            implementationClass = "org.lumen.gradle.RobolectricPlugin"
        }
    }
}
