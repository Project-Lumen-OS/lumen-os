// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-about host tests (docs/TESTING.md): ./gradlew :lumen-about:check
//   test    JUnit 5 + Truth (test/java): AboutTest, the XGIMI side of a projector and the way back to its stock, for every model from the
//           files of its stock (test/models), with the published catalog (test/live); CatalogHttpTest, the read of the catalog
plugins { id("lumen.host-test") }

// its pages are those of the projector app
lumen.app("LumenProjector", "g0082")
lumen.androidAtRuntime()

sourceSets.test { java.srcDir(lumen.core("lumen-download").resolve("test/support")) }

tasks.test {
    lumen.fileProperty(this, "about.assets", lumen.moduleDir.resolve("assets/lumen_about"))
    lumen.fileProperty(this, "about.test", projectDir)
}
