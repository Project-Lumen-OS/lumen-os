// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// tools/kt: the Kotlin command line of the tools of this repository (tools/kt/kt COMMAND, see Main.kt).
//   ./gradlew :kt:check                    its tests
//   ./gradlew :kt:guardNetEndpoints        every network address of Lumen code is a row of docs/privacy/endpoints.tsv
//   ./gradlew :kt:guardSensorPermissions   no Lumen app asks for a camera or a microphone without a reviewed row
//   ./gradlew :kt:guardVideoPlane          no window of Lumen takes a video off its hardware plane
//   ./gradlew :kt:guardArchitecture       no part of the Java code knows one that it may not (architecture.toml)
//   ./gradlew :kt:guardScripts             no Python, and shell only where it is at home
//   ./gradlew :kt:guardTexts               every text that people read is there in every language, once, and written like the others
// The guards are part of ./gradlew guards.
import org.lumen.gradle.TreeArg

plugins {
    id("lumen.kotlin-cli")
}

application {
    applicationName = "kt"
    mainClass = "org.lumen.kt.MainKt"
}

// kt net-endpoints asks LumenServers of lumen-privacy what the switch "No contact with Lumen servers" cuts, the same
// class that every Lumen client asks, and kt kmod reads its records with lumen-json.
sourceSets.main {
    java {
        srcDir("../../apps/core/lumen-json/src")
        srcDir("../../apps/core/lumen-privacy/src")
        include("org/lumen/json/Json.java", "org/lumen/privacy/LumenServers.java")
    }
}

dependencies { implementation(project(":models")) }

/** A guard runs on the classpath of the program and never through its launcher, which would start a second Gradle. */
fun guard(name: String, what: String, vararg command: String) = tasks.register<JavaExec>(name) {
    group = "verification"
    description = what
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = "org.lumen.kt.MainKt"
    args(*command)
    workingDir = rootDir
    systemProperty("lumen.root", rootDir.path)
}
guard("guardNetEndpoints", "Every network address of Lumen code is a row of docs/privacy/endpoints.tsv.", "net-endpoints", "check")
guard("guardSensorPermissions", "No Lumen app asks for a camera or a microphone without its row in tools/privacy/sensor_permissions.tsv.",
    "sensor-perms", "check")
guard("guardVideoPlane", "No window of Lumen takes a video off its hardware plane.", "video-plane", "check")
guard("guardArchitecture", "Shared code knows no app and no maker, an adapter no other one, and no module one that it does not name: tools/kt/architecture.toml.", "architecture", "check")
guard("guardScripts", "No Python, and shell only on the projector, before Gradle and around make and clang.", "scripts", "check")
guard("guardTexts", "Every text that people read is there in every language, once, and written like the others.", "texts", "check")

// KmodTest reads the files of the kernel hub and its first client, and checks the gates on a copy of them.
tasks.named<Test>("test") {
    jvmArgumentProviders.add(objects.newInstance<TreeArg>().apply {
        key = "lumen.kmod.root"
        tree = rootDir.path
        reads.from(listOf("platform/kernel/lumen_port", "vendors/xgimi/kernel/lumen_port", "vendors/xgimi/image/kprofiles.tsv", "vendors/xgimi/modules/lumen-hdr-mt9681").map(rootDir::resolve))
    })
}
