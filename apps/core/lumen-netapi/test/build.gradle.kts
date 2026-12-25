// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-netapi host tests (docs/TESTING.md): ./gradlew :lumen-netapi:check
//   test     JUnit 5 + Truth in Kotlin (test/kotlin): pairing, HTTP reading and writing, every endpoint of the router
//            against a fake projector, the server end to end on loopback, the OpenAPI document and the pages of
//            assets/lumen_netapi/ against the router (OpenApiTest: an operation in one and not the other is red)
//   pitest   ./gradlew :lumen-netapi:pitest (mutation score of the plain classes)
// The Android side (android/NetApi, lumen-menu MenuRemote) compiles in every projector APK build.
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("org.jetbrains.kotlin.jvm")
}

val src = lumen.moduleDir.resolve("src")
val control = lumen.core("lumen-control").resolve("src")
val api = lumen.core("lumen-module-api").resolve("src")
val core = lumen.core("lumen-core").resolve("src")

// the plain classes: the API (no android/), the parts of the command core it uses, the module side of Lumen Core it
// talks through, and Core's own answer of it (CoreCalls, ControlCap) for the end-to-end test ThroughCoreTest (the API
// in its own app, netapi of lumen-modules, answers as the engine itself)
sourceSets.main {
    java {
        srcDirs(src, control, api, core)
        include("org/lumen/netapi/*.java")
        include("org/lumen/control/KeyAction.java", "org/lumen/control/RemoteKey.java",
            "org/lumen/control/vcontrol/Json.java", "org/lumen/control/utils/LanAddress.java")
        include("org/lumen/moduleapi/CoreProtocol.java", "org/lumen/moduleapi/CorePort.java")
        include("org/lumen/core/CoreCalls.java", "org/lumen/core/ControlCap.java")
    }
}

kotlin {
    sourceSets.named("test") { kotlin.srcDir("kotlin") }
}

// the documentation the projector serves (assets/lumen_netapi/) and the sources whose error codes it lists
tasks.named<Test>("test") {
    lumen.fileProperties(this, mapOf(
        "netapi.assets" to lumen.moduleDir.resolve("assets/lumen_netapi"),
        "netapi.router" to src.resolve("org/lumen/netapi/Router.java"),
        "netapi.http" to src.resolve("org/lumen/netapi/Http.java"),
    ))
}

lumen.mutantsLeft = 21
pitest {
    targetClasses = setOf("org.lumen.netapi.*")
}
