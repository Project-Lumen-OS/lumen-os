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

// the command core that it speaks to, and Core's own answer for the end-to-end test ThroughCoreTest (the API
// in its own app, netapi of lumen-modules, answers as the engine itself)
lumen.with("lumen-control")
lumen.file("apps/core/lumen-core/src/org/lumen/core/CoreCalls.java", "apps/core/lumen-core/src/org/lumen/core/ControlCap.java")

kotlin {
    sourceSets.named("test") { kotlin.srcDir("kotlin") }
}

// the documentation the projector serves (assets/lumen_netapi/)
tasks.named<Test>("test") { lumen.fileProperty(this, "netapi.assets", lumen.moduleDir.resolve("assets/lumen_netapi")) }

pitest {
    targetClasses = setOf("org.lumen.netapi.*")
}
