/*
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
// Host tests of Lumen AirPlay (docs/TESTING.md): ./gradlew :airplay:check
//   test             CastTest: the rules of the casting screen; AudioProgressTest, DmapTest, NetworkAddressesTest: where the music is, which one, and which
//                    address is another one; NativeServerTest: the native server of the app, compiled for this computer, which wants cc, c++ and patch;
//                    LicenceTest: what the licence of the app asks for
//   robolectricTest  AirPlayServiceTest: the service over a made-up native server; CastScreenTest: the casting screen
plugins {
    id("lumen.host-test")
    id("lumen.robolectric")
}

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/airplay/cast/CastRules.java", "org/lumen/airplay/cast/CastModels.java",
    "org/lumen/airplay/cast/DlnaProbe.java", "org/lumen/airplay/AudioProgress.java", "org/lumen/airplay/Dmap.java", "org/lumen/airplay/NetworkAddresses.java")
// the service and the screen; the lease on the search of screen mirroring is tested in :miracast
val shared = listOf("lumen-common-strings", "lumen-icons", "lumen-ui").map { lumen.core(it) }
lumen.androidClasses((shared + lumen.core("lumen-system") + lumen.moduleDir + lumen.root.resolve("apps/miracast")).map { it.resolve("src") }.filter { it.isDirectory }, "org/lumen/airplay/CastActivity.java",
    "org/lumen/airplay/AirPlayService.java")
lumen.resourceNames("org.lumen.icons")
lumen.resourceNames("org.lumen.airplay", *(shared + lumen.moduleDir).map { it.resolve("res") }.toTypedArray())
tasks.test {
    lumen.readsTree(this, "apps/airplay/assets", "apps/airplay/NOTICE", "apps/airplay/LICENSE", "apps/airplay/jni", "apps/airplay/test/native", "inputs.lock")
    // The sources of others that the app is compiled of, as the root project unpacks them out of inputs.lock.
    lumen.fileProperties(this, listOf("UxPlay", "libplist", "boringssl", "alac").associate { "airplay.$it" to rootProject.tasks.named("airPlaySource-$it") })
    inputs.property("computer", rootProject.extra["computer"]).optional(true) // the compilers of NativeServerTest
}
