// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// build-logic: the Gradle plugins of Lumen OS, in Kotlin (docs/repo/PIPELINE.md, docs/repo/TESTING.md):
//   lumen.host-test, lumen.pitest, lumen.robolectric  the host tests of a module (test/build.gradle.kts)
//   lumen.pipeline                                   the root build: every task of group lumen
//   lumen.app                                        one project per app folder (:apps:<Folder>, :support:<Folder>)
//   lumen.kotlin-cli                                 the Kotlin command line of our tools (tools/kt, docs/repo/KOTLIN.md)
// and the APK step (ApkBuilder.kt) that apps/build_apk.sh launches for the scripts that still call it.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `kotlin-dsl`
}

// outputs next to the main build's (build/gradle, or -Plumen.out), never in the source tree
layout.buildDirectory = file(providers.gradleProperty("lumen.out").map { "$it/build-logic" }
    .getOrElse(rootDir.resolve("../build/gradle/build-logic").path))

dependencies {
    implementation(libs.pitest.gradle.plugin)
    // lumen.kotlin-cli applies the Kotlin plugin of this Gradle's embedded Kotlin (the one kotlin-dsl builds with)
    implementation("org.jetbrains.kotlin:kotlin-gradle-plugin:$embeddedKotlinVersion")
}

// apkBuilder: the classpath of the APK step for its launcher apps/build_apk.sh (build-logic's jar and the Kotlin
// runtime, one line); the launcher runs ./gradlew :build-logic:apkBuilder when a build-logic source is newer
tasks.register("apkBuilder") {
    description = "the classpath file of the APK step's launcher apps/build_apk.sh"
    val jar = tasks.jar.flatMap { it.archiveFile }
    val out = layout.buildDirectory.file("apk-builder.classpath")
    inputs.files(jar)
    outputs.file(out)
    doLast {
        // the Kotlin runtime the plugins run on: the stdlib jar of this Gradle's embedded Kotlin
        val stdlib = File(KotlinVersion::class.java.protectionDomain.codeSource.location.toURI())
        out.get().asFile.writeText(listOf(jar.get().asFile, stdlib).joinToString(File.pathSeparator) { it.absolutePath } + "\n")
    }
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
        create("app") {
            id = "lumen.app"
            implementationClass = "org.lumen.gradle.AppPlugin"
        }
        create("kotlinCli") {
            id = "lumen.kotlin-cli"
            implementationClass = "org.lumen.gradle.KotlinCliPlugin"
        }
    }
}
