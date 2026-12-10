// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Lumen Store host tests (docs/repo/TESTING.md): ./gradlew :apps:store:check is the app build; the host tests are the
// project of this folder: ./gradlew :store:test
//   test     JUnit 5 + Truth (test/java): Catalog (format 1, strict), CatalogSig, Access (visibility, offers, the APK check)
//   pitest   ./gradlew :store:pitest (mutation score of the plain classes)
// The Android side (StoreActivity, Engine, Installer) compiles in the app build of every model (apps/store/app.layers).
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
}

val src = lumen.moduleDir.resolve("src")
val api = lumen.core("lumen-module-api").resolve("src")
val control = lumen.core("lumen-control").resolve("src")

sourceSets.main {
    java {
        srcDirs(src, api, control)
        include("org/lumen/store/Catalog.java", "org/lumen/store/CatalogSig.java", "org/lumen/store/Access.java",
            "org/lumen/store/StoreView.java")
        include("org/lumen/moduleapi/Signers.java", "org/lumen/control/vcontrol/Json.java")
    }
}

tasks.test {
    lumen.readsTree(this, "tools/sign/release_certs/lumen-module.x509.pem", "tools/sign/release_certs/FINGERPRINTS.txt",
        "keys/public/lumen-module.x509.pem", "keys/public/FINGERPRINTS.txt")   // the public export's place of them
}

pitest {
    targetClasses = setOf("org.lumen.store.*")
}
