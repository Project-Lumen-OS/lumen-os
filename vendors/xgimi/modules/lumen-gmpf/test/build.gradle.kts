// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-gmpf host tests (docs/TESTING.md): ./gradlew :lumen-gmpf:check
//   test                         ZoomGuardTest: which step of the lens may go out
//   z9xTest, hbTest, play6Test   the clients of the three gmpf families over stand-ins for android.os (wire/stubs) that write down every word to the
//                                vendor. The sessions they are held to are in wire/golden:
//        WireTest and Play6WireTest   every public member of the clients, and the sessions of the app
//        HidlTableTest                a value that the table of a HIDL model does not allow is not sent, whatever the client does
//        PictureOptionsTest           Same contrast and DBLE everywhere, and the two options for 3D
// After a change of the calls that is meant, copy the session of now, build/gradle/lumen-gmpf/wire/MODEL.txt, over the one in wire/golden.
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
}

// the guard of the zoom motor
lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/hal/gmpf/ZoomGuard.java")
pitest { targetClasses = setOf("org.lumen.hal.gmpf.ZoomGuard*") }

val modules = listOf("apps/core", "vendors/xgimi/modules").flatMap { lumen.root.resolve(it).listFiles()!!.sorted() }.filter { it.resolve("module.conf").isFile }

/** The clients of one family, from the layers [adapter] of its app, held to the sessions of [model]. [own]: a stand-in of the family; [tests]: the folder of its tests. */
fun family(name: String, model: String, adapter: List<String>, clients: List<String>, tests: String, vararg own: File) {
    val layers = adapter.map { lumen.root.resolve("vendors/xgimi/hal/$it") } + lumen.projector + modules
    lumen.stubs(name, "wire", own.toList() + layers.map { it.resolve("src") }.filter { it.isDirectory },
        *clients.map { "org/lumen/projector/hal/$it.java" }.toTypedArray(), "org/lumen/projector/picture/ContrastFields.java", "org/lumen/projector/picture/ContrastModes.java",
        "org/lumen/menu/ThreeDMode.java").configure {
        systemProperty("wire.model", model)
        systemProperty("wire.now", layout.buildDirectory.dir("wire").get().asFile.relativeTo(projectDir).path)
        lumen.fileProperty(this, "wire.golden", file("wire/golden"))
        lumen.fileProperty(this, "wire.modes", lumen.root.resolve("devices/$model/hal/picture_modes.tsv"))
        setForkEvery(1)       // the clients keep a zoom step and the times of their reads for the whole process
    }
    sourceSets["${name}Test"].java.srcDir("wire/$tests")
}

family("z9x", "g0082", listOf("gmpf-base", "gmpf", "hidl", "hidl-gmpf"), listOf("GmpfClient", "Gmpf2Client"), "gmpf")
family("hb", "g0130", listOf("gmpf-base", "gmpf", "aidl-gmpf"), listOf("GmpfClient", "Gmpf2Client"), "gmpf", file("wire/hb"))
family("play6", "g0058", listOf("gmpf-base", "hidl", "play6-hidl"), listOf("Play6Gmpf", "Play6Gmpf2", "Play6Values"), "play6")
