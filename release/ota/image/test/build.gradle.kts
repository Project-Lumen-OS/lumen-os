// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// :ota-image, the tests of the scripts that watch over updates, over the start and over what a user has added (release/ota/image): ./gradlew :ota-image:check
plugins { id("lumen.shell-test") }

// which image gets which files (ImagesTest)
dependencies { testImplementation(project(":models")) }

scripts.reads("release/ota/image", "devices", "vendors", "image-plan/layer/plans")
