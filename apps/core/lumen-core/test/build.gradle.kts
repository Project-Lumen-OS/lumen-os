// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-core host tests (docs/repo/TESTING.md): ./gradlew :lumen-core:check
//   test             JUnit 5 + Truth (test/java): CoreCalls against a fake menu engine and a fake capability; the API
//                    level 2 contract (CoreApiTest: caps, sessions and the kill switch, settings, events, the generated
//                    reference docs/architecture/LUMEN_CORE_API_REF.md) and the light's limits (LightGovernorTest)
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

sourceSets.main {
    java {
        srcDirs(src, api, netapi)
        include("org/lumen/core/*.java")
        include("org/lumen/moduleapi/CoreProtocol.java", "org/lumen/moduleapi/Signers.java",
            "org/lumen/moduleapi/ModuleRows.java", "org/lumen/moduleapi/CorePort.java", "org/lumen/moduleapi/ModuleLink.java")
        include("org/lumen/netapi/Projector.java")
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

val treeReads = arrayOf("tools/sign/release_certs/lumen-module.x509.pem", "tools/sign/release_certs/FINGERPRINTS.txt",
    "tools/sign/release_certs/platform.x509.pem", "apps/core/lumen-module-api/test/keys",
    "apps/core/lumen-core/res/values/lumen_core_certs.xml", "docs/architecture/LUMEN_CORE_API_REF.md",
    // EdidCapTest (edid_guard): the Android side of edid and cec asks the EDID bridge for its read only
    "apps/LumenProjector/core/src/org/lumen/projector/cec/HdmiCoreCaps.java",
    "apps/core/lumen-core/src/org/lumen/core/android/CecCaps.java",
    // MenuEngineAccessTest: no class of the Android side reads the engine supplier but CoreHolder.engine (MenuThread)
    "apps/core/lumen-core/src/org/lumen/core/android",
    // the same certificates where the public export keeps them (docs/repo/publish_audit.py: keys/public/)
    "keys/public/lumen-module.x509.pem", "keys/public/FINGERPRINTS.txt", "keys/public/platform.x509.pem")
tasks.test { lumen.readsTree(this, *treeReads) }
tasks.named<Test>("robolectricTest") { lumen.readsTree(this, *treeReads) }
