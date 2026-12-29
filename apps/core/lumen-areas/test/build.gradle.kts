// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-areas host tests (docs/TESTING.md): ./gradlew :lumen-areas:check
//   test    JUnit 5 + Truth (test/java): updates on a made-up projector with one half (TwoAreas), whose every write can be refused, changed or be the last one
//           before the power goes. It needs mke2fs
// test/support has that projector, and the made-up super and file systems for the installer of Lumen OS Live. :ota-image starts what is written here with the
// scripts of an image, and gets all of it as "written".
plugins { id("lumen.host-test") }

sourceSets.test { java.srcDir("support") }

val written = tasks.register<Jar>("writtenJar") {
    archiveClassifier = "written"
    from(sourceSets.main.get().output, sourceSets.test.get().output)
}

configurations.create("written") {
    isCanBeResolved = false
    outgoing.artifact(written)
}
