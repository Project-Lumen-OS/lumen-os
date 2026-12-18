// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-module-api host tests (docs/repo/TESTING.md): ./gradlew :lumen-module-api:check
//   test     JUnit 5 + Truth (test/java): CoreProtocol, Signers, ModuleRows, HudFields
//   pitest   ./gradlew :lumen-module-api:pitest (mutation score of the plain classes)
// CoreClient (Android binder client) compiles in every app that takes the module and is driven end to end by the
// lumen-core Robolectric tests.
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
}

val src = lumen.moduleDir.resolve("src")

sourceSets.main {
    java {
        srcDir(src)
        include("org/lumen/moduleapi/CoreProtocol.java", "org/lumen/moduleapi/Signers.java",
            "org/lumen/moduleapi/ModuleRows.java", "org/lumen/moduleapi/CorePort.java", "org/lumen/moduleapi/HudFields.java")
    }
}

pitest {
    targetClasses = setOf("org.lumen.moduleapi.*")
}

// TreeModulesTest reads the Store modules of the tree (apps/modules/<id>: rows, strings, manifest)
tasks.test { lumen.readsTree(this, "apps/modules") }
