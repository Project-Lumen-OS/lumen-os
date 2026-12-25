// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-core host tests (docs/TESTING.md): ./gradlew :lumen-core:check
//   test             JUnit 5 + Truth (test/java): CoreCalls against a fake menu engine and a fake capability; the API
//                    level 2 contract (CoreApiTest: caps, sessions and the kill switch, settings, events, the generated
//                    reference docs/architecture/LUMEN_CORE_API_REF.md), the light's limits (LightGovernorTest), and
//                    what signal.info, colorspace and stereo say about a simulated signal (SignalInfoTest)
//   robolectricTest  the door on Android 14 (test/robolectric): CoreGuard by signer, lumen-module-api CoreClient
//                    through LumenCoreProvider end to end, the permission wall, Bundle conversion, ModuleScan
//   pitest           ./gradlew :lumen-core:pitest (mutation score of the plain classes)
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
    id("lumen.robolectric")
}

val src = lumen.moduleDir.resolve("src")
val api = lumen.core("lumen-module-api").resolve("src")
val netapi = lumen.core("lumen-netapi").resolve("src")
// the projector's one signal state, which signal.info, colorspace and stereo answer from: its plain classes, and the
// simulated projector of its own tests
val signal = lumen.core("lumen-signal")
val signalState = listOf("HdmiRxInfo", "InfoFrames", "LocalVideo", "Need", "PacketLayout", "PanelMode", "Rate", "ReadSpeed",
    "ReceiverReport", "Signal", "SignalBudget", "SignalFormat", "SignalItem", "SignalItems", "SignalReader", "SignalRefresh",
    "SignalState", "SignalText", "SignalValues", "SteadyRate").map { "org/lumen/signal/$it.java" }

sourceSets.main {
    java {
        srcDirs(src, api, netapi, signal.resolve("src"))
        include("org/lumen/core/*.java")
        include(signalState)
        include("org/lumen/moduleapi/CoreProtocol.java", "org/lumen/moduleapi/Signers.java",
            "org/lumen/moduleapi/ModuleRows.java", "org/lumen/moduleapi/CorePort.java", "org/lumen/moduleapi/ModuleLink.java")
        include("org/lumen/netapi/Projector.java")
    }
}

sourceSets.test {
    java {
        srcDir(signal.resolve("test/java"))
        include("org/lumen/core/**", "org/lumen/signal/Sim.java")
    }
}

sourceSets.named("android") {
    java {
        srcDirs(src, api, netapi)
        include("org/lumen/core/android/CoreGuard.java", "org/lumen/core/android/LumenCoreProvider.java",
            "org/lumen/core/android/Bundles.java", "org/lumen/core/android/ModuleScan.java",
            "org/lumen/core/android/CoreHolder.java", "org/lumen/core/android/CoreDeaths.java")
        include("org/lumen/moduleapi/CoreClient.java")
    }
}

pitest {
    targetClasses = setOf("org.lumen.core.*")
}

val treeReads = arrayOf("keys/public/lumen-module.x509.pem", "keys/public/FINGERPRINTS.txt",
    "keys/public/platform.x509.pem", "apps/core/lumen-module-api/test/keys",
    "apps/core/lumen-core/res/values/lumen_core_certs.xml", "docs/architecture/LUMEN_CORE_API_REF.md",
    // EdidCapTest (edid_guard): the Android side of edid and cec asks the EDID bridge for its read only
    "apps/LumenProjector/core/src/org/lumen/projector/cec/HdmiCoreCaps.java",
    "apps/core/lumen-core/src/org/lumen/core/android/CecCaps.java",
    // MenuEngineAccessTest: no class of the Android side reads the engine supplier but CoreHolder.engine (MenuThread)
    "apps/core/lumen-core/src/org/lumen/core/android")
tasks.test {
    lumen.readsTree(this, *treeReads)
    // SignalInfoTest: the rows of the models as they are shipped
    lumen.fileProperty(this, "signal.z9x", lumen.gsi.resolve("vendors/xgimi/lines/z9x/signal.tsv"))
    lumen.fileProperty(this, "signal.hb", lumen.gsi.resolve("vendors/xgimi/lines/hb/signal.tsv"))
    lumen.fileProperty(this, "signal.x50", lumen.gsi.resolve("vendors/xgimi/lines/x50/signal.tsv"))
    lumen.fileProperty(this, "signal.play6", lumen.gsi.resolve("devices/g0058/signal.tsv"))
}
tasks.named<Test>("robolectricTest") { lumen.readsTree(this, *treeReads) }
