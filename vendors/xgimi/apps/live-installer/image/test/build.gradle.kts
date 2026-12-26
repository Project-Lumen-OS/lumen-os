// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// :live-installer-image, the test of the root side of the installer inside of Lumen OS Live: ./gradlew :live-installer-image:check
plugins { id("lumen.shell-test") }

scripts.reads("vendors/xgimi/apps/live-installer/image")
