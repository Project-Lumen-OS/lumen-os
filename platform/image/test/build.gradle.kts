// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// :platform-image, the tests of the scripts and init files that every image has (platform/image): ./gradlew :platform-image:check
plugins { id("lumen.shell-test") }

scripts.reads("platform/image", "vendors/xgimi/image/kprofiles.tsv", "apps/core/lumen-core/assets/lumen_core/root_nodes.tsv", "devices/g0082/image/first_boot.rc",
    // what init reads of each model (DisplaySizeTest)
    "image-plan/layer/plans/kd11cn.tsv", "image-plan/layer/plans/g0111.tsv", "apps/core", "devices", "release/ota/image", "vendors")
