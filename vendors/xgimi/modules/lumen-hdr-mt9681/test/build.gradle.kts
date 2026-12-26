// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// :lumen-hdr-mt9681, the tests of Lumen HDR on this chip: the guard of its kernel module, its curve and its place in the kernel hub: ./gradlew :lumen-hdr-mt9681:check
plugins { id("lumen.shell-test") }

// the tables that the module is compiled with
dependencies { testImplementation(project(":kt")) }

scripts.reads("vendors/xgimi/modules/lumen-hdr-mt9681/assets/lumen_hdr", "vendors/xgimi/modules/lumen-hdr-mt9681/kernel", "platform/kernel/lumen_port")
