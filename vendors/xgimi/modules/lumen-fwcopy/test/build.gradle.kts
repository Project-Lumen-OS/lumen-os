// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// lumen-fwcopy host tests (docs/TESTING.md): ./gradlew :lumen-fwcopy:check
//   test     JUnit 5 + Truth (test/java) over a projector in memory (Projector) with the faults of a real one:
//            FwSetTest (what is copied on each model, and what never), PostWriteTest (its first boot stage), FwPlanTest (what the user is asked, and what
//            is refused), FwCopyTest (the copy in its order, every fault, a loss of power at every point), FwListsTest (the lists in the images and tools)
//   pitest   ./gradlew :lumen-fwcopy:pitCheck
// fwsim.sh and fwsim_hb.sh copy the real partitions of a projector with FwSim.java. Somebody starts them who has a dump.
plugins {
    id("lumen.host-test")
    id("lumen.pitest")
}

lumen.classes("main", listOf(lumen.moduleDir.resolve("src")), "org/lumen/fwcopy/*.java")

// What a model says about its updates.
dependencies { testImplementation(project(":models")) }

tasks.test {
    lumen.readsTree(this, "release/ota/fwset.py", "release/ota/image/ota_props.txt", "image-plan/layer/models.tsv", "vendors/xgimi/modules/lumen-fwcopy/src",
        "vendors/xgimi/lines/x50/image/x50_prop.txt", "vendors/xgimi/lines/hb/image", "vendors/xgimi/lines/x50/image/verify.tsv",
        *fileTree(lumen.gsi) { include("devices/ALIASES.tsv", "devices/*/*.toml", "vendors/*/*.toml", "vendors/*/*/*/*.toml") }.map { it.relativeTo(lumen.gsi).path }.sorted().toTypedArray())
}

pitest {
    targetClasses = setOf("org.lumen.fwcopy.*")
}
