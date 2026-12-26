// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-core host tests (docs/TESTING.md): ./gradlew :lumen-core:check
//   test             JUnit 5 + Truth (test/java): CoreCalls against a fake menu engine and a fake capability; the contract of
//                    the API (CoreApiTest: caps, sessions and the kill switch, settings, events, the generated reference
//                    docs/architecture/LUMEN_CORE_API_REF.md), one class for each capability over a unit that plays its
//                    vendor, and what signal.info, colorspace and stereo say about a simulated signal (SignalInfoTest)
//   robolectricTest  the door on Android 14 (test/robolectric): CoreGuard by signer, lumen-module-api CoreClient
//                    through LumenCoreProvider end to end, the permission wall, Bundle conversion, ModuleScan
//   pitCheck         ./gradlew :lumen-core:pitCheck (mutation test of the plain classes: each survivor has its proof)
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

// The door of the modules is a part of the projector app.
lumen.app("LumenProjector", "g0082")

// the simulated projector of lumen-signal
lumen.file("apps/core/lumen-signal/test/java/org/lumen/signal/Sim.java", set = "test")

pitest {
    targetClasses = setOf("org.lumen.core.*")
}

val treeReads = arrayOf("keys/public/lumen-module.x509.pem", "keys/public/FINGERPRINTS.txt",
    "keys/public/platform.x509.pem", "apps/core/lumen-module-api/test/keys",
    "apps/core/lumen-core/res/values/lumen_core_certs.xml", "docs/architecture/LUMEN_CORE_API_REF.md",
    "apps/core/lumen-module-api/levels.tsv", "apps/core/lumen-module-api/published.tsv")

tasks.test {
    lumen.readsTree(this, *treeReads)
    // SignalInfoTest: the rows of the models as they are shipped
    lumen.fileProperty(this, "signal.z9x", lumen.root.resolve("vendors/xgimi/lines/z9x/signal.tsv"))
    lumen.fileProperty(this, "signal.hb", lumen.root.resolve("vendors/xgimi/lines/hb/signal.tsv"))
    lumen.fileProperty(this, "signal.mt9681", lumen.root.resolve("vendors/xgimi/platforms/mt9681/signal.tsv"))
    lumen.fileProperty(this, "signal.x50", lumen.root.resolve("vendors/xgimi/lines/x50/signal.model.tsv"))
    lumen.fileProperty(this, "signal.play6", lumen.root.resolve("devices/g0058/signal.tsv"))
}

tasks.named<Test>("robolectricTest") { lumen.readsTree(this, *treeReads) }
