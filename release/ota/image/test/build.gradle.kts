// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// :ota-image, the tests of the scripts that watch over updates, over the start and over what a user has added (release/ota/image): ./gradlew :ota-image:check
plugins { id("lumen.shell-test") }

dependencies {
    testImplementation(project(":models")) // which image gets which files (ImagesTest)
    testImplementation(project(":live-installer", "written")) // what the installer of Lumen OS Live writes (InstalledFilesTest)
    testImplementation(project(":lumen-areas", "written")) // what an update of a projector with one half writes (OneHalfTest)
}

scripts.reads("release/ota/image", "devices", "vendors", "image-plan/layer/plans")

// up to eight cases at once, and each projector with one half has 41 MB of partitions that a case copies
tasks.test { maxHeapSize = "1g" }
