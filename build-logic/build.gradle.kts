// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// build-logic: the Gradle plugins of Lumen OS, in Kotlin (docs/TESTING.md):
//   lumen.host-test, lumen.pitest, lumen.robolectric  the host tests of a module (test/build.gradle.kts)
//   lumen.pipeline                                   the root build: every task of group lumen
//   lumen.inputs                                     files from outside, doctor, SDK, own base (docs/ENVIRONMENT.md)
//   lumen.kotlin, lumen.kotlin-cli                   a project in Kotlin (tools/models), and one that is a program (tools/kt)
//   lumen.shell-test                                 the tests of the scripts of a projector and of our C programs
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `kotlin-dsl`
}

// outputs next to the main build's (build/gradle, or -Plumen.out), never in the source tree
layout.buildDirectory = file(providers.gradleProperty("lumen.out").map { "$it/build-logic" }
    .getOrElse(rootDir.resolve("../build/gradle/build-logic").path))

dependencies {
    implementation(libs.pitest.gradle.plugin)
    implementation(libs.tomlj)
    // lumen.kotlin applies the Kotlin plugin of this Gradle's embedded Kotlin (the one kotlin-dsl builds with)
    implementation("org.jetbrains.kotlin:kotlin-gradle-plugin:$embeddedKotlinVersion")
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// The recipes of the apps have one reader, that of the program that makes their packages, and it takes the models from tools/models. The tests of an app are compiled of what it says.
// Compiled here a second time, because no build of this repository waits for a JAR of another one.
tasks.compileKotlin {
    source(listOf("AppModule", "Checkout", "ManifestParts", "ModelFolders", "Recipe").map { "../image-plan/src/main/kotlin/org/lumen/imageplan/appsource/$it.kt" }, fileTree("../tools/models/src/main/kotlin"))
}

// The checks of the tasks themselves, a part of ./gradlew check of the whole build. They read the lists of the repository too.
tasks.test {
    useJUnitPlatform()
    val root = rootDir.parentFile
    systemProperty("repository", root.path)
    inputs.files(listOf("inputs.lock", "android-sdk.lock", "android-tools.lock", "image-plan/layer/bases.tsv").map(root::resolve),
        fileTree(root) { include("apps/**/app.*", "apps/**/module.conf", "devices/*/*.toml", "devices/ALIASES.tsv", "devices/*/app/*", "vendors/**/*.toml", "vendors/**/app/*", "vendors/**/module.conf") },
        fileTree(root.resolve("lineage")), fileTree(root.resolve("tools/container")), root.resolve("platform/kernel/tools/Dockerfile.clang11"),
        fileTree(root.resolve("image-plan/packaging-tasks/src/main/kotlin/org/lumen/gradle/erofs")))
        .withPropertyName("repositoryFiles").withPathSensitivity(PathSensitivity.RELATIVE)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        allWarningsAsErrors = true
    }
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
        create("pipeline") {
            id = "lumen.pipeline"
            implementationClass = "org.lumen.gradle.PipelinePlugin"
        }
        create("inputs") {
            id = "lumen.inputs"
            implementationClass = "org.lumen.gradle.InputsPlugin"
        }
        create("kotlin") {
            id = "lumen.kotlin"
            implementationClass = "org.lumen.gradle.KotlinPlugin"
        }
        create("shellTest") {
            id = "lumen.shell-test"
            implementationClass = "org.lumen.gradle.ShellTestPlugin"
        }
        create("kotlinCli") {
            id = "lumen.kotlin-cli"
            implementationClass = "org.lumen.gradle.KotlinCliPlugin"
        }
    }
}
